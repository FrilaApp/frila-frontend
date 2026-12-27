import XCTest

/// A denúncia de imagem íntima e de violência contra a mulher e a regra na tela de bloquear, com as chaves ligadas e
/// desligadas, no tamanho padrão e em AX5. `FRILA_CAPTURAS_DIR` (opcional) grava as imagens.
@MainActor
final class DenunciaUrgenteEAceiteUITests: XCTestCase {
    private let vagaID = "40000000-0000-0000-0000-000000000001"
    private var sufixo = "padrao"

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrirPerfilDaCasa(_ extra: [String], ax5: Bool, letra: String? = nil) -> XCUIApplication {
        sufixo = ax5 ? "ax5" : letra == nil ? "padrao" : "xxxl"
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_MODO_CLARO", "-AppleLanguages", "(pt-BR)",
                               "-AppleLocale", "pt_BR", "-FRILA_SEM_ANIMACOES", "-FRILA_CACHE_VAZIO_UI_TEST",
                               "-FRILA_CADASTRO_UI_TEST"] + extra
        if let categoria = ax5 ? "UICTContentSizeCategoryAccessibilityXXXL" : letra {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", categoria]
        }
        app.launch()
        let vaga = app.buttons["vaga-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let abrir = app.descendants(matching: .any)["abrir-perfil-estabelecimento"].firstMatch
        rolarAteVer(abrir, em: app)
        tocar(abrir)
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-estabelecimento"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    private func rolarAteVer(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 20) {
        for _ in 0..<tentativas where !(elemento.exists && elemento.isHittable) { app.swipeUp(velocity: .slow) }
    }

