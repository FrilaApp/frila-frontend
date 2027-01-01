import XCTest

/// Lotes 2 e 3 da conferência visual da 1.1: a chamada direta de ponta a ponta no dublê (V1
/// Acompanhar chamadas, V2 chamada recebida, V3 Preferências, V5 Chamar de novo no turno cumprido) e
/// o turno não verificado nos dois lados (V4, parte iOS da B6).
@MainActor
final class ChamadaDiretaCompletaUITests: XCTestCase {
    /// Os identificadores dos cartões levam o UUID como o Swift o escreve, em maiúsculas.
    private let vagaComChamadaAberta = "C1000000-0000-0000-0000-000000000002"
    private let vagaComChamadaRecusada = "C1000000-0000-0000-0000-000000000003"
    private let chamadaRecebida = "c2000000-0000-0000-0000-000000000001"
    private let turnoDoProfissional = "22000000-0000-0000-0000-000000000001"
    private let turnoDaCasa = "82000000-0000-0000-0000-000000000001"
    private let profissionalDoTurno = "80000000-0000-0000-0000-000000000001"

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

    // MARK: Com o valor em foco, o rodapé sai

    /// Abre a chamada direta pela equipe de confiança e digita o valor.
    private func abrirComValor(_ digitado: String = "180", letra: String? = nil) -> XCUIApplication {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"]
                        + (letra.map { ["-UIPreferredContentSizeCategoryName", $0] } ?? []))
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()
        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10), "a folha da chamada abre")
        rolarAte(valor, em: app)
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText(digitado)
        return app
    }

    private static let letraMaxima = "UICTContentSizeCategoryAccessibilityXXXL"

    /// O pé do cabeçalho da folha, onde começa o que se vê.
    private func peDoCabecalho(_ app: XCUIApplication) -> CGFloat {
        app.navigationBars["Chamar profissional"].frame.maxY
    }

    func testComOValorEmFocoORodapeSaiEAChaveFicaAVista() {
        let app = abrirComValor()
        let enviar = app.buttons["enviar-chamada"]
        let confirmo = app.switches["confirmar-total-chamada"]
        XCTAssertTrue(confirmo.waitForExistence(timeout: 5))
        XCTAssertTrue(esperarParar(confirmo))
        anexar(app, "chamada-valor-em-foco")
        XCTAssertFalse(enviar.exists, "o rodapé sai enquanto se digita o valor")
        conferirChaveAcimaDoOk(app)
        XCTAssertTrue(app.textFields["total-chamada-centavos"].frame.minY >= peDoCabecalho(app), "e o valor segue à vista")
        XCTAssertEqual(confirmo.value as? String, "0")

        tocarNaChave(confirmo)
        XCTAssertTrue(esperarLigada(confirmo), "um toque liga")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 3), "e fecha o teclado")
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o botão volta")
        XCTAssertTrue(esperarHabilitado(enviar), "ligado")
    }

    /// Com o teclado já aberto por outro campo, a chave também vem à vista.
    func testDoResponsavelAoValorAChaveFicaAVista() {
        let app = abrirComValor()
        let responsavel = app.textFields["responsavel-chamada"]
        XCTAssertTrue(esperarParar(responsavel))
        responsavel.tap()
        XCTAssertTrue(esperarFocoDoTeclado(responsavel, timeout: 5))
        // O rodapé cobre o valor: rola como a pessoa rola, sem fechar o teclado, até o campo ficar inteiro acima dele.
        let valor = app.textFields["total-chamada-centavos"]
        let falta = app.staticTexts["chamada-o-que-falta"]
        XCTAssertTrue(falta.waitForExistence(timeout: 5))
        XCTAssertTrue(esperarParar(falta))
        for _ in 0..<8 where valor.frame.maxY > falta.frame.minY - 16 {
            let de = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 6, dy: falta.frame.minY - 24))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: -60)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        }
        XCTAssertTrue(esperarParar(valor))
        XCTAssertLessThanOrEqual(valor.frame.maxY, falta.frame.minY - 16, "o valor inteiro acima do rodapé: \(valor.frame)")
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        conferirChaveAcimaDoOk(app)
    }

    /// Quem volta ao valor com a chave ligada a vê desligar.
    func testMudarOValorComAChaveLigadaMostraAChaveDesligada() {
        let app = abrirComValor()
        let confirmo = app.switches["confirmar-total-chamada"]
        XCTAssertTrue(esperarParar(confirmo))
        tocarNaChave(confirmo)
        XCTAssertTrue(esperarLigada(confirmo))
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 3))
        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(esperarParar(valor))
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("0")
        XCTAssertEqual(confirmo.value as? String, "0", "outro valor desliga a chave")
        conferirChaveAcimaDoOk(app)
    }

    /// A chave inteira acima da pílula "Ok", que fica 60 pt acima das teclas do teclado numérico.
    private func conferirChaveAcimaDoOk(_ app: XCUIApplication, line: UInt = #line) {
        let confirmo = app.switches["confirmar-total-chamada"]
        XCTAssertTrue(confirmo.waitForExistence(timeout: 5), line: line)
        XCTAssertTrue(esperarParar(confirmo), line: line)
        anexar(app, "chamada-chave-acima-do-ok")
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, peDoCabecalho(app), "a chave à vista: \(confirmo.frame)", line: line)
        XCTAssertLessThanOrEqual(confirmo.frame.maxY, app.keyboards.firstMatch.frame.minY - 60,
                                 "a chave inteira acima do Ok, sem rolar: \(confirmo.frame)", line: line)
    }

    func testDoValorAoResponsavelORodapeVoltaAcimaDoTeclado() {
        let app = abrirComValor()
        let responsavel = app.textFields["responsavel-chamada"]
        XCTAssertTrue(esperarParar(responsavel))
        responsavel.tap()
        XCTAssertTrue(esperarFocoDoTeclado(responsavel, timeout: 5))
        let enviar = app.buttons["enviar-chamada"]
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o rodapé volta")
        XCTAssertTrue(esperarParar(enviar))
        anexar(app, "chamada-do-valor-ao-responsavel")
        XCTAssertLessThanOrEqual(enviar.frame.maxY, app.keyboards.firstMatch.frame.minY, "o botão acima do teclado")
    }

    /// Com o aviso de valor o cartão desce: o "Ok" o traz inteiro à vista, ainda desligado.
    func testOkDoValorComAvisoTrazAChaveAVista() {
        let app = abrirComValor("30")
        XCTAssertTrue(app.staticTexts["aviso-valor-chamada"].waitForExistence(timeout: 5), "abaixo de R$ 50 a folha avisa")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["confirmar-total-chamada"]
        let enviar = app.buttons["enviar-chamada"]
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o rodapé volta")
        XCTAssertTrue(esperarParar(confirmo))
        anexar(app, "chamada-ok-com-aviso")
        let falta = app.staticTexts["chamada-o-que-falta"]
        // O rodapé começa 16 pt acima da primeira linha dele.
        let topoDoRodape = (falta.exists ? falta.frame.minY : enviar.frame.minY) - 16
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, peDoCabecalho(app), "a chave à vista: \(confirmo.frame)")
        XCTAssertLessThanOrEqual(confirmo.frame.maxY, topoDoRodape, "e acima do rodapé: \(confirmo.frame)")
        let aviso = app.staticTexts["aviso-valor-chamada"]
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, peDoCabecalho(app) - 1, "o aviso à vista junto: \(aviso.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Quem rolou adiante e toca no "Ok" volta a ver o aviso, que é a hora de pegar um zero a mais, com a chave abaixo.
    func testOkDoValorComAvisoDepoisDeRolarMostraOAvisoEAChave() {
        let app = abrirComValor("2500")
        let aviso = app.staticTexts["aviso-valor-chamada"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "acima da faixa a folha avisa")
        XCTAssertTrue(esperarParar(aviso))
        for _ in 0..<12 where aviso.frame.maxY > peDoCabecalho(app) {
            let de = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: 6, dy: app.keyboards.firstMatch.frame.minY - 80))
            de.press(forDuration: 0.05, thenDragTo: de.withOffset(CGVector(dx: 0, dy: -120)), withVelocity: .slow,
                     thenHoldForDuration: 0.3)
        }
        XCTAssertLessThanOrEqual(aviso.frame.maxY, peDoCabecalho(app), "a preparação tira o aviso da vista")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["confirmar-total-chamada"]
        let enviar = app.buttons["enviar-chamada"]
        XCTAssertTrue(enviar.waitForExistence(timeout: 5), "o rodapé volta")
        XCTAssertTrue(esperarParar(aviso))
        anexar(app, "chamada-ok-com-aviso-depois-de-rolar")
        let falta = app.staticTexts["chamada-o-que-falta"]
        let topoDoRodape = (falta.exists ? falta.frame.minY : enviar.frame.minY) - 16
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, peDoCabecalho(app) - 1, "o aviso à vista: \(aviso.frame)")
        XCTAssertLessThanOrEqual(confirmo.frame.maxY, topoDoRodape, "e a chave acima do rodapé: \(confirmo.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Na letra máxima o aviso e o cartão não cabem juntos: o aviso vai ao alto, com o cartão logo abaixo.
    func testOkDoValorComAvisoEmAX5PoeOAvisoNoAlto() {
        let app = abrirComValor("30", letra: Self.letraMaxima)
        let aviso = app.staticTexts["aviso-valor-chamada"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "abaixo de R$ 50 a folha avisa")
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["confirmar-total-chamada"]
        XCTAssertTrue(esperarParar(aviso), "a folha assenta")
        anexar(app, "chamada-ok-com-aviso-em-ax5")
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, peDoCabecalho(app) - 1, "o aviso à vista: \(aviso.frame)")
        XCTAssertLessThan(aviso.frame.minY, peDoCabecalho(app) + 40, "no alto: \(aviso.frame)")
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, aviso.frame.maxY, "o cartão logo abaixo: \(confirmo.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Na letra máxima o rodapé não é preso: o "Ok" leva o começo do cartão ao alto.
    func testOkDoValorEmAX5TrazAChaveAVista() {
        let app = abrirComValor(letra: Self.letraMaxima)
        XCTAssertTrue(fecharTecladoPeloOk(app))
        let confirmo = app.switches["confirmar-total-chamada"]
        XCTAssertTrue(esperarParar(confirmo), "a folha assenta")
        anexar(app, "chamada-ok-em-ax5")
        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertLessThanOrEqual(valor.frame.maxY, peDoCabecalho(app), "o começo do cartão no alto, com o valor já acima: \(valor.frame)")
        XCTAssertGreaterThanOrEqual(confirmo.frame.minY, peDoCabecalho(app), "a chave à vista: \(confirmo.frame)")
        XCTAssertLessThanOrEqual(confirmo.frame.maxY, app.windows.firstMatch.frame.maxY, "inteira na tela: \(confirmo.frame)")
        XCTAssertEqual(confirmo.value as? String, "0")
    }

    /// Só o "Ok" leva até o cartão: fechar o teclado arrastando deixa a folha onde o dedo a pôs.
    func testArrastarParaFecharOTecladoNaoPuxaAFolha() {
        let app = abrirComValor(letra: Self.letraMaxima)
        let teclado = app.keyboards.firstMatch
        let origem = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: 8, dy: teclado.frame.minY - 120))
        origem.press(forDuration: 0.05, thenDragTo: origem.withOffset(CGVector(dx: 0, dy: 240)), withVelocity: .slow,
                     thenHoldForDuration: 0.2)
        XCTAssertTrue(teclado.waitForNonExistence(timeout: 5), "o arraste fecha o teclado")
        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(valor.exists, "a folha segue aberta")
        XCTAssertTrue(esperarParar(valor))
        anexar(app, "chamada-arraste-fecha")
        XCTAssertGreaterThan(valor.frame.minY, peDoCabecalho(app), "o valor continua à vista, sem puxão ao cartão: \(valor.frame)")
    }

    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication) {
        for _ in 0..<10 {
            // O rodapé fixo da chamada recebida (Aceitar e Recusar) cobre o pé da rolagem e o XCUITest ainda vê o elemento
            // coberto como tocável: o limite de baixo é o topo do rodapé, quando ele existe.
            var altura = app.windows.firstMatch.frame.height
            let rodape = app.buttons["aceitar-chamada"]
            if rodape.exists, elemento.identifier != "aceitar-chamada", elemento.identifier != "recusar-chamada" { altura = min(altura, rodape.frame.minY - 16 + 40) }
            if elemento.exists, elemento.isHittable, elemento.frame.minY > 100, elemento.frame.maxY < altura - 40 { return }
            if elemento.exists, elemento.frame.minY <= 100 { app.swipeDown() } else { app.swipeUp() }
        }
    }

    private func abrirAcompanhar(vaga: String, em app: XCUIApplication) {
        let cartao = app.buttons["vaga-contratante-\(vaga)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15), "a vaga direta aparece em Minhas vagas")
        rolarAte(cartao, em: app)
        cartao.tap()
        let acompanhar = app.buttons["acompanhar-chamadas-\(vaga)"]
        XCTAssertTrue(acompanhar.waitForExistence(timeout: 10), "a vaga direta leva a Acompanhar chamadas")
        rolarAte(acompanhar, em: app)
        acompanhar.tap()
        XCTAssertTrue(app.navigationBars["Acompanhar chamadas"].waitForExistence(timeout: 10))
    }

    // MARK: V1

    func testAcompanharCancelaAChamadaAberta() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamadas-enviadas"])
        abrirAcompanhar(vaga: vagaComChamadaAberta, em: app)

        let cancelar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH[c] 'cancelar-chamada-'")).firstMatch
        XCTAssertTrue(cancelar.waitForExistence(timeout: 10), "a chamada aberta pode ser cancelada")
        XCTAssertFalse(app.buttons["publicar-para-todos-chamada"].exists, "com chamada aberta, ainda não se publica para todos")
        cancelar.tap()
        let confirmar = app.alerts.firstMatch.buttons["Confirmar cancelamento"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5), "cancelar pede confirmação")
        confirmar.tap()
        XCTAssertFalse(cancelar.waitForExistence(timeout: 3), "cancelada, a chamada não oferece cancelar de novo")
    }

    /// D30: a pessoa aceitou e saiu. O detalhe diz isso e traz as duas saídas, ali.
    func testVagaDeQuemSaiuDizOFatoEDeixaChamarOutraPessoa() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamada-aceita-e-saiu"])
        abrirVagaDeQuemSaiu(em: app)
        XCTAssertTrue(app.staticTexts["Quem aceitou a chamada saiu do turno"].waitForExistence(timeout: 10))
        let publicar = app.buttons["publicar-para-todos-chamada"]
        XCTAssertTrue(publicar.waitForExistence(timeout: 10), "a vaga traz Publicar para todos")
        rolarAte(publicar, em: app)
        XCTAssertAlvoMinimo(publicar.frame.height)
        capturar("vaga-de-quem-saiu")
        let outra = app.buttons["chamar-outra-pessoa"]
        rolarAte(outra, em: app)
        XCTAssertAlvoMinimo(outra.frame.height)
        outra.tap()
        let pessoa = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH[c] 'chamar-para-a-vaga-'")).firstMatch
        XCTAssertTrue(pessoa.waitForExistence(timeout: 10), "a equipe de confiança aparece para escolher")
        XCTAssertAlvoMinimo(pessoa.frame.height)
        capturar("chamar-outra-pessoa")
        rolarAte(pessoa, em: app)
        pessoa.tap()
        let confirmar = app.alerts.firstMatch.buttons["Enviar chamada"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5), "a chamada só sai com a confirmação")
        confirmar.tap()
        XCTAssertTrue(app.staticTexts["Aguardando resposta"].waitForExistence(timeout: 10), "a vaga passa a esperar a resposta")
        XCTAssertFalse(app.buttons["chamar-outra-pessoa"].exists, "com chamada aberta, não se chama outra pessoa ali")
        capturar("vaga-aguardando-resposta")
    }

    func testVagaDeQuemSaiuPublicaParaTodos() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamada-aceita-e-saiu"])
        abrirVagaDeQuemSaiu(em: app)
        let publicar = app.buttons["publicar-para-todos-chamada"]
        XCTAssertTrue(publicar.waitForExistence(timeout: 10))
        rolarAte(publicar, em: app)
        confirmarPublicacao(por: publicar, em: app, nome: "publicar-confirmacao-detalhe")
        let ver = app.buttons["ver-vaga-aberta"]
        XCTAssertTrue(ver.waitForExistence(timeout: 10), "publicada, a vaga nova abre dali")
        rolarAte(ver, em: app)
        ver.tap()
        XCTAssertTrue(app.staticTexts["Aberta, ninguém aceitou ainda"].waitForExistence(timeout: 10), "a vaga nova é a que está na lista")
    }

    /// Um toque só não publica: a pergunta diz o que acontece, "Voltar" não publica, e a vaga só sai com a confirmação.
    private func confirmarPublicacao(por publicar: XCUIElement, em app: XCUIApplication, nome: String) {
        publicar.tap()
        let pergunta = app.alerts["Publicar para todos?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5), "publicar pede confirmação")
        guard pergunta.exists else { return }
        XCTAssertTrue(pergunta.staticTexts["A vaga vai para todos os profissionais, e as chamadas abertas se encerram."].exists)
        capturar(nome)
        pergunta.buttons["Voltar"].tap()
        XCTAssertTrue(pergunta.waitForNonExistence(timeout: 5))
        XCTAssertFalse(app.buttons["ver-vaga-aberta"].waitForExistence(timeout: 2), "voltar não publica")
        XCTAssertTrue(publicar.isHittable)
        publicar.tap()
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        pergunta.buttons["Publicar para todos"].tap()
    }

    private func abrirVagaDeQuemSaiu(em app: XCUIApplication) {
        let cartao = app.buttons["vaga-contratante-C1000000-0000-0000-0000-000000000006"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15))
        rolarAte(cartao, em: app)
        cartao.tap()
    }

    private func capturar(_ nome: String) {
        let captura = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    func testAcompanharPublicaParaTodosQuandoNinguemAceitou() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamadas-enviadas"])
        abrirAcompanhar(vaga: vagaComChamadaRecusada, em: app)

        let publicar = app.buttons["publicar-para-todos-chamada"]
        rolarAte(publicar, em: app)
        XCTAssertTrue(publicar.waitForExistence(timeout: 10), "com a chamada recusada, a casa publica para todos (RN35)")
        confirmarPublicacao(por: publicar, em: app, nome: "publicar-confirmacao-acompanhar")
        let verVaga = app.buttons["ver-vaga-aberta"]
        rolarAte(verVaga, em: app)
        XCTAssertTrue(verVaga.waitForExistence(timeout: 10), "publicada, a tela leva à vaga nova")
        XCTAssertFalse(app.buttons["publicar-para-todos-chamada"].exists, "publicar para todos vale uma vez só")

        // O Acompanhar é uma rota da pilha de Minhas vagas: "Ver vaga aberta" troca o caminho pela vaga nova.
        verVaga.tap()
        let detalhe = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'funcao-vaga-detalhe-'")).firstMatch
        XCTAssertTrue(detalhe.waitForExistence(timeout: 10), "o toque leva ao detalhe da vaga aberta para todos")
        XCTAssertFalse(detalhe.identifier.hasSuffix(vagaComChamadaRecusada), "é a vaga nova, não a vaga direta")
        XCTAssertFalse(app.navigationBars["Acompanhar chamadas"].exists)
    }

    /// RN46: com a chave `chamada_direta` desligada depois que a vaga direta já existe, o detalhe não
    /// leva ao Acompanhar, como as outras entradas da chamada direta (Lince AG, nit do #720).
    func testSemAChaveODetalheDaVagaDiretaNaoLevaAoAcompanhar() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamadas-enviadas",
                         "-FRILA_CHAMADA_DIRETA_DESLIGADA"])
        let cartao = app.buttons["vaga-contratante-\(vagaComChamadaAberta)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15), "a vaga direta continua em Minhas vagas")
        rolarAte(cartao, em: app)
        cartao.tap()
        let detalhe = app.descendants(matching: .any)["funcao-vaga-detalhe-\(vagaComChamadaAberta)"]
        XCTAssertTrue(detalhe.waitForExistence(timeout: 10), "o detalhe da vaga direta abre")
        XCTAssertFalse(app.buttons["acompanhar-chamadas-\(vagaComChamadaAberta)"].waitForExistence(timeout: 5),
                       "com a chave desligada, o detalhe não oferece Acompanhar chamadas")
    }

    // MARK: V11

    /// Enviada a chamada, a folha mostra o resumo, até quando o profissional responde e o caminho para
    /// acompanhar, onde a chamada recém-enviada aparece aberta (CD-RF09).
    func testChamadaEnviadaMostraResumoPrazoEAcompanhar() {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"])
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10))
        rolarAte(valor, em: app)
        valor.tap()
        valor.typeText("180")
        let ok = app.buttons.matching(NSPredicate(format: "label ==[c] 'ok'")).firstMatch
        if ok.exists { ok.tap() }
        let total = app.switches["confirmar-total-chamada"]
        rolarAte(total, em: app)
        total.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
        let enviar = app.buttons["enviar-chamada"]
        rolarAte(enviar, em: app)
        XCTAssertTrue(enviar.isEnabled, "com valor e total confirmado, a chamada sai")
        enviar.tap()

        let prazo = app.staticTexts["prazo-chamada-enviada"]
        XCTAssertTrue(prazo.waitForExistence(timeout: 10), "enviada, a folha diz até quando o profissional responde")
        XCTAssertTrue(prazo.label.hasPrefix("O profissional tem até "), prazo.label)
        let valorNoResumo = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '180,00'")).firstMatch
        XCTAssertTrue(valorNoResumo.exists, "o resumo mostra o valor combinado")
        XCTAssertFalse(app.buttons["enviar-chamada"].exists, "enviada, o formulário não volta")

        let acompanhar = app.buttons["acompanhar-chamada-enviada"]
        rolarAte(acompanhar, em: app)
        XCTAssertTrue(acompanhar.waitForExistence(timeout: 5), "a folha leva a Acompanhar chamadas")
        acompanhar.tap()
        XCTAssertTrue(app.navigationBars["Acompanhar chamadas"].waitForExistence(timeout: 10))
        let cancelar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH[c] 'cancelar-chamada-'")).firstMatch
        XCTAssertTrue(cancelar.waitForExistence(timeout: 10), "a chamada recém-enviada aparece aberta, com Cancelar")
    }

    // MARK: #941

    /// A segunda chamada ao mesmo profissional é recusada (`409 chamada_ja_aberta`, RN34): a mensagem aparece na tela,
    /// logo acima do botão tocado, e o botão volta.
    func testRecusaDoEnvioApareceJuntoAoBotao() {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"])
        preencherEEnviarChamada(em: app)
        XCTAssertTrue(app.staticTexts["prazo-chamada-enviada"].waitForExistence(timeout: 10), "a primeira chamada sai")
        app.buttons["Fechar"].firstMatch.tap()

        preencherEEnviarChamada(em: app)

        let recusa = app.staticTexts["Você já tem uma chamada aberta para este profissional."]
        XCTAssertTrue(recusa.waitForExistence(timeout: 10), "a recusa do servidor vira texto na folha")
        let enviar = app.buttons["enviar-chamada"]
        XCTAssertTrue(recusa.isHittable, "a mensagem está na parte visível da folha, sem rolar")
        XCTAssertLessThanOrEqual(recusa.frame.maxY, enviar.frame.minY, "a mensagem fica acima do botão")
        XCTAssertLessThan(enviar.frame.minY - recusa.frame.maxY, 40, "e junto dele")
        XCTAssertTrue(enviar.isEnabled, "o botão volta a aceitar o toque")
        XCTAssertTrue(app.textFields["total-chamada-centavos"].isEnabled, "depois da recusa, os campos destravam (#796)")
        XCTAssertTrue(app.switches["confirmar-total-chamada"].isEnabled)
        XCTAssertFalse(app.staticTexts["prazo-chamada-enviada"].exists)
        anexar(app, "chamada-recusada-junto-ao-botao")
    }

    /// Abre "Chamar de novo" pela Equipe de confiança, preenche R$ 180, confirma o total e envia.
    private func preencherEEnviarChamada(em app: XCUIApplication) {
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10))
        rolarAte(valor, em: app)
        valor.tap()
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("180")
        let ok = app.buttons.matching(NSPredicate(format: "label ==[c] 'ok'")).firstMatch
        if ok.exists { ok.tap() }
        let total = app.switches["confirmar-total-chamada"]
        rolarAte(total, em: app)
        total.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
        let enviar = app.buttons["enviar-chamada"]
        rolarAte(enviar, em: app)
        XCTAssertTrue(enviar.isEnabled, "com valor e total confirmado, a chamada sai")
        enviar.tap()
    }

    // MARK: Campo do responsável e rodapé

    /// No iPhone SE o sistema rolava só até a linha de texto, e a borda de baixo do campo ficava sob o rodapé.
    func testResponsavelNoLocalApareceInteiroAcimaDoRodape() {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"])
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let campo = app.textFields["responsavel-chamada"]
        let primeiroDoRodape = app.staticTexts["chamada-o-que-falta"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        XCTAssertTrue(primeiroDoRodape.waitForExistence(timeout: 5))
        let barra = app.navigationBars["Chamar profissional"]
        func conferir(_ momento: String) {
            // Folga para a folha e o teclado assentarem.
            RunLoop.current.run(until: Date().addingTimeInterval(1.5))
            // O rodapé começa 16 pt acima do primeiro texto dele.
            let topoDoRodape = primeiroDoRodape.frame.minY - 16
            XCTAssertLessThanOrEqual(campo.frame.maxY, topoDoRodape + 0.5, "\(momento): o campo passa por baixo do rodapé (\(campo.frame))")
            XCTAssertGreaterThanOrEqual(campo.frame.minY, barra.frame.maxY - 1, "\(momento): o campo passa por baixo da barra (\(campo.frame))")
            anexar(app, "responsavel-\(momento)")
        }

        // O quadro lido é o da caixa (48 pt), não o da linha do texto: o pé dele é a borda.
        XCTAssertGreaterThanOrEqual(campo.frame.height, 47.5)
        conferir("aberta")
        campo.tap()
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5))
        conferir("com-teclado")
        campo.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))
        conferir("teclado-fechado")
    }

    // Estes dois passam com ou sem a rolagem do app: o que descobre o campo é a barra do "Ok" sair e o rodapé descer.
    func testSairDoRecadoBaixaORodapeEDescobreOResponsavel() {
        passarParaOResponsavelComOTecladoAberto(de: "chamada-recado")
    }

    func testSairDoValorBaixaORodapeEDescobreOResponsavel() {
        passarParaOResponsavelComOTecladoAberto(de: "total-chamada-centavos")
    }

    /// Com o teclado já aberto não há "abriu" para a rolagem esperar. O campo de origem fica embaixo: a folha é arrastada
    /// até o responsável aparecer com a borda de baixo sob o rodapé, e o toque na parte visível tem de mostrar a caixa toda.
    private func passarParaOResponsavelComOTecladoAberto(de origem: String) {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"])
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let campo = app.textFields["responsavel-chamada"]
        let primeiroDoRodape = app.staticTexts["chamada-o-que-falta"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        XCTAssertTrue(primeiroDoRodape.waitForExistence(timeout: 5))
        // O rodapé começa 16 pt acima do primeiro texto dele.
        var topoDoRodape: CGFloat { primeiroDoRodape.frame.minY - 16 }

        // Digitando o valor o rodapé está recolhido: não há borda coberta a preparar. Mede-se antes onde ele fica com o
        // teclado de texto, e é ali que o campo tem de estar na hora do toque.
        let recolheORodape = origem == "total-chamada-centavos"
        var ondeORodapeVolta: CGFloat = 0
        if recolheORodape {
            tocarNoVisivel(campo, em: app, acimaDe: primeiroDoRodape, respiroDoRodape: 16, inteiro: true)
            XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5))
            RunLoop.current.run(until: Date().addingTimeInterval(1.5))
            ondeORodapeVolta = topoDoRodape
            // Só o Return, com 7 s para o teclado sair. O `fecharTeclado` arrasta para baixo quando o teclado demora, e com a
            // folha no topo o arrasto a fecha.
            app.typeText("\n")
            XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 7))
            XCTAssertTrue(campo.exists, "a folha continua aberta")
        }

        let outro = app.descendants(matching: .any)[origem]
        for _ in 0..<8 where !(outro.isHittable && outro.frame.maxY < topoDoRodape) { app.swipeUp(velocity: .slow) }
        outro.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))

        if recolheORodape {
            XCTAssertTrue(primeiroDoRodape.waitForNonExistence(timeout: 3), "o valor está em foco, com o rodapé recolhido")
            // Desce a folha, se preciso, até o campo ficar onde o rodapé vai voltar, sem chegar ao teclado.
            let pilulaDoOk = app.keyboards.firstMatch.frame.minY - 60
            for _ in 0..<12 where campo.frame.maxY <= ondeORodapeVolta {
                let inicio = app.coordinate(withNormalizedOffset: .zero)
                    .withOffset(CGVector(dx: app.windows.firstMatch.frame.midX, dy: pilulaDoOk - 110))
                inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: 60)),
                             withVelocity: .slow, thenHoldForDuration: 0.3)
            }
            XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado continua aberto")
            XCTAssertGreaterThan(campo.frame.maxY, ondeORodapeVolta, "o campo está onde o rodapé volta (\(campo.frame))")
            XCTAssertLessThan(campo.frame.minY + 10, pilulaDoOk, "e há o que tocar (\(campo.frame))")
        } else {
            // Arrasta até a faixa, sem embalo e sem chegar ao teclado, que fecharia junto. A rolagem come uns 10 pt de cada arrasto.
            var comPeSobORodape: Bool { campo.frame.minY > topoDoRodape - 44 && campo.frame.minY < topoDoRodape - 16 }
            for _ in 0..<24 where !comPeSobORodape {
                let falta = (topoDoRodape - 30) - campo.frame.minY
                let passo = max(-90, min(90, falta + (falta < 0 ? -10 : 10)))
                let inicio = app.coordinate(withNormalizedOffset: .zero)
                    .withOffset(CGVector(dx: app.windows.firstMatch.frame.midX, dy: topoDoRodape - (passo > 0 ? 110 : 20)))
                inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: passo)),
                             withVelocity: .slow, thenHoldForDuration: 0.3)
            }
            XCTAssertTrue(app.keyboards.firstMatch.exists, "o teclado continua aberto")
            XCTAssertTrue(comPeSobORodape, "a preparação deixa a borda sob o rodapé (\(campo.frame), rodapé \(topoDoRodape))")
            XCTAssertGreaterThan(campo.frame.maxY, topoDoRodape, "a borda está mesmo coberta (\(campo.frame))")
        }
        anexar(app, "responsavel-antes-da-passagem-de-\(origem)")

        app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: campo.frame.midX, dy: campo.frame.minY + 10)).tap()
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        anexar(app, "responsavel-depois-da-passagem-de-\(origem)")
        XCTAssertLessThanOrEqual(campo.frame.maxY, topoDoRodape + 0.5, "o campo passa por baixo do rodapé (\(campo.frame))")
    }

    func testPassarDoRecadoParaOResponsavelEmAX5MostraACaixaInteira() {
        passarParaOResponsavelEmAX5(de: "chamada-recado")
    }

    // Do valor o próprio sistema rola: o teste guarda isso.
    func testEmAX5SairDoValorDeixaOResponsavelInteiro() {
        passarParaOResponsavelEmAX5(de: "total-chamada-centavos")
    }

    /// Numa máquina lenta a rolagem da troca de foco corre antes de o teclado de texto terminar de subir. O app atrasa a
    /// troca de campo (só em Debug), e o campo tem de ficar acima do teclado do mesmo jeito.
    func testEmAX5SairDoValorComATrocaAtrasadaDeixaOResponsavelInteiro() {
        passarParaOResponsavelEmAX5(de: "total-chamada-centavos", extras: ["-FRILA_ATRASA_A_TROCA_DE_CAMPO"])
    }

    /// Com a letra no máximo o rodapé vai para o fim do formulário: quem pode cobrir o campo é o teclado.
    private func passarParaOResponsavelEmAX5(de origem: String, extras: [String] = []) {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta",
                         "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] + extras)
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let campo = app.textFields["responsavel-chamada"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        let barra = app.navigationBars["Chamar profissional"]
        let outro = app.descendants(matching: .any)[origem]
        let altura = app.windows.firstMatch.frame.height
        for _ in 0..<20 where !(outro.exists && outro.isHittable && outro.frame.maxY < altura * 0.85) { app.swipeUp(velocity: .slow) }
        outro.tap()
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))

        // O que cobre o campo começa na barra do "Ok", acima do teclado, e ela também engole o toque. O pé do campo vai para
        // trás dela e o alto continua tocável. É uma faixa, e não um ponto: arrasto menor que uns 30 pt não mexe na rolagem.
        let ok = app.buttons.matching(NSPredicate(format: "label ==[c] 'ok'")).firstMatch
        // A barra do "Ok" do SwiftUI (a do recado) não entra na árvore do XCTest: ela começa uns 92 pt acima do teclado.
        let coberto = ok.waitForExistence(timeout: 3) ? ok.frame.minY : teclado.frame.minY - 92
        // A mesma régua do fim: a faixa de sugestões fica 44 pt acima do que o XCUITest chama de teclado.
        var visivelAte: CGFloat { teclado.frame.minY - 44 }
        // O pé passa da régua e o alto continua tocável, acima da barra do "Ok".
        var comPeCoberto: Bool { campo.frame.maxY > visivelAte && campo.frame.minY < coberto - 8 }
        for _ in 0..<40 where !comPeCoberto {
            let falta = (visivelAte - campo.frame.height + coberto - 8) / 2 - campo.frame.minY
            let passo = max(-120, min(120, falta + (falta < 0 ? -10 : 10)))
            let inicio = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: app.windows.firstMatch.frame.midX, dy: barra.frame.maxY + (passo > 0 ? 30 : 160)))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: passo)),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        }
        XCTAssertTrue(teclado.exists, "o teclado continua aberto")
        XCTAssertGreaterThan(campo.frame.maxY, visivelAte, "antes do toque o campo está coberto (\(campo.frame))")
        XCTAssertLessThan(campo.frame.minY, coberto - 8, "e o alto continua tocável (\(campo.frame), coberto a partir de \(coberto))")
        anexar(app, "responsavel-ax5-antes-da-passagem-de-\(origem)")

        app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: campo.frame.midX, dy: campo.frame.minY + 4)).tap()
        XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 5), "o toque na parte à vista dá o foco (\(campo.frame))")
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        anexar(app, "responsavel-ax5-depois-da-passagem-de-\(origem)")
        XCTAssertGreaterThanOrEqual(campo.frame.height, 47.5)
        XCTAssertLessThanOrEqual(campo.frame.maxY, visivelAte, "o campo passa por baixo do teclado (\(campo.frame))")
        XCTAssertGreaterThanOrEqual(campo.frame.minY, barra.frame.maxY - 1, "o campo passa por baixo da barra (\(campo.frame))")
        print("MEDIDA passagem ax5 de \(origem): coberto=\(coberto) campo=\(campo.frame.minY)..\(campo.frame.maxY) teclado=\(teclado.frame.minY) barra=\(barra.frame.maxY)")
    }

    // MARK: B-124

    /// Fora da faixa de referência a chamada avisa e não trava: o texto aparece abaixo do campo, o Enviar segue ligado e a
    /// chamada sai. A auditoria de acessibilidade aqui cobra só o aviso novo.
    private func avisarValorForaDaFaixaSemTravar(ax5: Bool) throws {
        let app = abrir(["-FRILA_ABRIR_EQUIPE_CONFIANCA", "-FRILA_SCENARIO", "chamada-direta"]
                        + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []))
        let chamar = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'chamar-de-novo-'")).firstMatch
        XCTAssertTrue(chamar.waitForExistence(timeout: 15))
        rolarAte(chamar, em: app)
        chamar.tap()

        let valor = app.textFields["total-chamada-centavos"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10))
        // Com a letra no máximo a rolagem rápida passa do campo e o deixa fora da tela: o toque usa o arrasto curto.
        tocarNoVisivel(valor, em: app)
        XCTAssertTrue(esperarFocoDoTeclado(valor, timeout: 5))
        valor.typeText("30")
        let aviso = app.staticTexts["aviso-valor-chamada"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "abaixo de R$ 50 a chamada avisa")
        XCTAssertEqual(aviso.label, "Valor muito baixo.")

        valor.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 2) + "2500")
        let alto = NSPredicate(format: "label == 'Valor muito alto, confira.'")
        wait(for: [expectation(for: alto, evaluatedWith: aviso)], timeout: 5)
        let ok = app.buttons.matching(NSPredicate(format: "label ==[c] 'ok'")).firstMatch
        if ok.exists { ok.tap() }
        // Depois do "Ok" o aviso pode estar acima da tela: arrasto curto, que a rolagem rápida passa dele na letra máxima.
        tocarNoVisivel(aviso, em: app, inteiro: true)
        anexar(app, "chamada-aviso-valor-alto-\(ax5 ? "ax5" : "padrao")")
        try auditarSo("aviso-valor-chamada", em: app)

        let total = app.switches["confirmar-total-chamada"]
        let enviar = app.buttons["enviar-chamada"]
        tocarNoVisivel(total, em: app, acimaDe: enviar, dx: 0.93)
        rolarAte(enviar, em: app)
        XCTAssertTrue(enviar.isEnabled, "com o aviso na tela, o Enviar segue ligado")
        enviar.tap()
        XCTAssertTrue(app.staticTexts["prazo-chamada-enviada"].waitForExistence(timeout: 10), "a chamada sai com o valor fora da faixa")
    }

    func testValorForaDaFaixaAvisaSemTravarAChamada() throws { try avisarValorForaDaFaixaSemTravar(ax5: false) }
    func testValorForaDaFaixaAvisaSemTravarAChamadaEmAX5() throws { try avisarValorForaDaFaixaSemTravar(ax5: true) }

    private func anexar(_ app: XCUIApplication, _ nome: String) {
        let anexo = XCTAttachment(screenshot: app.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    private func auditarSo(_ identificador: String, em app: XCUIApplication) throws {
        try app.performAccessibilityAudit(for: [.dynamicType, .textClipped, .contrast]) { achado in
            achado.element?.identifier != identificador
        }
    }

    // MARK: V2, V3 e CD-RF12

    func testChamadaRecebidaMostraDetalheAceitarRecusarDenunciarEBloquear() {
        let app = abrir(["-FRILA_SCENARIO", "chamada-recebida", "-FRILA_PUSH", "chamada_recebida",
                         "-FRILA_PUSH_CHAMADA_ID", chamadaRecebida])
        let aceitar = app.buttons["aceitar-chamada"]
        rolarAte(aceitar, em: app)
        XCTAssertTrue(aceitar.waitForExistence(timeout: 15), "o toque no push abre a chamada recebida")
        XCTAssertTrue(app.buttons["recusar-chamada"].exists)

        let denunciar = app.buttons["denunciar-chamada"]
        rolarAte(denunciar, em: app)
        XCTAssertTrue(denunciar.exists, "CD-RF12: denunciar a partir da chamada")
        XCTAssertTrue(app.buttons["bloquear-chamada"].exists, "CD-RF12: bloquear a partir da chamada")

        rolarAte(app.buttons["bloquear-chamada"], em: app)
        app.buttons["bloquear-chamada"].tap()
        // O botão do alerta aparece duas vezes na árvore, como em SegurancaUITests.
        let confirmar = app.alerts.buttons["confirmar-bloqueio-chamada"].firstMatch
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5), "bloquear pede confirmação")
        confirmar.tap()
        XCTAssertFalse(app.buttons["bloquear-chamada"].isEnabled, "bloqueada, a casa não é bloqueada de novo")
        XCTAssertTrue(app.descendants(matching: .any)["etiqueta-bloqueio-chamada"].waitForExistence(timeout: 5),
                      "a tela diz que a casa foi bloqueada")
        XCTAssertFalse(app.buttons["aceitar-chamada"].exists, "bloqueada, a chamada não se aceita mais (o servidor a encerra)")
        XCTAssertFalse(app.buttons["recusar-chamada"].exists)
    }

    /// Recusar não tira o direito de denunciar ou bloquear quem chamou (CD-RF12, CD-S13).
    func testDepoisDeRecusarDenunciarEBloquearContinuam() {
        let app = abrir(["-FRILA_SCENARIO", "chamada-recebida", "-FRILA_PUSH", "chamada_recebida",
                         "-FRILA_PUSH_CHAMADA_ID", chamadaRecebida])
        let recusar = app.buttons["recusar-chamada"]
        rolarAte(recusar, em: app)
        XCTAssertTrue(recusar.waitForExistence(timeout: 15))
        recusar.tap()
        let confirmar = app.buttons["confirmar-recusa-chamada"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5), "recusar abre a folha com o motivo opcional")
        let quemVe = app.staticTexts["aviso-a-casa-ve-o-motivo"]
        XCTAssertTrue(quemVe.exists && quemVe.isHittable, "antes de escolher, a pessoa sabe que a casa vê o motivo")
        XCTAssertEqual(quemVe.label, "A casa vê o motivo que você escolher.")
        XCTAssertLessThanOrEqual(quemVe.frame.maxY, confirmar.frame.minY, "inteiro, acima do botão: \(quemVe.frame)")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "recusar-a-casa-ve"
        captura.lifetime = .keepAlways
        add(captura)
        confirmar.tap()

        XCTAssertFalse(app.buttons["aceitar-chamada"].waitForExistence(timeout: 3), "recusada, a chamada não se responde de novo")
        let denunciar = app.buttons["denunciar-chamada"]
        rolarAte(denunciar, em: app)
        XCTAssertTrue(denunciar.waitForExistence(timeout: 5), "depois de recusar, ainda dá para denunciar")
        XCTAssertTrue(app.buttons["bloquear-chamada"].exists, "e para bloquear")
    }

    /// Com a letra máxima, o aviso da folha de recusa cabe inteiro na área de leitura e os botões seguem ao alcance.
    func testAvisoDaRecusaEmAX5() {
        let app = abrir(["-FRILA_SCENARIO", "chamada-recebida", "-FRILA_PUSH", "chamada_recebida", "-FRILA_PUSH_CHAMADA_ID", chamadaRecebida,
                         "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let recusar = app.buttons["recusar-chamada"]
        XCTAssertTrue(recusar.waitForExistence(timeout: 15) || app.scrollViews.firstMatch.exists)
        for _ in 0..<25 where !(recusar.exists && recusar.isHittable) { app.swipeUp() }
        recusar.tap()
        let confirmar = app.buttons["confirmar-recusa-chamada"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5))
        let quemVe = app.staticTexts["aviso-a-casa-ve-o-motivo"]
        XCTAssertTrue(quemVe.isHittable, "o aviso abre à vista")
        let presoEmbaixo = confirmar.isHittable && confirmar.frame.minY < app.windows.firstMatch.frame.maxY
        conferirLeitura(quemVe, em: app, rodape: presoEmbaixo ? confirmar : nil, nome: "recusar-ax5")
        for _ in 0..<12 where !confirmar.isHittable { app.swipeUp() }
        XCTAssertTrue(confirmar.isHittable, "Recusar segue ao alcance")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "recusar-ax5-botao"
        captura.lifetime = .keepAlways
        add(captura)
    }

    func testPreferenciasDeChamadaAparecemComAChaveLigada() {
        let app = abrir(["-FRILA_SCENARIO", "chamada-recebida"])
        let conta = app.tabBars.buttons["Conta"]
        XCTAssertTrue(conta.waitForExistence(timeout: 15))
        conta.tap()
        let preferencias = app.buttons["perfil-preferencias-chamada"]
        rolarAte(preferencias, em: app)
        XCTAssertTrue(preferencias.waitForExistence(timeout: 10), "com a chamada direta ligada, a Conta leva às Preferências (CD-RF10)")
        preferencias.tap()
        XCTAssertTrue(app.switches["toggle-receber-chamadas"].waitForExistence(timeout: 10))
    }

    // MARK: Chamadas recebidas

    private func abrirContaDoProfissional(cenario: String, extras: [String] = []) -> XCUIApplication {
        let app = abrir(["-FRILA_SCENARIO", cenario, "-FRILA_MODO_CLARO", "-FRILA_SEM_ANIMACOES"] + extras)
        let conta = app.tabBars.buttons["Conta"]
        XCTAssertTrue(conta.waitForExistence(timeout: 15))
        conta.tap()
        XCTAssertTrue(app.navigationBars["Meu perfil"].waitForExistence(timeout: 10))
        return app
    }

    private func guardarCaptura(_ nome: String) {
        RunLoop.current.run(until: Date().addingTimeInterval(0.8))
        let captura = XCUIScreen.main.screenshot()
        let anexo = XCTAttachment(screenshot: captura)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    /// Sem aviso nenhum: a pessoa acha a chamada pela Conta, abre, recusa e volta para a lista atualizada.
    func testChamadasRecebidasSemAvisoAbreRespondeEAListaAtualiza() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas")
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        XCTAssertTrue(linha.waitForExistence(timeout: 10), "com a chamada direta ligada, a Conta leva às chamadas recebidas")
        linha.tap()

        let cartao = app.buttons["chamada-recebida-\(chamadaRecebida.uppercased())"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(cartao.label.contains("Aguardando resposta"), cartao.label)
        guardarCaptura("chamadas-recebidas-lista")
        cartao.tap()

        let recusar = app.buttons["recusar-chamada"]
        XCTAssertTrue(recusar.waitForExistence(timeout: 10), "o toque abre o detalhe que o aviso já abria")
        recusar.tap()
        let confirmar = app.buttons["confirmar-recusa-chamada"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: 5))
        confirmar.tap()
        XCTAssertFalse(app.buttons["aceitar-chamada"].waitForExistence(timeout: 3))

        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.navigationBars["Chamadas recebidas"].waitForExistence(timeout: 10))
        let recusada = NSPredicate(format: "label CONTAINS %@", "Recusada")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: recusada, object: cartao)], timeout: 10), .completed,
                       "a lista volta atualizada: \(cartao.label)")
        guardarCaptura("chamadas-recebidas-depois-de-recusar")

        cartao.tap()
        XCTAssertTrue(app.buttons["denunciar-chamada"].waitForExistence(timeout: 10), "recusada, dá para denunciar e bloquear")
        XCTAssertFalse(app.buttons["aceitar-chamada"].exists)
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Responda até")).firstMatch.exists,
                       "a recusada não volta pedindo resposta")
    }

    /// "Ver meu turno" abre o turno, também quando a chamada foi aceita pela lista da Conta.
    func testAceitarPelaListaEVerMeuTurnoAbreOTurno() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas")
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        XCTAssertTrue(linha.waitForExistence(timeout: 10))
        linha.tap()
        let cartao = app.buttons["chamada-recebida-\(chamadaRecebida.uppercased())"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()
        aceitarEVerOTurno(app)
    }

    func testAceitarPeloAvisoEVerMeuTurnoAbreOTurno() {
        let app = abrir(["-FRILA_SCENARIO", "chamada-recebida", "-FRILA_PUSH", "chamada_recebida",
                         "-FRILA_PUSH_CHAMADA_ID", chamadaRecebida])
        aceitarEVerOTurno(app)
    }

    private func aceitarEVerOTurno(_ app: XCUIApplication) {
        let aceitar = app.buttons["aceitar-chamada"]
        XCTAssertTrue(aceitar.waitForExistence(timeout: 15))
        aceitar.tap()
        let verTurno = app.buttons["ver-turno-aceito"]
        XCTAssertTrue(verTurno.waitForExistence(timeout: 15), "a chamada aceita oferece o turno")
        verTurno.tap()
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 15),
                      "abre o turno aceito, e não a lista de onde se veio")
        guardarCaptura("ver-meu-turno")
    }

    /// Quem aceita e volta antes de a resposta chegar vê a lista mudar quando ela chega.
    func testVoltarAntesDaRespostaEAListaAtualizaQuandoElaTermina() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas", extras: ["-FRILA_RESPOSTA_DE_CHAMADA_LENTA"])
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        linha.tap()
        let cartao = app.buttons["chamada-recebida-\(chamadaRecebida.uppercased())"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()
        let aceitar = app.buttons["aceitar-chamada"]
        XCTAssertTrue(aceitar.waitForExistence(timeout: 10))
        aceitar.tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(cartao.label.contains("Aguardando resposta"), "a resposta ainda não chegou: \(cartao.label)")

        let aceita = NSPredicate(format: "label CONTAINS %@", "Aceita")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: aceita, object: cartao)], timeout: 20), .completed,
                       "a lista fica sabendo que a resposta terminou: \(cartao.label)")
    }

    /// Quem aceita, volta até a Conta e reabre a lista antes de a resposta chegar também a vê mudar quando ela chega.
    func testReabrirAListaAntesDaRespostaEElaAtualizaQuandoElaTermina() {
        // Atraso longo: a lista tem de reabrir com o envio ainda em voo, ou o teste não prova nada.
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas", extras: ["-FRILA_RESPOSTA_DE_CHAMADA_MUITO_LENTA"])
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        linha.tap()
        let cartao = app.buttons["chamada-recebida-\(chamadaRecebida.uppercased())"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()
        let aceitar = app.buttons["aceitar-chamada"]
        XCTAssertTrue(aceitar.waitForExistence(timeout: 10))
        aceitar.tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.navigationBars["Chamadas recebidas"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.navigationBars["Meu perfil"].waitForExistence(timeout: 10))

        rolarAte(linha, em: app)
        linha.tap()
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(cartao.label.contains("Aguardando resposta"), "a resposta ainda não chegou: \(cartao.label)")

        let aceita = NSPredicate(format: "label CONTAINS %@", "Aceita")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: aceita, object: cartao)], timeout: 30), .completed,
                       "a lista reaberta fica sabendo que a resposta terminou: \(cartao.label)")
    }

    func testChamadasRecebidasEmAX5() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas", extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        linha.tap()
        let cartao = app.buttons["chamada-recebida-\(chamadaRecebida.uppercased())"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertLessThanOrEqual(cartao.frame.maxX, app.windows.firstMatch.frame.maxX, "o cartão não passa da largura da tela")
        guardarCaptura("chamadas-recebidas-ax5")
        app.swipeUp()
        guardarCaptura("chamadas-recebidas-ax5-rolada")
    }

    func testChamadasRecebidasVazias() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas-vazio")
        let linha = app.buttons["perfil-chamadas-recebidas"]
        rolarAte(linha, em: app)
        linha.tap()
        XCTAssertTrue(app.descendants(matching: .any)["chamadas-recebidas-vazio"].waitForExistence(timeout: 10))
        guardarCaptura("chamadas-recebidas-vazia")
    }

    func testChamadasRecebidasNaoAparecemComAChaveDesligada() {
        let app = abrirContaDoProfissional(cenario: "chamadas-recebidas", extras: ["-FRILA_CHAMADA_DIRETA_DESLIGADA"])
        XCTAssertTrue(app.buttons["perfil-por-que-recebo"].waitForExistence(timeout: 10), "o perfil carregou")
        XCTAssertFalse(app.buttons["perfil-chamadas-recebidas"].exists)
    }

    // MARK: V5

    /// CD-RF07: "Chamar de novo" vale no turno cumprido. Com o relógio do dublê três dias atrás, o
    /// turno da casa já terminou de verdade, e o botão aparece ao lado do selo da equipe.
    func testChamarDeNovoApareceNoTurnoCumprido() {
        let tresDiasAtras = ISO8601DateFormatter().string(from: Date().addingTimeInterval(-3 * 86_400))
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamada-direta", "-FRILA_RELOGIO_AGORA", tresDiasAtras,
                         "-FRILA_AVISO", "confirmacao", "-FRILA_AVISO_ID", turnoDaCasa])
        let chamar = app.buttons["chamar-de-novo-\(profissionalDoTurno)"]
        rolarAte(chamar, em: app)
        XCTAssertTrue(chamar.waitForExistence(timeout: 15), "no turno cumprido e verificado, a casa pode chamar de novo")
    }

    /// A folha aberta pelo turno vem preenchida com a vaga anterior e avisa, discretamente, que a casa pode ajustar.
    private func abrirFolhaDeChamarDeNovoPeloTurno(extras: [String] = [], nomeDaCaptura: String) -> XCUIApplication {
        let tresDiasAtras = ISO8601DateFormatter().string(from: Date().addingTimeInterval(-3 * 86_400))
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "chamada-direta", "-FRILA_RELOGIO_AGORA", tresDiasAtras,
                         "-FRILA_AVISO", "confirmacao", "-FRILA_AVISO_ID", turnoDaCasa] + extras)
        let chamar = app.buttons["chamar-de-novo-\(profissionalDoTurno)"]
        rolarAte(chamar, em: app)
        XCTAssertTrue(chamar.waitForExistence(timeout: 15), "no turno cumprido e verificado, a casa pode chamar de novo")
        chamar.tap()

        let aviso = app.staticTexts["aviso-preenchido-vaga-anterior"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 15), "a folha pelo turno avisa que veio preenchida")
        XCTAssertEqual(aviso.label, "Preenchido com a última vaga. Confira e ajuste o que quiser.")
        XCTAssertTrue(aviso.isHittable, "o aviso fica visível no topo, sem cortar")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nomeDaCaptura
        captura.lifetime = .keepAlways
        add(captura)
        return app
    }

    func testChamarDeNovoPeloTurnoAvisaQueVeioPreenchido() {
        let app = abrirFolhaDeChamarDeNovoPeloTurno(nomeDaCaptura: "chamar-de-novo-aviso-padrao")
        let total = app.switches["confirmar-total-chamada"]
        for _ in 0..<6 where !total.waitForExistence(timeout: 2) { app.swipeUp() }
        XCTAssertTrue(total.exists, "o formulário pede confirmar o total")
        XCTAssertEqual(total.value as? String, "0", "o total vem desmarcado: a casa confirma o valor de novo")
    }

    func testAvisoDeChamarDeNovoPreenchidoEmAX5() {
        _ = abrirFolhaDeChamarDeNovoPeloTurno(
            extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"],
            nomeDaCaptura: "chamar-de-novo-aviso-ax5")
    }

    // MARK: V4 e B6

    func testMeuTurnoDoProfissionalMostraTurnoNaoVerificado() {
        let app = abrir(["-FRILA_SCENARIO", "turno-nao-verificado", "-FRILA_PUSH", "turno_nao_verificado",
                         "-FRILA_PUSH_ID", turnoDoProfissional])
        let estado = app.staticTexts["estado-do-turno"]
        XCTAssertTrue(estado.waitForExistence(timeout: 15), "o aviso abre o Meu turno")
        XCTAssertEqual(estado.label, "Turno não verificado")
        let aviso = app.descendants(matching: .any)["presenca-nao-verificada"]
        rolarAte(aviso, em: app)
        XCTAssertTrue(aviso.exists, "a presença diz que ficou não verificada")
        XCTAssertTrue(aviso.label.contains("Presença não verificada"), aviso.label)
        XCTAssertFalse(app.buttons["botao-ver-avaliacao"].exists, "sem presença verificada não há avaliação (RN07)")
    }

    func testTurnoDaCasaMostraPresencaNaoVerificada() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "turno-nao-verificado-contratante",
                         "-FRILA_AVISO", "turno_nao_verificado", "-FRILA_AVISO_ID", turnoDaCasa])
        let presenca = app.staticTexts["Presença não verificada."]
        rolarAte(presenca, em: app)
        XCTAssertTrue(presenca.waitForExistence(timeout: 15), "o aviso abre o turno, que diz que a presença não foi verificada")
    }

    /// A folha aberta, sem ninguém tocar, fica parada. A animação sem fim do carregando chegou a pegar o layout da folha, que
    /// ficava subindo e descendo uns 52 pt e levava o toque junto. Isso não acontecia em toda abertura (6 em 16 no iPhone 17
    /// Pro, iOS 26.5): com 10 aberturas, o defeito passa sem ser visto menos de 1 vez em 100.
    func testFolhaAbertaESemToqueFicaParada() {
        for abertura in 1...10 {
            let app = abrirFolhaDeChamarDeNovoPeloTurno(nomeDaCaptura: "folha-parada-\(abertura)")
            let total = app.switches["confirmar-total-chamada"]
            XCTAssertTrue(total.waitForExistence(timeout: Espera.aparecer))
            // O tempo de a folha acabar de subir; depois disso nada mais anda.
            Thread.sleep(forTimeInterval: 1.5)
            var alturas: [CGFloat] = []
            for _ in 0..<8 {  // cobre um ciclo inteiro do brilho (1,8 s)
                alturas.append(total.frame.minY)
                Thread.sleep(forTimeInterval: 0.23)
            }
            XCTAssertEqual(alturas.max() ?? 0, alturas.min() ?? 0, accuracy: 1,
                           "a folha se mexeu sozinha na abertura \(abertura): \(alturas)")
            app.terminate()
        }
    }

    func testRecadoDigitadoNaoFicaSobOEnviar() {
        let app = abrirFolhaDeChamarDeNovoPeloTurno(nomeDaCaptura: "chamar-de-novo-recado")
        let recado = app.descendants(matching: .any).matching(identifier: "chamada-recado").firstMatch
        let enviar = app.buttons["enviar-chamada"]
        for _ in 0..<12 where !recado.exists { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(recado.waitForExistence(timeout: Espera.aparecer))
        // Pelo turno, a folha vem preenchida e só falta confirmar o total.
        let total = app.switches["confirmar-total-chamada"]
        tocarNoVisivel(total, em: app, acimaDe: enviar, dx: 0.93)
        XCTAssertEqual(total.value as? String, "1", "o total ficou confirmado")
        tocarNoVisivel(recado, em: app, acimaDe: enviar)
        conferirRodapePresoAoEscrever(campo: recado, botao: enviar, em: app) {
            app.staticTexts["prazo-chamada-enviada"].waitForExistence(timeout: 10)
        }
    }
}
