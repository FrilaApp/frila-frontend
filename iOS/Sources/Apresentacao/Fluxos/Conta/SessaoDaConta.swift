import Foundation

/// A geração da sessão: sobe quando ela termina. Um pedido feito numa sessão não age na seguinte.
@MainActor
public final class SessaoDaConta {
    public static let compartilhada = SessaoDaConta()
    private var numero = 0
    /// O texto da contestação em andamento. Cada sessão tem o seu: o da que terminou fica para trás.
    public private(set) var rascunho = RascunhoDaContestacao()

    public func encerrar() {
        numero += 1
        rascunho = RascunhoDaContestacao()
    }

    /// Guarda a geração de agora e responde, depois, se ela ainda é a atual.
    public func conferencia() -> @MainActor () -> Bool {
        let pedida = numero
        return { self.numero == pedida }
    }
}
