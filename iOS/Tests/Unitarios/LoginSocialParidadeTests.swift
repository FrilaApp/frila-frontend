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

    @Test(arguments: [false, true], [false, true])
    func telaMantemAmbosOsBotoesEPropagaCarregando(escuro: Bool, ax5: Bool) async throws {
        let vm = EntradaComSenhaViewModel(api: ApiSocialDeAparencia())
        #expect(vm.mostrarLoginSocial)
        let host = UIHostingController(rootView: TelaEntradaComSenha(
            viewModel: vm, aoCriarConta: { _ in }, aoEsqueciSenha: { _ in }, aoConcluir: { _ in }
        ).environment(\.colorScheme, escuro ? .dark : .light)
            .environment(\.dynamicTypeSize, ax5 ? .accessibility5 : .large))
        let janela = try montar(host)
        defer { janela.isHidden = true }
        for carregando in [false, true, false] {
            vm.carregando = carregando
            try await Task.sleep(for: .milliseconds(150))
            host.view.layoutIfNeeded()
            let elementos = elementosAcessiveis(host.view)
            for id in ["entrada-social-apple", "entrada-social-google"] {
                let elemento = try #require(elementos.first {
                    ($0 as? any UIAccessibilityIdentification)?.accessibilityIdentifier == id
                }, "Botão social ausente: \(id), carregando=\(carregando)")
                #expect(elemento.accessibilityFrame.height >= 44)
                #expect(elemento.accessibilityTraits.contains(.notEnabled) == carregando)
            }
            let apple = try #require(encontrarApple(host.view))
            #expect(apple.isEnabled == !carregando)
        }
    }

    private func montar<V: View>(_ host: UIHostingController<V>) throws -> UIWindow {
        let cena = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let janela = UIWindow(windowScene: cena)
        janela.frame = CGRect(x: 0, y: 0, width: 320, height: 900)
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

    private func elementosAcessiveis(_ raiz: NSObject) -> [NSObject] {
        var vistos = Set<ObjectIdentifier>()
        func visitar(_ objeto: NSObject) -> [NSObject] {
            guard vistos.insert(ObjectIdentifier(objeto)).inserted else { return [] }
            var filhos = (objeto as? UIView)?.subviews.map { $0 as NSObject } ?? []
            filhos += (objeto.accessibilityElements ?? []).compactMap { $0 as? NSObject }
            filhos += (objeto.automationElements ?? []).compactMap { $0 as? NSObject }
            let quantidade = objeto.accessibilityElementCount()
            if quantidade > 0 && quantidade < 200 {
                filhos += (0..<quantidade).compactMap { objeto.accessibilityElement(at: $0) as? NSObject }
            }
            return [objeto] + filhos.flatMap(visitar)
        }
        return visitar(raiz)
    }
}
