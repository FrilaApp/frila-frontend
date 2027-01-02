import SwiftUI

/// Na tela do turno, o envio que não deu certo: o que foi, por quê e "Fechar". Só diz; não abre nada.
struct AvisoDeEnvioQueFalhou: View {
    let titulo: String
    let falha: String
    let identificador: String
    let fechar: @MainActor () -> Void

    var body: some View {
        BlocoComRotuloDeGrupo(titulo) {
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                AvisoFrila(verbatim: falha, tom: .alerta)
                    .accessibilityIdentifier("falha-de-\(identificador)-no-turno")
                BotaoSecundario("Fechar") { fechar() }
                    .accessibilityIdentifier("fechar-falha-de-\(identificador)")
            }
        }
    }
}
