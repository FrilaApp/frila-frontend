import XCTest

/// Bloquear com turno já confirmado: a folha diz que o turno continua de pé e deixa cancelar ali mesmo.
@MainActor
final class BloqueioComTurnoConfirmadoUITests: XCTestCase {
    private let turnoDoProfissional = "23000000-0000-0000-0000-000000000001"
    private let turnoDaCasa = "82000000-0000-0000-0000-000000000001"
    private let posicaoDaCasa = "82000000-0000-0000-0000-000000000002"

    private func abrirMeuTurno(_ cenario: String, argumentos: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_ACEITE_DO_BLOQUEIO"] + argumentos
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.tabBars.buttons["Meus turnos"])
        let cartao = app.buttons["meu-turno-\(turnoDoProfissional)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        tocar(cartao)
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func abrirTurnoDaCasa() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", "painel-contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_ACEITE_DO_BLOQUEIO",
            "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR",
        ]
        app.launch()
        let vaga = app.buttons["vaga-contratante-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let acompanhar = app.buttons["acompanhar-turno-\(turnoDaCasa)"]
        rolarAte(acompanhar, em: app)
        tocar(acompanhar)
        XCTAssertTrue(app.descendants(matching: .any)["turno-do-contratante"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    /// Arrasta a tela até o elemento ficar na metade de cima a baixo da janela, longe da barra e do rodapé.
    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 20) {
        let janela = app.windows.firstMatch.frame
        for _ in 0..<tentativas {
            if elemento.exists, elemento.isHittable, elemento.frame.minY > janela.height * 0.15, elemento.frame.maxY < janela.height * 0.85 {
                return
            }
            let paraBaixo = !elemento.exists || elemento.frame.midY > janela.midY
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: paraBaixo ? 0.7 : 0.4))
            let ate = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: paraBaixo ? 0.4 : 0.7))
            de.press(forDuration: 0.05, thenDragTo: ate)
        }
    }

    private func pedirBloqueio(_ app: XCUIApplication, botao: String) {
        let bloquear = app.buttons[botao]
        rolarAte(bloquear, em: app)
        tocar(bloquear)
        XCTAssertTrue(app.staticTexts["efeito-bloqueio"].waitForExistence(timeout: Espera.aparecer), "abre a folha, e não o alerta")
        XCTAssertFalse(app.alerts.firstMatch.exists)
    }

    private func capturar(_ nome: String, em app: XCUIApplication) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    private func cancelar(_ app: XCUIApplication, motivo: String) {
        XCTAssertTrue(app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch.waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons[motivo])
        let confirmar = app.buttons["confirmar-cancelamento"]
        esperarHabilitado(confirmar, true)
        tocar(confirmar)
        XCTAssertTrue(app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch.waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons["fechar-cancelamento"])
    }

    func testProfissionalVeOAvisoECancelaAliMesmo() {
        let app = abrirMeuTurno("turno-confirmado-longe")
        pedirBloqueio(app, botao: "bloquear")

        let aviso = app.staticTexts["turno-no-bloqueio-\(turnoDoProfissional)"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.hasPrefix("Você tem um turno confirmado com esta casa: "), aviso.label)
        XCTAssertTrue(aviso.label.contains("Ele continua valendo e acontece normalmente"), aviso.label)
        XCTAssertNotNil(aviso.label.range(of: #"\d\d/\d\d, \d\d:\d\d às"#, options: .regularExpression), "com a data: \(aviso.label)")
        let como = app.staticTexts["como-cancelar"]
        XCTAssertTrue(como.label.contains(#"toque em "Cancelar turno", aqui ou na tela do turno"#), como.label)
        XCTAssertTrue(como.label.contains("peça a revisão da falta em suporte@frilabr.com"), como.label)
        capturar("bloqueio-com-turno-profissional", em: app)

        let botao = app.buttons["cancelar-turno-no-bloqueio-\(turnoDoProfissional)"]
        XCTAssertEqual(botao.label, "Cancelar turno")
        XCTAssertAlvoMinimo(botao.frame.height)
        tocar(botao)
        cancelar(app, motivo: "motivo-imprevistoPessoal")

        XCTAssertTrue(aviso.waitForNonExistence(timeout: Espera.aparecer), "o turno cancelado sai do aviso")
        XCTAssertFalse(como.exists)
        capturar("bloqueio-depois-de-cancelar", em: app)
        tocar(app.buttons["confirmar-bloqueio"])
        XCTAssertTrue(app.staticTexts["efeito-bloqueio"].waitForNonExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.staticTexts["etiqueta-bloqueio-turno"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno cancelado", "a tela do turno soube do cancelamento")
    }

    func testProfissionalPodeVoltarSemBloquear() {
        let app = abrirMeuTurno("turno-confirmado-longe")
        pedirBloqueio(app, botao: "bloquear")
        let bloquear = app.buttons["confirmar-bloqueio"]
        XCTAssertLessThan(bloquear.frame.minY, app.buttons["nao-bloquear"].frame.minY, "Bloquear é o botão principal, em cima")
        capturar("bloqueio-com-turno-botoes", em: app)
        tocar(app.buttons["nao-bloquear"])

        XCTAssertTrue(app.staticTexts["efeito-bloqueio"].waitForNonExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.buttons["bloquear"].isEnabled)
        XCTAssertFalse(app.staticTexts["etiqueta-bloqueio-turno"].exists)
    }

    /// A tela do turno já tem o cancelamento na fila: a folha não oferece cancelar outra vez, nem manda tocar no botão.
    func testComCancelamentoNaFilaNaoOfereceCancelarDeNovo() {
        let app = abrirMeuTurno("cancelar-sem-rede")
        let naTela = app.buttons["cancelar-turno"]
        rolarAte(naTela, em: app)
        tocar(naTela)
        cancelar(app, motivo: "motivo-deslocamento")
        pedirBloqueio(app, botao: "bloquear")

        XCTAssertTrue(app.staticTexts["turno-no-bloqueio-\(turnoDoProfissional)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["cancelar-turno-no-bloqueio-\(turnoDoProfissional)"].exists)
        XCTAssertFalse(app.staticTexts["como-cancelar"].exists, "sem botão, sem a frase que manda tocar nele")
        capturar("bloqueio-sem-botao", em: app)
    }

    func testAvisoComALetraMaximaRolaAteOsBotoes() {
        let app = abrirMeuTurno(
            "turno-confirmado-perto",
            argumentos: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        )
        pedirBloqueio(app, botao: "bloquear")
        capturar("bloqueio-com-turno-ax5-topo", em: app)

        let botaoCancelar = app.buttons["cancelar-turno-no-bloqueio-\(turnoDoProfissional)"]
        rolarAte(botaoCancelar, em: app)
        let janela = app.windows.firstMatch.frame
        XCTAssertTrue(janela.contains(botaoCancelar.frame), "o cancelar fica inteiro na tela: \(botaoCancelar.frame)")
        capturar("bloqueio-com-turno-ax5-cancelar", em: app)
        let confirmar = app.buttons["confirmar-bloqueio"]
        rolarAte(confirmar, em: app)
        XCTAssertTrue(janela.contains(confirmar.frame), "o bloquear fica inteiro na tela: \(confirmar.frame)")
        capturar("bloqueio-com-turno-ax5-botoes", em: app)
    }

    func testCasaVeOAvisoECancelaSoEstaPosicao() {
        let app = abrirTurnoDaCasa()
        pedirBloqueio(app, botao: "bloquear-\(posicaoDaCasa)")

        let aviso = app.staticTexts["turno-no-bloqueio-\(turnoDaCasa)"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.hasPrefix("Este profissional tem um turno confirmado na casa "), aviso.label)
        let como = app.staticTexts["como-cancelar"]
        XCTAssertTrue(como.label.contains(#"toque em "Cancelar posição", aqui ou na tela do turno"#), como.label)
        capturar("bloqueio-com-turno-casa", em: app)

        let botao = app.buttons["cancelar-turno-no-bloqueio-\(turnoDaCasa)"]
        XCTAssertEqual(botao.label, "Cancelar posição")
        tocar(botao)
        cancelar(app, motivo: "motivo-mudancaDePlanos")

        XCTAssertTrue(aviso.waitForNonExistence(timeout: Espera.aparecer))
        tocar(app.buttons["confirmar-bloqueio"])
        XCTAssertTrue(app.staticTexts["efeito-bloqueio"].waitForNonExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.staticTexts["posicao-cancelada-\(turnoDaCasa)"].waitForExistence(timeout: Espera.aparecer))
    }
}
