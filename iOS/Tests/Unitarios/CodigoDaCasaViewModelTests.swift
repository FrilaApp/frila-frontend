import CryptoKit
import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import SwiftUI
import Testing
import UIKit

private final class ApiClienteDubleCheckinCasa: ApiClienteEncaminhador, @unchecked Sendable {
    var aoGerarCodigo: ((UUID) async throws -> CodigoDeCheckin)?

    override func gerarCodigoCheckin(turnoID: UUID) async throws -> CodigoDeCheckin {
        if let aoGerarCodigo {
            return try await aoGerarCodigo(turnoID)
        }
        return try await base.gerarCodigoCheckin(turnoID: turnoID)
    }
}

@Suite("Código da Casa no Check-in Semiautomático (Visão Contratante)")
struct CodigoDaCasaViewModelTests {
    private let turnoID = UUID(uuidString: "11111111-1111-1111-1111-111111111111")!

    @Test("Carrega código com zeros à esquerda preservados e segundos restantes do servidor")
    @MainActor
    func carregaCodigoComSucesso() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { id in
            CodigoDeCheckin(
                turnoID: id,
                codigo: "049215",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        #expect(vm.estado == .carregando)

        await vm.carregar()

        #expect(vm.estado == .mostrando(codigo: "049215"))
        #expect(vm.segundosRestantes == 300)
        #expect(!vm.renovando)
    }

    @Test("Passo do relógio monotônico decrementa segundos restantes e renova ao zerar")
    @MainActor
    func passoDoRelogioERenovacao() async {
        let api = ApiClienteDubleCheckinCasa()
        var chamadas = 0
        api.aoGerarCodigo = { id in
            chamadas += 1
            let codigo = chamadas == 1 ? "012345" : "987654"
            return CodigoDeCheckin(
                turnoID: id,
                codigo: codigo,
                expiraEm: Date().addingTimeInterval(10),
                segundosRestantes: 10
            )
        }

        var instanteAtual = ContinuousClock.now
        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api, agora: { instanteAtual })

        await vm.carregar()
        #expect(vm.estado == .mostrando(codigo: "012345"))
        #expect(vm.segundosRestantes == 10)

        // Avança 4 segundos
        instanteAtual = instanteAtual + .seconds(4)
        vm.passo()
        #expect(vm.segundosRestantes == 6)

        // Avança 6 segundos adicionais (atinge zero)
        instanteAtual = instanteAtual + .seconds(6)
        vm.passo()

        // Vencido, a contagem só adianta a próxima pergunta: quem pergunta é o laço.
        #expect(vm.renovando)
        #expect(chamadas == 1)
        await vm.perguntarDeNovo()
        #expect(chamadas == 2)
        #expect(vm.estado == .mostrando(codigo: "987654"))
        #expect(!vm.renovando)
    }

    @Test("Formatação de segundos restantes em minutos e segundos")
    func formatacaoDeSegundos() {
        #expect(CodigoDaCasaViewModel.formatar(segundos: 300) == "5:00")
        #expect(CodigoDaCasaViewModel.formatar(segundos: 272) == "4:32")
        #expect(CodigoDaCasaViewModel.formatar(segundos: 59) == "0:59")
        #expect(CodigoDaCasaViewModel.formatar(segundos: 9) == "0:09")
        #expect(CodigoDaCasaViewModel.formatar(segundos: 0) == "0:00")
        #expect(CodigoDaCasaViewModel.formatar(segundos: -15) == "0:00")
    }

