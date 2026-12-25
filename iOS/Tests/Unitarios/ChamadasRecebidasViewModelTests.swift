@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

private let agora = Date(timeIntervalSince1970: 1_800_000_000)

private func chamada(_ n: Int, _ estado: EstadoChamada, criadaHa horas: Double, expiraEmHoras: Double = 5) throws -> ChamadaResumo {
    let outra = PerfilPublico(
        id: UUID(), tipo: .estabelecimento, nome: "Casa \(n)", funcoes: [],
        reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: 1.0, turnosConsiderados: 0, turnosRealizados: 0)
    )
    return ChamadaResumo(
        id: UUID(uuidString: "c2000000-0000-0000-0000-0000000000\(String(format: "%02d", n))")!,
        vagaID: UUID(), profissionalID: UUID(), estabelecimentoID: outra.id, estado: estado,
        expiraEm: agora.addingTimeInterval(expiraEmHoras * 3600), criadaEm: agora.addingTimeInterval(-horas * 3600),
        funcao: Funcao(id: UUID(), nome: "Garçom", categoria: "salao"), inicioEm: agora.addingTimeInterval(48 * 3600),
        fimEm: agora.addingTimeInterval(54 * 3600), valorCentavos: 15_000, outraParte: outra
    )
}

@MainActor
@Suite("Chamadas recebidas: a lista do profissional")
struct ChamadasRecebidasViewModelTests {
    private func modelo(_ servidor: ServidorDeChamadas) -> ChamadasRecebidasViewModel {
        ChamadasRecebidasViewModel(api: servidor, agora: { agora })
    }

    private func servidor(_ chamadas: [ChamadaResumo]) -> ServidorDeChamadas {
        let servidor = ServidorDeChamadas()
        servidor.publicar(chamadas)
        return servidor
    }

    @Test("Abertas primeiro; as outras da mais nova para a mais antiga; prazo vencido conta como expirada")
    func ordem() async throws {
        let recusada = try chamada(1, .recusada, criadaHa: 1)
        let vencida = try chamada(2, .aberta, criadaHa: 2, expiraEmHoras: -1)
        let aberta = try chamada(3, .aberta, criadaHa: 30)
        let aceita = try chamada(4, .aceita, criadaHa: 3)
        let vm = modelo(servidor([recusada, vencida, aceita, aberta]))

        await vm.carregar()
        await vm.carregarMais()

        #expect(vm.estado == .conteudo)
        #expect(vm.chamadas.map(\.id) == [aberta.id, recusada.id, vencida.id, aceita.id])
        #expect(vm.estadoExibido(vencida) == .expirada)
        #expect(!vm.temMais)
    }

    @Test("Sem chamada nenhuma, o estado é vazio")
    func vazio() async {
        let vm = modelo(servidor([]))
        await vm.carregar()
        #expect(vm.estado == .vazio)
    }

    @Test("A primeira leitura que falha diz o que houve", arguments: [
        (ErroDaApi(codigo: .semRede), ChamadasRecebidasViewModel.Estado.semRede),
        (ErroDaApi(codigo: .semPermissao, detalhes: "recurso_desligado"), .desligado),
        (ErroDaApi(codigo: .semPermissao, detalhes: "conta_suspensa"), .contaSuspensa),
        (ErroDaApi(codigo: .contaSuspensa), .contaSuspensa),
        (ErroDaApi(codigo: .desconhecido), .erro),
    ])
    func falhas(erro: ErroDaApi, esperado: ChamadasRecebidasViewModel.Estado) async {
        let falho = servidor([])
        falho.falhar(erro)
        let vm = modelo(falho)
        await vm.carregar()
        #expect(vm.estado == esperado)
    }

    @Test("A releitura traz as páginas já abertas, para quem rolou não perder o lugar")
    func releituraMantemPaginas() async throws {
        let todas = try (1...5).map { try chamada($0, .recusada, criadaHa: Double($0)) }
        let vm = modelo(servidor(todas))
        await vm.carregar()
        await vm.carregarMais()
        #expect(vm.chamadas.count == 4)

        await vm.carregar()

        #expect(vm.chamadas.map(\.id) == todas.prefix(4).map(\.id))
        #expect(vm.temMais)
    }

    @Test("Releitura que falha mantém a lista e avisa que pode estar velha")
    func releituraFalha() async throws {
        let a = try chamada(1, .aberta, criadaHa: 1)
        let fonte = servidor([a])
        let vm = modelo(fonte)
        await vm.carregar()

        fonte.falhar(ErroDaApi(codigo: .semRede))
        await vm.carregar()
        #expect(vm.estado == .conteudo)
        #expect(vm.chamadas.map(\.id) == [a.id])
        #expect(vm.desatualizada)

        fonte.falhar(nil)
        await vm.carregar()
        #expect(!vm.desatualizada)
    }

