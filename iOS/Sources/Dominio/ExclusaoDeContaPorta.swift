import Foundation

/// Porta para a operação de exclusão definitiva de conta (App Store 5.1.1(v), RF25).
/// Fica em arquivo e protocolo próprios para não colidir com o merge de `ApiCliente` (#50).
public protocol ExclusaoDeContaPorta: Sendable {
    /// Vale para todas as telas que usam esta porta.
    var travaDeExclusao: TravaDeExclusaoDeConta { get }

    /// A conta com sessão neste aparelho agora; `nil` sem sessão.
    func contaDaSessao() async -> UUID?

    /// A sessão deste aparelho tem a identidade `apple` (Entrar com a Apple).
    func temIdentidadeApple() async -> Bool

    /// Exclui `conta`, com a sessão dela. Se a sessão do aparelho já for outra, ou nenhuma, lança
    /// `SessaoDaExclusaoMudou` sem mandar nada.
    ///
    /// `codigoDaApple` é o `authorization_code` de uma autorização nova da Apple, para o servidor
    /// revogar o acesso (contrato 0.2.125, App Store 5.1.1(v)). Vale uma vez: só vive na memória e
    /// nunca vai para log. Sem ele, a exclusão é a mesma.
    ///
    /// Falha que não prova que a conta continua de pé é conferida antes: lança `ContaJaExcluida` ou
    /// `ExclusaoNaoConfirmada`, e só depois o erro do contrato.
    func excluirConta(conta: UUID, codigoDaApple: String?) async throws -> ExclusaoDeConta

    /// Encerra a sessão deste aparelho só se ela ainda for de `conta`. Sessão de outra fica.
    func encerrarSessao(de conta: UUID) async
}

extension ExclusaoDeContaPorta {
    /// Para quem não espera nada entre a confirmação e o pedido: exclui a conta da sessão de agora.
    public func excluirConta(codigoDaApple: String? = nil) async throws -> ExclusaoDeConta {
        guard let conta = await contaDaSessao() else { throw SessaoDaExclusaoMudou() }
        return try await excluirConta(conta: conta, codigoDaApple: codigoDaApple)
    }
}

/// A conta que confirmou a exclusão não é mais a do aparelho, ou a sessão acabou: nada foi mandado.
public struct SessaoDaExclusaoMudou: Error, Equatable, Sendable {
    public init() {}
}

/// O pedido falhou ou a resposta se perdeu, e a conferência mostrou que a conta já não existe: é sucesso, sem o resumo.
public struct ContaJaExcluida: Error, Equatable, Sendable {
    public init() {}
}

/// O pedido pode ter chegado ao servidor, e não deu para conferir a conta: a tela não afirma nem que sim nem que não.
public struct ExclusaoNaoConfirmada: Error, Equatable, Sendable {
    public init() {}
}

/// Uma exclusão por conta. Quem deu certo não pede de novo; quem falhou libera para tentar outra vez.
public final class TravaDeExclusaoDeConta: @unchecked Sendable {
    public enum Reserva: Equatable, Sendable { case feita, emAndamento, concluida }

    private enum Estado { case emAndamento, concluida }
    private let trava = NSLock()
    private var contas: [UUID: Estado] = [:]
    private var saidas: Set<UUID> = []

    public init() {}

    /// Confere e marca de uma vez só.
    public func reservar(_ conta: UUID) -> Reserva {
        trava.withLock {
            switch contas[conta] {
            case .emAndamento: return .emAndamento
            case .concluida: return .concluida
            case nil:
                contas[conta] = .emAndamento
                return .feita
            }
        }
    }

    /// Uma saída por exclusão, entre todas as telas: só quem reserva a chama.
    public func reservarSaida(_ conta: UUID) -> Bool {
        trava.withLock { saidas.insert(conta).inserted }
    }

    /// A saída não deu certo: outra tentativa pode chamá-la.
    public func liberarSaida(_ conta: UUID) {
        trava.withLock { _ = saidas.remove(conta) }
    }

    /// Estado final: não há volta.
    public func concluir(_ conta: UUID) {
        trava.withLock { contas[conta] = .concluida }
    }

    /// Só solta o que está em andamento; o que foi concluído continua concluído.
    public func liberar(_ conta: UUID) {
        trava.withLock {
            if contas[conta] == .emAndamento { contas[conta] = nil }
        }
    }
}

/// Resposta da exclusão de conta (contrato 0.2.18+, schema `ExclusaoDeConta`).
public struct ExclusaoDeConta: Equatable, Sendable {
    public let perfilRemovidoEm: Date
    public let dadosApagadosAte: DataCivil
    public let turnosCancelados: Int

    public init(perfilRemovidoEm: Date, dadosApagadosAte: DataCivil, turnosCancelados: Int) {
        self.perfilRemovidoEm = perfilRemovidoEm
        self.dadosApagadosAte = dadosApagadosAte
        self.turnosCancelados = turnosCancelados
    }
}
