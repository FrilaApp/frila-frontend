import FrilaDominio
import SwiftUI

/// A confirmação antes de o profissional desbloquear um estabelecimento (T13). Folha do app, e não alerta do sistema: o
/// texto inteiro rola em qualquer tamanho de letra, e manter o bloqueio é o botão principal. Arrastar para fechar
/// mantém o bloqueio. Os botões ficam presos embaixo; na letra de acessibilidade, no fim da rolagem, como na folha de
/// cancelar turno.
struct FolhaDeDesbloqueio: View {
    let nome: String
    let manter: () -> Void
    let desbloquear: () -> Void
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                Text(verbatim: TextosBloqueios.confirmarDesbloqueio)
                    .font(FrilaTipo.tituloDaTela)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: TextosBloqueios.efeitoDesbloqueioDeEstabelecimento(nome))
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("efeito-desbloqueio")
                if tamanhoDoTexto.isAccessibilitySize {
                    VStack(spacing: FrilaEspaco.item) { botoes }
                }
            }
            .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, FrilaEspaco.grupo)
            // Folga para a alça da folha.
            .padding(.top, FrilaEspaco.grupo + FrilaEspaco.bloco)
            .padding(.bottom, FrilaEspaco.grupo)
        }
        .background(FrilaCor.fundo.ignoresSafeArea())
        .modifier(RodapeAncoradoForaDeAX { botoes })
        .presentationCornerRadius(FrilaRaio.folha)
        .presentationDragIndicator(.visible)
    }

    @ViewBuilder private var botoes: some View {
        BotaoPrimario(verbatim: TextosBloqueios.manterBloqueio, acao: manter)
            .accessibilityIdentifier("manter-bloqueio")
        BotaoSecundario(verbatim: TextosBloqueios.desbloquear, acao: desbloquear)
            .accessibilityIdentifier("confirmar-desbloqueio")
    }
}
