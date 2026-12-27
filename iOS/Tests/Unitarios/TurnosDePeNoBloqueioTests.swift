import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private final class ApiDosTurnosDePe: ApiClienteEncaminhador, @unchecked Sendable {
    var meus: [Turno] = []
    var casas: [EstabelecimentoDaConta] = []
    var porCasa: [UUID: [Turno]] = [:]
    var falha: ErroDaApi?
    var demora: Duration?
    var descartados = 0
    var casasDescartadas = 0

    override func meusTurnos() async throws -> [Turno] {
        if let demora { try await Task.sleep(for: demora) }
        if let falha { throw falha }
        return meus
    }

    override func meusEstabelecimentos() async throws -> [EstabelecimentoDaConta] { casas }

    override func meusTurnosConferidos() async throws -> ListaConferida<Turno> {
        ListaConferida(try await meusTurnos(), descartados: descartados)
    }

    override func turnosDaCasaConferidos(estabelecimentoID: UUID) async throws -> ListaConferida<Turno> {
        ListaConferida(try await turnosDaCasa(estabelecimentoID: estabelecimentoID), descartados: descartados)
    }

    override func meusEstabelecimentosConferidos() async throws -> ListaConferida<EstabelecimentoDaConta> {
        ListaConferida(casas, descartados: casasDescartadas)
    }

    override func turnosDaCasa(estabelecimentoID: UUID) async throws -> [Turno] {
        guard let turnos = porCasa[estabelecimentoID] else { throw ErroDaApi(codigo: .semRede) }
        return turnos
    }
}

@Suite("Turnos confirmados no aviso do bloqueio")
struct TurnosDePeNoBloqueioTests {
    private let agora = Date(timeIntervalSince1970: 1_800_000_000)

    private func modelo() async throws -> Turno {
        try #require(try await ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge).meusTurnos().first)
    }

    /// Um turno com o mesmo alvo do modelo, começando daqui a `inicio` horas e durando 6.
    private func turno(
        _ modelo: Turno, inicio: Double, estado: EstadoPosicao? = .confirmada,
        checkin: Presenca? = nil, checkout: Presenca? = nil
    ) throws -> Turno {
        let comeco = agora.addingTimeInterval(inicio * 3600)
        let vaga = VagaResumo(
            id: UUID(), funcao: modelo.vaga.funcao, local: modelo.vaga.local,
            regiaoAdministrativa: modelo.vaga.regiaoAdministrativa,
            periodo: try Periodo(inicio: comeco, fim: comeco.addingTimeInterval(6 * 3600)), valor: modelo.vaga.valor
        )
        return Turno(
            id: UUID(), posicaoID: UUID(), vaga: vaga, contraparte: modelo.contraparte,
            contatoVisivelAte: nil, aCaminhoEm: nil, checkin: checkin, checkout: checkout,
            verificacao: modelo.verificacao, valorAcordado: modelo.valorAcordado, podeAvaliar: false,
            contato: nil, estado: estado, avaliacao: nil, avaliacaoInformada: true, cancelamento: nil,
            avaliacaoLidaEm: nil
        )
    }

    @Test("Contam os confirmados sem saída que ainda não terminaram; o resto não")
    func quaisContam() async throws {
        let modelo = try await modelo()
        let saida = Presenca(instante: agora, distanciaMetros: nil)
        let porVir = try turno(modelo, inicio: 48)
        let emAndamento = try turno(modelo, inicio: -1, checkin: saida)
        let fora = [
            try turno(modelo, inicio: 48, estado: .cancelada),
            try turno(modelo, inicio: 48, estado: nil),
            try turno(modelo, inicio: -2, checkin: saida, checkout: saida),
            try turno(modelo, inicio: -30),
        ]

        let marcados = TurnoDePe.com(modelo.contraparte.id, em: [porVir, emAndamento] + fora, agora: agora)

        #expect(marcados.map(\.id) == [porVir.id, emAndamento.id])
        #expect(marcados.map { $0.daParaCancelar(agora: agora) } == [true, false])
        #expect(TurnoDePe.com(UUID(), em: [porVir], agora: agora).isEmpty, "turno com outra parte não entra")
    }

    @Test("Do lado do profissional: os turnos da conta, do mais próximo ao mais distante")
    func ladoDoProfissional() async throws {
        let modelo = try await modelo()
        let api = ApiDosTurnosDePe()
        let depois = try turno(modelo, inicio: 72)
        let antes = try turno(modelo, inicio: 24)
        api.meus = [depois, antes]

        let leitura = await LeituraDosTurnosDePe.ler(alvo: Alvo(modelo.contraparte), api: api, agora: agora)

        #expect(leitura.turnos.map(\.id) == [antes.id, depois.id])
        #expect(leitura.completa)
        #expect(leitura.pedeAviso)
    }

    @Test("Sem turno e com tudo lido, a confirmação é a de sempre")
    func semTurno() async throws {
        let modelo = try await modelo()
        let leitura = await LeituraDosTurnosDePe.ler(alvo: Alvo(modelo.contraparte), api: ApiDosTurnosDePe(), agora: agora)
        #expect(!leitura.pedeAviso)
    }

