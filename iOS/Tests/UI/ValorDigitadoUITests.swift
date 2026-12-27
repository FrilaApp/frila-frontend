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
        esperarQuadroParado(campo, timeout: 3)
        // Na letra máxima o campo pode parar na janela mas atrás do rodapé preso, onde o toque não dá foco: toca só à vista.
        tocarNoVisivel(campo, em: app, acimaDe: app.buttons["publicar-vaga-botao"])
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

    /// Mais rígida que `esperarEstabilizacaoDeFrame`: o elemento tem de ficar tocável e depois parar (três quadros
    /// seguidos iguais), os dois no prazo, e a falha diz qual faltou. É a prova de que o "+" e o "-" são tocados parados.
    private func esperarQuadroParado(_ elemento: XCUIElement, timeout: TimeInterval = 3,
                                     file: StaticString = #filePath, line: UInt = #line) {
        let prazo = Date().addingTimeInterval(timeout)
        guard elemento.waitForExistence(timeout: timeout) else {
            XCTFail("o elemento que devia parar não apareceu: \(elemento)", file: file, line: line)
            return
        }
        // Consulta direta: a expectativa do XCTest só olha de tempos em tempos.
        var ficouTocavel = elemento.isHittable
        var consultas = 1
        while !ficouTocavel, consultas < 3 || Date() < prazo {
            Thread.sleep(forTimeInterval: 0.1)
            ficouTocavel = elemento.isHittable
            consultas += 1
        }
        var anterior = elemento.frame
        var iguais = 0
        var leituras = 0
        while iguais < 2, leituras < 3 || Date() < prazo {
            Thread.sleep(forTimeInterval: 0.1)
            let atual = elemento.frame
            iguais = atual == anterior ? iguais + 1 : 0
            anterior = atual
            leituras += 1
        }
        XCTAssertTrue(ficouTocavel, "o elemento não ficou tocável no prazo (quadro \(anterior))", file: file, line: line)
        XCTAssertEqual(iguais, 2, "o quadro não parou no prazo: \(anterior)", file: file, line: line)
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
        XCTAssertEqual(valorMostrado(campo), "R$ 0,00")
        XCTAssertFalse(app.sliders["valor-vaga-campo"].exists, "sem a barra")
        XCTAssertFalse(app.buttons["preset-valor-140"].exists, "sem os botões de valor pronto")
        capturar("valor-vazio", em: app)

        _ = digitar("4999", em: app)
        XCTAssertEqual(valorMostrado(campo), "R$ 49,99")
        let aviso = app.staticTexts["aviso-valor-vaga"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(aviso.label, "Valor muito baixo.")
        capturar("valor-baixo-com-teclado", em: app)
        conferirAVista(campo, em: app, "o campo")
        conferirAVista(aviso, em: app, "o aviso")

        _ = digitar("17850", em: app)
        XCTAssertEqual(valorMostrado(campo), "R$ 178,50")
        XCTAssertTrue(aviso.waitForNonExistence(timeout: Espera.aparecer))
        fecharTecladoPeloOk(app)

        XCTAssertFalse(app.buttons["Por hora"].exists, "o servidor só aceita o valor do turno")
        XCTAssertEqual(valorMostrado(campo), "R$ 178,50")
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

        tocarNasVagas(em: app, somas: ("320", "160"), rolando: false)
    }

    /// Toca no "+" e depois no "-", cada um medido com a tela parada e no ponto medido, e confere a conta e que nada
    /// foi publicado: publicar não pede confirmação. `rolando`: quando os botões não estão na tela, uma rolagem curta
    /// pela margem os traz.
    private func tocarNasVagas(em app: XCUIApplication, somas: (mais: String, menos: String), rolando: Bool) {
        let contador = app.descendants(matching: .any)["posicoes-vaga-campo"]
        let total = app.descendants(matching: .any).matching(identifier: "total-vaga-calculado").firstMatch
        for (identificador, vagas, soma) in [("posicoes-vaga-mais", "2", somas.mais), ("posicoes-vaga-menos", "1", somas.menos)] {
            let botao = app.buttons[identificador]
            let publicar = app.buttons["publicar-vaga-botao"]
            XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))
            for _ in 0..<8 where rolando && (botao.frame.maxY > publicar.frame.minY || botao.frame.minY < fimDoCabecalho(app)) {
                let sobe = botao.frame.maxY > publicar.frame.minY
                let margem = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.65))
                margem.press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 0, dy: sobe ? -90 : 90)),
                             withVelocity: .slow, thenHoldForDuration: 0.2)
            }
            // Só depois de o trazer: fora da tela ele não é tocável, e a espera falharia.
            esperarQuadroParado(botao, timeout: 3)
            let quadro = botao.frame
            XCTAssertTrue(quadro.minY >= fimDoCabecalho(app) && quadro.maxY <= publicar.frame.minY,
                          "\(identificador) à vista: \(quadro), cabeçalho \(fimDoCabecalho(app)), rodapé \(publicar.frame.minY)")
            capturar("depois-do-ok-\(identificador)", em: app)
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: quadro.midX, dy: quadro.midY)).tap()
            XCTAssertTrue(contador.label.hasPrefix(vagas), contador.label)
            XCTAssertTrue(total.label.contains(soma), total.label)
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
        esperarQuadroParado(campo, timeout: 3)
        XCTAssertTrue(campo.frame.minY >= topo && erro.frame.maxY <= rodape,
                      "o campo e o erro à vista: campo \(campo.frame), erro \(erro.frame), cabeçalho \(topo), rodapé \(rodape)")
    }

    func testCampoDoValorEmAX5ComOTecladoAberto() {
        let app = abrirFormulario(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let campo = digitar("500000", em: app)
        XCTAssertEqual(valorMostrado(campo), "R$ 5.000,00")
        XCTAssertAlvoMinimo(campo.frame.height)
        XCTAssertLessThanOrEqual(campo.frame.maxX, app.windows.firstMatch.frame.width)
        let aviso = app.staticTexts["aviso-valor-vaga"]
        XCTAssertEqual(aviso.label, "Valor muito alto, confira.")
        conferirAVista(campo, em: app, "o campo")
        conferirAVista(aviso, em: app, "o aviso")
        // Assentada a tela, os dois seguem lá: passar pelo lugar certo no meio da rolagem não serve.
        Thread.sleep(forTimeInterval: 1.5)
        esperarQuadroParado(aviso, timeout: 3)
        let fim = fimDaAreaVisivel(app)
        XCTAssertTrue(campo.frame.minY >= fimDoCabecalho(app) && aviso.frame.maxY <= fim,
                      "parados: campo \(campo.frame), aviso \(aviso.frame), cabeçalho \(fimDoCabecalho(app)), fim \(fim), barra \(app.toolbars.firstMatch.frame), teclado \(app.keyboards.firstMatch.frame)")
        print("MEDIDA ax5 parada: campo \(campo.frame) aviso \(aviso.frame) cabecalho \(fimDoCabecalho(app)) barra \(app.toolbars.firstMatch.frame) teclado \(app.keyboards.firstMatch.frame)")
        capturar("valor-alto-ax5-com-teclado", em: app)

        fecharTecladoPeloOk(app)
        let publicar = app.buttons["publicar-vaga-botao"]
        XCTAssertTrue(publicar.waitForExistence(timeout: Espera.aparecer), "o rodapé volta")
        esperarQuadroParado(campo, timeout: 3)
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
        esperarQuadroParado(aviso, timeout: 3)
        print("MEDIDA ax5 depois do ok: faltava \(antes), aviso \(aviso.frame) cabecalho \(fimDoCabecalho(app)) rodape \(publicar.frame.minY)")
        capturar("depois-do-ok-ax5-aviso", em: app)
        XCTAssertTrue(aviso.frame.minY >= fimDoCabecalho(app) && aviso.frame.maxY <= publicar.frame.minY,
                      "o aviso inteiro e parado: \(aviso.frame), cabeçalho \(fimDoCabecalho(app)), rodapé \(publicar.frame.minY)")

        tocarNasVagas(em: app, somas: ("10.000", "5.000"), rolando: true)
    }

    // MARK: - Só aparece o que o servidor aceita

    /// Sem "Por hora" e sem experiência; o nome da casa é só para leitura.
    private func conferirSoOQueVaiNoPedido(ax5: Bool) {
        let sufixo = ax5 ? "-ax5" : ""
        let app = abrirFormulario(["-FRILA_MODO_CLARO"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        let rodape = app.buttons["publicar-vaga-botao"]

        let casa = app.staticTexts["estabelecimento-vaga-campo"]
        XCTAssertTrue(casa.waitForExistence(timeout: Espera.aparecer), "o nome da casa é texto")
        XCTAssertFalse(casa.label.isEmpty)
        XCTAssertFalse(app.textFields["estabelecimento-vaga-campo"].exists, "e não se edita")
        XCTAssertTrue(app.textFields["endereco-vaga-campo"].exists, "o endereço segue editável")
        XCTAssertFalse(app.staticTexts["Experiência desejada"].exists)
        trazerAcimaDoRodape(casa, rodape: rodape, em: app)
        XCTAssertLessThanOrEqual(casa.frame.maxX, app.windows.firstMatch.frame.maxX, "o nome cabe na largura")
        capturar("so-o-que-vai-vaga\(sufixo)", em: app)

        let passoValor = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Passo 03'")).firstMatch
        tocar(passoValor)
        let campo = app.textFields["valor-vaga-campo"]
        XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer))
        trazerAcimaDoRodape(campo, rodape: rodape, em: app)
        XCTAssertFalse(app.buttons["Por hora"].exists)
        XCTAssertFalse(app.buttons["Por turno"].exists)
        capturar("so-o-que-vai-valor\(sufixo)", em: app)
    }

    func testPublicarVagaSoMostraOQueVaiNoPedido() { conferirSoOQueVaiNoPedido(ax5: false) }
    func testPublicarVagaSoMostraOQueVaiNoPedidoEmAX5() { conferirSoOQueVaiNoPedido(ax5: true) }

    /// A lista de funções acaba na última função do servidor.
    func testARoletaDeFuncaoNaoOfereceFuncaoNova() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_MODO_CLARO"]
        app.launch()
        tocar(app.buttons["publicar-vaga-entrada"], timeout: 15)
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        let funcao = app.descendants(matching: .any)["funcao-vaga-picker"]
        let roleta = app.descendants(matching: .any)["funcao-vaga-roleta"]
        for _ in 0..<3 where !roleta.exists {
            tocar(funcao)
            _ = roleta.waitForExistence(timeout: 3)
        }
        XCTAssertTrue(roleta.exists, "a roleta de função abre")
        // Girar além do fim volta para a função já escolhida, e isso recolhe a roleta: para assim que chega à última.
        var parada = ""
        for _ in 0..<5 where roleta.exists && !["Zelador", "Nova função"].contains(parada) {
            roleta.swipeUp(velocity: .fast)
            if roleta.exists { parada = roleta.value as? String ?? "" }
        }
        capturar("so-o-que-vai-roleta-fim", em: app)
        XCTAssertEqual(parada, "Zelador", "a lista acaba na última função do servidor")
    }
}
