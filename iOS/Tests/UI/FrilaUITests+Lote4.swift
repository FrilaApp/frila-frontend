import XCTest

/// Testes de interface e capturas do Lote 4 (#B-L4).
/// Cobre as telas reais do app:
/// - T4b (FolhaDeCancelamento)
/// - T4c (FolhaSuporteTurno) e estado enviado
/// - T6b (TelaCodigo)
/// - T3c (CandidaturaEmSelecao)
@MainActor
final class FrilaUITestsLote4: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func capturar(_ nome: String) {
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))
        let captura = XCUIScreen.main.screenshot()
        let anexo = XCTAttachment(screenshot: captura)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
        let pasta = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_DIR"] ?? ProcessInfo.processInfo.environment["TEST_RUNNER_FRILA_CAPTURAS_DIR"] ?? ProcessInfo.processInfo.environment["FRILA_CAPTURAS"]
        if let pasta, !pasta.isEmpty {
            try? FileManager.default.createDirectory(atPath: pasta, withIntermediateDirectories: true)
            try? captura.pngRepresentation.write(to: URL(fileURLWithPath: "\(pasta)/\(nome).png"))
        }
    }

    // MARK: - T6b · TelaCodigo

    func testT6bCodigoReal() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        email.digitarEEsperar("ju.ramos@email.com")

        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)

        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        capturar("T6b-padrao")
    }

    func testT6bColarNativoPorToqueLongo() {
        UIPasteboard.general.string = "Seu código: 123 456"

        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        email.digitarEEsperar("ju.ramos@email.com")

        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)

        let codigo = app.textFields["codigo-campo"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(codigo.frame.height, 44, "Campo deve cobrir alvo mínimo (>= 44 pt)")
        XCTAssertFalse(app.buttons["Colar código"].exists, "Botão grande Colar deve ter sido removido")

        codigo.tap()
        codigo.press(forDuration: 1.2)

        let colarMenu = app.menuItems["Colar"].firstMatch
        let pasteMenu = app.menuItems["Paste"].firstMatch
        let colarBotao = app.buttons["Colar"].firstMatch
        let pasteBotao = app.buttons["Paste"].firstMatch

        let encontrouMenu = colarMenu.waitForExistence(timeout: 5)
            || pasteMenu.waitForExistence(timeout: 1)
            || colarBotao.waitForExistence(timeout: 1)
            || pasteBotao.waitForExistence(timeout: 1)
        XCTAssertTrue(encontrouMenu, "Menu nativo Colar/Paste não apareceu ao segurar nas caixas do código")

        if colarMenu.exists {
            colarMenu.tap()
        } else if pasteMenu.exists {
            pasteMenu.tap()
        } else if colarBotao.exists {
            colarBotao.tap()
        } else {
            pasteBotao.tap()
        }

        let preenchido = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", "1, 2, 3, 4, 5, 6"),
            object: codigo
        )
        XCTAssertEqual(XCTWaiter.wait(for: [preenchido], timeout: 3), .completed, "Colar nativo deve preencher os 6 dígitos")
        XCTAssertEqual(codigo.value as? String, "1, 2, 3, 4, 5, 6")
        XCTAssertTrue(app.buttons["Entrar"].exists, "Colar não deve enviar o código automaticamente")
    }

    func testT6bCursorPermaneceNoFimAoTocarNaPrimeiraCaixaEBordas() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        email.digitarEEsperar("ju.ramos@email.com")

        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)

        let codigo = app.textFields["codigo-campo"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(codigo.frame.height, 44)

        // Toca perto da borda superior e digita 1234
        codigo.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap()
        codigo.garantirFocoDoTeclado()
        codigo.typeText("1234")

        // Toca na caixa 1 (esquerda, borda inferior) e digita 56: cursor deve continuar no fim -> 123456 (não 561234)
        codigo.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.85)).tap()
        codigo.typeText("56")

        let preenchido = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", "1, 2, 3, 4, 5, 6"),
            object: codigo
        )
        XCTAssertEqual(XCTWaiter.wait(for: [preenchido], timeout: 3), .completed, "Cursor deve permanecer no fim ao tocar na caixa 1")
    }

    func testT6bCodigoRealAX5() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        app.swipeUp()
        email.tap()
        email.digitarEEsperar("ju.ramos@email.com")

        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)

        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        capturar("T6b-ax5")
    }

    // MARK: - T4b · FolhaDeCancelamento

    func testT4bCancelamentoReal() {
        let app = XCUIApplication()
        let turnoID = "23000000-0000-0000-0000-000000000001"
        app.launchArguments = [
            "-FRILA_SCENARIO", "turno-confirmado-longe",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))
        app.tabBars.buttons["Meus turnos"].tap()

        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()

        let cancelar = app.buttons["cancelar-turno"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer))
        app.swipeUp()
        for _ in 0..<4 where !cancelar.isHittable {
            app.swipeUp()
        }
        cancelar.tap()

        let folha = app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch
        XCTAssertTrue(folha.waitForExistence(timeout: Espera.aparecer))
        capturar("T4b-padrao")
    }

    func testT4bCancelamentoRealAX5() {
        let app = XCUIApplication()
        let turnoID = "23000000-0000-0000-0000-000000000001"
        app.launchArguments = [
            "-FRILA_SCENARIO", "turno-confirmado-longe",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))
        app.tabBars.buttons["Meus turnos"].tap()

        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()

        let cancelar = app.buttons["cancelar-turno"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer))
        app.swipeUp()
        for _ in 0..<4 where !cancelar.isHittable {
            app.swipeUp()
        }
        cancelar.tap()

        let folha = app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch
        XCTAssertTrue(folha.waitForExistence(timeout: Espera.aparecer))
        capturar("T4b-ax5")
    }

    // MARK: - T4c · FolhaSuporteTurno

    func testT4cSuporteReal() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ABRIR_SUPORTE_TURNO",
            "-FRILA_SCENARIO", "success",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        let folha = app.descendants(matching: .any)["folha-suporte-turno"]
        XCTAssertTrue(folha.waitForExistence(timeout: 10))
        capturar("T4c-padrao")
    }

    func testT4cSuporteRealAX5() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ABRIR_SUPORTE_TURNO",
            "-FRILA_SCENARIO", "success",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()

        let folha = app.descendants(matching: .any)["folha-suporte-turno"]
        XCTAssertTrue(folha.waitForExistence(timeout: 10))
        capturar("T4c-ax5")
    }

    func testT4cSuporteMensagemEnviada() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ABRIR_SUPORTE_TURNO",
            "-FRILA_SCENARIO", "success",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        let folha = app.descendants(matching: .any)["folha-suporte-turno"]
        XCTAssertTrue(folha.waitForExistence(timeout: 10))

        let campoRelato = app.descendants(matching: .any)["campo-relato-suporte"]
        if campoRelato.waitForExistence(timeout: 5) {
            campoRelato.tap()
            campoRelato.typeText("Trabalhei o turno todo, mas a presenca nao foi marcada.")
            if app.buttons["recolher-teclado"].exists {
                app.buttons["recolher-teclado"].tap()
            }
        }

        let botaoEnviar = app.descendants(matching: .any)["botao-enviar-email-suporte"]
        if botaoEnviar.waitForExistence(timeout: 5) {
            app.swipeUp()
            if botaoEnviar.isHittable {
                botaoEnviar.tap()
            }
        }

        capturar("T4c-mensagem-enviada")
    }

    // MARK: - T3c · CandidaturaEmSelecao

    func testT3cCandidaturaPendenteReal() {
        let app = XCUIApplication()
        let candidaturaID = "6F1C2A4E-2B7D-4C5E-9A1F-3D2E1C0B9A88"
        app.launchArguments = [
            "-FRILA_SCENARIO", "candidatura-pendente",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES"
        ]
        app.launch()

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()

        let pendente = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(pendente.waitForExistence(timeout: 10))
        pendente.tap()

        let enviada = app.descendants(matching: .any)["candidatura-enviada"]
        XCTAssertTrue(enviada.waitForExistence(timeout: 10))
        capturar("T3c-padrao")
    }

    func testT3cCandidaturaPendenteRealAX5() {
        let app = XCUIApplication()
        let candidaturaID = "6F1C2A4E-2B7D-4C5E-9A1F-3D2E1C0B9A88"
        app.launchArguments = [
            "-FRILA_SCENARIO", "candidatura-pendente",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-FRILA_MODO_CLARO",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR",
            "-FRILA_SEM_ANIMACOES",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()

        let pendente = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(pendente.waitForExistence(timeout: 10))
        pendente.tap()

        let enviada = app.descendants(matching: .any)["candidatura-enviada"]
        XCTAssertTrue(enviada.waitForExistence(timeout: 10))
        capturar("T3c-ax5")
    }
}
