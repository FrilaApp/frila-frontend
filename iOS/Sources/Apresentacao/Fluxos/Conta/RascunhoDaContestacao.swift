import Foundation
import FrilaDominio

/// O que se está escrevendo na contestação, só na memória. A tela da conta suspensa pode ser recriada (o aviso sobre a
/// situação da conta reavalia a sessão), e o texto só volta para a mesma suspensão.
@MainActor
public final class RascunhoDaContestacao {
    public struct Texto: Equatable, Sendable {
        let relato: String
        let formularioAberto: Bool
    }

    private var motivo: String?
    private var desde: Date?
    private var texto: Texto?

    public init() {}

    func guardar(_ texto: Texto, de suspensao: Suspensao) {
        motivo = suspensao.motivo
        desde = suspensao.desde
        self.texto = texto
    }

    func texto(de suspensao: Suspensao) -> Texto? {
        motivo == suspensao.motivo && desde == suspensao.desde ? texto : nil
    }
}
