import AuthenticationServices
@testable import FrilaApresentacao
import FrilaDados
import SwiftUI
import Testing
import UIKit

private final class ApiDaCapturaSocial: ApiClienteEncaminhador, @unchecked Sendable {
    override var suportaLoginSocial: Bool { true }
}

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

    @Test func botoesSociaisFicamNoFluxoAbaixoDeEntrarComSenha() async throws {
        let vm = EntradaComSenhaViewModel(api: ApiDaCapturaSocial())
        let tela = TelaEntradaComSenha(viewModel: vm, aoCriarConta: { _ in }, aoEsqueciSenha: { _ in }, aoConcluir: { _ in })
        let host = UIHostingController(rootView: tela)
        let cena = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let janela = UIWindow(windowScene: cena)
        janela.frame = CGRect(x: 0, y: 0, width: 430, height: 932)
        janela.rootViewController = host
        janela.makeKeyAndVisible()
        defer { janela.isHidden = true }
        host.view.frame = janela.bounds
        host.view.setNeedsLayout()
        host.view.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(200))

        func encontrarApple(_ vista: UIView) -> ASAuthorizationAppleIDButton? {
            if let botao = vista as? ASAuthorizationAppleIDButton { return botao }
            return vista.subviews.lazy.compactMap { encontrarApple($0) }.first
        }
        func scrollViewAncestral(de vista: UIView) -> UIScrollView? {
            var atual: UIView? = vista.superview
            while let v = atual {
                if let sv = v as? UIScrollView { return sv }
                atual = v.superview
            }
            return nil
        }

        let apple = try #require(encontrarApple(host.view))
        let scrollView = try #require(scrollViewAncestral(de: apple))
        let quadroAppleNaJanela = apple.convert(apple.bounds, to: janela)
        // Sem rodapé ancorado, o ScrollView não tem safeAreaInset extra embaixo (rodapé teria >= 72 pt) e o botão Apple fica no fluxo rolável.
        #expect(scrollView.adjustedContentInset.bottom < 50, "Tela com login social não deve ter rodapé ancorado cobrindo o fluxo")
        #expect(quadroAppleNaJanela.height >= 44)
    }

    @Test func capturarTelaComDadosFicticios() async throws {
        guard let pasta = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_SOCIAL"] else { return }
        for escuro in [false, true] {
            for grande in [false, true] {
                let vm = EntradaComSenhaViewModel(api: ApiDaCapturaSocial())
                let tela = TelaEntradaComSenha(viewModel: vm, aoCriarConta: { _ in }, aoEsqueciSenha: { _ in }, aoConcluir: { _ in })
                    .environment(\.colorScheme, escuro ? .dark : .light)
                    .environment(\.dynamicTypeSize, grande ? .accessibility5 : .large)
                let host = UIHostingController(rootView: tela)
                let cena = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
                let janela = UIWindow(windowScene: cena)
                janela.frame = CGRect(x: 0, y: 0, width: 430, height: grande ? 2600 : 1400)
                janela.overrideUserInterfaceStyle = escuro ? .dark : .light
                host.overrideUserInterfaceStyle = escuro ? .dark : .light
                janela.rootViewController = host
                janela.makeKeyAndVisible()
                host.view.frame = janela.bounds
                host.view.setNeedsLayout()
                host.view.layoutIfNeeded()
                try await Task.sleep(for: .milliseconds(300))
                let imagem = UIGraphicsImageRenderer(bounds: janela.bounds).image { contexto in
                    host.view.layer.render(in: contexto.cgContext)
                }
                let pixels = try #require(imagem.cgImage?.dataProvider?.data)
                let bytes = pixels as Data
                #expect(Set(bytes).count > 16, "Captura vazia não serve como evidência visual")
                let dados = try #require(imagem.pngData())
                let nome = "ios-\(escuro ? "escuro" : "claro")-\(grande ? "ax5" : "padrao").png"
                try FileManager.default.createDirectory(atPath: pasta, withIntermediateDirectories: true)
                try dados.write(to: URL(fileURLWithPath: pasta).appendingPathComponent(nome))
                janela.isHidden = true
            }
        }
    }
}
