import SwiftUI

/// Na tela do turno, o que um envio deixou por resolver: de que se trata, a frase e um botão. Nada abre sozinho.
struct AvisoDeEnvioQueFalhou: View {
    let titulo: String
    let falha: String
    let identificador: String
    var botao: LocalizedStringKey = "Fechar"
    let acao: @MainActor () -> Void

    var body: some View {
        BlocoComRotuloDeGrupo(titulo) {
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                AvisoFrila(verbatim: falha, tom: .alerta)
                    .accessibilityIdentifier("aviso-de-\(identificador)-no-turno")
                BotaoSecundario(botao) { acao() }
                    .accessibilityIdentifier("botao-do-aviso-de-\(identificador)")
            }
        }
    }
}
