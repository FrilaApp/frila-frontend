import XCTest

/// Meus turnos e Meu turno dizem a data, e não só o dia da semana.
@MainActor
final class DataDoTurnoUITests: XCTestCase {
    private let turnoID = "22000000-0000-0000-0000-000000000001"

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func temData(_ texto: String) -> Bool { texto.range(of: #"\d{2}/\d{2}"#, options: .regularExpression) != nil }

    private func capturar(_ nome: String, _ app: XCUIApplication) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    private func conferir(ax5: Bool) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-encerrado", "-FRILA_CACHE_VAZIO_UI_TEST", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        let aba = app.tabBars.buttons["Meus turnos"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15))
        XCTAssertTrue(temData(cartao.label), "o cartão diz a data: \(cartao.label)")
        capturar("meus-turnos-data\(ax5 ? "-ax5" : "")", app)
        for _ in 0..<6 where !cartao.isHittable { app.swipeUp() }
        cartao.tap()
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: 15))
        let data = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", #"(?s).*\d{2}/\d{2}.*"#)).firstMatch
        XCTAssertTrue(data.waitForExistence(timeout: 10), "o turno aberto diz a data")
        capturar("meu-turno-data\(ax5 ? "-ax5" : "")", app)
    }

    func testTurnoDizAData() { conferir(ax5: false) }
    func testTurnoDizADataComALetraMaxima() { conferir(ax5: true) }
}
