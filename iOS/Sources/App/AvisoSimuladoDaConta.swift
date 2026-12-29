#if DEBUG
import Foundation

extension Notification.Name {
    /// `-FRILA_CONTA_AO_SAIR aviso`: entrega ao roteador o aviso sobre a situação da conta.
    static let frilaAvisoSimuladoDaConta = Notification.Name("FrilaAvisoSimuladoDaConta")
}
#endif