    @Test("checkin_pendente mapeia para estado semCodigoParaEsteCheckin")
    @MainActor
    func checkinPendenteMapeiaSemCodigoParaEsteCheckin() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { _ in
            throw ErroDaApi(codigo: .checkinPendente)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .semCodigoParaEsteCheckin)
        #expect(vm.segundosRestantes == 0)
    }

    @Test("checkin_pendente com o check-in feito: sem espera de chegada, e a releitura continua batendo no servidor (D-23)")
    @MainActor
    func checkinPendenteNaoViraEsperaDeChegadaERelePeloServidor() async {
        let api = ApiClienteDubleCheckinCasa()
        var chamadas = 0
        api.aoGerarCodigo = { _ in
            chamadas += 1
            throw ErroDaApi(codigo: .checkinPendente)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(chamadas == 1)
        #expect(vm.estado == .semCodigoParaEsteCheckin, "o check-in já foi feito: a casa não espera a chegada")

        // A releitura de 5 em 5 s continua: o profissional pode voltar e tocar de novo a menos de 50 m.
        await vm.perguntarDeNovo()
        await vm.perguntarDeNovo()
        #expect(chamadas == 3)
        #expect(vm.estado == .semCodigoParaEsteCheckin)
    }

    @Test("Sem código para este check-in: quando o profissional toca de novo perto, a releitura mostra o código do servidor")
    @MainActor
    func semCodigoParaEsteCheckinViraMostrandoNaReleitura() async {
        let api = ApiClienteDubleCheckinCasa()
        var codigoDisponivel = false
        api.aoGerarCodigo = { id in
            if !codigoDisponivel { throw ErroDaApi(codigo: .checkinPendente) }
            return CodigoDeCheckin(turnoID: id, codigo: "031784", expiraEm: Date().addingTimeInterval(240), segundosRestantes: 240)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(vm.estado == .semCodigoParaEsteCheckin)

        // O profissional entra e toca de novo a menos de 50 m: o servidor passa a devolver o código.
        codigoDisponivel = true
        await vm.perguntarDeNovo()

        #expect(vm.estado == .mostrando(codigo: "031784"))
        #expect(vm.segundosRestantes == 240)
    }

    @Test("Sem código para este check-in: 409 de novo na releitura mantém o estado, e erro de rede não vira falhou")
    @MainActor
    func semCodigoParaEsteCheckinMantemEstadoNaReleitura() async {
        let api = ApiClienteDubleCheckinCasa()
        var erroDaVez: ErroDaApi = ErroDaApi(codigo: .checkinPendente)
        var chamadas = 0
        api.aoGerarCodigo = { _ in
            chamadas += 1
            throw erroDaVez
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(vm.estado == .semCodigoParaEsteCheckin)

        await vm.perguntarDeNovo()
        #expect(chamadas == 2, "a releitura bateu no servidor")
        #expect(vm.estado == .semCodigoParaEsteCheckin)

        erroDaVez = ErroDaApi(codigo: .semRede)
        await vm.perguntarDeNovo()
        #expect(chamadas == 3, "a releitura bateu no servidor")
        #expect(vm.estado == .semCodigoParaEsteCheckin, "erro de rede na releitura não troca para falhou")
    }

    @Test("checkin_ja_confirmado mapeia para estado jaVerificado")
    @MainActor
    func checkinJaConfirmadoMapeiaJaVerificado() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { _ in
            throw ErroDaApi(codigo: .checkinJaConfirmado)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .jaVerificado)
    }

    @Test("codigo_bloqueado encerrado mapeia para estado encerrado")
    @MainActor
    func codigoBloqueadoMapeiaEncerrado() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { _ in
            throw ErroDaApi(codigo: .codigoBloqueado, detalhes: "encerrado")
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .encerrado)
    }

    @Test("recurso_desligado mapeia para estado indisponivel")
    @MainActor
    func recursoDesligadoMapeiaIndisponivel() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { _ in
            throw ErroDaApi(codigo: .semPermissao, detalhes: "recurso_desligado")
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .indisponivel)
    }

    @Test("fora_da_janela mapeia para estado foraDaJanela")
    @MainActor
    func foraDaJanelaMapeiaForaDaJanela() async {
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { _ in
            throw ErroDaApi(codigo: .foraDaJanela)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .foraDaJanela)
    }

    @Test("Erro de rede mapeia para falhou e tentarDeNovo recupera")
    @MainActor
    func falhaDeRedeETentarDeNovo() async {
        let api = ApiClienteDubleCheckinCasa()
        var falhar = true
        api.aoGerarCodigo = { id in
            if falhar {
                throw ErroDaApi(codigo: .semRede)
            }
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "777888",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()

        #expect(vm.estado == .falhou)

        // Recupera a conexão e tenta novamente
        falhar = false
        vm.tentarDeNovo()
        await vm.perguntarDeNovo()

        #expect(vm.estado == .mostrando(codigo: "777888"))
        #expect(vm.segundosRestantes == 300)
    }

    @Test("Acessibilidade: código por extenso soletra dígitos individuais para VoiceOver")
    func codigoPorExtensoSoletraDigitos() {
        let soletrado = TextosDoCheckinPorCodigoCasa.codigoPorExtenso("049215")
        #expect(soletrado.contains("0 4 9 2 1 5"))
    }

    @Test("Single-flight: chamadas concorrentes a carregar não disparam múltiplas requisições em voo")
    @MainActor
    func singleFlightEvitaRequisicoesConcorrentes() async {
        let api = ApiClienteDubleCheckinCasa()
        var chamadas = 0
        api.aoGerarCodigo = { id in
            chamadas += 1
            try await Task.sleep(nanoseconds: 50_000_000) // 50ms
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "123456",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)

        // Dispara duas chamadas concorrentes
        async let t1: () = vm.carregar()
        async let t2: () = vm.carregar()
        _ = await (t1, t2)

        #expect(chamadas == 1)
        #expect(vm.estado == .mostrando(codigo: "123456"))
    }

    @Test("A releitura dispara aoConfirmar quando o servidor responde checkin_ja_confirmado")
    @MainActor
    func releituraDisparaAoConfirmarQuandoJaVerificado() async {
        let api = ApiClienteDubleCheckinCasa()
        var jaConfirmou = false
        api.aoGerarCodigo = { id in
            if jaConfirmou {
                throw ErroDaApi(codigo: .checkinJaConfirmado)
            }
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "654321",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        var confirmacaoDisparada = false
        let vm = CodigoDaCasaViewModel(
            turnoID: turnoID,
            api: api,
            aoConfirmar: {
                confirmacaoDisparada = true
            }
        )

        await vm.carregar()
        #expect(vm.estado == .mostrando(codigo: "654321"))
        #expect(!confirmacaoDisparada)

        // Profissional validou no backend
        jaConfirmou = true
        await vm.perguntarDeNovo()

        #expect(vm.estado == .jaVerificado)
        #expect(confirmacaoDisparada)
    }

    @Test("código em exibição que vence depois de 15 min do check-in vira semCodigoParaEsteCheckin e continua relendo")
    @MainActor
    func renovacaoDepoisDe15MinutosViraSemCodigoEContinuaRelendo() async {
        let api = ApiClienteDubleCheckinCasa()
        var passouDe15Min = false
        var chamadas = 0
        api.aoGerarCodigo = { id in
            chamadas += 1
            if passouDe15Min { throw ErroDaApi(codigo: .checkinPendente) }
            return CodigoDeCheckin(turnoID: id, codigo: "847291", expiraEm: Date().addingTimeInterval(300), segundosRestantes: 300)
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(vm.estado == .mostrando(codigo: "847291"))

        passouDe15Min = true
        await vm.perguntarDeNovo()
        #expect(vm.estado == .semCodigoParaEsteCheckin)
        let depois = chamadas

        await vm.perguntarDeNovo()
        #expect(chamadas == depois + 1, "sem código para este check-in, a releitura continua batendo no servidor")
        #expect(vm.estado == .semCodigoParaEsteCheckin)
    }

    @Test("A releitura não sai quando há chamada em voo")
    @MainActor
    func releituraNaoSaiComChamadaEmVoo() async {
        let api = ApiClienteDubleCheckinCasa()
        var chamadas = 0
        api.aoGerarCodigo = { id in
            chamadas += 1
            try await Task.sleep(nanoseconds: 50_000_000)
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "123456",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)

        // Dispara carga inicial e releitura concorrente
        async let t1: () = vm.carregar()
        async let t2: () = vm.perguntarDeNovo()
        _ = await (t1, t2)

        #expect(chamadas == 1)
        #expect(vm.estado == .mostrando(codigo: "123456"))
    }

    @Test("A releitura não sai quando a tarefa foi cancelada ao sair da tela")
    @MainActor
    func releituraParaAoCancelarTarefa() async {
        let api = ApiClienteDubleCheckinCasa()
        var chamadas = 0
        api.aoGerarCodigo = { id in
            chamadas += 1
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "123456",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(chamadas == 1)

        // Tarefa cancelada (como ao fechar ou sair da tela)
        let tarefaCancelada = Task { @MainActor in
            #expect(Task.isCancelled)
            await vm.perguntarDeNovo()
        }
        tarefaCancelada.cancel()
        await tarefaCancelada.value

        #expect(chamadas == 1)
    }

    @Test("Erro de rede na releitura periódica mantém o estado da tela intacto (não troca para falhou)")
    @MainActor
    func erroDeRedeNaReleituraNaoTrocaEstado() async {
        let api = ApiClienteDubleCheckinCasa()
        var falhaDeRede = false
        var emitirCodigo = false
        api.aoGerarCodigo = { id in
            if falhaDeRede {
                throw ErroDaApi(codigo: .semRede)
            }
            if !emitirCodigo {
                throw ErroDaApi(codigo: .checkinPendente)
            }
            return CodigoDeCheckin(
                turnoID: id,
                codigo: "654321",
                expiraEm: Date().addingTimeInterval(300),
                segundosRestantes: 300
            )
        }

        emitirCodigo = true
        let vm = CodigoDaCasaViewModel(turnoID: turnoID, api: api)
        await vm.carregar()
        #expect(vm.estado == .mostrando(codigo: "654321"))

        // Nova oscilação de rede com código em exibição: mantém mostrando com o código
        falhaDeRede = true
        await vm.perguntarDeNovo()
        #expect(vm.estado == .mostrando(codigo: "654321"))
        #expect(vm.segundosRestantes == 300)
    }
}

private extension CodigoDaCasaViewModel {
    /// A pergunta seguinte do laço, sem esperar o intervalo dele.
    @MainActor
    func perguntarDeNovo() async {
        let inicio = Date()
        guard let periodo = try? Periodo(inicio: inicio, fim: inicio.addingTimeInterval(3600)) else { return }
        adiantar()
        _ = await volta(periodo, agora: inicio, turnoAberto: true)
    }
}

/// Meia-noite de um dia qualquer em Brasília, e o meio-dia do mesmo dia.
private let meiaNoite = Date(timeIntervalSince1970: 1_799_982_000)
private let meioDia = meiaNoite.addingTimeInterval(12 * 3600)

/// Um cartão na tela, com o relógio monotônico, a hora do aparelho, o painel e o servidor na mão do teste.
@MainActor
private final class CartaoNaTela {
    enum Resposta {
        case codigo(validade: Int)
        case erro(CodigoErroAPI)
    }

    var instante = ContinuousClock.now
    var aparelho: Date
    let periodo: Periodo
    var servidor: Resposta = .erro(.foraDaJanela)
    var turnoAberto: @MainActor () -> Bool = { true }
    var relerPainel: @MainActor () async -> Void = {}
    var segurarResposta = false
    private var segurada: CheckedContinuation<Void, Never>?
    private(set) var pedidos = 0
    private(set) var releiturasDoPainel = 0
    private(set) var vm: CodigoDaCasaViewModel!
    private var voltasRestantes = 0
    private var laco: Task<Void, Never>?

    /// O turno dura 4 h a partir de `inicio`; o check-in abre uma hora antes.
    init(inicio: Date = meioDia, aparelho: Date) throws {
        periodo = try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600))
        self.aparelho = aparelho
        let api = ApiClienteDubleCheckinCasa()
        api.aoGerarCodigo = { [unowned self] id in try await responder(id) }
        vm = CodigoDaCasaViewModel(turnoID: UUID(), api: api, agora: { [unowned self] in instante })
    }

    private func responder(_ turnoID: UUID) async throws -> CodigoDeCheckin {
        pedidos += 1
        if segurarResposta {
            segurarResposta = false
            await withCheckedContinuation { segurada = $0 }
        }
        switch servidor {
        case let .codigo(validade):
            return CodigoDeCheckin(turnoID: turnoID, codigo: "049215", expiraEm: Date().addingTimeInterval(300), segundosRestantes: validade)
        case let .erro(codigo):
            throw ErroDaApi(codigo: codigo)
        }
    }

    func contarReleitura() { releiturasDoPainel += 1 }

    /// Solta a resposta que ficou presa.
    func responderAgora() {
        segurada?.resume()
        segurada = nil
    }

    private func avancarRelogios() {
        instante = instante + .seconds(1)
        aparelho += 1
    }

    // MARK: O laço

    func entrar() async {
        vm.adiantar()
        await volta()
    }

    /// Um segundo na tela: uma volta do laço.
    func segundo() async {
        avancarRelogios()
        await volta()
    }

    func passar(_ segundos: Int) async {
        for _ in 0 ..< segundos { await segundo() }
    }

    private func volta() async {
        if await vm.volta(periodo, agora: aparelho, turnoAberto: turnoAberto()) {
            releiturasDoPainel += 1
            await relerPainel()
        }
    }

    func tocar() async { vm.tentarDeNovo() }
    func voltarAoApp() async { vm.adiantar() }
    var pedindo: Bool { vm.pedindo }
    var encerrado: Bool { vm.turnoEncerrado }

    /// O laço de verdade, com o segundo na mão do teste, por `segundos` voltas; o painel relido não segura o laço.
    func acompanhar(voltas segundos: Int, relerPainel: @escaping @MainActor @Sendable () async -> Void) async {
        voltasRestantes = segundos
        laco = Task {
            await vm.acompanhar(
                periodo, hora: { self.aparelho }, turnoAberto: { true }, relerPainel: relerPainel,
                dormir: { await self.dormirUmSegundo() }
            )
        }
        await laco?.value
    }

    private func dormirUmSegundo() async {
        avancarRelogios()
        voltasRestantes -= 1
        if voltasRestantes == 0 { laco?.cancel() }
        await Task.yield()
    }
}

/// A fase do app na mão do teste.
@Observable @MainActor
private final class FaseDoApp {
    var fase = ScenePhase.active
}

/// O cartão de verdade, com a fase que o teste manda.
private struct CartaoComFase: View {
    let app: FaseDoApp
    let viewModel: CodigoDaCasaViewModel
    let periodo: Periodo

    var body: some View {
        CartaoDoCodigoDaCasa(viewModel: viewModel, periodo: periodo, turnoAberto: { true }, relerPainel: {})
            .environment(\.scenePhase, app.fase)
    }
}

@Suite("O cartão do código e a fase do app")
@MainActor
struct CartaoDoCodigoDaCasaFaseTests {
    private func esperar(ate prazo: Duration, _ condicao: () -> Bool) async {
        let fim = ContinuousClock.now + prazo
        while !condicao(), ContinuousClock.now < fim { try? await Task.sleep(for: .milliseconds(100)) }
    }

    @Test("Ativo, inativo e ativo: nada é pedido com o app inativo, e a volta pergunta na hora", .timeLimit(.minutes(1)))
    func ativoInativoAtivo() async throws {
        let api = ApiClienteDubleCheckinCasa()
        var pedidos = 0
        api.aoGerarCodigo = { id in
            pedidos += 1
            return CodigoDeCheckin(turnoID: id, codigo: "049215", expiraEm: Date().addingTimeInterval(300), segundosRestantes: 300)
        }
        let inicio = Date()
        let app = FaseDoApp()
        let tela = CartaoComFase(
            app: app, viewModel: CodigoDaCasaViewModel(turnoID: UUID(), api: api),
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600))
        )
        let cena = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let janela = UIWindow(windowScene: cena)
        janela.rootViewController = UIHostingController(rootView: tela)
        janela.makeKeyAndVisible()
        defer {
            janela.isHidden = true
            janela.rootViewController = nil
        }

        await esperar(ate: .seconds(10)) { pedidos == 1 }
        #expect(pedidos == 1)

        // Com o código na tela a releitura é de 5 em 5 s: em 7 s inativo sairia ao menos uma.
        app.fase = .inactive
        try await Task.sleep(for: .seconds(7))
        #expect(pedidos == 1)

        app.fase = .active
        await esperar(ate: .seconds(3)) { pedidos == 2 }
        #expect(pedidos == 2)
    }
}

