import AuthenticationServices
@testable import FrilaApresentacao
import SwiftUI
import Testing
import UIKit

@Suite(.serialized)
@MainActor
struct LoginSocialAparenciaTests {
    @Test func botaoAppleEncaminhaUmToqueParaAcaoExistente() async throws {
        var toques = 0
        let host = UIHostingController(rootView: BotaoAppleOficial { toques += 1 })
        host.view.frame = CGRect(x: 0, y: 0, width: 360, height: 48)
        let cena = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let janela = UIWindow(windowScene: cena)
        janela.frame = host.view.frame
        janela.rootViewController = host
        janela.makeKeyAndVisible()
        defer { janela.isHidden = true }
        host.view.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(100))
        func encontrar(_ vista: UIView) -> ASAuthorizationAppleIDButton? {
            if let botao = vista as? ASAuthorizationAppleIDButton { return botao }
            return vista.subviews.lazy.compactMap { encontrar($0) }.first
        }
        let botao = try #require(encontrar(host.view))
        #expect(botao.bounds.height >= 44)
        botao.sendActions(for: .touchUpInside)
        #expect(toques == 1)
    }
}
