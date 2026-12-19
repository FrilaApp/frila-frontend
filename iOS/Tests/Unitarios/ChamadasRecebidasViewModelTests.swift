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

/// Devolve, na ordem, o que o teste enfileirou e guarda os cursores pedidos.
private actor Servidor {
    private var respostas: [Result<PaginaChamadas, Error>]
    private(set) var cursores: [String?] = []

    init(_ respostas: [Result<PaginaChamadas, Error>]) { self.respostas = respostas }

    func pagina(_ cursor: String?) throws -> PaginaChamadas {
        cursores.append(cursor)
        guard !respostas.isEmpty else { throw ErroDaApi(codigo: .desconhecido) }
        return try respostas.removeFirst().get()
    }
}

@MainActor
private func modelo(_ servidor: Servidor) -> ChamadasRecebidasViewModel {
    ChamadasRecebidasViewModel(buscar: { try await servidor.pagina($0) }, agora: { agora })
}

@MainActor
@Suite("Chamadas recebidas: a lista do profissional")
struct ChamadasRecebidasViewModelTests {
    @Test("Abertas primeiro; as outras da mais nova para a mais antiga; prazo vencido conta como expirada")
    func ordem() async throws {
        let recusada = try chamada(1, .recusada, criadaHa: 1)
        let vencida = try chamada(2, .aberta, criadaHa: 2, expiraEmHoras: -1)
        let aberta = try chamada(3, .aberta, criadaHa: 30)
        let aceita = try chamada(4, .aceita, criadaHa: 3)
        let vm = modelo(Servidor([.success(PaginaChamadas(itens: [recusada, vencida, aceita, aberta]))]))

        await vm.carregar()

        #expect(vm.estado == .conteudo)
        #expect(vm.chamadas.map(\.id) == [aberta.id, recusada.id, vencida.id, aceita.id])
        #expect(vm.estadoExibido(vencida) == .expirada)
        #expect(!vm.temMais)
    }

    @Test("Sem chamada nenhuma, o estado é vazio")
    func vazio() async {
        let vm = modelo(Servidor([.success(PaginaChamadas(itens: []))]))
        await vm.carregar()
        #expect(vm.estado == .vazio)
    }

    @Test("A primeira leitura que falha diz o que houve", arguments: [
        (ErroDaApi(codigo: .semRede), ChamadasRecebidasViewModel.Estado.semRede),
        (ErroDaApi(codigo: .semPermissao, detalhes: "recurso_desligado"), .desligado),
        (ErroDaApi(codigo: .desconhecido), .erro),
    ])
    func falhas(erro: ErroDaApi, esperado: ChamadasRecebidasViewModel.Estado) async {
        let vm = modelo(Servidor([.failure(erro)]))
        await vm.carregar()
        #expect(vm.estado == esperado)
    }

    @Test("Carregar mais segue o cursor, não repete item e some na última página")
    func paginas() async throws {
        let a = try chamada(1, .recusada, criadaHa: 1)
        let b = try chamada(2, .expirada, criadaHa: 2)
        let servidor = Servidor([
            .success(PaginaChamadas(itens: [a], proximoCursor: "p2")),
            .success(PaginaChamadas(itens: [a, b])),
        ])
        let vm = modelo(servidor)

        await vm.carregar()
        #expect(vm.temMais)
        await vm.carregarMais()

        #expect(vm.chamadas.map(\.id) == [a.id, b.id])
        #expect(!vm.temMais)
        #expect(await servidor.cursores == [nil, "p2"])
    }

    @Test("A releitura traz as páginas já abertas, para quem rolou não perder o lugar")
    func releituraMantemPaginas() async throws {
        let a = try chamada(1, .aberta, criadaHa: 1)
        let b = try chamada(2, .expirada, criadaHa: 2)
        let aceita = try chamada(1, .aceita, criadaHa: 1)
        let servidor = Servidor([
            .success(PaginaChamadas(itens: [a], proximoCursor: "p2")),
            .success(PaginaChamadas(itens: [b])),
            .success(PaginaChamadas(itens: [aceita], proximoCursor: "p2")),
            .success(PaginaChamadas(itens: [b])),
        ])
        let vm = modelo(servidor)
        await vm.carregar()
        await vm.carregarMais()

        await vm.carregar()

        #expect(vm.chamadas.map(\.id) == [aceita.id, b.id])
        #expect(vm.chamadas.first?.estado == .aceita)
        #expect(await servidor.cursores == [nil, "p2", nil, "p2"])
    }

    @Test("Releitura que falha mantém a lista e avisa que pode estar velha")
    func releituraFalha() async throws {
        let a = try chamada(1, .aberta, criadaHa: 1)
        let vm = modelo(Servidor([
            .success(PaginaChamadas(itens: [a])),
            .failure(ErroDaApi(codigo: .semRede)),
            .success(PaginaChamadas(itens: [a])),
        ]))
        await vm.carregar()

        await vm.carregar()
        #expect(vm.estado == .conteudo)
        #expect(vm.chamadas.map(\.id) == [a.id])
        #expect(vm.desatualizada)

        await vm.carregar()
        #expect(!vm.desatualizada)
    }

    @Test("Falha ao carregar mais fica na lista, e a nova tentativa usa o mesmo cursor")
    func carregarMaisFalha() async throws {
        let a = try chamada(1, .aberta, criadaHa: 1)
        let b = try chamada(2, .expirada, criadaHa: 2)
        let servidor = Servidor([
            .success(PaginaChamadas(itens: [a], proximoCursor: "p2")),
            .failure(ErroDaApi(codigo: .semRede)),
            .success(PaginaChamadas(itens: [b])),
        ])
        let vm = modelo(servidor)
        await vm.carregar()

        await vm.carregarMais()
        #expect(vm.falhouAoCarregarMais)
        #expect(!vm.carregandoMais)
        #expect(vm.chamadas.count == 1)

        await vm.carregarMais()
        #expect(!vm.falhouAoCarregarMais)
        #expect(vm.chamadas.count == 2)
        #expect(await servidor.cursores == [nil, "p2", "p2"])
    }

    @Test("Cursor que o servidor não aceita mais recomeça a lista")
    func cursorInvalido() async throws {
        let a = try chamada(1, .aberta, criadaHa: 1)
        let servidor = Servidor([
            .success(PaginaChamadas(itens: [a], proximoCursor: "velho")),
            .failure(ErroDaApi(codigo: .cursorInvalido)),
            .success(PaginaChamadas(itens: [a])),
        ])
        let vm = modelo(servidor)
        await vm.carregar()

        await vm.carregarMais()

        #expect(await servidor.cursores == [nil, "velho", nil])
        #expect(!vm.temMais)
        #expect(!vm.falhouAoCarregarMais)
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
