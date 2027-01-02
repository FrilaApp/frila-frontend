import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// Anota a rota e a credencial de cada pedido.
private final class ServidorQueAnota: URLProtocol {
    private static let trava = NSLock()
    nonisolated(unsafe) private static var recebidos: [(rota: String, autorizacao: String?)] = []
    static func limpar() { trava.withLock { recebidos = [] } }
    static var pedidos: [(rota: String, autorizacao: String?)] { trava.withLock { recebidos } }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else { return }
        Self.trava.withLock { Self.recebidos.append((url.path, request.value(forHTTPHeaderField: "Authorization"))) }
        let resposta = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: (try? FixturesDoContrato.dados("resultado-registro")) ?? Data("{}".utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

/// A renovação devolve outra credencial da mesma sessão; os demais pedidos são anotados.
private final class ServidorQueRenova: URLProtocol {
    static let renovada = SessaoSintetica.token(expiraEm: 4_102_444_801)
    private static let trava = NSLock()
    nonisolated(unsafe) private static var recebidos: [(rota: String, autorizacao: String?)] = []
    static func limpar() { trava.withLock { recebidos = [] } }
    static var pedidos: [(rota: String, autorizacao: String?)] { trava.withLock { recebidos } }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else { return }
        Self.trava.withLock { Self.recebidos.append((url.path, request.value(forHTTPHeaderField: "Authorization"))) }
        let resposta = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
        let corpo = url.path == "/auth/v1/token"
            ? Data((#"{"access_token":"\#(Self.renovada)","token_type":"bearer","expires_in":3600,"expires_at":4102444801,"# +
                #""refresh_token":"refresh-novo","user":\#(SessaoSintetica.usuario)}"#).utf8)
            : (try? FixturesDoContrato.dados("resultado-registro")) ?? Data("{}".utf8)
        client?.urlProtocol(self, didLoad: corpo)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

private final class SemRede: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() { client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet)) }
    override func stopLoading() {}
}

@Suite("Cliente Supabase: o pedido sai na sessão esperada", .serialized)
struct SessaoDoClienteTests {
    private static let url = URL(string: "https://frila-teste.supabase.co")!
    private static let turnoID = UUID(uuidString: "60000000-0000-0000-0000-000000000001")!

    private func registrar(_ api: SupabaseApiCliente) async throws {
        _ = try await api.fazerCheckin(turnoID: Self.turnoID, distanciaMetros: 10, registradoEm: .now)
    }

    /// Os pedidos que exigem a sessão esperada, pela rota de cada um.
    private static func osDaLista(_ api: SupabaseApiCliente) throws -> [String: @Sendable () async throws -> Void] {
        let periodo = try Periodo(inicio: .now, fim: .now.addingTimeInterval(3_600))
        let publicacao = PublicacaoVaga(
            estabelecimentoID: UUID(), funcaoID: UUID(), periodo: periodo, local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997), valor: Dinheiro(centavos: 12000), posicoes: 1,
            inclusos: Inclusos(refeicao: false, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", modo: .urgencia, chave: UUID()
        )
        let alvo = Alvo(tipo: .estabelecimento, id: UUID())
        let ponto = try Coordenada(latitude: -15.8267, longitude: -47.9218)
        let perfil = DadosPerfilProfissional(funcoes: [UUID()], pontoBase: ponto, disponibilidades: [])
        let chamadas: [String: @Sendable () async throws -> Void] = [
            "fazer_checkin": { _ = try await api.fazerCheckin(turnoID: UUID(), distanciaMetros: nil, registradoEm: .now) },
            "fazer_checkout": { _ = try await api.fazerCheckout(turnoID: UUID(), distanciaMetros: nil, registradoEm: .now) },
            "avaliar": { _ = try await api.avaliar(turnoID: UUID(), resposta: true) },
            "publicar_vaga": { _ = try await api.publicarVaga(publicacao) },
            "republicar_vaga": { _ = try await api.republicarVaga(id: UUID(), periodo: periodo, chave: UUID()) },
            "cancelar_posicao": { _ = try await api.cancelarPosicao(id: UUID(), motivo: "Imprevisto pessoal") },
            "cancelar_vaga": { _ = try await api.cancelarVaga(id: UUID(), motivo: "Imprevisto pessoal") },
            "candidatar": { _ = try await api.candidatar(vagaID: UUID()) },
            "bloquear": { _ = try await api.bloquear(alvo) },
            "desbloquear": { _ = try await api.desbloquear(alvo) },
            "criar_perfil_profissional": { _ = try await api.criarPerfilProfissional(perfil) },
            "atualizar_perfil_profissional": { _ = try await api.atualizarPerfilProfissional(AlteracaoPerfilProfissional(funcoes: [UUID()])) },
            "atualizar_apresentacao_profissional": { _ = try await api.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "Texto sintético")) },
            "definir_regioes_atendidas": { _ = try await api.definirRegioesAtendidas(RegioesAtendidas(regioes: [2], atendeTodoDF: false)) },
            "definir_servicos": { _ = try await api.definirServicos([], versaoVista: nil) },
        ]
        return chamadas
    }

