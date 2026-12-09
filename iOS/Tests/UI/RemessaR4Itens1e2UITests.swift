import XCTest

/// Cobertura UI dos itens 1 e 2 da remessa r4 (push Login <-> Recuperação e 6 caixas OTP sobre TextField nativo).
@MainActor
final class RemessaR4Itens1e2UITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testLoginERecuperacaoNavegamPorPushComBotaoEGestoNativoDeVoltar() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR"
        ]
        app.launch()

        let campoEmailLogin = app.textFields["entrada-senha-email"]
        XCTAssertTrue(campoEmailLogin.waitForExistence(timeout: 10))
        UIPasteboard.general.string = "antes@frila.app"
        colarPeloMenuNativo(em: campoEmailLogin, app: app)
        esperarValor(campoEmailLogin, "antes@frila.app")
        let esqueci = app.buttons["entrada-senha-esqueci"]
        tocarFechandoTeclado(esqueci, em: app)

        let campoRecuperacao = app.textFields["recuperacao-email"]
        let botaoVoltar = app.navigationBars.buttons.firstMatch
        XCTAssertTrue(campoRecuperacao.waitForExistence(timeout: 10))
        XCTAssertEqual(campoRecuperacao.value as? String, "antes@frila.app")
        XCTAssertTrue(botaoVoltar.exists)

        // Edita e-mail na recuperação e volta pelo botão nativo
        campoRecuperacao.tap()
        campoRecuperacao.typeText(".br")
        esperarValor(campoRecuperacao, "antes@frila.app.br")
        tocarFechandoTeclado(botaoVoltar, em: app)
        XCTAssertTrue(campoEmailLogin.waitForExistence(timeout: 10))
        XCTAssertEqual(campoEmailLogin.value as? String, "antes@frila.app.br", "Pop pelo botão nativo deve sincronizar e-mail editado")

        // Empurra novamente, edita e-mail e volta pelo gesto nativo da borda esquerda
        tocarFechandoTeclado(esqueci, em: app)
        XCTAssertTrue(campoRecuperacao.waitForExistence(timeout: 10))
        campoRecuperacao.tap()
        campoRecuperacao.typeText("g")
        esperarValor(campoRecuperacao, "antes@frila.app.brg")
        if app.buttons["OK"].exists && app.buttons["OK"].isHittable {
            app.buttons["OK"].tap()
        }

        let inicioBorda = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        let fimDireita = app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        inicioBorda.press(forDuration: 0.05, thenDragTo: fimDireita)

        XCTAssertTrue(campoEmailLogin.waitForExistence(timeout: 10), "Gesto nativo da borda esquerda deve retornar ao Login")
        XCTAssertTrue(campoEmailLogin.isHittable)
        XCTAssertEqual(campoEmailLogin.value as? String, "antes@frila.app.brg", "Pop pelo gesto nativo deve sincronizar e-mail editado")
    }

    func testCampoOTPSoportaDigitarApagarColarAmbiguoEColarValidoPreservandoAX() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_ABRIR_CODIGO",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        let codigo = app.textFields["codigo-campo"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(codigo.frame.height, 44)
        XCTAssertEqual(codigo.label, "Código de acesso")

        // 1. Digitar e apagar
        codigo.tap()
        codigo.typeText("123")
        esperarValor(codigo, "1, 2, 3")
        codigo.typeText(XCUIKeyboardKey.delete.rawValue)
        esperarValor(codigo, "1, 2")
        codigo.typeText(XCUIKeyboardKey.delete.rawValue)
        codigo.typeText(XCUIKeyboardKey.delete.rawValue)
        esperarValor(codigo, "Vazio")

        // 2. Colar ambíguo preserva vazio e exibe aviso
        UIPasteboard.general.string = "111222 333444"
        colarPeloMenuNativo(em: codigo, app: app)
        XCTAssertTrue(app.descendants(matching: .any)["codigo-colar-aviso"].waitForExistence(timeout: 5))
        esperarValor(codigo, "Vazio")

        // 3. Colar válido de 6 dígitos preenche e habilita Entrar
        UIPasteboard.general.string = "Código Frila: 654321"
        colarPeloMenuNativo(em: codigo, app: app)
        esperarValor(codigo, "6, 5, 4, 3, 2, 1")
        XCTAssertTrue(app.buttons["codigo-entrar"].isEnabled)
    }

    private func colarPeloMenuNativo(em campo: XCUIElement, app: XCUIApplication) {
        campo.tap()
        campo.press(forDuration: 1.2)
        let candidatos = [
            app.menuItems["Colar"].firstMatch,
            app.menuItems["Paste"].firstMatch,
            app.buttons["Colar"].firstMatch,
            app.buttons["Paste"].firstMatch,
        ]
        XCTAssertTrue(candidatos[0].waitForExistence(timeout: 5) || candidatos.dropFirst().contains { $0.waitForExistence(timeout: 1) })
        if let item = candidatos.first(where: { $0.exists }) {
            item.tap()
        } else {
            XCTFail("Menu nativo Colar/Paste não apareceu")
        }
    }

    private func esperarValor(_ elemento: XCUIElement, _ esperado: String, timeout: TimeInterval = 3) {
        let pred = NSPredicate(format: "value == %@", esperado)
        let exp = XCTNSPredicateExpectation(predicate: pred, object: elemento)
        XCTAssertEqual(XCTWaiter.wait(for: [exp], timeout: timeout), .completed, "Esperado valor AX '\(esperado)', obtido '\(elemento.value ?? "nil")'")
    }
}
