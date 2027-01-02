import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Relógio que o teste avança: o atraso e a tolerância dependem do instante.
private final class RelogioDeTeste: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var _agora: Date
    init(_ agora: Date) { _agora = agora }
    var agora: Date { trava.withLock { _agora } }
    func avancar(para instante: Date) { trava.withLock { _agora = instante } }
}

private actor Contador {
    private(set) var valor = 0
    /// Soma um e devolve o total, numa passada só: é o número de ordem da chamada.
    @discardableResult
    func somar() -> Int {
        valor += 1
        return valor
    }
}

/// Segura uma resposta até o teste liberar: é como uma leitura lenta chega depois de uma ação.
private actor Portao {
    private var aberto = false
    private var esperando: [CheckedContinuation<Void, Never>] = []

    func esperar() async {
        guard !aberto else { return }
        await withCheckedContinuation { esperando.append($0) }
    }

    func abrir() {
        aberto = true
        esperando.forEach { $0.resume() }
        esperando = []
    }
}

private let hora: TimeInterval = 3_600
private let minuto: TimeInterval = 60
private let agoraDoTeste = Date(timeIntervalSince1970: 1_800_000_000)

/// O dublê com uma vaga de quatro horas publicada pela casa e um turno confirmado nela, e o view
/// model lendo o painel dessa casa.
@MainActor
private struct Cena {
    let api: ApiClienteEmMemoria
    let relogio: RelogioDeTeste
    let viewModel: AcompanhamentoViewModel
    let mudancas: Contador
    let casaID: UUID
    let vagaID: UUID
    let turnoID: UUID
    let posicaoID: UUID
    let inicio: Date

    var fim: Date { inicio.addingTimeInterval(4 * hora) }

    static func montar(emHoras horas: Double = 2) async throws -> Cena {
        let relogio = RelogioDeTeste(agoraDoTeste)
        let api = ApiClienteEmMemoria(cenario: .contratante, relogio: relogio)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let funcao = try #require(try await api.funcoes().first)
        let inicio = agoraDoTeste.addingTimeInterval(horas * hora)
        let vagaID = try await api.publicarVaga(PublicacaoVaga(
            estabelecimentoID: casa.id, funcaoID: funcao.id,
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * hora)),
            local: "CLS 405, Asa Sul, Brasília - DF", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997), valor: Dinheiro(centavos: 12000),
            posicoes: 1, inclusos: Inclusos(refeicao: true, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", chave: UUID()
        )).vagaID
        let candidatura = try await api.candidatar(vagaID: vagaID)
        let mudancas = Contador()
        let viewModel = AcompanhamentoViewModel(
            api: api, estabelecimentoID: casa.id, agora: { relogio.agora }, aoMudar: { await mudancas.somar() }
        )
        return Cena(
            api: api, relogio: relogio, viewModel: viewModel, mudancas: mudancas, casaID: casa.id, vagaID: vagaID,
            turnoID: try #require(candidatura.turnoID), posicaoID: try #require(candidatura.posicaoID), inicio: inicio
        )
    }

    /// O turno como o view model o lê agora.
    func turno() throws -> TurnoAcompanhado {
        try #require(viewModel.turno(turnoID: turnoID))
    }

    /// Check-in sem localização no início do turno: manual, esperando a confirmação da casa.
    func checkinManual() async throws {
        relogio.avancar(para: inicio)
        _ = try await api.fazerCheckin(turnoID: turnoID, distanciaMetros: nil, registradoEm: inicio)
    }

    /// A posição como o servidor (o dublê) a guarda agora, fora do view model.
    func estadoNoServidor() async throws -> EstadoPosicao {
        let periodo = try Periodo(inicio: agoraDoTeste.addingTimeInterval(-hora), fim: agoraDoTeste.addingTimeInterval(120 * hora))
        let painel = try await api.painelEstabelecimento(id: casaID, periodo: periodo)
        return try #require(painel.vagas.flatMap(\.posicoes).first { $0.id == posicaoID }).estado
    }

    func carregarAos(_ minutos: Double) async {
        relogio.avancar(para: inicio.addingTimeInterval(minutos * minuto))
        await viewModel.carregar()
    }
}

/// Um painel montado à mão, para os casos em que a resposta da API é o que se quer controlar.
private enum PainelDeTeste {
    static let casa = UUID(uuidString: "30000000-0000-0000-0000-000000000001")!
    static let turnoID = UUID(uuidString: "60000000-0000-0000-0000-000000000001")!
    static let posicaoID = UUID(uuidString: "50000000-0000-0000-0000-000000000001")!
    static let ana = PerfilPublico(
        id: UUID(uuidString: "80000000-0000-0000-0000-000000000001")!, tipo: .profissional, nome: "Ana Cunha",
        reputacao: Reputacao(positivas: 7, total: 7, taxaComparecimento: 1, turnosConsiderados: 7, turnosRealizados: 7)
    )

    static func vaga(
        id: UUID = UUID(), inicioEm deslocamento: TimeInterval = -20 * minuto, alerta: Bool = false, posicoes: [PosicaoNoPainel] = [],
        origem: OrigemVaga? = nil
    ) throws -> VagaNoPainel {
        let inicio = agoraDoTeste.addingTimeInterval(deslocamento)
        let resumo = VagaResumo(
            id: id, funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * hora)), valor: Dinheiro(centavos: 12000),
            origem: origem
        )
        return VagaNoPainel(vaga: resumo, modo: .urgencia, estado: .publicada, alertaVagaVazia: alerta, candidatosPendentes: 0, posicoes: posicoes)
    }

    static func posicao(verificacao: Verificacao = .pendente, emAtraso: Bool = false, aCaminhoEm: Date? = nil) -> PosicaoNoPainel {
        PosicaoNoPainel(
            id: posicaoID, estado: .confirmada, profissional: ana, turnoID: turnoID, verificacao: verificacao,
            emAtraso: emAtraso, aCaminhoEm: aCaminhoEm
        )
    }

    /// Um turno com check-in manual pendente (`pendente: true`) ou em atraso.
    static func painel(
        pendente: Bool = false, emAtraso: Bool = false, aCaminhoEm: Date? = nil, verificacao: Verificacao = .pendente,
        origem: OrigemVaga? = nil
    ) throws -> Painel {
        Painel(
            estabelecimentoID: casa,
            vagas: [try vaga(posicoes: [posicao(verificacao: verificacao, emAtraso: emAtraso, aCaminhoEm: aCaminhoEm)], origem: origem)],
            checkinsPendentes: pendente ? [turnoID] : []
        )
    }

    static let confirmado = ResultadoRegistro(
        turnoID: turnoID, tipo: .manual, verificacao: .verificado, registradoEm: agoraDoTeste, distanciaMetros: nil
    )
    static let reaberto = ResultadoCancelamento(posicaoID: posicaoID, falta: true, reaberta: true, novaPosicaoID: UUID())
}

@MainActor
@Suite("Acompanhamento do turno pelo contratante (#19)")
struct AcompanhamentoViewModelTests {
    // MARK: Critério 1 — confirmar presença

    @Test("Check-in manual pendente entra na lista de pendentes, com a chegada esperando confirmação")
    func pendenteAparece() async throws {
        let cena = try await Cena.montar()
        await cena.viewModel.carregar()
        #expect(cena.viewModel.pendentes.isEmpty)
        #expect(cena.viewModel.chegada(try cena.turno()) == .aguardando)

        try await cena.checkinManual()
        await cena.viewModel.carregar()

        #expect(cena.viewModel.pendentes.map(\.posicao.turnoID) == [cena.turnoID])
        #expect(cena.viewModel.podeConfirmar(try cena.turno()))
        #expect(cena.viewModel.chegada(try cena.turno()) == .manualPendente)
    }

    @Test("Confirmar presença muda o estado na hora e tira o turno da lista de pendentes")
    func confirmarPresenca() async throws {
        let cena = try await Cena.montar()
        try await cena.checkinManual()
        await cena.viewModel.carregar()

        await cena.viewModel.confirmarPresenca(try cena.turno())

        #expect(cena.viewModel.pendentes.isEmpty)
        #expect(cena.viewModel.chegada(try cena.turno()) == .verificada)
        #expect(!cena.viewModel.podeConfirmar(try cena.turno()))
        #expect(cena.viewModel.resultado == .presencaConfirmada)
        #expect(cena.viewModel.falha == nil)
        #expect(cena.viewModel.emAndamento.isEmpty)
        // Minhas vagas é avisada para reler o painel, e o servidor guardou a confirmação.
        #expect(await cena.mudancas.valor == 1)
        #expect(try await cena.api.confirmarCheckinManual(turnoID: cena.turnoID).verificacao == .verificado)
    }

