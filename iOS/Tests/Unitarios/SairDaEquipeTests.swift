@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

private let casa = EquipeDeConfiancaDoProfissional(
    estabelecimentoID: UUID(uuidString: "30000000-0000-0000-0000-000000000001")!, nome: "Bistrô Ipê"
)
private let outraCasa = EquipeDeConfiancaDoProfissional(estabelecimentoID: UUID(), nome: "Cantina")

private func criterios(_ equipes: [EquipeDeConfiancaDoProfissional], funcoes: [Funcao] = [Funcao(id: UUID(), nome: "Garçom", categoria: "SALA")]) -> CriteriosDeNotificacao {
    CriteriosDeNotificacao(funcoes: funcoes, disponibilidades: [], distanciaMaximaKm: 15,
                           equipesDeConfianca: equipes, notificacoesNoMaximoACadaMin: 30)
}

/// Guarda as casas pedidas e devolve os critérios enfileirados, repetindo o último.
private actor Servidor {
    private var leituras: [CriteriosDeNotificacao]
    private let recusa: ErroDaApi?
    private(set) var saidas: [UUID] = []
    private(set) var lidas = 0

    init(_ leituras: [CriteriosDeNotificacao], recusa: ErroDaApi? = nil) {
        self.leituras = leituras
        self.recusa = recusa
    }

    func ler() -> CriteriosDeNotificacao {
        lidas += 1
        return leituras.count > 1 ? leituras.removeFirst() : leituras[0]
    }

    func sair(_ id: UUID) throws {
        saidas.append(id)
        if let recusa { throw recusa }
    }
}

/// Segura quem passa enquanto está fechada.
private actor Porta {
    private var fechada = false
    private var esperando: [CheckedContinuation<Void, Never>] = []

    var haAlguem: Bool { !esperando.isEmpty }
    func fechar() { fechada = true }
    func abrir() {
        fechada = false
        esperando.forEach { $0.resume() }
        esperando = []
    }
    func passar() async {
        guard fechada else { return }
        await withCheckedContinuation { esperando.append($0) }
    }
}

@MainActor
private func modelo(_ servidor: Servidor) async -> PorQueReceboVagasViewModel {
    let vm = PorQueReceboVagasViewModel(
        criterios: { await servidor.ler() },
        pedirRevisao: { _ in throw ErroDaApi(codigo: .desconhecido) },
        sairDaEquipe: { try await servidor.sair($0) }
    )
    await vm.carregar()
    return vm
}

@MainActor
@Suite("Sair da equipe de confiança: o view model")
struct SairDaEquipeViewModelTests {
    @Test("Deu certo: a casa some da lista, sem reler")
    func saiu() async {
        let servidor = Servidor([criterios([casa, outraCasa])])
        let vm = await modelo(servidor)

        await vm.sair(da: casa)

        #expect(await servidor.saidas == [casa.estabelecimentoID])
        #expect(vm.criterios?.equipesDeConfianca == [outraCasa])
        #expect(vm.avisoDaEquipe == TextosPorQueReceboVagas.saiuDaEquipe)
        #expect(vm.erroDaEquipe == nil)
        #expect(vm.saindoDa == nil)
        #expect(await servidor.lidas == 1)
    }

    @Test("Sair da única equipe, sem mais critério nenhum, deixa a tela vazia com o aviso")
    func ultima() async {
        let vm = await modelo(Servidor([criterios([casa], funcoes: [])]))
        await vm.sair(da: casa)
        #expect(vm.estado == .vazio)
        #expect(vm.avisoDaEquipe == TextosPorQueReceboVagas.saiuDaEquipe)
    }

    @Test("Já não estava na equipe (422 campo_invalido): relê, sem erro")
    func jaNaoEstava() async {
        let recusa = ErroDaApi(codigo: .campoInvalido, detalhes: "estabelecimento_id")
        let servidor = Servidor([criterios([casa]), criterios([outraCasa])], recusa: recusa)
        let vm = await modelo(servidor)

        await vm.sair(da: casa)

        #expect(await servidor.lidas == 2)
        #expect(vm.criterios?.equipesDeConfianca == [outraCasa])
        #expect(vm.erroDaEquipe == nil)
        #expect(vm.avisoDaEquipe == TextosPorQueReceboVagas.naoEstaNaEquipe)
    }

