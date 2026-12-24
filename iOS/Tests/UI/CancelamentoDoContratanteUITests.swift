import XCTest

/// Cancelamento com motivo pelo contratante (#20), contra o dublê: a posição no painel do turno e a
/// vaga em Minhas vagas, com as listas atualizadas sem reiniciar o app.
@MainActor
final class CancelamentoDoContratanteUITests: XCTestCase {
    private let turnoID = "82000000-0000-0000-0000-000000000001"
    private let posicaoID = "82000000-0000-0000-0000-000000000002"
    private let vagaID = "40000000-0000-0000-0000-000000000001"

    private func abrir(_ extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "painel-contratante", "-FRILA_PRESENCA_PENDENTE", "-FRILA_CACHE_VAZIO_UI_TEST"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func tocarRolando(_ elemento: XCUIElement, em app: XCUIApplication) {
        XCTAssertTrue(elemento.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<10 where !elemento.isHittable { app.swipeUp(velocity: .slow) }
        tocar(elemento)
    }

    private func salvarCaptura(_ screenshot: XCUIScreenshot, nome: String) {
        let anexo = XCTAttachment(screenshot: screenshot)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    private func escolherMotivoEConfirmar(_ app: XCUIApplication, motivo: String) {
        let folha = app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch
        XCTAssertTrue(folha.waitForExistence(timeout: Espera.aparecer))
        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(aviso.label.contains("falta na sua taxa"), aviso.label)
        let confirmar = app.buttons["confirmar-cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        esperarHabilitado(confirmar, false)
        XCTAssertFalse(confirmar.isEnabled)
        tocar(app.buttons["motivo-\(motivo)"])
        esperarHabilitado(confirmar, true)
        XCTAssertTrue(confirmar.isEnabled)
        if !confirmar.isHittable { folha.swipeUp() }
        tocar(confirmar)
    }

    func testCancelarPosicaoNoPainelDoTurnoAtualizaAVaga() {
        let app = abrir()
        let cartao = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(cartao.label.contains("1 de 2 confirmadas"), cartao.label)

        tocar(cartao)
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        let acompanhar = app.buttons["acompanhar-turno-\(turnoID)"]
        if !acompanhar.isHittable { app.swipeUp() }
        tocar(acompanhar)
        XCTAssertTrue(app.staticTexts["Chegada"].waitForExistence(timeout: Espera.aparecer))
        let cancelar = app.buttons["cancelar-posicao-\(posicaoID)"]
        if !cancelar.isHittable { app.swipeUp() }
        tocar(cancelar)

        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.hasPrefix("Faltam 2") && aviso.label.contains(" h para o início."), aviso.label)
        XCTAssertTrue(aviso.label.contains("Não conta como falta para o profissional."), aviso.label)
        escolherMotivoEConfirmar(app, motivo: "movimentoMenor")

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(desfecho.label.contains("Posição cancelada. Ela voltou a ser oferecida a outros profissionais."), desfecho.label)
        tocar(app.buttons["fechar-cancelamento"])

        // O turno passa a cancelado na tela, com a causa e sem o botão.
        XCTAssertTrue(app.staticTexts["posicao-cancelada-\(turnoID)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.staticTexts["cancelamento-causa-\(turnoID)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["cancelamento-causa-\(turnoID)"].label, "Cancelado pelo estabelecimento.")
        XCTAssertEqual(app.staticTexts["cancelamento-falta-\(turnoID)"].label, "Não contou como falta.")
        XCTAssertFalse(app.buttons["cancelar-posicao-\(posicaoID)"].exists)

        // Critério 2: o detalhe e Minhas vagas mostram a vaga sem a confirmação, sem reiniciar o app.
        tocar(app.navigationBars.buttons.firstMatch)
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["cancelar-posicao-\(posicaoID)"].exists)
        tocar(app.navigationBars.buttons.firstMatch)
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        let semConfirmadas = NSPredicate(format: "label CONTAINS %@", "0 de 3 confirmadas")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: semConfirmadas, object: cartao)], timeout: 10), .completed, cartao.label)
    }

    func testCancelarAVagaEmMinhasVagasMoveParaEncerradas() {
        let app = abrir()
        let cartao = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Próximas"].exists)
        XCTAssertFalse(app.staticTexts["Encerradas"].exists)
        tocar(cartao)

        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons["cancelar-vaga-\(vagaID)"])
        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.contains("Todas as posições serão canceladas"), aviso.label)
        escolherMotivoEConfirmar(app, motivo: "mudancaDePlanos")

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(desfecho.label.contains("Vaga cancelada. Os profissionais confirmados foram avisados."), desfecho.label)
        tocar(app.buttons["fechar-cancelamento"])

        // O detalhe passa a oferecer republicar, e não mais cancelar.
        XCTAssertTrue(app.buttons["republicar-detalhe-vaga-\(vagaID)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["cancelar-vaga-\(vagaID)"].exists)
        XCTAssertFalse(app.buttons["cancelar-posicao-\(posicaoID)"].exists)

        // Critério 2: a lista move a vaga para Encerradas sem reiniciar o app.
        tocar(app.navigationBars.buttons.firstMatch)
        XCTAssertTrue(app.staticTexts["Encerradas"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Próximas"].exists)
        XCTAssertTrue(app.buttons["republicar-vaga-\(vagaID)"].waitForExistence(timeout: Espera.aparecer))
    }

    /// A presença foi confirmada sem a tela saber: cada recusa diz o motivo; a do turno também diz onde pedir ajuda.
    func testComAPresencaConfirmadaARecusaDizPorQue() {
        let app = abrir(["-FRILA_PRESENCA_SEM_A_TELA_SABER"])
        tocar(app.buttons["vaga-contratante-\(vagaID)"])
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))

        tocarRolando(app.buttons["cancelar-posicao-\(posicaoID)"], em: app)
        escolherMotivoEConfirmar(app, motivo: "movimentoMenor")
        let recusa = app.descendants(matching: .any)["recusa-do-cancelamento"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusa.label.contains("Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Em caso de perigo, ligue 190."), recusa.label)
        XCTAssertEqual(app.staticTexts["ajuda-na-recusa"].label, "Se houve um problema, toque em \"Ajuda no turno\".")
        salvarCaptura(app.screenshot(), nome: "recusa-cancelar-casa-turno.png")
        tocar(app.buttons["botao-ajuda-na-recusa"])
        XCTAssertTrue(app.descendants(matching: .any)["folha-suporte-turno"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons["botao-fechar-suporte"])
        tocar(app.buttons["fechar-cancelamento"])

        tocarRolando(app.buttons["cancelar-vaga-\(vagaID)"], em: app)
        escolherMotivoEConfirmar(app, motivo: "mudancaDePlanos")
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusa.label.contains("Esta vaga não pode mais ser cancelada pelo aplicativo, porque alguém já teve a presença confirmada ou a saída registrada."), recusa.label)
        XCTAssertFalse(app.buttons["confirmar-cancelamento"].exists)
        salvarCaptura(app.screenshot(), nome: "recusa-cancelar-casa-vaga.png")
    }

    /// Parar de procurar (0.2.138): a pergunta diz que não tem volta; depois, a tela diz o que aconteceu e o botão some.
    func testPararDeProcurarFechaOsLugaresVazios() {
        let app = abrir()
        tocar(app.buttons["vaga-contratante-\(vagaID)"])
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        let parar = app.buttons["parar-de-procurar-\(vagaID)"]
        for _ in 0..<10 where !parar.isHittable { app.swipeUp(velocity: .slow) }
        salvarCaptura(app.screenshot(), nome: "parar-de-procurar-botao.png")
        tocar(parar)
        let pergunta = app.alerts["Parar de procurar?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(pergunta.staticTexts["Os lugares vazios fecham e não abrem de novo. Quem já aceitou continua."].exists)
        salvarCaptura(app.screenshot(), nome: "parar-de-procurar-pergunta.png")
        pergunta.buttons["Voltar"].tap()
        XCTAssertTrue(parar.waitForExistence(timeout: Espera.aparecer), "voltar não muda nada")

        tocar(parar)
        app.alerts.buttons["Sim, parar de procurar"].tap()
        let parou = app.staticTexts["busca-encerrada-\(vagaID)"]
        XCTAssertTrue(parou.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(parou.label, "A casa parou de procurar gente para esta vaga.")
        XCTAssertFalse(parar.exists)
        XCTAssertTrue(app.buttons["cancelar-posicao-\(posicaoID)"].exists, "quem aceitou continua")
        salvarCaptura(app.screenshot(), nome: "parar-de-procurar-depois.png")
    }

    /// A recusa de cancelar a vaga não é beco sem saída: oferece parar de procurar ali mesmo.
    func testARecusaDeCancelarAVagaOferecePararDeProcurar() {
        let app = abrir(["-FRILA_PRESENCA_SEM_A_TELA_SABER"])
        tocar(app.buttons["vaga-contratante-\(vagaID)"])
        tocarRolando(app.buttons["cancelar-vaga-\(vagaID)"], em: app)
        escolherMotivoEConfirmar(app, motivo: "mudancaDePlanos")
        XCTAssertTrue(app.descendants(matching: .any)["recusa-do-cancelamento"].firstMatch.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["pode-parar-na-recusa"].label, "Você pode parar de procurar gente para os lugares vazios.")
        salvarCaptura(app.screenshot(), nome: "recusa-com-parar-de-procurar.png")
        tocar(app.buttons["parar-de-procurar-na-recusa"])
        XCTAssertTrue(app.alerts["Parar de procurar?"].waitForExistence(timeout: Espera.aparecer))
        app.alerts.buttons["Sim, parar de procurar"].tap()
        XCTAssertTrue(app.staticTexts["busca-encerrada-\(vagaID)"].waitForExistence(timeout: Espera.aparecer))
    }

    func testVoltarNaFolhaNaoCancelaNada() {
        let app = abrir()
        tocar(app.buttons["vaga-contratante-\(vagaID)"])
        tocar(app.buttons["cancelar-vaga-\(vagaID)"])
        tocar(app.buttons["motivo-movimentoMenor"])
        tocar(app.buttons["voltar-do-cancelamento"])
        XCTAssertTrue(app.buttons["cancelar-vaga-\(vagaID)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["republicar-detalhe-vaga-\(vagaID)"].exists)
    }

    func testFolhaDeCancelamentoExibeErro409PosicaoNaoCancelavel() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "checkin-manual-pendente", "-FRILA_CACHE_VAZIO_UI_TEST"]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()

        let acompanhar = app.buttons["acompanhar-turno-\(turnoID)"]
        XCTAssertTrue(acompanhar.waitForExistence(timeout: 15))
        tocar(acompanhar)

        XCTAssertTrue(app.descendants(matching: .any)["turno-do-contratante"].waitForExistence(timeout: Espera.aparecer))
        let cancelar = app.buttons["cancelar-posicao-\(posicaoID)"]
        if !cancelar.isHittable { app.swipeUp() }
        tocar(cancelar)

        let folha = app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch
        XCTAssertTrue(folha.waitForExistence(timeout: Espera.aparecer))

        tocar(app.buttons["motivo-movimentoMenor"])
        let confirmar = app.buttons["confirmar-cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        esperarHabilitado(confirmar, true)
        XCTAssertTrue(confirmar.isEnabled)
        tocar(confirmar)

        let falha = app.descendants(matching: .any)["falha-do-cancelamento"].firstMatch
        for _ in 0..<5 where !falha.exists {
            folha.swipeUp()
            _ = falha.waitForExistence(timeout: 2)
        }
        XCTAssertTrue(falha.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(falha.label.contains("Esta posição não pode mais ser cancelada. Atualize a tela para ver como ela está."), falha.label)
        XCTAssertTrue(folha.exists)
        XCTAssertTrue(confirmar.isEnabled)
    }
}
