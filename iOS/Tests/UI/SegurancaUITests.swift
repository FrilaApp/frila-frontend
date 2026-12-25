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
            // O motivo inicial é "Assédio" (o padrão do modelo): só ele vem marcado antes da escolha.
            XCTAssertEqual(app.buttons[opcao].isSelected, opcao == "Assédio", "\(opcao): só o motivo padrão vem marcado")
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
        XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS 'vocês não se cruzam em novas vagas'")).firstMatch.exists)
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
        XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS 'vocês não se cruzam em novas vagas'")).firstMatch.exists)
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

    private func capturar(_ nome: String, em app: XCUIApplication) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    // MARK: - Telas do bloqueio, do lado do profissional (T13)

    private static let idDoBloqueado = "desbloquear-30000000-0000-0000-0000-000000000001"
    private static let antesDeBloquear = "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. Ele vale para a equipe de hoje do estabelecimento e, se houver, para outros estabelecimentos em que essas pessoas estejam. Você pode desfazer quando quiser no seu perfil."

    /// O texto exato na tela. Por predicado: consulta por rótulo não aceita mais de 128 caracteres.
    private func texto(_ exato: String, em raiz: XCUIElement) -> XCUIElement {
        raiz.descendants(matching: .any).matching(NSPredicate(format: "label == %@", exato)).firstMatch
    }

    private func bloquearPeloPerfil(_ app: XCUIApplication) {
        abrirPerfil(app)
        let bloquear = app.buttons["bloquear"]
        trazerParaATela(bloquear, em: app, tentativas: 20)
        bloquear.tap()
    }

    /// Bloqueia o estabelecimento da vaga e abre a lista de bloqueados pela Conta.
    private func abrirListaComOEstabelecimentoBloqueado(_ extras: [String] = []) -> XCUIApplication {
        let app = abrirVaga(extras)
        bloquearPeloPerfil(app)
        app.alerts.buttons["confirmar-bloqueio"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-indisponivel"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-nao-encontrada"].waitForExistence(timeout: Espera.aparecer))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        tocar(app.tabBars.buttons["Conta"])
        let lista = app.buttons["perfil-bloqueios"]
        trazerParaATela(lista, em: app, tentativas: 20)
        tocar(lista)
        XCTAssertTrue(app.descendants(matching: .any)["tela-bloqueios"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func pedirDesbloqueio(_ app: XCUIApplication) {
        let botao = app.buttons[Self.idDoBloqueado]
        trazerParaATela(botao, em: app, tentativas: 20)
        botao.tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: Espera.aparecer))
    }

    func testAntesDeBloquearOEstabelecimentoDizQueOutrosPodemEntrarJunto() {
        let app = abrirVaga()
        bloquearPeloPerfil(app)
        let alerta = app.alerts.firstMatch
        XCTAssertTrue(alerta.waitForExistence(timeout: Espera.aparecer))
        capturar("bloqueio-antes-de-bloquear", em: app)
        XCTAssertTrue(texto(Self.antesDeBloquear, em: alerta).exists, "a confirmação diz o alcance do bloqueio")
    }

    func testListaDeBloqueadosDizQueOutrosPodemAparecerAli() {
        let app = abrirListaComOEstabelecimentoBloqueado()
        capturar("bloqueio-lista", em: app)
        XCTAssertTrue(texto("Se você bloqueou um estabelecimento, outros em que as mesmas pessoas estejam também podem aparecer aqui. Desbloquear um pode desbloquear os outros.", em: app).exists)
    }

    func testDesbloquearPedeConfirmacaoEManterBloqueioNaoDesfazNada() {
        let app = abrirListaComOEstabelecimentoBloqueado()
        pedirDesbloqueio(app)
        let alerta = app.alerts.firstMatch
        capturar("bloqueio-antes-de-desbloquear", em: app)
        let mensagem = alerta.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Ao desbloquear ' AND label CONTAINS 'vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio.'")).firstMatch
        XCTAssertTrue(mensagem.exists, "o texto avisa o que mais pode ser desbloqueado")
        XCTAssertTrue(alerta.buttons["Desbloquear"].exists)
        tocar(alerta.buttons["Manter bloqueio"])
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer), "o bloqueio continua")
    }

    func testDepoisDeDesbloquearHaORecadoEOBotaoDeBloquearDeNovo() {
        let app = abrirListaComOEstabelecimentoBloqueado()
        pedirDesbloqueio(app)
        tocar(app.alerts.buttons["confirmar-desbloqueio"].firstMatch)
        let recado = app.descendants(matching: .any)["recado-desbloqueio"]
        XCTAssertTrue(recado.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(recado.label.hasSuffix("foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto."), recado.label)
        XCTAssertTrue(app.descendants(matching: .any)["bloqueios-vazio"].exists, "a lista foi relida")
        capturar("bloqueio-depois-de-desbloquear", em: app)

        let deNovo = app.buttons["bloquear-de-novo"]
        XCTAssertTrue(deNovo.label.hasPrefix("Bloquear ") && deNovo.label.hasSuffix(" de novo"), deNovo.label)
        tocar(deNovo)
        let alerta = app.alerts.firstMatch
        XCTAssertTrue(alerta.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(texto(Self.antesDeBloquear, em: alerta).exists, "a mesma confirmação do bloqueio normal")
        tocar(alerta.buttons["confirmar-bloqueio-de-novo"].firstMatch)
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer), "voltou para a lista")
        XCTAssertFalse(recado.exists)
    }

    func testBloqueioEDesbloqueioComALetraMaxima() {
        let app = abrirListaComOEstabelecimentoBloqueado(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        capturar("bloqueio-lista-ax5", em: app)
        pedirDesbloqueio(app)
        capturar("bloqueio-antes-de-desbloquear-ax5", em: app)
        XCTAssertTrue(app.alerts.buttons["Manter bloqueio"].isHittable, "manter o bloqueio fica ao alcance")
        tocar(app.alerts.buttons["confirmar-desbloqueio"].firstMatch)
        let recado = app.descendants(matching: .any)["recado-desbloqueio"].firstMatch
        XCTAssertTrue(recado.waitForExistence(timeout: Espera.aparecer))
        // A tela vai até o recado: o começo dele fica à vista, abaixo da barra, sem a pessoa procurar.
        let barra = app.navigationBars.firstMatch.frame.maxY
        let meio = app.windows.firstMatch.frame.midY
        let aVista = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in recado.frame.minY >= barra - 1 && recado.frame.minY < meio }, object: recado)
        XCTAssertEqual(XCTWaiter.wait(for: [aVista], timeout: 5), .completed, "o começo do recado fica à vista: \(recado.frame)")
        capturar("bloqueio-depois-de-desbloquear-ax5", em: app)
        let deNovo = app.buttons["bloquear-de-novo"]
        trazerAcimaDoRodape(deNovo, rodape: app.tabBars.firstMatch, em: app, tentativas: 20)
        capturar("bloqueio-bloquear-de-novo-ax5", em: app)
        XCTAssertTrue(deNovo.isHittable && deNovo.frame.maxY <= app.tabBars.firstMatch.frame.minY, "o botão fica ao alcance: \(deNovo.frame)")
        tocar(deNovo)
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: Espera.aparecer))
        capturar("bloqueio-de-novo-confirmacao-ax5", em: app)
        tocar(app.alerts.buttons["confirmar-bloqueio-de-novo"].firstMatch)
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer))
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