/// O painel da casa com um check-in manual por confirmar, numa posição que o teste fecha quando quiser.
private final class ApiClienteDePainel: ApiClienteEncaminhador, @unchecked Sendable {
    var cumprida = false
    let turnoID = UUID()
    let posicaoID = UUID()

    override func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel {
        let inicio = meioDia
        let vaga = VagaResumo(
            id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600)), valor: Dinheiro(centavos: 12000),
            origem: nil
        )
        let posicao = PosicaoNoPainel(
            id: posicaoID, estado: cumprida ? .cumprida : .confirmada, profissional: nil, turnoID: turnoID,
            verificacao: .pendente, emAtraso: false
        )
        return Painel(
            estabelecimentoID: id,
            vagas: [VagaNoPainel(vaga: vaga, modo: .urgencia, estado: .publicada, alertaVagaVazia: false, candidatosPendentes: 0, posicoes: [posicao])],
            checkinsPendentes: [turnoID]
        )
    }
}

@Suite("O laço que pergunta o código da casa")
@MainActor
struct LacoDoCodigoDaCasaTests {
    @Test("Virada da meia-noite com o aparelho 20 min atrasado: o código vem em até um minuto")
    func viradaComAparelhoAtrasado() async throws {
        // Turno de 01h a 05h: o check-in abre à 0h, e o aparelho ainda marca 23h40 da véspera.
        let cartao = try CartaoNaTela(inicio: meiaNoite.addingTimeInterval(3600), aparelho: meiaNoite.addingTimeInterval(-20 * 60))
        await cartao.entrar()
        #expect(cartao.vm.estado == .foraDaJanela)

        cartao.servidor = .codigo(validade: 300)
        await cartao.passar(60)

        #expect(cartao.vm.estado == .mostrando(codigo: "049215"))
        #expect(cartao.pedidos == 2)
    }

