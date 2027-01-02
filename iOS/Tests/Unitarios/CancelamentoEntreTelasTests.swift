import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private struct RelogioParado: Relogio {
    let agora = Date(timeIntervalSince1970: 1_790_000_000)
}

/// Segura as respostas até o teste liberar.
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

private final class ApiQueSeguraOCancelamento: ApiClienteEncaminhador, @unchecked Sendable {
    let portao = Portao()
    private let trava = NSLock()
    private let erro: ErroDaApi?
    private var _pedidos = 0
    var pedidos: Int { trava.withLock { _pedidos } }

    init(erro: ErroDaApi? = nil) {
        self.erro = erro
        super.init(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge, relogio: RelogioParado()))
    }

    override func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento {
        trava.withLock { _pedidos += 1 }
        await portao.esperar()
        if let erro { throw erro }
        return try await super.cancelarPosicao(id: id, motivo: motivo)
    }

    /// Com limite: se o pedido não sair, o teste falha em vez de ficar parado.
    func aguardarPedido() async -> Bool {
        for _ in 0..<200 where pedidos == 0 { try? await Task.sleep(for: .milliseconds(10)) }
        return pedidos > 0
    }
}

/// Sem rede no toque; com a rede de volta, o servidor recusa.
private final class ApiSemRedeDepoisRecusa: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var codigo = CodigoErroAPI.semRede

    init() { super.init(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge, relogio: RelogioParado())) }

    func aRedeVolta() { trava.withLock { codigo = .posicaoNaoCancelavel } }

    override func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento {
        throw ErroDaApi(codigo: trava.withLock { codigo })
    }
}

/// Recusa o cancelamento com `erro`; sem ele, o dublê responde.
private final class ApiComErroTrocavel: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _erro: CodigoErroAPI?
    var erro: CodigoErroAPI? {
        get { trava.withLock { _erro } }
        set { trava.withLock { _erro = newValue } }
    }

    init() { super.init(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge, relogio: RelogioParado())) }

    override func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento {
        if let erro { throw ErroDaApi(codigo: erro) }
        return try await super.cancelarPosicao(id: id, motivo: motivo)
    }
}

actor FilaComRecusaDeCancelamento: FilaDeAcoes {
    private var itens: [AcaoPendente] = []
    private var recusas: [AcaoRecusada] = []

    func enfileirar(_ acao: AcaoPendente) throws { itens.append(acao) }
    func pendentes() throws -> [AcaoPendente] { itens }
    func remover(id: UUID) throws { itens.removeAll { $0.id == id } }
    func limpar() throws {
        itens.removeAll()
        recusas.removeAll()
    }
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {
        try remover(id: acao.id)
        recusas.append(AcaoRecusada(acao: acao, codigo: codigo))
    }
    func recusadas() async throws -> [AcaoRecusada] { recusas }
    func reconhecerRecusa(id: UUID) async throws { recusas.removeAll { $0.id == id } }
}

@MainActor
@Suite("Cancelamento do turno quando a tela troca", .timeLimit(.minutes(1)))
struct CancelamentoEntreTelasTests {
    private let envios = EnviosDosTurnos()

    private func turnoDe(_ api: any ApiCliente) async throws -> Turno {
        try #require(try await api.meusTurnos().first { !$0.cancelado })
    }

    private func abrirTela(
        _ turno: Turno, _ api: any ApiCliente, fila: (any FilaDeAcoes)? = nil, aoCancelar: (() -> Void)? = nil
    ) -> MeuTurnoViewModel {
        let tela = MeuTurnoViewModel(turno: turno, api: api, fila: fila, relogio: RelogioParado(), aoCancelar: aoCancelar)
        envios.adotar(tela)
        tela.retomarEnvios()
        return tela
    }

    private func turno(_ turno: Turno, com estado: EstadoPosicao) -> Turno {
        Turno(id: turno.id, posicaoID: turno.posicaoID, vaga: turno.vaga, contraparte: turno.contraparte,
              verificacao: turno.verificacao, valorAcordado: turno.valorAcordado, podeAvaliar: turno.podeAvaliar, estado: estado)
    }

    /// Um segundo turno da mesma casa: a tela de onde a folha do bloqueio lista o primeiro.
    private func vizinho(_ turno: Turno) -> Turno {
        Turno(id: UUID(), posicaoID: UUID(), vaga: turno.vaga, contraparte: turno.contraparte,
              verificacao: turno.verificacao, valorAcordado: turno.valorAcordado, podeAvaliar: turno.podeAvaliar, estado: turno.estado)
    }