    @Test("Falha ao carregar mais fica na lista, e a nova tentativa traz a página")
    func carregarMaisFalha() async throws {
        let fonte = servidor(try (1...3).map { try chamada($0, .recusada, criadaHa: Double($0)) })
        let vm = modelo(fonte)
        await vm.carregar()

        fonte.falhar(ErroDaApi(codigo: .semRede))
        await vm.carregarMais()
        #expect(vm.falhouAoCarregarMais)
        #expect(!vm.lendo)
        #expect(vm.chamadas.count == 2)

        fonte.falhar(nil)
        await vm.carregarMais()
        #expect(!vm.falhouAoCarregarMais)
        #expect(vm.chamadas.count == 3)
        #expect(!vm.temMais)
    }

    @Test("A resposta que termina avisa quem lista, dando certo ou não", arguments: [true, false])
    func avisaAoTerminar(semRede: Bool) async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidas)
        var avisos = 0
        let detalhe = ChamadaRecebidaViewModel(chamadaID: ApiClienteEmMemoria.chamadaRecebidaID, api: api,
                                               aoTerminarDeResponder: { avisos += 1 })
        await detalhe.carregar()
        if semRede { await api.definirRedeCaida(true) }

        await detalhe.aceitar()

        #expect(avisos == 1)
        #expect(!detalhe.respondendo)
    }

    @Test("Sem aviso nenhum: a pessoa acha a chamada na lista, responde, e a lista volta atualizada")
    func acharResponderEVoltar() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidas)
        let vm = ChamadasRecebidasViewModel(api: api)
        await vm.carregar()
        #expect(vm.chamadas.map(\.estado) == [.aberta, .aceita, .recusada, .expirada])
        let aberta = try #require(vm.chamadas.first)

        let detalhe = ChamadaRecebidaViewModel(chamadaID: aberta.id, api: api)
        await detalhe.carregar()
        #expect(detalhe.podeResponder)
        await detalhe.aceitar()
        await vm.carregar()

        #expect(vm.chamadas.first { $0.id == aberta.id }?.estado == .aceita)
    }

    @Test("A chamada que a própria pessoa aceitou não abre como vaga perdida")
    func aceitaNaoEhVagaPerdida() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidas)
        let id = ApiClienteEmMemoria.chamadaRecebidaID
        _ = try await api.responderChamada(id: id, resposta: .aceitar, motivoRecusa: nil)

        let detalhe = ChamadaRecebidaViewModel(chamadaID: id, api: api)
        await detalhe.carregar()

        #expect(detalhe.mensagemConcorrencia == TextosChamadaDireta.chamadaJaAceitaAviso)
        #expect(!detalhe.podeResponder)
    }

    @Test("O cenário vazio do dublê chega vazio, e com a chamada direta ligada")
    func cenarioVazio() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidasVazio)
        #expect(try await api.configuracaoDoApp().recursos.chamadaDireta)
        let vm = ChamadasRecebidasViewModel(api: api)
        await vm.carregar()
        #expect(vm.estado == .vazio)
    }
}

/// `minhas_chamadas` de mentira, como o servidor a descreve: da mais nova para a mais antiga, filtrando por estado,
/// com cursor pelo último item da página. A resposta é a do instante do pedido, mesmo que a entrega seja retida.
private final class ServidorDeChamadas: ApiClienteEncaminhador, @unchecked Sendable {
    typealias Pedido = (estado: EstadoChamada?, cursor: String?)
    private let trava = NSLock()
    private let porPagina = 2
    private var dados: [ChamadaResumo] = []
    private var falha: ErroDaApi?
    private var reter: (@Sendable (Pedido) -> Bool)?
    private var retidas: [(pedido: Pedido, continuacao: CheckedContinuation<Void, Never>)] = []
    private var pedidos = 0

    func publicar(_ novos: [ChamadaResumo]) { trava.withLock { dados += novos } }
    func falhar(_ erro: ErroDaApi?) { trava.withLock { falha = erro } }
    func reterQuando(_ condicao: @escaping @Sendable (Pedido) -> Bool) { trava.withLock { reter = condicao } }
    var quantasRetidas: Int { trava.withLock { retidas.count } }
    var quantosPedidos: Int { trava.withLock { pedidos } }