    @Test("Virada da meia-noite com o aparelho 20 min adiantado: a rede volta e o código vem sozinho")
    func viradaComAparelhoAdiantado() async throws {
        // Turno até 23h55; o servidor está em 23h50 e o aparelho já marca 00h10 do dia seguinte.
        let cartao = try CartaoNaTela(inicio: meiaNoite.addingTimeInterval(19 * 3600 + 55 * 60), aparelho: meiaNoite.addingTimeInterval(24 * 3600 + 10 * 60))
        cartao.servidor = .erro(.semRede)
        await cartao.entrar()
        #expect(cartao.vm.estado == .falhou)

        cartao.servidor = .codigo(validade: 300)
        await cartao.passar(60)

        #expect(cartao.vm.estado == .mostrando(codigo: "049215"))
    }

    @Test("Toque com a consulta suspensa: nada fica carregando, o erro devolve o botão e a tentativa seguinte traz o código")
    func toqueDuranteAConsulta() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(-2 * 3600))
        await cartao.entrar()
        await cartao.passar(59)
        cartao.segurarResposta = true
        let presa = Task { await cartao.segundo() }
        while cartao.pedidos < 2 { await Task.yield() }

        await cartao.tocar()
        #expect(cartao.vm.estado == .foraDaJanela, "o toque não apaga o que está na tela")
        #expect(cartao.pedindo)
        #expect(cartao.pedidos == 2, "uma consulta por vez")

        cartao.servidor = .erro(.semRede)
        cartao.responderAgora()
        await presa.value
        #expect(cartao.vm.estado == .foraDaJanela)

        // O toque dado durante a consulta vale para logo depois dela; o erro desliga o "pedindo".
        await cartao.segundo()
        #expect(cartao.pedidos == 3)
        #expect(cartao.vm.estado == .foraDaJanela)
        #expect(!cartao.pedindo)

        cartao.servidor = .codigo(validade: 300)
        await cartao.tocar()
        await cartao.segundo()
        #expect(cartao.vm.estado == .mostrando(codigo: "049215"))
        #expect(cartao.pedidos == 4)
    }

    @Test("Toque durante uma consulta que traz o código: a própria resposta o atende, sem segundo pedido")
    func toqueAtendidoPelaResposta() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(-2 * 3600))
        await cartao.entrar()
        await cartao.passar(59)
        cartao.segurarResposta = true
        let presa = Task { await cartao.segundo() }
        while cartao.pedidos < 2 { await Task.yield() }

        await cartao.tocar()
        cartao.servidor = .codigo(validade: 300)
        cartao.responderAgora()
        await presa.value
        #expect(cartao.vm.estado == .mostrando(codigo: "049215"))
        #expect(!cartao.pedindo)

        await cartao.passar(4)
        #expect(cartao.pedidos == 2)
        await cartao.segundo()
        #expect(cartao.pedidos == 3, "a releitura dos 5 s")
    }

    @Test("Consulta cancelada no ar não gasta o minuto do painel, e o toque que a pediu continua valendo")
    func consultaCanceladaNoAr() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(-2 * 3600))
        await cartao.entrar()
        await cartao.passar(59)
        cartao.segurarResposta = true
        let presa = Task { await cartao.segundo() }
        while cartao.pedidos < 2 { await Task.yield() }

        presa.cancel()
        cartao.responderAgora()
        await presa.value
        #expect(cartao.releiturasDoPainel == 1, "a consulta cancelada não relê o painel")

        // O app volta: pergunta na hora, e o painel é relido porque o minuto não foi gasto.
        await cartao.entrar()
        #expect(cartao.pedidos == 3)
        #expect(cartao.releiturasDoPainel == 2)

        // Longe dos dias do turno só o toque pergunta.
        let longe = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(2 * 86_400))
        await longe.entrar()
        await longe.tocar()
        longe.segurarResposta = true
        let cancelada = Task { await longe.segundo() }
        while longe.pedidos < 2 { await Task.yield() }
        cancelada.cancel()
        longe.responderAgora()
        await cancelada.value
        #expect(longe.pedindo)

        await longe.segundo()
        #expect(longe.pedidos == 3)
        #expect(!longe.pedindo)
    }

    @Test("Vencimento, intervalo, toque e volta ao app na mesma hora: um pedido só")
    func umPedidoPorVez() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia)
        // O código vence aos 10 s: na mesma volta caem o vencimento e a releitura dos 5 s.
        cartao.servidor = .codigo(validade: 10)
        await cartao.entrar()
        await cartao.passar(4)
        cartao.servidor = .codigo(validade: 5)
        await cartao.segundo()
        cartao.servidor = .codigo(validade: 300)
        await cartao.passar(4)
        #expect(cartao.pedidos == 2, "a entrada e a releitura dos 5 s")

        await cartao.tocar()
        await cartao.voltarAoApp()
        await cartao.segundo()
        #expect(cartao.pedidos == 3)

        await cartao.passar(4)
        #expect(cartao.pedidos == 3)
        await cartao.segundo()
        #expect(cartao.pedidos == 4)
    }

    @Test("Turno que o servidor já deu por encerrado: nem intervalo, nem vencimento, nem toque perguntam")
    func paraDepoisDoFim() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(4 * 3600 + 60))
        await cartao.entrar()
        cartao.turnoAberto = { false }

        await cartao.passar(300)
        await cartao.tocar()
        await cartao.voltarAoApp()
        await cartao.segundo()

        #expect(cartao.pedidos == 1)
        #expect(cartao.vm.estado == .foraDaJanela)
        #expect(cartao.encerrado)
        #expect(!cartao.pedindo)

        let comCodigo = try CartaoNaTela(aparelho: meioDia)
        comCodigo.servidor = .codigo(validade: 30)
        await comCodigo.entrar()
        comCodigo.turnoAberto = { false }

        await comCodigo.passar(29)
        #expect(comCodigo.vm.estado == .mostrando(codigo: "049215"), "o código na tela fica até vencer")
        await comCodigo.passar(31)
        #expect(comCodigo.vm.estado == .foraDaJanela)
        #expect(comCodigo.pedidos == 1)
    }

    @Test("A posição vira cumprida até 5 min depois do fim: o cartão para, e a chegada por confirmar fica na tela")
    func posicaoViraCumprida() async throws {
        let api = ApiClienteDePainel()
        let painel = AcompanhamentoViewModel(api: api, estabelecimentoID: UUID())
        await painel.carregar()
        let turnoID = api.turnoID
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(4 * 3600 + 1))
        cartao.turnoAberto = { painel.turno(turnoID: turnoID).map { $0.posicao.estado == .confirmada } ?? true }
        cartao.relerPainel = { await painel.atualizarEmSilencio(para: turnoID) }

        // Depois do fim o servidor responde "fora da janela", como antes de abrir: quem encerra é o painel.
        await cartao.entrar()
        await cartao.passar(240)
        #expect(cartao.pedidos == 5)
        #expect(cartao.releiturasDoPainel == 5)

        api.cumprida = true
        await cartao.passar(60)
        await cartao.passar(600)

        #expect(cartao.pedidos == 6)
        #expect(cartao.releiturasDoPainel == 6)
        #expect(cartao.encerrado)
        #expect(cartao.vm.estado == .foraDaJanela)
        let turno = try #require(painel.turno(turnoID: turnoID))
        #expect(turno.posicao.estado == .cumprida)
        #expect(painel.chegada(turno) == .manualPendente, "o cartão e a confirmação continuam na tela")
    }

    // Com o painel esperado dentro do laço, o teste para no prazo em vez de ficar pendurado.
    @Test("Painel que não responde não segura o laço, e é relido no máximo uma vez por minuto", .timeLimit(.minutes(1)))
    func painelLentoNaoTrava() async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(-2 * 3600))
        await cartao.acompanhar(voltas: 181) {
            cartao.contarReleitura()
            try? await Task.sleep(for: .seconds(3600))
        }

        #expect(cartao.pedidos == 4)
        #expect(cartao.releiturasDoPainel == 4)
        #expect(cartao.vm.estado == .foraDaJanela)
    }

    @Test("Ritmo: 1 min fora da janela, 5 s perto da abertura e com o código; o painel só é relido sem código, uma vez por minuto")
    func ritmo() async throws {
        let abertura = meioDia.addingTimeInterval(-3600)
        let longe = try CartaoNaTela(aparelho: abertura.addingTimeInterval(-3600))
        await longe.entrar()
        await longe.passar(59)
        #expect(longe.pedidos == 1)
        await longe.segundo()
        #expect(longe.pedidos == 2)
        #expect(longe.releiturasDoPainel == 2)

        let perto = try CartaoNaTela(aparelho: abertura.addingTimeInterval(-4 * 60))
        await perto.entrar()
        await perto.passar(60)
        #expect(perto.pedidos == 13)
        #expect(perto.releiturasDoPainel == 2)

        let comCodigo = try CartaoNaTela(aparelho: meioDia)
        comCodigo.servidor = .codigo(validade: 300)
        await comCodigo.entrar()
        await comCodigo.passar(60)
        #expect(comCodigo.pedidos == 13)
        #expect(comCodigo.releiturasDoPainel == 0)
    }

    @Test("Da véspera ao dia seguinte do turno pergunta sozinho; fora disso, só quando a pessoa pede", arguments: [
        (-2.0, false), (-1.0, true), (1.0, true), (2.0, false),
    ])
    func diasDoTurno(dias: Double, pergunta: Bool) async throws {
        let cartao = try CartaoNaTela(aparelho: meioDia.addingTimeInterval(dias * 86_400))
        await cartao.entrar()

        await cartao.passar(60)
        await cartao.voltarAoApp()
        await cartao.segundo()
        #expect(cartao.pedidos == (pergunta ? 3 : 1))

        await cartao.tocar()
        await cartao.segundo()
        #expect(cartao.pedidos == (pergunta ? 4 : 2))
    }
}

