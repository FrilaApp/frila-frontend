import XCTest

/// O modo seleção do lado de quem trabalha (#10), no dublê: a candidatura fica enviada, com
/// Retirar candidatura; as pendentes ficam na aba Candidaturas; e quem foi escolhido, recusado ou
/// esperava quando a seleção fechou vê o que aconteceu, inclusive pelo toque no push. A vaga é a
/// de `vaga.json`, e a candidatura dos cenários `candidatura-*` é a de `candidatura-selecao.json`.
@MainActor
final class ModoSelecaoDoProfissionalUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"
    private let vagaID = "40000000-0000-0000-0000-000000000001"
    private let candidaturaID = "6F1C2A4E-2B7D-4C5E-9A1F-3D2E1C0B9A88"
    /// O turno do cenário `candidatura-escolhida`.
    private let turnoID = "84000000-0000-0000-0000-000000000001"

    override func setUp() {
        continueAfterFailure = false
    }

    private func abrir(_ cenario: String, extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario] + extras
        app.launch()
        return app
    }

    /// O toque num push, pelo roteador único do #8.
    private func abrir(_ cenario: String, push tipo: String, id: String) -> XCUIApplication {
        abrir(cenario, extras: ["-FRILA_PUSH", tipo, "-FRILA_PUSH_ID", id])
    }

    private func elemento(_ id: String, em app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[id]
    }

    /// Toca em Retirar candidatura e responde ao alerta com o botão pedido.
    private func retirar(em app: XCUIApplication, responder resposta: String) {
        let retirar = app.buttons["retirar-candidatura"]
        XCTAssertTrue(retirar.waitForExistence(timeout: 10))
        retirar.tap()
        let pergunta = app.alerts["Retirar a candidatura?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        XCTAssertTrue(pergunta.staticTexts["Sua candidatura a esta vaga será retirada. Enquanto ela aceitar candidaturas, dá para se candidatar de novo."].exists)
        pergunta.buttons[resposta].tap()
    }

    // MARK: Já escolhida, com a vaga ainda na lista

    private func jaEscolhida(ax5: Bool) {
        let app = abrir("escolhida-com-vaga-aberta", extras: ax5 ? ["-UIPreferredContentSizeCategoryName", Self.ax5] : [])
        let vaga = app.buttons["vaga-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let verTurno = app.buttons["ver-meu-turno"]
        XCTAssertTrue(verTurno.waitForExistence(timeout: 10), "quem já está confirmado vai ao turno")
        XCTAssertFalse(app.buttons["candidatar"].exists, "e não se candidata de novo")
        XCTAssertTrue(app.staticTexts["Você está confirmado"].exists)
        XCTAssertFalse(app.staticTexts["O estabelecimento escolhe entre os candidatos. Enviar a candidatura não confirma o turno."].exists)
        XCTAssertAlvoMinimo(verTurno.frame.height)
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "vaga-ja-confirmado\(ax5 ? "-ax5" : "")"
        captura.lifetime = .keepAlways
        add(captura)
        verTurno.tap()
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: 10))
    }

    func testQuemJaFoiEscolhidoVeQueEstaConfirmadoEVaiAoTurno() { jaEscolhida(ax5: false) }
    func testQuemJaFoiEscolhidoVeQueEstaConfirmadoComALetraMaxima() { jaEscolhida(ax5: true) }

    // MARK: Candidatura enviada e retirada

    func testCandidatarEmVagaDeSelecaoMostraCandidaturaEnviadaEDeixaRetirar() {
        let app = abrir("vaga-em-selecao")

        let vaga = app.buttons["vaga-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: 10))
        let notaSelecao = "O estabelecimento escolhe entre os candidatos. Enviar a candidatura não confirma o turno."
        XCTAssertTrue(app.staticTexts[notaSelecao].waitForExistence(timeout: 5), "o detalhe diz que a vaga é de seleção")
        candidatar.tap()

        // Pendente: a tela diz que a candidatura foi enviada, e não que a pessoa está confirmada.
        let enviada = elemento("candidatura-enviada", em: app)
        XCTAssertTrue(enviada.waitForExistence(timeout: 10))
        XCTAssertTrue(enviada.label.contains("Candidatura enviada"), enviada.label)
        XCTAssertTrue(enviada.label.contains("O estabelecimento escolhe entre os candidatos"), enviada.label)
        XCTAssertFalse(elemento("resultado-confirmada", em: app).exists)
        XCTAssertFalse(elemento("como-chegar-do-turno", em: app).exists, "sem escolha não há turno nem Como chegar")

        // Retirar pede confirmação: Cancelar não retira nada.
        retirar(em: app, responder: "Cancelar")
        XCTAssertTrue(enviada.waitForExistence(timeout: 5))
        XCTAssertFalse(elemento("candidatura-retirada", em: app).exists)

        retirar(em: app, responder: "Retirar")
        let retirada = elemento("candidatura-retirada", em: app)
        XCTAssertTrue(retirada.waitForExistence(timeout: 10))
        XCTAssertTrue(retirada.label.contains("Candidatura retirada"), retirada.label)
        XCTAssertFalse(app.buttons["retirar-candidatura"].exists)

        // A candidatura retirada continua na aba Candidaturas, entre as anteriores.
        app.buttons["ver-minhas-candidaturas"].tap()
        XCTAssertTrue(elemento("tela-minhas-candidaturas", em: app).waitForExistence(timeout: 10))
        let retiradaNaLista = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'candidatura-'")).firstMatch
        XCTAssertTrue(retiradaNaLista.waitForExistence(timeout: 10))
        XCTAssertTrue(retiradaNaLista.label.contains("Candidatura retirada"), retiradaNaLista.label)
        XCTAssertFalse(app.staticTexts["Aguardando resposta"].exists)
    }

    func testCandidaturaPendenteFicaNaAbaCandidaturasEODetalheDeixaRetirar() {
        let app = abrir("candidatura-pendente")

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        XCTAssertTrue(app.staticTexts["Aguardando resposta"].waitForExistence(timeout: 10))
        let pendente = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(pendente.waitForExistence(timeout: 5))
        XCTAssertTrue(pendente.label.contains("Aguardando a escolha do estabelecimento"), pendente.label)

        // O toque leva à vaga, sem sair da aba: no lugar de Candidatar-me, a candidatura enviada com a retirada.
        pendente.tap()
        XCTAssertTrue(elemento("tela-detalhe-vaga", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(elemento("candidatura-enviada", em: app).waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["candidatar"].exists)

        app.navigationBars.buttons["Candidaturas"].tap()
        XCTAssertTrue(elemento("tela-minhas-candidaturas", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(aba.isSelected, "a vaga aberta pela aba Candidaturas fica nela")
        XCTAssertTrue(pendente.waitForExistence(timeout: 10))

        pendente.tap()
        XCTAssertTrue(elemento("tela-detalhe-vaga", em: app).waitForExistence(timeout: 10))

        retirar(em: app, responder: "Retirar")

        // Retirada, a vaga volta a aceitar a candidatura da pessoa.
        XCTAssertTrue(app.buttons["candidatar"].waitForExistence(timeout: 10))
        XCTAssertTrue(elemento("candidatura-retirada", em: app).exists)
        XCTAssertFalse(app.buttons["retirar-candidatura"].exists)

        // O voltar da barra cai na lista de candidaturas, já com a retirada.
        app.navigationBars.buttons["Candidaturas"].tap()
        XCTAssertTrue(elemento("tela-minhas-candidaturas", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(aba.isSelected)
        XCTAssertTrue(pendente.waitForExistence(timeout: 10))
        let retirada = NSPredicate(format: "label CONTAINS 'Candidatura retirada'")
        expectation(for: retirada, evaluatedWith: pendente)
        waitForExpectations(timeout: 10)
    }

    func testRetirarSemConexaoAvisaENaoTiraOBotao() {
        // O aviso de vaga abre o detalhe da vaga em que a conta já tem candidatura pendente.
        let app = abrir("retirar-sem-rede", push: "vaga", id: vagaID)
        XCTAssertTrue(elemento("candidatura-enviada", em: app).waitForExistence(timeout: 15))

        retirar(em: app, responder: "Retirar")

        let falha = elemento("retirada-falha", em: app)
        XCTAssertTrue(falha.waitForExistence(timeout: 10))
        XCTAssertTrue(falha.label.contains("Sem conexão. A candidatura não foi retirada; tente de novo quando a internet voltar."), falha.label)
        XCTAssertTrue(elemento("candidatura-enviada", em: app).exists)
        XCTAssertTrue(app.buttons["retirar-candidatura"].isEnabled, "a retirada não entra em fila: fica para tentar de novo")
        XCTAssertFalse(elemento("candidatura-retirada", em: app).exists)
    }

    // MARK: Critério 1: escolhida e recusada

    func testPushDeConfirmacaoAbreOTurnoDeQuemFoiEscolhido() {
        let app = abrir("candidatura-escolhida", push: "confirmacao", id: turnoID)

        XCTAssertTrue(elemento("tela-meu-turno", em: app).waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Turno confirmado"].exists)
        XCTAssertTrue(elemento("como-chegar-do-turno", em: app).waitForExistence(timeout: 10), "a escolha leva ao Como chegar do turno")
        XCTAssertFalse(elemento("contato-do-turno", em: app).exists)
    }

    func testCandidaturaEscolhidaApareceConfirmadaNaAbaELevaAosMeusTurnos() {
        let app = abrir("candidatura-escolhida")

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        let escolhida = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(escolhida.waitForExistence(timeout: 10))
        XCTAssertTrue(escolhida.label.contains("Confirmada: o turno está em Meus turnos"), escolhida.label)

        escolhida.tap()
        XCTAssertTrue(elemento("tela-meus-turnos", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["meu-turno-\(turnoID)"].waitForExistence(timeout: 10))
    }

    func testCandidaturaComTurnoCanceladoApareceComoCanceladaNaAbaEAbreODetalheSemAcoes() {
        let app = abrir("candidatura-com-turno-cancelado")

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        let cancelada = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(cancelada.waitForExistence(timeout: 10))
        XCTAssertTrue(cancelada.label.contains("Turno cancelado"), cancelada.label)
        XCTAssertFalse(cancelada.label.contains("Confirmada"), cancelada.label)

        cancelada.tap()
        XCTAssertTrue(elemento("tela-meu-turno", em: app).waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["estado-do-turno"].label, "Turno cancelado")
        XCTAssertTrue(elemento("cancelamento-do-turno", em: app).waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["fazer-checkin"].exists)
        XCTAssertFalse(elemento("como-chegar-do-turno", em: app).exists)
        XCTAssertFalse(elemento("presenca-do-turno", em: app).exists)

        app.navigationBars.buttons["Candidaturas"].tap()
        XCTAssertTrue(elemento("tela-minhas-candidaturas", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(aba.isSelected)
    }

    func testPushDeCandidaturaRecusadaDizQueOutraPessoaFoiEscolhida() {
        let app = abrir("candidatura-recusada", push: "candidatura_recusada", id: vagaID)

        let indisponivel = elemento("vaga-indisponivel", em: app)
        XCTAssertTrue(indisponivel.waitForExistence(timeout: 15))
        XCTAssertTrue(indisponivel.label.contains("O estabelecimento escolheu outra pessoa"), indisponivel.label)
        XCTAssertTrue(indisponivel.label.contains("A vaga foi preenchida, e a sua candidatura não foi escolhida."), indisponivel.label)
        XCTAssertFalse(app.buttons["candidatar"].exists)
        XCTAssertFalse(app.buttons["retirar-candidatura"].exists)
        // O título do que aconteceu fica só no corpo: a barra diz "Detalhe da vaga".
        XCTAssertTrue(app.navigationBars["Detalhe da vaga"].exists)
        XCTAssertFalse(app.navigationBars["O estabelecimento escolheu outra pessoa"].exists)

        // Pelo push, o voltar cai na lista de vagas.
        XCTAssertEqual(app.buttons["voltar-para-lista"].label, "Ver outras vagas perto de você")
        app.buttons["voltar-para-lista"].tap()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
    }

    // MARK: Vaga que encerrou depois de a lista ser lida

    /// O detalhe aberto pela lista confere o que o servidor diz, como o do aviso: encerrada não oferece a candidatura.
    func testDetalheAbertoPelaListaNaoOfereceAceitarVagaEncerrada() {
        let app = abrir("vaga-fechou-depois-da-lista")
        let vaga = app.buttons["vaga-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()

        let indisponivel = elemento("vaga-indisponivel", em: app)
        XCTAssertTrue(indisponivel.waitForExistence(timeout: 10), "a vaga encerrada abre a explicação, e não o detalhe")
        XCTAssertTrue(indisponivel.label.contains("Vaga encerrada"), indisponivel.label)
        XCTAssertFalse(app.buttons["candidatar"].exists)

        app.buttons["voltar-para-lista"].tap()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
    }

    /// `409 vaga_encerrada`: a lista do servidor ainda traz a vaga (o cenário a mantém nela), e o app já não a mostra.
    func testVagaRecusadaComoEncerradaSaiDaListaAoVoltar() {
        let app = abrir("vaga-encerrada")
        let vaga = app.buttons["vaga-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        vaga.tap()
        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: 10))
        candidatar.tap()

        XCTAssertTrue(elemento("resultado-vaga-encerrada", em: app).waitForExistence(timeout: 10))
        app.buttons["voltar-para-lista"].tap()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
        XCTAssertTrue(vaga.waitForNonExistence(timeout: 5), "a vaga encerrada não volta para a lista")
    }

    // MARK: Critério 2: a seleção fechou sem escolha

    func testPushDeSelecaoEncerradaDizQueAVagaFechouSemEscolherACandidatura() {
        let app = abrir("candidatura-expirada", push: "selecao_encerrada", id: vagaID)

        let indisponivel = elemento("vaga-indisponivel", em: app)
        XCTAssertTrue(indisponivel.waitForExistence(timeout: 15))
        XCTAssertTrue(indisponivel.label.contains("A seleção desta vaga foi encerrada"), indisponivel.label)
        XCTAssertTrue(indisponivel.label.contains("A vaga fechou sem que a sua candidatura fosse escolhida."), indisponivel.label)
        XCTAssertFalse(app.buttons["candidatar"].exists)

        // A aba Candidaturas guarda o desfecho, e o toque nela leva à mesma explicação, sem sair da aba.
        app.buttons["voltar-para-lista"].tap()
        let aba = app.tabBars.buttons["Candidaturas"]
        aba.tap()
        let expirada = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(expirada.waitForExistence(timeout: 10))
        XCTAssertTrue(expirada.label.contains("A vaga foi encerrada ou cancelada antes de a sua candidatura ser escolhida"), expirada.label)
        expirada.tap()
        XCTAssertTrue(indisponivel.waitForExistence(timeout: 10))
        XCTAssertTrue(indisponivel.label.contains("A seleção desta vaga foi encerrada"), indisponivel.label)
        XCTAssertTrue(aba.isSelected, "quem veio da aba Candidaturas continua nela")

        // Quem veio da aba Candidaturas volta para ela, pelo botão da tela ou pelo voltar da barra.
        let voltar = app.buttons["voltar-para-lista"]
        XCTAssertEqual(voltar.label, "Ver minhas candidaturas")
        XCTAssertTrue(app.navigationBars.buttons["Candidaturas"].exists)
        voltar.tap()
        XCTAssertTrue(elemento("tela-minhas-candidaturas", em: app).waitForExistence(timeout: 10))
        XCTAssertTrue(aba.isSelected)
        XCTAssertTrue(expirada.waitForExistence(timeout: 5))
    }

    // MARK: Acessibilidade

    func testCandidaturaPendenteNoMaiorTamanhoDeLetraTemRotuloEAlvoMinimo() {
        let app = abrir("candidatura-pendente", extras: ["-UIPreferredContentSizeCategoryName", Self.ax5])
        let largura = app.windows.firstMatch.frame.width

        let aba = app.tabBars.buttons["Candidaturas"]
        XCTAssertTrue(aba.waitForExistence(timeout: 15))
        aba.tap()
        let pendente = app.buttons["candidatura-\(candidaturaID)"]
        XCTAssertTrue(pendente.waitForExistence(timeout: 10))
        XCTAssertTrue(pendente.isHittable)
        XCTAssertTrue(pendente.label.contains("Aguardando a escolha do estabelecimento"), pendente.label)
        XCTAssertLessThanOrEqual(pendente.frame.maxX, largura, "o cartão da candidatura passou da largura da tela")
        XCTAssertAlvoMinimo(pendente.frame.height)

        pendente.tap()
        let retirar = app.buttons["retirar-candidatura"]
        XCTAssertTrue(retirar.waitForExistence(timeout: 10))
        XCTAssertTrue(retirar.isHittable, "no maior tamanho de letra a retirada fica presa ao rodapé, sempre ao alcance")
        XCTAssertEqual(retirar.label, "Retirar candidatura")
        XCTAssertAlvoMinimo(retirar.frame.height)
        XCTAssertLessThanOrEqual(retirar.frame.maxX, largura)
        XCTAssertTrue(elemento("candidatura-enviada", em: app).label.contains("Candidatura enviada"))

        // O alerta de confirmação cabe e responde no tamanho grande.
        retirar.tap()
        let pergunta = app.alerts["Retirar a candidatura?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        XCTAssertTrue(pergunta.buttons["Retirar"].isHittable)
        pergunta.buttons["Cancelar"].tap()
        XCTAssertTrue(retirar.waitForExistence(timeout: 5))

        // Retirada: o aviso aparece inteiro na rolagem, e o rodapé fica só com Candidatar-me, sem
        // tomar a tela da vaga.
        self.retirar(em: app, responder: "Retirar")
        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: 10))
        let aviso = elemento("candidatura-retirada", em: app)
        XCTAssertTrue(aviso.waitForExistence(timeout: 5))
        conferirAvisoNaRolagem(aviso, acimaDe: candidatar, em: app)
        XCTAssertTrue(aviso.label.contains("você pode se candidatar de novo"), aviso.label)
        XCTAssertTrue(candidatar.isHittable)
    }

    func testRetirarSemConexaoNoMaiorTamanhoDeLetraMostraOAvisoInteiroENaoEscondeAVaga() {
        let app = abrir("retirar-sem-rede", extras: ["-FRILA_PUSH", "vaga", "-FRILA_PUSH_ID", vagaID, "-UIPreferredContentSizeCategoryName", Self.ax5])
        let enviada = elemento("candidatura-enviada", em: app)
        XCTAssertTrue(enviada.waitForExistence(timeout: 15))

        retirar(em: app, responder: "Retirar")

        let falha = elemento("retirada-falha", em: app)
        XCTAssertTrue(falha.waitForExistence(timeout: 10))
        XCTAssertTrue(falha.label.contains("tente de novo quando a internet voltar"), falha.label)
        conferirAvisoNaRolagem(falha, acimaDe: enviada, em: app)
        XCTAssertTrue(app.buttons["retirar-candidatura"].isHittable, "a retirada continua ao alcance para tentar de novo")
    }

    /// No maior tamanho de letra o aviso fica na rolagem do detalhe, e não no rodapé: começa
    /// abaixo da barra de navegação, com o início à vista, e o rodapé deixa pelo menos metade da
    /// tela para a vaga.
    private func conferirAvisoNaRolagem(_ aviso: XCUIElement, acimaDe rodape: XCUIElement, em app: XCUIApplication) {
        let janela = app.windows.firstMatch.frame
        let barra = app.navigationBars.firstMatch.frame.maxY
        XCTAssertGreaterThanOrEqual(aviso.frame.minY, barra - 1, "o aviso começou escondido atrás da barra de navegação")
        XCTAssertLessThan(aviso.frame.minY, rodape.frame.minY, "o aviso ficou atrás do rodapé")
        XCTAssertLessThanOrEqual(aviso.frame.maxX, janela.width, "o aviso passou da largura da tela")
        XCTAssertGreaterThanOrEqual(rodape.frame.minY, janela.height / 2, "o rodapé tomou mais da metade da tela")
    }
}
