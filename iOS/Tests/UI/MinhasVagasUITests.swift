import XCTest

@MainActor
final class MinhasVagasUITests: XCTestCase {
    func testPainelVazioExplicaComoPublicarPrimeiraVaga() {
        let app = XCUIApplication()
        app.launchArguments += ["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "painel-vazio"]
        app.launch()

        let estadoVazio = app.descendants(matching: .any)["estado-vazio-minhas-vagas"]
        XCTAssertTrue(estadoVazio.waitForExistence(timeout: 10))
        // O estado vazio do sistema lê o fato e a dica como um elemento só.
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Nenhuma vaga aberta'")).firstMatch.exists)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Publique uma vaga e avisamos os profissionais da função perto do local.'")).firstMatch.exists)
    }

    func testVagaConfirmadaAbrePerfilPublicoSemContato() {
        let app = XCUIApplication()
        app.launchArguments += [
            "-FRILA_ABRIR_MINHAS_VAGAS",
            "-FRILA_SCENARIO", "painel-contratante",
        ]
        app.launch()

        XCTAssertTrue(app.staticTexts["Minhas vagas"].waitForExistence(timeout: 10))
        let vaga = app.buttons["vaga-contratante-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 10))
        XCTAssertTrue(vaga.label.contains("Ana Cunha"))
        vaga.tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: 10), "detalhe da vaga deve aparecer após o toque no cartão")

        let perfil = app.buttons["perfil-publico-82000000-0000-0000-0000-000000000002"]
        XCTAssertTrue(perfil.waitForExistence(timeout: Espera.aparecer))
        perfil.tap()
        XCTAssertTrue(app.staticTexts["Ana Cunha"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.staticTexts["7 de 7 chamariam de novo"].exists)
        XCTAssertTrue(app.staticTexts["Compareceu a 7 de 7 turnos"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: 10), "deve retornar ao detalhe da vaga")

        // Contato fora do app: a posição confirmada não oferece ver contato, ligar nem WhatsApp.
        XCTAssertTrue(app.buttons["acompanhar-turno-82000000-0000-0000-0000-000000000001"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["ver-contato-82000000-0000-0000-0000-000000000002"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["contato-liberado-82000000-0000-0000-0000-000000000001"].exists)
        XCTAssertFalse(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "+5561999990000")).firstMatch.exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS 'WhatsApp' OR label CONTAINS 'Ligar'")).firstMatch.exists)
    }

    /// D27: quem publicou excluiu a conta. A casa lê que o endereço foi removido, nunca a marca do servidor.
    func testVagaComEnderecoRemovidoDizIssoEmPalavras() { vagaComEnderecoRemovido(ax5: false) }
    func testVagaComEnderecoRemovidoDizIssoEmPalavrasEmAX5() { vagaComEnderecoRemovido(ax5: true) }

    private func vagaComEnderecoRemovido(ax5: Bool) {
        let app = XCUIApplication()
        app.launchArguments += ["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "painel-contratante", "-FRILA_DADO_REMOVIDO"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        let vaga = app.buttons["vaga-contratante-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 10))
        XCTAssertFalse(vaga.label.contains("[removido"), vaga.label)
        tocar(vaga)
        let endereco = app.staticTexts["Endereço removido, por exclusão de conta"]
        XCTAssertTrue(endereco.waitForExistence(timeout: 10))
        let janela = app.windows.firstMatch.frame
        for _ in 0..<12 where !(endereco.isHittable && endereco.frame.maxY <= janela.maxY - 40) { app.swipeUp(velocity: .slow) }
        XCTAssertLessThanOrEqual(endereco.frame.maxX, janela.maxX, "a frase cabe na largura")
        XCTAssertFalse(app.staticTexts.containing(NSPredicate(format: "label CONTAINS '[removido'")).firstMatch.exists)
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "removido-vaga-da-casa\(ax5 ? "-ax5" : "")"
        captura.lifetime = .keepAlways
        add(captura)
    }
}
