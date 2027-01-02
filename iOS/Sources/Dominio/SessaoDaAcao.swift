import Foundation

/// A sessão a que um pedido pertence: a conta e a geração da credencial. A renovação conserva a geração; uma nova entrada
/// cria outra, mesmo na mesma conta.
public struct SessaoDaAcao: Equatable, Sendable {
    public let contaID: UUID
    public let geracao: String

    public init(contaID: UUID, geracao: String) {
        self.contaID = contaID
        self.geracao = geracao
    }

    /// A sessão que o pedido em andamento exige. O cliente a confere ao montar o pedido.
    @TaskLocal public static var esperada: SessaoDaAcao?
}

public enum LeituraDaSessao: Equatable, Sendable {
    case aberta(SessaoDaAcao)
    case semSessao
    /// Há algo guardado que não deu para ler. Não é o mesmo que não haver sessão.
    case ilegivel

    public var sessao: SessaoDaAcao? {
        if case let .aberta(sessao) = self { sessao } else { nil }
    }
}

public protocol LeitorDaSessao: Sendable {
    /// Sem suspensão: quem pede uma ação lê no toque.
    func sessaoDaAcao() -> LeituraDaSessao
}

/// A sessão esperada não é a aberta: nada foi enviado.
public struct SessaoDaAcaoRecusada: Error, Equatable, Sendable {
    public init() {}
}