    @Test("Cada recusa mantém a casa e diz o que houve", arguments: [
        (ErroDaApi(codigo: .semRede), TextosPorQueReceboVagas.erroSemRede),
        (ErroDaApi(codigo: .semPermissao, detalhes: "conta_suspensa"), TextosPorQueReceboVagas.sairContaSuspensa),
        (ErroDaApi(codigo: .semPermissao), TextosPorQueReceboVagas.sairSoProfissional),
        (ErroDaApi(codigo: .desconhecido), TextosPorQueReceboVagas.erroAoSair),
    ])
    func recusas(erro: ErroDaApi, mensagem: String) async {
        let vm = await modelo(Servidor([criterios([casa])], recusa: erro))

        await vm.sair(da: casa)

        #expect(vm.criterios?.equipesDeConfianca == [casa])
        #expect(vm.erroDaEquipe == mensagem)
        #expect(vm.avisoDaEquipe == nil)
        #expect(vm.saindoDa == nil)
    }

    @Test("Reabrir a tela não repete o aviso da saída anterior")
    func reabrir() async {
        let vm = await modelo(Servidor([criterios([casa, outraCasa]), criterios([outraCasa])]))
        await vm.sair(da: casa)
        await vm.carregar()
        #expect(vm.avisoDaEquipe == nil)
    }

    @Test("Reabrir a tela durante a saída não traz de volta a casa removida")
    func reabrirDuranteASaida() async {
        let porta = Porta()
        let antes = criterios([casa, outraCasa])
        let vm = PorQueReceboVagasViewModel(
            criterios: { await porta.passar(); return antes },
            pedirRevisao: { _ in throw ErroDaApi(codigo: .desconhecido) },
            sairDaEquipe: { _ in }
        )
        await vm.carregar()
        await porta.fechar()
        let reaberta = Task { await vm.carregar() }
        while await !porta.haAlguem { await Task.yield() }

        await vm.sair(da: casa)
        await porta.abrir()
        await reaberta.value

        #expect(vm.criterios?.equipesDeConfianca == [outraCasa])
    }

    @Test("No dublê, a casa some dos critérios e sair de novo é campo_invalido")
    func duble() async throws {
        let api = ApiClienteEmMemoria(cenario: .sucesso)
        let equipe = try #require(try await api.criteriosDeNotificacao().equipesDeConfianca.first)

        try await api.sairDaEquipe(estabelecimentoID: equipe.estabelecimentoID)

        #expect(try await api.criteriosDeNotificacao().equipesDeConfianca.isEmpty)
        await #expect(throws: ErroDaApi.self) { try await api.sairDaEquipe(estabelecimentoID: equipe.estabelecimentoID) }
    }
}

// MARK: - Cliente

private final class BackendDeSaida: URLProtocol {
    private static let trava = NSLock()
    nonisolated(unsafe) private static var recebido: (metodo: String, caminho: String, corpo: Data)?

    static func pedido() -> (metodo: String, caminho: String, corpo: Data)? { trava.withLock { recebido } }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else { return }
        var corpo = request.httpBody ?? Data()
        if corpo.isEmpty, let stream = request.httpBodyStream {
            stream.open()
            var buffer = [UInt8](repeating: 0, count: 4_096)
            while stream.hasBytesAvailable {
                let lidos = stream.read(&buffer, maxLength: buffer.count)
                guard lidos > 0 else { break }
                corpo.append(buffer, count: lidos)
            }
            stream.close()
        }
        Self.trava.withLock { Self.recebido = (request.httpMethod ?? "", url.path, corpo) }
        let resposta = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1",
                                       headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data("{}".utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

@Suite("Cliente Supabase: sair_da_equipe")
struct SairDaEquipeClienteTests {
    @Test("POST no caminho da RPC, com o estabelecimento_id e mais nada")
    func caminhoECorpo() async throws {
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [BackendDeSaida.self]
        let api = SupabaseApiCliente(
            url: try #require(URL(string: "https://frila-teste.supabase.co")),
            chavePublicavel: "sb_publishable_teste",
            telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao)
        )
        try await api.sairDaEquipe(estabelecimentoID: casa.estabelecimentoID)

        let pedido = try #require(BackendDeSaida.pedido())
        #expect(pedido.metodo == "POST")
        #expect(pedido.caminho == "/rest/v1/rpc/sair_da_equipe")
        let corpo = try #require(JSONSerialization.jsonObject(with: pedido.corpo) as? [String: String])
        #expect(corpo.keys.sorted() == ["estabelecimento_id"])
        #expect(corpo["estabelecimento_id"]?.lowercased() == casa.estabelecimentoID.uuidString.lowercased())
    }
}