    @Test("Sem sessão esperada, cada pedido da lista é recusado e nada sai")
    func recusaSemSessaoEsperada() async throws {
        let api = try await SessaoSintetica.cliente(ServidorQueAnota.self)
        ServidorQueAnota.limpar()
        let chamadas = try Self.osDaLista(api)
        #expect(Set(chamadas.keys) == SupabaseApiCliente.rpcsDaSessaoEsperada)

        for (rota, chamada) in chamadas {
            await #expect(throws: SessaoDaAcaoRecusada.self, "\(rota)") { try await chamada() }
        }

        #expect(ServidorQueAnota.pedidos.isEmpty)
    }

    @Test("O pedido leva a credencial da sessão esperada")
    func credencialNoPedido() async throws {
        let api = try await SessaoSintetica.cliente(ServidorQueAnota.self)
        ServidorQueAnota.limpar()

        try await api.naSessaoAberta { try await registrar(api) }

        #expect(ServidorQueAnota.pedidos.map(\.autorizacao) == ["Bearer \(SessaoSintetica.token())"])
    }

    @Test("Cada pedido da lista leva a credencial da sessão esperada")
    func credencialNaLista() async throws {
        let api = try await SessaoSintetica.cliente(ServidorQueAnota.self)
        ServidorQueAnota.limpar()

        for chamada in try Self.osDaLista(api).values {
            // A resposta é a mesma para todas as rotas: o que interessa é o pedido.
            try? await api.naSessaoAberta { try await chamada() }
        }

        #expect(Set(ServidorQueAnota.pedidos.map(\.rota)) == Set(SupabaseApiCliente.rpcsDaSessaoEsperada.map { "/rest/v1/rpc/\($0)" }))
        #expect(ServidorQueAnota.pedidos.allSatisfy { $0.autorizacao == "Bearer \(SessaoSintetica.token())" })
    }

    @Test("A renovação da credencial conserva a sessão, e o pedido sai com a credencial nova")
    func renovacaoConservaASessao() async throws {
        let api = try await SessaoSintetica.cliente(ServidorQueRenova.self, expiraEm: SessaoSintetica.quaseVencida)
        let sessao = try #require(api.sessaoDaAcao().sessao)
        ServidorQueRenova.limpar()

        try await SessaoDaAcao.$esperada.withValue(sessao) { try await registrar(api) }

        #expect(api.sessaoDaAcao() == .aberta(sessao))
        let registros = ServidorQueRenova.pedidos.filter { $0.rota == "/rest/v1/rpc/fazer_checkin" }
        #expect(registros.map(\.autorizacao) == ["Bearer \(ServidorQueRenova.renovada)"])
    }

    @Test("Sem rede e com a credencial vencendo, o pedido vai para a fila com a conta da sessão")
    @MainActor
    func semRedeVaiParaAFila() async throws {
        let api = try await SessaoSintetica.cliente(SemRede.self, expiraEm: SessaoSintetica.quaseVencida)
        let fila = ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
        let posicaoID = UUID()
        let folha = CancelamentoViewModel(
            lado: .profissional, alvo: .posicao(id: posicaoID, turnoID: Self.turnoID),
            periodo: try Periodo(inicio: .now.addingTimeInterval(86_400), fim: .now.addingTimeInterval(90_000)),
            fila: fila, leitor: api,
            executar: { .posicao(try await api.cancelarPosicao(id: posicaoID, motivo: $0)) }
        )
        folha.motivo = .imprevistoPessoal

        await folha.confirmar()

        #expect(folha.estado == .concluido(.naFila))
        #expect(try await fila.pendentes().map(\.contaID) == [SessaoSintetica.conta])
    }

    @Test("Só a sessão aberta manda o pedido")
    func soASessaoAberta() async throws {
        let armazenamento = ArmazenamentoDeSessaoEmMemoria()
        let api = try await SessaoSintetica.cliente(ServidorQueAnota.self, armazenamento: armazenamento)
        let anterior = try #require(api.sessaoDaAcao().sessao)
        try await SessaoSintetica.entrar(em: armazenamento, url: Self.url, geracao: "sessao-2")
        ServidorQueAnota.limpar()

        for (rota, chamada) in try Self.osDaLista(api) {
            await #expect(throws: SessaoDaAcaoRecusada.self, "\(rota)") {
                try await SessaoDaAcao.$esperada.withValue(anterior) { try await chamada() }
            }
        }

        #expect(api.sessaoDaAcao().sessao?.contaID == anterior.contaID)
        #expect(ServidorQueAnota.pedidos.isEmpty)
    }

    @Test("Sem entrada, ou com credencial sem `session_id`, não há sessão que valha")
    func sessaoDesconhecida() async throws {
        let armazenamento = ArmazenamentoDeSessaoEmMemoria()
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [ServidorQueAnota.self]
        let api = SupabaseApiCliente(
            url: Self.url, chavePublicavel: "sb_publishable_teste", telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao), armazenamentoDaSessao: armazenamento
        )
        #expect(api.sessaoDaAcao() == .semSessao)

        try await SessaoSintetica.entrar(em: armazenamento, url: Self.url, geracao: nil)

        #expect(api.sessaoDaAcao() == .ilegivel)
    }
}