    @Test("Leitura que falha ou passa do prazo dá o aviso geral, sem lista")
    func falhaOuDemora() async throws {
        let modelo = try await modelo()
        let semRede = ApiDosTurnosDePe()
        semRede.falha = ErroDaApi(codigo: .semRede)
        let lenta = ApiDosTurnosDePe()
        lenta.meus = [try turno(modelo, inicio: 24)]
        lenta.demora = .seconds(30)

        for api in [semRede, lenta] {
            let leitura = await LeituraDosTurnosDePe.ler(
                alvo: Alvo(modelo.contraparte), api: api, agora: agora, prazo: .milliseconds(100)
            )
            #expect(leitura.turnos.isEmpty)
            #expect(!leitura.completa)
            #expect(leitura.pedeAviso)
        }
    }

    @Test("Do lado da casa: procura em todas as casas e avisa quando uma não respondeu")
    func ladoDaCasa() async throws {
        let api = ApiClienteEmMemoria(cenario: .painelContratante)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let marcado = try #require(try await api.turnosDaCasa(estabelecimentoID: casa.id).first)
        let outra = EstabelecimentoDaConta(id: UUID(), nome: "Casa da Praça", papel: casa.papel, tipo: casa.tipo, reputacao: casa.reputacao)
        let duas = ApiDosTurnosDePe()
        duas.casas = [casa, outra]
        duas.porCasa = [casa.id: [marcado]]

        let leitura = await LeituraDosTurnosDePe.ler(
            alvo: Alvo(marcado.contraparte), api: duas, agora: marcado.vaga.periodo.inicio.addingTimeInterval(-3600)
        )

        #expect(marcado.contraparte.tipo == .profissional)
        #expect(leitura.turnos.map(\.id) == [marcado.id])
        #expect(leitura.turnos.map(\.casa) == [casa.nome])
        #expect(!leitura.completa, "a segunda casa não respondeu")
    }

    @Test("Item descartado numa resposta é leitura incompleta, mesmo sem nenhum turno à mostra")
    func itemDescartado() async throws {
        let modelo = try await modelo()
        let doProfissional = ApiDosTurnosDePe()
        doProfissional.descartados = 1
        let pro = await LeituraDosTurnosDePe.ler(alvo: Alvo(modelo.contraparte), api: doProfissional, agora: agora)
        #expect(!pro.completa)
        #expect(pro.pedeAviso)

        let api = ApiClienteEmMemoria(cenario: .painelContratante)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let marcado = try #require(try await api.turnosDaCasa(estabelecimentoID: casa.id).first)
        for (turnos, casas) in [(1, 0), (0, 1)] {
            let daCasa = ApiDosTurnosDePe()
            daCasa.casas = [casa]
            daCasa.porCasa = [casa.id: [marcado]]
            daCasa.descartados = turnos
            daCasa.casasDescartadas = casas
            let leitura = await LeituraDosTurnosDePe.ler(
                alvo: Alvo(marcado.contraparte), api: daCasa, agora: marcado.vaga.periodo.inicio.addingTimeInterval(-3600)
            )
            #expect(leitura.turnos.map(\.id) == [marcado.id], "o que veio inteiro segue à mostra")
            #expect(!leitura.completa)
        }
    }

    @Test("Os textos são os da web, com o período e a casa no lugar")
    func textos() async throws {
        let modelo = try await modelo()
        let marcado = TurnoDePe(turno: modelo, casa: "Casa da Praça")
        #expect(
            TextosDoAvisoDeTurno.turno(marcado, alvo: .estabelecimento, periodo: "P", daParaCancelar: true)
                == "Você tem um turno confirmado com esta casa: P. Ele continua valendo e acontece normalmente, mesmo com o bloqueio."
        )
        #expect(
            TextosDoAvisoDeTurno.turno(marcado, alvo: .profissional, periodo: "P", daParaCancelar: false)
                == "O turno deste profissional na casa Casa da Praça já está em andamento: P. Ele continua normalmente, mesmo com o bloqueio."
        )
        #expect(TextosDoAvisoDeTurno.maisTurnos(2) == "Outros turnos confirmados depois desses: 2.")
        // Pedido 50 do Jurídico, palavra por palavra.
        #expect(
            TextosDoAvisoDeTurno.comoCancelar(.estabelecimento)
                == #"Se você não quer fazer um turno que ainda não começou, toque em "Cancelar turno", aqui ou na tela do turno, antes ou depois de bloquear. Com menos de 24 horas do início, conta como falta. Se for por assédio, ameaça, discriminação ou risco, peça a revisão da falta em suporte@frilabr.com."#
        )
        #expect(
            TextosDoAvisoDeTurno.comoCancelar(.profissional)
                == #"Se não quer um turno que ainda não começou, toque em "Cancelar posição", aqui ou na tela do turno, antes ou depois de bloquear. Isso cancela só o turno deste profissional. Os outros confirmados da vaga não mudam."#
        )
    }
}