@Suite(
    "Check-in Semiautomático: Prova Integrada contra PostgREST Local no Mesmo Turno",
    .serialized,
    .enabled(if: ProcessInfo.processInfo.environment["FRILA_TESTE_INTEGRACAO_LOCAL"] == "1")
)
struct CheckinSemiautoLocalPostgrestIntegrationTests {
    private let supabaseURL = URL(string: "http://127.0.0.1:54321")!
    private let chavePublicavel = "sb_publishable_ACJWlzQHlZjBrEguHvfOxg_3BJgxAaH"
    private let jwtSecret = "super-secret-jwt-token-with-at-least-32-characters-long".data(using: .utf8)!

    private let turnoID = UUID(uuidString: "c8440000-0000-4000-8000-000000000041")!
    private let casaID = UUID(uuidString: "c8440000-0000-4000-8000-000000000001")!
    private let casaEmail = "dono-piloto@test.invalid"
    private let profID = UUID(uuidString: "c8440000-0000-4000-8000-000000000032")!
    private let profEmail = "prof-piloto@test.invalid"
    // Uma sessão fixa por conta, a mesma dos dados de partida.
    private let casaSessaoID = UUID(uuidString: "c8440000-0000-4000-8000-0000000000a1")!
    private let profSessaoID = UUID(uuidString: "c8440000-0000-4000-8000-0000000000a2")!