    @Test("A confirmação vale na tela assim que a chamada responde, sem esperar nova leitura do painel")
    func confirmarSemReler() async throws {
        let leituras = Contador()
        let velho = try PainelDeTeste.painel(pendente: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { await leituras.somar(); return velho },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let turno = try #require(viewModel.pendentes.first)

        await viewModel.confirmarPresenca(turno)

        #expect(viewModel.pendentes.isEmpty)
        #expect(viewModel.turno(turnoID: PainelDeTeste.turnoID)?.posicao.verificacao == .verificado)
        #expect(await leituras.valor == 1)
    }

    @Test("Dois toques em Confirmar presença fazem uma chamada só")
    func confirmarDuasVezes() async throws {
        let chamadas = Contador()
        let velho = try PainelDeTeste.painel(pendente: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { velho },
            confirmar: { _ in
                await chamadas.somar()
                try await Task.sleep(for: .milliseconds(50))
                return PainelDeTeste.confirmado
            },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let turno = try #require(viewModel.pendentes.first)

        async let primeiro: Void = viewModel.confirmarPresenca(turno)
        async let segundo: Void = viewModel.confirmarPresenca(turno)
        _ = await (primeiro, segundo)

        #expect(await chamadas.valor == 1)
        #expect(viewModel.pendentes.isEmpty)
    }

    @Test("Sem rede, o turno continua pendente e a tela mostra a falha")
    func confirmarSemRede() async throws {
        let velho = try PainelDeTeste.painel(pendente: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { velho },
            confirmar: { _ in throw ErroDaApi(codigo: .semRede) },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()

        await viewModel.confirmarPresenca(try #require(viewModel.pendentes.first))

        #expect(viewModel.falha == .api(ErroDaApi(codigo: .semRede)))
        #expect(viewModel.resultado == nil)
        #expect(viewModel.pendentes.count == 1)
        #expect(viewModel.emAndamento.isEmpty)
    }

    @Test("Painel velho: o check-in já estava confirmado ou sumiu, e a tela relê o painel", arguments: [
        CodigoErroAPI.checkinJaConfirmado, .checkinPendente,
    ])
    func confirmarComPainelVelho(codigo: CodigoErroAPI) async throws {
        let leituras = Contador()
        let velho = try PainelDeTeste.painel(pendente: true)
        let novo = try PainelDeTeste.painel(pendente: false)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                await leituras.somar()
                return await leituras.valor == 1 ? velho : novo
            },
            confirmar: { _ in throw ErroDaApi(codigo: codigo) },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()

        await viewModel.confirmarPresenca(try #require(viewModel.pendentes.first))

        #expect(viewModel.falha == .situacaoMudou)
        #expect(viewModel.pendentes.isEmpty)
        #expect(await leituras.valor == 2)
    }

    @Test("Uma leitura que saiu antes da confirmação e chega depois não traz a pendência de volta")
    func leituraAntigaNaoDesfazConfirmacao() async throws {
        let leituras = Contador()
        let portao = Portao()
        let velho = try PainelDeTeste.painel(pendente: true)
        let novo = try PainelDeTeste.painel(verificacao: .verificado)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                switch await leituras.somar() {
                case 1: return velho
                case 2:
                    // Saiu antes da confirmação e só chega depois dela, ainda com a pendência.
                    await portao.esperar()
                    return velho
                default: return novo
                }
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let turno = try #require(viewModel.pendentes.first)
        let releitura = Task { await viewModel.carregar() }
        while await leituras.valor < 2 { await Task.yield() }

        await viewModel.confirmarPresenca(turno)
        #expect(viewModel.pendentes.isEmpty)
        await portao.abrir()
        await releitura.value

        #expect(viewModel.pendentes.isEmpty)
        #expect(viewModel.chegada(try #require(viewModel.turno(turnoID: PainelDeTeste.turnoID))) == .verificada)
        #expect(viewModel.resultado == .presencaConfirmada)
        // A resposta antiga foi descartada, e o painel, lido de novo.
        #expect(await leituras.valor == 3)
        #expect(!viewModel.carregando)
    }

    @Test("Confirmar presença não chama a API se o check-in não está pendente no painel de agora")
    func confirmarSemPendencia() async throws {
        let chamadas = Contador()
        let leituras = Contador()
        let pendente = try PainelDeTeste.painel(pendente: true)
        let semPendencia = try PainelDeTeste.painel(verificacao: .verificado)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { await leituras.somar() == 1 ? pendente : semPendencia },
            confirmar: { _ in
                await chamadas.somar()
                return PainelDeTeste.confirmado
            },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let guardadoPelaTela = try #require(viewModel.pendentes.first)
        await viewModel.carregar()
        #expect(viewModel.pendentes.isEmpty)

        // A tela ainda tem o turno de antes da releitura; o que vale é o painel de agora.
        await viewModel.confirmarPresenca(guardadoPelaTela)

        #expect(await chamadas.valor == 0)
        #expect(viewModel.resultado == nil)
        #expect(viewModel.falha == nil)
    }

    @Test("Recusa na confirmação com falha na releitura: a tela se diz desatualizada e não oferece confirmar de novo")
    func confirmarRecusadoSemReler() async throws {
        let leituras = Contador()
        let velho = try PainelDeTeste.painel(pendente: true)
        let novo = try PainelDeTeste.painel(verificacao: .verificado)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                switch await leituras.somar() {
                case 1: return velho
                case 2: throw ErroDaApi(codigo: .semRede)
                default: return novo
                }
            },
            confirmar: { _ in throw ErroDaApi(codigo: .checkinJaConfirmado) },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let turno = try #require(viewModel.pendentes.first)

        await viewModel.confirmarPresenca(turno)

        #expect(viewModel.falha == .situacaoMudou)
        #expect(viewModel.falhouAoCarregar)
        #expect(!viewModel.podeConfirmar(turno))
        #expect(TextosDoAcompanhamento.falha(.situacaoMudou, desatualizado: viewModel.falhouAoCarregar) == "A situação deste turno mudou.")

        await viewModel.carregar()
        #expect(!viewModel.falhouAoCarregar)
        #expect(viewModel.pendentes.isEmpty)
        #expect(TextosDoAcompanhamento.falha(.situacaoMudou, desatualizado: viewModel.falhouAoCarregar) == "A situação deste turno mudou. Atualizamos a tela.")
    }

    // MARK: Critério 3 — reabrir a vaga

    @Test("Reabrir não aparece antes de 15 minutos de atraso, e pedir a reabertura não faz nada")
    func reabrirSoDepoisDe15Minutos() async throws {
        let cena = try await Cena.montar()

        await cena.carregarAos(14.9)
        #expect(!cena.viewModel.podeReabrir(try cena.turno()))
        #expect(cena.viewModel.emAtraso.isEmpty)
        #expect(cena.viewModel.chegada(try cena.turno()) == .aguardando)
        cena.viewModel.pedirReabertura(try cena.turno())
        #expect(cena.viewModel.reaberturaEmConfirmacao == nil)

        await cena.carregarAos(15)
        #expect(cena.viewModel.podeReabrir(try cena.turno()))
        #expect(cena.viewModel.emAtraso.map(\.id) == [cena.posicaoID])
        #expect(cena.viewModel.chegada(try cena.turno()) == .emAtraso)
    }

    @Test("Com check-in feito não há atraso nem reabertura, mesmo depois dos 15 minutos")
    func semAtrasoComCheckin() async throws {
        let cena = try await Cena.montar()
        try await cena.checkinManual()
        await cena.carregarAos(30)
        #expect(!cena.viewModel.podeReabrir(try cena.turno()))
        #expect(cena.viewModel.emAtraso.isEmpty)
    }

    @Test("Reabrir vaga pede confirmação: sem ela, nada é enviado; desistir não muda o turno")
    func reabrirPedeConfirmacao() async throws {
        let cena = try await Cena.montar()
        await cena.carregarAos(16)

        cena.viewModel.pedirReabertura(try cena.turno())

        #expect(cena.viewModel.reaberturaEmConfirmacao?.id == cena.posicaoID)
        #expect(cena.viewModel.chegada(try cena.turno()) == .emAtraso)
        #expect(try await cena.estadoNoServidor() == .confirmada)

        cena.viewModel.desistirDaReabertura()
        #expect(cena.viewModel.reaberturaEmConfirmacao == nil)
        // Confirmar sem pedido em aberto também não envia nada.
        await cena.viewModel.confirmarReabertura()?.value
        #expect(cena.viewModel.resultado == nil)
        #expect(try await cena.estadoNoServidor() == .confirmada)
        #expect(await cena.mudancas.valor == 0)
    }

    @Test("Confirmada a reabertura, a posição fica cancelada, a vaga ganha posição aberta e o atraso some")
    func reabrirConfirmado() async throws {
        let cena = try await Cena.montar()
        await cena.carregarAos(16)
        cena.viewModel.pedirReabertura(try cena.turno())

        await cena.viewModel.confirmarReabertura()?.value

        #expect(cena.viewModel.reaberturaEmConfirmacao == nil)
        #expect(cena.viewModel.resultado == .vagaReaberta)
        #expect(cena.viewModel.falha == nil)
        #expect(cena.viewModel.chegada(try cena.turno()) == .cancelada)
        #expect(cena.viewModel.emAtraso.isEmpty)
        #expect(!cena.viewModel.podeReabrir(try cena.turno()))
        let vaga = try #require(cena.viewModel.vaga(id: cena.vagaID))
        #expect(vaga.posicoes.map(\.estado).sorted { $0.rawValue < $1.rawValue } == [.aberta, .cancelada])
        #expect(await cena.mudancas.valor == 1)
        #expect(try await cena.estadoNoServidor() == .cancelada)
    }

    @Test("O alerta que fecha logo depois do toque em Reabrir vaga não desfaz a reabertura confirmada")
    func alertaFechaDepoisDeConfirmar() async throws {
        let cena = try await Cena.montar()
        await cena.carregarAos(16)
        cena.viewModel.pedirReabertura(try cena.turno())

        // A ordem da tela: o botão confirma, e o alerta, ao sair, avisa que não há mais pedido.
        let tarefa = cena.viewModel.confirmarReabertura()
        cena.viewModel.desistirDaReabertura()
        await tarefa?.value

        #expect(cena.viewModel.resultado == .vagaReaberta)
        #expect(try await cena.estadoNoServidor() == .cancelada)
    }

    @Test("A menos de 1 hora do fim, a reabertura registra a falta e avisa que a vaga não reabriu")
    func reabrirPertoDoFim() async throws {
        let cena = try await Cena.montar()
        await cena.carregarAos(3.5 * 60)
        cena.viewModel.pedirReabertura(try cena.turno())

        await cena.viewModel.confirmarReabertura()?.value

        #expect(cena.viewModel.resultado == .faltaSemReabertura)
        #expect(cena.viewModel.vaga(id: cena.vagaID)?.posicoes.map(\.estado) == [.cancelada])
    }

    @Test("A reabertura vale na tela mesmo se a nova leitura do painel falhar")
    func reabrirSemReler() async throws {
        let leituras = Contador()
        let velho = try PainelDeTeste.painel(emAtraso: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                await leituras.somar()
                guard await leituras.valor == 1 else { throw ErroDaApi(codigo: .semRede) }
                return velho
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        viewModel.pedirReabertura(try #require(viewModel.emAtraso.first))

        await viewModel.confirmarReabertura()?.value

        #expect(viewModel.resultado == .vagaReaberta)
        #expect(viewModel.emAtraso.isEmpty)
        let posicoes = try #require(viewModel.painel?.vagas.first?.posicoes)
        #expect(posicoes.map(\.estado) == [.cancelada, .aberta])
        #expect(posicoes.last?.id == PainelDeTeste.reaberto.novaPosicaoID)
    }

    /// O view model sobre um painel fixo, em que reabrir e cancelar devolvem a posição reaberta.
    private func viewModelDeOrigem(_ origem: OrigemVaga?) async throws -> AcompanhamentoViewModel {
        let painel = try PainelDeTeste.painel(emAtraso: true, origem: origem)
        let leituras = Contador()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                await leituras.somar()
                guard await leituras.valor == 1 else { throw ErroDaApi(codigo: .semRede) }
                return painel
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            cancelarPosicao: { _, _ in PainelDeTeste.reaberto },
            agora: { agoraDoTeste }
        )
        await viewModel.carregar()
        return viewModel
    }

    @Test("Reabrir por atraso, vaga normal (publicacao ou origem ausente): pergunta e resultado de sempre", arguments: [OrigemVaga?.none, .publicacao])
    func textosDaReaberturaNaVagaNormal(origem: OrigemVaga?) async throws {
        let viewModel = try await viewModelDeOrigem(origem)
        viewModel.pedirReabertura(try #require(viewModel.emAtraso.first))

        #expect(TextosDoAcompanhamento.avisoDeReabertura(viewModel.reaberturaEmConfirmacao)
            == "Conta como falta para Ana Cunha, e a vaga volta a ser oferecida a outros profissionais.")

        await viewModel.confirmarReabertura()?.value

        let resultado = try #require(viewModel.resultado)
        #expect(TextosDoAcompanhamento.resultado(resultado, origem: viewModel.origemDoResultado)
            == "Vaga reaberta. A falta foi registrada, e a posição voltou a ser oferecida.")
    }

    @Test("Reabrir por atraso, vaga direta: pergunta e resultado sem promessa de oferta")
    func textosDaReaberturaNaVagaDireta() async throws {
        let viewModel = try await viewModelDeOrigem(.chamadaDireta)
        viewModel.pedirReabertura(try #require(viewModel.emAtraso.first))

        #expect(TextosDoAcompanhamento.avisoDeReabertura(viewModel.reaberturaEmConfirmacao)
            == "Conta como falta para Ana Cunha. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa ou publicar para todos.")

        await viewModel.confirmarReabertura()?.value

        let resultado = try #require(viewModel.resultado)
        #expect(TextosDoAcompanhamento.resultado(resultado, origem: viewModel.origemDoResultado)
            == "Vaga reaberta. A falta foi registrada, e a posição ficou aberta só para você chamar outra pessoa ou publicar para todos.")
    }

    @Test("Cancelar a posição: a folha e o aviso do acompanhamento seguem a origem da vaga", arguments: [OrigemVaga?.none, .publicacao, .chamadaDireta])
    func cancelamentoDaCasaSegueAOrigem(origem: OrigemVaga?) async throws {
        let direta = origem == .chamadaDireta
        let viewModel = try await viewModelDeOrigem(origem)
        let turno = try #require(viewModel.emAtraso.first)
        let folha = try #require(viewModel.criarCancelamento(de: turno))
        #expect(folha.origem == origem)

        folha.motivo = .movimentoMenor
        await folha.confirmar()

        let resultado = try #require(viewModel.resultado)
        #expect(resultado == .posicaoCancelada(reaberta: true))
        #expect(TextosDoAcompanhamento.resultado(resultado, origem: viewModel.origemDoResultado) == (direta
            ? "Posição cancelada. Ela continua aberta só para você chamar outra pessoa ou publicar para todos."
            : "Posição cancelada. Ela voltou a ser oferecida a outros profissionais."))
    }

