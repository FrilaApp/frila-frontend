import FrilaApresentacao
import XCTest

@MainActor
final class ContaSuspensaUITests: XCTestCase {

    func testContaSuspensaNaoChegaAsTelasNormaisEMostraMotivo() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa"]
        app.launch()

        // 1. A tela de conta suspensa abre diretamente (Critério 1)
        let telaSuspensa = app.descendants(matching: .any)["tela-conta-suspensa"]
        XCTAssertTrue(telaSuspensa.waitForExistence(timeout: 10), "A tela de conta suspensa deve abrir diretamente")

        let aviso = app.descendants(matching: .any)["aviso-conta-suspensa"]
        XCTAssertTrue(aviso.waitForExistence(timeout: Espera.aparecer), "Aviso de conta suspensa deve estar visível")

        let motivo = app.descendants(matching: .any)["texto-motivo-suspensao"]
        XCTAssertTrue(motivo.waitForExistence(timeout: Espera.aparecer), "Motivo da suspensão deve estar visível")

        // 2. O resto do app não abre (as telas normais ficam inacessíveis)
        let abaConta = app.tabBars.buttons["Conta"]
        XCTAssertFalse(abaConta.exists, "Telas normais não devem ser acessadas por conta suspensa")

        let botaoMinhasVagas = app.buttons["minhas-vagas"]
        XCTAssertFalse(botaoMinhasVagas.exists, "Telas normais do contratante não devem ser acessadas")

        // 3. Ações secundárias que continuam disponíveis (RF24, RN13)
        let botaoExportar = app.buttons["conta-suspensa-exportar-dados"]
        XCTAssertTrue(botaoExportar.waitForExistence(timeout: Espera.aparecer), "Botão de exportar dados deve estar presente")
        XCTAssertTrue(botaoExportar.isEnabled, "A conta suspensa pode exportar os próprios dados")

        let botaoExcluir = app.buttons["conta-suspensa-excluir-conta"]
        XCTAssertTrue(botaoExcluir.waitForExistence(timeout: Espera.aparecer), "Opção de excluir conta deve estar disponível")

