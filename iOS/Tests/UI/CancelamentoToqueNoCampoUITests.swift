import XCTest

/// Numa folha, o toque no campo em foco era lido como fora dele e fechava o teclado: o cursor não se movia e o menu de
/// colar não abria. Dentro do campo o teclado e o foco ficam; logo acima e logo abaixo, o toque segue fechando.
extension CancelamentoDoProfissionalUITests {
    func testToqueNoCampoEmFocoNaFolhaSemRolar() { conferirNaFolha(rolando: false) }

    func testToqueNoCampoEmFocoNaFolhaRolada() { conferirNaFolha(rolando: true) }

    /// Tela cheia, com o campo registrado no toque fora: já era assim, e segue.
    func testToqueNoCampoEmFocoNaTelaCheia() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_ENTRADA", "-FRILA_SCENARIO", "primeiro-acesso", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let campo = app.secureTextFields["entrada-senha-campo"]
        XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer))
        campo.tap()
        conferirToques(campo, em: app)
    }

    private func conferirNaFolha(rolando: Bool) {
        let app = abrir("turno-confirmado-longe")
        tocar(app.tabBars.buttons["Meus turnos"])
        tocar(app.buttons["meu-turno-23000000-0000-0000-0000-000000000001"])
        let cancelar = app.buttons["cancelar-turno"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer))
        app.swipeUp()
        for _ in 0..<5 where !cancelar.isHittable { app.swipeUp() }
        tocar(cancelar)
        tocar(app.buttons["motivo-outro"])
        let campo = app.descendants(matching: .any)["detalhes-do-cancelamento"].firstMatch
        XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer))
        if rolando { app.swipeUp(velocity: .slow) }
        campo.tap()
        conferirToques(campo, em: app)
    }

    private func abrir(_ cenario: String) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_CACHE_VAZIO_UI_TEST", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    /// Toques de verdade, na coordenada: dentro do campo, 20 pt acima e 20 pt abaixo do texto.
    private func conferirToques(_ campo: XCUIElement, em app: XCUIApplication) {
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer))
        func esperarQuieto() {
            var anterior = campo.frame, iguais = 0
            let fim = Date().addingTimeInterval(5)
            while iguais < 3, Date() < fim {
                Thread.sleep(forTimeInterval: 0.2)
                iguais = campo.frame == anterior ? iguais + 1 : 0
                anterior = campo.frame
            }
        }
        func toque(_ y: CGFloat) {
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: campo.frame.midX, dy: y)).tap()
        }
        for vez in 1...2 {
            esperarQuieto()
            toque(campo.frame.midY)
            XCTAssertFalse(teclado.waitForNonExistence(timeout: 2), "toque \(vez) dentro do campo mantém o teclado")
            XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 2), "e o foco")
        }
        for (onde, y) in [("logo acima", { campo.frame.minY - 20 }), ("logo abaixo", { campo.frame.maxY + 20 })] {
            esperarQuieto()
            toque(y())
            XCTAssertTrue(teclado.waitForNonExistence(timeout: 3), "o toque \(onde) do campo fecha o teclado")
            // Depois do último, a tela pode já ter mudado: não há o que reabrir.
            guard onde != "logo abaixo" else { break }
            campo.tap()
            XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer))
        }
    }
}