    @Test("O servidor decide a tolerância e o check-in: a recusa vira aviso, e a tela relê o painel", arguments: [
        (CodigoErroAPI.reaberturaAntesDaTolerancia, FalhaDoAcompanhamento.antesDaTolerancia),
        (.posicaoNaoCancelavel, .situacaoMudou),
    ])
    func reabrirRecusado(codigo: CodigoErroAPI, esperado: FalhaDoAcompanhamento) async throws {
        let leituras = Contador()
        let velho = try PainelDeTeste.painel(emAtraso: true)
        let novo = try PainelDeTeste.painel(emAtraso: false)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                await leituras.somar()
                return await leituras.valor == 1 ? velho : novo
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in throw ErroDaApi(codigo: codigo) }
        )
        await viewModel.carregar()
        viewModel.pedirReabertura(try #require(viewModel.emAtraso.first))

        await viewModel.confirmarReabertura()?.value

        #expect(viewModel.falha == esperado)
        #expect(viewModel.resultado == nil)
        #expect(viewModel.emAtraso.isEmpty)
        #expect(viewModel.turno(turnoID: PainelDeTeste.turnoID)?.posicao.estado == .confirmada)
        #expect(await leituras.valor == 2)
    }

    @Test("Recusa na reabertura com falha na releitura: o atraso continua na tela, marcada como desatualizada, sem oferecer reabrir")
    func reabrirRecusadoSemReler() async throws {
        let leituras = Contador()
        let chamadas = Contador()
        let velho = try PainelDeTeste.painel(emAtraso: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                // A terceira leitura dá certo e ainda traz o atraso: o servidor é quem diz.
                guard await leituras.somar() != 2 else { throw ErroDaApi(codigo: .semRede) }
                return velho
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in
                await chamadas.somar()
                throw ErroDaApi(codigo: .posicaoNaoCancelavel, detalhes: "checkin_registrado")
            }
        )
        await viewModel.carregar()
        let turno = try #require(viewModel.emAtraso.first)
        viewModel.pedirReabertura(turno)

        await viewModel.confirmarReabertura()?.value

        #expect(viewModel.falha == .situacaoMudou)
        #expect(viewModel.falhouAoCarregar)
        #expect(TextosDoAcompanhamento.falha(.situacaoMudou, desatualizado: viewModel.falhouAoCarregar) == "A situação deste turno mudou.")
        // O painel velho ainda mostra o atraso, mas a reabertura não é oferecida nem aceita.
        #expect(viewModel.emAtraso.count == 1)
        #expect(!viewModel.podeReabrir(turno))
        viewModel.pedirReabertura(turno)
        #expect(viewModel.reaberturaEmConfirmacao == nil)
        #expect(await chamadas.valor == 1)

        // Relido com sucesso, vale de novo o que o servidor disser.
        await viewModel.carregar()
        #expect(!viewModel.falhouAoCarregar)
        #expect(viewModel.podeReabrir(try #require(viewModel.emAtraso.first)))
    }

    @Test("Uma leitura que saiu antes da reabertura e chega depois não traz o atraso de volta")
    func leituraAntigaNaoDesfazReabertura() async throws {
        let leituras = Contador()
        let portao = Portao()
        let velho = try PainelDeTeste.painel(emAtraso: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                switch await leituras.somar() {
                case 1: return velho
                case 2:
                    await portao.esperar()
                    return velho
                default: throw ErroDaApi(codigo: .semRede)
                }
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let releitura = Task { await viewModel.carregar() }
        while await leituras.valor < 2 { await Task.yield() }
        viewModel.pedirReabertura(try #require(viewModel.emAtraso.first))

        await viewModel.confirmarReabertura()?.value
        await portao.abrir()
        await releitura.value

        #expect(viewModel.resultado == .vagaReaberta)
        #expect(viewModel.emAtraso.isEmpty)
        #expect(viewModel.painel?.vagas.first?.posicoes.map(\.estado) == [.cancelada, .aberta])
    }

    // MARK: Leitura

    @Test("Com o painel na tela, a leitura que falha mantém o painel e marca a tela como desatualizada")
    func falhaAoAtualizar() async throws {
        let leituras = Contador()
        let painel = try PainelDeTeste.painel(pendente: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                guard await leituras.somar() != 2 else { throw ErroDaApi(codigo: .semRede) }
                return painel
            },
            confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        await viewModel.carregar()
        #expect(viewModel.falhouAoCarregar)
        #expect(viewModel.painel == painel)

        await viewModel.carregar()
        #expect(!viewModel.falhouAoCarregar)
    }

    @Test("A chegada mostra o aviso de a caminho enquanto não há check-in nem atraso")
    func aCaminho() async throws {
        let desde = agoraDoTeste.addingTimeInterval(-30 * minuto)
        let painel = try PainelDeTeste.painel(aCaminhoEm: desde)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { painel }, confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        #expect(viewModel.chegada(try #require(viewModel.turno(turnoID: PainelDeTeste.turnoID))) == .aCaminho(desde: desde))
    }

    @Test("Falha na leitura do painel fica registrada, e a leitura seguinte limpa a falha")
    func falhaAoCarregar() async throws {
        let leituras = Contador()
        let painel = try PainelDeTeste.painel()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                await leituras.somar()
                guard await leituras.valor > 1 else { throw ErroDaApi(codigo: .semRede) }
                return painel
            },
            confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        #expect(viewModel.falhouAoCarregar)
        #expect(viewModel.painel == nil)

        await viewModel.carregar()
        #expect(!viewModel.falhouAoCarregar)
        #expect(viewModel.painel == painel)
    }

    @Test("carregarRecusasDaFila atualiza estado com todas as recusas ou filtrado por turno")
    func carregarRecusasDaFilaComFiltro() async throws {
        let fila = FilaDeTesteAcompanhamento()
        let turno1ID = UUID()
        let turno2ID = UUID()
        let agora = agoraDoTeste

        let acao1 = AcaoPendente(id: UUID(), tipo: .cancelamentoPosicao, turnoID: turno1ID, instanteDoToque: agora, chave: UUID())
        let acao2 = AcaoPendente(id: UUID(), tipo: .avaliacao, turnoID: turno2ID, instanteDoToque: agora, chave: UUID())
        try await fila.recusar(acao1, codigo: .horarioInvalido)
        try await fila.recusar(acao2, codigo: .campoInvalido)

        let vm = AcompanhamentoViewModel(
            buscarPainel: { try PainelDeTeste.painel() },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            fila: fila
        )

        #expect(vm.recusasDaFila.isEmpty)

        // 1. Carrega todas as recusas da fila
        await vm.carregarRecusasDaFila()
        #expect(vm.recusasDaFila.count == 2)

        // 2. Carrega recusas filtrando pelo turno1ID
        await vm.carregarRecusasDaFila(para: turno1ID)
        #expect(vm.recusasDaFila.count == 1)
        #expect(vm.recusasDaFila.first?.turnoID == turno1ID)

        // 3. Carrega recusas para um turno sem recusas
        await vm.carregarRecusasDaFila(para: UUID())
        #expect(vm.recusasDaFila.isEmpty)
    }

    @Test("aplicar desfecho do cancelamento atualiza resultado e estado local de posicao, vaga e na fila")
    func aplicarDesfechoDoCancelamento() async throws {
        let fila = FilaDeTesteAcompanhamento()
        let agora = agoraDoTeste
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let turno = try #require(painel.vagas.first?.posicoes.first.map { TurnoAcompanhado(vaga: vaga.vaga, posicao: $0) })
        let posicaoID = turno.posicao.id
        let vagaID = vaga.vaga.id

        let vm = AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            fila: fila
        )
        await vm.carregar()

        // 1. Desfecho .naFila: registra cancelamento em cancelamentosNaFila e atualiza resultado
        #expect(vm.podeCancelar(turno))
        vm.aplicar(.naFila, alvoID: posicaoID, vagaID: vagaID)
        #expect(vm.resultado == .cancelamentoNaFila)
        #expect(!vm.podeCancelar(turno), "após cancelamento na fila, podeCancelar deve ser falso")

        // 2. Desfecho .posicao(cancelamento): atualiza resultado para posicaoCancelada
        let cancelamentoPosicao = ResultadoCancelamento(posicaoID: posicaoID, falta: false, reaberta: true, novaPosicaoID: UUID())
        vm.aplicar(.posicao(cancelamentoPosicao), alvoID: posicaoID, vagaID: vagaID)
        #expect(vm.resultado == .posicaoCancelada(reaberta: true))
        await vm.releituraAposCancelamento?.value

        // 3. Desfecho .vaga: atualiza resultado para vagaCancelada
        let vagaCancelada = VagaCancelada(vagaID: vagaID, estado: .cancelada, posicoesCanceladas: 1)
        vm.aplicar(.vaga(vagaCancelada), alvoID: vagaID, vagaID: vagaID)
        #expect(vm.resultado == .vagaCancelada)
        await vm.releituraAposCancelamento?.value
    }

    @Test("lerCancelamentosNaFila le acoes pendentes de cancelamento e bloqueia cancelamento duplicado")
    func lerCancelamentosNaFilaBloqueiaCancelamentoDuplicado() async throws {
        let fila = FilaDeTesteAcompanhamento()
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let agora = vaga.vaga.periodo.inicio.addingTimeInterval(-3600)
        let turno = try #require(painel.vagas.first?.posicoes.first.map { TurnoAcompanhado(vaga: vaga.vaga, posicao: $0) })
        let posicaoID = turno.posicao.id
        let vagaID = vaga.vaga.id

        let vm = AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            fila: fila
        )
        await vm.carregar()

        #expect(vm.podeCancelar(turno))
        #expect(vm.podeCancelarVaga(vaga))

        // Simula pendências na fila para a posição e a vaga
        let conta = UUID()
        let acaoPosicao = AcaoPendente(
            id: UUID(), tipo: .cancelamentoPosicao, turnoID: turno.posicao.turnoID, contaID: conta,
            instanteDoToque: agora, chave: UUID(), alvoID: posicaoID
        )
        let acaoVaga = AcaoPendente(
            id: UUID(), tipo: .cancelamentoVaga, turnoID: nil, contaID: conta,
            instanteDoToque: agora, chave: UUID(), alvoID: vagaID
        )
        try await fila.enfileirar(acaoPosicao)
        try await fila.enfileirar(acaoVaga)

        // Antes de ler a fila no VM, ainda permitia
        #expect(vm.podeCancelar(turno))
        #expect(vm.podeCancelarVaga(vaga))

        // Lê os cancelamentos da fila
        await vm.lerCancelamentosNaFila()

        // Após ler a fila, tanto a posição quanto a vaga são bloqueadas contra cancelamento duplicado
        #expect(!vm.podeCancelar(turno))
        #expect(!vm.podeCancelarVaga(vaga))
    }

    @Test("podeCancelarVaga é falso entre o início e o fim da vaga, enquanto podeCancelar a posição continua verdadeiro")
    func podeCancelarVagaEntreInicioEFimRetornaFalso() async throws {
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let turno = try #require(painel.vagas.first?.posicoes.first.map { TurnoAcompanhado(vaga: vaga.vaga, posicao: $0) })
        let inicio = vaga.vaga.periodo.inicio
        let fim = vaga.vaga.periodo.fim

        // Instante entre o início e o fim (ex.: 30 minutos após o início)
        let duranteTurno = inicio.addingTimeInterval(30 * 60)
        #expect(duranteTurno > inicio && duranteTurno < fim)

        let vm = AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { duranteTurno },
            fila: nil
        )
        await vm.carregar()

        // Posição confirmada ainda pode ser cancelada (o aviso da folha diz que o turno fica descoberto)
        #expect(vm.podeCancelar(turno))
        // Vaga inteira não pode mais ser cancelada após o início (API responderia 409 vaga_encerrada)
        #expect(!vm.podeCancelarVaga(vaga))
    }

    @Test("podeCancelarVaga no instante exato do início da vaga retorna falso")
    func podeCancelarVagaNoInstanteExatoDoInicioRetornaFalso() async throws {
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let turno = try #require(painel.vagas.first?.posicoes.first.map { TurnoAcompanhado(vaga: vaga.vaga, posicao: $0) })
        let inicio = vaga.vaga.periodo.inicio

        let vm = AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { inicio },
            fila: nil
        )
        await vm.carregar()

        #expect(vm.podeCancelar(turno))
        #expect(!vm.podeCancelarVaga(vaga))
    }
}

