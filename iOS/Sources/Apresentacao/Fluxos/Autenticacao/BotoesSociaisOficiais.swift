import AuthenticationServices
import SwiftUI

/// O controle do sistema fornece símbolo, título traduzido e semântica aprovados pela Apple.
/// O toque chama o fluxo já existente; não inicia uma segunda autenticação.
struct BotaoAppleOficial: View {
    var acao: () -> Void
    @Environment(\.colorScheme) private var tema
    @ScaledMetric(relativeTo: .body) private var altura = FrilaMetrica.alturaDoCampo

    var body: some View {
        ControleApple(estilo: tema == .dark ? .white : .black, acao: acao)
            .id(tema == .dark)
            .frame(maxWidth: .infinity)
            .frame(height: altura)
    }
}

private struct ControleApple: UIViewRepresentable {
    var estilo: ASAuthorizationAppleIDButton.Style
    var acao: () -> Void
    @Environment(\.isEnabled) private var habilitado

    func makeUIView(context: Context) -> ASAuthorizationAppleIDButton {
        let botao = ASAuthorizationAppleIDButton(type: .continue, style: estilo)
        botao.cornerRadius = FrilaRaio.entrada
        let coordenador = context.coordinator
        botao.addAction(UIAction { _ in coordenador.acao() }, for: .touchUpInside)
        return botao
    }

    func updateUIView(_ botao: ASAuthorizationAppleIDButton, context: Context) {
        context.coordinator.acao = acao
        botao.isEnabled = habilitado
    }

    func makeCoordinator() -> Coordenador { Coordenador(acao: acao) }

    @MainActor final class Coordenador {
        var acao: () -> Void
        init(acao: @escaping () -> Void) { self.acao = acao }
    }
}

struct BotaoGoogleOficial: View {
    var acao: () -> Void
    @ScaledMetric(relativeTo: .body) private var altura = FrilaMetrica.alturaDoCampo

    var body: some View {
        Button(action: acao) {
            HStack(spacing: 12) {
                Image("LoginGoogleOficial", bundle: bundleApresentacao)
                    .resizable()
                    .scaledToFit()
                    .frame(width: 20, height: 20)
                    .accessibilityHidden(true)
                Text("Continuar com o Google", bundle: bundleApresentacao)
                    .font(FrilaTipo.botaoPadrao)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: altura)
            .foregroundStyle(FrilaCor.loginGoogleTexto)
            .background(FrilaCor.loginGoogleFundo, in: RoundedRectangle(cornerRadius: FrilaRaio.entrada))
            .overlay(RoundedRectangle(cornerRadius: FrilaRaio.entrada).strokeBorder(FrilaCor.loginGoogleBorda, lineWidth: 1))
            .contentShape(RoundedRectangle(cornerRadius: FrilaRaio.entrada))
        }
        .buttonStyle(.plain)
    }
}