    private func b64url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private func criarJWT(sub: UUID, email: String) throws -> String {
        let now = Int(Date().timeIntervalSince1970)
        let headerData = try JSONSerialization.data(withJSONObject: ["alg": "HS256", "typ": "JWT"])
        let payloadData = try JSONSerialization.data(withJSONObject: [
            "sub": sub.uuidString.lowercased(),
            "email": email,
            "role": "authenticated",
            "aud": "authenticated",
            "session_id": (sub == casaID ? casaSessaoID : profSessaoID).uuidString.lowercased(),
            "iat": now,
            "exp": now + 7200
        ])
        let headerB64 = b64url(headerData)
        let payloadB64 = b64url(payloadData)
        let assinaturaConteudo = Data("\(headerB64).\(payloadB64)".utf8)
        let key = SymmetricKey(data: jwtSecret)
        let hmac = HMAC<SHA256>.authenticationCode(for: assinaturaConteudo, using: key)
        let sigB64 = b64url(Data(hmac))
        return "\(headerB64).\(payloadB64).\(sigB64)"
    }

    private func criarSessao(sub: UUID, email: String, token: String) throws -> Data {
        let iso = ISO8601DateFormatter().string(from: Date())
        let dict: [String: Any] = [
            "access_token": token,
            "token_type": "bearer",
            "expires_in": 7200,
            "expires_at": Int(Date().addingTimeInterval(7200).timeIntervalSince1970),
            "refresh_token": token,
            "user": [
                "id": sub.uuidString.lowercased(),
                "app_metadata": ["provider": "email", "providers": ["email"]],
                "user_metadata": [String: String](),
                "aud": "authenticated",
                "email": email,
                "phone": "",
                "created_at": iso,
                "role": "authenticated",
                "updated_at": iso,
                "identities": [] as [Any],
                "is_anonymous": false
            ] as [String: Any]
        ]
        return try JSONSerialization.data(withJSONObject: dict)
    }

