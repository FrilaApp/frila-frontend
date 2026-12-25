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

    /// Onde a tela deixa de ser vista: o topo do teclado, ou o do rodapé quando ele sobe junto. O XCUITest dá por
    /// "tocável" o que está atrás do rodapé, então a prova é pela posição.
    private func fimDaAreaVisivel(_ app: XCUIApplication) -> CGFloat {
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer), "o teclado está aberto")
        let publicar = app.buttons["publicar-vaga-botao"]
        return publicar.exists ? min(publicar.frame.minY, teclado.frame.minY) : teclado.frame.minY
    }

    /// O pé do cabeçalho fixo inteiro: a etapa, a pergunta e o apoio, que com o teclado na letra máxima saem.
    private func fimDoCabecalho(_ app: XCUIApplication) -> CGFloat {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH 'Publicar vaga, etapa' OR label CONTAINS 'vagas disponíveis'"))
            .allElementsBoundByIndex.map(\.frame.maxY).max() ?? 0
    }

    private func conferirAVista(_ elemento: XCUIElement, em app: XCUIApplication, _ nome: String, line: UInt = #line) {
        let aVista = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            elemento.exists && elemento.frame.maxY <= self.fimDaAreaVisivel(app) && elemento.frame.minY >= self.fimDoCabecalho(app)
        }, object: elemento)
        XCTAssertEqual(XCTWaiter.wait(for: [aVista], timeout: 5), .completed,
                       "\(nome) fica à vista, entre o cabeçalho e o teclado: \(elemento.frame), cabeçalho \(fimDoCabecalho(app)), fim \(fimDaAreaVisivel(app))", line: line)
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
        conferirAVista(campo, em: app, "o campo")
        conferirAVista(aviso, em: app, "o aviso")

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

    /// Depois do "OK" o "+" e o "-" seguem à vista: quem toca logo em seguida muda as vagas, e nada é publicado. Sem a
    /// espera de rolagem dos outros testes, que esconderia a tela descendo para trás do rodapé.
    func testDepoisDoOkOsBotoesDeVagasSeguemAVistaENadaEPublicado() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST"]
        app.launch()
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        tocar(app.buttons["publicar-vaga-entrada"], timeout: 15)
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        ajustarValorPorTurno(app, para: 160)

        let contador = app.descendants(matching: .any)["posicoes-vaga-campo"]
        let total = app.descendants(matching: .any).matching(identifier: "total-vaga-calculado").firstMatch
        for (identificador, vagas, soma) in [("posicoes-vaga-mais", "2", "320"), ("posicoes-vaga-menos", "1", "160")] {
            let botao = app.buttons[identificador]
            esperarEstabilizacaoDeFrame(botao, timeout: 3)
            let rodape = app.buttons["publicar-vaga-botao"].frame.minY
            XCTAssertTrue(botao.frame.minY >= fimDoCabecalho(app) && botao.frame.maxY <= rodape,
                          "\(identificador) à vista: \(botao.frame), cabeçalho \(fimDoCabecalho(app)), rodapé \(rodape)")
            capturar("depois-do-ok-\(identificador)", em: app)
            botao.tap()
            XCTAssertTrue(contador.label.hasPrefix(vagas), contador.label)
            XCTAssertTrue(total.label.contains(soma), total.label)
            // Depois de cada toque: publicar não pede confirmação, e a folha de "Vaga publicada" demora um instante.
            XCTAssertFalse(app.buttons["celebracao-concluir"].waitForExistence(timeout: 3), "\(identificador): nada foi publicado")
            XCTAssertFalse(app.alerts.firstMatch.exists, "\(identificador): o toque não caiu em Publicar vaga")
        }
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
        capturar("valor-faltando", em: app)
        // A tela vai até o campo: ele e o erro ficam inteiros entre o cabeçalho e o rodapé, pela posição.
        let campo = app.textFields["valor-vaga-campo"]
        let topo = fimDoCabecalho(app)
        let rodape = app.buttons["publicar-vaga-botao"].frame.minY
        esperarEstabilizacaoDeFrame(campo, timeout: 3)
        XCTAssertTrue(campo.frame.minY >= topo && erro.frame.maxY <= rodape,
                      "o campo e o erro à vista: campo \(campo.frame), erro \(erro.frame), cabeçalho \(topo), rodapé \(rodape)")
    }

    func testCampoDoValorEmAX5ComOTecladoAberto() {
        let app = abrirFormulario(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let campo = digitar("500000", em: app)
        XCTAssertEqual(campo.value as? String, "R$ 5000,00")
        XCTAssertAlvoMinimo(campo.frame.height)
        XCTAssertLessThanOrEqual(campo.frame.maxX, app.windows.firstMatch.frame.width)
        let aviso = app.staticTexts["aviso-valor-vaga"]
        XCTAssertEqual(aviso.label, "Valor muito alto, confira.")
        conferirAVista(campo, em: app, "o campo")
        conferirAVista(aviso, em: app, "o aviso")
        // Assentada a tela, os dois seguem lá: passar pelo lugar certo no meio da rolagem não serve.
        Thread.sleep(forTimeInterval: 1.5)
        esperarEstabilizacaoDeFrame(aviso, timeout: 3)
        let fim = fimDaAreaVisivel(app)
        XCTAssertTrue(campo.frame.minY >= fimDoCabecalho(app) && aviso.frame.maxY <= fim,
                      "parados: campo \(campo.frame), aviso \(aviso.frame), cabeçalho \(fimDoCabecalho(app)), fim \(fim), barra \(app.toolbars.firstMatch.frame), teclado \(app.keyboards.firstMatch.frame)")
        print("MEDIDA ax5 parada: campo \(campo.frame) aviso \(aviso.frame) cabecalho \(fimDoCabecalho(app)) barra \(app.toolbars.firstMatch.frame) teclado \(app.keyboards.firstMatch.frame)")
        capturar("valor-alto-ax5-com-teclado", em: app)

        fecharTecladoPeloOk(app)
        let publicar = app.buttons["publicar-vaga-botao"]
        XCTAssertTrue(publicar.waitForExistence(timeout: Espera.aparecer), "o rodapé volta")
        esperarEstabilizacaoDeFrame(campo, timeout: 3)
        XCTAssertTrue(campo.frame.minY >= fimDoCabecalho(app) && campo.frame.maxY <= publicar.frame.minY,
                      "depois do OK o valor segue à vista: \(campo.frame), cabeçalho \(fimDoCabecalho(app)), rodapé \(publicar.frame.minY)")
        capturar("depois-do-ok-ax5", em: app)

        // No telefone pequeno o cabeçalho e o rodapé voltam e o aviso fica em parte por baixo: uma rolagem curta, pela
        // margem, o traz inteiro, e ele fica.
        let antes = aviso.frame.maxY - publicar.frame.minY
        if antes > 0 {
            let margem = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.7))
            margem.press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 0, dy: -(antes + 24))),
                         withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        Thread.sleep(forTimeInterval: 1.5)
        esperarEstabilizacaoDeFrame(aviso, timeout: 3)
        print("MEDIDA ax5 depois do ok: faltava \(antes), aviso \(aviso.frame) cabecalho \(fimDoCabecalho(app)) rodape \(publicar.frame.minY)")
        capturar("depois-do-ok-ax5-aviso", em: app)
        XCTAssertTrue(aviso.frame.minY >= fimDoCabecalho(app) && aviso.frame.maxY <= publicar.frame.minY,
                      "o aviso inteiro e parado: \(aviso.frame), cabeçalho \(fimDoCabecalho(app)), rodapé \(publicar.frame.minY)")
    }
}
