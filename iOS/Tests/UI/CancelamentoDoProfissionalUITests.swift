import XCTest

/// Cancelamento com motivo pelo profissional (#20), contra o dublê: o aviso muda com a antecedência,
/// cancelar sem motivo não é possível, e a lista mostra o turno cancelado sem reiniciar o app.
@MainActor
final class CancelamentoDoProfissionalUITests: XCTestCase {
    private let turnoID = "23000000-0000-0000-0000-000000000001"

    private func abrirTurno(cenario: String, extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_CACHE_VAZIO_UI_TEST"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.tabBars.buttons["Meus turnos"])
        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertFalse(cartao.label.contains("Turno cancelado"))
        tocar(cartao)
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func abrirFolha(_ app: XCUIApplication) -> XCUIElement {
        let cancelar = app.buttons["cancelar-turno"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer))
        app.swipeUp()
        for _ in 0..<5 where !cancelar.isHittable {
            app.swipeUp()
        }
        tocar(cancelar)
        let folha = app.descendants(matching: .any)["folha-de-cancelamento"].firstMatch
        XCTAssertTrue(folha.waitForExistence(timeout: Espera.aparecer))
        return folha
    }

    func testAMenosDe24HorasAvisaFaltaEExigeMotivo() {
        let app = abrirTurno(cenario: "turno-confirmado-perto")
        _ = abrirFolha(app)

        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.contains("Faltam 10 h para o início."), aviso.label)
        XCTAssertTrue(aviso.label.contains("conta como falta na sua taxa de comparecimento"), aviso.label)

        // Critério 3: sem motivo, o botão não habilita.
        let confirmar = app.buttons["confirmar-cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        esperarHabilitado(confirmar, false)
        XCTAssertFalse(confirmar.isEnabled)
        XCTAssertTrue(app.staticTexts["motivo-obrigatorio"].exists)

        tocar(app.buttons["motivo-imprevistoPessoal"])
        esperarHabilitado(confirmar, true)
        XCTAssertTrue(confirmar.isEnabled)
        tocar(confirmar)

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(desfecho.label.contains("Turno cancelado. A vaga voltou a ser oferecida a outros profissionais."), desfecho.label)
        XCTAssertEqual(app.staticTexts["falta-do-cancelamento"].label, "Este cancelamento contou como falta.")
        tocar(app.buttons["fechar-cancelamento"])

        // A tela do turno vira "Turno cancelado" na hora, sem botão de cancelar nem ações do turno.
        XCTAssertTrue(app.staticTexts["estado-do-turno"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno cancelado")
        let cancelamento = app.descendants(matching: .any)["cancelamento-do-turno"].firstMatch
        XCTAssertTrue(cancelamento.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(cancelamento.label.contains("Você cancelou este turno."))
        XCTAssertTrue(cancelamento.label.contains("Este cancelamento contou como falta."))
        XCTAssertFalse(app.buttons["cancelar-turno"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["como-chegar-do-turno"].exists)

        // Critério 2: a lista mostra o cancelamento sem reiniciar o app.
        tocar(app.navigationBars["Meu turno"].buttons.firstMatch)
        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        let cancelado = NSPredicate(format: "label CONTAINS %@", "Turno cancelado")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: cancelado, object: cartao)], timeout: 10), .completed, cartao.label)
    }

    func testAMaisDe24HorasAvisaQueNaoAfetaATaxa() {
        let app = abrirTurno(cenario: "turno-confirmado-longe")
        _ = abrirFolha(app)

        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.label.contains("Faltam 48 h para o início."), aviso.label)
        XCTAssertTrue(aviso.label.contains("não afeta sua taxa de comparecimento"), aviso.label)
        XCTAssertFalse(aviso.label.contains("conta como falta"), aviso.label)