    private func confirmar(_ folha: CancelamentoViewModel) -> Task<Void, Never> {
        folha.motivo = .imprevistoPessoal
        return Task { await folha.confirmar() }
    }

    @Test("A falha que chega depois da troca está no turno quando a pessoa volta, até ela fechar")
    func falhaNoTurnoAoVoltar() async throws {
        let api = ApiQueSeguraOCancelamento(erro: ErroDaApi(codigo: .posicaoNaoCancelavel))
        let turno = try await turnoDe(api)
        var primeira: MeuTurnoViewModel? = abrirTela(turno, api)
        let folha = try #require(primeira?.criarCancelamentoViewModel())
        let envio = confirmar(folha)
        #expect(await api.aguardarPedido())
        primeira = nil

        await api.portao.abrir()
        await envio.value
        let volta = abrirTela(turno, api)

        #expect(volta.falhaDoCancelamento == TextosDoCancelamento.posicaoNaoCancelavel)
        #expect(volta.criarCancelamentoViewModel() === folha, "o mesmo pedido, com o que foi escrito")
        volta.dispensarFalhaDoCancelamento()
        #expect(volta.falhaDoCancelamento == nil)
        #expect(volta.criarCancelamentoViewModel() !== folha)
    }

    @Test("Sem rede, depois recusa do servidor: ao reabrir o turno há só a recusa e o botão de cancelar")
    func recusaDaFilaAoReabrir() async throws {
        let api = ApiSemRedeDepoisRecusa()
        let fila = FilaComRecusaDeCancelamento()
        let turno = try await turnoDe(api)
        var primeira: MeuTurnoViewModel? = abrirTela(turno, api, fila: fila)
        let folha = try #require(primeira?.criarCancelamentoViewModel())
        await confirmar(folha).value
        #expect(folha.estado == .concluido(.naFila))
        #expect(primeira?.cancelamentoNaFila == true)
        #expect(envios.cancelamento(turnoID: turno.id) == nil)
        primeira = nil
        api.aRedeVolta()
        await SincronizadorAcoes(fila: fila, api: api).sincronizar()

        let volta = abrirTela(turno, api, fila: fila)
        await volta.carregar()

        #expect(volta.recusasDaFila.map(\.codigo) == [.posicaoNaoCancelavel])
        #expect(!volta.cancelamentoNaFila)
        #expect(volta.falhaDoCancelamento == nil)
        #expect(volta.podeCancelar)
        let nova = try #require(volta.criarCancelamentoViewModel())
        #expect(nova !== folha)
        #expect(nova.estado == .pronto)
    }

