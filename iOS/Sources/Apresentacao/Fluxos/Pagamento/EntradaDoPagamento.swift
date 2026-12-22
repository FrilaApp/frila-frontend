import FrilaDominio
import SwiftUI

private struct FonteDoPagamentoChave: EnvironmentKey {
    static let defaultValue: (any FonteDoPagamento)? = nil
}

public extension EnvironmentValues {
    /// A chave do pagamento: nula é desligada, e é o padrão. Hoje só o build de desenvolvimento põe uma fonte aqui.
    var fonteDoPagamento: (any FonteDoPagamento)? {
        get { self[FonteDoPagamentoChave.self] }
        set { self[FonteDoPagamentoChave.self] = newValue }
    }
}

/// O único caminho para as telas do pagamento. Com a chave desligada não desenha nada, e a tela do turno fica como é.
struct EntradaDoPagamento: View {
    enum Lado { case casa, profissional }

    let turnoID: UUID
    let lado: Lado
    @Environment(\.fonteDoPagamento) private var fonte
    @State private var aberta = false

    var body: some View {
        if let fonte {
            FrilaGrupoDeLinhas {
                FrilaLinhaDeOpcao(icone: "creditcard", titulo: TextosDoPagamento.titulo,
                                  subtitulo: TextosDoPagamento.subtituloDaEntrada, remate: .navega) { aberta = true }
                    .accessibilityIdentifier("abrir-pagamento")
            }
            .sheet(isPresented: $aberta) {
                switch lado {
                case .casa: TelaPagamentoDaCasa(turnoID: turnoID, fonte: fonte)
                case .profissional: TelaPagamentoDoProfissional(turnoID: turnoID, fonte: fonte)
                }
            }
        }
    }
}
