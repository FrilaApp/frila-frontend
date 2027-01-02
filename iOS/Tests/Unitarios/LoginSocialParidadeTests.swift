import AuthenticationServices
@testable import FrilaApresentacao
import FrilaDados
import SwiftUI
import Testing
import UIKit

private final class ApiSocialDeAparencia: ApiClienteEncaminhador, @unchecked Sendable {
    override var suportaLoginSocial: Bool {
        SupabaseApiCliente.suportaLoginSocial(infoDictionary: [:], environment: ["FRILA_LOGIN_SOCIAL_DEV": "1"])
    }
}

@Suite(.serialized)
@MainActor
struct LoginSocialParidadeTests {
    @Test(arguments: [false, true], [false, true])
    func googleMantemAlvoMinimoNosTemasETamanhos(escuro: Bool, ax5: Bool) async throws {
        let host = UIHostingController(rootView: BotaoGoogleOficial {}
            .environment(\.colorScheme, escuro ? .dark : .light)
            .environment(\.dynamicTypeSize, ax5 ? .accessibility5 : .large))
        let janela = try montar(host)
        defer { janela.isHidden = true }
        try await Task.sleep(for: .milliseconds(100))
        let tamanho = host.sizeThatFits(in: CGSize(width: 320, height: 2000))
        #expect(tamanho.height >= 44)
        #expect(tamanho.width <= 320)
    }

    // O botão da Apple é um UIView: presença, altura e estado saem da hierarquia. A árvore de acessibilidade do SwiftUI
    // não é montada num teste hospedado, sem cliente de acessibilidade; o do Google, puro SwiftUI, não é visível aqui.
    @Test(arguments: [false, true], [false, true])
    func telaMostraBotaoDaAppleEPropagaCarregando(escuro: Bool, ax5: Bool) async throws {
        let vm = EntradaComSenhaViewModel(api: ApiSocialDeAparencia())
        #expect(vm.mostrarLoginSocial)
        let host = UIHostingController(rootView: TelaEntradaComSenha(
            viewModel: vm, aoCriarConta: { _ in }, aoEsqueciSenha: { _ in }, aoConcluir: { _ in }
        ).environment(\.colorScheme, escuro ? .dark : .light)
            .environment(\.dynamicTypeSize, ax5 ? .accessibility5 : .large))
        // Janela alta: em AX5 os botões sociais ficam abaixo da dobra.
        let janela = try montar(host, altura: 4000)
        defer { janela.isHidden = true }
        for carregando in [false, true, false] {
            vm.carregando = carregando
            try await Task.sleep(for: .milliseconds(150))
            host.view.layoutIfNeeded()
            let apple = try #require(encontrarApple(host.view), "Botão da Apple ausente, carregando=\(carregando)")
            #expect(apple.bounds.height >= 44)
            #expect(apple.isEnabled == !carregando)
        }
    }

    private func montar<V: View>(_ host: UIHostingController<V>, altura: CGFloat = 900) throws -> UIWindow {
        let cena = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let janela = UIWindow(windowScene: cena)
        janela.frame = CGRect(x: 0, y: 0, width: 320, height: altura)
        host.view.frame = janela.bounds
        janela.rootViewController = host
        janela.makeKeyAndVisible()
        host.view.layoutIfNeeded()
        return janela
    }

    private func encontrarApple(_ vista: UIView) -> ASAuthorizationAppleIDButton? {
        if let botao = vista as? ASAuthorizationAppleIDButton { return botao }
        return vista.subviews.lazy.compactMap { encontrarApple($0) }.first
    }
}