        let botaoSair = app.buttons["conta-suspensa-sair"]
        XCTAssertTrue(botaoSair.waitForExistence(timeout: Espera.aparecer), "Opção de sair deve estar disponível")
    }

    func testContaSuspensaExportaDadosEAbreCompartilhamento() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa"]
        app.launch()
        let exportar = app.buttons["conta-suspensa-exportar-dados"]
        XCTAssertTrue(exportar.waitForExistence(timeout: 10))
        if !exportar.isHittable { app.swipeUp() }
        XCTAssertTrue(exportar.isEnabled)
        exportar.tap()
        XCTAssertTrue(app.otherElements["ActivityListView"].waitForExistence(timeout: 5)
                      || app.navigationBars["UIActivityContentView"].waitForExistence(timeout: 5)
                      || app.collectionViews.firstMatch.waitForExistence(timeout: 5)
                      || app.sheets.firstMatch.waitForExistence(timeout: 5))
    }

    func testContestacaoEnviadaMostraProtocoloESegundaTentativaBloqueada() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa"]
        app.launch()

        let telaSuspensa = app.descendants(matching: .any)["tela-conta-suspensa"]
        XCTAssertTrue(telaSuspensa.waitForExistence(timeout: 10))

        // 1. Toca no botão para abrir formulário de contestação
        let botaoContestar = app.buttons["botao-contestar-suspensao"]
        XCTAssertTrue(botaoContestar.waitForExistence(timeout: Espera.aparecer))
        botaoContestar.tap()

        // 2. Preenche o relato com pelo menos 10 caracteres válidos
        let campoRelato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        XCTAssertTrue(campoRelato.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.images["icone-relato-valido-contestacao"].exists)
        campoRelato.tap()
        campoRelato.typeText("Contestação com motivos fundamentados pela parte")
        XCTAssertTrue(app.images["icone-relato-valido-contestacao"].exists)
        XCTAssertEqual(app.staticTexts["contador-relato-contestacao"].label, TextosContaSuspensa.relatoValidoAcessibilidade)

        // 3. Envia a contestação
        let botaoEnviar = app.buttons["botao-enviar-contestacao"]
        tocarFechandoTeclado(botaoEnviar, em: app)

        // 4. Protocolo e estado "em análise" são exibidos (Critério 2)
        let statusAnalise = app.descendants(matching: .any)["status-em-analise"]
        XCTAssertTrue(statusAnalise.waitForExistence(timeout: Espera.aparecer), "Estado em análise deve aparecer após envio")

        let protocolo = app.descendants(matching: .any)["protocolo-contestacao"]
        XCTAssertTrue(protocolo.waitForExistence(timeout: Espera.aparecer), "Número do protocolo deve ser exibido")

        let prazo = app.descendants(matching: .any)["prazo-resposta-contestacao"]
        XCTAssertTrue(prazo.waitForExistence(timeout: Espera.aparecer), "Prazo de resposta deve ser exibido")

        // 5. Segunda tentativa de contestação é bloqueada (botão de contestar não está disponível)
        XCTAssertFalse(app.buttons["botao-contestar-suspensao"].exists, "Segunda contestação não deve estar disponível")
        XCTAssertFalse(app.descendants(matching: .any)["campo-relato-contestacao"].exists, "Formulário não deve estar aberto")
    }

    /// Em AX5, "Enviar contestação" e "Cancelar" lado a lado se estrangulavam (QA do #105, achado 3).
    func testBotoesDaContestacaoEmpilhamEmAX5() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()

        let botaoContestar = app.buttons["botao-contestar-suspensao"]
        XCTAssertTrue(botaoContestar.waitForExistence(timeout: 10))
        for _ in 0..<8 where !botaoContestar.isHittable { app.swipeUp() }
        botaoContestar.tap()

        let enviar = app.buttons["botao-enviar-contestacao"]
        let cancelar = app.buttons["botao-cancelar-contestacao"]
        XCTAssertTrue(enviar.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<8 where !(enviar.isHittable && cancelar.isHittable) { app.swipeUp() }
        XCTAssertTrue(enviar.isHittable && cancelar.isHittable, "Os dois botões devem ficar tocáveis")

        XCTAssertGreaterThanOrEqual(cancelar.frame.minY, enviar.frame.maxY, "Em AX5, Cancelar fica abaixo de Enviar contestação")
        // A borda de 1,5 pt do botão secundário entra no frame dele.
        XCTAssertEqual(cancelar.frame.width, enviar.frame.width, accuracy: 2, "Empilhados, os dois botões têm a largura do cartão")
    }
    func testContestacaoRespondidaMostraProtocoloERecursoPorEmailSemNovoFormulario() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "contestacao-respondida"]
        app.launch()
        let protocolo = app.descendants(matching: .any)["protocolo-contestacao"]
        XCTAssertTrue(protocolo.waitForExistence(timeout: 10))
        XCTAssertTrue(protocolo.label.contains("11111111-2222-3333-4444-555555555555"))
        let mensagem = app.staticTexts["mensagem-protocolo-contestacao"]
        for _ in 0..<5 where !mensagem.isHittable { app.swipeUp() }
        XCTAssertTrue(mensagem.exists)
        XCTAssertTrue(mensagem.label.contains("A resposta da Equipe Frila é enviada por e-mail."))
        XCTAssertTrue(mensagem.label.contains("recurso adicional"))
        XCTAssertTrue(mensagem.label.contains("suporte@frilabr.com"))
        XCTAssertFalse(mensagem.label.contains("em análise"))
        XCTAssertFalse(app.descendants(matching: .any)["status-em-analise"].exists)
        XCTAssertFalse(app.buttons["botao-contestar-suspensao"].exists)
        XCTAssertFalse(app.buttons["botao-enviar-contestacao"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["campo-relato-contestacao"].exists)
    }

    // MARK: O que a pessoa escreve não some

    private let relatoDeTeste = "Texto escrito antes de sair do aplicativo"

    private func abrirContestacaoEEscrever(_ extras: [String] = []) -> (app: XCUIApplication, relato: XCUIElement) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let contestar = app.buttons["botao-contestar-suspensao"]
        XCTAssertTrue(contestar.waitForExistence(timeout: Espera.aparecer))
        contestar.tap()
        let relato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer), "o formulário abre")
        relato.tap()
        XCTAssertTrue(esperarFocoDoTeclado(relato, timeout: 5))
        relato.typeText(relatoDeTeste)
        return (app, relato)
    }

    /// Sai para a tela de início e volta, como quem vai olhar um e-mail no meio do texto.
    private func sairEVoltar(_ app: XCUIApplication) {
        XCUIDevice.shared.press(.home)
        // O tempo de o app ir para o segundo plano e de a volta redesenhar a tela.
        Thread.sleep(forTimeInterval: 1.5)
        app.activate()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15))
        Thread.sleep(forTimeInterval: 1.5)
    }

    private func conferirRelatoGuardado(_ relato: XCUIElement) {
        XCTAssertTrue(relato.exists, "o formulário continua aberto")
        XCTAssertEqual(relato.value as? String, relatoDeTeste, "o texto continua lá")
    }

    func testContestacaoDigitadaSobreviveASairDoAppEVoltarEEhEnviada() {
        let (app, relato) = abrirContestacaoEEscrever()
        sairEVoltar(app)
        sairEVoltar(app)
        conferirRelatoGuardado(relato)

        tocarFechandoTeclado(app.buttons["botao-enviar-contestacao"], em: app)
        XCTAssertTrue(app.descendants(matching: .any)["status-em-analise"].firstMatch.waitForExistence(timeout: Espera.aparecer),
                      "a resposta do envio aparece")
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-contestacao"].firstMatch.exists)
        // Um envio só: o segundo voltaria como contestação já aberta.
        XCTAssertFalse(app.descendants(matching: .any)["aviso-contestacao-ja-aberta"].exists)
        XCTAssertFalse(app.buttons["botao-enviar-contestacao"].exists)
    }

    func testContestacaoDigitadaSobreviveAMudancaDaPermissaoDeAviso() {
        let (app, relato) = abrirContestacaoEEscrever(["-FRILA_PERMISSAO_PUSH_AO_SAIR", "negada"])
        sairEVoltar(app)
        conferirRelatoGuardado(relato)
    }

    /// Quem sai da conta não deixa o texto para quem entrar depois no mesmo aparelho.
    func testSairDaContaNaoDeixaOTextoDaContestacaoParaAProximaEntrada() {
        let (app, _) = abrirContestacaoEEscrever()
        fecharTecladoPeloOk(app)
        let sair = app.buttons["conta-suspensa-sair"]
        for _ in 0..<8 where !sair.isHittable { app.swipeUp() }
        sair.tap()
        let confirmar = app.buttons["botao-confirmar-saida-dialogo"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        confirmar.tap()

        entrarComSenha(app, email: "pessoa@exemplo.com")
        let contestar = app.buttons["botao-contestar-suspensao"]
        XCTAssertTrue(contestar.waitForExistence(timeout: Espera.aparecer), "a entrada volta à conta suspensa")
        let relato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        XCTAssertFalse(relato.exists, "o formulário começa fechado")
        for _ in 0..<8 where !contestar.isHittable { app.swipeDown() }
        contestar.tap()
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        XCTAssertNotEqual(relato.value as? String, relatoDeTeste, "o texto da entrada anterior não volta")
    }

    // MARK: O que mudou no servidor enquanto a pessoa estava fora

    /// A pessoa já está no app quando a conta é suspensa: quem mostra a suspensão é a guarda, por cima do app.
    private func suspensaDentroDoApp(depois: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_CONTA_AO_SAIR", (["suspensa"] + depois).joined(separator: ",")]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: Espera.aparecer), "a pessoa entra no app")
        sairEVoltar(app)
        XCTAssertTrue(app.buttons["botao-contestar-suspensao"].waitForExistence(timeout: Espera.aparecer),
                      "a volta mostra a suspensão")
        return app
    }

    private func escreverRelato(_ app: XCUIApplication) -> XCUIElement {
        app.buttons["botao-contestar-suspensao"].tap()
        let relato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer), "o formulário abre")
        relato.tap()
        XCTAssertTrue(esperarFocoDoTeclado(relato, timeout: 5))
        relato.typeText(relatoDeTeste)
        return relato
    }

    private func conferirDeVoltaAoApp(_ app: XCUIApplication) {
        // Pela tela, e não pelo botão: com o formulário aberto o botão "Contestar" já não existe.
        XCTAssertTrue(app.descendants(matching: .any)["tela-conta-suspensa"].waitForNonExistence(timeout: Espera.aparecer),
                      "a suspensão sai da tela")
        XCTAssertFalse(app.descendants(matching: .any)["campo-relato-contestacao"].exists)
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: Espera.aparecer), "a pessoa volta ao app")
    }

    func testContaReativadaForaDoAppLevaAoApp() {
        let (app, _) = abrirContestacaoEEscrever(["-FRILA_CONTA_AO_SAIR", "reativada"])
        sairEVoltar(app)
        conferirDeVoltaAoApp(app)
    }

    func testContaReativadaForaDoAppLevaAoAppPelaGuarda() {
        let app = suspensaDentroDoApp(depois: ["reativada"])
        _ = escreverRelato(app)
        sairEVoltar(app)
        conferirDeVoltaAoApp(app)
    }

    func testAMesmaSuspensaoMantemOTextoPelaGuarda() {
        let app = suspensaDentroDoApp(depois: [])
        let relato = escreverRelato(app)
        sairEVoltar(app)
        conferirRelatoGuardado(relato)
    }

    func testOutraSuspensaoDescartaOTextoDaAnterior() {
        let (app, relato) = abrirContestacaoEEscrever(["-FRILA_CONTA_AO_SAIR", "outra"])
        sairEVoltar(app)
        XCTAssertTrue(relato.waitForNonExistence(timeout: Espera.aparecer), "o formulário da suspensão anterior fecha")
        let motivo = app.descendants(matching: .any)["texto-motivo-suspensao"].firstMatch
        XCTAssertTrue(motivo.label.contains("Outra denúncia"), "a tela mostra a suspensão nova: \(motivo.label)")
        app.buttons["botao-contestar-suspensao"].tap()
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        XCTAssertNotEqual(relato.value as? String, relatoDeTeste, "o texto era da outra suspensão")
    }

    func testSemRedeNaVoltaNaoApagaOTextoNemMudaATela() {
        let (app, relato) = abrirContestacaoEEscrever(["-FRILA_CONTA_AO_SAIR", "sem-rede"])
        sairEVoltar(app)
        conferirRelatoGuardado(relato)
        XCTAssertFalse(app.descendants(matching: .any)["aviso-erro-contestacao"].exists, "a conferência falha calada")
    }

    private func sairDaContaSuspensa(_ app: XCUIApplication) {
        fecharTecladoPeloOk(app)
        let sair = app.buttons["conta-suspensa-sair"]
        for _ in 0..<8 where !sair.isHittable { app.swipeUp() }
        sair.tap()
        let confirmar = app.buttons["botao-confirmar-saida-dialogo"]
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer))
        confirmar.tap()
    }

    /// A envia a contestação, sai antes da resposta e B entra. A resposta de A não pode mexer na tela de B.
    func testEnvioDeQuemSaiuNaoReavaliaASessaoDeQuemEntrou() {
        let (app, _) = abrirContestacaoEEscrever(["-FRILA_ENVIO_PRESO", "-FRILA_CONTA_AO_SAIR", "soltar-envio"])
        tocarFechandoTeclado(app.buttons["botao-enviar-contestacao"], em: app)
        sairDaContaSuspensa(app)
        entrarComSenha(app, email: "pessoa@exemplo.com")
        XCTAssertTrue(app.buttons["botao-contestar-suspensao"].waitForExistence(timeout: Espera.aparecer))

        let relato = escreverRelato(app)
        sairEVoltar(app)  // solta o envio de A
        Thread.sleep(forTimeInterval: 1.5)
        conferirRelatoGuardado(relato)
    }

    /// O aviso sobre a situação da conta reavalia a sessão e recria a tela: o texto da mesma suspensão continua.
    func testAvisoSobreASituacaoDaContaNaoApagaOTexto() {
        let app = suspensaDentroDoApp(depois: ["aviso", "aviso"])
        _ = escreverRelato(app)
        let relato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        // A primeira volta passa da guarda para a tela da entrada; a segunda recria a da entrada.
        for _ in 0..<2 {
            sairEVoltar(app)
            _ = relato.waitForExistence(timeout: Espera.aparecer)
            conferirRelatoGuardado(relato)
        }
    }

    // MARK: A folha aberta pela vaga de um aviso

    private func abrirFolhaPelaVagaDoAviso(_ extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "inelegivel-suspenso", "-FRILA_PUSH", "vaga",
                               "-FRILA_PUSH_ID", "40000000-0000-0000-0000-000000000001"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: Espera.aparecer), "o aviso abre a vaga")
        tocar(candidatar)
        let contestar = app.buttons["contestar"]
        XCTAssertTrue(contestar.waitForExistence(timeout: Espera.aparecer))
        tocar(contestar)
        XCTAssertTrue(app.buttons["botao-contestar-suspensao"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    func testSairDaContaPelaFolhaDaVagaDoAvisoSai() {
        let app = abrirFolhaPelaVagaDoAviso()
        sairDaContaSuspensa(app)
        XCTAssertTrue(app.textFields["entrada-senha-email"].waitForExistence(timeout: Espera.aparecer),
                      "a pessoa sai para a entrada")
    }

    /// A folha guarda a geração da sessão: o envio de quem saiu não leva quem entrou de volta à lista.
    func testEnvioDaFolhaDeQuemSaiuNaoMexeNaTelaDeQuemEntrou() {
        let app = abrirFolhaPelaVagaDoAviso(["-FRILA_ENVIO_PRESO", "-FRILA_CONTA_AO_SAIR", "reativada,soltar-envio"])
        _ = escreverRelato(app)
        tocarFechandoTeclado(app.buttons["botao-enviar-contestacao"], em: app)
        sairDaContaSuspensa(app)
        entrarComSenha(app, email: "pessoa@exemplo.com")
        XCTAssertTrue(app.buttons["botao-contestar-suspensao"].waitForExistence(timeout: Espera.aparecer))

        sairEVoltar(app)  // reativa a conta de quem entrou
        let vaga = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        XCTAssertTrue(vaga.waitForExistence(timeout: Espera.aparecer), "quem entrou chega à lista")
        tocar(vaga)
        let detalhe = app.descendants(matching: .any)["tela-detalhe-vaga"]
        XCTAssertTrue(detalhe.waitForExistence(timeout: Espera.aparecer))

        sairEVoltar(app)  // solta o envio de quem saiu
        Thread.sleep(forTimeInterval: 1.5)
        XCTAssertTrue(detalhe.exists, "quem entrou continua na vaga que abriu")
    }

    func testContestacaoDigitadaNaoFicaSobOsBotoes() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "conta-suspensa"]
        app.launch()
        let contestar = app.buttons["botao-contestar-suspensao"]
        XCTAssertTrue(contestar.waitForExistence(timeout: Espera.aparecer))
        contestar.tap()
        let relato = app.descendants(matching: .any)["campo-relato-contestacao"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        let enviar = app.buttons["botao-enviar-contestacao"]
        tocarNoVisivel(relato, em: app, acimaDe: enviar)
        conferirRodapePresoAoEscrever(campo: relato, botao: enviar, em: app) {
            app.descendants(matching: .any)["status-em-analise"].firstMatch.waitForExistence(timeout: Espera.aparecer)
        }
    }
}