    /// Entrega as retidas que casam; sem condição, entrega todas e para de reter.
    func liberar(_ condicao: (@Sendable (Pedido) -> Bool)? = nil) {
        let soltas: [CheckedContinuation<Void, Never>] = trava.withLock {
            if condicao == nil { reter = nil }
            let casa = retidas.filter { condicao?($0.pedido) ?? true }
            retidas.removeAll { condicao?($0.pedido) ?? true }
            return casa.map(\.continuacao)
        }
        soltas.forEach { $0.resume() }
    }

    override func paginaDeMinhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> PaginaChamadas {
        let pedido: Pedido = (estado, cursor)
        let (resposta, segurar): (Result<PaginaChamadas, Error>, Bool) = trava.withLock {
            pedidos += 1
            let segurar = reter?(pedido) ?? false
            if let falha { return (.failure(falha), segurar) }
            let filtrados = dados.filter { estado == nil || $0.estado == estado }.sorted { $0.criadaEm > $1.criadaEm }
            let inicio = cursor.flatMap { id in filtrados.firstIndex { $0.id.uuidString == id }.map { $0 + 1 } } ?? 0
            let itens = Array(filtrados.dropFirst(inicio).prefix(porPagina))
            let proximo = inicio + itens.count < filtrados.count ? itens.last?.id.uuidString : nil
            return (.success(PaginaChamadas(itens: itens, proximoCursor: proximo)), segurar)
        }
        if segurar {
            await withCheckedContinuation { continuacao in trava.withLock { retidas.append((pedido, continuacao)) } }
        }
        return try resposta.get()
    }
}

/// O servidor fora do combinado: toda página de um dos filtros aponta para a mesma continuação. Depois de 20 pedidos ele cai, para o teste
/// terminar mesmo que o app siga o cursor para sempre.
private final class CursorQueNaoAvanca: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var pedidos = 0
    private var preso = true
    private var itens: [ChamadaResumo] = []
    private let filtroPreso: EstadoChamada?

    init(filtroPreso: EstadoChamada?) {
        self.filtroPreso = filtroPreso
        super.init()
    }

    var quantosPedidos: Int { trava.withLock { pedidos } }
    func prender(_ valor: Bool) { trava.withLock { preso = valor } }
    func publicar(_ novos: [ChamadaResumo]) { trava.withLock { itens = novos } }

    override func paginaDeMinhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> PaginaChamadas {
        try trava.withLock {
            pedidos += 1
            if pedidos > 20 { throw ErroDaApi(codigo: .semRede) }
            return PaginaChamadas(itens: estado == nil ? itens : [],
                                  proximoCursor: preso && estado == filtroPreso ? "preso" : nil)
        }
    }
}

private let recusaDeContaSuspensa = ErroDaApi(codigo: .semPermissao, detalhes: "conta_suspensa")

private final class ChamadaSuspensa: ApiClienteEncaminhador, @unchecked Sendable {
    override func detalheChamada(id: UUID) async throws -> ChamadaDetalhe { throw recusaDeContaSuspensa }
}

private final class ChamadaSuspensaAoResponder: ApiClienteEncaminhador, @unchecked Sendable {
    override func responderChamada(id: UUID, resposta: RespostaChamada, motivoRecusa: MotivoRecusaChamada?) async throws -> ResultadoChamada {
        throw recusaDeContaSuspensa
    }
}

@MainActor
private func esperar(_ condicao: @MainActor () -> Bool) async {
    for _ in 0..<500 where !condicao() { try? await Task.sleep(for: .milliseconds(5)) }
}

@MainActor
@Suite("Chamadas recebidas: achados da revisão do #1461")
struct ChamadasRecebidasRevisaoTests {
    private func modelo(_ servidor: ServidorDeChamadas) -> ChamadasRecebidasViewModel {
        ChamadasRecebidasViewModel(api: servidor, agora: { agora })
    }

    private func lerTudo(_ vm: ChamadasRecebidasViewModel) async {
        for _ in 0..<10 where vm.temMais { await vm.carregarMais() }
    }

    @Test("A aberta antiga, que o servidor manda numa página seguinte, aparece no topo desde a primeira leitura")
    func abertaAntiga() async throws {
        let recusadas = try (1...3).map { try chamada($0, .recusada, criadaHa: Double($0)) }
        let abertas = try (4...6).map { try chamada($0, .aberta, criadaHa: Double($0 + 6)) }
        let servidor = ServidorDeChamadas()
        servidor.publicar(recusadas + abertas)
        let vm = modelo(servidor)

        await vm.carregar()
        #expect(vm.chamadas.map(\.id) == (abertas + recusadas.prefix(2)).map(\.id))

        await lerTudo(vm)
        #expect(vm.chamadas.map(\.id) == (abertas + recusadas).map(\.id), "nada se repete nem some")
    }

