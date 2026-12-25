import XCTest

/// Publicar vaga, "Por turno": o valor é digitado, começa vazio e não há barra nem botões de valor pronto.
@MainActor
final class ValorDigitadoUITests: XCTestCase {
    private func abrirFormulario(_ extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_CADASTRO_UI_TEST",
                               "-FRILA_PUBLICAR_SEM_VALOR"] + extras
        app.launch()
        tocar(app.buttons["publicar-vaga-entrada"], timeout: 15)
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        return app
    }

    private func digitar(_ digitos: String, em app: XCUIApplication) -> XCUIElement {
        let campo = app.textFields["valor-vaga-campo"]
        trazerParaAJanela(campo, em: app, tentativas: 12)
        esperarEstabilizacaoDeFrame(campo, timeout: 3)
        campo.tap()
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 3))
        campo.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 9) + digitos)
        return campo
    }

    private func capturar(_ nome: String, em app: XCUIApplication) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    func testValorPorTurnoEDigitadoEComecaVazio() {
        let app = abrirFormulario()
        let campo = app.textFields["valor-vaga-campo"]
        trazerParaAJanela(campo, em: app, tentativas: 12)
        XCTAssertEqual(campo.value as? String, "R$ 0,00")
        XCTAssertFalse(app.sliders["valor-vaga-campo"].exists, "sem a barra")
        XCTAssertFalse(app.buttons["preset-valor-140"].exists, "sem os botões de valor pronto")
        capturar("valor-vazio", em: app)

        _ = digitar("4999", em: app)
        XCTAssertEqual(campo.value as? String, "R$ 49,99")
        let aviso = app.staticTexts["aviso-valor-vaga"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(aviso.label, "Valor muito baixo.")
        capturar("valor-baixo-com-teclado", em: app)

        _ = digitar("17850", em: app)
        XCTAssertEqual(campo.value as? String, "R$ 178,50")
        XCTAssertTrue(aviso.waitForNonExistence(timeout: Espera.aparecer))
        fecharTecladoPeloOk(app)

        let porHora = app.buttons["Por hora"]
        trazerParaAJanela(porHora, em: app, tentativas: 12)
        tocar(porHora)
        XCTAssertTrue(app.sliders["valor-vaga-campo"].waitForExistence(timeout: Espera.aparecer), "Por hora segue com a barra")
        XCTAssertFalse(app.textFields["valor-vaga-campo"].exists)
        tocar(app.buttons["Por turno"])
        XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(campo.value as? String, "R$ 178,50", "cada modo guarda o seu valor")
        capturar("valor-com-centavos", em: app)
    }

    func testPublicarSemValorMarcaOCampo() {
        let app = abrirFormulario()
        let responsavel = app.textFields["responsavel-local-campo"]
        trazerParaAJanela(responsavel, em: app, tentativas: 12)
        substituirTexto(responsavel, por: "Marina")
        fecharTeclado(app)

        tocar(app.buttons["publicar-vaga-botao"])

        XCTAssertFalse(app.buttons["celebracao-concluir"].waitForExistence(timeout: 3), "sem valor a vaga não é publicada")
        tocar(app.alerts.buttons["OK"])
        let erro = app.staticTexts["erro-valor-vaga"]
        XCTAssertTrue(erro.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(erro.label, "Informe um valor maior que zero.")
        XCTAssertTrue(app.textFields["valor-vaga-campo"].isHittable, "a tela vai até o campo")
        capturar("valor-faltando", em: app)
    }

    func testCampoDoValorEmAX5ComOTecladoAberto() {
        let app = abrirFormulario(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let campo = digitar("500000", em: app)
        XCTAssertEqual(campo.value as? String, "R$ 5000,00")
        XCTAssertAlvoMinimo(campo.frame.height)
        XCTAssertTrue(campo.isHittable, "o campo fica à vista com o teclado: \(campo.frame)")
        XCTAssertLessThanOrEqual(campo.frame.maxX, app.windows.firstMatch.frame.width)
        XCTAssertEqual(app.staticTexts["aviso-valor-vaga"].label, "Valor muito alto, confira.")
        capturar("valor-alto-ax5-com-teclado", em: app)
    }
}