    /// Na metade de cima: nem atrás do botão preso embaixo, nem sob o cabeçalho da folha.
    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 30) {
        let altura = app.windows.firstMatch.frame.height
        for _ in 0..<tentativas {
            if elemento.exists, elemento.isHittable, elemento.frame.minY > altura * 0.12, elemento.frame.midY < altura * 0.6 { return }
            let paraBaixo = !elemento.exists || elemento.frame.midY > altura * 0.4
            let de = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: paraBaixo ? 0.6 : 0.4))
            let ate = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: paraBaixo ? 0.35 : 0.65))
            de.press(forDuration: 0.05, thenDragTo: ate)
        }
    }

    private func escolher(_ identificador: String, em app: XCUIApplication) {
        let linha = app.buttons[identificador]
        rolarAte(linha, em: app)
        tocar(linha)
    }

    private func capturar(_ nome: String) {
        RunLoop.current.run(until: Date().addingTimeInterval(0.8))
        let captura = XCUIScreen.main.screenshot()
        let anexo = XCTAttachment(screenshot: captura)
        anexo.name = "\(nome)-\(sufixo)"
        anexo.lifetime = .keepAlways
        add(anexo)
        if let pasta = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_DIR"], !pasta.isEmpty {
            try? FileManager.default.createDirectory(atPath: pasta, withIntermediateDirectories: true)
            try? captura.pngRepresentation.write(to: URL(fileURLWithPath: "\(pasta)/\(nome)-\(sufixo).png"))
        }
    }

    private func abrirDenuncia(_ app: XCUIApplication) {
        let denunciar = app.buttons["denunciar"]
        rolarAteVer(denunciar, em: app)
        tocar(denunciar)
        XCTAssertTrue(app.buttons["enviar-denuncia"].waitForExistence(timeout: Espera.aparecer) || app.buttons["fechar-denuncia"].exists)
    }

    private func denunciaDeImagemIntima(ax5: Bool) {
        let app = abrirPerfilDaCasa(["-FRILA_DENUNCIA_URGENTE"], ax5: ax5)
        abrirDenuncia(app)
        XCTAssertTrue(app.buttons["motivo-denuncia-conteudo_intimo"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(app.buttons["motivo-denuncia-violencia_mulher"].exists)
        capturar("denuncia-motivos")
        escolher("motivo-denuncia-conteudo_intimo", em: app)
        XCTAssertTrue(app.buttons["denuncia-conteudo-nome"].waitForExistence(timeout: Espera.aparecer))

        let relato = app.descendants(matching: .any)["relato-denuncia"].firstMatch
        rolarAte(relato, em: app)
        tocar(relato)
        relato.typeText("Publicaram sem autorizacao.")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let enviar = app.buttons["enviar-denuncia"]
        rolarAteVer(enviar, em: app)
        tocar(enviar)
        let falta = app.descendants(matching: .any)["denuncia-conteudo-falta"].firstMatch
        XCTAssertTrue(falta.waitForExistence(timeout: Espera.aparecer), "sem as respostas, nada é enviado")
        for _ in 0..<12 where !(falta.isHittable && falta.frame.minY > 100) { app.swipeDown(velocity: .slow) }
        capturar("denuncia-falta-responder")

        escolher("denuncia-conteudo-nome", em: app)
        capturar("denuncia-perguntas")
        escolher("denuncia-papel-vitima", em: app)
        escolher("denuncia-idade-nao_sei", em: app)
        capturar("denuncia-idade")
        rolarAteVer(enviar, em: app)
        tocar(enviar)
        let resposta = app.descendants(matching: .any)["protocolo-denuncia"].firstMatch
        XCTAssertTrue(resposta.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(resposta.label.contains("O conteúdo já saiu do ar"), resposta.label)
        XCTAssertFalse(app.descendants(matching: .any)["prazo-denuncia"].exists)
        capturar("denuncia-enviada")
        let canais = app.descendants(matching: .any)["outros-canais-180"].firstMatch
        rolarAteVer(canais, em: app)
        XCTAssertTrue(canais.exists)
        capturar("denuncia-enviada-canais")
    }

    func testDenunciaDeImagemIntimaNoTamanhoPadrao() { denunciaDeImagemIntima(ax5: false) }
    func testDenunciaDeImagemIntimaEmAX5() { denunciaDeImagemIntima(ax5: true) }

    func testComAChaveDesligadaADenunciaEADeSempre() {
        let app = abrirPerfilDaCasa([], ax5: false)
        abrirDenuncia(app)
        XCTAssertTrue(app.buttons["motivo-denuncia-outro"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["motivo-denuncia-conteudo_intimo"].exists)
        XCTAssertFalse(app.buttons["motivo-denuncia-violencia_mulher"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["outros-canais-180"].exists)
        capturar("denuncia-chave-desligada")
    }

    private func bloqueioComARegra(ax5: Bool) {
        let app = abrirPerfilDaCasa(["-FRILA_ACEITE_DO_BLOQUEIO"], ax5: ax5)
        let bloquear = app.buttons["bloquear"]
        rolarAteVer(bloquear, em: app)
        tocar(bloquear)
        let regra = app.descendants(matching: .any)["regra-do-bloqueio"].firstMatch
        XCTAssertTrue(regra.waitForExistence(timeout: Espera.aparecer), "a regra aparece na tela de bloquear")
        XCTAssertFalse(app.alerts.firstMatch.exists)
        let confirmar = app.buttons["confirmar-bloqueio"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        conferirRegraJuntoDoBotao(regra, confirmar, em: app)
        // Na letra máxima a frase fica no fim da rolagem, junto dos botões.
        for _ in 0..<12 where !(regra.isHittable && regra.frame.minY < app.windows.firstMatch.frame.height * 0.4) {
            app.swipeUp(velocity: .slow)
        }
        capturar("bloqueio-regra")
        let termos = app.links["Termos de Uso"].firstMatch
        for _ in 0..<12 where !(termos.isHittable && termos.frame.midY < app.windows.firstMatch.frame.height * 0.7) {
            app.swipeUp(velocity: .slow)
        }
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        capturar("bloqueio-link")
        let quadro = termos.frame
        print("LINK \(sufixo) quadro=\(quadro) regra=\(regra.frame)")
        // Um toque só, no texto do link. Na letra máxima o quadro que o sistema informa pega também a linha de cima, e
        // o meio dele cai entre as duas: o texto está na metade de baixo.
        if quadro.height > 60 {
            app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: quadro.minX + quadro.width * 0.3, dy: quadro.maxY - quadro.height / 4)).tap()
        } else {
            termos.tap()
        }
        app.activate()
        let url = app.descendants(matching: .any)["ultima-url-aberta"].firstMatch
        XCTAssertTrue(url.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(url.value as? String, "https://frilabr.com/termos", "quadro do link: \(quadro)")
        rolarAteVer(confirmar, em: app)
        capturar("bloqueio-regra-botao")
        tocar(confirmar)
        XCTAssertTrue(bloquear.waitForNonExistence(timeout: Espera.aparecer), "o perfil fica indisponível")
    }

    /// Ninguém toca em Bloquear sem a frase à vista: com o botão na tela, o fim dela está logo acima dele.
    private func conferirRegraJuntoDoBotao(_ regra: XCUIElement, _ botao: XCUIElement, em app: XCUIApplication) {
        rolarAteVer(botao, em: app)
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        let janela = app.windows.firstMatch.frame
        XCTAssertTrue(botao.isHittable)
        XCTAssertLessThanOrEqual(regra.frame.maxY, botao.frame.minY + 1, "a frase fica acima do botão")
        XCTAssertLessThan(botao.frame.minY - regra.frame.maxY, 40, "nada separa a frase do botão")
        XCTAssertGreaterThan(regra.frame.maxY, janela.height * 0.1, "o fim da frase está na tela")
        capturar("bloqueio-regra-junto-do-botao")
    }

    func testRegraJuntoDoBotaoNaMaiorLetraComum() {
        let app = abrirPerfilDaCasa(["-FRILA_ACEITE_DO_BLOQUEIO"], ax5: false,
                                    letra: "UICTContentSizeCategoryExtraExtraExtraLarge")
        let bloquear = app.buttons["bloquear"]
        rolarAteVer(bloquear, em: app)
        tocar(bloquear)
        let regra = app.descendants(matching: .any)["regra-do-bloqueio"].firstMatch
        XCTAssertTrue(regra.waitForExistence(timeout: Espera.aparecer))
        conferirRegraJuntoDoBotao(regra, app.buttons["confirmar-bloqueio"], em: app)
    }

    func testBloqueioComARegraNoTamanhoPadrao() { bloqueioComARegra(ax5: false) }
    func testBloqueioComARegraEmAX5() { bloqueioComARegra(ax5: true) }

    /// A casa bloqueando um profissional, com a regra ligada: o texto da folha é o dela.
    func testACasaVeOAlcanceDoBloqueioDeUmProfissional() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "selecao-com-candidatos", "-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_MODO_CLARO",
                               "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-FRILA_SEM_ANIMACOES",
                               "-FRILA_ACEITE_DO_BLOQUEIO"]
        app.launch()
        let vaga = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let detalhe = app.descendants(matching: .any)["detalhe-vaga-contratante"]
        if !detalhe.waitForExistence(timeout: 10), vaga.exists, vaga.isHittable { vaga.tap() }
        let abrir = app.buttons["perfil-do-candidato-70000000-0000-0000-0000-000000000002"]
        rolarAteVer(abrir, em: app)
        tocar(abrir)
        let bloquear = app.buttons["bloquear"]
        rolarAteVer(bloquear, em: app)
        tocar(bloquear)
        let efeito = app.staticTexts["efeito-bloqueio"]
        XCTAssertTrue(efeito.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(efeito.label.hasSuffix("Outra pessoa da equipe também pode desfazer."), efeito.label)
        XCTAssertTrue(app.descendants(matching: .any)["regra-do-bloqueio"].firstMatch.exists)
        capturar("bloqueio-casa-bloqueia-profissional")
    }

    func testComAChaveDesligadaOBloqueioEODeSempre() {
        let app = abrirPerfilDaCasa([], ax5: false)
        let bloquear = app.buttons["bloquear"]
        rolarAteVer(bloquear, em: app)
        tocar(bloquear)
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.descendants(matching: .any)["regra-do-bloqueio"].exists)
        capturar("bloqueio-chave-desligada")
    }
}