    private func criarCliente(sub: UUID, email: String) async throws -> SupabaseApiCliente {
        let token = try criarJWT(sub: sub, email: email)
        let sessionData = try criarSessao(sub: sub, email: email, token: token)
        let storage = ArmazenamentoDeSessaoEmMemoria()
        try storage.store(key: "supabase.auth.token", value: sessionData)
        try storage.store(key: "sb-127-auth-token", value: sessionData)
        try storage.store(key: "sb-localhost-auth-token", value: sessionData)

        let cliente = SupabaseApiCliente(
            url: supabaseURL,
            chavePublicavel: chavePublicavel,
            telemetria: TelemetryNula(),
            sessaoHTTP: SupabaseApiCliente.sessaoComPrazo(),
            armazenamentoDaSessao: storage
        )
        return cliente
    }

    @Test("Caminho Feliz integrado: Casa e Profissional no mesmo turno contra PostgREST local com atualização automática")
    @MainActor
    func caminhoFelizIntegradoNoMesmoTurno() async throws {
        let apiCasa = try await criarCliente(sub: casaID, email: casaEmail)
        let apiProf = try await criarCliente(sub: profID, email: profEmail)

        #expect(apiCasa.haSessaoGuardada, "Sessão da Casa deve estar guardada e carregada no cliente")
        #expect(apiProf.haSessaoGuardada, "Sessão do Profissional deve estar guardada e carregada no cliente")

        // 1. Instancia o ViewModel da Casa com callback aoConfirmar
        var atualizacaoAutomaticaDisparada = false
        let vmCasa = await CodigoDaCasaViewModel(
            turnoID: turnoID,
            api: apiCasa,
            aoConfirmar: {
                atualizacaoAutomaticaDisparada = true
            }
        )

        // 1.1 Casa tenta carregar código ANTES da chegada
        await vmCasa.carregar()
        let estadoInicial = await vmCasa.estado
        #expect(estadoInicial == .semCodigoParaEsteCheckin, "Antes da chegada, o servidor responde checkin_pendente e não vaza código")

        // 2. Profissional registra chegada a 30m simulados via PostgREST local
        let resultadoChegada = try await apiProf.naSessaoAberta {
            try await apiProf.fazerCheckin(
                turnoID: turnoID,
                distanciaMetros: 30,
                registradoEm: Date(),
                sinais: SinaisDoCheckin(localizacaoSimulada: true, precisaoMetros: nil, saltoDePosicao: false)
            )
        }
        #expect(resultadoChegada.verificacao == .pendente, "Presença manual permanece pendente")

        // 3. Com a MESMA instância do ViewModel da Casa AINDA ATIVA, carrega o código emitido
        await vmCasa.carregar()
        let estadoComCodigo = await vmCasa.estado
        guard case let .mostrando(codigoGerado) = estadoComCodigo else {
            Issue.record("A casa deveria estar mostrando o código após a chegada. Estado: \(estadoComCodigo)")
            return
        }
        #expect(ValidacaoDoCodigoViewModel.formatoValido(codigoGerado), "Código gerado deve ter 6 dígitos numéricos")
        let segundos = await vmCasa.segundosRestantes
        #expect(segundos > 0, "Contagem de validade ativa")

        // 4. Profissional instancia seu ViewModel e valida o código com distância simulada de 30m
        let vmProf = await ValidacaoDoCodigoViewModel(
            turnoID: turnoID,
            api: apiProf,
            medirDistancia: { 30 }
        )
        await vmProf.validarMedindo(codigo: codigoGerado)
        let resultadoValidacao = await vmProf.resultado
        guard case let .verificado(registro) = resultadoValidacao else {
            Issue.record("Validação do profissional falhou no PostgREST: \(resultadoValidacao)")
            return
        }
        #expect(registro.verificacao == .verificado, "Presença deve vir confirmada como verificado")
        #expect(registro.tipo == .codigo, "Tipo de check-in deve ser codigo")

        // 5. COM A INSTÂNCIA vmCasa PRESERVADA EM MEMÓRIA (sem reabrir), executa a verificação periódica de polling
        #expect(!atualizacaoAutomaticaDisparada, "Antes do polling, a confirmação ainda não disparou")
        await vmCasa.perguntarDeNovo()

        let estadoAposConfirmacao = await vmCasa.estado
        #expect(estadoAposConfirmacao == .jaVerificado, "Ao detectar 409 checkin_ja_confirmado, o estado passa para .jaVerificado")
        #expect(atualizacaoAutomaticaDisparada, "O callback aoConfirmar da Casa DEVE disparar automaticamente em runtime")
    }
}
