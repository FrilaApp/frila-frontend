import XCTest

/// Quem publica vê, antes de escrever nas Observações, que todo profissional que abrir a vaga lê o texto. Texto do jurídico.
@MainActor
final class AvisoNasObservacoesUITests: XCTestCase {
    private static let texto = "Não escreva endereço, nome ou telefone aqui. Todo profissional que abrir a vaga vê este texto."

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ argumentos: [String], ax5: Bool) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos + ["-FRILA_MODO_CLARO", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        return app
    }

    /// Arrasta pela margem: o centro pode cair numa roda de data ou de valor.
    private func rolar(_ app: XCUIApplication) {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.985, dy: 0.65))
            .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.985, dy: 0.35)))
    }

    private func conferir(aviso id: String, campo idDoCampo: String, nome: String, em app: XCUIApplication) {
        let campo = app.descendants(matching: .any)[idDoCampo].firstMatch
        let aviso = app.staticTexts[id]
        for _ in 0..<25 where !(campo.exists && campo.isHittable) { rolar(app) }
        XCTAssertTrue(campo.exists && campo.isHittable, "o campo de observações fica ao alcance")
        XCTAssertTrue(aviso.exists, "o aviso está junto do campo")
        XCTAssertEqual(aviso.label, Self.texto)
        XCTAssertLessThanOrEqual(aviso.frame.maxY, campo.frame.minY, "o aviso vem antes do campo")
        XCTAssertLessThan(campo.frame.minY - aviso.frame.maxY, 40, "e colado nele")
        XCTAssertFalse(app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Diga como chegar'")).firstMatch.exists,
                       "o apoio antigo pedia pista do endereço")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    private func vagaAvulsa(ax5: Bool) {
        let app = abrir(["-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO", "-FRILA_CADASTRO_UI_TEST"], ax5: ax5)
        let continuar = app.buttons["continuar-cadastro"]
        XCTAssertTrue(continuar.waitForExistence(timeout: 15))
        for _ in 0..<8 where !continuar.isHittable { app.swipeUp(velocity: .fast) }
        continuar.tap()
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 15))
        let passoValor = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Passo 03'")).firstMatch
        if passoValor.waitForExistence(timeout: 5) { passoValor.tap() }
        let maisOpcoes = app.buttons["mais-opcoes-botao"]
        for _ in 0..<25 where !(maisOpcoes.exists && maisOpcoes.isHittable) { rolar(app) }
        maisOpcoes.tap()
        conferir(aviso: "aviso-observacoes-vaga", campo: "observacoes-vaga-campo", nome: "observacoes-vaga\(ax5 ? "-ax5" : "")", em: app)
    }

    func testVagaAvulsaAvisaAntesDoCampo() { vagaAvulsa(ax5: false) }
    func testVagaAvulsaAvisaAntesDoCampoEmAX5() { vagaAvulsa(ax5: true) }

    func testEscalaAvisaAntesDoCampo() { escala(ax5: false) }
    func testEscalaAvisaAntesDoCampoEmAX5() { escala(ax5: true) }

    private func escala(ax5: Bool) {
        let app = abrir(["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST"], ax5: ax5)
        let entrada = app.buttons["publicar-escala-entrada"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 15))
        entrada.tap()
        XCTAssertTrue(app.descendants(matching: .any)["escala-nome"].firstMatch.waitForExistence(timeout: 15))
        conferir(aviso: "escala-aviso-observacoes-0", campo: "escala-observacoes-0", nome: "observacoes-escala\(ax5 ? "-ax5" : "")", em: app)
    }

    func testMeuTurnoMostraAsObservacoesForaDoComoChegar() { meuTurno(ax5: false) }
    func testMeuTurnoMostraAsObservacoesForaDoComoChegarEmAX5() { meuTurno(ax5: true) }

    /// No turno, o texto da casa tem bloco e título próprios: ele não é o caminho até o endereço.
    private func meuTurno(ax5: Bool) {
        let app = abrir(["-FRILA_SCENARIO", "turno-confirmado-perto", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_COM_OBSERVACOES"], ax5: ax5)
        let aba = app.tabBars.buttons["Meus turnos"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        let turno = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch
        XCTAssertTrue(turno.waitForExistence(timeout: 10))
        turno.tap()
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        let observacoes = app.staticTexts["observacoes-do-turno"]
        XCTAssertTrue(observacoes.waitForExistence(timeout: 10), "o texto da casa aparece")
        for _ in 0..<25 where !(observacoes.isHittable && observacoes.frame.maxY <= app.windows.firstMatch.frame.maxY - 60) { rolar(app) }
        let comoChegar = app.descendants(matching: .any)["como-chegar-do-turno"].firstMatch
        XCTAssertTrue(app.staticTexts["Observações"].exists, "com o título Observações")
        XCTAssertGreaterThanOrEqual(observacoes.frame.minY, comoChegar.frame.maxY, "fora do bloco Como chegar")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "observacoes-meu-turno\(ax5 ? "-ax5" : "")"
        captura.lifetime = .keepAlways
        add(captura)
    }
}