@MainActor
@Suite("Roteador do contratante: avisos da casa (#19)")
struct RoteadorDoContratanteTests {
    // MARK: Critério 2 — o alerta de vaga vazia abre a vaga certa

    @Test("O alerta de vaga vazia abre a vaga certa, entre as vagas do painel")
    func vagaVaziaAbreAVagaCerta() async throws {
        let outra = try PainelDeTeste.vaga(inicioEm: 26 * hora)
        let vazia = try PainelDeTeste.vaga(inicioEm: 2 * hora, alerta: true)
        let painel = Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [outra, vazia], checkinsPendentes: [])
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { painel }, confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let roteador = RoteadorDoContratante()
        // O payload que o backend envia em `vaga_vazia`: a vaga e a posição aberta.
        let aviso = try #require(AvisoDoContratante(
            tipo: "vaga_vazia", payload: ["vaga_id": vazia.vaga.id.uuidString, "posicao_id": UUID().uuidString]
        ))

        roteador.abrir(aviso)

        #expect(roteador.caminho == [.vaga(vazia.vaga.id)])
        guard case let .vaga(vagaID) = try #require(roteador.caminho.last) else {
            Issue.record("o aviso de vaga vazia não abriu uma vaga")
            return
        }
        let aberta = try #require(viewModel.vaga(id: vagaID))
        #expect(aberta == vazia)
        #expect(aberta.alertaVagaVazia)
    }

    @Test("Check-in manual pendente e atraso de 15 minutos abrem o turno do aviso", arguments: [
        ("checkin_manual_pendente", "vaga_id"), ("atraso_15min", "posicao_id"),
    ])
    func avisosDoTurno(tipo: String, outraChave: String) async throws {
        let painel = try PainelDeTeste.painel(pendente: true)
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { painel }, confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        let roteador = RoteadorDoContratante()
        let aviso = try #require(AvisoDoContratante(
            tipo: tipo, payload: ["turno_id": PainelDeTeste.turnoID.uuidString, outraChave: UUID().uuidString]
        ))

        roteador.abrir(aviso)

        #expect(roteador.caminho == [.turno(turnoID: PainelDeTeste.turnoID)])
        #expect(viewModel.turno(turnoID: PainelDeTeste.turnoID)?.posicao.id == PainelDeTeste.posicaoID)
    }

    @Test("O aviso substitui a pilha: abre o destino dele, e não uma tela por cima da outra")
    func avisoSubstituiAPilha() {
        let roteador = RoteadorDoContratante()
        roteador.caminho = [.vaga(UUID()), .turno(turnoID: UUID())]
        let vagaID = UUID()

        roteador.abrir(.vagaVazia(vagaID: vagaID))
        #expect(roteador.caminho == [.vaga(vagaID)])

        roteador.voltarParaAsVagas()
        #expect(roteador.caminho.isEmpty)
    }

    @Test("Aviso que não é para a casa, sem o id ou com id inválido não abre nada", arguments: [
        ("vaga_vazia", ["posicao_id": "50000000-0000-0000-0000-000000000001"]),
        ("vaga_vazia", ["vaga_id": "não é uuid"]),
        ("atraso_15min", ["posicao_id": "50000000-0000-0000-0000-000000000001"]),
        ("checkin_manual_pendente", [:]),
        ("vaga", ["vaga_id": "40000000-0000-0000-0000-000000000001"]),
        ("inicio_sem_checkin", ["turno_id": "60000000-0000-0000-0000-000000000001"]),
        ("tipo_que_nao_existe", ["vaga_id": "40000000-0000-0000-0000-000000000001"]),
    ] as [(String, [String: String])])
    func avisoQueNaoAbre(tipo: String, payload: [String: String]) {
        #expect(AvisoDoContratante(tipo: tipo, payload: payload) == nil)
    }

    @Test("Posição cancelada com campos da 0.2.31 mantém estado e mapeia textos de causa e falta")
    func cancelamentoComCampos0231() async throws {
        let cancelamento = CancelamentoDaPosicao(
            causa: .profissional,
            falta: true,
            motivo: "Imprevisto de saúde",
            canceladaEm: agoraDoTeste
        )
        let posicao = PosicaoNoPainel(
            id: PainelDeTeste.posicaoID,
            estado: .cancelada,
            profissional: nil,
            turnoID: PainelDeTeste.turnoID,
            verificacao: .naoVerificado,
            emAtraso: false,
            cancelamento: cancelamento
        )
        let painel = Painel(
            estabelecimentoID: PainelDeTeste.casa,
            vagas: [try PainelDeTeste.vaga(posicoes: [posicao])],
            checkinsPendentes: []
        )
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { painel }, confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()

        let turno = try #require(viewModel.turno(turnoID: PainelDeTeste.turnoID))
        #expect(viewModel.chegada(turno) == .cancelada)
        #expect(turno.posicao.cancelamento?.motivo == "Imprevisto de saúde")
        #expect(turno.posicao.cancelamento?.falta == true)

        #expect(TextosDoAcompanhamento.textoDaCausa(.profissional) == "Cancelado pelo profissional.")
        #expect(TextosDoAcompanhamento.textoDaCausa(.estabelecimento) == "Cancelado pelo estabelecimento.")
        #expect(TextosDoAcompanhamento.textoDaCausa(.reaberturaPorAtraso) == "Reabertura por atraso.")
        #expect(TextosDoAcompanhamento.textoDaCausa(.noShowSemCheckin) == "Turno encerrado sem check-in.")
        #expect(TextosDoAcompanhamento.textoDaCausa(.outro) == "Posição cancelada.")

        #expect(TextosDoAcompanhamento.textoDaFalta(true) == "Contou como falta para o profissional.")
        #expect(TextosDoAcompanhamento.textoDaFalta(false) == "Não contou como falta.")

        #expect(TextosDoAcompanhamento.detalheDoCheckin(em: "20:00", tipo: .geolocalizado) == "Check-in no local às 20:00.")
        #expect(TextosDoAcompanhamento.detalheDoCheckin(em: "20:00", tipo: .manual) == "Check-in manual às 20:00.")
        #expect(TextosDoAcompanhamento.detalheDoCheckin(em: "20:00", tipo: nil) == "Check-in às 20:00.")
    }

    @Test("AcompanhamentoViewModel expõe a api fornecida no inicializador")
    func exposicaoDaApi() {
        let api = ApiClienteEmMemoria()
        let vm = AcompanhamentoViewModel(api: api, estabelecimentoID: UUID())
        #expect(vm.api != nil)
    }
}

