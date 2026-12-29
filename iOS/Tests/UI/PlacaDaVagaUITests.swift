import XCTest

/// Prova automatizada da anatomia Hi-Fi da placa de vaga (fatia Profissional 1): casa acima da
/// função, caixa alta apenas visual (VoiceOver lê o nome original) e identificadores preservados.
@MainActor
final class PlacaDaVagaUITests: XCTestCase {

    // MARK: - 1. Feed: casa acima da função, rótulo original

    func testFeedMostraCasaAcimaDaFuncaoComRotuloOriginal() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success"]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))

        let cartao = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        XCTAssertTrue(cartao.waitForExistence(timeout: Espera.aparecer))

        // 1a) O botão do cartão preserva o accessibilityLabel de antes (rotuloDeAcessibilidade),
        //     que contém o nome original do estabelecimento ("Bistrô Ipê", não "BISTRÔ IPÊ").
        let rotulo = cartao.label
        XCTAssertTrue(rotulo.contains("Bistrô Ipê"), "O rótulo do cartão deve conter o nome original do estabelecimento. Rótulo: \(rotulo)")
        XCTAssertFalse(rotulo.contains("BISTRÔ IPÊ"), "O rótulo do cartão não deve conter caixa alta. Rótulo: \(rotulo)")
        XCTAssertTrue(rotulo.contains("Garçom"), "O rótulo do cartão deve conter a função. Rótulo: \(rotulo)")

        // 1b) O cartão preserva o accessibilityIdentifier com prefixo vaga-.
        XCTAssertTrue(cartao.identifier.hasPrefix("vaga-"), "O cartão mantém o identificador 'vaga-<UUID>'")

