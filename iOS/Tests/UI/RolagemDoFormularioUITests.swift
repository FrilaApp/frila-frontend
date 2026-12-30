import XCTest

/// Em Publicar vaga, a tela mostra sozinha o campo em foco. Quem arrasta para ler outra coisa não é puxado de volta.
@MainActor
final class RolagemDoFormularioUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testArrasteComEmbaloNaoEDesfeitoEDigitarMostraOCampo() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_CADASTRO_UI_TEST"]
        app.launch()
        tocar(app.buttons["publicar-vaga-entrada"], timeout: 15)
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        let passo = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Passo 02'")).firstMatch
        if passo.waitForExistence(timeout: 5) { passo.tap() }
        let campo = app.textFields["endereco-vaga-campo"]
        trazerParaAJanela(campo, em: app, tentativas: 12)
        // Toque só com a tela parada: com a rolagem andando, ele só a freia.
        Thread.sleep(forTimeInterval: 1)
        tocarNoVisivel(campo, em: app, acimaDe: app.buttons["publicar-vaga-botao"])
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5))
        Thread.sleep(forTimeInterval: 1.5)
        let inicio = campo.frame.minY

        // Pela margem, rápido e sem segurar: é o embalo que o ajuste desfazia.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.55))
            .press(forDuration: 0.02, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.30)),
                   withVelocity: .fast, thenHoldForDuration: 0)
        Thread.sleep(forTimeInterval: 2)
        let solto = campo.frame.minY
        XCTAssertLessThan(solto, inicio - 250, "o arraste vale: a tela não volta para o campo")

        campo.typeText("Q")
        Thread.sleep(forTimeInterval: 2)
        // O cabeçalho do formulário acaba antes de 150 pt nos dois aparelhos da prova.
        XCTAssertGreaterThan(campo.frame.minY, max(solto, 150), "quem volta a digitar vê o campo")
        XCTAssertLessThan(campo.frame.maxY, app.keyboards.firstMatch.frame.minY, "e ele fica acima do teclado")
    }

    /// O arraste inverso, no campo de várias linhas: para baixo, até o campo ficar atrás do teclado.
    func testArrasteParaBaixoNoCampoDeVariasLinhasNaoEDesfeito() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_CADASTRO_UI_TEST"]
        app.launch()
        tocar(app.buttons["publicar-vaga-entrada"], timeout: 15)
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        let passo = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Passo 03'")).firstMatch
        if passo.waitForExistence(timeout: 5) { passo.tap() }
        let publicar = app.buttons["publicar-vaga-botao"]
        let maisOpcoes = app.buttons["mais-opcoes-botao"]
        trazerParaAJanela(maisOpcoes, em: app, tentativas: 12)
        Thread.sleep(forTimeInterval: 1)
        tocarNoVisivel(maisOpcoes, em: app, acimaDe: publicar)
        let campo = app.descendants(matching: .any)["observacoes-vaga-campo"].firstMatch
        trazerParaAJanela(campo, em: app, tentativas: 12)
        Thread.sleep(forTimeInterval: 1)
        tocarNoVisivel(campo, em: app, acimaDe: publicar)
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5))
        campo.typeText("Levar")
        Thread.sleep(forTimeInterval: 1.5)
        let inicio = campo.frame.minY
        let teclado = app.keyboards.firstMatch.frame.minY

        app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.34))
            .press(forDuration: 0.02, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.56)),
                   withVelocity: .fast, thenHoldForDuration: 0)
        Thread.sleep(forTimeInterval: 2)
        XCTAssertTrue(app.keyboards.firstMatch.exists, "o arraste não fechou o teclado")
        XCTAssertGreaterThan(campo.frame.maxY, teclado, "o campo fica atrás do teclado, onde a pessoa o deixou")
        XCTAssertGreaterThan(campo.frame.minY, inicio + 80)

        campo.typeText(" luva")
        Thread.sleep(forTimeInterval: 2)
        XCTAssertLessThan(campo.frame.maxY, app.keyboards.firstMatch.frame.minY, "quem volta a digitar vê o campo")
        XCTAssertGreaterThan(campo.frame.minY, 150)
    }
}
