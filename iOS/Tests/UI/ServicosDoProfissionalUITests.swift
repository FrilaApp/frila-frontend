import XCTest

@MainActor
final class ServicosDoProfissionalUITests: XCTestCase {
    override func setUp() { super.setUp(); continueAfterFailure = false }

    private func abrir(_ cenario: String = "perfil-rico-habilitado", ax5: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        if ax5 { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Conta"].tap()
        tocar(app.buttons["perfil-funcoes-horarios"], app)
        // Na letra máxima o cartão é alto e a rolagem rápida do `tocar` passa dele: gastava as tentativas e o toque,
        // com a tela ainda deslizando, caía no "Salvar alterações" do perfil. Aqui o arrasto é lento e mede o rodapé.
        let editar = app.buttons["editar-servicos"]
        XCTAssertTrue(editar.waitForExistence(timeout: 10))
        tocarNoVisivel(editar, em: app, acimaDe: app.buttons["botao-salvar-perfil"])
        XCTAssertTrue(app.buttons["salvar-servicos"].waitForExistence(timeout: 15))
        return app
    }

    /// Limite de baixo da área livre: a tab bar e, na tela de perfil, a barra fixa do "Salvar alterações" do perfil; no editor
    /// de serviços, a barra fixa do "Salvar alterações" dele. O XCUITest ainda vê como tocável o que fica atrás dessas barras
    /// (elas não são elementos de acessibilidade), e o toque no centro cairia nelas.
    /// Em AX5 no iPhone 17 Pro a barra do perfil mede ~170 pt; sem contá-la, o toque no centro de "Editar serviços" caía nela
    /// e salvava o perfil em vez de abrir o editor.
    private func base(para elemento: XCUIElement, _ app: XCUIApplication) -> CGFloat {
        var limite = app.tabBars.firstMatch.frame.minY
        for (barra, folga) in [("botao-salvar-perfil", CGFloat(16)), ("salvar-servicos", CGFloat(16))] {
            let botao = app.buttons[barra]
            guard elemento.identifier != barra, botao.exists else { continue }
            // A barra ancorada tem 16 pt de folga acima do botão e ela também recebe o toque.
            let topoDaBarra = botao.frame.minY - folga
            if topoDaBarra > 0 { limite = min(limite, topoDaBarra) }
        }
        return limite
    }

    /// Traz o elemento para a área livre andando só o que falta, devagar e pela margem esquerda: o arraste rápido passava
    /// dele para um lado e para o outro em tela baixa com letra máxima, onde o cartão ocupa quase a área toda.
    private func tocar(_ elemento: XCUIElement, _ app: XCUIApplication) {
        XCTAssertTrue(elemento.waitForExistence(timeout: 10))
        for _ in 0..<30 {
            let quadro = elemento.frame
            let topo = app.navigationBars.firstMatch.frame.maxY
            let base = base(para: elemento, app)
            if elemento.isHittable, quadro.minY >= topo, quadro.maxY <= base { break }
            let falta = quadro.minY < topo ? topo - quadro.minY : -(quadro.maxY - base)
            // No mínimo 40 pt, para o gesto não virar toque; no máximo um quarto da tela, para não pular o elemento.
            let passo = max(40, min(abs(falta), app.frame.height / 4)) * (falta < 0 ? -1 : 1)
            let dedo = app.coordinate(withNormalizedOffset: CGVector(dx: 0.015, dy: 0.5))
            dedo.press(forDuration: 0.1, thenDragTo: dedo.withOffset(CGVector(dx: 0, dy: passo)),
                       withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        XCTAssertTrue(elemento.isHittable)
        elemento.tap()
    }

    func testDiariaSalvaERetornaComPrecoEEspecialidade() {
        let app = abrir()
        XCTAssertEqual(app.textFields["valor-servico"].value as? String, "180,00")
        XCTAssertEqual(app.textFields["horas-servico"].value as? String, "8")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "servicos-diaria-padrao"; captura.lifetime = .keepAlways
        add(captura)
        tocar(app.switches["Buffet"], app)
        XCTAssertEqual(app.switches["Buffet"].value as? String, "1")
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        tocar(app.buttons["editar-servicos"], app)
        XCTAssertEqual(app.textFields["valor-servico"].value as? String, "180,00")
        XCTAssertEqual(app.switches["Buffet"].value as? String, "1")
    }

    func testACombinarSalvaSemPreco() {
        let app = abrir()
        tocar(app.buttons["unidade-servico"], app)
        app.buttons["A combinar"].tap()
        XCTAssertFalse(app.textFields["valor-servico"].exists)
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
    }

    func testLimitaEspecialidadesA8SemOferecerInativasOuDeOutraFuncao() {
        let app = abrir()
        let nomes = ["Serviço à francesa", "Serviço à inglesa", "Buffet", "Eventos corporativos", "Casamentos", "Coquetéis", "Café da manhã", "Recepção"]
        for nome in nomes { tocar(app.switches[nome], app) }
        XCTAssertFalse(app.switches["Serviço volante"].isEnabled)
        XCTAssertFalse(app.switches["Especialidade desativada"].exists)
        XCTAssertFalse(app.switches["Coquetelaria"].exists)
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
    }

    func testServicosOpcionaisPermitemContinuarNasVagas() {
        let app = abrir("servicos-vazios")
        XCTAssertFalse(app.textFields["valor-servico"].exists)
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
        app.tabBars.buttons["briefcase"].tap()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
    }

    /// Pega: a linha que vem de outro aparelho em outra unidade perder os detalhes ao entrar na tela, e o salvar seguinte
    /// gravar sem eles. Cobre também o aviso e a escolha na tela.
    func testUsarOSalvoMantemOsDetalhesDaOutraUnidade() {
        let app = abrir("servicos-mudados-fora")
        XCTAssertEqual(app.textFields["horas-servico"].value as? String, "8")
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["conflito-de-edicao"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["salvar-servicos"].isEnabled, "com a escolha aberta, o salvar espera")
        tocar(app.buttons["usar-o-salvo"], app)
        conferirServicoPorHora(app)
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
        // Sair e voltar relê: é o que o salvar gravou.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        tocar(app.buttons["editar-servicos"], app)
        conferirServicoPorHora(app)
    }

    private func conferirServicoPorHora(_ app: XCUIApplication) {
        XCTAssertTrue(app.textFields["minimo-horas-servico"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.textFields["valor-servico"].value as? String, "35,00")
        XCTAssertEqual(app.textFields["valor-maximo-servico"].value as? String, "45,00", "o máximo que veio do outro aparelho")
        XCTAssertEqual(app.textFields["minimo-horas-servico"].value as? String, "4", "o mínimo de horas que veio do outro aparelho")
    }

    func testRecusaDeInclusosMantemTextoEIndicaCampo() { recusarInclusos(ax5: false) }
    func testRecusaDeInclusosEmAX5LevaAoCampo() { recusarInclusos(ax5: true) }

    private func recusarInclusos(ax5: Bool) {
        let app = abrir("servicos-inclusos-recusados", ax5: ax5)
        let campo = app.descendants(matching: .any).matching(identifier: "inclui-servico").firstMatch
        tocar(campo, app)
        campo.typeText("Texto sintetico para recusa")
        // O campo sai da vista antes de salvar: a recusa tem de levar a tela de volta a ele.
        app.swipeUp(velocity: .fast)
        app.swipeUp(velocity: .fast)
        let salvar = app.buttons["salvar-servicos"]
        tocar(salvar, app)
        let frase = app.staticTexts["erro-servico-inclui"]
        XCTAssertTrue(frase.waitForExistence(timeout: 10))
        XCTAssertFalse(app.descendants(matching: .any)["servicos-sucesso"].exists)
        XCTAssertFalse(app.staticTexts["Não foi possível concluir esta ação. Tente novamente."].exists,
                       "o rodapé não manda tentar de novo o mesmo texto")
        XCTAssertEqual(campo.value as? String, "Texto sintetico para recusa")
        let barra = app.navigationBars.firstMatch.frame.maxY
        let aVista = NSPredicate { _, _ in campo.frame.minY >= barra && campo.frame.maxY <= salvar.frame.minY }
        wait(for: [expectation(for: aVista, evaluatedWith: nil)], timeout: 8)
        XCTAssertLessThan(frase.frame.minY, salvar.frame.minY, "a frase começa à vista, junto do campo")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "servicos-recusa-\(ax5 ? "ax5" : "padrao")"; captura.lifetime = .keepAlways
        add(captura)
    }

    func testEditorEmAX5MantemSalvarAcessivel() {
        let app = abrir(ax5: true)
        tocar(app.buttons["salvar-servicos"], app)
        XCTAssertTrue(app.descendants(matching: .any)["servicos-sucesso"].waitForExistence(timeout: 10))
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "servicos-ax5"; captura.lifetime = .keepAlways
        add(captura)
    }

    func testOQueEstaIncluidoDigitadoNaoFicaSobOSalvar() {
        let app = abrir()
        let inclui = app.descendants(matching: .any).matching(identifier: "inclui-servico").firstMatch
        let salvar = app.buttons["salvar-servicos"]
        tocarNoVisivel(inclui, em: app, acimaDe: salvar)
        conferirRodapePresoAoEscrever(campo: inclui, botao: salvar, em: app) {
            app.descendants(matching: .any)["servicos-sucesso"].firstMatch.waitForExistence(timeout: Espera.aparecer)
        }
    }

    func testSobreMimDigitadoNaoFicaSobOSalvar() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "perfil-rico-habilitado", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Conta"].tap()
        let entrada = app.buttons["perfil-apresentacao-regioes"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 10))
        tocarNoVisivel(entrada, em: app, acimaDe: app.buttons["botao-salvar-perfil"])
        let sobre = app.textViews.matching(identifier: "campo-sobre-mim").firstMatch
        XCTAssertTrue(sobre.waitForExistence(timeout: Espera.aparecer))
        let salvar = app.buttons["botao-salvar-apresentacao"]
        tocarNoVisivel(sobre, em: app, acimaDe: salvar)
        conferirRodapePresoAoEscrever(campo: sobre, botao: salvar, em: app) {
            // Salvo, a tela fecha.
            salvar.waitForNonExistence(timeout: 10)
        }
    }

    /// Tocar fora fecha o teclado, como nos outros campos; e os botões continuam valendo no primeiro toque.
    func testTocarForaFechaOTecladoNaApresentacao() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "perfil-rico-habilitado", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Conta"].tap()
        let entrada = app.buttons["perfil-apresentacao-regioes"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 10))
        tocarNoVisivel(entrada, em: app, acimaDe: app.buttons["botao-salvar-perfil"])
        let salvar = app.buttons["botao-salvar-apresentacao"]
        let teclado = app.keyboards.firstMatch
        let sobre = app.textViews.matching(identifier: "campo-sobre-mim").firstMatch
        XCTAssertTrue(sobre.waitForExistence(timeout: Espera.aparecer))
        let curso = app.textFields["campo-novo-curso"]
        for campo in [sobre, curso] {
            tocarNoVisivel(campo, em: app, acimaDe: salvar)
            XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer))
            esperarQuadroQuieto(campo)
            // 12 pt acima do campo, na margem: o rótulo dele, sem nada para tocar.
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: campo.frame.midX, dy: campo.frame.minY - 12)).tap()
            XCTAssertTrue(teclado.waitForNonExistence(timeout: 5), "tocar fora de \(campo.identifier) fecha o teclado")
        }
        tocarNoVisivel(curso, em: app, acimaDe: salvar)
        curso.typeText("Curso de barista")
        let adicionar = app.buttons["botao-adicionar-curso"]
        esperarQuadroQuieto(curso)
        // Enquanto se digita, o botão fica atrás do rodapé: sobe o conteúdo pela margem, sem arrastar até o teclado.
        let margem = app.coordinate(withNormalizedOffset: .zero)
        for _ in 0..<4 where adicionar.frame.maxY > salvar.frame.minY {
            margem.withOffset(CGVector(dx: 12, dy: salvar.frame.minY - 60))
                .press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 12, dy: salvar.frame.minY - 180)),
                       withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        XCTAssertTrue(teclado.exists, "o teclado segue aberto")
        XCTAssertLessThan(adicionar.frame.maxY, salvar.frame.minY, "o botão está à vista")
        adicionar.tap()
        XCTAssertTrue(app.staticTexts["Curso de barista"].waitForExistence(timeout: 5), "um toque só adiciona o curso")
    }

    /// O ajuste de "o teclado abriu" pode chegar só na primeira tecla: num texto maior que a tela, ele levava a folha para o
    /// fim e a palavra escrita no meio saía de vista.
    func testEscreverNoMeioDoTextoNaoPulaParaOFim() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "perfil-rico-habilitado", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Conta"].tap()
        let entrada = app.buttons["perfil-apresentacao-regioes"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 10))
        tocarNoVisivel(entrada, em: app, acimaDe: app.buttons["botao-salvar-perfil"])
        let sobre = app.textViews.matching(identifier: "campo-sobre-mim").firstMatch
        XCTAssertTrue(sobre.waitForExistence(timeout: Espera.aparecer))
        let salvar = app.buttons["botao-salvar-apresentacao"]
        tocarNoVisivel(sobre, em: app, acimaDe: salvar)
        sobre.typeText(textoQueFazOCampoCrescer)
        XCTAssertTrue(fecharTecladoPeloOk(app))
        esperarQuadroQuieto(sobre)
        // Reabre tocando no alto do que se vê do campo, longe do fim do texto.
        app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: sobre.frame.midX, dy: max(sobre.frame.minY, app.navigationBars.firstMatch.frame.maxY) + 30))
            .tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: Espera.aparecer))
        esperarQuadroQuieto(sobre)
        app.typeText("NOVO ")
        esperarQuadroQuieto(sobre)
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "sobre-mim-escrito-no-meio"; captura.lifetime = .keepAlways
        add(captura)
        XCTAssertGreaterThan(sobre.frame.maxY, salvar.frame.minY, "a folha não foi para o fim do texto")
    }
}
