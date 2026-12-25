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
        rolarAcimaDoRodape(relato, rodape: app.buttons["enviar-denuncia"], em: app)
        relato.tap()
        relato.typeText("Relato de risco ocorrido no estabelecimento.")
        app.buttons["recolher-teclado"].tap()
        tocar(enviar)
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.descendants(matching: .any)["prazo-denuncia"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["aviso-risco-imediato-confirmacao"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-190"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["atalho-emergencia-180"].exists)
    }

    /// Com qualquer motivo, o 190 e o 180 estão à vista ao abrir a folha, antes do botão de enviar e sem rolar.
    func testDenunciaMostra190E180ComQualquerMotivo() {
        let app = abrirVaga()
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        XCTAssertTrue(enviar.waitForExistence(timeout: Espera.aparecer))
        let frases = [
            ("aviso-risco-imediato", "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)"),
            ("aviso-violencia-contra-a-mulher", "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora."),
        ]
        func conferir(_ quando: String) {
            var anterior: CGFloat = 0
            for (id, texto) in frases {
                let frase = app.staticTexts[id]
                XCTAssertTrue(frase.exists && frase.isHittable, "\(quando): \(id) à vista")
                guard frase.exists else { return }
                XCTAssertEqual(frase.label, texto)
                XCTAssertGreaterThanOrEqual(frase.frame.minY, anterior, "\(quando): na ordem")
                XCTAssertLessThanOrEqual(frase.frame.maxY, enviar.frame.minY, "\(quando): inteira, acima do botão")
                anterior = frase.frame.maxY
            }
        }
        conferir("ao abrir")
        capturar("denuncia-190-e-180", em: app)
        for motivo in ["Discriminação", "Risco à segurança", "Outro", "Assédio"] {
            let opcao = app.buttons[motivo]
            for _ in 0..<4 where !(opcao.isHittable && opcao.frame.maxY <= enviar.frame.minY) { app.swipeUp(velocity: .slow) }
            opcao.tap()
            XCTAssertTrue(opcao.isSelected)
            for _ in 0..<4 where !app.staticTexts[frases[0].0].isHittable { app.swipeDown(velocity: .slow) }
            conferir(motivo)
        }
    }

    /// Com a letra máxima dá para ler as duas frases inteiras rolando, e nada passa da largura da tela.
    func testDenunciaMostra190E180ComALetraMaxima() {
        let app = abrirVaga(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app)
        app.buttons["denunciar"].tap()
        XCTAssertTrue(app.buttons["enviar-denuncia"].waitForExistence(timeout: Espera.aparecer))
        let janela = app.windows.firstMatch.frame
        for (n, id) in ["aviso-risco-imediato", "aviso-violencia-contra-a-mulher"].enumerated() {
            let frase = app.staticTexts[id]
            XCTAssertTrue(frase.exists, id)
            XCTAssertGreaterThanOrEqual(frase.frame.minX, janela.minX)
            XCTAssertLessThanOrEqual(frase.frame.maxX, janela.maxX)
            capturar("denuncia-190-e-180-ax5-\(n)-comeco", em: app)
            for _ in 0..<12 where frase.frame.maxY > janela.maxY - 20 { app.swipeUp(velocity: .slow) }
            XCTAssertLessThanOrEqual(frase.frame.maxY, janela.maxY, "o fim da frase aparece")
            capturar("denuncia-190-e-180-ax5-\(n)-fim", em: app)
        }
    }

    /// Com o teclado aberto dá para escrever vendo o que se escreve, e o envio segue ao alcance, acima do teclado.
    private func conferirRelatoComOTecladoAberto(ax5: Bool) {
        let app = abrirVaga(ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app, tentativas: 20)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        // O campo pode ser mais alto que a área livre: basta o começo dele livre para tocar.
        for _ in 0..<20 where !(relato.isHittable && relato.frame.minY + 60 <= (ax5 ? app.windows.firstMatch.frame.maxY : enviar.frame.minY)) {
            app.swipeUp(velocity: .slow)
        }
        relato.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 40, dy: 30)).tap()
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer), "o teclado abre")
        let texto = "Relato de teste com mais de dez letras."
        relato.typeText(texto)
        esperarParar(relato)
        let nome = "denuncia-relato-teclado\(ax5 ? "-ax5" : "")"
        capturar(nome, em: app)
        let topo = app.navigationBars["Denunciar"].frame.maxY
        let medida = "relato \(relato.frame), teclado \(teclado.frame), topo \(topo)"
        print("MEDIDA ax5=\(ax5): \(medida)")
        // O quadro do campo vem cortado pelo teclado: a contagem, logo abaixo dele, prova que a última linha está livre.
        // Os 44 pt são da barra de sugestões, que fica acima das teclas.
        let contagem = app.staticTexts["contador-relato-denuncia"]
        XCTAssertTrue(contagem.frame.minY >= relato.frame.maxY && contagem.frame.minY <= teclado.frame.minY - 44, "a linha em que se escreve aparece: contagem \(contagem.frame), \(medida)")
        XCTAssertGreaterThanOrEqual(relato.frame.maxY - max(relato.frame.minY, topo), ax5 ? 64 : 44, "com ao menos uma linha inteira: \(medida)")
        XCTAssertFalse(enviar.exists && enviar.frame.intersects(relato.frame), "o botão não cobre o relato: \(medida)")

        let ok = app.buttons["recolher-teclado"]
        if ax5 {
            // Na letra máxima, com o teclado aberto, o envio aparece depois do "Ok".
            XCTAssertTrue(ok.isHittable && ok.frame.maxY <= teclado.frame.minY, "o Ok fica à vista, acima do teclado: \(ok.frame)")
            ok.tap()
            XCTAssertTrue(teclado.waitForNonExistence(timeout: Espera.aparecer), "o Ok fecha o teclado")
            XCTAssertEqual(relato.value as? String, texto, "o relato continua inteiro")
            trazerParaATela(enviar, em: app, tentativas: 15)
            esperarParar(enviar)
            capturar("\(nome)-botao", em: app)
            let janela = app.windows.firstMatch.frame
            XCTAssertTrue(enviar.isEnabled && enviar.isHittable && enviar.frame.minY >= topo && enviar.frame.maxY <= janela.maxY, "o envio fica visível e tocável: \(enviar.frame) em \(janela)")
        } else {
            // Sem fechar o teclado dá para chegar ao botão e enviar. O arrasto começa no conteúdo, pela margem: a faixa do
            // "Ok", logo acima das teclas, é do teclado e não rola; sobre o texto, o arrasto move o cursor.
            for _ in 0..<20 where !(enviar.isHittable && enviar.frame.maxY <= ok.frame.minY) {
                let margem = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 8, dy: ok.frame.minY - 16))
                margem.press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 0, dy: -100)), withVelocity: .slow, thenHoldForDuration: 0.2)
            }
            esperarParar(enviar)
            capturar("\(nome)-botao", em: app)
            XCTAssertTrue(teclado.exists, "o teclado segue aberto")
            XCTAssertTrue(enviar.isEnabled && enviar.isHittable && enviar.frame.maxY <= ok.frame.minY, "o envio fica ao alcance, acima do Ok: \(enviar.frame), Ok \(ok.frame)")
        }
        enviar.tap()
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer), "o toque envia")
        XCTAssertTrue(enviar.waitForNonExistence(timeout: Espera.aparecer), "enviada, o botão sai: não dá para enviar de novo")
    }

    /// Dois quadros iguais seguidos: a rolagem parou, e o toque não vai só freá-la.
    private func esperarParar(_ elemento: XCUIElement) {
        var anterior = CGRect.null
        for _ in 0..<20 where elemento.frame != anterior {
            anterior = elemento.frame
            RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        }
    }

    /// Fechado o teclado, o botão volta a ficar preso embaixo, e o envio funciona dali.
    func testFecharOTecladoPrendeOEnvioEmbaixo() {
        let app = abrirVaga()
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        XCTAssertTrue(enviar.waitForExistence(timeout: Espera.aparecer))
        let preso = enviar.frame
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        rolarAcimaDoRodape(relato, rodape: enviar, em: app)
        relato.tap()
        relato.typeText("Relato de teste com mais de dez letras.")
        app.buttons["recolher-teclado"].tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: Espera.aparecer))
        esperarParar(enviar)
        XCTAssertEqual(enviar.frame.minY, preso.minY, accuracy: 1, "o botão volta ao lugar")
        enviar.tap()
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
    }

    func testRelatoEEnvioComOTecladoAberto() { conferirRelatoComOTecladoAberto(ax5: false) }
    func testRelatoEEnvioComOTecladoAbertoEALetraMaxima() { conferirRelatoComOTecladoAberto(ax5: true) }

    private func capturar(_ nome: String, em app: XCUIApplication) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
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
        rolarAcimaDoRodape(relato, rodape: app.buttons["enviar-denuncia"], em: app)
        relato.tap()
        let recolherTeclado = app.buttons["recolher-teclado"]
        if recolherTeclado.waitForExistence(timeout: 2) {
            XCTAssertTrue(recolherTeclado.isHittable)
        }
        relato.typeText("Relato de incidente durante o turno.")
        app.buttons["recolher-teclado"].tap()
        tocar(enviar)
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
        rolarAcimaDoRodape(relato, rodape: app.buttons["enviar-denuncia"], em: app)
        relato.tap()
        let recolherTeclado = app.buttons["recolher-teclado"]
        if recolherTeclado.waitForExistence(timeout: 2) {
            XCTAssertTrue(recolherTeclado.isHittable)
        }
        relato.typeText("Relato de conduta durante o atendimento.")
        app.buttons["recolher-teclado"].tap()
        tocar(enviar)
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