@Suite("Textos do acompanhamento no catálogo (#19)")
struct TextosDoAcompanhamentoTests {
    @Test("Todo texto da tela do turno do contratante está no catálogo pt-BR")
    func textosNoCatalogo() throws {
        let raiz = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let fonte = try String(
            contentsOf: raiz.appending(path: "Sources/Apresentacao/Fluxos/Contratante/TelaTurnoDoContratante.swift"), encoding: .utf8
        )
        let literais = fonte.matches(of: /String\(localized: "([^"]+)", bundle: bundleApresentacao\)/).map { String($0.output.1) }
        #expect(literais.count >= 25, "os textos da tela não foram encontrados na fonte")

        let catalogo = try JSONSerialization.jsonObject(
            with: Data(contentsOf: raiz.appending(path: "Resources/Localizable.xcstrings"))
        ) as? [String: Any]
        let chaves = try #require(catalogo?["strings"] as? [String: Any])
        let fora = literais.filter { chaves[$0] == nil }
        #expect(fora.isEmpty, "textos fora do catálogo: \(fora)")
    }
}

private final class ApiClienteAvaliarMock: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _chamadas: [(turnoID: UUID, resposta: Bool)] = []
    var chamadas: [(turnoID: UUID, resposta: Bool)] { trava.withLock { _chamadas } }

    override func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao {
        trava.withLock { _chamadas.append((turnoID, resposta)) }
        return Avaliacao(turnoID: turnoID, resposta: resposta, criadaEm: Date())
    }
}

@MainActor
@Suite("Avaliação do profissional pelo contratante (#22)")
struct AvaliacaoDoContratanteTests {
    /// A conta da sessão do dublê.
    private let contaID = UUID(uuidString: "10000000-0000-0000-0000-000000000001")!
    private let agora = agoraDoTeste