        // 1c) Ordem visual: casa (estabelecimento) acima da função.
        let todosTextos = app.staticTexts
        let casa = todosTextos.matching(NSPredicate(format: "label == %@ OR label == %@", "Bistrô Ipê", "BISTRÔ IPÊ")).firstMatch
        let funcao = todosTextos["Garçom"].firstMatch
        if casa.waitForExistence(timeout: 3) && funcao.waitForExistence(timeout: 3) {
            esperarEstabilizacaoDeFrame(casa)
            XCTAssertLessThan(casa.frame.minY, funcao.frame.minY,
                              "A casa (estabelecimento) deve estar visualmente acima da função no cartão de vaga")
        }
    }

    // MARK: - 2. Detalhe: header do estabelecimento

    /// Desde o LOG-019 (04/11/2026) o detalhe não tem mais a placa "casa / função": o nome da casa é o título do
    /// header e "Vaga de <função>, <bairro>" é o que o leitor de tela diz junto do nome. O bloco todo é um só elemento de
    /// acessibilidade ("abrir-perfil-estabelecimento"), com o nome original, sem caixa alta, e a casa antes da função.
    func testDetalheTemHeaderDoEstabelecimentoComCasaAntesDaFuncao() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001"]
        app.launch()

        let detalhe = app.descendants(matching: .any)["tela-detalhe-vaga"]
        XCTAssertTrue(detalhe.waitForExistence(timeout: Espera.aparecer))

        let header = app.descendants(matching: .any)["abrir-perfil-estabelecimento"].firstMatch
        XCTAssertTrue(header.waitForExistence(timeout: Espera.aparecer), "O header do estabelecimento deve existir no detalhe")
        let rotulo = header.label
        XCTAssertTrue(rotulo.hasPrefix("Bistrô Ipê"), "A casa vem primeiro no header, com o nome original. Rótulo: \(rotulo)")
        XCTAssertFalse(rotulo.contains("BISTRÔ IPÊ"), "O header não expõe caixa alta para acessibilidade. Rótulo: \(rotulo)")
        let casa = rotulo.range(of: "Bistrô Ipê")
        let funcao = rotulo.range(of: "Vaga de garçom", options: .caseInsensitive)
        XCTAssertNotNil(funcao, "A função vem como informação secundária do header. Rótulo: \(rotulo)")
        if let casa, let funcao {
            XCTAssertLessThan(casa.lowerBound, funcao.lowerBound, "A casa vem antes da função")
        }

        // A placa antiga some: o nome em caixa alta é só visual (o rótulo é o original), e a função é uma linha de dado
        // do cartão (com ícone), não o título (R2, T3 do desenho do Fabrício).
        XCTAssertFalse(detalhe.staticTexts["BISTRÔ IPÊ"].exists)
        XCTAssertTrue(detalhe.staticTexts["Garçom"].firstMatch.exists, "A função aparece como linha de dado do cartão")
    }

    // MARK: - 3. Vaga original na candidatura em seleção

    func testVagaOriginalNaCandidaturaMantemRotulo() {
        // 3a) Cenário vaga-em-selecao: após candidatar-se, a confirmação de envio mantém o nome
        //     original do estabelecimento no resumo da vaga.
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "vaga-em-selecao", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001"]
        app.launch()

        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: Espera.aparecer))
        candidatar.tap()

        let enviada = app.descendants(matching: .any)["candidatura-enviada"]
        XCTAssertTrue(enviada.waitForExistence(timeout: Espera.aparecer),
                      "A candidatura em seleção deve mostrar o estado 'enviada'")

        let resumo = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Bistrô Ipê")).firstMatch
        XCTAssertTrue(resumo.waitForExistence(timeout: Espera.aparecer),
                      "Após candidatar-se, o resumo deve conter o nome original do estabelecimento 'Bistrô Ipê'")
        XCTAssertFalse(resumo.label.contains("BISTRÔ IPÊ"),
                      "O resumo não deve conter o nome do estabelecimento em caixa alta")
        XCTAssertTrue(resumo.label.contains("Garçom"),
                      "O resumo deve conter a função 'Garçom'")

        // 3b) Seção 'Vaga original' (exibida quando a vaga já foi preenchida ou encerrada):
        //     comprova a anatomia Hi-Fi da placa aberta (casa acima da função com rótulo original).
        let appPreenchida = XCUIApplication()
        appPreenchida.launchArguments = ["-FRILA_SCENARIO", "vaga-preenchida", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001"]
        appPreenchida.launch()

        let candidatarPreenchida = appPreenchida.buttons["candidatar"]
        XCTAssertTrue(candidatarPreenchida.waitForExistence(timeout: Espera.aparecer))
        candidatarPreenchida.tap()

        XCTAssertTrue(appPreenchida.descendants(matching: .any)["resultado-vaga-preenchida"].waitForExistence(timeout: Espera.aparecer))

        let casaOriginal = appPreenchida.staticTexts.matching(NSPredicate(format: "label == %@", "Bistrô Ipê")).firstMatch
        XCTAssertTrue(casaOriginal.waitForExistence(timeout: Espera.aparecer),
                      "Em 'Vaga original', a casa deve aparecer com label original 'Bistrô Ipê'")
        XCTAssertFalse(appPreenchida.staticTexts["BISTRÔ IPÊ"].exists,
                      "Em 'Vaga original', o label não deve ser em caixa alta")

        let funcaoOriginal = appPreenchida.staticTexts["Garçom"].firstMatch
        XCTAssertTrue(funcaoOriginal.waitForExistence(timeout: Espera.aparecer),
                      "Em 'Vaga original', a função deve estar visível")

        esperarEstabilizacaoDeFrame(casaOriginal)
        XCTAssertLessThan(casaOriginal.frame.minY, funcaoOriginal.frame.minY,
                          "Em 'Vaga original', a casa (estabelecimento) deve estar acima da função")
    }

    // MARK: - 4. Chip de filtro ativo mantém valor

    func testChipDeFiltroAtivoMantemValor() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success"]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))

        let filtroFuncao = app.descendants(matching: .any)["filtro-funcao"]
        XCTAssertTrue(filtroFuncao.waitForExistence(timeout: Espera.aparecer))

        let valorAntes = filtroFuncao.value as? String ?? ""
        XCTAssertTrue(valorAntes.isEmpty, "Filtro inativo não deve ter accessibilityValue de 'filtro ativo'")

        tocar(filtroFuncao)

        let garcomBotao = app.buttons["Garçom"]
        let garcomMenu = app.menuItems["Garçom"]
        if garcomBotao.waitForExistence(timeout: 5) {
            garcomBotao.tap()
        } else if garcomMenu.waitForExistence(timeout: 3) {
            garcomMenu.tap()
        } else {
            let opcoes = app.buttons.matching(NSPredicate(format: "identifier == '' AND label != ''"))
            if opcoes.count > 1 {
                opcoes.element(boundBy: 1).tap()
            } else {
                XCTFail("Não foi possível selecionar uma função no menu de filtro")
                return
            }
        }

        let predicadoAtivo = NSPredicate(format: "value == %@", "filtro ativo")
        let esperaAtivo = XCTNSPredicateExpectation(predicate: predicadoAtivo, object: filtroFuncao)
        let resultado = XCTWaiter.wait(for: [esperaAtivo], timeout: Espera.aparecer)
        XCTAssertEqual(resultado, .completed,
                       "Após selecionar uma função, o filtro deve ter accessibilityValue 'filtro ativo'. Valor atual: \(filtroFuncao.value as? String ?? "nil")")
    }

    /// Quem publicou excluiu a conta. A vaga e o turno dizem isso em palavras, sem a marca do servidor e sem mapa.
    func testEnderecoRemovidoPorExclusaoDeContaDizIssoESemMapa() { enderecoRemovido(ax5: false) }
    func testEnderecoRemovidoPorExclusaoDeContaDizIssoESemMapaEmAX5() { enderecoRemovido(ax5: true) }

    private func enderecoRemovido(ax5: Bool) {
        let sufixo = ax5 ? "-ax5" : ""
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-confirmado-longe", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_DADO_REMOVIDO",
                               "-FRILA_PUSH", "vaga", "-FRILA_PUSH_ID", "40000000-0000-0000-0000-000000000001"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        let endereco = app.staticTexts["Endereço removido, por exclusão de conta"]
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: 15))
        XCTAssertTrue(endereco.waitForExistence(timeout: 10))
        aVista(endereco, em: app)
        conferirSemMarcaNemMapa(app, "removido-vaga\(sufixo)")
        for _ in 0..<12 where !textoComNome(app).exists { app.swipeUp() }
        XCTAssertTrue(textoComNome(app).exists, "quem recebe também")

        // O detalhe esconde as abas: volta à lista antes.
        app.navigationBars.buttons.firstMatch.tap()
        let aba = app.tabBars.buttons["Meus turnos"]
        XCTAssertTrue(aba.waitForExistence(timeout: 10))
        aba.tap()
        let cartao = app.buttons["meu-turno-23000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15))
        XCTAssertTrue(cartao.label.contains("Endereço removido, por exclusão de conta"), cartao.label)
        cartao.tap()
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: 15))
        let doTurno = app.staticTexts["endereco-do-turno"]
        XCTAssertTrue(doTurno.waitForExistence(timeout: 10))
        aVista(doTurno, em: app)
        XCTAssertEqual(doTurno.label, "Endereço removido, por exclusão de conta")
        XCTAssertFalse(app.buttons["botao-abrir-no-mapa"].exists || app.links["botao-abrir-no-mapa"].exists)
        XCTAssertFalse(app.staticTexts["Como chegar"].exists)
        conferirSemMarcaNemMapa(app, "removido-meu-turno\(sufixo)")
    }

    /// Arrasta a medida que falta, para cima ou para baixo, até a frase ficar inteira entre a barra de cima e a de baixo,
    /// para a foto mostrá-la. Só arrastando para cima, com a letra no máximo ela passava do ponto e não voltava.
    private func aVista(_ frase: XCUIElement, em app: XCUIApplication) {
        let janela = app.windows.firstMatch.frame
        var topo: CGFloat { app.navigationBars.firstMatch.frame.maxY }
        let base = janela.maxY - 110
        var inteira: Bool { frase.isHittable && frase.frame.minY >= topo - 1 && frase.frame.maxY <= base }
        for _ in 0..<40 where !inteira {
            let falta = (topo + base) / 2 - frase.frame.midY
            let passo = max(-160, min(160, falta + (falta < 0 ? -10 : 10)))
            let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: passo)),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        XCTAssertTrue(inteira && frase.frame.maxX <= janela.maxX, "a frase aparece inteira e cabe na largura: \(frase.frame)")
    }

    /// A moderação tira só o nome de quem recebe: a frase aparece, a marca não, e o endereço e o mapa continuam.
    private func nomeModerado(ax5: Bool) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-confirmado-longe", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_NOME_MODERADO",
                               "-FRILA_PUSH", "vaga", "-FRILA_PUSH_ID", "40000000-0000-0000-0000-000000000001"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Abrir no mapa'")).firstMatch.waitForExistence(timeout: 10), "o mapa continua")
        let nome = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Nome removido pela moderação' OR value CONTAINS 'Nome removido pela moderação'")).firstMatch
        for _ in 0..<20 where !(nome.exists && nome.isHittable && nome.frame.maxY <= app.windows.firstMatch.frame.maxY - 110) { app.swipeUp(velocity: .slow) }
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "removido-pela-moderacao\(ax5 ? "-ax5" : "")"
        captura.lifetime = .keepAlways
        add(captura)
        XCTAssertTrue(nome.exists && nome.isHittable, "a frase aparece")
        XCTAssertLessThanOrEqual(nome.frame.maxX, app.windows.firstMatch.frame.maxX, "e cabe na largura")
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '[removido' OR value CONTAINS '[removido'")).firstMatch.exists)
    }

    func testNomeRemovidoPelaModeracao() { nomeModerado(ax5: false) }
    func testNomeRemovidoPelaModeracaoEmAX5() { nomeModerado(ax5: true) }

    private func textoComNome(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Nome removido, por exclusão de conta' OR value CONTAINS 'Nome removido, por exclusão de conta'")).firstMatch
    }

    private func conferirSemMarcaNemMapa(_ app: XCUIApplication, _ nome: String) {
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '[removido'")).firstMatch.exists)
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Abrir no mapa'")).firstMatch.exists)
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }
}
