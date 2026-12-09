import XCTest

@MainActor
final class CampoEmailDigitacaoUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testDigitacaoRapidaSemPerdaDeCaracteresEAutocompleteDeDominio() {
        let app = AjudanteDeLancamentoUITests.abrir(
            argumentos: ["-FRILA_ENTRADA", "-FRILA_SCENARIO", "primeiro-acesso", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        )
        abrirCriarContaPelaEntrada(app)

        let campoEmail = app.textFields["entrada-email"]
        XCTAssertTrue(campoEmail.waitForExistence(timeout: Espera.aparecer))
        campoEmail.garantirFocoDoTeclado()

        let esperado = "teste.sintetico@exemplo.test"
        for rodada in 1...10 {
            campoEmail.typeText(esperado)
            let resultado = (campoEmail.value as? String) ?? ""
            XCTAssertEqual(
                resultado,
                esperado,
                "Rodada \(rodada): nenhum caractere deve ser perdido durante a digitação rápida"
            )
            campoEmail.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: esperado.count))
        }

        // Valida que a atualização programática de domínio (via Return) segue funcionando.
        campoEmail.typeText("joao@g\n")
        let completou = NSPredicate(format: "value == %@", "joao@gmail.com")
        expectation(for: completou, evaluatedWith: campoEmail)
        waitForExpectations(timeout: Espera.aparecer)
    }
}