    @Test("podeAvaliar só é verdadeiro quando turno está confirmado, presença verificada e fim passou")
    func podeAvaliarCriterios() throws {
        let inicioPassado = agora.addingTimeInterval(-6 * hora)
        let fimPassado = agora.addingTimeInterval(-2 * hora)
        let resumo = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicioPassado, fim: fimPassado), valor: Dinheiro(centavos: 12000)
        )

        // Turno concluído e verificado
        let posicaoConcluida = PosicaoNoPainel(
            id: UUID(), estado: .confirmada, profissional: PainelDeTeste.ana, turnoID: UUID(), verificacao: .verificado, emAtraso: false
        )
        let turnoConcluido = TurnoAcompanhado(vaga: resumo, posicao: posicaoConcluida)

        let vm = AcompanhamentoViewModel(
            buscarPainel: { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: []) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            contaID: contaID
        )

        #expect(vm.podeAvaliar(turnoConcluido) == true)

        // Presença pendente
        let posicaoPendente = PosicaoNoPainel(
            id: UUID(), estado: .confirmada, profissional: PainelDeTeste.ana, turnoID: UUID(), verificacao: .pendente, emAtraso: false
        )
        let turnoPendente = TurnoAcompanhado(vaga: resumo, posicao: posicaoPendente)
        #expect(vm.podeAvaliar(turnoPendente) == false)

        // Posição cancelada
        let posicaoCancelada = PosicaoNoPainel(
            id: UUID(), estado: .cancelada, profissional: PainelDeTeste.ana, turnoID: UUID(), verificacao: .verificado, emAtraso: false
        )
        let turnoCancelado = TurnoAcompanhado(vaga: resumo, posicao: posicaoCancelada)
        #expect(vm.podeAvaliar(turnoCancelado) == false)

        // Fim ainda não passou
        let inicioFuturo = agora.addingTimeInterval(-1 * hora)
        let fimFuturo = agora.addingTimeInterval(3 * hora)
        let resumoEmAndamento = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicioFuturo, fim: fimFuturo), valor: Dinheiro(centavos: 12000)
        )
        let turnoEmAndamento = TurnoAcompanhado(vaga: resumoEmAndamento, posicao: posicaoConcluida)
        #expect(vm.podeAvaliar(turnoEmAndamento) == false)
    }

    @Test("jaAvaliado e respostaAvaliacao refletem resposta gravada no armazenamento")
    func jaAvaliadoComArmazenamento() throws {
        let turnoID = UUID()
        let armazenamento = ArmazenamentoAvaliacoesEmMemoria()
        armazenamento.salvar(resposta: true, para: turnoID, contaID: contaID)

        let inicioPassado = agora.addingTimeInterval(-6 * hora)
        let fimPassado = agora.addingTimeInterval(-2 * hora)
        let resumo = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicioPassado, fim: fimPassado), valor: Dinheiro(centavos: 12000)
        )
        let posicao = PosicaoNoPainel(
            id: UUID(), estado: .confirmada, profissional: PainelDeTeste.ana, turnoID: turnoID, verificacao: .verificado, emAtraso: false
        )
        let turno = TurnoAcompanhado(vaga: resumo, posicao: posicao)

        let vm = AcompanhamentoViewModel(
            buscarPainel: { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: []) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            contaID: contaID,
            armazenamentoAvaliacoes: armazenamento
        )

        #expect(vm.jaAvaliado(turno) == true)
        #expect(vm.respostaAvaliacao(turno) == true)
    }

    @Test("criarAvaliacaoViewModel instancia view model com pergunta do contratante e atualiza estado ao avaliar")
    func criarAvaliacaoEFluxo() async throws {
        let turnoID = UUID()
        let api = ApiClienteAvaliarMock()
        let armazenamento = ArmazenamentoAvaliacoesEmMemoria()

        let inicioPassado = agora.addingTimeInterval(-6 * hora)
        let fimPassado = agora.addingTimeInterval(-2 * hora)
        let resumo = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicioPassado, fim: fimPassado), valor: Dinheiro(centavos: 12000)
        )
        let posicao = PosicaoNoPainel(
            id: UUID(), estado: .confirmada, profissional: PainelDeTeste.ana, turnoID: turnoID, verificacao: .verificado, emAtraso: false
        )
        let turno = TurnoAcompanhado(vaga: resumo, posicao: posicao)

        let vm = AcompanhamentoViewModel(
            buscarPainel: { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: []) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            api: api,
            contaID: contaID,
            armazenamentoAvaliacoes: armazenamento
        )

        #expect(vm.jaAvaliado(turno) == false)
        #expect(vm.respostaAvaliacao(turno) == nil)

        let avaliacaoVM = try #require(vm.criarAvaliacaoViewModel(para: turno))
        #expect(avaliacaoVM.pergunta == "Chamaria este profissional de novo?")
        #expect(avaliacaoVM.explicacao == TextosDoProfissional.Avaliacao.explicacaoContratante)

        avaliacaoVM.resposta = true
        let salvou = await avaliacaoVM.salvar()
        #expect(salvou == true)

        #expect(vm.jaAvaliado(turno) == true)
        #expect(vm.respostaAvaliacao(turno) == true)
        #expect(armazenamento.resposta(para: turnoID, contaID: contaID) == true)
        #expect(api.chamadas.count == 1)
        #expect(api.chamadas.first?.turnoID == turnoID)
        #expect(api.chamadas.first?.resposta == true)
    }

    // MARK: Revisão pós-merge das telas de turno (04/10)

    private func turnoEncerrado(estado: EstadoPosicao, verificacao: Verificacao = .verificado, fimHaHoras: Double = 2) throws -> TurnoAcompanhado {
        let resumo = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: agora.addingTimeInterval(-(fimHaHoras + 4) * hora), fim: agora.addingTimeInterval(-fimHaHoras * hora)),
            valor: Dinheiro(centavos: 12000)
        )
        let posicao = PosicaoNoPainel(id: UUID(), estado: estado, profissional: PainelDeTeste.ana, turnoID: UUID(), verificacao: verificacao, emAtraso: false)
        return TurnoAcompanhado(vaga: resumo, posicao: posicao)
    }

    private func viewModelDeAvaliacao() -> AcompanhamentoViewModel {
        AcompanhamentoViewModel(
            buscarPainel: { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: []) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            api: ApiClienteAvaliarMock(),
            contaID: contaID,
            armazenamentoAvaliacoes: ArmazenamentoAvaliacoesEmMemoria()
        )
    }

    @Test("A posição cumprida (o agendador a passa de confirmada minutos depois do fim) continua avaliável; cancelada ou sem presença, não")
    func cumpridaContinuaAvaliavel() throws {
        let vm = viewModelDeAvaliacao()
        #expect(vm.podeAvaliar(try turnoEncerrado(estado: .confirmada)))
        #expect(vm.podeAvaliar(try turnoEncerrado(estado: .cumprida)))
        #expect(vm.criarAvaliacaoViewModel(para: try turnoEncerrado(estado: .cumprida)) != nil)
        #expect(!vm.podeAvaliar(try turnoEncerrado(estado: .cancelada)))
        #expect(!vm.podeAvaliar(try turnoEncerrado(estado: .cumprida, verificacao: .naoVerificado)))
        #expect(!vm.podeAvaliar(try turnoEncerrado(estado: .confirmada, fimHaHoras: -1)))
    }

    @Test("O view model da avaliação é um só por turno: o redesenho da tela não troca o que a pessoa está respondendo")
    func avaliacaoViewModelEstavel() throws {
        let vm = viewModelDeAvaliacao()
        let turno = try turnoEncerrado(estado: .confirmada)
        let outro = try turnoEncerrado(estado: .confirmada)
        let primeiro = try #require(vm.criarAvaliacaoViewModel(para: turno))
        primeiro.resposta = false
        let segundo = try #require(vm.criarAvaliacaoViewModel(para: turno))
        #expect(primeiro === segundo)
        #expect(segundo.resposta == false)
        #expect(try #require(vm.criarAvaliacaoViewModel(para: outro)) !== primeiro)
    }

    @Test("Avaliação do contratante sem conta inicial recupera identidade e libera o view model de avaliação")
    func avaliacaoSemContaInicialRecuperaIdentidade() async throws {
        let api = ApiClienteEmMemoria(cenario: .painelContratante)
        let vm = AcompanhamentoViewModel(
            api: api,
            estabelecimentoID: PainelDeTeste.casa,
            agora: { agora },
            contaID: nil
        )
        let turno = try turnoEncerrado(estado: .cumprida)
        #expect(vm.podeAvaliar(turno))
        #expect(vm.criarAvaliacaoViewModel(para: turno) == nil)

        await vm.carregarIdentidadeEEAvaliacoes()
        #expect(vm.contaID != nil)
        #expect(vm.criarAvaliacaoViewModel(para: turno) != nil)
    }

    @Test("Atualização da fila offline no turno do contratante recarrega cancelamentos e recusas")
    func atualizacaoDaFilaRecarregaCancelamentosERecusas() async throws {
        let fila = FilaDeTesteAcompanhamento()
        let turno = try turnoEncerrado(estado: .confirmada, fimHaHoras: -2)
        let vm = AcompanhamentoViewModel(
            buscarPainel: { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [VagaNoPainel(vaga: turno.vaga, modo: .urgencia, estado: .publicada, alertaVagaVazia: false, candidatosPendentes: 0, posicoes: [turno.posicao])], checkinsPendentes: []) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agora },
            fila: fila,
            api: ApiClienteAvaliarMock(),
            contaID: contaID,
            armazenamentoAvaliacoes: ArmazenamentoAvaliacoesEmMemoria()
        )
        await vm.carregar()
        #expect(vm.podeCancelar(turno))
        #expect(vm.recusasDaFila.isEmpty)

        let acaoCancelamento = AcaoPendente(
            id: UUID(),
            tipo: .cancelamentoPosicao,
            turnoID: turno.posicao.turnoID,
            contaID: contaID,
            instanteDoToque: agora,
            chave: UUID(),
            alvoID: turno.posicao.id
        )
        try await fila.enfileirar(acaoCancelamento)

        let acaoRecusada = AcaoPendente(id: UUID(), tipo: .avaliacao, turnoID: turno.posicao.turnoID, instanteDoToque: agora, chave: UUID())
        try await fila.recusar(acaoRecusada, codigo: .campoInvalido)

        #expect(vm.podeCancelar(turno))
        #expect(vm.recusasDaFila.isEmpty)

        await vm.carregarDaFila(para: turno.posicao.turnoID)

        #expect(!vm.podeCancelar(turno))
        #expect(!vm.recusasDaFila.isEmpty)

        if let recusa = vm.recusasDaFila.first {
            await vm.fecharAvisoDaFila(id: recusa.id)
            #expect(vm.recusasDaFila.isEmpty)
        }
    }
}

