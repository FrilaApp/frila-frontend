import Foundation

/// Porta para a operação de exclusão definitiva de conta (App Store 5.1.1(v), RF25).
/// Fica em arquivo e protocolo próprios para não colidir com o merge de `ApiCliente` (#50).
public protocol ExclusaoDeContaPorta: Sendable {
    /// A sessão deste aparelho tem a identidade `apple` (Entrar com a Apple).
    func temIdentidadeApple() async -> Bool

    /// `codigoDaApple` é o `authorization_code` de uma autorização nova da Apple, para o servidor
    /// revogar o acesso (contrato 0.2.125, App Store 5.1.1(v)). Vale uma vez: só vive na memória e
    /// nunca vai para log. Sem ele, a exclusão é a mesma.
    func excluirConta(codigoDaApple: String?) async throws -> ExclusaoDeConta
}

extension ExclusaoDeContaPorta {
    public func excluirConta() async throws -> ExclusaoDeConta {
        try await excluirConta(codigoDaApple: nil)
    }
}

/// Resposta da exclusão de conta (contrato 0.2.18+, schema `ExclusaoDeConta`).
public struct ExclusaoDeConta: Codable, Equatable, Sendable {
    public let perfilRemovidoEm: Date
    public let dadosApagadosAte: DataCivil
    public let turnosCancelados: Int

    public init(perfilRemovidoEm: Date, dadosApagadosAte: DataCivil, turnosCancelados: Int) {
        self.perfilRemovidoEm = perfilRemovidoEm
        self.dadosApagadosAte = dadosApagadosAte
        self.turnosCancelados = turnosCancelados
    }
}
