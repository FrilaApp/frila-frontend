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

    /// Antes do aceite, a vaga diz onde denunciar e bloquear a casa: a linha no fim abre o perfil, onde os dois ficam.
    func testDetalheLevaADenunciarEBloquearACasa() {
        let app = abrirVaga()
        let linha = app.buttons["denunciar-ou-bloquear-a-casa"]
        trazerParaATela(linha, em: app)
        XCTAssertEqual(linha.label, "Denunciar ou bloquear a casa")
        XCTAssertAlvoMinimo(linha.frame.height)
        let captura = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        captura.name = "detalhe-denunciar-ou-bloquear"
        captura.lifetime = .keepAlways
        add(captura)
        linha.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-estabelecimento"].waitForExistence(timeout: Espera.aparecer))
        for acao in ["denunciar", "bloquear"] {
            let botao = app.buttons[acao]
            trazerParaATela(botao, em: app)
            XCTAssertTrue(botao.isEnabled)
        }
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
        rolarAcimaDoRodape(relato, rodape: app.buttons["enviar-denuncia"], em: app)
        relato.tap()
        relato.typeText("Relato de risco ocorrido no estabelecimento.")
        XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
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
        escolherMotivo("Assédio", em: app)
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

        // No iOS 26 da CI o "Ok" é desenhado, mas a barra vem sem o botão na árvore: aí a medida é o topo da barra e, se
        // nem a barra vier, o topo do teclado. A mensagem de falha diz qual foi.
        let botaoOk = app.buttons["recolher-teclado"]
        let barra = app.toolbars.firstMatch
        let borda: CGFloat
        let medidaUsada: String
        if botaoOk.exists {
            XCTAssertTrue(botaoOk.isHittable && botaoOk.frame.maxY <= teclado.frame.minY, "o Ok fica à vista, acima do teclado: \(botaoOk.frame)")
            (borda, medidaUsada) = (botaoOk.frame.minY, "topo do botão Ok")
        } else if barra.exists, barra.frame.maxY <= teclado.frame.minY {
            (borda, medidaUsada) = (barra.frame.minY, "topo da barra do Ok")
        } else {
            (borda, medidaUsada) = (teclado.frame.minY, "topo do teclado")
        }
        // Sem fechar o teclado dá para chegar ao botão e enviar, também na letra máxima. O arrasto começa no conteúdo, pela
        // margem: a faixa do "Ok", logo acima das teclas, é do teclado e não rola; sobre o texto, o arrasto move o cursor.
        for _ in 0..<20 where !(enviar.isHittable && enviar.frame.maxY <= borda) {
            let margem = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 8, dy: borda - 16))
            margem.press(forDuration: 0.05, thenDragTo: margem.withOffset(CGVector(dx: 0, dy: -100)), withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        esperarParar(enviar)
        capturar("\(nome)-botao", em: app)
        XCTAssertTrue(teclado.exists, "o teclado segue aberto")
        XCTAssertEqual(relato.value as? String, texto, "o relato continua inteiro")
        XCTAssertTrue(enviar.isEnabled && enviar.frame.minY >= topo && enviar.frame.maxY <= borda,
                      "o envio fica inteiro acima do \(medidaUsada) (y=\(borda)): \(enviar.frame), topo \(topo), teclado \(teclado.frame)")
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
        escolherMotivo("Assédio", em: app)
        let preso = enviar.frame
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        rolarAcimaDoRodape(relato, rodape: enviar, em: app)
        relato.tap()
        relato.typeText("Relato de teste com mais de dez letras.")
        XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: Espera.aparecer))
        esperarParar(enviar)
        XCTAssertEqual(enviar.frame.minY, preso.minY, accuracy: 1, "o botão volta ao lugar")
        enviar.tap()
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-denuncia"].waitForExistence(timeout: Espera.aparecer))
    }

    /// Fechado pelo "Ok" e aberto de novo, o teclado não pode ficar por cima do botão.
    func testReabrirOTecladoMantemOEnvioInteiroAcimaDele() {
        let app = abrirVaga()
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app)
        app.buttons["denunciar"].tap()
        let enviar = app.buttons["enviar-denuncia"]
        XCTAssertTrue(enviar.waitForExistence(timeout: Espera.aparecer))
        escolherMotivo("Assédio", em: app)
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        rolarAcimaDoRodape(relato, rodape: enviar, em: app)
        relato.tap()
        relato.typeText("Relato de teste com mais de dez letras.")
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer), "o teclado abre")
        for abertura in 2...3 {
            XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
            XCTAssertTrue(teclado.waitForNonExistence(timeout: Espera.aparecer))
            esperarParar(enviar)
            rolarAcimaDoRodape(relato, rodape: enviar, em: app)
            relato.tap()
            XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer), "o teclado abre de novo")
            esperarParar(enviar)
            let ok = app.buttons["recolher-teclado"]
            let borda = ok.exists ? ok.frame.minY : teclado.frame.minY
            XCTAssertTrue(enviar.isHittable && enviar.frame.maxY <= borda,
                          "abertura \(abertura): o envio fica inteiro acima do teclado (y=\(borda)): \(enviar.frame)")
        }
    }

    /// Na letra máxima, sem motivo, a frase que diz o que falta aparece inteira, com o envio desligado.
    func testSemMotivoAFolhaDizOQueFaltaNaLetraMaxima() {
        let app = abrirVaga(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        abrirPerfil(app)
        trazerParaATela(app.buttons["denunciar"], em: app, tentativas: 20)
        app.buttons["denunciar"].tap()
        let janela = app.windows.firstMatch.frame
        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<20 where !(relato.isHittable && relato.frame.minY + 60 <= janela.maxY) { app.swipeUp(velocity: .slow) }
        relato.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 40, dy: 30)).tap()
        relato.typeText("Relato de teste com mais de dez letras.")
        XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
        let enviar = app.buttons["enviar-denuncia"]
        for _ in 0..<12 where !(enviar.isHittable && enviar.frame.maxY <= janela.maxY) { app.swipeUp(velocity: .slow) }
        esperarParar(enviar)
        capturar("denuncia-falta-o-motivo-ax5", em: app)
        let falta = app.descendants(matching: .any)["falta-o-motivo-da-denuncia"].firstMatch
        XCTAssertTrue(falta.exists, "sem motivo, a folha diz o que falta")
        XCTAssertTrue(falta.frame.minX >= janela.minX && falta.frame.maxX <= janela.maxX && falta.frame.maxY <= enviar.frame.minY, "\(falta.frame)")
        XCTAssertFalse(enviar.isEnabled)
    }

    /// A folha abre sem motivo marcado: quem vai enviar escolhe um. A lista fica acima do relato.
    private func escolherMotivo(_ motivo: String, em app: XCUIApplication) {
        let opcao = app.buttons[motivo]
        let enviar = app.buttons["enviar-denuncia"]
        let tela = app.windows.firstMatch.frame
        XCTAssertTrue(opcao.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<12 {
            // Na letra máxima o botão está no fim da rolagem, e não preso embaixo.
            let limite = enviar.isHittable && enviar.frame.minY > opcao.frame.minY ? enviar.frame.minY : tela.maxY
            if opcao.isHittable, opcao.frame.maxY <= limite { break }
            if opcao.frame.minY < tela.midY { app.swipeDown(velocity: .slow) } else { app.swipeUp(velocity: .slow) }
        }
        esperarParar(opcao)
        opcao.tap()
        XCTAssertTrue(opcao.isSelected, "\(motivo) fica marcado")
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
        app.launchArguments = ["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "painel-contratante", "-FRILA_ACEITE_DO_BLOQUEIO"]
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
        // Há turno confirmado com este profissional: a confirmação é a folha.
        tocar(app.buttons["confirmar-bloqueio"])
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
            "-FRILA_ACEITE_DO_BLOQUEIO",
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
        XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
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
        // Há turno confirmado: a confirmação é a folha, com o mesmo efeito escrito.
        let efeito = app.staticTexts["efeito-bloqueio"]
        XCTAssertTrue(efeito.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(efeito.label.contains("vocês não se cruzam em novas vagas"), efeito.label)
        tocar(app.buttons["nao-bloquear"])
        esperarHabilitado(bloquear, true)
        XCTAssertTrue(bloquear.isEnabled)

        tocar(bloquear)
        tocar(app.buttons["confirmar-bloqueio"])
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
            "-FRILA_ACEITE_DO_BLOQUEIO",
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
        XCTAssertTrue(fecharTecladoPeloOk(app), "o teclado fecha pelo Ok")
        XCTAssertTrue(app.descendants(matching: .any)["falta-o-motivo-da-denuncia"].waitForExistence(timeout: Espera.aparecer), "sem motivo, a folha diz o que falta")
        XCTAssertFalse(enviar.isEnabled)
        capturar("denuncia-falta-o-motivo", em: app)
        escolherMotivo("Discriminação", em: app)
        XCTAssertTrue(app.descendants(matching: .any)["falta-o-motivo-da-denuncia"].waitForNonExistence(timeout: Espera.aparecer))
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
        // O turno está em andamento: a folha diz que continua e não oferece cancelar.
        let efeito = app.staticTexts["efeito-bloqueio"]
        XCTAssertTrue(efeito.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(efeito.label, "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela. Outra pessoa da equipe também pode desfazer.", "com a regra ligada, o texto da casa é o dela")
        let emAndamento = app.staticTexts["turno-no-bloqueio-\(turnoID)"]
        XCTAssertTrue(emAndamento.label.hasPrefix("O turno deste profissional na casa "), emAndamento.label)
        XCTAssertFalse(app.buttons["cancelar-turno-no-bloqueio-\(turnoID)"].exists)
        XCTAssertFalse(app.staticTexts["como-cancelar"].exists)
        tocar(app.buttons["nao-bloquear"])
        esperarHabilitado(bloquear, true)
        XCTAssertTrue(bloquear.isEnabled)

        tocar(bloquear)
        tocar(app.buttons["confirmar-bloqueio"])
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
        XCTAssertTrue(app.buttons["manter-bloqueio"].waitForExistence(timeout: Espera.aparecer), "a folha de confirmação abre")
    }

    private static let fraseDeSeguranca = "Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio."

    /// Rola a folha até o fim do texto ficar acima do que cobre o pé dela, e confere que a frase de segurança se lê.
    private func lerOTextoAteOFim(_ app: XCUIApplication, letraMaxima: Bool) {
        let texto = app.staticTexts["efeito-desbloqueio"]
        XCTAssertTrue(texto.label.hasSuffix(Self.fraseDeSeguranca), texto.label)
        let manter = app.buttons["manter-bloqueio"]
        let fim = { letraMaxima ? app.windows.firstMatch.frame.maxY : manter.frame.minY }
        for _ in 0..<10 where texto.frame.maxY > fim() {
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: -200)), withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        XCTAssertLessThanOrEqual(texto.frame.maxY, fim(), "o fim do texto, com a frase de segurança, se lê: \(texto.frame)")
    }

    private func conferirQueArrastarMantem(_ app: XCUIApplication) {
        pedirDesbloqueio(app)
        let titulo = app.staticTexts["Desbloquear este perfil?"]
        XCTAssertTrue(titulo.waitForExistence(timeout: Espera.aparecer))
        let de = titulo.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2))
        de.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)), withVelocity: .fast, thenHoldForDuration: 0.1)
        XCTAssertTrue(app.buttons["manter-bloqueio"].waitForNonExistence(timeout: Espera.aparecer), "arrastar fecha a folha")
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer), "o nome segue na lista")
        XCTAssertFalse(app.descendants(matching: .any)["recado-desbloqueio"].exists)
        // Sai e volta: a lista é lida de novo no servidor, e o bloqueio continua lá.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let lista = app.buttons["perfil-bloqueios"]
        trazerParaATela(lista, em: app, tentativas: 20)
        tocar(lista)
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer), "nada foi enviado")
    }

    func testArrastarAFolhaDeDesbloquearMantemOBloqueio() {
        conferirQueArrastarMantem(abrirListaComOEstabelecimentoBloqueado())
    }

    func testArrastarAFolhaDeDesbloquearMantemOBloqueioComALetraMaxima() {
        conferirQueArrastarMantem(abrirListaComOEstabelecimentoBloqueado(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]))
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
        conferirSemOParagrafoAntigo(app)
        XCTAssertTrue(texto("Se você bloqueou um estabelecimento, outros em que as mesmas pessoas estejam também podem aparecer aqui. Desbloquear um pode desbloquear os outros.", em: app).exists)
    }

    /// O parágrafo que dizia "que você bloqueou" saiu: na lista podem aparecer estabelecimentos que a pessoa não bloqueou.
    private func conferirSemOParagrafoAntigo(_ app: XCUIApplication) {
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Pessoas e estabelecimentos que você bloqueou'")).firstMatch.exists)
    }

    func testListaSoComPessoasTemSoOTituloEALista() {
        let app = XCUIApplication()
        let turnoID = "82000000-0000-0000-0000-000000000001"
        let posicaoID = "82000000-0000-0000-0000-000000000002"
        // Sem o atalho de "Minhas vagas": é preciso a casa inteira, com as abas.
        app.launchArguments = ["-FRILA_SCENARIO", "checkin-confirmado", "-FRILA_CACHE_VAZIO_UI_TEST", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-FRILA_ACEITE_DO_BLOQUEIO"]
        app.launch()
        let vaga = app.buttons["vaga-contratante-40000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let acompanhar = app.buttons["acompanhar-turno-\(turnoID)"]
        trazerParaATela(acompanhar, em: app)
        tocar(acompanhar)
        let bloquear = app.buttons["bloquear-\(posicaoID)"]
        trazerParaATela(bloquear, em: app, tentativas: 20)
        tocar(bloquear)
        tocar(app.buttons["confirmar-bloqueio"])
        // A tela do turno esconde as abas: volta até elas aparecerem.
        let conta = app.tabBars.buttons["Conta"]
        for _ in 0..<3 where !(conta.exists && conta.isHittable) {
            app.navigationBars.buttons.element(boundBy: 0).tap()
            _ = conta.waitForExistence(timeout: 2)
        }
        tocar(conta)
        let lista = app.buttons["estabelecimento-bloqueios"]
        trazerParaATela(lista, em: app, tentativas: 20)
        tocar(lista)
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'desbloquear-'")).firstMatch.waitForExistence(timeout: Espera.aparecer))
        capturar("bloqueio-lista-so-pessoas", em: app)
        conferirSemOParagrafoAntigo(app)
        XCTAssertFalse(app.descendants(matching: .any)["bloqueios-alcance"].exists, "a frase dos estabelecimentos não vale para pessoas")
    }

    func testListaVaziaTemSoOEstadoVazio() {
        let app = abrirVaga()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        tocar(app.tabBars.buttons["Conta"])
        let lista = app.buttons["perfil-bloqueios"]
        trazerParaATela(lista, em: app, tentativas: 20)
        tocar(lista)
        XCTAssertTrue(app.descendants(matching: .any)["bloqueios-vazio"].waitForExistence(timeout: Espera.aparecer))
        capturar("bloqueio-lista-vazia", em: app)
        XCTAssertTrue(texto("Quando você bloquear uma pessoa ou um estabelecimento, eles aparecerão aqui.", em: app).exists || app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'eles aparecerão aqui'")).firstMatch.exists)
        conferirSemOParagrafoAntigo(app)
        XCTAssertFalse(app.descendants(matching: .any)["bloqueios-alcance"].exists)
    }

    func testDesbloquearPedeConfirmacaoEManterBloqueioNaoDesfazNada() {
        let app = abrirListaComOEstabelecimentoBloqueado()
        pedirDesbloqueio(app)
        capturar("bloqueio-antes-de-desbloquear", em: app)
        let mensagem = app.staticTexts["efeito-desbloqueio"].label
        XCTAssertTrue(mensagem.hasPrefix("Ao desbloquear ") && mensagem.hasSuffix("vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. " + Self.fraseDeSeguranca), mensagem)
        XCTAssertEqual(app.buttons["manter-bloqueio"].label, "Manter bloqueio")
        XCTAssertEqual(app.buttons["confirmar-desbloqueio"].label, "Desbloquear")
        lerOTextoAteOFim(app, letraMaxima: false)
        tocar(app.buttons["manter-bloqueio"])
        XCTAssertTrue(app.buttons[Self.idDoBloqueado].waitForExistence(timeout: Espera.aparecer), "o bloqueio continua")
    }

    func testDepoisDeDesbloquearHaORecadoEOBotaoDeBloquearDeNovo() {
        let app = abrirListaComOEstabelecimentoBloqueado()
        pedirDesbloqueio(app)
        tocar(app.buttons["confirmar-desbloqueio"])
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
        lerOTextoAteOFim(app, letraMaxima: true)
        capturar("bloqueio-desbloquear-fim-do-texto-ax5", em: app)
        let manter = app.buttons["manter-bloqueio"]
        trazerAcimaDoRodape(manter, rodape: app.tabBars.firstMatch, em: app, tentativas: 10)
        capturar("bloqueio-desbloquear-botoes-ax5", em: app)
        XCTAssertTrue(manter.isHittable, "manter o bloqueio fica ao alcance")
        let soltar = app.buttons["confirmar-desbloqueio"]
        trazerAcimaDoRodape(soltar, rodape: app.tabBars.firstMatch, em: app, tentativas: 10)
        tocar(soltar)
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
        let confirmar = app.buttons["confirmar-desbloqueio"]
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
