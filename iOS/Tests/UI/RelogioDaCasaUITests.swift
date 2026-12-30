import XCTest

/// Na casa, o que depende da hora muda com a tela aberta, sem toque.
@MainActor
final class RelogioDaCasaUITests: XCTestCase {
    private let turnoID = "82000000-0000-0000-0000-000000000001"
    private let posicaoID = "82000000-0000-0000-0000-000000000002"
    private let vagaID = "40000000-0000-0000-0000-000000000001"

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ argumentos: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos + ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
        return app
    }

    func testCancelarPosicaoSomeQuandoOTurnoTermina() {
        // A vaga de exemplo dura 4 h: começando há 4 h menos 45 s, termina daqui a 45 s.
        let app = abrir(["-FRILA_SCENARIO", "checkin-manual-pendente", "-FRILA_VAGA_COMECA_EM", "-14355"])
        tocar(app.buttons["vaga-contratante-\(vagaID)"], timeout: 15)
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        let cancelar = app.buttons["cancelar-posicao-\(posicaoID)"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer), "antes do fim há o que cancelar")

        XCTAssertTrue(cancelar.waitForNonExistence(timeout: 90), "no fim do turno o botão sai sozinho")
    }

    func testCancelarVagaSomeQuandoAVagaComeca() {
        let app = abrir(["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_VAGA_COMECA_EM", "45"])
        tocar(app.buttons["vaga-contratante-\(vagaID)"], timeout: 15)
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        let cancelar = app.buttons["cancelar-vaga-\(vagaID)"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer), "antes do início há o que cancelar")

        XCTAssertTrue(cancelar.waitForNonExistence(timeout: 90), "no início da vaga o botão sai sozinho")
    }

    func testCartaoDoCodigoSaiDeForaDaJanelaSozinho() {
        let app = abrir(["-FRILA_SCENARIO", "checkin-por-codigo-casa", "-FRILA_CODIGO_ABRE_EM", "20"])
        tocar(app.buttons["acompanhar-turno-\(turnoID)"], timeout: 15)
        let fora = app.descendants(matching: .any)["codigo-da-casa-fora-da-janela"]
        XCTAssertTrue(fora.waitForExistence(timeout: Espera.aparecer), "o servidor ainda não abriu a janela")

        XCTAssertTrue(app.descendants(matching: .any)["codigo-da-casa"].waitForExistence(timeout: 60), "o código vem sozinho")
        XCTAssertFalse(fora.exists)
    }
}