    @Test("Carregar mais durante uma atualização não sobrescreve o cursor novo nem faz chamada sumir")
    func corrida() async throws {
        let antigas = try (1...3).map { try chamada($0, .recusada, criadaHa: Double($0 + 2)) }
        let novas = try (4...5).map { try chamada($0, .recusada, criadaHa: Double($0 - 3)) }
        let servidor = ServidorDeChamadas()
        servidor.publicar(antigas)
        let vm = modelo(servidor)
        await vm.carregar()
        servidor.publicar(novas)

        servidor.reterQuando { $0.estado == nil }
        let atualizacao = Task { await vm.carregar() }
        await esperar { servidor.quantasRetidas == 1 }
        let mais = Task { await vm.carregarMais() }
        try await Task.sleep(for: .milliseconds(50))
        servidor.liberar { $0.cursor == nil }
        await atualizacao.value
        servidor.liberar()
        await mais.value

        await lerTudo(vm)
        #expect(vm.chamadas.map(\.id) == (novas + antigas).map(\.id))
    }

    @Test("Chave desligada ao carregar mais: os cartões e o botão saem da tela")
    func desligadaAoCarregarMais() async throws {
        let servidor = ServidorDeChamadas()
        servidor.publicar(try (1...3).map { try chamada($0, .recusada, criadaHa: Double($0)) })
        let vm = modelo(servidor)
        await vm.carregar()
        #expect(vm.temMais)

        servidor.falhar(ErroDaApi(codigo: .semPermissao, detalhes: "recurso_desligado"))
        await vm.carregarMais()

        #expect(vm.estado == .desligado)
        #expect(vm.chamadas.isEmpty)
        #expect(!vm.temMais)
    }

    @Test("Leitura cancelada que ainda assim volta com sucesso não muda a tela")
    func canceladaComSucesso() async throws {
        let primeira = try chamada(1, .recusada, criadaHa: 2)
        let servidor = ServidorDeChamadas()
        servidor.publicar([primeira])
        let vm = modelo(servidor)
        await vm.carregar()
        servidor.publicar([try chamada(2, .recusada, criadaHa: 1)])

        servidor.reterQuando { _ in true }
        let leitura = Task { await vm.carregar() }
        await esperar { servidor.quantasRetidas == 1 }
        leitura.cancel()
        servidor.liberar()
        await leitura.value

        #expect(vm.chamadas.map(\.id) == [primeira.id])
    }

    @Test("Conta suspensa no detalhe, ao abrir e ao responder, não diz que o profissional está indisponível")
    func suspensaNoDetalhe() async throws {
        let suspensa = ApiClienteEmMemoria(cenario: .contaSuspensa)
        let aberta = ChamadaRecebidaViewModel(chamadaID: ApiClienteEmMemoria.chamadaRecebidaID, api: ChamadaSuspensa(base: suspensa))
        await aberta.carregar()
        #expect(aberta.erro == "Sua conta está suspensa. Enquanto a suspensão durar, não é possível responder a chamadas.")

        let respondendo = ChamadaRecebidaViewModel(
            chamadaID: ApiClienteEmMemoria.chamadaRecebidaID,
            api: ChamadaSuspensaAoResponder(base: ApiClienteEmMemoria(cenario: .chamadasRecebidas))
        )
        await respondendo.carregar()
        await respondendo.aceitar()
        #expect(respondendo.erro == "Sua conta está suspensa. Enquanto a suspensão durar, não é possível responder a chamadas.")
    }

