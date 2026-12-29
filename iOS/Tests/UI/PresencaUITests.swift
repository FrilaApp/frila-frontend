import XCTest

/// Check-in e check-out (#17) pela tela real, com o GPS simulado do esquema Local
/// (`-FRILA_LOCALIZACAO`): lista -> candidatura -> Meus turnos -> Meu turno -> presença.
@MainActor
final class PresencaUITests: XCTestCase {
    /// O turno da candidatura já em andamento: antes do início não há check-out.
    private static let jaComecou = "-FRILA_TURNO_JA_COMECOU"

    private func abrirMeuTurno(localizacao: String = "perto", cenario: String = "success", argumentos: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_LOCALIZACAO", localizacao] + argumentos
        app.launch()
        _ = app.wait(for: .runningForeground, timeout: Espera.aparecer)
        let primeira = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        tocar(primeira)
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: Espera.aparecer))
        let candidatar = app.buttons["candidatar"]
        tocar(candidatar)
        XCTAssertTrue(app.descendants(matching: .any)["resultado-confirmada"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons["voltar-para-lista"])
        let meusTurnos = app.tabBars.buttons["Meus turnos"]
        tocar(meusTurnos)
        let turno = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch
        tocar(turno)
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    /// Toca em "Fazer check-in" e passa pela explicação que antecede o pedido de permissão.
    private func fazerCheckinComPermissao(_ app: XCUIApplication) {
        let fazerCheckin = app.buttons["fazer-checkin"]
        tocar(fazerCheckin)
        XCTAssertTrue(app.descendants(matching: .any)["explicacao-localizacao"].waitForExistence(timeout: Espera.aparecer), "a explicação vem antes do pedido de permissão")
        tocar(app.buttons["permitir-localizacao"])
    }

    /// "Fazer check-out" pergunta antes: encerrar o turno não tem volta.
    private func confirmarCheckout(_ app: XCUIApplication) {
        tocar(app.buttons["fazer-checkout"])
        tocar(app.alerts.buttons["Confirmar check-out"])
    }

    func testCheckoutPedeConfirmacao() { conferirAPerguntaDoCheckout([]) }

    func testCheckoutPedeConfirmacaoEmAX5() {
        conferirAPerguntaDoCheckout(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    private func conferirAPerguntaDoCheckout(_ argumentos: [String]) {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou] + argumentos)
        fazerCheckinComPermissao(app)
        let botao = app.buttons["fazer-checkout"]
        let pergunta = app.alerts["Fazer o check-out agora?"]
        let registrado = app.descendants(matching: .any)["checkout-situacao"]

        tocar(botao)
        XCTAssertTrue(pergunta.waitForExistence(timeout: Espera.aparecer), "o primeiro toque só pergunta")
        XCTAssertFalse(registrado.exists)
        tocar(pergunta.buttons["Voltar"])
        XCTAssertTrue(pergunta.waitForNonExistence(timeout: 5))
        XCTAssertFalse(registrado.waitForExistence(timeout: 2), "Voltar não encerra")

        tocar(botao)
        tocar(pergunta.buttons["Confirmar check-out"])
        XCTAssertTrue(registrado.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(botao.exists)
    }

    func testCheckinA150MetrosFicaVerificadoEOCheckoutRegistraASaida() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou])
        fazerCheckinComPermissao(app)

        let checkin = app.descendants(matching: .any)["checkin-situacao"]
        XCTAssertTrue(checkin.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(checkin.label.contains("Check-in verificado"), checkin.label)
        XCTAssertTrue(checkin.label.contains("150 m"), checkin.label)
        XCTAssertFalse(app.buttons["fazer-checkin"].exists)

        confirmarCheckout(app)
        let checkout = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(checkout.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(checkout.label.contains("Check-out registrado"), checkout.label)
        XCTAssertTrue(checkout.label.contains("150 m"), checkout.label)
        XCTAssertFalse(app.buttons["fazer-checkout"].exists)
    }

    /// RN07: com presença verificada e check-out feito antes do fim previsto, a tela diz quando a
    /// avaliação libera e não mostra o cartão. O relógio do dublê é o do aparelho: a vaga do cenário
    /// `success` termina no futuro, então este é o caso "antes do fim". O caso "depois do fim" está em
    /// `AvaliacaoUITests.testTurnoEncerradoMostraOCartaoENaoOAvisoDeEspera`.
    func testCheckoutAntesDoFimAvisaQuandoAAvaliacaoLiberaESemCartao() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou])
        fazerCheckinComPermissao(app)
        confirmarCheckout(app)
        let checkout = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(checkout.waitForExistence(timeout: Espera.aparecer))

        let aviso = app.descendants(matching: .any)["aviso-avaliacao-libera"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer), "antes do fim, o aviso de espera ocupa o lugar do cartão")
        XCTAssertTrue(aviso.label.contains("A avaliação libera "), aviso.label)
        XCTAssertFalse(app.descendants(matching: .any)["cartao-avaliacao-turno"].exists)
        XCTAssertFalse(app.buttons["Avaliar turno"].exists)
    }

    /// Quem chega antes faz o check-in, e a saída só aparece quando o turno começa (o servidor recusa antes disso).
    private func semCheckoutAntesDoInicio(ax5: Bool) {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        fazerCheckinComPermissao(app)
        let checkin = app.descendants(matching: .any)["checkin-situacao"]
        XCTAssertTrue(checkin.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(checkin.label.contains("Check-in verificado"), checkin.label)
        // A etapa volta à parada depois do envio: é quando o botão apareceria.
        XCTAssertFalse(app.buttons["fazer-checkout"].waitForExistence(timeout: 3), "o turno começa em 30 minutos: ainda não há saída")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "saida-antes-do-inicio\(ax5 ? "-ax5" : "")"
        captura.lifetime = .keepAlways
        add(captura)
    }

    func testAntesDoInicioNaoHaCheckout() { semCheckoutAntesDoInicio(ax5: false) }
    func testAntesDoInicioNaoHaCheckoutEmAX5() { semCheckoutAntesDoInicio(ax5: true) }

    func testCheckoutA150MetrosRegistraASaidaComADistancia() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou])
        fazerCheckinComPermissao(app)

        confirmarCheckout(app)

        let checkout = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(checkout.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(checkout.label.contains("Check-out registrado"), checkout.label)
        XCTAssertTrue(checkout.label.contains("150 m"), checkout.label)
        XCTAssertFalse(app.buttons["fazer-checkout"].exists)
    }

    func testCheckinA350MetrosOfereceOManualQueFicaAguardandoConfirmacao() {
        let app = abrirMeuTurno(localizacao: "longe", argumentos: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        fazerCheckinComPermissao(app)

        XCTAssertTrue(app.descendants(matching: .any)["sem-gps"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.descendants(matching: .any)["checkin-situacao"].exists, "a 350 m nada é registrado sem a pessoa pedir")
        let manual = app.buttons["registro-manual"]
        XCTAssertTrue(app.buttons["tentar-gps"].exists)
        // Em AX5 o botão ocupa mais de um terço da tela e o meio dele pode ficar sob a barra de navegação: rola até ele
        // aparecer inteiro abaixo da barra antes de tocar.
        XCTAssertTrue(manual.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<4 where manual.frame.minY < 130 { app.swipeDown() }
        tocar(manual)

        let checkin = app.descendants(matching: .any)["checkin-situacao"]
        XCTAssertTrue(checkin.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(checkin.label.contains("Aguardando a confirmação da casa"), checkin.label)
    }

    func testPermissaoNegadaOfereceOManualEOsAjustes() {
        let app = abrirMeuTurno(localizacao: "negada")
        fazerCheckinComPermissao(app)

        XCTAssertTrue(app.descendants(matching: .any)["sem-gps"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["abrir-ajustes"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.buttons["registro-manual"].exists)
        tocar(app.buttons["cancelar-presenca"])
        XCTAssertTrue(app.buttons["fazer-checkin"].waitForExistence(timeout: Espera.aparecer), "desistir devolve o botão de check-in")
    }

    /// A11: quem só concedeu a localização aproximada é avisado de que a precisa mede os 200 m.
    func testLocalizacaoAproximadaPedeAPrecisaEAvisaAntesDoProximoToque() {
        let app = abrirMeuTurno(localizacao: "aproximada")
        XCTAssertFalse(app.descendants(matching: .any)["aviso-precisao-desligada"].exists, "sem permissão decidida, não há o que avisar")
        fazerCheckinComPermissao(app)

        XCTAssertTrue(app.descendants(matching: .any)["sem-gps"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["abrir-ajustes"].exists)
        XCTAssertTrue(app.buttons["registro-manual"].exists)
        tocar(app.buttons["cancelar-presenca"])

        XCTAssertTrue(app.buttons["fazer-checkin"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["aviso-precisao-desligada"].waitForExistence(timeout: Espera.aparecer), "com a aproximada, o aviso vem antes do toque")
        XCTAssertTrue(app.descendants(matching: .any)["abrir-ajustes"].exists)
    }

    func testBotaoEstouACaminhoApareceTocaEMostraAviso() {
        let app = abrirMeuTurno(cenario: "a-caminho")
        let botaoACaminho = app.buttons["botao-a-caminho"]
        XCTAssertTrue(botaoACaminho.waitForExistence(timeout: Espera.aparecer), "o botão Estou a caminho deve aparecer na janela permitida")
        salvarCaptura(app.screenshot(), nome: "a-caminho-padrao.png")
        tocar(botaoACaminho)

        let situacaoACaminho = app.descendants(matching: .any)["a-caminho-situacao"]
        XCTAssertTrue(situacaoACaminho.waitForExistence(timeout: Espera.aparecer), "o estado do aviso a caminho deve ser exibido após o toque")
        XCTAssertTrue(situacaoACaminho.label.contains("Você avisou que está a caminho"), situacaoACaminho.label)
        XCTAssertFalse(app.buttons["botao-a-caminho"].exists, "o botão Estou a caminho deve sumir após o envio")
        salvarCaptura(app.screenshot(), nome: "a-caminho-enviado-padrao.png")
    }

    /// LOJA-M2: Quando o turno começa a mais de 60 min, o check-in não fica disponível e
    /// a tela exibe o aviso informativo de abertura antecipada.
    func testTurnoComMaisDe60MinutosNaoOfereceCheckinEMostraAviso() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-confirmado-perto", "-FRILA_LOCALIZACAO", "perto", "-FRILA_CACHE_VAZIO_UI_TEST"]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let meusTurnos = app.tabBars.buttons["Meus turnos"]
        XCTAssertTrue(meusTurnos.waitForExistence(timeout: Espera.aparecer))
        tocar(meusTurnos)
        let turno = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch
        XCTAssertTrue(turno.waitForExistence(timeout: Espera.aparecer))
        tocar(turno)
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: Espera.aparecer))

        XCTAssertFalse(app.buttons["fazer-checkin"].exists, "botão de check-in não deve aparecer antes de 60 min do turno")
        let aviso = app.descendants(matching: .any)["aviso-checkin-antecipado"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer), "aviso de check-in abre 1 hora antes deve ser exibido")
    }

    func testBotaoEstouACaminhoEmAX5() {
        let app = abrirMeuTurno(cenario: "a-caminho", argumentos: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let botaoACaminho = app.buttons["botao-a-caminho"]
        XCTAssertTrue(botaoACaminho.waitForExistence(timeout: Espera.aparecer), "o botão Estou a caminho deve aparecer na janela permitida em AX5")
        salvarCaptura(app.screenshot(), nome: "a-caminho-ax5.png")
        tocar(botaoACaminho)

        let situacaoACaminho = app.descendants(matching: .any)["a-caminho-situacao"]
        XCTAssertTrue(situacaoACaminho.waitForExistence(timeout: Espera.aparecer), "o estado do aviso a caminho deve ser exibido após o toque em AX5")
        salvarCaptura(app.screenshot(), nome: "a-caminho-enviado-ax5.png")
    }

    /// R8b, item 9a: em texto grande a explicação da localização ocupa mais de uma tela e, quando some depois do "Continuar",
    /// a página ficava onde estava, com a confirmação e o botão de check-out acima da tela. Depois do check-in, os dois
    /// têm de estar na tela sem rolar, entre a barra de navegação e a barra de abas.
    func testEmAX5DepoisDoCheckinAConfirmacaoEOCheckoutEstaoNaTelaSemRolar() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou, "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        fazerCheckinComPermissao(app)

        let checkin = app.descendants(matching: .any)["checkin-situacao"]
        XCTAssertTrue(checkin.waitForExistence(timeout: Espera.aparecer))
        let checkout = app.buttons["fazer-checkout"]
        XCTAssertTrue(checkout.waitForExistence(timeout: Espera.aparecer))
        // Folga para a rolagem que acompanha o fim da explicação terminar.
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))

        let topo = app.navigationBars.firstMatch.frame.maxY
        let base = app.tabBars.firstMatch.frame.minY
        let confirmacao = checkin.frame
        let botao = checkout.frame
        // A conta é a da própria tela: num aparelho pequeno, com a letra no máximo, os dois não cabem juntos.
        let soma = confirmacao.height + (botao.minY - confirmacao.maxY) + botao.height
        let cabem = soma <= base - topo
        print("MEDIDA checkout: area=\(topo)..\(base) confirmacao=\(confirmacao.minY)..\(confirmacao.maxY) botao=\(botao.minY)..\(botao.maxY) soma=\(soma) cabem=\(cabem)")
        salvarAnexo(app, "checkout-depois-do-checkin-ax5")

        func conferirInteiro(_ elemento: XCUIElement, _ nome: String) {
            let quadro = elemento.frame
            XCTAssertTrue(elemento.isHittable, "\(nome) deve estar na tela")
            XCTAssertGreaterThanOrEqual(quadro.minY, topo - 1, "\(nome) não pode ficar acima da barra de navegação (\(quadro))")
            XCTAssertLessThanOrEqual(quadro.maxY, base + 1, "\(nome) não pode ficar sob a barra de abas (\(quadro))")
        }

        // O botão vem inteiro, sem rolar, em qualquer aparelho.
        conferirInteiro(checkout, "o botão de check-out")
        if cabem {
            conferirInteiro(checkin, "a confirmação do check-in")
        } else {
            XCTAssertTrue(checkin.isHittable, "a confirmação aparece acima do botão")
            XCTAssertLessThanOrEqual(confirmacao.maxY, botao.minY, "e termina antes dele")
            // A hora está na primeira metade do texto: com mais de um terço escondido no topo, ela sumiria.
            XCTAssertLessThanOrEqual(topo - confirmacao.minY, confirmacao.height / 3, "a hora do check-in fica à vista (\(confirmacao))")
            // Rolando para cima, a confirmação aparece inteira.
            let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: topo - confirmacao.minY + 16)),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
            conferirInteiro(checkin, "a confirmação do check-in, depois de rolar")
            salvarAnexo(app, "checkout-confirmacao-inteira-ax5")
        }
    }

    func testAbrirNoMapaDoTurnoConfirmadoAbreOMapas() {
        let app = abrirMeuTurno(localizacao: "perto")
        let botao = app.buttons["botao-abrir-no-mapa"]
        XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<8 where !(botao.isHittable && botao.frame.maxY <= app.tabBars.firstMatch.frame.minY) { app.swipeUp(velocity: .slow) }
        salvarAnexo(app, "abrir-no-mapa-turno-confirmado")
        let mapas = XCUIApplication(bundleIdentifier: "com.apple.Maps")
        mapas.terminate()
        botao.tap()
        XCTAssertTrue(mapas.wait(for: .runningForeground, timeout: 15), "o toque abre o Mapas")
        mapas.terminate()
    }

    private func salvarAnexo(_ app: XCUIApplication, _ nome: String) {
        let anexo = XCTAttachment(screenshot: app.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    private func salvarCaptura(_ screenshot: XCUIScreenshot, nome: String) {
        let anexo = XCTAttachment(screenshot: screenshot)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)

        let pasta = "/Users/cauecarneiro/Documents/Projetos/Apps/.workers/missoes/capturas/2026-10-16-a-caminho"
        try? FileManager.default.createDirectory(atPath: pasta, withIntermediateDirectories: true)
        try? screenshot.pngRepresentation.write(to: URL(fileURLWithPath: "\(pasta)/\(nome)"))
    }

    // MARK: Saída na fila (sem internet)

    func testSaidaNaFilaNaoConcluiOTurnoEARecusaTardiaEExplicada() { conferirSaidaRecusada([]) }

    func testSaidaNaFilaNaoConcluiOTurnoEARecusaTardiaEExplicadaEmAX5() {
        conferirSaidaRecusada(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    func testSaidaNaFilaSoConcluiOTurnoQuandoOServidorAceita() { conferirSaidaAceita([]) }

    func testSaidaNaFilaSoConcluiOTurnoQuandoOServidorAceitaEmAX5() {
        conferirSaidaAceita(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    /// Aceita com a resposta perdida e reenviada tarde: o turno lido já traz a saída, e a recusa não aparece.
    func testSaidaAceitaComRespostaPerdidaNaoMostraRecusa() {
        let app = sairSemRede("perdida", [])
        sairEVoltar(app)

        let concluido = expectation(for: NSPredicate(format: "label == 'Concluído'"), evaluatedWith: selo(app))
        wait(for: [concluido], timeout: Espera.aparecer)
        XCTAssertFalse(app.descendants(matching: .any)["aviso-acao-recusada-checkout"].firstMatch
            .waitForExistence(timeout: 3), "a tela não diz que o check-out não foi registrado")
    }

    /// Faz o check-in, marca a saída sem rede e confere que o turno ainda não é "Concluído".
    private func sairSemRede(_ destino: String, _ argumentos: [String]) -> XCUIApplication {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [Self.jaComecou, "-FRILA_CACHE_VAZIO_UI_TEST",
                                                                  "-FRILA_SAIDA_NA_FILA", destino] + argumentos)
        fazerCheckinComPermissao(app)
        confirmarCheckout(app)
        let saida = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(saida.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(saida.label.contains("guardado neste aparelho"), saida.label)
        XCTAssertTrue(saida.label.contains("precisa chegar ao Frila até as "), saida.label)
        anexar(app, "saida-guardada", saida)
        XCTAssertNotEqual(selo(app).label, "Concluído", "a saída ainda não chegou ao servidor")
        return app
    }

    private func selo(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["selo-do-turno"].firstMatch
    }

    /// Sai para a tela de início e volta: é quando a conexão volta e a fila sai.
    private func sairEVoltar(_ app: XCUIApplication) {
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 1.5)
        app.activate()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15))
    }

    private func conferirSaidaRecusada(_ argumentos: [String]) {
        let app = sairSemRede("recusa", argumentos)
        sairEVoltar(app)

        let recusa = app.descendants(matching: .any)["aviso-acao-recusada-checkout"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer), "a recusa aparece com a tela aberta")
        XCTAssertNotEqual(selo(app).label, "Concluído")

        // Ao reabrir o turno, a explicação continua lá.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        tocar(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch)
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer), "a recusa continua ao reabrir")
        XCTAssertNotEqual(selo(app).label, "Concluído")
    }

    private func conferirSaidaAceita(_ argumentos: [String]) {
        let app = sairSemRede("aceita", argumentos)
        sairEVoltar(app)

        let concluido = expectation(for: NSPredicate(format: "label == 'Concluído'"), evaluatedWith: selo(app))
        wait(for: [concluido], timeout: Espera.aparecer)
        let saida = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(saida.label.contains("Check-out registrado"), saida.label)
        XCTAssertFalse(saida.label.contains("Abra o app"), "o aviso do prazo some com a saída aceita: \(saida.label)")
        anexar(app, "saida-aceita", saida)
    }

    /// Fotografa o aviso. Com a letra no máximo ele passa da tela: rola até o fim dele, como a pessoa faz, e fotografa o resto.
    private func anexar(_ app: XCUIApplication, _ nome: String, _ elemento: XCUIElement) {
        func fotografar(_ nome: String) {
            let anexo = XCTAttachment(screenshot: app.screenshot())
            anexo.name = nome
            anexo.lifetime = .keepAlways
            add(anexo)
        }
        trazerParaAJanela(elemento, em: app)
        fotografar(nome)
        let base = app.tabBars.firstMatch.frame.minY
        guard elemento.frame.maxY > base else { return }
        for _ in 0..<8 where elemento.frame.maxY > base {
            let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: -160)),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        XCTAssertLessThanOrEqual(elemento.frame.maxY, base, "o fim do aviso vem à vista rolando")
        fotografar("\(nome)-fim")
    }

    // MARK: A janela abre com a tela aberta

    func testBotaoDeCheckinApareceSozinhoQuandoAJanelaAbre() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: ["-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_JANELA_DO_CHECKIN_EM", "45"])
        let aviso = app.descendants(matching: .any)["aviso-checkin-antecipado"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer), "a tela abre antes da janela")
        XCTAssertFalse(app.buttons["fazer-checkin"].exists)

        // Sem toque nenhum: o botão tem de vir com a tela aberta.
        XCTAssertTrue(app.buttons["fazer-checkin"].waitForExistence(timeout: 90), "o botão aparece quando a janela abre")
        XCTAssertFalse(aviso.exists)
    }

    /// Com o relógio um dia adiantado a janela já fechou e não há seção; acertado, ela volta sem toque.
    func testSecaoEscondidaPeloRelogioVoltaQuandoEleEAcertado() {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: [
            "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_JANELA_DO_CHECKIN_EM", "-4800", "-FRILA_PRESENCA_ADIANTADA_POR", "30",
        ])
        XCTAssertFalse(app.buttons["fazer-checkin"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["presenca-do-turno"].exists, "sem nada a mostrar, a seção some")

        XCTAssertTrue(app.buttons["fazer-checkin"].waitForExistence(timeout: 90), "a seção volta com o relógio acertado")
    }

    // MARK: Entrada na fila (sem internet)

    func testLimiteDaEntradaGuardadaPassaEARecusaDizPorQue() { conferirOLimiteDaEntrada([]) }

    func testLimiteDaEntradaGuardadaPassaEARecusaDizPorQueEmAX5() {
        conferirOLimiteDaEntrada(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    func testEntradaGuardadaAceitaSomeOAviso() { conferirEntradaAceita([]) }

    func testEntradaGuardadaAceitaSomeOAvisoEmAX5() {
        conferirEntradaAceita(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    func testEntradaESaidaGuardadasDizemOMesmoLimite() { conferirOsDoisGuardados([]) }

    func testEntradaESaidaGuardadasDizemOMesmoLimiteEmAX5() {
        conferirOsDoisGuardados(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    /// Turno em andamento que termina daqui a `segundos`, com o primeiro check-in sem rede.
    private func entrarSemRede(_ destino: String, segundos: Int, _ argumentos: [String]) -> (XCUIApplication, XCUIElement) {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: ["-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_ENTRADA_NA_FILA", destino,
                                                                  "-FRILA_FIM_DO_TURNO_EM", "\(segundos)"] + argumentos)
        fazerCheckinComPermissao(app)
        let entrada = app.descendants(matching: .any)["checkin-situacao"]
        XCTAssertTrue(entrada.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(entrada.label.contains("precisa chegar ao Frila até as "), entrada.label)
        return (app, entrada)
    }

    private func conferirOLimiteDaEntrada(_ argumentos: [String]) {
        let (app, entrada) = entrarSemRede("recusa", segundos: 45, argumentos)
        anexar(app, "saida-entrada-guardada", entrada)

        let venceu = expectation(for: NSPredicate(format: "label BEGINSWITH 'O prazo para enviar o check-in'"), evaluatedWith: entrada)
        wait(for: [venceu], timeout: 75)
        anexar(app, "saida-entrada-prazo-encerrado", entrada)
        let titulosAntes = textosPresenca(app)

        sairEVoltar(app)
        let recusa = app.descendants(matching: .any)["aviso-acao-recusada-checkin"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusa.label.contains("porque o prazo para enviar terminou"), recusa.label)
        XCTAssertTrue(entrada.waitForNonExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["fazer-checkin"].exists, "passado o fim do turno não há como refazer")
        anexar(app, "saida-entrada-recusada", recusa)
        conferirSemPresenca(app, "saida-entrada-sem-presenca", titulosAntes: titulosAntes)
    }

    private func conferirEntradaAceita(_ argumentos: [String]) {
        let (app, entrada) = entrarSemRede("aceita", segundos: 3 * 60 * 60, argumentos)
        sairEVoltar(app)

        let aceita = expectation(for: NSPredicate(format: "label CONTAINS 'Check-in verificado'"), evaluatedWith: entrada)
        wait(for: [aceita], timeout: Espera.aparecer)
        XCTAssertFalse(entrada.label.contains("Abra o app"), entrada.label)
        anexar(app, "saida-entrada-aceita", entrada)
    }

    private func conferirOsDoisGuardados(_ argumentos: [String]) {
        let (app, entrada) = entrarSemRede("recusa", segundos: 60, argumentos + ["-FRILA_SAIDA_NA_FILA", "aceita"])
        confirmarCheckout(app)
        let saida = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(saida.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(limite(entrada.label), limite(saida.label), "\(entrada.label) | \(saida.label)")
        anexar(app, "saida-dois-guardados-entrada", entrada)
        anexar(app, "saida-dois-guardados-saida", saida)

        let venceu = expectation(for: NSPredicate(format: "label BEGINSWITH 'O prazo para enviar o check-out'"), evaluatedWith: saida)
        wait(for: [venceu], timeout: 90)
        XCTAssertTrue(entrada.label.hasPrefix("O prazo para enviar o check-in"), entrada.label)
        anexar(app, "saida-dois-encerrados", saida)
        let titulosAntes = textosPresenca(app)

        sairEVoltar(app)
        let recusaDaEntrada = app.descendants(matching: .any)["aviso-acao-recusada-checkin"].firstMatch
        let recusaDaSaida = app.descendants(matching: .any)["aviso-acao-recusada-checkout"].firstMatch
        XCTAssertTrue(recusaDaEntrada.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusaDaSaida.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(entrada.waitForNonExistence(timeout: Espera.aparecer))
        XCTAssertFalse(saida.exists, "nenhum segue como guardado")
        XCTAssertTrue(recusaDaSaida.label.contains("porque o check-in não chegou a tempo"), recusaDaSaida.label)
        anexar(app, "saida-dois-recusados-entrada", recusaDaEntrada)
        anexar(app, "saida-dois-recusados-saida", recusaDaSaida)
        conferirSemPresenca(app, "saida-dois-sem-presenca", titulosAntes: titulosAntes)
    }

    /// Sem registro nem botão, a seção de presença some inteira, com o título.
    private func conferirSemPresenca(_ app: XCUIApplication, _ nome: String, titulosAntes: Int) {
        XCTAssertTrue(app.descendants(matching: .any)["presenca-do-turno"].waitForNonExistence(timeout: Espera.aparecer))
        // "Presença" também é um passo da linha de etapas do cartão: some exatamente o do título da seção.
        XCTAssertEqual(textosPresenca(app), titulosAntes - 1, "o título some junto")
        anexar(app, nome, app.staticTexts["Como chegar"].firstMatch)
    }

    private func textosPresenca(_ app: XCUIApplication) -> Int {
        app.staticTexts.matching(NSPredicate(format: "label == 'Presença'")).count
    }

    /// O horário depois de "até as", no texto do registro guardado.
    private func limite(_ texto: String) -> String {
        texto.components(separatedBy: "até as ").last.map { String($0.prefix(5)) } ?? texto
    }

    // MARK: Limite de envio da saída guardada

    func testLimiteDaSaidaGuardadaPassaComATelaAbertaEARecusaDizPorQue() { conferirOLimite([]) }

    func testLimiteDaSaidaGuardadaPassaComATelaAbertaEARecusaDizPorQueEmAX5() {
        conferirOLimite(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
    }

    private func conferirOLimite(_ argumentos: [String]) {
        let app = abrirMeuTurno(localizacao: "perto", argumentos: ["-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_SAIDA_NA_FILA", "recusa",
                                                                  "-FRILA_LIMITE_DO_CHECKOUT_EM", "45"] + argumentos)
        confirmarCheckout(app)
        // A primeira leitura da localização desta sessão pede a permissão.
        if app.buttons["permitir-localizacao"].waitForExistence(timeout: 3) { tocar(app.buttons["permitir-localizacao"]) }
        let saida = app.descendants(matching: .any)["checkout-situacao"]
        XCTAssertTrue(saida.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(saida.label.contains("precisa chegar ao Frila até as "), saida.label)

        let venceu = expectation(for: NSPredicate(format: "label BEGINSWITH 'O prazo para enviar o check-out'"), evaluatedWith: saida)
        wait(for: [venceu], timeout: 75)
        anexar(app, "saida-prazo-encerrado", saida)

        sairEVoltar(app)
        let recusa = app.descendants(matching: .any)["aviso-acao-recusada-checkout"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusa.label.contains("porque o prazo para enviar terminou"), recusa.label)
        XCTAssertTrue(saida.waitForNonExistence(timeout: Espera.aparecer), "a saída recusada não segue como guardada")
        XCTAssertFalse(app.buttons["fazer-checkout"].exists, "passado o limite não há como refazer")
        anexar(app, "saida-recusada-pelo-prazo", recusa)
    }
}
