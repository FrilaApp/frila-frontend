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

    func testToqueNaBordaDeCampoFrilaMoveFocoNoPrimeiroToque() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_CADASTRO_UI_TEST"
        ]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        email.digitarEEsperar("borda@frila.app")
        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)
        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        codigo.tap()
        codigo.typeText("123456")
        if app.buttons["codigo-entrar"].waitForExistence(timeout: 2) {
            app.buttons["codigo-entrar"].tap()
        }
        definirSenhaObrigatoria(app)

        let perfil = app.buttons["cadastro-perfil-contratante"]
        XCTAssertTrue(perfil.waitForExistence(timeout: 10))
        perfil.tap()

        let nascimento = app.textFields["cadastro-nascimento"]
        XCTAssertTrue(nascimento.waitForExistence(timeout: 10))
        nascimento.tap()
        XCTAssertTrue(esperarFocoDoTeclado(nascimento, timeout: 3), "Data de nascimento deve receber foco")

        let nome = app.textFields["cadastro-nome"]
        XCTAssertTrue(nome.waitForExistence(timeout: 10))
        // 1 único toque na borda superior-direita da caixa de Nome (CampoFrila)
        nome.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.1)).tap()
        XCTAssertTrue(esperarFocoDoTeclado(nome, timeout: 3), "1º toque na borda de Nome deve mover o foco vindo de Data de nascimento")
        nome.typeText("Ana")
        XCTAssertEqual(nome.value as? String, "Ana")
    }

    func testToqueEmLinkDeTextoComCampoFocadoAbreNoPrimeiroToque() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_CADASTRO_UI_TEST"
        ]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()

        // 1. TelaEntrada: focar e-mail e tocar 1 vez em "Termos de Uso"
        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        XCTAssertTrue(esperarFocoDoTeclado(email, timeout: 3))

        let linkEntrada = app.links["Termos de Uso"].firstMatch
        XCTAssertTrue(linkEntrada.waitForExistence(timeout: 5))
        linkEntrada.tap()
        let safari = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        XCTAssertTrue(safari.wait(for: .runningForeground, timeout: 10), "1º toque em Termos de Uso na TelaEntrada com e-mail focado deve abrir o Safari")
        app.activate()
        let urlAbertaEntrada = app.descendants(matching: .any)["ultima-url-aberta"]
        XCTAssertTrue(urlAbertaEntrada.waitForExistence(timeout: 5))
        XCTAssertEqual(urlAbertaEntrada.value as? String, "https://frilabr.com/termos", "TelaEntrada deve abrir exatamente /termos sem depender da rede")

        // Reinicia o app para validar TelaCadastro com Nome focado sem herdar foco de retorno do Safari
        app.terminate()
        app.launch()
        abrirCriarContaPelaEntrada(app)
        let emailCadastro = app.textFields["entrada-email"]
        XCTAssertTrue(emailCadastro.waitForExistence(timeout: 10))
        emailCadastro.tap()
        emailCadastro.digitarEEsperar("link@frila.app")
        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)
        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        codigo.tap()
        codigo.typeText("123456")
        if app.buttons["codigo-entrar"].waitForExistence(timeout: 2) {
            app.buttons["codigo-entrar"].tap()
        }
        definirSenhaObrigatoria(app)

        let perfil = app.buttons["cadastro-perfil-contratante"]
        XCTAssertTrue(perfil.waitForExistence(timeout: 10))
        perfil.tap()

        // Posiciona o aceite na metade superior (acima de onde o teclado abrirá) ANTES de focar Nome para não haver rolagem após o foco.
        let termosCheckbox = app.buttons["cadastro-termos"]
        let continuar = app.buttons["cadastro-continuar"]
        XCTAssertTrue(termosCheckbox.waitForExistence(timeout: 5))
        trazerAcimaDoRodape(termosCheckbox, rodape: continuar, em: app)
        let alturaJanela = max(app.windows.firstMatch.frame.height, 1)
        for _ in 0..<4 where termosCheckbox.frame.maxY > alturaJanela * 0.48 {
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
            de.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30)))
        }
        XCTAssertEqual(termosCheckbox.value as? String, "Não selecionado")

        let nome = app.textFields["cadastro-nome"]
        XCTAssertTrue(nome.waitForExistence(timeout: 10))
        nome.tap()
        // Após remover cadastro-telefone, TelaCadastro cabe em 852 pt e só rola para cima de onde abre o teclado depois do foco.
        let teclado = app.keyboards.firstMatch
        for _ in 0..<4 where teclado.exists && termosCheckbox.frame.maxY > teclado.frame.minY - 8 {
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35))
            de.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.18)))
        }
        XCTAssertTrue(esperarFocoDoTeclado(nome, timeout: 3), "Nome deve estar focado imediatamente antes do toque no link")

        // O Text ao lado do checkbox tem .accessibilityHidden(true); toca diretamente sobre "Termos de uso".
        let linkTermos = termosCheckbox.coordinate(withNormalizedOffset: CGVector(dx: 4.3, dy: 0.35))
        linkTermos.tap()
        XCTAssertTrue(safari.wait(for: .runningForeground, timeout: 10), "1º toque em Termos de uso na TelaCadastro com Nome focado deve abrir o Safari")

        app.activate()
        let urlAbertaCadastro = app.descendants(matching: .any)["ultima-url-aberta"]
        XCTAssertTrue(urlAbertaCadastro.waitForExistence(timeout: 5))
        XCTAssertEqual(urlAbertaCadastro.value as? String, "https://frilabr.com/termos", "TelaCadastro deve abrir exatamente /termos")
        XCTAssertTrue(termosCheckbox.waitForExistence(timeout: 5))
        XCTAssertEqual(termosCheckbox.value as? String, "Não selecionado", "Tocar no link Termos de uso não deve marcar o aceite")

        // Posiciona antes, refoca Nome e garante o aceite acima do teclado antes de testar "Política de privacidade".
        trazerAcimaDoRodape(termosCheckbox, rodape: continuar, em: app)
        XCTAssertTrue(nome.waitForExistence(timeout: 5))
        nome.tap()
        for _ in 0..<4 where teclado.exists && termosCheckbox.frame.maxY > teclado.frame.minY - 8 {
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35))
            de.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.18)))
        }
        XCTAssertTrue(esperarFocoDoTeclado(nome, timeout: 3), "Nome deve estar focado imediatamente antes do toque em Política de privacidade")

        let linkPolitica = termosCheckbox.coordinate(withNormalizedOffset: CGVector(dx: 2.2, dy: 0.78))
        linkPolitica.tap()
        XCTAssertTrue(safari.wait(for: .runningForeground, timeout: 10), "1º toque em Política de privacidade na TelaCadastro com Nome focado deve abrir o Safari")

        app.activate()
        XCTAssertTrue(urlAbertaCadastro.waitForExistence(timeout: 5))
        XCTAssertEqual(urlAbertaCadastro.value as? String, "https://frilabr.com/privacidade", "TelaCadastro deve abrir exatamente /privacidade")
        XCTAssertTrue(termosCheckbox.waitForExistence(timeout: 5))
        XCTAssertEqual(termosCheckbox.value as? String, "Não selecionado", "Tocar no link Política de privacidade não deve marcar o aceite")

        // Linha selecionável (perfil) também deve agir no 1º toque com campo focado e fechar o teclado
        trazerAcimaDoRodape(perfil, rodape: continuar, em: app)
        let perfilProfissional = app.buttons["cadastro-perfil-profissional"]
        XCTAssertTrue(perfilProfissional.waitForExistence(timeout: 5))
        XCTAssertTrue(perfil.isSelected || (perfil.value as? String)?.contains("Selecionado") == true, "Contratante deve estar selecionado antes do toque")
        XCTAssertFalse(perfilProfissional.isSelected || (perfilProfissional.value as? String)?.contains("Selecionado") == true, "Profissional não deve estar selecionado antes do toque")
        nome.tap()
        XCTAssertTrue(esperarFocoDoTeclado(nome, timeout: 3))
        perfilProfissional.tap()
        XCTAssertTrue(perfilProfissional.isSelected || (perfilProfissional.value as? String)?.contains("Selecionado") == true, "1º toque em linha selecionável com teclado ativo deve selecionar Profissional")
        XCTAssertFalse(perfil.isSelected || (perfil.value as? String)?.contains("Selecionado") == true, "Contratante deve deixar de ficar selecionado")
        let fechouAposLinha = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "hasKeyboardFocus == false"),
            object: nome
        )
        XCTAssertEqual(XCTWaiter.wait(for: [fechouAposLinha], timeout: 3), .completed, "Toque na linha selecionável também deve fechar o foco do campo")
    }

    func testToqueEmAreaVaziaDentroDeScrollViewFechaTeclado() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_ENTRADA",
            "-FRILA_SCENARIO", "primeiro-acesso",
            "-FRILA_CADASTRO_UI_TEST"
        ]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()

        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        email.tap()
        email.digitarEEsperar("vazio@frila.app")
        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)
        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        codigo.tap()
        codigo.typeText("123456")
        if app.buttons["codigo-entrar"].waitForExistence(timeout: 2) {
            app.buttons["codigo-entrar"].tap()
        }
        definirSenhaObrigatoria(app)

        let perfil = app.buttons["cadastro-perfil-contratante"]
        XCTAssertTrue(perfil.waitForExistence(timeout: 10))
        perfil.tap()

        let nome = app.textFields["cadastro-nome"]
        XCTAssertTrue(nome.waitForExistence(timeout: 10))
        nome.tap()
        XCTAssertTrue(esperarFocoDoTeclado(nome, timeout: 3))

        // Toca em área vazia (título estático acima dos campos dentro do ScrollView)
        let titulo = app.staticTexts["Como você quer usar o Frila?"]
        XCTAssertTrue(titulo.waitForExistence(timeout: 5))
        titulo.tap()

        let perdeuFoco = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "hasKeyboardFocus == false"),
            object: nome
        )
        XCTAssertEqual(XCTWaiter.wait(for: [perdeuFoco], timeout: 3), .completed, "Toque em área vazia dentro de ScrollView deve fechar o foco do campo")
    }
}