    @Test("Recusar o que já foi aceito em outro aparelho diz que foi aceita, e fecha a folha")
    func aceitaEmOutroAparelho() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidas)
        let id = ApiClienteEmMemoria.chamadaRecebidaID
        let vm = ChamadaRecebidaViewModel(chamadaID: id, api: api)
        await vm.carregar()
        _ = try await api.responderChamada(id: id, resposta: .aceitar, motivoRecusa: nil)
        vm.mostrarRecusa = true

        await vm.recusar()

        #expect(vm.mensagemConcorrencia == TextosChamadaDireta.chamadaJaAceitaAviso)
        #expect(!vm.mostrarRecusa)
    }

    @Test("Aceitar o que já foi recusado em outro aparelho mostra a recusada, não a vaga preenchida")
    func recusadaEmOutroAparelho() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasRecebidas)
        let id = ApiClienteEmMemoria.chamadaRecebidaID
        let vm = ChamadaRecebidaViewModel(chamadaID: id, api: api)
        await vm.carregar()
        _ = try await api.responderChamada(id: id, resposta: .recusar, motivoRecusa: nil)

        await vm.aceitar()

        #expect(vm.detalhe?.estado == .recusada)
        #expect(vm.mensagemConcorrencia == nil)
        #expect(vm.erro == nil)
    }

    @Test("Cursor das abertas que não avança encerra com erro que dá para tentar de novo, sem pedir para sempre")
    func cursorRepetidoNasAbertas() async throws {
        let item = try chamada(1, .recusada, criadaHa: 1)
        let servidor = CursorQueNaoAvanca(filtroPreso: .aberta)
        servidor.publicar([item])
        let vm = ChamadasRecebidasViewModel(api: servidor, agora: { agora })

        await vm.carregar()

        #expect(vm.estado == .erro)
        #expect(servidor.quantosPedidos == 2)
        #expect(!vm.lendo)

        servidor.prender(false)
        await vm.carregar()
        #expect(vm.chamadas.map(\.id) == [item.id])
    }

    @Test("Cursor repetido ao carregar mais fica na lista, com nova tentativa")
    func cursorRepetidoAoCarregarMais() async throws {
        let item = try chamada(1, .recusada, criadaHa: 1)
        let servidor = CursorQueNaoAvanca(filtroPreso: nil)
        servidor.publicar([item])
        let vm = ChamadasRecebidasViewModel(api: servidor, agora: { agora })
        await vm.carregar()
        #expect(vm.temMais)

        await vm.carregarMais()

        #expect(vm.falhouAoCarregarMais)
        #expect(vm.estado == .conteudo)
        #expect(vm.chamadas.map(\.id) == [item.id])
        #expect(!vm.lendo)
        // Primeira leitura: abertas e uma página. Carregar mais: abertas e duas, até o cursor se repetir.
        #expect(servidor.quantosPedidos == 5)

        servidor.prender(false)
        await vm.carregarMais()
        #expect(!vm.falhouAoCarregarMais)
        #expect(!vm.temMais)
    }

    @Test("Leitura cancelada não faz o pedido seguinte", arguments: [EstadoChamada.aberta, .recusada])
    func canceladaNaoPedeMais(estado: EstadoChamada) async throws {
        let servidor = ServidorDeChamadas()
        // Três do mesmo estado dão duas páginas: o pedido seguinte é a página 2 (abertas) ou o resto da lista.
        servidor.publicar(try (1...3).map { try chamada($0, estado, criadaHa: Double($0)) })
        let vm = modelo(servidor)

        servidor.reterQuando { _ in true }
        let leitura = Task { await vm.carregar() }
        await esperar { servidor.quantasRetidas == 1 }
        leitura.cancel()
        servidor.liberar()
        await leitura.value

        #expect(servidor.quantosPedidos == 1)
        #expect(vm.chamadas.isEmpty)
        #expect(!vm.lendo)
    }

    @Test("Leitura ultrapassada por outra não faz o pedido seguinte")
    func ultrapassadaNaoPedeMais() async throws {
        let servidor = ServidorDeChamadas()
        servidor.publicar([try chamada(1, .recusada, criadaHa: 1)])
        let vm = modelo(servidor)

        servidor.reterQuando { $0.estado == .aberta }
        let velha = Task { await vm.carregar() }
        await esperar { servidor.quantasRetidas == 1 }
        let nova = Task { await vm.carregar() }
        await esperar { servidor.quantasRetidas == 2 }
        servidor.liberar()
        await velha.value
        await nova.value

        // As abertas das duas, e o resto só da que vale.
        #expect(servidor.quantosPedidos == 3)
        #expect(vm.estado == .conteudo)
    }

    @Test("Conta suspensa ao recusar fecha a folha, para o aviso aparecer")
    func suspensaAoRecusar() async throws {
        let vm = ChamadaRecebidaViewModel(
            chamadaID: ApiClienteEmMemoria.chamadaRecebidaID,
            api: ChamadaSuspensaAoResponder(base: ApiClienteEmMemoria(cenario: .chamadasRecebidas))
        )
        await vm.carregar()
        vm.mostrarRecusa = true

        await vm.recusar()

        #expect(!vm.mostrarRecusa)
        #expect(vm.erro == "Sua conta está suspensa. Enquanto a suspensão durar, não é possível responder a chamadas.")
    }
}
