import Foundation
@testable import FrilaDados
import FrilaDominio
import Testing

/// Sessão sintética para os testes do cliente real, sem sair da máquina: um cliente à parte, no mesmo armazenamento, responde
/// o pedido de usuário por conta própria e grava a sessão.
enum SessaoSintetica {
    static let conta = UUID(uuidString: "11111111-1111-4111-8111-111111111111")!

    /// O usuário como o servidor de autenticação o devolve.
    static var usuario: String {
        #"{"id":"\#(conta.uuidString.lowercased())","aud":"authenticated","created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","user_metadata":{},"app_metadata":{}}"#
    }

    /// Validade dentro da margem de renovação do SDK: entra como está, e o pedido seguinte a renova antes.
    static var quaseVencida: Int { Int(Date.now.timeIntervalSince1970) + 10 }

    /// JWT sem assinatura válida. Sem `expiraEm`, o `exp` é em 2100.
    static func token(
        de conta: UUID = SessaoSintetica.conta, geracao: String? = "sessao-1", expiraEm: Int = 4_102_444_800
    ) -> String {
        let parte = { (json: String) in Data(json.utf8).base64EncodedString().replacingOccurrences(of: "=", with: "") }
        let sessao = geracao.map { #","session_id":"\#($0)""# } ?? ""
        let corpo = #"{"sub":"\#(conta.uuidString.lowercased())","exp":\#(expiraEm)"# + sessao + "}"
        return [parte(#"{"alg":"none"}"#), parte(corpo), "x"].joined(separator: ".")
    }

    /// Entra (ou entra de novo) no armazenamento.
    static func entrar(
        em armazenamento: ArmazenamentoDeSessaoEmMemoria, url: URL, geracao: String? = "sessao-1", expiraEm: Int = 4_102_444_800
    ) async throws {
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [UsuarioSintetico.self]
        let semeador = SupabaseApiCliente(
            url: url, chavePublicavel: "sb_publishable_teste", telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao), armazenamentoDaSessao: armazenamento
        )
        _ = try await semeador.cliente.auth.setSession(
            accessToken: token(geracao: geracao, expiraEm: expiraEm), refreshToken: "refresh-sintetico"
        )
    }

    /// Um cliente real com a sessão já aberta, falando com o servidor de mentira do teste.
    static func cliente(
        _ protocolo: URLProtocol.Type, host: String = "frila-teste.supabase.co",
        armazenamento: ArmazenamentoDeSessaoEmMemoria = ArmazenamentoDeSessaoEmMemoria(), expiraEm: Int = 4_102_444_800
    ) async throws -> SupabaseApiCliente {
        let url = try #require(URL(string: "https://\(host)"))
        try await entrar(em: armazenamento, url: url, expiraEm: expiraEm)
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [protocolo]
        return SupabaseApiCliente(
            url: url, chavePublicavel: "sb_publishable_teste", telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao), armazenamentoDaSessao: armazenamento
        )
    }
}

extension ApiCliente {
    /// A chamada na sessão aberta agora, como as telas fazem.
    func naSessaoAberta<T>(isolation: isolated (any Actor)? = #isolation, _ chamada: () async throws -> T) async throws -> T {
        let sessao = try #require(sessaoDaAcao().sessao)
        return try await SessaoDaAcao.$esperada.withValue(sessao, operation: chamada, isolation: isolation)
    }
}

private final class UsuarioSintetico: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else { return }
        let resposta = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(SessaoSintetica.usuario.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