private final class FilaDeTesteAcompanhamento: FilaDeAcoes, @unchecked Sendable {
    private let trava = NSLock()
    private var itens: [AcaoPendente] = []
    private var recusadasLista: [AcaoRecusada] = []

    func enfileirar(_ acao: AcaoPendente) async throws {
        trava.withLock { itens.append(acao) }
    }

    func pendentes() async throws -> [AcaoPendente] {
        trava.withLock { itens }
    }

    func remover(id: UUID) async throws {
        trava.withLock { itens.removeAll { $0.id == id } }
    }

    func limpar() async throws {
        trava.withLock { itens.removeAll() }
    }

    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {
        try await remover(id: acao.id)
        trava.withLock {
            recusadasLista.append(AcaoRecusada(acao: acao, codigo: codigo))
        }
    }

    func recusadas() async throws -> [AcaoRecusada] {
        trava.withLock { recusadasLista }
    }

    func reconhecerRecusa(id: UUID) async throws {
        trava.withLock { recusadasLista.removeAll { $0.id == id } }
    }
}


@MainActor
@Suite("Avaliação libera no horário do lado do contratante (#672)")
struct AvaliacaoLiberaNoHorarioDoContratanteTests {
    private let contaID = UUID()
    /// 05:00 em São Paulo (1_800_000_000 é 08:00 UTC); o fim previsto é 07:00.
    private let agora = agoraDoTeste

    private func turno(verificacao: Verificacao = .verificado, estado: EstadoPosicao = .confirmada) throws -> TurnoAcompanhado {
        let resumo = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: agora.addingTimeInterval(-hora), fim: agora.addingTimeInterval(2 * hora)),
            valor: Dinheiro(centavos: 12000)
        )
        let posicao = PosicaoNoPainel(id: UUID(), estado: estado, profissional: PainelDeTeste.ana, turnoID: UUID(), verificacao: verificacao, emAtraso: false)
        return TurnoAcompanhado(vaga: resumo, posicao: posicao)
    }

    private func viewModel(
        relogio: RelogioDeTeste,
        armazenamento: any ArmazenamentoAvaliacoes = ArmazenamentoAvaliacoesEmMemoria(),
        buscarPainel: @escaping @Sendable () async throws -> Painel = { Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: []) }
    ) -> AcompanhamentoViewModel {
        AcompanhamentoViewModel(
            buscarPainel: buscarPainel,
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { relogio.agora },
            contaID: contaID,
            armazenamentoAvaliacoes: armazenamento
        )
    }

    @Test("Antes do fim, com presença verificada: mostra a hora do fim e não abre o cartão")
    func antesDoFim() throws {
        let turno = try turno()
        let vm = viewModel(relogio: RelogioDeTeste(agora))
        #expect(vm.podeAvaliar(turno) == false)
        #expect(vm.liberacaoDaAvaliacao(turno) == turno.vaga.periodo.fim)
        #expect(TextosDoProfissional.Avaliacao.liberaAs(FormatadorFrila().hora(turno.vaga.periodo.fim)) == "A avaliação libera às 07:00")
    }

    @Test("No instante do fim e depois dele: o cartão abre e o aviso some")
    func noFimEDepois() throws {
        let turno = try turno()
        let relogio = RelogioDeTeste(turno.vaga.periodo.fim)
        let vm = viewModel(relogio: relogio)
        #expect(vm.podeAvaliar(turno))
        #expect(vm.liberacaoDaAvaliacao(turno) == nil)
        relogio.avancar(para: turno.vaga.periodo.fim.addingTimeInterval(1_800))
        #expect(vm.podeAvaliar(turno))
        #expect(vm.liberacaoDaAvaliacao(turno) == nil)
    }

    @Test("Presença pendente ou não verificada, e posição cancelada: nem hora nem cartão")
    func semPresencaVerificada() throws {
        let relogio = RelogioDeTeste(agora)
        let vm = viewModel(relogio: relogio)
        for turno in [try turno(verificacao: .pendente), try turno(verificacao: .naoVerificado), try turno(estado: .cancelada)] {
            #expect(vm.podeAvaliar(turno) == false)
            #expect(vm.liberacaoDaAvaliacao(turno) == nil)
        }
        relogio.avancar(para: agora.addingTimeInterval(3 * hora))
        for turno in [try turno(verificacao: .pendente), try turno(verificacao: .naoVerificado), try turno(estado: .cancelada)] {
            #expect(vm.podeAvaliar(turno) == false)
        }
    }

    @Test("Turno já avaliado por este lado não mostra o aviso de espera")
    func jaAvaliado() throws {
        let turno = try turno()
        let armazenamento = ArmazenamentoAvaliacoesEmMemoria()
        armazenamento.salvar(resposta: true, para: try #require(turno.posicao.turnoID), contaID: contaID)
        let vm = viewModel(relogio: RelogioDeTeste(agora), armazenamento: armazenamento)
        #expect(vm.liberacaoDaAvaliacao(turno) == nil)
    }

    @Test("Com a tela aberta, quando o fim passa o cartão aparece sozinho: o painel é relido")
    func cartaoApareceNoFim() async throws {
        let turno = try turno()
        let fim = turno.vaga.periodo.fim
        let relogio = RelogioDeTeste(agora)
        let leituras = Contador()
        let vm = viewModel(relogio: relogio, buscarPainel: {
            await leituras.somar()
            return Painel(estabelecimentoID: PainelDeTeste.casa, vagas: [], checkinsPendentes: [])
        })
        #expect(vm.podeAvaliar(turno) == false)

        let esperas = Contador()
        await vm.aguardarLiberacaoDaAvaliacao(turno) { espera in
            #expect(espera == 2 * hora)
            await esperas.somar()
            relogio.avancar(para: fim)
        }

        #expect(await esperas.valor == 1)
        #expect(await leituras.valor == 1)
        #expect(vm.podeAvaliar(turno))
        #expect(vm.liberacaoDaAvaliacao(turno) == nil)
    }

    @Test("Se o fim já passou ao abrir a tela, não há espera nenhuma")
    func fimJaPassou() async throws {
        let turno = try turno()
        let vm = viewModel(relogio: RelogioDeTeste(turno.vaga.periodo.fim.addingTimeInterval(60)))
        let esperas = Contador()
        await vm.aguardarLiberacaoDaAvaliacao(turno) { _ in await esperas.somar() }
        #expect(await esperas.valor == 0)
        #expect(vm.podeAvaliar(turno))
    }
}

@MainActor
@Suite("Acompanhamento: leitura cancelada não é falha")
struct AcompanhamentoLeituraCanceladaTests {
    /// Puxar para atualizar cancela a tarefa da leitura: o erro do cancelamento chegava como falha e
    /// a tela marcava o painel como desatualizado sem que nada tivesse falhado.
    @Test("Leitura cancelada no meio não marca falhouAoCarregar e mantém o painel")
    func leituraCanceladaNaoMarcaFalha() async throws {
        let painel = try PainelDeTeste.painel()
        let leituras = Contador()
        let portao = Portao()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                guard await leituras.somar() > 1 else { return painel }
                await portao.esperar()
                throw ErroDaApi(codigo: .desconhecido)
            },
            confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto }
        )
        await viewModel.carregar()
        #expect(viewModel.painel == painel)

        let leitura = Task { await viewModel.carregar() }
        while await leituras.valor < 2 { await Task.yield() }
        leitura.cancel()
        await portao.abrir()
        await leitura.value

        #expect(!viewModel.falhouAoCarregar)
        #expect(viewModel.painel == painel)
        #expect(!viewModel.carregando)
    }
}

