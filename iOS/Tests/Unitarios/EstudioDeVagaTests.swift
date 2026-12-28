import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import SwiftUI
import Testing

private actor FilaDoEstudio: FilaDeAcoes {
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) { remover(id: acao.id) }
    func recusadas() -> [AcaoRecusada] { [] }

    private var itens: [AcaoPendente] = []
    func enfileirar(_ acao: AcaoPendente) { itens.removeAll { $0.id == acao.id }; itens.append(acao) }
    func pendentes() -> [AcaoPendente] { itens }
    func remover(id: UUID) { itens.removeAll { $0.id == id } }
    func limpar() { itens.removeAll() }
}

private actor ValoresPublicados {
    private(set) var centavos: [Int] = []
    func guardar(_ valor: Int) { centavos.append(valor) }
}

@MainActor
private final class CaixaDoRascunho {
    var rascunho: FrilaJobCreationDraft
    init(_ rascunho: FrilaJobCreationDraft) { self.rascunho = rascunho }
}

private struct RelogioDoEstudio: Relogio {
    let agora: Date
}

/// Enxerto do estúdio de criação do FrilaLowPhase: o rascunho chega ao `PublicarVagaViewModel` e
/// publica pelo mesmo caminho do app, sem campo novo.
@MainActor
@Suite("Enxerto do estúdio de criação (FrilaLowPhase)")
struct EstudioDeVagaTests {
    private let agora = Date(timeIntervalSince1970: 1_800_000_000)
    private let funcao = Funcao(id: UUID(uuidString: "20000000-0000-0000-0000-000000000001")!, nome: "Garçom", categoria: "Salão")

