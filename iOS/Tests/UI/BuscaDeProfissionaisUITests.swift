import XCTest

/// A busca de profissionais (telas PROVISÓRIAS) no dublê, cenário `busca-de-profissionais`:
/// Minhas vagas → Encontrar profissional → buscar → selecionar 2 → chamar → "enviada". No cenário
/// `busca-com-termos-pendentes`, a busca pede o aceite dos Termos e repete depois dele.
@MainActor
final class BuscaDeProfissionaisUITests: XCTestCase {
    // Pelo fluxo real do contratante (o atalho -FRILA_ABRIR_MINHAS_VAGAS monta a tela sem o fluxo e sem a entrada da busca).
    private let cenario = ["-FRILA_SCENARIO", "busca-de-profissionais"]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ argumentos: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        return app
    }

    private func abrirABusca(_ app: XCUIApplication) {
        let entrada = app.buttons["encontrar-profissional"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 20), "com a chave ligada, Minhas vagas oferece Encontrar profissional")
        entrada.tap()
        XCTAssertTrue(app.navigationBars["Encontrar profissional"].waitForExistence(timeout: 10))
    }

    private func buscar(_ app: XCUIApplication) {
        let buscar = app.buttons["buscar-profissionais"]
        XCTAssertTrue(buscar.waitForExistence(timeout: 10))
        // O serviço padrão chega com o catálogo; até lá o botão fica desligado.
        let habilitado = expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: buscar)
        wait(for: [habilitado], timeout: 15)
        buscar.tap()
    }

    func testBuscarSelecionarDoisChamarMostraEnviada() {
        let app = abrir(cenario)
        abrirABusca(app)
        buscar(app)

        let selecoes = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'"))
        XCTAssertTrue(selecoes.firstMatch.waitForExistence(timeout: 15), "a busca traz profissionais")
        XCTAssertGreaterThanOrEqual(selecoes.count, 2, "a busca traz ao menos duas pessoas para selecionar")
        // Numa tela pequena o segundo cartão fica por baixo do rodapé: rola até cada um antes de tocar.
        tocarNaLista(selecoes.element(boundBy: 0), em: app)
        tocarNaLista(selecoes.element(boundBy: 1), em: app)

        let chamar = app.buttons["chamar-selecionados"]
        XCTAssertTrue(chamar.isEnabled, "com dois selecionados, dá para chamar")
        chamar.tap()

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre com um toque só")
        valor.tap()
        valor.typeText("200")
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(confirmo.waitForExistence(timeout: 5))
        ligarConfirmo(confirmo, em: app)
        let enviar = app.buttons["busca-enviar-chamadas"]
        for _ in 0..<4 where !(enviar.exists && enviar.isHittable) { app.swipeUp() }
        XCTAssertTrue(enviar.waitForExistence(timeout: 5))
        XCTAssertTrue(enviar.isEnabled, "com valor e total confirmado, o envio libera")
        enviar.tap()

        let enviadas = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-' AND label == 'Chamada enviada'"))
        let doisEnviados = expectation(for: NSPredicate(format: "count == 2"), evaluatedWith: enviadas)
        wait(for: [doisEnviados], timeout: 20)
    }

    // MARK: Recado recusado

    func testRecadoRecusadoVoltaAFolhaComAFraseUmaVezECorrigeEEnvia() { recusarECorrigirORecado(ax5: false) }
    func testRecadoRecusadoVoltaAFolhaEmAX5() { recusarECorrigirORecado(ax5: true) }

    private func recusarECorrigirORecado(ax5: Bool) {
        let app = abrir(["-FRILA_SCENARIO", "busca-com-recado-recusado"]
                        + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        abrirABusca(app)
        buscar(app)
        let selecoes = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'"))
        XCTAssertTrue(selecoes.firstMatch.waitForExistence(timeout: 15) || procurar(selecoes.firstMatch, em: app), "a busca traz profissionais")
        tocarNaLista(selecoes.element(boundBy: 0), em: app, tentativas: 60)
        tocarNaLista(selecoes.element(boundBy: 1), em: app, tentativas: 60)
        // Em AX5 o botão fica no fim da lista, milhares de pontos abaixo: rola depressa até perto e só então mira.
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(valor, em: app))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("200")
        fecharTecladoPeloOk(app)
        // A chave antes do recado: o teclado dele não tem "Ok", e o toque na chave com ele aberto se perde.
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        ligarConfirmo(confirmo, em: app)
        XCTAssertTrue(esperarLigada(confirmo), "a chave do total liga")
        let recado = app.descendants(matching: .any).matching(identifier: "busca-recado").firstMatch
        XCTAssertTrue(procurar(recado, em: app))
        // O campo "à vista" pode estar por baixo do rodapé, onde o toque enviaria a chamada.
        tocarNaFolha(recado, em: app)
        recado.typeText("Zap 99999")
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(procurar(enviar, em: app))
        XCTAssertTrue(esperarHabilitado(enviar))
        enviar.tap()

        let frases = app.staticTexts.matching(identifier: "busca-recado-recusado")
        XCTAssertTrue(frases.firstMatch.waitForExistence(timeout: 15), "a recusa aparece junto do botão de chamar")
        XCTAssertTrue(app.textFields["busca-valor-total"].waitForNonExistence(timeout: 5))
        XCTAssertEqual(frases.count, 1, "a frase aparece uma vez, e não uma por pessoa")
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-'")).count, 0)
        salvar(app, "recado-recusado-lista-\(ax5 ? "ax5" : "padrao")")

        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)
        XCTAssertTrue(app.textFields["busca-valor-total"].waitForExistence(timeout: 10), "a folha volta")
        XCTAssertEqual(app.textFields["busca-valor-total"].value as? String, "200", "com o que foi escrito")
        XCTAssertTrue(frases.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(frases.count, 1, "junto do recado, e não repetida na lista")
        XCTAssertFalse(app.keyboards.firstMatch.exists, "sem teclado em cima da frase")
        XCTAssertTrue(esperarParar(frases.firstMatch))
        let barra = app.navigationBars.allElementsBoundByIndex.map { $0.frame.maxY }.filter { $0 < app.frame.midY }.max() ?? 0
        XCTAssertTrue(frases.firstMatch.frame.minY >= barra && frases.firstMatch.frame.minY < app.frame.maxY - 60,
                      "a tela vai até a frase: \(frases.firstMatch.frame), barra \(barra)")
        XCTAssertTrue((recado.value as? String)?.contains("99999") == true, "o recado continua escrito")
        salvar(app, "recado-recusado-folha-\(ax5 ? "ax5" : "padrao")")

        // O cursor vai ao fim (canto de baixo do campo) e apaga o que havia antes de escrever o recado certo.
        recado.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.9)).tap()
        XCTAssertTrue(esperarFocoDoTeclado(recado, timeout: 5))
        recado.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 20) + "Entre pela lateral")
        conferirDigitado(recado, "Entre pela lateral")
        // O teclado do recado não tem "Ok": fecha como a pessoa fecha, arrastando do conteúdo até as teclas.
        let teclado = app.keyboards.firstMatch
        for _ in 0..<3 where teclado.exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.2))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.95)))
        }
        XCTAssertTrue(teclado.waitForNonExistence(timeout: 5), "o teclado do recado fecha arrastando")
        tocarNoVisivel(enviar, em: app, tentativas: 40)
        XCTAssertTrue(app.textFields["busca-valor-total"].waitForNonExistence(timeout: 10), "a folha fecha e envia")
        XCTAssertEqual(frases.count, 0, "com o recado certo, a recusa some")
        // A lista é preguiçosa: na letra máxima os dois cartões não cabem juntos, então soma o que aparece ao rolar.
        let enviadas = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-' AND label == 'Chamada enviada'"))
        var vistas = Set<String>()
        for _ in 0..<60 where vistas.count < 2 {
            vistas.formUnion(enviadas.allElementsBoundByIndex.map(\.identifier))
            if vistas.count < 2 { app.swipeDown() }
        }
        XCTAssertEqual(vistas.count, 2, "as duas pessoas escolhidas foram chamadas")
    }

    func testCorrecaoDoRecadoComEnvioGuardadoSoLiberaORecado() { corrigirComEnvioGuardado(ax5: false) }
    func testCorrecaoDoRecadoComEnvioGuardadoEmAX5() { corrigirComEnvioGuardado(ax5: true) }

    /// A 1ª pessoa recebe e a 2ª é recusada pelo recado: a folha volta com o resto do envio só para ler.
    private func corrigirComEnvioGuardado(ax5: Bool) {
        let app = abrir(["-FRILA_SCENARIO", "busca-com-recado-recusado-no-segundo"]
                        + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        abrirABusca(app)
        buscar(app)
        let selecoes = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'"))
        XCTAssertTrue(selecoes.firstMatch.waitForExistence(timeout: 15) || procurar(selecoes.firstMatch, em: app), "a busca traz profissionais")
        tocarNaLista(selecoes.element(boundBy: 0), em: app, tentativas: 60)
        tocarNaLista(selecoes.element(boundBy: 1), em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(valor, em: app))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("200")
        fecharTecladoPeloOk(app)
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        ligarConfirmo(confirmo, em: app)
        XCTAssertTrue(esperarLigada(confirmo), "a chave do total liga")
        let recado = app.descendants(matching: .any).matching(identifier: "busca-recado").firstMatch
        XCTAssertTrue(procurar(recado, em: app))
        // O campo "à vista" pode estar por baixo do rodapé, onde o toque enviaria a chamada.
        tocarNaFolha(recado, em: app)
        recado.typeText("Zap 99999")
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(procurar(enviar, em: app))
        XCTAssertTrue(esperarHabilitado(enviar))
        enviar.tap()

        let frases = app.staticTexts.matching(identifier: "busca-recado-recusado")
        XCTAssertTrue(frases.firstMatch.waitForExistence(timeout: 15), "a recusa aparece junto do botão de chamar")
        XCTAssertTrue(valor.waitForNonExistence(timeout: 5))
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)

        XCTAssertTrue(recado.waitForExistence(timeout: 10), "o botão abre a folha, e não reenvia o recado recusado")
        XCTAssertFalse(valor.exists || confirmo.exists || app.textFields["busca-responsavel"].exists, "só o recado se edita")
        XCTAssertTrue((recado.value as? String)?.contains("99999") == true)
        XCTAssertEqual(frases.count, 1)
        XCTAssertTrue(esperarParar(frases.firstMatch))
        salvar(app, "correcao-folha-\(ax5 ? "ax5" : "padrao")")
        // O resumo fica acima do recado: volta até ele para a foto e confere que diz o que foi combinado.
        let travado = app.descendants(matching: .any).matching(identifier: "busca-travado-valor").firstMatch
        for _ in 0..<6 where !(travado.exists && travado.frame.minY > 100) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.35))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.7)))
        }
        XCTAssertTrue(travado.waitForExistence(timeout: 5) && travado.label.contains("200"), "o valor do envio: \(travado)")
        salvar(app, "correcao-resumo-\(ax5 ? "ax5" : "padrao")")

        XCTAssertTrue(procurar(recado, em: app))
        recado.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.9)).tap()
        XCTAssertTrue(esperarFocoDoTeclado(recado, timeout: 5))
        recado.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 20) + "Entre pela lateral")
        conferirDigitado(recado, "Entre pela lateral")
        let teclado = app.keyboards.firstMatch
        for _ in 0..<3 where teclado.exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.2))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.95)))
        }
        XCTAssertTrue(teclado.waitForNonExistence(timeout: 5), "o teclado do recado fecha arrastando")
        XCTAssertTrue(procurar(enviar, em: app))
        tocarNoVisivel(enviar, em: app, tentativas: 40)
        XCTAssertTrue(recado.waitForNonExistence(timeout: 10), "a folha fecha e envia")
        XCTAssertEqual(frases.count, 0, "com o recado certo, a recusa some")
        let enviadas = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-' AND label == 'Chamada enviada'"))
        var vistas = Set<String>()
        for _ in 0..<60 where vistas.count < 2 {
            vistas.formUnion(enviadas.allElementsBoundByIndex.map(\.identifier))
            if vistas.count < 2 { app.swipeDown() }
        }
        XCTAssertEqual(vistas.count, 2, "as duas pessoas escolhidas foram chamadas")
    }

    /// No Mac da CI a leitura logo depois de digitar pegava o campo no meio da frase: espera chegar e só então compara.
    private func conferirDigitado(_ campo: XCUIElement, _ texto: String, line: UInt = #line) {
        let chegou = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", texto), object: campo)
        _ = XCTWaiter.wait(for: [chegou], timeout: Espera.aparecer)
        XCTAssertEqual(campo.value as? String, texto, line: line)
    }

    /// Na letra máxima o recado chega a 6 linhas e passa a rolar por dentro. A linha em que se escreve tem de ficar acima do
    /// teclado enquanto o campo cresce e depois de a pessoa rolar a folha e voltar a escrever. O quadro do campo vem cortado
    /// pelo que o cobre: inteiro à vista, tem a altura toda.
    func testRecadoDigitadoNaoFicaSobOBotao() {
        let app = abrir(cenario)
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15) || procurar(pessoa, em: app), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)
        let recado = app.descendants(matching: .any).matching(identifier: "busca-recado").firstMatch
        XCTAssertTrue(recado.waitForExistence(timeout: 10), "a folha de chamada abre")
        let enviar = app.buttons["busca-enviar-chamadas"]
        // O envio só libera com o valor e o total confirmado; vão antes do recado.
        let valor = app.textFields["busca-valor-total"]
        tocarNoVisivel(valor, em: app, acimaDe: enviar)
        valor.typeText("200")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["busca-confirmo-total"]
        tocarNoVisivel(confirmo, em: app, acimaDe: enviar, dx: 0.93)
        XCTAssertEqual(confirmo.value as? String, "1", "o total ficou confirmado")
        tocarNoVisivel(recado, em: app, acimaDe: enviar)
        conferirRodapePresoAoEscrever(campo: recado, botao: enviar, em: app) {
            valor.waitForNonExistence(timeout: 10)
        }
    }

    func testRecadoNaLetraMaximaMantemALinhaEscritaAVista() throws {
        try XCTSkipIf(ProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 27,
                      "No iOS 27 a folha não traz o cursor do recado, também sem o controle de teclado deste projeto ter mudado.")
        let app = abrir(cenario + ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15) || procurar(pessoa, em: app), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)
        let recado = app.descendants(matching: .any).matching(identifier: "busca-recado").firstMatch
        XCTAssertTrue(recado.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(recado, em: app))
        recado.tap()
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: 5))

        recado.typeText("Entre pela porta lateral da rua de tras, procure a gerente no balcao e vista a camisa preta da casa.")

        // Seis linhas na letra máxima passam de 300 pt; escondido pelo teclado, sobra uma linha ou duas.
        esperarAltura(recado, minima: 300, "enquanto o campo cresce, a linha do cursor fica à vista")
        salvar(app, "recado-cresceu-ax5")
        // O arraste para antes da barra do "Ok" (até uns 92 pt acima do teclado): o dedo que chega nela fecha o teclado, e
        // em tela baixa o ponto fixo chegava.
        let fimDoArraste = min(400, teclado.frame.minY - 100)
        let margem = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 6, dy: fimDoArraste - 160))
        margem.press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 0, dy: 160)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        XCTAssertTrue(teclado.exists, "o teclado segue aberto")
        XCTAssertLessThan(recado.frame.height, 300, "a folha fica onde a pessoa a deixou, sem voltar sozinha")

        recado.typeText(" Fim.")

        esperarAltura(recado, minima: 300, "voltando a escrever no campo cheio, a linha volta à vista")
        salvar(app, "recado-voltou-a-escrever-ax5")
    }

    private func esperarAltura(_ campo: XCUIElement, minima: CGFloat, _ mensagem: String, line: UInt = #line) {
        let chegou = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in campo.frame.height >= minima }, object: campo)
        XCTAssertEqual(XCTWaiter.wait(for: [chegou], timeout: 6), .completed, "\(mensagem): \(campo.frame)", line: line)
    }

    // MARK: O "Confirmo" acompanha o valor

    /// A confirmação vale para a quantia que estava na tela: trocado o valor, a chave desliga e o envio para.
    func testMudarOValorDesfazOConfirmoEBloqueiaOEnvio() {
        let app = abrir(cenario)
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app)
        app.buttons["chamar-selecionados"].tap()

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        valor.tap()
        valor.typeText("200")
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        ligarConfirmo(confirmo, em: app)
        XCTAssertTrue(esperarLigada(confirmo), "a chave do total liga")
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(esperarHabilitado(enviar))

        // De volta ao valor, apaga e escreve 2000. O teclado tem de aguentar até o último número.
        tocarNoVisivel(valor, em: app, acimaDe: enviar, respiroDoRodape: Self.respiroDoRodape, inteiro: true, dx: 0.9)
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "2000")
        conferirValor(valor, "2000")

        XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado segue aberto")
        XCTAssertEqual(confirmo.value as? String, "0", "o valor mudou: confirmar de novo")
        // A chave desligada aparece ali mesmo, com a pessoa ainda no campo.
        let chave = confirmo.switches.firstMatch
        XCTAssertTrue(esperarParar(chave))
        XCTAssertLessThanOrEqual(chave.frame.maxY, topoDoOk(app), "a chave inteira acima do Ok: \(chave.frame)")
        fecharTecladoPeloOk(app)
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o botão volta")
        XCTAssertTrue(esperarHabilitado(enviar, false), "sem a confirmação, o envio não sai")
    }

    /// O mesmo na letra máxima: o "Ok" e a chave continuam alcançáveis depois de trocar o valor.
    func testMudarOValorDesfazOConfirmoEmAX5() {
        let app = abrir(cenario + ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15) || procurar(pessoa, em: app), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(valor, em: app))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("200")
        fecharTecladoPeloOk(app)
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        ligarConfirmo(confirmo, em: app)
        XCTAssertTrue(esperarLigada(confirmo), "a chave do total liga")

        tocarNoVisivel(valor, em: app, dx: 0.9, tentativas: 40)
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "2000")
        conferirValor(valor, "2000")
        XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado segue aberto")
        XCTAssertEqual(confirmo.value as? String, "0", "o valor mudou: confirmar de novo")

        XCTAssertTrue(fecharTecladoPeloOk(app), "o Ok está ao alcance")
        ligarConfirmo(confirmo, em: app)
        XCTAssertTrue(esperarLigada(confirmo), "e a chave também")
    }

    // MARK: Com o valor em foco, o rodapé sai

    /// Abre a folha de chamada com uma pessoa escolhida e digita 200 no valor.
    private func abrirAFolhaComValor(letra: String? = nil) -> XCUIApplication {
        let app = abrir(cenario + (letra.map { ["-UIPreferredContentSizeCategoryName", $0] } ?? []))
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app)
        app.buttons["chamar-selecionados"].tap()
        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("200")
        return app
    }

    /// O topo do que o teclado ocupa: a pílula "Ok" do teclado numérico fica 60 pt acima das teclas.
    private func topoDoOk(_ app: XCUIApplication) -> CGFloat { app.keyboards.firstMatch.frame.minY - 60 }

    /// Leva o campo à vista rolando como a pessoa rola, sem fechar o teclado, e toca nele.
    private func irDoValorPara(_ campo: XCUIElement, em app: XCUIApplication) {
        tocarNoVisivel(campo, em: app, acimaDe: app.keyboards.firstMatch, respiroDoRodape: 60, inteiro: true)
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5), "o campo recebe o teclado")
    }

    /// Com o campo em foco, o rodapé voltou: o campo inteiro acima dele, e o botão acima do teclado.
    private func conferirRodapeDeVolta(_ campo: XCUIElement, em app: XCUIApplication, fundoDoTeclado: CGFloat) {
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o rodapé volta")
        XCTAssertTrue(esperarParar(enviar))
        XCTAssertTrue(esperarParar(campo))
        salvar(app, "do-valor-para-\(campo.identifier)")
        let oQueFalta = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Para enviar'")).firstMatch
        let topoDoRodape = (oQueFalta.exists ? oQueFalta.frame.minY : enviar.frame.minY) - Self.respiroDoRodape
        XCTAssertLessThanOrEqual(enviar.frame.maxY, fundoDoTeclado, "o botão fica acima do teclado: \(enviar.frame)")
        XCTAssertLessThanOrEqual(campo.frame.maxY, topoDoRodape, "o campo fica inteiro acima do rodapé: \(campo.frame)")
    }

    func testComOValorEmFocoORodapeSaiEAChaveFicaAVista() {
        let app = abrirAFolhaComValor()
        let enviar = app.buttons["busca-enviar-chamadas"]
        let confirmo = app.switches["busca-confirmo-total"]
        let chave = confirmo.switches.firstMatch
        XCTAssertTrue(chave.waitForExistence(timeout: 5))
        XCTAssertTrue(esperarParar(chave))
        salvar(app, "valor-em-foco")
        XCTAssertFalse(enviar.exists, "o rodapé sai enquanto se digita o valor")
        XCTAssertLessThanOrEqual(chave.frame.maxY, topoDoOk(app), "a chave inteira acima do Ok, sem rolar: \(chave.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")

        tocarNaChave(confirmo)
        XCTAssertTrue(esperarLigada(confirmo), "um toque liga")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 3), "e fecha o teclado")
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o botão volta")
        XCTAssertTrue(esperarHabilitado(enviar), "ligado")
    }

    /// O cartão do "Confirmo" inteiro entre o cabeçalho e o rodapé preso.
    private func conferirCartaoInteiro(_ confirmo: XCUIElement, em app: XCUIApplication, line: UInt = #line) {
        XCTAssertTrue(esperarParar(confirmo), "a folha assenta", line: line)
        var livre = faixaLivre(em: app)
        let oQueFalta = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Para enviar'")).firstMatch
        for preso in [oQueFalta, app.buttons["busca-enviar-chamadas"]] where preso.exists {
            livre.base = min(livre.base, preso.frame.minY - Self.respiroDoRodape)
        }
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, livre.topo, "o cartão começa à vista: \(confirmo.frame)", line: line)
        XCTAssertLessThanOrEqual(confirmo.frame.maxY, livre.base, "e termina acima do rodapé: \(confirmo.frame)", line: line)
    }

    /// Com o aviso de valor o cartão desce: o "Ok" o traz inteiro à vista, ainda desligado.
    func testOkDoValorComAvisoTrazOCartaoDoConfirmo() { conferirOkComAviso(letra: nil) }

    /// Com a letra grande (sem ser de acessibilidade) o rodapé segue preso e o cartão fica mais alto.
    func testOkDoValorComAvisoEmLetraGrandeTrazOCartaoDoConfirmo() { conferirOkComAviso(letra: "UICTContentSizeCategoryXXXL") }

    private func conferirOkComAviso(letra: String?) {
        let app = abrirAFolhaComValor(letra: letra)
        let valor = app.textFields["busca-valor-total"]
        valor.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "30")
        XCTAssertTrue(app.staticTexts["aviso-valor-busca"].waitForExistence(timeout: 5), "abaixo de R$ 50 a folha avisa")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["busca-confirmo-total"]
        conferirCartaoInteiro(confirmo, em: app)
        salvar(app, "ok-com-aviso")
        let aviso = app.staticTexts["aviso-valor-busca"]
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, faixaLivre(em: app).topo - 1, "o aviso à vista junto: \(aviso.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Quem rolou adiante e toca no "Ok" volta a ver o aviso, que é a hora de pegar um zero a mais, com o cartão abaixo.
    func testOkDoValorComAvisoDepoisDeRolarMostraOAvisoEOCartao() { conferirOkDepoisDeRolar(letra: nil) }

    func testOkDoValorComAvisoDepoisDeRolarEmLetraGrandeMostraOAvisoEOCartao() {
        conferirOkDepoisDeRolar(letra: "UICTContentSizeCategoryXXXL")
    }

    private func conferirOkDepoisDeRolar(letra: String?) {
        let app = abrirAFolhaComValor(letra: letra)
        app.textFields["busca-valor-total"].typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "2500")
        let aviso = app.staticTexts["aviso-valor-busca"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "acima da faixa a folha avisa")
        rolarAteSairPorCima(aviso, em: app)
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(app.buttons["busca-enviar-chamadas"].waitForExistence(timeout: 5))
        conferirCartaoInteiro(confirmo, em: app)
        salvar(app, "ok-com-aviso-depois-de-rolar")
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, faixaLivre(em: app).topo - 1, "o aviso à vista: \(aviso.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Na letra máxima o aviso e o cartão não cabem juntos: o aviso vai ao alto, com o cartão logo abaixo.
    func testOkDoValorComAvisoEmAX5PoeOAvisoNoAlto() {
        let app = abrirAFolhaComValorEmAX5()
        app.textFields["busca-valor-total"].typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "30")
        let aviso = app.staticTexts["aviso-valor-busca"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "abaixo de R$ 50 a folha avisa")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(esperarParar(aviso), "a folha assenta")
        salvar(app, "ok-com-aviso-em-ax5")
        let topo = faixaLivre(em: app).topo
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, topo - 1, "o aviso à vista: \(aviso.frame)")
        XCTAssertLessThan(aviso.frame.minY, topo + 40, "no alto: \(aviso.frame)")
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, aviso.frame.maxY, "o cartão logo abaixo: \(confirmo.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Arrasta pela margem, sem fechar o teclado, até o elemento sair por cima da folha.
    private func rolarAteSairPorCima(_ elemento: XCUIElement, em app: XCUIApplication, line: UInt = #line) {
        let topo = faixaLivre(em: app).topo
        for _ in 0..<12 where elemento.frame.maxY > topo {
            let de = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: 6, dy: app.keyboards.firstMatch.frame.minY - 80))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: -120)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        }
        XCTAssertLessThanOrEqual(elemento.frame.maxY, topo, "a preparação tira o aviso da vista", line: line)
    }

    /// Na letra máxima o rodapé não é preso e o cartão não cabe: o "Ok" leva o começo dele ao alto, com a chave à vista.
    func testOkDoValorEmAX5MostraOComecoDoCartaoEAChave() {
        let app = abrirAFolhaComValorEmAX5()
        XCTAssertTrue(fecharTecladoPeloOk(app))

        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(esperarParar(confirmo), "a folha assenta")
        salvar(app, "ok-em-ax5")
        let livre = faixaLivre(em: app)
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, livre.topo - 1, "o começo do cartão à vista: \(confirmo.frame)")
        XCTAssertLessThan(confirmo.frame.minY, livre.topo + 40, "no alto: \(confirmo.frame)")
        let chave = confirmo.switches.firstMatch
        XCTAssertGreaterThanOrEqual(chave.frame.minY, livre.topo)
        XCTAssertLessThanOrEqual(chave.frame.maxY, livre.base, "a chave inteira: \(chave.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Só o "Ok" leva até o cartão: fechar o teclado arrastando deixa a folha onde o dedo a pôs. Na letra máxima, onde a
    /// folha já está rolada ao digitar (o arraste fecha o teclado e não a própria folha) e um puxão se vê.
    func testArrastarParaFecharOTecladoNaoPuxaAFolha() {
        let app = abrirAFolhaComValorEmAX5()
        let teclado = app.keyboards.firstMatch
        let origem = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: 8, dy: teclado.frame.minY - 120))
        origem.press(forDuration: 0.05, thenDragTo: origem.withOffset(CGVector(dx: 0, dy: 240)), withVelocity: .slow,
                     thenHoldForDuration: 0.2)
        XCTAssertTrue(teclado.waitForNonExistence(timeout: 5), "o arraste fecha o teclado")
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(app.textFields["busca-valor-total"].exists && confirmo.exists, "a folha segue aberta")
        XCTAssertTrue(esperarParar(confirmo))
        salvar(app, "arraste-fecha")
        XCTAssertGreaterThan(confirmo.frame.minY, faixaLivre(em: app).topo + 100, "o cartão não foi puxado ao alto: \(confirmo.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// A folha de chamada na letra máxima, com 200 digitado e o teclado aberto.
    private func abrirAFolhaComValorEmAX5() -> XCUIApplication {
        let app = abrir(cenario + ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15) || procurar(pessoa, em: app), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        tocarNoVisivel(chamar, em: app)
        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(valor, em: app))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("200")
        return app
    }

    func testDoValorAoResponsavelORodapeVoltaAcimaDoTeclado() {
        let app = abrirAFolhaComValor()
        let responsavel = app.textFields["busca-responsavel"]
        irDoValorPara(responsavel, em: app)
        // Sem a pílula do "Ok", o teclado começa nas teclas.
        conferirRodapeDeVolta(responsavel, em: app, fundoDoTeclado: app.keyboards.firstMatch.frame.minY)
    }

    func testDoValorAoRecadoORodapeVoltaAcimaDoTeclado() {
        let app = abrirAFolhaComValor()
        let recado = app.descendants(matching: .any).matching(identifier: "busca-recado").firstMatch
        irDoValorPara(recado, em: app)
        conferirRodapeDeVolta(recado, em: app, fundoDoTeclado: topoDoOk(app))
    }

    // MARK: O toque só no que está à vista

    /// `tocarNoVisivel` continua recusando o que está cortado pela borda e o que está por baixo do rodapé.
    func testOToqueVisivelRecusaOCortadoEOCoberto() {
        let app = abrir(cenario)
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15), "a busca traz profissionais")
        tocarNaLista(pessoa, em: app)
        let chamar = app.buttons["chamar-selecionados"]
        XCTAssertTrue(chamar.isEnabled, "com uma pessoa selecionada, dá para chamar")

        let tela = faixaLivre(em: app)
        XCTAssertTrue(meioLivre(chamar.frame, em: tela), "o botão do rodapé está à vista: \(chamar.frame)")
        XCTAssertFalse(meioLivre(CGRect(x: 0, y: tela.base - 30, width: 100, height: 48), em: tela), "cortado pela borda")
        // O botão fica por baixo da contagem, dentro do rodapé: declarado o rodapé, ele está coberto.
        XCTAssertFalse(meioLivre(chamar.frame, em: faixaLivre(em: app, acimaDe: rodapeDaLista(app))), "coberto")

        continueAfterFailure = true
        XCTExpectFailure("o que está coberto tem de ser recusado") {
            tocarNoVisivel(chamar, em: app, acimaDe: rodapeDaLista(app), tentativas: 3)
        }
        // O centro daria para tocar, mas o último ponto de baixo está sob um rodapé: com o alvo inteiro, é recusado.
        let rente = 1 - chamar.frame.height
        let quase = faixaLivre(em: app, acimaDe: chamar, respiro: rente)
        XCTAssertTrue(meioLivre(chamar.frame, em: quase), "o centro daria para tocar: \(chamar.frame) em \(quase)")
        XCTAssertFalse(alvoLivre(chamar.frame, em: quase, inteiro: true), "a borda está coberta")
        XCTExpectFailure("a borda coberta tem de ser recusada") {
            tocarNoVisivel(chamar, em: app, acimaDe: chamar, respiroDoRodape: rente, inteiro: true, tentativas: 3)
        }
        XCTAssertFalse(app.textFields["busca-valor-total"].waitForExistence(timeout: 2), "o toque recusado não abre a folha")
    }

    /// O respiro do rodapé preso: o fundo dele começa isto acima da primeira linha.
    private static let respiroDoRodape: CGFloat = 16

    /// Toca no alvo da lista só com ele inteiro acima do rodapé preso.
    private func tocarNaLista(_ alvo: XCUIElement, em app: XCUIApplication, tentativas: Int = 20,
                              file: StaticString = #filePath, line: UInt = #line) {
        tocarNoVisivel(alvo, em: app, acimaDe: rodapeDaLista(app), respiroDoRodape: Self.respiroDoRodape, inteiro: true,
                       tentativas: tentativas, file: file, line: line)
    }

    /// Toca no campo da folha só com ele inteiro acima do rodapé preso, que começa na frase do que falta ou no botão.
    private func tocarNaFolha(_ campo: XCUIElement, em app: XCUIApplication,
                              file: StaticString = #filePath, line: UInt = #line) {
        let oQueFalta = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Para enviar'")).firstMatch
        tocarNoVisivel(campo, em: app, acimaDe: oQueFalta.exists ? oQueFalta : app.buttons["busca-enviar-chamadas"],
                       respiroDoRodape: Self.respiroDoRodape, inteiro: true, file: file, line: line)
    }

    /// A contagem, primeira linha do rodapé preso da lista.
    private func rodapeDaLista(_ app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label ENDSWITH ' de 3 selecionados'")).firstMatch
    }

    // MARK: B-124

    /// Na folha de chamada da busca o valor fora da faixa de referência avisa e não trava o envio.
    private func avisarValorForaDaFaixaSemTravar(ax5: Bool, auditar: Bool = true) throws {
        let app = abrir(cenario + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15) || procurar(pessoa, em: app), "a busca traz profissionais")
        XCTAssertTrue(procurar(pessoa, em: app))
        tocarNaLista(pessoa, em: app, tentativas: 60)
        let chamar = app.buttons["chamar-selecionados"]
        // Em AX5 o botão fica no fim da lista, milhares de pontos abaixo: o `procurar` desiste antes e se contenta com o
        // elemento existir, e o toque cairia fora da tela. Rola até ele ficar tocável.
        for _ in 0..<40 where !chamar.isHittable { app.swipeUp(velocity: .fast) }
        XCTAssertTrue(chamar.isHittable, "com uma pessoa selecionada, dá para chamar")
        chamar.tap()

        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        XCTAssertTrue(procurar(valor, em: app))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("30")
        let aviso = app.staticTexts["aviso-valor-busca"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "abaixo de R$ 50 a folha avisa")
        XCTAssertEqual(aviso.label, "Valor muito baixo.")

        valor.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 2) + "2500")
        let alto = NSPredicate(format: "label == 'Valor muito alto, confira.'")
        wait(for: [expectation(for: alto, evaluatedWith: aviso)], timeout: 5)
        // Em AX5 o teclado numérico cobre o aviso, e a auditoria mediria o contraste das teclas: sobe a folha até o aviso
        // ficar inteiro acima dele, e cobra isso antes de auditar.
        func limite() -> CGFloat {
            let teclado = app.keyboards.firstMatch
            // Reserva 60 pt para a barra/pílula "OK" acima do teclado numérico, evitando sobreposição na auditoria de contraste.
            return teclado.exists ? teclado.frame.minY - 60 : app.windows.firstMatch.frame.maxY
        }
        var aVista: Bool { aviso.frame.minY > 140 && aviso.frame.maxY < limite() - 8 }
        // Arraste medido, para o lado que falta e segurado no fim: com embalo, em tela baixa ele passava do aviso e nunca
        // voltava. Pela margem esquerda: na direita o dedo agarra o indicador de rolagem.
        for _ in 0..<12 where !aVista {
            let falta = (140 + limite() - 8 - aviso.frame.height) / 2 - aviso.frame.minY
            let passo = (falta < 0 ? -1 : 1) * min(80, max(40, abs(falta)))
            let meio = (140 + limite()) / 2
            let de = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 6, dy: meio - passo / 2))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: passo)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        }
        // Parado um instante, o aviso continua ali e o teclado continua aberto: sem isso o "à vista" valeria de passagem,
        // ou só porque o teclado fechou.
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado segue aberto")
        XCTAssertTrue(aVista, "o aviso fica inteiro à vista: \(aviso.frame)")
        if auditar {
            salvar(app, "busca-aviso-valor-alto-\(ax5 ? "ax5" : "padrao")")
            // As auditorias de Dynamic Type e de texto cortado mexem na folha, que volta a rolar até o campo em foco: juntas,
            // o contraste era medido com o aviso já meio coberto pelo teclado. Contraste primeiro e sozinho, com o aviso inteiro.
            let soOAviso: (XCUIAccessibilityAuditIssue) -> Bool = { $0.element?.identifier != "aviso-valor-busca" }
            try app.performAccessibilityAudit(for: [.contrast], soOAviso)
            XCTAssertTrue(aviso.frame.minY > 140 && aviso.frame.maxY < limite() - 8, "o contraste foi medido com o aviso inteiro: \(aviso.frame)")
            try app.performAccessibilityAudit(for: [.dynamicType, .textClipped], soOAviso)
        }

        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        // Depois da auditoria a folha ainda pode estar se ajustando: só toca com a chave parada.
        XCTAssertTrue(esperarParar(confirmo), "a folha assenta antes do toque em Confirmo")
        // Em AX5 a linha é mais alta que o espaço entre o cabeçalho e o teclado, e o `procurar` a aceita com o meio atrás
        // do cabeçalho, onde o toque não chega. Arrasta a folha até o meio dela, que é onde se toca, ficar à vista.
        func meioAVista() -> Bool { confirmo.frame.midY > 160 && confirmo.frame.midY < limite() - 8 }
        // Arraste medido e segurado no fim, como o do aviso: solto, o embalo passava da faixa nos dois sentidos e a folha
        // ficava indo e voltando.
        for _ in 0..<10 where !meioAVista() {
            let meio = (160 + limite() - 8) / 2
            let falta = meio - confirmo.frame.midY
            let passo = (falta < 0 ? -1 : 1) * min(80, max(40, abs(falta)))
            let de = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 6, dy: meio - passo / 2))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: passo)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
            _ = esperarParar(confirmo)
        }
        // O meio só vale medido com a folha parada: se a última espera esgotar, a falha é esta, e não a do toque.
        XCTAssertTrue(esperarParar(confirmo), "a folha assenta antes de medir o meio de Confirmo")
        XCTAssertTrue(meioAVista(), "o meio da linha Confirmo fica à vista: \(confirmo.frame)")
        deixarChaveAVista(confirmo, em: app)
        XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado segue aberto para o 1º toque")
        tocarNaChave(confirmo)
        let tecladoFechou = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "exists == false"),
            object: app.keyboards.firstMatch
        )
        XCTAssertEqual(XCTWaiter.wait(for: [tecladoFechou], timeout: 3), .completed, "tocar em Confirmo deve fechar o teclado no 1º toque")
        XCTAssertEqual(confirmo.value as? String, "1", "o mesmo toque que fecha o teclado liga Confirmo")
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(procurar(enviar, em: app))
        // O `procurar` se contenta com o elemento existir: antes de tocar, o botão tem de estar mesmo tocável.
        for _ in 0..<20 where !enviar.isHittable { app.swipeUp() }
        XCTAssertTrue(enviar.isHittable, "o botão de enviar fica alcançável")
        XCTAssertTrue(enviar.isEnabled, "com o aviso na tela, o envio segue ligado")
        XCTAssertEqual(aviso.label, "Valor muito alto, confira.", "o envio acontece com o aviso na folha")
        enviar.tap()

        let fechou = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: enviar)
        wait(for: [fechou], timeout: 10)
        // O resultado fica no cartão de quem foi chamado, no topo da lista. Em AX5 a lista só mantém os cartões perto da
        // tela: volta até ele aparecer.
        let enviada = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-' AND label == 'Chamada enviada'"))
        for _ in 0..<40 {
            if enviada.firstMatch.waitForExistence(timeout: 1) { break }
            app.swipeDown(velocity: .fast)
        }
        XCTAssertTrue(enviada.firstMatch.exists, "a chamada sai com o valor fora da faixa")
    }

    func testValorForaDaFaixaAvisaSemTravarOEnvio() throws { try avisarValorForaDaFaixaSemTravar(ax5: false) }
    func testValorForaDaFaixaAvisaSemTravarOEnvioEmAX5() throws { try avisarValorForaDaFaixaSemTravar(ax5: true) }

    /// O mesmo fluxo, toque e asserções, sem auditoria antes, como a pessoa usa: o 1º toque com o teclado aberto liga a chave.
    /// Repete porque a falha que o motivou era intermitente.
    func testPrimeiroToqueEmConfirmoComOTecladoAbertoLigaAChave() throws {
        for vez in 1...4 {
            try XCTContext.runActivity(named: "vez \(vez) de 4") { _ in
                try avisarValorForaDaFaixaSemTravar(ax5: false, auditar: false)
            }
        }
    }

    func testComAChaveDesligadaOBotaoNaoExiste() {
        let app = abrir(cenario + ["-FRILA_CHAMADA_DIRETA_DESLIGADA"])
        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].waitForExistence(timeout: 20) || app.navigationBars["Minhas vagas"].waitForExistence(timeout: 5), "Minhas vagas abre")
        XCTAssertFalse(app.buttons["encontrar-profissional"].waitForExistence(timeout: 6),
                       "com a chave desligada, Encontrar profissional não existe")
    }

    // MARK: Envio incerto sobrevive a publicar uma vaga (#798, item 3)

    /// A resposta do 1º envio se perde (`-FRILA_BUSCA_RESPOSTA_PERDIDA`, só no DEBUG) e a busca trava no envio incerto.
    /// Fechar, abrir "Publicar vaga" (Minhas vagas sai da tela) e cancelar não pode soltar a trava: reaberta, a busca é a
    /// mesma e o "Tentar de novo" resolve com a mesma chave (o dublê devolve a chamada já criada).
    func testEnvioIncertoSobreviveAPublicarVagaEVoltar() {
        let app = abrir(cenario + ["-FRILA_BUSCA_RESPOSTA_PERDIDA"])
        abrirABusca(app)
        buscar(app)
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 15), "a busca traz profissionais")
        pessoa.tap()
        app.buttons["chamar-selecionados"].tap()
        enviarPelaFolha(app)
        XCTAssertTrue(app.staticTexts["busca-envio-incerto"].waitForExistence(timeout: 20), "a resposta se perdeu: a busca trava")

        app.buttons["busca-fechar"].tap()
        let publicar = app.buttons["publicar-vaga-entrada"]
        XCTAssertTrue(publicar.waitForExistence(timeout: 10), "Minhas vagas volta com a entrada de publicar")
        publicar.tap()
        let cancelar = app.buttons["cancelar-publicacao"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: 10), "a publicação abre no lugar de Minhas vagas")
        cancelar.tap()

        abrirABusca(app)
        XCTAssertTrue(app.staticTexts["busca-envio-incerto"].waitForExistence(timeout: 10),
                      "depois de publicar e voltar, a busca segue travada no mesmo envio")
        let tentar = app.buttons["busca-tentar-de-novo"]
        XCTAssertTrue(tentar.waitForExistence(timeout: 5))
        tentar.tap()
        let enviada = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'resultado-chamada-' AND label == 'Chamada enviada'"))
        XCTAssertTrue(enviada.firstMatch.waitForExistence(timeout: 20), "o Tentar de novo resolve com a mesma chave")
        XCTAssertFalse(app.staticTexts["busca-envio-incerto"].exists, "resolvido, a trava sai")
    }

    /// A folha de chamada: valor 200, confirma o total e envia.
    private func enviarPelaFolha(_ app: XCUIApplication) {
        let valor = app.textFields["busca-valor-total"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha de chamada abre")
        valor.tap()
        valor.typeText("200")
        let confirmo = app.switches["busca-confirmo-total"]
        XCTAssertTrue(procurar(confirmo, em: app))
        ligarConfirmo(confirmo, em: app)
        let enviar = app.buttons["busca-enviar-chamadas"]
        XCTAssertTrue(procurar(enviar, em: app))
        XCTAssertTrue(enviar.waitForExistence(timeout: 5) && enviar.isEnabled, "com valor e total confirmado, o envio libera")
        enviar.tap()
    }

    // MARK: Capturas (padrão e AX5), só como anexos do XCTest

    private func salvar(_ app: XCUIApplication, _ nome: String) {
        let anexo = XCTAttachment(screenshot: app.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    /// Faz o que a pessoa faz: rola até a chave ficar inteira e toca no meio dela.
    private func ligarConfirmo(_ confirmo: XCUIElement, em app: XCUIApplication,
                               file: StaticString = #filePath, line: UInt = #line) {
        deixarChaveAVista(confirmo, em: app, file: file, line: line)
        tocarNaChave(confirmo)
    }

    /// Rola a folha até o interruptor do Confirmo ficar inteiro entre o cabeçalho e o que está preso embaixo (rodapé,
    /// teclado, margem segura). Numa tela pequena a linha existe e responde a `isHittable` por baixo do rodapé.
    private func deixarChaveAVista(_ confirmo: XCUIElement, em app: XCUIApplication,
                                   file: StaticString = #filePath, line: UInt = #line) {
        let chave = confirmo.switches.firstMatch
        XCTAssertTrue(chave.waitForExistence(timeout: 5), "a linha do Confirmo tem o interruptor", file: file, line: line)
        // O rodapé preso começa no respiro de cima dele (16 pt), antes da primeira linha: a frase do que falta ou o botão.
        let oQueFalta = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Para enviar'")).firstMatch
        let enviar = app.buttons["busca-enviar-chamadas"]
        func faixa() -> (topo: CGFloat, base: CGFloat) {
            var livre = faixaLivre(em: app, file: file, line: line)
            // A pílula "Ok" acima do teclado numérico ocupa 60 pt.
            let teclado = app.keyboards.firstMatch
            if teclado.exists { livre.base = min(livre.base, teclado.frame.minY - 60) }
            for preso in [oQueFalta, enviar] where preso.exists {
                livre.base = min(livre.base, preso.frame.minY - Self.respiroDoRodape)
            }
            return livre
        }
        func inteira(_ livre: (topo: CGFloat, base: CGFloat)) -> Bool {
            chave.frame.minY >= livre.topo && chave.frame.maxY <= livre.base
        }
        for _ in 0..<12 {
            let parou = esperarParar(chave)
            let livre = faixa()
            if inteira(livre) {
                XCTAssertTrue(parou, "a chave do Confirmo parou antes de ser medida", file: file, line: line)
                return
            }
            // Arraste medido e segurado no fim, pela margem: sem embalo, e sem fechar o teclado.
            let meio = (livre.topo + livre.base) / 2
            let distancia = meio - chave.frame.midY
            let passo = (distancia < 0 ? -1 : 1) * min(80, max(20, abs(distancia)))
            let de = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 6, dy: meio - passo / 2))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: passo)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        }
        XCTAssertTrue(esperarParar(chave), "a chave do Confirmo parou antes de ser medida", file: file, line: line)
        let livre = faixa()
        XCTAssertTrue(inteira(livre), "a chave do Confirmo não coube inteira entre o cabeçalho e o rodapé: "
                      + "chave \(chave.frame), faixa livre de \(livre.topo) a \(livre.base)", file: file, line: line)
    }

    /// Em AX5 os filtros ocupam a tela e a lista fica abaixo: rola até o elemento aparecer.
    private func procurar(_ elemento: XCUIElement, em app: XCUIApplication, paraBaixo: Bool = true) -> Bool {
        for _ in 0..<12 {
            let teclado = app.keyboards.firstMatch
            let livreDoTeclado = !paraBaixo || !teclado.exists || elemento.frame.maxY < teclado.frame.minY - 60
            if elemento.exists && elemento.isHittable && livreDoTeclado { return true }
            if paraBaixo {
                if teclado.exists {
                    let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
                    de.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)))
                } else {
                    app.swipeUp()
                }
            } else {
                app.swipeDown()
            }
        }
        return elemento.exists
    }

    private func capturar(ax5: Bool) {
        let sufixo = ax5 ? "ax5" : "padrao"
        let app = abrir(cenario + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        abrirABusca(app)
        buscar(app)
        let primeiraPessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'")).firstMatch
        XCTAssertTrue(primeiraPessoa.waitForExistence(timeout: 15) || procurar(primeiraPessoa, em: app), "a busca traz profissionais")
        salvar(app, "busca-com-resultados-\(sufixo)")

        // Outro serviço: ninguém oferece, a busca fica vazia e oferece "Publicar para todos".
        let servico = app.buttons["busca-servico"]
        XCTAssertTrue(procurar(servico, em: app, paraBaixo: false), "o filtro de serviço aparece")
        servico.tap()
        // Espera a opção no menu do seletor, sem perguntar isHittable a cada botão enquanto ele abre: no dublê todos
        // oferecem Garçom (o selecionado), e "Bartender" só existe no menu.
        let outroServico = app.collectionViews.buttons["Bartender"]
        // Em ordem alfabética e na letra máxima, ele fica abaixo do que o menu mostra de uma vez.
        XCTAssertTrue(app.collectionViews.buttons.firstMatch.waitForExistence(timeout: 10), "o seletor de serviço abre")
        for _ in 0..<6 where !(outroServico.exists && outroServico.isHittable) { app.collectionViews.firstMatch.swipeUp() }
        XCTAssertTrue(outroServico.exists, "o seletor de serviço lista o catálogo")
        outroServico.tap()
        buscar(app)
        let vazia = app.descendants(matching: .any)["busca-vazia"]
        XCTAssertTrue(vazia.waitForExistence(timeout: 15) || procurar(vazia, em: app), "sem ninguém, a busca fica vazia")
        salvar(app, "busca-vazia-\(sufixo)")
    }

    /// O campo Serviço tem cara de botão inteiro: abre com o toque no lado direito, longe da palavra, e a lista vem em
    /// ordem alfabética.
    func testCampoServicoAbreEmQualquerPontoComAListaEmOrdem() {
        let app = abrir(cenario)
        abrirABusca(app)
        let servico = app.buttons["busca-servico"]
        XCTAssertTrue(procurar(servico, em: app, paraBaixo: false), "o filtro de serviço aparece")
        let janela = app.windows.firstMatch.frame
        XCTAssertGreaterThan(servico.frame.width, janela.width * 0.8, "o campo inteiro é o botão")
        servico.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()

        let opcoes = app.collectionViews.buttons
        XCTAssertTrue(opcoes["Bartender"].waitForExistence(timeout: 10), "o toque na direita abre a lista")
        let nomes = opcoes.allElementsBoundByIndex.map(\.label).filter { $0 != "Escolha um serviço" }
        XCTAssertGreaterThan(nomes.count, 2)
        XCTAssertEqual(nomes, nomes.sorted { $0.localizedStandardCompare($1) == .orderedAscending })
        opcoes["Bartender"].tap()
        XCTAssertEqual(servico.value as? String, "Bartender")
    }

    func testCapturaPadrao() { capturar(ax5: false) }
    func testCapturaAX5() { capturar(ax5: true) }

    // MARK: Termos 1.1 pendentes (contrato 0.2.90), cenário `busca-com-termos-pendentes`

    /// A conta ainda não aceitou os Termos 1.1: a busca pede o aceite e, depois dele, a mesma busca traz gente.
    private func aceitarOsTermosERepetirABusca(ax5: Bool) {
        let sufixo = ax5 ? "ax5" : "padrao"
        let app = abrir(["-FRILA_SCENARIO", "busca-com-termos-pendentes"]
                        + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        abrirABusca(app)
        buscar(app)

        let aceitar = app.buttons["aceite-termos-aceitar"]
        XCTAssertTrue(aceitar.waitForExistence(timeout: 15) || procurar(aceitar, em: app), "sem os Termos 1.1, a busca pede o aceite")
        XCTAssertTrue(app.descendants(matching: .any)["aceite-termos-link"].exists, "o aceite leva aos Termos de Uso")
        // A versão aceita cobre os Termos 1.2 e a Política 1.3: a Política também está na tela (revisão do #800).
        XCTAssertTrue(app.descendants(matching: .any)["aceite-politica-link"].exists, "o aceite leva à Política de Privacidade")
        XCTAssertTrue(app.staticTexts["aceite-termos-titulo"].label.contains("Política de Privacidade"),
                      "a frase do topo cita os Termos e a Política")
        let selecoes = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'selecionar-profissional-'"))
        XCTAssertEqual(selecoes.count, 0, "antes do aceite a busca não traz ninguém")
        // Em AX5 os filtros ocupam a tela: a captura sai depois de rolar até o aceite.
        XCTAssertTrue(procurar(aceitar, em: app), "o botão Aceitar fica alcançável")
        salvar(app, "busca-termos-pendentes-\(sufixo)")

        aceitar.tap()
        let primeira = selecoes.firstMatch
        XCTAssertTrue(primeira.waitForExistence(timeout: 15) || procurar(primeira, em: app),
                      "depois do aceite, a mesma busca traz profissionais")
        XCTAssertFalse(app.buttons["aceite-termos-aceitar"].exists, "com o aceite feito, o pedido some")
        XCTAssertTrue(procurar(primeira, em: app), "o primeiro cartão fica alcançável")
        salvar(app, "busca-depois-do-aceite-\(sufixo)")
    }

    func testTermosPendentesPedeOAceiteEABuscaPassa() { aceitarOsTermosERepetirABusca(ax5: false) }
    func testTermosPendentesAX5() { aceitarOsTermosERepetirABusca(ax5: true) }
}