@MainActor
@Suite("Acompanhamento: o aviso da última ação fica na vaga e no turno de onde ela saiu")
struct AvisoDoAcompanhamentoPorAlvoTests {
    private func viewModel(_ painel: Painel) -> AcompanhamentoViewModel {
        AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in PainelDeTeste.confirmado }, reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agoraDoTeste }
        )
    }

    /// O resultado era um valor só para tudo: "Vaga cancelada…" aparecia no "Acompanhar turno" de outra vaga.
    @Test("Vaga cancelada avisa na própria vaga e na lista, e não em outra vaga")
    func vagaCanceladaSoNaPropriaVaga() async throws {
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let posicao = try #require(vaga.posicoes.first)
        let outraVaga = UUID()
        let viewModel = viewModel(painel)
        await viewModel.carregar()

        viewModel.aplicar(.vaga(VagaCancelada(vagaID: vaga.vaga.id, estado: .cancelada, posicoesCanceladas: 1)),
                          alvoID: vaga.vaga.id, vagaID: vaga.vaga.id)

        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id) == .vagaCancelada)
        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id, posicao: posicao.id) == .vagaCancelada)
        #expect(viewModel.resultadoParaAviso(vaga: nil) == .vagaCancelada)
        #expect(viewModel.resultadoParaAviso(vaga: outraVaga) == nil)
        #expect(viewModel.resultadoParaAviso(vaga: outraVaga, posicao: UUID()) == nil)
        await viewModel.releituraAposCancelamento?.value
    }

    @Test("Posição cancelada avisa no turno dela e na vaga, e não no turno de outra posição nem em outra vaga")
    func posicaoCanceladaSoNoProprioTurno() async throws {
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let posicao = try #require(vaga.posicoes.first)
        let viewModel = viewModel(painel)
        await viewModel.carregar()

        let cancelamento = ResultadoCancelamento(posicaoID: posicao.id, falta: false, reaberta: true, novaPosicaoID: UUID())
        viewModel.aplicar(.posicao(cancelamento), alvoID: posicao.id, vagaID: vaga.vaga.id)

        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id, posicao: posicao.id) == .posicaoCancelada(reaberta: true))
        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id) == .posicaoCancelada(reaberta: true))
        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id, posicao: UUID()) == nil)
        #expect(viewModel.resultadoParaAviso(vaga: UUID(), posicao: posicao.id) == nil)
        await viewModel.releituraAposCancelamento?.value
    }

    @Test("Cancelamento na fila avisa só no alvo: na vaga inteira ou na posição")
    func cancelamentoNaFilaSoNoAlvo() async throws {
        let painel = try PainelDeTeste.painel()
        let vaga = try #require(painel.vagas.first)
        let posicao = try #require(vaga.posicoes.first)
        let viewModel = viewModel(painel)
        await viewModel.carregar()

        viewModel.aplicar(.naFila, alvoID: posicao.id, vagaID: vaga.vaga.id)
        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id, posicao: posicao.id) == .cancelamentoNaFila)
        #expect(viewModel.resultadoParaAviso(vaga: UUID(), posicao: posicao.id) == nil)

        viewModel.aplicar(.naFila, alvoID: vaga.vaga.id, vagaID: vaga.vaga.id)
        #expect(viewModel.resultadoParaAviso(vaga: vaga.vaga.id) == .cancelamentoNaFila)
        #expect(viewModel.resultadoParaAviso(vaga: UUID()) == nil)
    }

    @Test("Presença confirmada avisa no turno confirmado, e não em outra vaga")
    func presencaConfirmadaSoNoProprioTurno() async throws {
        let viewModel = viewModel(try PainelDeTeste.painel(pendente: true))
        await viewModel.carregar()
        let turno = try #require(viewModel.pendentes.first)

        await viewModel.confirmarPresenca(turno)

        #expect(viewModel.resultado == .presencaConfirmada)
        #expect(viewModel.resultadoParaAviso(vaga: turno.vaga.id, posicao: turno.posicao.id) == .presencaConfirmada)
        #expect(viewModel.resultadoParaAviso(vaga: nil) == .presencaConfirmada)
        #expect(viewModel.resultadoParaAviso(vaga: UUID(), posicao: UUID()) == nil)
    }

    @Test("Vaga reaberta por atraso avisa no turno reaberto, e não em outra vaga")
    func reaberturaSoNoProprioTurno() async throws {
        let viewModel = viewModel(try PainelDeTeste.painel(emAtraso: true))
        await viewModel.carregar()
        let turno = try #require(viewModel.emAtraso.first)

        viewModel.pedirReabertura(turno)
        await viewModel.confirmarReabertura()?.value

        #expect(viewModel.resultadoParaAviso(vaga: turno.vaga.id, posicao: turno.posicao.id) == .vagaReaberta)
        #expect(viewModel.resultadoParaAviso(vaga: UUID(), posicao: UUID()) == nil)
    }
}

/// O que o acompanhamento guarda e é de todas as telas: a pergunta de reabrir e as mensagens de uma ação. Um aviso que abre
/// outra tela as leva, e a resposta atrasada da anterior não escreve por cima.
@MainActor
@Suite("Acompanhamento quando um aviso abre outra tela")
struct AcompanhamentoComOutraTelaTests {
    /// A confirmação fica presa no portão e depois responde, ou falha.
    private func pendente(
        falhando: Bool
    ) async throws -> (viewModel: AcompanhamentoViewModel, portao: Portao, chamadas: Contador) {
        let portao = Portao()
        let chamadas = Contador()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { try PainelDeTeste.painel(pendente: true) },
            confirmar: { _ in
                await chamadas.somar()
                await portao.esperar()
                if falhando { throw ErroDaApi(codigo: .semRede) }
                return PainelDeTeste.confirmado
            },
            reabrir: { _ in PainelDeTeste.reaberto },
            agora: { agoraDoTeste }
        )
        await viewModel.carregar()
        return (viewModel, portao, chamadas)
    }

    private func turno(_ viewModel: AcompanhamentoViewModel) throws -> TurnoAcompanhado {
        try #require(viewModel.turno(turnoID: PainelDeTeste.turnoID))
    }

    private func confirmar(
        _ viewModel: AcompanhamentoViewModel, _ chamadas: Contador
    ) async throws -> Task<Void, Never> {
        let atual = try turno(viewModel)
        let tarefa = Task { await viewModel.confirmarPresenca(atual) }
        try await esperarChamada(chamadas)
        return tarefa
    }

    /// Espera o pedido sair, com prazo: sem ele o teste reprova em vez de ficar parado.
    private func esperarChamada(_ chamadas: Contador) async throws {
        for _ in 0..<500 {
            if await chamadas.valor > 0 { return }
            try await Task.sleep(for: .milliseconds(10))
        }
        Issue.record("o pedido não saiu")
    }

    @Test("A falha que chega depois não aparece na tela que o aviso abriu")
    func falhaAtrasada() async throws {
        let (viewModel, portao, chamadas) = try await pendente(falhando: true)
        let tarefa = try await confirmar(viewModel, chamadas)

        viewModel.telaAberta(depoisDe: 1)
        await portao.abrir()
        await tarefa.value

        #expect(viewModel.falha == nil)
    }

    @Test("A confirmação que chega depois vale no painel e não deixa mensagem na outra tela")
    func sucessoAtrasado() async throws {
        let (viewModel, portao, chamadas) = try await pendente(falhando: false)
        let tarefa = try await confirmar(viewModel, chamadas)

        viewModel.telaAberta(depoisDe: 1)
        await portao.abrir()
        await tarefa.value

        #expect(viewModel.resultado == nil)
        #expect(viewModel.chegada(try turno(viewModel)) == .verificada)
    }

    @Test("Sem aviso novo, a falha continua: é a mesma tela")
    func mesmaTela() async throws {
        let (viewModel, portao, chamadas) = try await pendente(falhando: true)
        let tarefa = try await confirmar(viewModel, chamadas)

        viewModel.telaAberta(depoisDe: 0)
        await portao.abrir()
        await tarefa.value
        viewModel.telaAberta(depoisDe: 0)

        #expect(viewModel.falha != nil)
    }

    @Test("A pergunta de reabrir sai com a tela do aviso, e reler o painel não a tira")
    func perguntaDeReabrir() async throws {
        let reaberturas = Contador()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: { try PainelDeTeste.painel(emAtraso: true) },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in
                await reaberturas.somar()
                return PainelDeTeste.reaberto
            },
            agora: { agoraDoTeste }
        )
        await viewModel.carregar()
        viewModel.pedirReabertura(try turno(viewModel))
        try #require(viewModel.reaberturaEmConfirmacao != nil)

        await viewModel.carregar()
        #expect(viewModel.reaberturaEmConfirmacao != nil)

        viewModel.telaAberta(depoisDe: 1)
        #expect(viewModel.reaberturaEmConfirmacao == nil)
        #expect(viewModel.confirmarReabertura() == nil)
        #expect(await reaberturas.valor == 0)
    }

    @Test("O cancelamento pedido numa tela não deixa mensagem na que o aviso abriu")
    func cancelamentoAtrasado() async throws {
        let portao = Portao()
        let chamadas = Contador()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                Painel(estabelecimentoID: PainelDeTeste.casa,
                       vagas: [try PainelDeTeste.vaga(inicioEm: 48 * hora, posicoes: [PainelDeTeste.posicao()])],
                       checkinsPendentes: [])
            },
            confirmar: { _ in PainelDeTeste.confirmado },
            reabrir: { _ in PainelDeTeste.reaberto },
            cancelarPosicao: { _, _ in
                await chamadas.somar()
                await portao.esperar()
                return PainelDeTeste.reaberto
            },
            agora: { agoraDoTeste }
        )
        await viewModel.carregar()
        let atual = try turno(viewModel)
        let folha = try #require(viewModel.criarCancelamento(de: atual))
        folha.motivo = .mudancaDePlanos
        let tarefa = Task { await folha.confirmar() }
        try await esperarChamada(chamadas)

        viewModel.telaAberta(depoisDe: 1)
        await portao.abrir()
        await tarefa.value

        #expect(viewModel.resultado == nil)
    }
}