    private func estabelecimento() throws -> Estabelecimento {
        Estabelecimento(
            id: UUID(uuidString: "30000000-0000-0000-0000-000000000001")!, nome: "Bistrô Ipê", tipo: .foodService,
            endereco: "CLS 405, Asa Sul, Brasília - DF", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997)
        )
    }

    private func formulario(publicar: @escaping @Sendable (PublicacaoVaga) async throws -> VagaPublicada) throws -> FormularioEstudioDeVaga {
        let fixo = agora
        let vaga = PublicarVagaViewModel(estabelecimento: try estabelecimento(), funcoes: [funcao], fila: FilaDoEstudio(), agora: { fixo }, publicar: publicar)
        return FormularioEstudioDeVaga(vaga: vaga, agora: { fixo })
    }

    private func rascunhoCompleto(_ formulario: FormularioEstudioDeVaga) -> FrilaJobCreationDraft {
        var rascunho = formulario.rascunhoInicial
        rascunho.role = "garcom"
        rascunho.shiftDate = FrilaJobShiftFormat.dateLabel(agora.addingTimeInterval(2 * 86_400))
        rascunho.startTime = "18:00"
        rascunho.endTime = "02:00"
        rascunho.payPerPositionCents = 14_000
        rascunho.positionsCount = 2
        rascunho.mealIncluded = true
        rascunho.contactPerson = "Renata no balcão"
        rascunho.dressCode = "Camisa preta"
        return rascunho
    }

    @Test("Rascunho inicial traz a casa, o endereço dela e o valor por turno")
    func rascunhoInicial() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        let rascunho = formulario.rascunhoInicial
        #expect(rascunho.client == "Bistrô Ipê")
        #expect(rascunho.address == "CLS 405, Asa Sul, Brasília - DF")
        #expect(rascunho.paymentMode == .perShift)
        #expect(rascunho.role.isEmpty)
        #expect(rascunho.payPerPositionCents == 0)
        // O horário padrão do app (daqui a 3 h, por 3 h) já vem marcado, no passo de 30 min da roleta.
        #expect(rascunho.shiftDate == FrilaJobShiftFormat.dateLabel(agora.addingTimeInterval(3 * 3_600)))
        #expect(rascunho.startTime == FormularioEstudioDeVaga.relogio(de: agora.addingTimeInterval(3 * 3_600)).fieldLabel)
        #expect(FrilaJobShiftFormat.durationMinutes(start: rascunho.startTime, end: rascunho.endTime) == 180)
    }

    @Test("Rascunho inicial traz o que o view model já guarda: função, valor, responsável e turno")
    func rascunhoInicialPreenchido() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        let vaga = formulario.vaga
        vaga.funcaoID = funcao.id
        vaga.valorTexto = "14000"
        vaga.posicoesTexto = "3"
        vaga.responsavelLocal = "Gerente de Teste"
        vaga.traje = "Camisa preta"
        vaga.refeicao = true
        vaga.inicio = agora.addingTimeInterval(30 * 3_600)
        vaga.fim = vaga.inicio.addingTimeInterval(8 * 3_600)
        let rascunho = formulario.rascunhoInicial
        #expect(rascunho.role == "Garçom")
        #expect(rascunho.roleOrigin == .catalog)
        #expect(rascunho.payPerPositionCents == 14_000)
        #expect(rascunho.positionsCount == 3)
        #expect(rascunho.totalBudgetCents == 42_000)
        #expect(rascunho.contactPerson == "Gerente de Teste")
        #expect(rascunho.dressCode == "Camisa preta")
        #expect(rascunho.mealIncluded)
        #expect(FrilaJobFormSection.firstIncomplete(in: rascunho) == nil)
        // Ida e volta: o rascunho pré-preenchido devolve ao view model o mesmo período.
        let periodo = try #require(formulario.periodo(de: rascunho))
        #expect(periodo.fim.timeIntervalSince(periodo.inicio) == 8 * 3_600)
        #expect(abs(periodo.inicio.timeIntervalSince(vaga.inicio)) < 15 * 60)
    }

    @Test("Hora do view model cai na opção mais próxima da roleta de 30 minutos")
    func relogioNoPassoDaRoleta() {
        let calendario = FrilaShiftCalendar.brasilia
        func data(_ hora: Int, _ minuto: Int) -> Date {
            calendario.date(bySettingHour: hora, minute: minuto, second: 0, of: agora)!
        }
        #expect(FormularioEstudioDeVaga.relogio(de: data(18, 0)).fieldLabel == "18:00")
        #expect(FormularioEstudioDeVaga.relogio(de: data(18, 10)).fieldLabel == "18:00")
        #expect(FormularioEstudioDeVaga.relogio(de: data(18, 20)).fieldLabel == "18:30")
        #expect(FormularioEstudioDeVaga.relogio(de: data(23, 50)).fieldLabel == "00:00")
    }

    @Test("Hora arredondada que cruza a meia-noite leva a data do turno ao dia seguinte (Loki, #498)")
    func relogioCruzaMeiaNoite() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        let calendario = FrilaShiftCalendar.brasilia
        let vaga = formulario.vaga
        let dia = try #require(calendario.date(byAdding: .day, value: 2, to: calendario.startOfDay(for: agora)))
        vaga.inicio = try #require(calendario.date(bySettingHour: 23, minute: 50, second: 0, of: dia))
        vaga.fim = vaga.inicio.addingTimeInterval(6 * 3_600)
        let rascunho = formulario.rascunhoInicial
        let diaSeguinte = try #require(calendario.date(byAdding: .day, value: 1, to: dia))
        #expect(rascunho.shiftDate == FrilaJobShiftFormat.dateLabel(diaSeguinte, calendar: calendario))
        #expect(rascunho.startTime == "00:00")
        #expect(rascunho.endTime == "06:00")
        // Ida e volta: o período reconstruído fica a 10 minutos do original, no dia certo.
        let periodo = try #require(formulario.periodo(de: rascunho))
        #expect(abs(periodo.inicio.timeIntervalSince(vaga.inicio)) <= 10 * 60)
        #expect(periodo.fim.timeIntervalSince(periodo.inicio) == 6 * 3_600)
        // 23:40 arredonda para baixo e fica no mesmo dia.
        vaga.inicio = try #require(calendario.date(bySettingHour: 23, minute: 40, second: 0, of: dia))
        #expect(formulario.rascunhoInicial.shiftDate == FrilaJobShiftFormat.dateLabel(dia, calendar: calendario))
        #expect(formulario.rascunhoInicial.startTime == "23:30")
    }

    @Test("B-124: no Estúdio, o valor por turno fora da faixa só avisa, e a vaga é publicada com ele", arguments: [
        (49, "Valor muito baixo."), (2_001, "Valor muito alto, confira."),
    ])
    func valorForaDaFaixaNoEstudioSoAvisa(reais: Int, aviso: String) async throws {
        let enviados = ValoresPublicados()
        let formulario = try formulario { publicacao in
            await enviados.guardar(publicacao.valor.centavos)
            return VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }
        var rascunho = rascunhoCompleto(formulario)
        rascunho.payPerPositionCents = reais * 100

        #expect(rascunho.avisoDoValor == aviso)
        #expect(FrilaJobFormSection.firstIncomplete(in: rascunho) == nil, "o aviso não deixa o formulário incompleto")

        let resultado = await formulario.publicar(rascunho)

        #expect(resultado == .published)
        #expect(await enviados.centavos == [reais * 100])
    }

    enum Gesto: Sendable {
        case digitar(String), apagar, selecionar(Int, Int), selecionarTudo, colar(String)
    }

    struct Caso: CustomTestStringConvertible, Sendable {
        let testDescription: String
        var antes = 14_000
        let gestos: [Gesto]
        let centavos: Int
    }

    // "R$ 140,00": o "1" está na posição 3, o "4" na 4 e o "0" na 5.
    nonisolated static let casos: [Caso] = [
        Caso(testDescription: "digitar pelo fim", antes: 0, gestos: [.digitar("17850")], centavos: 17_850),
        Caso(testDescription: "apagar sem seleção tira o último", gestos: [.apagar], centavos: 1_400),
        Caso(testDescription: "selecionar tudo e digitar troca", gestos: [.selecionarTudo, .digitar("5")], centavos: 5),
        Caso(testDescription: "selecionar tudo e apagar zera", gestos: [.selecionarTudo, .apagar], centavos: 0),
        Caso(testDescription: "selecionar um dígito e digitar", gestos: [.selecionar(4, 1), .digitar("9")], centavos: 19_000),
        Caso(testDescription: "selecionar parte e apagar", gestos: [.selecionar(4, 2), .apagar], centavos: 100),
        Caso(testDescription: "colar R$ 178,50", gestos: [.colar("R$ 178,50")], centavos: 17_850),
        Caso(testDescription: "colar com espaço inseparável", gestos: [.colar("R$\u{00A0}178,50")], centavos: 17_850),
        Caso(testDescription: "colar 178,50", gestos: [.colar("178,50")], centavos: 17_850),
        Caso(testDescription: "colar 178.50", gestos: [.colar("178.50")], centavos: 17_850),
        Caso(testDescription: "colar 1.500", gestos: [.colar("1.500")], centavos: 150_000),
        Caso(testDescription: "colar 1500", gestos: [.colar("1500")], centavos: 150_000),
        Caso(testDescription: "colar 200", gestos: [.colar("200")], centavos: 20_000),
        Caso(testDescription: "colar o máximo", gestos: [.colar("R$ 999.999,99")], centavos: 99_999_999),
        Caso(testDescription: "colar acima do máximo não muda", gestos: [.colar("R$ 1.000.000,00")], centavos: 14_000),
        Caso(testDescription: "colar número que não cabe num inteiro não muda", gestos: [.colar("99999999999999999999")], centavos: 14_000),
        Caso(testDescription: "colar letras não muda", gestos: [.colar("cento e oitenta")], centavos: 14_000),
        Caso(testDescription: "colar dois números não muda", gestos: [.colar("100 200")], centavos: 14_000),
        Caso(testDescription: "colar negativo não muda", gestos: [.colar("-50")], centavos: 14_000),
        Caso(testDescription: "colar 1,500 não é um valor", gestos: [.colar("1,500")], centavos: 14_000),
        Caso(testDescription: "digitar além do máximo é ignorado", antes: 99_999_999, gestos: [.digitar("9")], centavos: 99_999_999),
        Caso(testDescription: "rascunho antigo acima do máximo é o mesmo número", antes: 3_000_000_000, gestos: [], centavos: 3_000_000_000),
        Caso(testDescription: "rascunho antigo não cresce", antes: 3_000_000_000, gestos: [.digitar("1")], centavos: 3_000_000_000),
        Caso(testDescription: "rascunho antigo pode ser apagado", antes: 3_000_000_000, gestos: [.apagar], centavos: 300_000_000),
    ]

    @Test("No campo do valor, o que se mostra, o total e o que se envia são o mesmo número", arguments: casos)
    func campoDoValor(caso: Caso) async throws {
        let enviados = ValoresPublicados()
        let formulario = try formulario { publicacao in
            await enviados.guardar(publicacao.valor.centavos)
            return VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }
        let caixa = CaixaDoRascunho(rascunhoCompleto(formulario))
        caixa.rascunho.payPerPositionCents = caso.antes
        caixa.rascunho.recalculateTotalBudget()
        let tela = try #require(CampoDoValorEmJanela(Binding(
            get: { caixa.rascunho.valorDigitado }, set: { caixa.rascunho.valorDigitado = $0 }
        )))
        defer { tela.fechar() }

        for gesto in caso.gestos {
            switch gesto {
            case let .digitar(digitos): for digito in digitos { tela.tecla(String(digito)) }
            case .apagar: tela.tecla("")
            case let .selecionar(inicio, tamanho): tela.selecionar(inicio, tamanho)
            case .selecionarTudo: tela.selecionarTudo()
            case let .colar(texto): tela.colar(texto)
            }
        }

        #expect(tela.campo.text == CampoValorVaga.formatarCentavos(caso.centavos))
        #expect(caixa.rascunho.payPerPositionCents == caso.centavos)
        #expect(caixa.rascunho.totalBudgetCents == caso.centavos * 2)
        if caso.centavos > 0 {
            #expect(await formulario.publicar(caixa.rascunho) == .published)
            #expect(await enviados.centavos == [caso.centavos])
        }
    }

    @Test("O valor aparece com ponto de milhar e não dá a volta num inteiro de 32 bits")
    func formatoDoValor() {
        #expect(CampoValorVaga.formatarCentavos(500_000) == "R$\u{00A0}5.000,00")
        #expect(CampoValorVaga.formatarCentavos(99_999_999) == "R$\u{00A0}999.999,99")
        #expect(CampoValorVaga.formatarCentavos(300_000_000_000) == "R$\u{00A0}3.000.000.000,00")
    }

    @Test("Os centavos digitados chegam iguais ao aviso, ao total, à prévia e à publicação")
    func centavosDigitados() async throws {
        let enviados = ValoresPublicados()
        let formulario = try formulario { publicacao in
            await enviados.guardar(publicacao.valor.centavos)
            return VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }
        var rascunho = rascunhoCompleto(formulario)
        rascunho.positionsCount = 2

        rascunho.valorDigitado = "17850"

        #expect(rascunho.payPerPositionCents == 17_850)
        #expect(rascunho.totalBudgetCents == 35_700)
        #expect(rascunho.avisoDoValor == nil)
        #expect(rascunho.toOpportunityItem().payPerPositionCents == 17_850)
        #expect(rascunho.toOpportunityItem().totalBudgetCents == 35_700)
        #expect(await formulario.publicar(rascunho) == .published)
        #expect(await enviados.centavos == [17_850])
        #expect(formulario.rascunhoInicial.payPerPositionCents == 17_850, "voltar à tela mantém o que a casa digitou")
    }

    @Test("Campo vazio não é valor, e qualquer valor digitado só avisa, sem derrubar a conta")
    func valorVazioEForaDaFaixa() throws {
        var rascunho = rascunhoCompleto(try formulario { _ in throw ErroDaApi(codigo: .desconhecido) })

        rascunho.valorDigitado = ""
        #expect(!rascunho.hasValue)
        #expect(rascunho.avisoDoValor == nil)
        #expect(FrilaJobFormSection.missingFields(in: rascunho) == [.value])

        rascunho.valorDigitado = "4999"
        #expect(rascunho.avisoDoValor == AvisoDoValorDaDiaria.muitoBaixo)
        #expect(rascunho.hasValue)

        rascunho.valorDigitado = "200001"
        #expect(rascunho.avisoDoValor == AvisoDoValorDaDiaria.muitoAlto)

        rascunho.positionsCount = 3
        rascunho.valorDigitado = "9000000000000000000"
        #expect(rascunho.totalBudgetCents == .max)
    }

    @Test("B-124: dentro da faixa e no valor por hora o Estúdio não avisa nada")
    func estudioSemAviso() throws {
        var rascunho = rascunhoCompleto(try formulario { _ in throw ErroDaApi(codigo: .desconhecido) })
        for reais in [0, 50, 140, 2_000] {
            rascunho.payPerPositionCents = reais * 100
            #expect(rascunho.avisoDoValor == nil, "\(reais)")
        }
        rascunho.paymentMode = .hourly
        rascunho.payPerPositionCents = 1_000
        rascunho.rateHourly = 20
        #expect(rascunho.avisoDoValor == nil)
    }

    @Test("Sem rede a publicação fica na fila: não é erro nem celebração")
    func publicacaoSemRedeFicaNaFila() async throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .semRede) }
        let resultado = await formulario.publicar(rascunhoCompleto(formulario))
        #expect(resultado == .queued)
        #expect(formulario.vaga.publicacaoPendente != nil)
        #expect(formulario.vaga.mensagemErro == nil)
        #expect(formulario.vaga.mostraAvisoPublicacaoContinua)
        #expect(formulario.vaga.textoAoFechar == TextosPublicarVaga.voltar)
    }

    @Test("Erro do servidor volta como falha com a mensagem do app")
    func erroDoServidor() async throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        let resultado = await formulario.publicar(rascunhoCompleto(formulario))
        #expect(resultado == .failed(TextosPublicarVaga.erroPublicar))
        // Erro genérico não é recusa definitiva: a publicação fica pendente para "Tentar novamente".
        #expect(formulario.vaga.publicacaoPendente != nil)
        #expect(formulario.vaga.mensagemErro == TextosPublicarVaga.erroPublicar)
    }

    @Test("Sincronizar acompanha o rascunho: a seleção volta a urgência quando o início fica perto (MS-RF01)")
    func sincronizarAjustaOModo() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        var rascunho = rascunhoCompleto(formulario)
        formulario.sincronizar(rascunho)
        #expect(formulario.vaga.selecaoDisponivel)
        formulario.vaga.modo = .selecao
        #expect(formulario.vaga.prazoDeEscolha != nil)
        rascunho.shiftDate = FrilaJobShiftFormat.dateLabel(agora)
        rascunho.startTime = FormularioEstudioDeVaga.relogio(de: agora.addingTimeInterval(4 * 3_600)).fieldLabel
        rascunho.endTime = FormularioEstudioDeVaga.relogio(de: agora.addingTimeInterval(8 * 3_600)).fieldLabel
        formulario.sincronizar(rascunho)
        #expect(!formulario.vaga.selecaoDisponivel)
        #expect(formulario.vaga.modo == .urgencia)
    }

    @Test("Sem quem recebe o profissional, o turno fica incompleto e Publicar leva até ele")
    func turnoExigeQuemRecebe() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        var rascunho = rascunhoCompleto(formulario)
        #expect(FrilaJobFormSection.firstIncomplete(in: rascunho) == nil)
        rascunho.contactPerson = "  "
        #expect(!FrilaJobFormSection.turno.isComplete(rascunho))
        #expect(FrilaJobFormSection.firstIncomplete(in: rascunho) == .turno)
    }

    // MARK: - P-083 G1: Publicar vaga com obrigatório faltando

    @Test("Publicar incompleto indica os campos que faltam, na ordem do formulário (P-083, item 1)")
    func camposQueFaltam() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        // Rascunho inicial: a casa e o horário padrão já vêm; faltam função, quem recebe e valor.
        var rascunho = formulario.rascunhoInicial
        #expect(FrilaJobFormSection.missingFields(in: rascunho) == [.role, .contactPerson, .value])
        rascunho = rascunhoCompleto(formulario)
        #expect(FrilaJobFormSection.missingFields(in: rascunho).isEmpty)
        rascunho.contactPerson = "  "
        #expect(FrilaJobFormSection.missingFields(in: rascunho) == [.contactPerson])
        rascunho.payPerPositionCents = 0
        #expect(FrilaJobFormSection.missingFields(in: rascunho) == [.contactPerson, .value])
        // A lista vazia é o mesmo que "nenhuma seção incompleta".
        #expect((FrilaJobFormSection.firstIncomplete(in: rascunho) == nil) == FrilaJobFormSection.missingFields(in: rascunho).isEmpty)
    }

    @Test("A mensagem de Publicar incompleto é a mesma do Android (#1034)")
    func mensagemDeConfiraCampos() {
        #expect(TextosPublicarVaga.confiraCampos == "Confira os campos indicados.")
    }

    @Test("O horário padrão mostrado conta sem passar pelo seletor (P-083, item 2)")
    func horarioPadraoContaSemSeletor() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioDoEstudio(agora: agora))
        let formulario = try formulario { try await api.publicarVaga($0) }
        var rascunho = formulario.rascunhoInicial
        // Só o que a pessoa precisa escolher: função, valor e quem recebe. Data, Início e Fim ficam como vieram.
        rascunho.role = "garcom"
        rascunho.payPerPositionCents = 14_000
        rascunho.contactPerson = "Renata no balcão"
        #expect(!rascunho.startTime.isEmpty && !rascunho.endTime.isEmpty && !rascunho.shiftDate.isEmpty)
        #expect(FrilaJobFormSection.missingFields(in: rascunho).isEmpty)
        #expect(await formulario.publicar(rascunho) == .published)
        let enviada = try #require(await api.publicacoesRecebidas.first)
        #expect(enviada.periodo.fim.timeIntervalSince(enviada.periodo.inicio) == 3 * 3_600)
    }

    @Test("Valor zero não é valor: a vaga não começa com R$ 0 sem indicação (P-083, item 5)")
    func valorZeroNaoContaComoValor() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        var rascunho = formulario.rascunhoInicial
        #expect(!rascunho.hasValue)
        rascunho.payPerPositionCents = 14_000
        #expect(rascunho.hasValue)
        rascunho.paymentMode = .hourly
        #expect(!rascunho.hasValue)
        rascunho.rateHourly = 20
        #expect(rascunho.hasValue)
    }

    @Test("Rascunho vira os campos do contrato, com o turno que passa da meia-noite")
    func aplicarRascunho() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        formulario.aplicar(rascunhoCompleto(formulario))
        let vaga = formulario.vaga
        #expect(vaga.funcaoID == funcao.id)
        #expect(vaga.fim.timeIntervalSince(vaga.inicio) == 8 * 3_600)
        #expect(vaga.valorCentavos == 14_000)
        #expect(vaga.posicoesTexto == "2")
        #expect(vaga.refeicao)
        #expect(!vaga.transporte)
        #expect(vaga.responsavelLocal == "Renata no balcão")
        #expect(vaga.traje == "Camisa preta")
        #expect(vaga.validar())
    }

    @Test("Função criada no estúdio não existe no contrato e não é enviada")
    func funcaoPersonalizada() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        var rascunho = rascunhoCompleto(formulario)
        rascunho.roleOrigin = .custom
        formulario.aplicar(rascunho)
        #expect(formulario.vaga.funcaoID == nil)
        #expect(!formulario.vaga.validar())
        #expect(formulario.vaga.erros[.funcao] != nil)
    }

    @Test("Rascunho incompleto não chama a rede e devolve o erro da validação do app")
    func validacaoSemRede() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioDoEstudio(agora: agora))
        let formulario = try formulario { try await api.publicarVaga($0) }
        var rascunho = formulario.rascunhoInicial
        rascunho.contactPerson = ""
        let resultado = await formulario.publicar(rascunho)
        #expect(resultado == .failed(formulario.erroDaPublicacao ?? ""))
        #expect(formulario.erroDaPublicacao != nil)
        #expect(await api.chamadasAPublicarVaga == 0)
    }

    @Test("A prévia só trata a casa como de CNPJ quando o documento que o app já tem é um CNPJ")
    func casaComCNPJSoComDocumento() {
        #expect(FrilaOpportunityDetailView.temCNPJ(documento: "12345678000190"))
        #expect(!FrilaOpportunityDetailView.temCNPJ(documento: "12345678901"))
        #expect(!FrilaOpportunityDetailView.temCNPJ(documento: ""), "a leitura da casa não traz o documento")
        #expect(!FrilaOpportunityDetailView.temCNPJ(documento: nil))
    }

    @Test("Valor por hora não existe no contrato: não publica")
    func semValorPorHora() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioDoEstudio(agora: agora))
        let formulario = try formulario { try await api.publicarVaga($0) }
        var rascunho = rascunhoCompleto(formulario)
        rascunho.paymentMode = .hourly
        #expect(await formulario.publicar(rascunho) == .failed(FormularioEstudioDeVaga.semValorPorHora))
        #expect(await api.chamadasAPublicarVaga == 0)
    }

    @Test("Rascunho completo publica pela API em memória")
    func publicaPelaApi() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioDoEstudio(agora: agora))
        let formulario = try formulario { try await api.publicarVaga($0) }
        let resultado = await formulario.publicar(rascunhoCompleto(formulario))
        #expect(resultado == .published)
        #expect(formulario.vaga.resultado != nil)
        #expect(await api.chamadasAPublicarVaga == 1)
        let enviada = try #require(await api.publicacoesRecebidas.first)
        #expect(enviada.funcaoID == funcao.id)
        #expect(enviada.posicoes == 2)
        #expect(enviada.valor.centavos == 14_000)
        #expect(enviada.inclusos.refeicao && enviada.traje == "Camisa preta")
        #expect(enviada.periodo.fim.timeIntervalSince(enviada.periodo.inicio) == 8 * 3_600)
    }

    @Test("Tudo o que a pessoa vê e preenche em Publicar vaga vai no pedido")
    func tudoOQueSeVeVaiNoPedido() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioDoEstudio(agora: agora))
        let formulario = try formulario { try await api.publicarVaga($0) }
        var rascunho = rascunhoCompleto(formulario)
        rascunho.address = "SQS 308, Bloco A"
        rascunho.transportIncluded = true
        rascunho.bringOwnMaterial = true
        // O que o app acrescenta às etapas: o modo da vaga e "Mais opções".
        formulario.vaga.modo = .selecao
        formulario.vaga.participaRateioOuNao = true
        formulario.vaga.observacoes = "Traga avental."
        formulario.vaga.alertaAntecedenciaMinutos = 120

        #expect(await formulario.publicar(rascunho) == .published)
        let enviada = try #require(await api.publicacoesRecebidas.first)
        let casa = try estabelecimento()
        #expect(enviada.estabelecimentoID == casa.id)
        #expect(rascunho.client == casa.nome, "o nome mostrado é o da casa do pedido")
        #expect(enviada.funcaoID == funcao.id)
        #expect(enviada.local == "SQS 308, Bloco A")
        #expect(enviada.periodo == (try Periodo(inicio: formulario.vaga.inicio, fim: formulario.vaga.fim)))
        #expect(enviada.inclusos == Inclusos(refeicao: true, transporte: true, exigeMaterialProprio: true))
        #expect(enviada.responsavelLocal == "Renata no balcão")
        #expect(enviada.traje == "Camisa preta")
        #expect(enviada.valor.centavos == 14_000)
        #expect(enviada.posicoes == 2)
        #expect(enviada.modo == .selecao)
        #expect(enviada.participaRateio == true)
        #expect(enviada.observacoes == "Traga avental.")
        #expect(enviada.alertaAntecedenciaMinutos == 120)
    }

    @Test("Nenhum controle do formulário muda um campo que não é enviado")
    func controleSemEnvioNaoExiste() throws {
        let telas = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appending(path: "Sources/Apresentacao")
        func ler(_ caminho: String) throws -> String { try String(contentsOf: telas.appending(path: caminho), encoding: .utf8) }
        let formulario = try ler("DesignSystem/Componentes/FrilaJobFormSections.swift") + ler("DesignSystem/Componentes/FrilaJobShiftPickers.swift")
        let mudados = Set(formulario.matches(of: #/\$draft\.(\w+)|\bdraft\.(\w+) = /#).compactMap { ($0.output.1 ?? $0.output.2).map(String.init) })
        #expect(mudados.isSuperset(of: ["role", "address", "startTime", "valorDigitado", "positionsCount"]), "a leitura do código achou os campos")

        // `aplicar` copia para o pedido; `periodo` lê a data e os horários para ele.
        let ponte = try ler("Fluxos/Contratante/Estudio/FormularioEstudioDeVaga.swift")
        let aplicar = try #require(ponte.firstMatch(of: #/(?s)func aplicar\(.*?func sincronizar\(/#)).output
        let periodo = try #require(ponte.firstMatch(of: #/(?s)func periodo\(de.*?var erroDaPublicacao/#)).output
        let enviados = Set((aplicar + periodo).matches(of: #/rascunho\.(\w+)/#).map { String($0.output.1) })
        #expect(mudados.subtracting(enviados).sorted() == [], "a tela oferece e o app não envia")
    }

    @Test("As roletas de Publicar vaga só oferecem categoria e função do servidor")
    func roletaSemNovaFuncao() {
        func roletas(permiteCriar: Bool) -> [FrilaWheelItem] {
            let seletor = FrilaCoupledRolePicker(selectedRole: .constant(""), selectedRoleOrigin: .constant(.catalog), permiteCriar: permiteCriar)
            return seletor.categoryWheelItems + seletor.roleWheelItems
        }
        #expect(roletas(permiteCriar: true).filter(\.isAction).map(\.title) == ["Nova categoria", "Nova função"])
        #expect(roletas(permiteCriar: false).filter(\.isAction).isEmpty)
    }

    @Test("As roletas passam a usar as funções do servidor, agrupadas pela categoria")
    func catalogoDoServidor() throws {
        let formulario = try formulario { _ in throw ErroDaApi(codigo: .desconhecido) }
        formulario.vaga.funcoes = [
            funcao,
            Funcao(id: UUID(), nome: "Bartender", categoria: "Bar"),
            Funcao(id: UUID(), nome: "Cumim", categoria: "Salão")
        ]
        formulario.usarFuncoesNoCatalogo()
        #expect(FrilaRoleCatalog.categories.map(\.name) == ["Salão", "Bar"])
        #expect(FrilaRoleCatalog.roles(inCategoryID: "Salão").map(\.name) == ["Garçom", "Cumim"])
        #expect(FrilaRoleCatalog.match("garcom")?.id == funcao.id.uuidString)
    }
}