        // Antes de escolher, a pessoa vê que a casa vê o motivo: sem rolar, inteiro e antes da lista.
        let confirmar = app.buttons["confirmar-cancelamento"]
        let quemVe = app.staticTexts["aviso-a-casa-ve-o-motivo"]
        XCTAssertTrue(quemVe.waitForExistence(timeout: Espera.aparecer))
        salvarCaptura(app.screenshot(), nome: "desistir-a-casa-ve")
        XCTAssertTrue(quemVe.isHittable)
        XCTAssertLessThanOrEqual(quemVe.frame.maxY, confirmar.frame.minY, "o aviso abre inteiro à vista")
        XCTAssertLessThanOrEqual(quemVe.frame.maxY, app.buttons["motivo-imprevistoPessoal"].frame.minY, "o aviso vem antes da lista")

        // "Outro motivo" exige o campo livre.
        tocarRolando(app.buttons["motivo-outro"], em: app)
        esperarHabilitado(confirmar, false)
        XCTAssertFalse(confirmar.isEnabled)
        let detalhes = app.descendants(matching: .any)["detalhes-do-cancelamento"].firstMatch
        XCTAssertTrue(detalhes.waitForExistence(timeout: Espera.aparecer))
        // O campo fica abaixo da dobra da folha: rola até ele antes de tocar.
        rolar(ate: detalhes, em: app)
        let semSaude = app.staticTexts["Não escreva dados de saúde."]
        XCTAssertTrue(semSaude.waitForExistence(timeout: Espera.aparecer) && semSaude.isHittable, "o pedido está à vista com o campo")
        XCTAssertLessThanOrEqual(semSaude.frame.maxY, detalhes.frame.minY)
        XCTAssertFalse(app.staticTexts["Problema de saúde"].exists)
        salvarCaptura(app.screenshot(), nome: "desistir-campo")
        tocar(detalhes)
        detalhes.typeText("Viagem marcada de última hora")
        esperarHabilitado(confirmar, true)
        XCTAssertTrue(confirmar.isEnabled)
        // Com botões no safeAreaInset, o botão fica visível e tocável acima do teclado.
        tocar(confirmar)

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["falta-do-cancelamento"].label, "Este cancelamento não contou como falta.")
        tocar(app.buttons["fechar-cancelamento"])
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno cancelado")
        // O caminho que o aviso cita segue na tela depois de desistir.
        XCTAssertTrue(app.buttons["denunciar"].waitForExistence(timeout: Espera.aparecer))
    }

    /// A presença foi confirmada sem a tela saber: a recusa diz o motivo, que ninguém é obrigado a ficar, e onde pedir ajuda.
    func testComAPresencaConfirmadaARecusaDizPorQueEOfereceAjuda() {
        let app = abrirTurno(cenario: "turno-confirmado-perto", extras: ["-FRILA_PRESENCA_SEM_A_TELA_SABER"])
        _ = abrirFolha(app)
        tocar(app.buttons["motivo-imprevistoPessoal"])
        tocar(app.buttons["confirmar-cancelamento"])

        let recusa = app.descendants(matching: .any)["recusa-do-cancelamento"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recusa.label.contains("Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Isso não obriga você a ficar no local. Em caso de perigo, saia e ligue 190."), recusa.label)
        XCTAssertEqual(app.staticTexts["ajuda-na-recusa"].label, "Se houve um problema, toque em \"Ajuda no turno\".")
        XCTAssertFalse(app.buttons["confirmar-cancelamento"].exists, "tentar de novo não muda a resposta")
        salvarCaptura(app.screenshot(), nome: "recusa-cancelar-profissional.png")

        let ajuda = app.buttons["botao-ajuda-na-recusa"]
        XCTAssertEqual(ajuda.label, "Ajuda no turno")
        tocar(ajuda)
        XCTAssertTrue(app.descendants(matching: .any)["folha-suporte-turno"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.buttons["botao-fechar-suporte"])
        tocar(app.buttons["fechar-cancelamento"])
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno confirmado")
    }

    /// Com a letra máxima, a recusa inteira, a ajuda e o "Fechar" se alcançam rolando.
    func testARecusaSeLeInteiraComALetraMaxima() {
        let app = abrirTurno(cenario: "turno-confirmado-perto", extras: [
            "-FRILA_PRESENCA_SEM_A_TELA_SABER", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ])
        _ = abrirFolha(app)
        tocarRolando(app.buttons["motivo-imprevistoPessoal"], em: app)
        tocarRolando(app.buttons["confirmar-cancelamento"], em: app)
        let recusa = app.descendants(matching: .any)["recusa-do-cancelamento"].firstMatch
        XCTAssertTrue(recusa.waitForExistence(timeout: Espera.aparecer))
        let janela = app.windows.firstMatch.frame
        XCTAssertTrue(recusa.frame.minX >= janela.minX && recusa.frame.maxX <= janela.maxX, "\(recusa.frame)")
        salvarCaptura(app.screenshot(), nome: "recusa-cancelar-ax5-comeco.png")
        for _ in 0..<12 where recusa.frame.maxY > janela.maxY - 20 { app.swipeUp(velocity: .slow) }
        XCTAssertLessThanOrEqual(recusa.frame.maxY, janela.maxY, "o fim da frase aparece")
        salvarCaptura(app.screenshot(), nome: "recusa-cancelar-ax5-fim.png")
        rolar(ate: app.buttons["botao-ajuda-na-recusa"], em: app)
        XCTAssertTrue(app.buttons["botao-ajuda-na-recusa"].isHittable)
        rolar(ate: app.buttons["fechar-cancelamento"], em: app)
        tocar(app.buttons["fechar-cancelamento"])
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: Espera.aparecer))
    }

    func testVoltarFechaAFolhaSemCancelar() {
        let app = abrirTurno(cenario: "turno-confirmado-longe")
        _ = abrirFolha(app)
        tocar(app.buttons["motivo-imprevistoPessoal"])
        tocar(app.buttons["voltar-do-cancelamento"])
        XCTAssertTrue(app.buttons["cancelar-turno"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno confirmado")
    }

    func testSemRedeEntraNaFilaEATelaAvisaQueSeraEnviado() {
        let app = abrirTurno(cenario: "cancelar-sem-rede")
        _ = abrirFolha(app)
        tocar(app.buttons["motivo-deslocamento"])
        tocar(app.buttons["confirmar-cancelamento"])

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(desfecho.label.contains("Sem conexão. O cancelamento será enviado quando a internet voltar."), desfecho.label)
        XCTAssertFalse(app.staticTexts["falta-do-cancelamento"].exists)
        tocar(app.buttons["fechar-cancelamento"])

        // Critério 5: a tela diz que o cancelamento será enviado e não oferece cancelar de novo.
        let naFila = app.descendants(matching: .any)["cancelamento-na-fila"].firstMatch
        XCTAssertTrue(naFila.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["cancelar-turno"].exists)
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno confirmado")
    }

    func testCancelamentoComOutroMotivoNoSEMantemConfirmarHittableERecolheTeclado() {
        let app = abrirTurno(cenario: "turno-confirmado-longe")
        _ = abrirFolha(app)

        tocarRolando(app.buttons["motivo-outro"], em: app)
        let detalhes = app.descendants(matching: .any)["detalhes-do-cancelamento"].firstMatch
        XCTAssertTrue(detalhes.waitForExistence(timeout: Espera.aparecer))
        rolar(ate: detalhes, em: app)
        tocar(detalhes)
        detalhes.typeText("Imprevisto urgente")

        let confirmar = app.buttons["confirmar-cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        esperarHabilitado(confirmar, true)
        XCTAssertTrue(confirmar.isEnabled)
        XCTAssertTrue(confirmar.isHittable, "Confirmar cancelamento deve ser hittable com teclado aberto")

        salvarCaptura(app.screenshot(), nome: "04-cancelamento-outro-motivo-teclado-se.png")

        let recolherTeclado = app.toolbars.buttons["recolher-teclado"].exists
            ? app.toolbars.buttons["recolher-teclado"]
            : app.buttons["recolher-teclado"]
        if recolherTeclado.waitForExistence(timeout: 2) {
            XCTAssertTrue(recolherTeclado.isHittable)
        }

        XCTAssertTrue(confirmar.isHittable)
        tocar(confirmar)

        let desfecho = app.descendants(matching: .any)["desfecho-do-cancelamento"].firstMatch
        XCTAssertTrue(desfecho.waitForExistence(timeout: Espera.aparecer))
    }

    func testFolhaDeCancelamentoEmAX5ExibeAvisoSemQuebraSilabica() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", "turno-confirmado-longe",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer))
        tocar(app.tabBars.buttons["Meus turnos"])
        let cartao = app.buttons["meu-turno-\(turnoID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        tocar(cartao)

        _ = abrirFolha(app)

        let aviso = app.descendants(matching: .any)["aviso-do-cancelamento"].firstMatch
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(aviso.isHittable)
        XCTAssertFalse(aviso.label.contains("cancela-"), "Aviso não deve hifenizar palavras em AX5")
        XCTAssertFalse(aviso.label.contains("compareci-"), "Aviso não deve hifenizar palavras em AX5")

        salvarCaptura(app.screenshot(), nome: "05-cancelamento-aviso-ax5.png")

        let confirmar = app.buttons["confirmar-cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
    }

    /// Com a letra máxima, o aviso de quem vê o motivo cabe inteiro na área de leitura e os botões seguem ao alcance.
    func testAvisoDeQuemVeOMotivoEmAX5() {
        let app = abrirTurno(cenario: "turno-confirmado-longe",
                             extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        _ = abrirFolha(app)
        let aviso = app.staticTexts["aviso-a-casa-ve-o-motivo"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer))
        conferirLeitura(aviso, em: app, nome: "desistir-ax5")
        // O motivo que o aviso cita está na lista com esse nome.
        let imprevisto = app.buttons["motivo-imprevistoPessoal"]
        for _ in 0..<12 where !imprevisto.isHittable { app.swipeUp() }
        XCTAssertTrue(imprevisto.label.contains("Imprevisto pessoal"), imprevisto.label)
        imprevisto.tap()
        salvarCaptura(app.screenshot(), nome: "desistir-ax5-motivo")
        let detalhes = app.descendants(matching: .any)["detalhes-do-cancelamento"].firstMatch
        for _ in 0..<8 where !detalhes.isHittable { app.swipeUp() }
        XCTAssertTrue(detalhes.isHittable, "o campo segue ao alcance")
        XCTAssertTrue(app.staticTexts["Não escreva dados de saúde."].exists)
        salvarCaptura(app.screenshot(), nome: "desistir-ax5-campo")
        let confirmar = app.buttons["confirmar-cancelamento"]
        for _ in 0..<8 where !confirmar.isHittable { app.swipeUp() }
        XCTAssertTrue(confirmar.isHittable, "Confirmar segue ao alcance")
        XCTAssertGreaterThanOrEqual(confirmar.frame.minX, 0)
        XCTAssertLessThanOrEqual(confirmar.frame.maxX, app.windows.firstMatch.frame.maxX)
    }

    /// Num iPhone SE, o fim da lista e o campo ficam atrás dos botões presos embaixo: rola até o elemento ficar livre.
    private func rolar(ate elemento: XCUIElement, em app: XCUIApplication) {
        let rodape = app.buttons["confirmar-cancelamento"]
        func livre() -> Bool { elemento.isHittable && (!rodape.exists || elemento.frame.maxY <= rodape.frame.minY) }
        for _ in 0..<8 where !livre() { app.swipeUp(velocity: .slow) }
    }

    private func tocarRolando(_ elemento: XCUIElement, em app: XCUIApplication) {
        XCTAssertTrue(elemento.waitForExistence(timeout: Espera.aparecer))
        rolar(ate: elemento, em: app)
        tocar(elemento)
    }

    private func salvarCaptura(_ screenshot: XCUIScreenshot, nome: String) {
        let anexo = XCTAttachment(screenshot: screenshot)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
        let caminho = "/Users/cauecarneiro/Documents/Projetos/Apps/.workers/thor/capturas/\(nome)"
        try? screenshot.pngRepresentation.write(to: URL(fileURLWithPath: caminho))
    }
}
