import FrilaApresentacao
import XCTest

/// "Por que recebo vagas" com os critérios reais e o pedido de revisão do despacho (#18).
@MainActor
final class PorQueReceboVagasUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"

    /// Abre a folha a partir de Meu perfil, no cenário de sucesso do dublê.
    private func abrirFolha(cenario: String = "success", argumentos: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario] + argumentos
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
        let botaoPerfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(botaoPerfil.waitForExistence(timeout: 5))
        botaoPerfil.tap()
        XCTAssertTrue(app.navigationBars["Meu perfil"].waitForExistence(timeout: 5))

        let botao = app.buttons["perfil-por-que-recebo"]
        XCTAssertTrue(botao.waitForExistence(timeout: 5))
        for _ in 0..<8 where !botao.isHittable { app.swipeUp() }
        botao.tap()
        XCTAssertTrue(app.navigationBars["Por que recebo vagas"].waitForExistence(timeout: 5))
        return app
    }

    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication) {
        for _ in 0..<8 where !elemento.isHittable { app.swipeUp() }
    }

    private func guardarCaptura(_ nome: String) {
        RunLoop.current.run(until: Date().addingTimeInterval(0.8))
        let anexo = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    func testSairDaEquipePedeConfirmacaoEACasaSome() {
        let app = abrirFolha(argumentos: ["-FRILA_MODO_CLARO", "-FRILA_SEM_ANIMACOES"])
        let sair = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "sair-da-equipe-")).firstMatch
        XCTAssertTrue(sair.waitForExistence(timeout: 5), "cada casa da equipe tem o botão de sair")
        rolarAte(sair, em: app)
        XCTAssertEqual(sair.label, "Sair da equipe de Bistrô Ipê")
        XCTAssertGreaterThanOrEqual(sair.frame.height, 44)

        sair.tap()
        let alerta = app.alerts["Sair da equipe de Bistrô Ipê?"]
        XCTAssertTrue(alerta.waitForExistence(timeout: 5), "sair pede confirmação")
        guardarCaptura("equipe-confirmar-saida")
        alerta.buttons["Cancelar"].tap()
        XCTAssertTrue(app.staticTexts["Bistrô Ipê"].exists, "cancelar não muda nada")

        sair.tap()
        app.alerts.buttons["Sair da equipe"].firstMatch.tap()

        XCTAssertTrue(app.descendants(matching: .any)["aviso-da-equipe"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["Bistrô Ipê"].exists, "a casa some da lista")
        XCTAssertFalse(sair.exists)
        rolarAte(app.descendants(matching: .any)["criterios-frequencia"], em: app)
        guardarCaptura("equipe-depois-de-sair")
    }

    func testSairDaEquipeEmAX5() {
        let app = abrirFolha(argumentos: ["-FRILA_MODO_CLARO", "-FRILA_SEM_ANIMACOES",
                                          "-UIPreferredContentSizeCategoryName", Self.ax5])
        let sair = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "sair-da-equipe-")).firstMatch
        for _ in 0..<20 where !(sair.exists && sair.isHittable && sair.frame.maxY < app.windows.firstMatch.frame.height - 40) {
            app.swipeUp()
        }
        XCTAssertTrue(sair.isHittable, "em AX5 o botão continua alcançável")
        XCTAssertGreaterThanOrEqual(sair.frame.height, 44)
        guardarCaptura("equipe-ax5")
        sair.tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        guardarCaptura("equipe-ax5-confirmar")
    }

    func testMostraCriteriosReaisEContestaComProtocolo() {
        let app = abrirFolha()

        // 1. O texto aprovado continua, e os critérios vêm do dublê (critério 1)
        let explicacao = app.descendants(matching: .any)["perfil-explicacao-vagas"]
        XCTAssertTrue(explicacao.waitForExistence(timeout: 5))

        let funcoes = app.descendants(matching: .any)["criterios-funcoes"]
        XCTAssertTrue(funcoes.waitForExistence(timeout: 5), "a seção da função deve existir")
        XCTAssertTrue(funcoes.label.contains("Garçom"), "a função real deve aparecer: \(funcoes.label)")

        let horarios = app.descendants(matching: .any)["criterios-horarios"]
        XCTAssertTrue(horarios.exists)
        XCTAssertTrue(horarios.label.contains("Sexta-feira"), "a grade real deve aparecer: \(horarios.label)")

        let distancia = app.descendants(matching: .any)["criterios-distancia"]
        XCTAssertTrue(distancia.exists)
        XCTAssertTrue(distancia.label.contains("15 km"), "os 15 km devem aparecer: \(distancia.label)")

        let equipes = app.descendants(matching: .any)["criterios-equipes"]
        rolarAte(equipes, em: app)
        XCTAssertTrue(equipes.exists)
        XCTAssertTrue(app.staticTexts["Bistrô Ipê"].exists, "a equipe de confiança deve aparecer")

        // 2. Contestar pede o relato e mostra o protocolo com o prazo (critério 2)
        let contestar = app.buttons["botao-contestar-despacho"]
        rolarAte(contestar, em: app)
        XCTAssertTrue(contestar.waitForExistence(timeout: 5))
        contestar.tap()

        let campo = app.descendants(matching: .any)["campo-relato-despacho"].firstMatch
        XCTAssertTrue(campo.waitForExistence(timeout: 5))
        XCTAssertFalse(app.images["icone-relato-valido-despacho"].exists)
        campo.tap()
        campo.typeText("Não recebi a vaga de sexta no Bistrô Ipê")
        XCTAssertTrue(app.images["icone-relato-valido-despacho"].exists)
        XCTAssertEqual(app.staticTexts["contador-relato-despacho"].label, TextosPorQueReceboVagas.relatoValidoAcessibilidade)

        let enviar = app.buttons["botao-enviar-revisao"]
        rolarAte(enviar, em: app)
        XCTAssertTrue(enviar.waitForExistence(timeout: 5))
        tocarFechandoTeclado(enviar, em: app)

        let enviado = app.descendants(matching: .any)["status-revisao-enviada"]
        XCTAssertTrue(enviado.waitForExistence(timeout: 5), "o pedido enviado deve aparecer")
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-revisao-despacho"].waitForExistence(timeout: 5), "o protocolo deve aparecer")
        XCTAssertTrue(app.descendants(matching: .any)["prazo-resposta-revisao"].waitForExistence(timeout: 5), "o prazo de resposta deve aparecer")
        XCTAssertFalse(app.buttons["botao-contestar-despacho"].exists, "enviado, o botão dá lugar ao protocolo")

        // 3. Fechar volta a Meu perfil
        let fechar = app.buttons["fechar-explicacao-vagas"]
        XCTAssertTrue(fechar.waitForExistence(timeout: 5))
        fechar.tap()
        XCTAssertTrue(app.navigationBars["Meu perfil"].waitForExistence(timeout: 5))
        let reabrir = app.buttons["perfil-por-que-recebo"]
        rolarAte(reabrir, em: app)
        reabrir.tap()
        XCTAssertTrue(app.descendants(matching: .any)["protocolo-revisao-despacho"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["botao-contestar-despacho"].exists, "reabrir conserva o protocolo e não oferece outro pedido")
    }

    /// 0.2.62 (RF27): quem já contestou abre a tela e vê o protocolo que o servidor devolve com os
    /// critérios, sem o botão de contestar e sem precisar esbarrar no 409.
    func testContestacaoDoServidorMostraProtocoloSemOferecerNovoPedido() {
        let app = abrirFolha(cenario: "despacho-com-protocolo")

        let protocolo = app.descendants(matching: .any)["protocolo-revisao-despacho"]
        rolarAte(protocolo, em: app)
        XCTAssertTrue(protocolo.waitForExistence(timeout: 10), "o protocolo da contestação já feita deve aparecer")
        // V23 da conferência visual da 1.1: o número curto (contrato 0.2.40) da ocorrência
        // A0000000-0000-0000-0000-000000000003, e não o UUID inteiro, que quebrava a linha.
        XCTAssertEqual(protocolo.label, "#A0000000", "o protocolo deve ser o da ocorrência que o servidor devolveu")
        XCTAssertTrue(app.descendants(matching: .any)["status-revisao-enviada"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["prazo-resposta-revisao"].exists, "o prazo de resposta deve aparecer")
        XCTAssertFalse(app.buttons["botao-contestar-despacho"].exists, "com contestação aberta, não há outro pedido")
        XCTAssertFalse(app.descendants(matching: .any)["campo-relato-despacho"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["status-revisao-ja-aberta"].exists, "o protocolo dispensa o aviso do 409")
    }

    func testContestacaoJaAbertaExplica409EImpedeNovoPedidoAoReabrir() {
        let app = abrirFolha(cenario: "despacho-contestacao-ja-aberta")
        let contestar = app.buttons["botao-contestar-despacho"]
        rolarAte(contestar, em: app)
        contestar.tap()
        let campo = app.descendants(matching: .any)["campo-relato-despacho"].firstMatch
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        campo.tap()
        campo.typeText("Não recebi a vaga de sexta no Bistrô Ipê")
        let enviar = app.buttons["botao-enviar-revisao"]
        rolarAte(enviar, em: app)
        tocarFechandoTeclado(enviar, em: app)
        let aviso = app.descendants(matching: .any)["status-revisao-ja-aberta"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 10))
        XCTAssertTrue(aviso.label.contains("Já existe uma contestação"))
        XCTAssertTrue(aviso.label.contains("e-mail"))
        XCTAssertFalse(app.buttons["botao-contestar-despacho"].exists)
        XCTAssertFalse(app.buttons["botao-enviar-revisao"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["protocolo-revisao-despacho"].exists, "409 não devolve protocolo")
        app.buttons["fechar-explicacao-vagas"].tap()
        let reabrir = app.buttons["perfil-por-que-recebo"]
        XCTAssertTrue(reabrir.waitForExistence(timeout: 10))
        rolarAte(reabrir, em: app)
        reabrir.tap()
        XCTAssertTrue(aviso.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["botao-contestar-despacho"].exists)
    }

    /// Em AX5 nada corta nem some: as seções existem, Fechar fica tocável e os dois botões do
    /// formulário empilham com a largura do cartão (QA do #105 na conta suspensa).
    func testEmAX5SecoesExistemEBotoesDaRevisaoEmpilham() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        let app = abrirFolha(argumentos: ["-UIPreferredContentSizeCategoryName", Self.ax5])

        XCTAssertTrue(app.descendants(matching: .any)["criterios-funcoes"].waitForExistence(timeout: 5))
        let fechar = app.buttons["fechar-explicacao-vagas"]
        XCTAssertTrue(fechar.exists && fechar.isHittable, "Fechar deve ficar tocável em AX5")

        let contestar = app.buttons["botao-contestar-despacho"]
        XCTAssertTrue(contestar.waitForExistence(timeout: 5))
        rolarAte(contestar, em: app)
        XCTAssertTrue(contestar.isHittable, "Contestar deve ficar tocável em AX5")
        contestar.tap()

        let enviar = app.buttons["botao-enviar-revisao"]
        let cancelar = app.buttons["botao-cancelar-revisao"]
        XCTAssertTrue(enviar.waitForExistence(timeout: 5))
        for _ in 0..<8 where !(enviar.isHittable && cancelar.isHittable) { app.swipeUp() }
        XCTAssertTrue(enviar.isHittable && cancelar.isHittable, "os dois botões devem ficar tocáveis")

        XCTAssertGreaterThanOrEqual(cancelar.frame.minY, enviar.frame.maxY, "em AX5, Cancelar fica abaixo de Enviar pedido")
        XCTAssertEqual(cancelar.frame.width, enviar.frame.width, accuracy: 2, "empilhados, os dois botões têm a largura do cartão")
        XCTAssertAlvoMinimo(enviar.frame.height)
        XCTAssertAlvoMinimo(cancelar.frame.height)
    }

    func testPedidoDigitadoNaoFicaAtrasDoTeclado() {
        let app = abrirFolha()
        let contestar = app.buttons["botao-contestar-despacho"]
        rolarAte(contestar, em: app)
        tocarNoVisivel(contestar, em: app)
        let relato = app.descendants(matching: .any)["campo-relato-despacho"].firstMatch
        XCTAssertTrue(relato.waitForExistence(timeout: Espera.aparecer))
        let enviar = app.buttons["botao-enviar-revisao"]
        XCTAssertLessThanOrEqual(relato.frame.maxY, enviar.frame.minY, "aberto o formulário, o campo não fica sob o botão")
        tocarNoVisivel(relato, em: app, acimaDe: enviar)
        conferirRodapePresoAoEscrever(campo: relato, botao: app.buttons["botao-enviar-revisao"], em: app) {
            app.descendants(matching: .any)["status-revisao-enviada"].firstMatch.waitForExistence(timeout: Espera.aparecer)
        }
    }
}
