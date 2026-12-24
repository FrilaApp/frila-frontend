import XCTest

@MainActor
final class SegurancaUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }
    private func abrirVaga(_ extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let vaga = app.buttons["vaga-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 10))
        vaga.tap()
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func trazerParaATela(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 8) {
        if elemento.isHittable { return }
        let janela = app.windows.firstMatch.frame
        let margemSuperior: CGFloat = 120
        let margemInferior: CGFloat = 60

        for _ in 0..<tentativas {
            guard elemento.exists else {
                app.swipeUp()
                continue
            }
            let quadro = elemento.frame
            let direcao = direcaoParaTrazerParaATela(
                quadro: quadro,
                alturaJanela: janela.height,
                margemSuperior: margemSuperior,
                margemInferior: margemInferior,
                isHittable: elemento.isHittable
            )
            switch direcao {
            case .nenhuma:
                return
            case .rolarParaBaixo:
                app.swipeDown()
            case .rolarParaCima:
                app.swipeUp()
            }
        }
        XCTAssertTrue(elemento.exists)
    }

    private func conferirAcoes(
        _ app: XCUIApplication,
        idDenunciar: String = "denunciar",
        idBloquear: String = "bloquear",
        nomeEsperado: String? = nil
    ) {
        for (id, rotulo) in [(idDenunciar, "Denunciar"), (idBloquear, "Bloquear")] {
            let botao = app.buttons[id]
            trazerParaATela(botao, em: app)
            if let nomeEsperado {
                XCTAssertEqual(botao.label, "\(rotulo) \(nomeEsperado)")
            } else {
                XCTAssertTrue(botao.label.hasPrefix(rotulo))
            }
            XCTAssertTrue(botao.isEnabled)
            XCTAssertAlvoMinimo(botao.frame.height)
        }
    }

    private func abrirPerfil(_ app: XCUIApplication) {
        // O bloco do header é um só elemento de acessibilidade (cabeçalho), não um botão solto.
        let abrir = app.descendants(matching: .any)["abrir-perfil-estabelecimento"].firstMatch
        trazerParaATela(abrir, em: app)
        abrir.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-estabelecimento"].waitForExistence(timeout: Espera.aparecer))
    }

    func testDetalheNaoTemDenunciarNemBloquear() {
        let app = abrirVaga()
        XCTAssertFalse(app.buttons["denunciar"].exists)
        XCTAssertFalse(app.buttons["bloquear"].exists)
    }

    /// Com a letra máxima e o teclado aberto, o aviso de que falta o motivo não pode cobrir o campo do relato.
    func testRelatoSegueAVistaAoDigitarComALetraMaxima() {
        let app = abrirVaga(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirPerfil(app)
        let denunciar = app.buttons["denunciar"]
        trazerParaATela(denunciar, em: app, tentativas: 20)
        denunciar.tap()
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        trazerParaATela(relato, em: app, tentativas: 20)
        relato.tap()
        relato.typeText("Relato de teste com mais de dez letras.")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "denuncia-digitando-ax5"
        captura.lifetime = .keepAlways
        add(captura)
        let enviar = app.buttons["enviar-denuncia"]
        let falta = app.descendants(matching: .any)["falta-o-motivo-da-denuncia"].firstMatch
        // O rodapé começa no aviso, se ele estiver acima do botão, ou no próprio botão.
        let topoDoRodape = falta.exists && falta.frame.maxY <= enviar.frame.minY ? min(falta.frame.minY, enviar.frame.minY) : enviar.frame.minY
        let aVista = min(relato.frame.maxY, topoDoRodape) - max(relato.frame.minY, app.navigationBars["Denunciar"].frame.maxY)
        XCTAssertGreaterThanOrEqual(aVista, 44, "ao menos uma linha do relato fica à vista; relato \(relato.frame), rodapé em \(topoDoRodape)")
        let recolher = app.buttons["recolher-teclado"]
        if recolher.exists { recolher.tap() }
        for _ in 0..<8 where !falta.isHittable { app.swipeUp() }
        XCTAssertTrue(falta.isHittable, "e o aviso segue ao alcance")
        XCTAssertFalse(enviar.isEnabled)
    }

    func testDenunciaNoPerfilMostraEmergenciaProtocoloEPrazo() {
        let app = abrirVaga()
        abrirPerfil(app)
        conferirAcoes(app)
        tocar(app.buttons["denunciar"])
        let enviar = app.buttons["enviar-denuncia"]
        trazerParaATela(enviar, em: app)
        esperarHabilitado(enviar, false)
        XCTAssertFalse(enviar.isEnabled)
        // O motivo é uma lista com visto (escolha única): o grupo `motivo-denuncia` já traz as quatro opções, sem abrir
        // outra tela. Antes, o toque em `motivo-denuncia` abria o seletor e mostrava as opções.
        XCTAssertTrue(app.descendants(matching: .any)["motivo-denuncia"].waitForExistence(timeout: Espera.aparecer), "o grupo do motivo está na folha")
        for opcao in ["Assédio", "Discriminação", "Risco à segurança", "Outro"] {
            XCTAssertTrue(app.buttons[opcao].waitForExistence(timeout: Espera.aparecer))
            XCTAssertFalse(app.buttons[opcao].isSelected, "\(opcao): nenhum motivo vem marcado antes da escolha")
        }
        trazerParaATela(app.buttons["Risco à segurança"], em: app)
        app.buttons["Risco à segurança"].tap()
        XCTAssertTrue(app.buttons["Risco à segurança"].isSelected, "o motivo escolhido fica marcado")
        XCTAssertFalse(app.buttons["Assédio"].isSelected, "e só ele: a escolha é única")
        let aviso = app.staticTexts["aviso-risco-imediato"]
        trazerParaATela(aviso, em: app)
        XCTAssertTrue(aviso.label.contains("190 (Polícia Militar)"))
        XCTAssertTrue(aviso.label.contains("180 (Central de Atendimento à Mulher)"))
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        trazerParaATela(relato, em: app)
        relato.tap()
        relato.typeText("Relato de risco ocorrido no estabelecimento.")
        trazerParaATela(enviar, em: app)
        tocarFechandoTeclado(enviar, em: app)
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["prazo-denuncia"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["aviso-risco-imediato-confirmacao"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-190"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-180"].exists)
    }

    func testBloqueioNoPerfilRemoveVagaSemReiniciar() {
        let app = abrirVaga()
        abrirPerfil(app)
        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app)
        bloquear.tap()
        XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Vocês não voltam a se cruzar'")).firstMatch.exists)
        app.alerts.buttons["Cancelar"].tap()
        XCTAssertTrue(bloquear.exists)
        bloquear.tap()
        app.alerts.buttons["confirmar-bloqueio"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-indisponivel"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-nao-encontrada"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertFalse(app.buttons["vaga-40000000-0000-0000-0000-000000000001"].exists)
    }

    func testPerfilDoEstabelecimentoTemAcoesEViraIndisponivel() {
        let app = abrirVaga()
        abrirPerfil(app)
        conferirAcoes(app)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        trazerParaATela(enviar, em: app)
        app.buttons["Fechar"].tap()
        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app)
        bloquear.tap()
        app.alerts.buttons["confirmar-bloqueio"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-indisponivel"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["denunciar"].exists)
    }

    func testPerfilDoConfirmadoTemAcoesEFiltraNomeAoVoltar() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "painel-contratante"]
        app.launch()
        let vaga = app.buttons["vaga-contratante-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 10))
        vaga.tap()
        let perfil = app.buttons["perfil-publico-82000000-0000-0000-0000-000000000002"]
        XCTAssertTrue(perfil.waitForExistence(timeout: Espera.aparecer))
        perfil.tap()
        conferirAcoes(app)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        trazerParaATela(enviar, em: app)
        app.buttons["Fechar"].tap()
        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app)
        bloquear.tap()
        app.alerts.buttons["confirmar-bloqueio"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-indisponivel"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertFalse(perfil.exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(vaga.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(vaga.label.contains("Ana Cunha"))
    }

    func testMeuTurnoDenunciaMostraProtocoloEPrazoEBloqueioComConfirmacao() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", "turno-confirmado-perto",
            "-FRILA_CACHE_VAZIO_UI_TEST",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR"
        ]
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Meus turnos"].tap()
        let turno = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch
        XCTAssertTrue(turno.waitForExistence(timeout: 10))
        turno.tap()
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))

        conferirAcoes(app, nomeEsperado: "Bistrô Ipê")

        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        trazerParaATela(enviar, em: app)
        XCTAssertFalse(enviar.isEnabled)

        XCTAssertTrue(app.descendants(matching: .any)["motivo-denuncia"].waitForExistence(timeout: Espera.aparecer), "o grupo do motivo está na folha")
        trazerParaATela(app.buttons["Risco à segurança"], em: app)
        app.buttons["Risco à segurança"].tap()
        XCTAssertTrue(app.buttons["Risco à segurança"].isSelected, "o motivo escolhido fica marcado")
        let aviso = app.staticTexts["aviso-risco-imediato"]
        trazerParaATela(aviso, em: app)
        XCTAssertTrue(aviso.label.contains("190 (Polícia Militar)"))

        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        trazerParaATela(relato, em: app)
        relato.tap()
        let recolherTeclado = app.buttons["recolher-teclado"]
        if recolherTeclado.waitForExistence(timeout: 2) {
            XCTAssertTrue(recolherTeclado.isHittable)
        }
        relato.typeText("Relato de incidente durante o turno.")
        XCTAssertTrue(enviar.isHittable)
        tocarFechandoTeclado(enviar, em: app)
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["prazo-denuncia"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["aviso-risco-imediato-confirmacao"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-190"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-180"].exists)
        tocar(app.buttons["Fechar"])

        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app)
        tocar(bloquear)
        XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Vocês não voltam a se cruzar'")).firstMatch.exists)
        tocar(app.alerts.buttons["Cancelar"])
        esperarHabilitado(bloquear, true)
        XCTAssertTrue(bloquear.isEnabled)

        tocar(bloquear)
        tocar(app.alerts.buttons["confirmar-bloqueio"].firstMatch)
        trazerParaATela(bloquear, em: app)
        esperarHabilitado(bloquear, false)
        XCTAssertFalse(bloquear.isEnabled)
        XCTAssertTrue(app.staticTexts["etiqueta-bloqueio-turno"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].exists)

        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(turno.waitForExistence(timeout: Espera.aparecer))
    }

    func testTurnoDoContratanteDenunciaMostraProtocoloEPrazoEBloqueioComConfirmacao() {
        let app = XCUIApplication()
        let vagaID = "40000000-0000-0000-0000-000000000001"
        let turnoID = "82000000-0000-0000-0000-000000000001"
        let posicaoID = "82000000-0000-0000-0000-000000000002"
        app.launchArguments = [
            "-FRILA_ABRIR_MINHAS_VAGAS",
            "-FRILA_SCENARIO", "checkin-confirmado",
            "-AppleLanguages", "(pt-BR)",
            "-AppleLocale", "pt_BR"
        ]
        app.launch()

        let vaga = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()

        let botaoAcompanhar = app.buttons["acompanhar-turno-\(turnoID)"]
        trazerParaATela(botaoAcompanhar, em: app)
        XCTAssertTrue(botaoAcompanhar.waitForExistence(timeout: Espera.aparecer))
        botaoAcompanhar.tap()

        XCTAssertTrue(app.descendants(matching: .any)["turno-do-contratante"].waitForExistence(timeout: 10))

        let idDenunciar = "denunciar-\(posicaoID)"
        let idBloquear = "bloquear-\(posicaoID)"
        conferirAcoes(app, idDenunciar: idDenunciar, idBloquear: idBloquear, nomeEsperado: "Ana Cunha")

        app.buttons[idDenunciar].tap()
        let enviar = app.buttons["enviar-denuncia"]
        trazerParaATela(enviar, em: app)
        XCTAssertFalse(enviar.isEnabled)

        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        trazerParaATela(relato, em: app)
        relato.tap()
        let recolherTeclado = app.buttons["recolher-teclado"]
        if recolherTeclado.waitForExistence(timeout: 2) {
            XCTAssertTrue(recolherTeclado.isHittable)
        }
        relato.typeText("Relato de conduta durante o atendimento.")
        XCTAssertTrue(app.descendants(matching: .any)["falta-o-motivo-da-denuncia"].waitForExistence(timeout: Espera.aparecer), "sem motivo, a folha diz o que falta")
        XCTAssertFalse(enviar.isEnabled)
        fecharTeclado(app)
        trazerParaATela(app.buttons["Discriminação"], em: app)
        app.buttons["Discriminação"].tap()
        XCTAssertTrue(enviar.isHittable)
        tocarFechandoTeclado(enviar, em: app)
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["prazo-denuncia"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["aviso-risco-imediato-confirmacao"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-190"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-180"].exists)
        tocar(app.buttons["Fechar"])

        let bloquear = app.buttons[idBloquear]
        trazerParaATela(bloquear, em: app)
        tocar(bloquear)
        XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Vocês não voltam a se cruzar'")).firstMatch.exists)
        tocar(app.alerts.buttons["Cancelar"])
        esperarHabilitado(bloquear, true)
        XCTAssertTrue(bloquear.isEnabled)

        tocar(bloquear)
        tocar(app.alerts.buttons["confirmar-bloqueio"].firstMatch)
        trazerParaATela(bloquear, em: app)
        esperarHabilitado(bloquear, false)
        XCTAssertFalse(bloquear.isEnabled)
        XCTAssertTrue(app.staticTexts["etiqueta-bloqueio-\(posicaoID)"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["turno-do-contratante"].exists)

        // Volta ao detalhe da vaga: a posição confirmada continua inteira (acompanhar e cancelar)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        let botaoAcompanharVolta = app.buttons["acompanhar-turno-\(turnoID)"]
        trazerParaATela(botaoAcompanharVolta, em: app)
        XCTAssertTrue(botaoAcompanharVolta.exists)
        let botaoCancelar = app.buttons["cancelar-posicao-\(posicaoID)"]
        trazerParaATela(botaoCancelar, em: app)
        XCTAssertTrue(botaoCancelar.exists)
        XCTAssertTrue(app.staticTexts["etiqueta-bloqueio-\(posicaoID)"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["posicao-bloqueada-\(posicaoID)"].exists)

        // Volta para a lista de Minhas vagas
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(vaga.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(vaga.label.contains("Ana Cunha"))
    }

    func testBloqueiosListaEDesbloqueiaPeloPerfil() {
        let app = abrirVaga()
        abrirPerfil(app)
        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app)
        bloquear.tap()
        app.alerts.buttons["confirmar-bloqueio"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-indisponivel"].waitForExistence(timeout: Espera.aparecer))

        // Volta ao detalhe da vaga e à lista de vagas
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-nao-encontrada"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertFalse(app.buttons["vaga-40000000-0000-0000-0000-000000000001"].exists)

        // Abre a aba Conta e vai para a tela de bloqueios
        let abaConta = app.tabBars.buttons["Conta"]
        XCTAssertTrue(abaConta.waitForExistence(timeout: Espera.aparecer))
        abaConta.tap()

        let linkBloqueios = app.buttons["perfil-bloqueios"]
        trazerParaATela(linkBloqueios, em: app)
        XCTAssertTrue(linkBloqueios.waitForExistence(timeout: Espera.aparecer))
        linkBloqueios.tap()

        // Confere que a tela de bloqueios abriu com o item bloqueado
        XCTAssertTrue(app.descendants(matching: .any)["tela-bloqueios"].waitForExistence(timeout: Espera.aparecer))
        let botaoDesbloquear = app.buttons["desbloquear-30000000-0000-0000-0000-000000000001"]
        trazerParaATela(botaoDesbloquear, em: app)
        XCTAssertTrue(botaoDesbloquear.waitForExistence(timeout: Espera.aparecer))

        // Desbloqueia com confirmação
        botaoDesbloquear.tap()
        let confirmar = app.alerts.buttons["confirmar-desbloqueio"].firstMatch
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        confirmar.tap()

        // Confere que agora está no estado vazio
        XCTAssertTrue(app.descendants(matching: .any)["bloqueios-vazio"].waitForExistence(timeout: Espera.aparecer))

        // Volta para Meu Perfil e para a aba de Vagas: a vaga reaparece no feed
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let abaVagas = app.tabBars.buttons["Vagas no DF"]
        XCTAssertTrue(abaVagas.waitForExistence(timeout: Espera.aparecer))
        abaVagas.tap()
        XCTAssertTrue(app.buttons["vaga-40000000-0000-0000-0000-000000000001"].waitForExistence(timeout: Espera.aparecer))
    }
}