    @Test("A falha sai quando o turno muda no servidor", arguments: [EstadoPosicao.cancelada, .cumprida])
    func falhaSaiQuandoOTurnoMuda(estado: EstadoPosicao) async throws {
        let api = ApiQueSeguraOCancelamento(erro: ErroDaApi(codigo: .posicaoNaoCancelavel))
        await api.portao.abrir()
        let lido = try await turnoDe(api)
        let primeira = abrirTela(lido, api)
        await confirmar(try #require(primeira.criarCancelamentoViewModel())).value
        #expect(abrirTela(lido, api).falhaDoCancelamento != nil)

        #expect(abrirTela(turno(lido, com: estado), api).falhaDoCancelamento == nil)
    }

    @Test("A folha do bloqueio usa o mesmo registro do turno, em andamento e com falha")
    func registroDaFolhaDoBloqueio() async throws {
        let api = ApiQueSeguraOCancelamento(erro: ErroDaApi(codigo: .posicaoNaoCancelavel))
        let turno = try await turnoDe(api)
        let tela = abrirTela(turno, api)
        let folha = try #require(tela.criarCancelamentoViewModel())
        let envio = confirmar(folha)
        #expect(await api.aguardarPedido())
        #expect(envios.cancelamento(turnoID: turno.id) === folha)
        #expect(CancelamentoDaTela.doProfissional(tela).deOutroTurno?(turno) === folha)
        await api.portao.abrir()
        await envio.value
        #expect(envios.cancelamento(turnoID: turno.id) === folha)
        let criar: () -> CancelamentoViewModel = {
            CancelamentoViewModel(lado: .profissional, posicaoID: turno.posicaoID, turnoID: turno.id, periodo: turno.vaga.periodo, api: api)
        }
        let mesma = envios.cancelamento(turnoID: turno.id, criando: criar)
        #expect(mesma === folha)
        let outroTurno = UUID()
        let nova = envios.cancelamento(turnoID: outroTurno, criando: criar)
        #expect(nova !== folha)
        #expect(envios.cancelamento(turnoID: outroTurno) === nova)
    }

    @Test("Aceito o cancelamento e sem a lista relida, o turno reaberto aparece cancelado")
    func aceiteSemReleitura() async throws {
        let api = ApiQueSeguraOCancelamento()
        await api.portao.abrir()
        // Lido antes do aceite: sem rede para reler, é ele que volta a abrir a tela.
        let antes = try await turnoDe(api)
        var primeira: MeuTurnoViewModel? = abrirTela(antes, api)
        await confirmar(try #require(primeira?.criarCancelamentoViewModel())).value
        primeira = nil

        let volta = abrirTela(antes, api)
        #expect(volta.cancelado)
        #expect(!volta.podeCancelar)
        #expect(volta.desfechoDoCancelamento != nil)

        // A leitura pedida depois do aceite chega: o registro sai, e quem diz é o servidor.
        let depois = try #require(try await api.meusTurnos().first { $0.id == antes.id })
        let relida = abrirTela(depois, api)
        #expect(relida.cancelado)
        #expect(relida.desfechoDoCancelamento == nil)
        #expect(envios.cancelamento(turnoID: antes.id) == nil)
    }

    @Test("Falha pela folha do bloqueio de outro turno: abrir aquele turno e tentar de novo cancela e relê a lista")
    func folhaDoBloqueioDeOutroTurno() async throws {
        let api = ApiComErroTrocavel()
        api.erro = .posicaoNaoCancelavel
        let listado = try await turnoDe(api)
        var releituras = 0
        let desta = abrirTela(vizinho(listado), api) { releituras += 1 }
        let folha = try #require(CancelamentoDaTela.doProfissional(desta).deOutroTurno?(listado))
        await confirmar(folha).value

        let daquele = abrirTela(listado, api)
        #expect(daquele.falhaDoCancelamento == TextosDoCancelamento.posicaoNaoCancelavel)
        api.erro = nil
        let deNovo = try #require(daquele.criarCancelamentoViewModel())
        #expect(deNovo === folha)
        await confirmar(deNovo).value

        #expect(daquele.cancelado)
        #expect(!desta.cancelado)
        #expect(releituras == 1)
    }

    @Test("Êxito pela folha do bloqueio, sem a tela daquele turno: esta não muda, e aquele abre cancelado")
    func exitoPelaFolhaNaoPintaEstaTela() async throws {
        let api = ApiComErroTrocavel()
        let listado = try await turnoDe(api)
        var releituras = 0
        let desta = abrirTela(vizinho(listado), api) { releituras += 1 }
        await confirmar(try #require(CancelamentoDaTela.doProfissional(desta).deOutroTurno?(listado))).value

        #expect(!desta.cancelado)
        #expect(desta.desfechoDoCancelamento == nil)
        #expect(releituras == 1)
        #expect(abrirTela(listado, api).cancelado)
    }

    @Test("Sem rede pela folha do bloqueio, o pedido entra na fila, como pela tela do turno")
    func folhaDoBloqueioSemRede() async throws {
        let api = ApiSemRedeDepoisRecusa()
        let fila = FilaComRecusaDeCancelamento()
        let listado = try await turnoDe(api)
        let desta = abrirTela(vizinho(listado), api, fila: fila)
        let folha = try #require(CancelamentoDaTela.doProfissional(desta).deOutroTurno?(listado))
        await confirmar(folha).value

        #expect(folha.estado == .concluido(.naFila))
        #expect(try await fila.pendentes().map(\.alvoID) == [listado.posicaoID])
        #expect(!desta.cancelamentoNaFila)
        let daquele = abrirTela(listado, api, fila: fila)
        await daquele.carregar()
        #expect(daquele.cancelamentoNaFila)
    }

    @Test("Pega: sem rede, cancelar de novo pela folha do bloqueio guardar um segundo pedido igual")
    func segundoPedidoPelaFolhaSemRede() async throws {
        let api = ApiSemRedeDepoisRecusa()
        let fila = ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
        let listado = try await turnoDe(api)
        let desta = abrirTela(vizinho(listado), api, fila: fila)
        await confirmar(try #require(CancelamentoDaTela.doProfissional(desta).deOutroTurno?(listado))).value

        let segunda = try #require(CancelamentoDaTela.doProfissional(desta).deOutroTurno?(listado))
        await confirmar(segunda).value

        #expect(segunda.estado == .concluido(.naFila), "a pessoa vê o mesmo aviso de que o pedido vai")
        #expect(try await fila.pendentes().map(\.alvoID) == [listado.posicaoID])
    }

    @Test("A lista é relida quando o cancelamento dá certo, mesmo sem nenhuma tela do turno")
    func listaRelidaSemTela() async throws {
        let api = ApiQueSeguraOCancelamento()
        let turno = try await turnoDe(api)
        var releituras = 0
        var tela: MeuTurnoViewModel? = abrirTela(turno, api) { releituras += 1 }
        let envio = confirmar(try #require(tela?.criarCancelamentoViewModel()))
        #expect(await api.aguardarPedido())
        weak var descartada = tela
        tela = nil
        #expect(descartada == nil)

        await api.portao.abrir()
        await envio.value

        #expect(releituras == 1)
    }

    @Test("O cancelamento que dá certo aparece na tela aberta depois do pedido")
    func sucessoNaTelaAtual() async throws {
        let api = ApiQueSeguraOCancelamento()
        let turno = try await turnoDe(api)
        var releituras = 0
        var primeira: MeuTurnoViewModel? = abrirTela(turno, api) { releituras += 1 }
        let envio = confirmar(try #require(primeira?.criarCancelamentoViewModel()))
        #expect(await api.aguardarPedido())
        primeira = nil
        let atual = abrirTela(turno, api)

        await api.portao.abrir()
        await envio.value

        #expect(atual.cancelado)
        #expect(atual.desfechoDoCancelamento != nil)
        #expect(releituras == 1)
    }

    @Test("Com um cancelamento em andamento, voltar ao turno não pede outro")
    func emAndamentoNaoSeRepete() async throws {
        let api = ApiQueSeguraOCancelamento()
        let turno = try await turnoDe(api)
        let primeira = abrirTela(turno, api)
        let folha = try #require(primeira.criarCancelamentoViewModel())
        let envio = confirmar(folha)
        #expect(await api.aguardarPedido())

        let volta = abrirTela(turno, api)
        let mesma = try #require(volta.criarCancelamentoViewModel())
        #expect(mesma === folha)
        let repetido = confirmar(mesma)
        await api.portao.abrir()
        await envio.value
        await repetido.value

        #expect(api.pedidos == 1)
    }

    @Test("A resposta de uma leitura que saiu antes não repõe o turno cancelado na lista")
    func leituraAntigaNaoRepoe() async throws {
        let api = ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge, relogio: RelogioParado())
        let antes = try await api.meusTurnos()
        let repositorio = RepositorioEmDuasVezes(primeira: antes, segunda: [])
        let lista = MeusTurnosViewModel(repositorio: repositorio)

        let antiga = Task { await lista.atualizar() }
        #expect(await repositorio.aguardarPrimeira())
        await lista.atualizar()
        await repositorio.portao.abrir()
        await antiga.value

        #expect(lista.turnos.isEmpty)
    }
}

/// A primeira leitura fica presa com o que havia antes; a segunda responde logo.
private final class RepositorioEmDuasVezes: TurnoRepositorio, @unchecked Sendable {
    let portao = Portao()
    private let trava = NSLock()
    private let primeira: [Turno]
    private let segunda: [Turno]
    private var leituras = 0

    init(primeira: [Turno], segunda: [Turno]) {
        self.primeira = primeira
        self.segunda = segunda
    }

    func meusTurnos() async throws -> [Turno] { try await ler().turnos }

    func ler() async throws -> LeituraDeTurnos {
        let esta = trava.withLock { leituras += 1; return leituras }
        if esta == 1 {
            await portao.esperar()
            return LeituraDeTurnos(turnos: primeira, origem: .rede)
        }
        return LeituraDeTurnos(turnos: segunda, origem: .rede)
    }

    func aguardarPrimeira() async -> Bool {
        for _ in 0..<200 where trava.withLock({ leituras }) == 0 { try? await Task.sleep(for: .milliseconds(10)) }
        return trava.withLock { leituras } > 0
    }
}
