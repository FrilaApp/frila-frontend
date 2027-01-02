import XCTest

/// O toque na notificação (#8) pelo caminho do sistema: a notificação aparece, a pessoa toca, e o
/// `AppDelegate` entrega o payload ao roteador único. O esquema Local não fala com o APNs, então
/// `-FRILA_PUSH_NOTIFICACAO_EM` agenda uma notificação local com o payload do push: daí em diante
/// o sistema e o app fazem o mesmo que fazem com o push de verdade.
///
/// Com a tela de uma vaga aberta, o toque no aviso de outra tem de trocar a tela inteira: dados, ações, folhas e escolhas.
/// O dublê anota para qual vaga foi cada pedido (`-FRILA_REGISTRO_DE_PEDIDOS`), e `-FRILA_OUTRA_VAGA` dá a ele uma
/// segunda vaga com turno e candidatos. A resposta que o teste precisa atrasada fica segurada até ele soltar
/// (`-FRILA_LIBERAR_COM`).
@MainActor
final class NotificacaoDePushUITests: XCTestCase {
    /// `vaga.json` do dublê.
    private let vagaID = "40000000-0000-0000-0000-000000000001"
    /// `turnos.json` do dublê / cenário de turno confirmado.
    private let turnoID = "23000000-0000-0000-0000-000000000001"
    private let vagaB = "b0000000-0000-0000-0000-0000000000b1"
    private let turnoB = "b0000000-0000-0000-0000-0000000000b2"
    private let turnoDaCasaA = "82000000-0000-0000-0000-000000000001"
    private let turnoEncerradoA = "22000000-0000-0000-0000-000000000001"
    private let funcaoDaVagaB = "Copeiro da outra vaga"
    /// Um por instância, e o XCTest cria uma por teste: é onde o app e o teste deixam recado um para o outro.
    private let prefixo = NSTemporaryDirectory() + "prova-\(UUID().uuidString)-"
    private var registro: String { prefixo + "pedidos.txt" }
    private var liberacao: String { prefixo + "liberar" }
    private var outroAparelho: String { prefixo + "outro-aparelho" }
    private let sistema = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() {
        continueAfterFailure = false
    }

    /// Abre o app com a permissão de verdade e a notificação agendada para dali a `segundos`.
    private func abrir(cenario: String = "success", push tipo: String = "vaga", id: String? = nil, notificacaoEm segundos: Int) -> XCUIApplication {
        let idUsado = id ?? (tipo == "vaga" ? vagaID : turnoID)
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", cenario, "-FRILA_PERMISSAO_PUSH", "sistema",
            "-FRILA_PUSH", tipo, "-FRILA_PUSH_ID", idUsado, "-FRILA_PUSH_NOTIFICACAO_EM", "\(segundos)",
        ]
        app.launch()
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 15))
        permitirNotificacoes(app)
        XCTAssertTrue(app.descendants(matching: .any)["push-simulado-agendado"].waitForExistence(timeout: 10), "a notificação deve ser agendada no sistema")
        return app
    }

    /// No simulador novo o sistema ainda não perguntou: a pessoa passa pela explicação e aceita o
    /// pedido. Depois disso a permissão fica concedida, e o aviso não aparece mais.
    private func permitirNotificacoes(_ app: XCUIApplication, esperaDoAviso: TimeInterval = 1, naListaDeVagas: Bool = true) {
        let explicar = app.buttons["explicar-notificacoes"]
        guard explicar.waitForExistence(timeout: esperaDoAviso) else { return }
        explicar.tap()
        XCTAssertTrue(app.buttons["ativar-notificacoes"].waitForExistence(timeout: 5), "o botão ativar notificações deve aparecer")
        app.buttons["ativar-notificacoes"].tap()
        let permitir = sistema.buttons.matching(NSPredicate(format: "label IN %@", ["Permitir", "Allow"])).firstMatch
        XCTAssertTrue(permitir.waitForExistence(timeout: 10), "o pedido do sistema vem depois da explicação")
        permitir.tap()
        guard naListaDeVagas else { return }
        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10), "a barra de navegação deve reaparecer após a permissão")
    }

    private func tocarNaNotificacao(tipo: String = "vaga", espera: TimeInterval = 15) {
        let notificacao = sistema.staticTexts["Aviso simulado: \(tipo)"].firstMatch
        if !notificacao.waitForExistence(timeout: espera) {
            // Se o banner expirou para a central de notificações, arrasta da borda superior para baixo
            abrirCentralDeNotificacoes()
        }
        XCTAssertTrue(notificacao.waitForExistence(timeout: 15), "a notificação de \(tipo) aparece")
        notificacao.tap()
    }

    private func abrirCentralDeNotificacoes() {
        // Arrasta da borda superior esquerda para baixo para abrir a Central de Notificações, evitando o Spotlight no Springboard
        let topo = sistema.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.001))
        let meio = sistema.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.7))
        topo.press(forDuration: 0.1, thenDragTo: meio)
    }

    private func conferirDetalheDaVaga(_ app: XCUIApplication) {
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: Espera.aparecer), "o detalhe da vaga deve abrir após o toque na notificação")
        XCTAssertTrue(app.buttons["candidatar"].waitForExistence(timeout: 10), "o botão candidatar deve estar presente")
        XCTAssertFalse(app.descendants(matching: .any)["resultado-confirmada"].exists, "o toque abre o detalhe, nunca aceita sozinho")
    }

    func testToqueComOAppAbertoAbreODestino() {
        let app = abrir(notificacaoEm: 6)

        tocarNaNotificacao()
        conferirDetalheDaVaga(app)
    }

    func testToqueComOAppAbertoEmNotificacaoDeTurnoAbreMeuTurno() {
        let app = abrir(cenario: "turno-confirmado-perto", push: "confirmacao", id: turnoID, notificacaoEm: 6)

        tocarNaNotificacao(tipo: "confirmacao")
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: Espera.aparecer), "o toque na notificação de turno abre Meu turno")
        let estadoTurno = app.descendants(matching: .any)["estado-do-turno"]
        XCTAssertTrue(estadoTurno.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Turno confirmado"].exists)
        XCTAssertTrue(app.buttons["botao-ajuda-turno"].waitForExistence(timeout: 5))
    }

    func testToqueComOAppEmSegundoPlanoAbreODestino() {
        let app = abrir(notificacaoEm: 14)

        XCUIDevice.shared.press(.home)
        tocarNaNotificacao()
        // O toque tira o app do segundo plano, mas ele ainda está voltando à frente quando o teste começa a procurar o
        // detalhe (na CI do #981 falhou 2 de 2, com o toque feito): espera com prazo, como na variante com o app fechado.
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "o app deve voltar à frente em resposta ao toque")
        conferirDetalheDaVaga(app)
    }

    func testToqueComOAppFechadoAbreODestino() {
        let app = abrir(notificacaoEm: 10)

        // Aguarda a confirmação de que a notificação foi agendada no sistema antes de fechar o app.
        XCTAssertTrue(app.descendants(matching: .any)["push-simulado-agendado"].waitForExistence(timeout: 10), "a notificação deve ser agendada antes de fechar o app")
        app.terminate()
        XCTAssertTrue(sistema.wait(for: .runningForeground, timeout: 10), "o Springboard deve estar ativo após fechar o app")
        tocarNaNotificacao()
        // O sistema abre o app sem argumento nenhum: quem leva ao destino é o toque.
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "o app deve abrir em resposta ao toque")
        conferirDetalheDaVaga(app)
    }

    // MARK: - Com a tela de uma vaga da casa aberta

    func testCandidatosDaVagaDoAvisoRecebemAEscolha() {
        let app = abrirComAvisoAgendado("selecao-com-candidatos", tipo: "vaga_vazia", id: vagaB)
        abrirVagaPelaLista(app, vagaID)
        XCTAssertTrue(app.descendants(matching: .any)["candidatos-da-vaga"].waitForExistence(timeout: 10))

        tocarNaNotificacao(tipo: "vaga_vazia")
        esperar(aVagaDoAviso(app))

        let escolher = primeiroBotao(app, "escolher-candidato-")
        XCTAssertTrue(escolher.waitForExistence(timeout: 10))
        let leituras = pedidos("candidatosDaVaga").count
        tocarNoVisivel(escolher, em: app)
        tocar(app.buttons["confirmar-escolha-botao"])
        XCTAssertEqual(esperarPedidoNovo("escolherCandidato", depoisDe: 0), vagaB, "a escolha tem de ir para a vaga do aviso")
        XCTAssertEqual(pedidos("candidatosDaVaga").prefix(leituras).filter { $0 == vagaB }.count, 1,
                       "os candidatos da vaga do aviso são lidos uma vez")
    }

    func testFolhaDeCancelarAVagaNaoAtravessaParaAVagaDoAviso() {
        let app = abrirComAvisoAgendado("painel-contratante", tipo: "vaga_vazia", id: vagaB)
        abrirVagaPelaLista(app, vagaID)
        abrirFolha(app, botao: "cancelar-vaga-", folha: "folha-de-cancelamento")

        tocarNaNotificacao(tipo: "vaga_vazia")
        esperarSair(app.descendants(matching: .any)["folha-de-cancelamento"])
        esperar(aVagaDoAviso(app))

        cancelar(app, botao: "cancelar-vaga-", motivo: "movimentoMenor")
        XCTAssertEqual(esperarPedidoNovo("cancelarVaga", depoisDe: 0), vagaB, "o cancelamento tem de ser da vaga do aviso")
    }

    func testFolhaDeCancelarAPosicaoNaoAtravessaParaOTurnoDoAviso() {
        let app = abrirComAvisoAgendado("atraso-no-turno", tipo: "atraso_15min", id: turnoB)
        abrirTurnoPelaPendencia(app, turnoDaCasaA)
        abrirFolha(app, botao: "cancelar-posicao-", folha: "folha-de-cancelamento")

        tocarNaNotificacao(tipo: "atraso_15min")
        esperarSair(app.descendants(matching: .any)["folha-de-cancelamento"])
        esperar(aFuncaoDaVagaDoAviso(app))

        cancelar(app, botao: "cancelar-posicao-", motivo: "movimentoMenor")
        XCTAssertEqual(esperarPedidoNovo("cancelarPosicao", depoisDe: 0), turnoB, "o cancelamento tem de ser do turno do aviso")
    }

    func testFolhaDeAjudaDaCasaNaoAtravessaParaOTurnoDoAviso() {
        let app = abrirComAvisoAgendado("atraso-no-turno", tipo: "atraso_15min", id: turnoB)
        abrirTurnoPelaPendencia(app, turnoDaCasaA)
        abrirFolha(app, botao: "botao-ajuda-turno", folha: "folha-suporte-turno")

        tocarNaNotificacao(tipo: "atraso_15min")
        esperarSair(app.descendants(matching: .any)["folha-suporte-turno"])
        esperar(aFuncaoDaVagaDoAviso(app))

        pedirAjuda(app)
        XCTAssertEqual(esperarPedidoNovo("abrirSuporte", depoisDe: 0), turnoB, "a ajuda tem de ser do turno do aviso")
    }

    func testPerguntaDeReabrirNaoAtravessaParaOTurnoDoAviso() {
        let app = abrirComAvisoAgendado("atraso-no-turno", tipo: "atraso_15min", id: turnoB)
        abrirTurnoPelaPendencia(app, turnoDaCasaA)
        tocarNoVisivel(primeiroBotao(app, "reabrir-vaga-"), em: app)
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5), "a pergunta de reabrir aparece")

        tocarNaNotificacao(tipo: "atraso_15min")
        esperarSair(app.alerts.firstMatch)
        esperar(aFuncaoDaVagaDoAviso(app))

        if !app.alerts.firstMatch.exists { tocarNoVisivel(primeiroBotao(app, "reabrir-vaga-"), em: app) }
        tocar(app.alerts.buttons["Reabrir vaga"])
        XCTAssertEqual(esperarPedidoNovo("reabrirPorAtraso", depoisDe: 0), turnoB, "reabrir tem de ser o turno do aviso")
    }

    func testFalhaQueChegaDepoisNaoApareceNoTurnoDoAviso() {
        let app = abrirComAvisoAgendado("checkin-manual-pendente", tipo: "checkin", id: turnoB,
                                        outros: ["-FRILA_PEDIDO_RETIDO", "confirmarCheckinManual",
                                                 "-FRILA_PEDIDO_RECUSADO", "confirmarCheckinManual"])
        abrirTurnoPelaPendencia(app, turnoDaCasaA)
        tocar(primeiroBotao(app, "confirmar-presenca-"))
        XCTAssertEqual(esperarPedidoNovo("confirmarCheckinManual", depoisDe: 0), turnoDaCasaA)

        tocarNaNotificacao(tipo: "checkin")
        XCTAssertTrue(aFuncaoDaVagaDoAviso(app).waitForExistence(timeout: 10), "a tela é a do turno do aviso")

        XCTAssertTrue(FileManager.default.createFile(atPath: liberacao, contents: nil))
        XCTAssertNotNil(esperarPedidoNovo("confirmarCheckinManual-respondido", depoisDe: 0))
        // Uma ida e volta pela tela do aviso: quando a folha fecha, o app já tratou a resposta anterior.
        abrirFolha(app, botao: "botao-ajuda-turno", folha: "folha-suporte-turno")
        tocar(app.buttons["botao-fechar-suporte"])
        XCTAssertTrue(app.descendants(matching: .any)["folha-suporte-turno"].waitForNonExistence(timeout: 10))

        XCTAssertFalse(app.descendants(matching: .any)["falha-do-acompanhamento"].exists, "a falha é do turno anterior")
        XCTAssertTrue(primeiroBotao(app, "confirmar-presenca-").exists)
    }

    /// O que não pode se perder: o aviso da mesma vaga, e a volta do segundo plano, não refazem a tela.
    func testAvisoDaMesmaVagaNaoFechaAFolhaNemPerdeARolagem() {
        let app = abrirComAvisoAgendado("painel-contratante", tipo: "vaga_vazia", id: vagaID)
        abrirVagaPelaLista(app, vagaID)
        abrirFolha(app, botao: "cancelar-vaga-", folha: "folha-de-cancelamento")
        let motivo = app.buttons["motivo-movimentoMenor"]
        tocarNoVisivel(motivo, em: app)
        XCTAssertTrue(motivo.isSelected)

        let leituras = pedidos("painelEstabelecimento").count
        tocarNaNotificacao(tipo: "vaga_vazia")
        // O aviso manda reler o painel: é o sinal de que o app o recebeu.
        XCTAssertNotNil(esperarPedidoNovo("painelEstabelecimento", depoisDe: leituras))
        let folha = app.descendants(matching: .any)["folha-de-cancelamento"]
        XCTAssertFalse(folha.waitForNonExistence(timeout: 3), "o aviso da mesma vaga mantém a folha")
        XCTAssertTrue(motivo.isSelected, "e o motivo escolhido")

        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15))
        XCTAssertFalse(folha.waitForNonExistence(timeout: 3), "a volta do segundo plano mantém a folha")
        XCTAssertTrue(motivo.isSelected)

        tocar(app.buttons["fechar-cancelamento"])
        XCTAssertTrue(primeiroBotao(app, "cancelar-vaga-").waitForExistence(timeout: 5))
        XCTAssertTrue(primeiroBotao(app, "cancelar-vaga-").isHittable, "a tela continua rolada onde estava")
    }

    // MARK: - Com a tela de outra vaga aberta: quem trabalha

    func testDetalheDaVagaDoAvisoRecebeACandidatura() {
        let app = abrirVindoDeUmAviso("success", tipo: "vaga", de: vagaID, para: vagaB)
        XCTAssertTrue(app.buttons["candidatar"].waitForExistence(timeout: 10))

        tocarNaNotificacao(espera: 30)
        esperar(aFuncaoDaVagaDoAviso(app))

        let leituras = pedidos("detalheDaVaga")
        tocarNoVisivel(app.buttons["candidatar"], em: app)
        XCTAssertEqual(esperarPedidoNovo("candidatar", depoisDe: 0), vagaB, "a candidatura tem de ser na vaga do aviso")
        XCTAssertEqual(leituras.filter { $0 == vagaB }.count, 1, "o detalhe da vaga do aviso é lido uma vez")
    }

    func testFolhaDeCancelarDoProfissionalNaoAtravessaParaOTurnoDoAviso() {
        let app = abrirVindoDeUmAviso("turno-confirmado-longe", tipo: "lembrete_3h", de: turnoID, para: turnoB)
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        abrirFolha(app, botao: "cancelar-turno", folha: "folha-de-cancelamento")

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        esperarSair(app.descendants(matching: .any)["folha-de-cancelamento"])
        esperar(aFuncaoDaVagaDoAviso(app))

        cancelar(app, botao: "cancelar-turno", motivo: "imprevistoPessoal")
        XCTAssertEqual(esperarPedidoNovo("cancelarPosicao", depoisDe: 0), turnoB, "o cancelamento tem de ser do turno do aviso")
        XCTAssertTrue(aFuncaoDaVagaDoAviso(app).exists, "a tela é a do turno do aviso")
    }

    func testFolhaDeAjudaDoProfissionalNaoAtravessaParaOTurnoDoAviso() {
        let app = abrirVindoDeUmAviso("turno-confirmado-longe", tipo: "lembrete_3h", de: turnoID, para: turnoB)
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        abrirFolha(app, botao: "botao-ajuda-turno", folha: "folha-suporte-turno")

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        esperarSair(app.descendants(matching: .any)["folha-suporte-turno"])
        esperar(aFuncaoDaVagaDoAviso(app))

        pedirAjuda(app)
        XCTAssertEqual(esperarPedidoNovo("abrirSuporte", depoisDe: 0), turnoB, "a ajuda tem de ser do turno do aviso")
    }

    func testRespostaAtrasadaDoTurnoAnteriorNaoEscreveNoTurnoDoAviso() {
        let app = abrirVindoDeUmAviso("turno-confirmado-longe", tipo: "lembrete_3h", de: turnoID, para: turnoB,
                                      outros: ["-FRILA_PEDIDO_RETIDO", "cancelarPosicao"])
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        abrirFolha(app, botao: "cancelar-turno", folha: "folha-de-cancelamento")
        cancelar(app, botao: "cancelar-turno", motivo: "imprevistoPessoal")
        XCTAssertEqual(esperarPedidoNovo("cancelarPosicao", depoisDe: 0), turnoID, "o pedido do turno anterior saiu")

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        conferirATelaDaOutraVaga(app)
        soltar("cancelarPosicao")
        idaEVoltaPelaAjuda(app)

        XCTAssertFalse(app.descendants(matching: .any)["desfecho-do-cancelamento"].exists, "o desfecho é do turno anterior")
        XCTAssertFalse(app.descendants(matching: .any)["desfecho-do-cancelamento-no-turno"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["folha-de-cancelamento"].exists)
        XCTAssertTrue(primeiroBotao(app, "cancelar-turno").exists, "o turno do aviso segue podendo ser cancelado")
    }

    // MARK: - Com a tela de outra vaga aberta: a chegada em curso

    /// O turno de exemplo começando em 30 minutos, com o check-in aberto e a leitura do GPS esperando o teste soltar.
    private func argumentosDaChegada(_ localizacao: String) -> [String] {
        ["-FRILA_VAGA_COMECA_EM", "1800", "-FRILA_LOCALIZACAO", localizacao, "-FRILA_LOCALIZACAO_RETIDA",
         "-FRILA_OUTRO_APARELHO", outroAparelho]
    }

    private func abrirComAChegadaEmCurso() -> XCUIApplication {
        let app = abrirVindoDeUmAviso("turno-confirmado-longe", tipo: "lembrete_3h", de: turnoID, para: turnoB,
                                      outros: argumentosDaChegada("sem-sinal"))
        pedirChegada(app)
        XCTAssertNotNil(esperarPedidoNovo("lerLocalizacao", depoisDe: 0), "a leitura começou")
        return app
    }

    func testFalhaDaChegadaApareceAoVoltarAoTurnoDepoisDoAvisoDeOutro() {
        let app = abrirComAChegadaEmCurso()

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        conferirATelaDaOutraVaga(app)
        soltar("lerLocalizacao")
        idaEVoltaPelaAjuda(app)
        XCTAssertFalse(app.descendants(matching: .any)["sem-gps"].exists, "a falha é do turno anterior")

        abrirPorMeusTurnos(app, turnoID)
        XCTAssertTrue(app.descendants(matching: .any)["sem-gps"].waitForExistence(timeout: 10),
                      "a falha da chegada aparece ao voltar ao turno")
        tocarNoVisivel(app.buttons["registro-manual"], em: app)

        XCTAssertTrue(app.descendants(matching: .any)["checkin-situacao"].waitForExistence(timeout: 10))
        XCTAssertEqual(pedidos("fazerCheckin"), [turnoID], "um registro no turno anterior e nenhum no do aviso")
    }

    func testChegadaFeitaEmOutroAparelhoTiraAFalhaGuardada() {
        let app = abrirComAChegadaEmCurso()
        XCTAssertTrue(FileManager.default.createFile(atPath: outroAparelho, contents: nil))

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        conferirATelaDaOutraVaga(app)
        soltar("lerLocalizacao")
        idaEVoltaPelaAjuda(app)

        abrirPorMeusTurnos(app, turnoID)
        XCTAssertTrue(app.descendants(matching: .any)["checkin-situacao"].waitForExistence(timeout: 10),
                      "a chegada feita no outro aparelho aparece")
        XCTAssertFalse(app.descendants(matching: .any)["sem-gps"].exists, "a falha ficou para trás")
        XCTAssertFalse(app.buttons["fazer-checkin"].exists, "não há outro registro a oferecer")
        XCTAssertTrue(pedidos("fazerCheckin").isEmpty)
    }

    func testDuasTelasDoMesmoTurnoMandamUmRegistroSo() {
        let app = abrirComAvisoAgendado("turno-confirmado-longe", tipo: "lembrete_3h", id: turnoID, em: 30,
                                        outros: argumentosDaChegada("perto"))
        abrirPorMeusTurnos(app, turnoID)
        pedirChegada(app)
        XCTAssertNotNil(esperarPedidoNovo("lerLocalizacao", depoisDe: 0), "a leitura começou")

        // O aviso do mesmo turno abre outra tela dele, na aba de vagas, com a primeira ainda viva em Meus turnos.
        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        let abaDoAviso = app.tabBars.buttons["Vagas no DF"]
        esperarAte(abaDoAviso, "isSelected == true")
        XCTAssertTrue(abaDoAviso.isSelected, "a tela do aviso é a da aba de vagas")
        XCTAssertTrue(app.descendants(matching: .any)["presenca-em-andamento"].waitForExistence(timeout: 10),
                      "a outra tela do turno mostra o registro em andamento")
        XCTAssertFalse(app.buttons["fazer-checkin"].exists)
        soltar("lerLocalizacao")

        XCTAssertTrue(app.descendants(matching: .any)["checkin-situacao"].waitForExistence(timeout: 10))
        XCTAssertEqual(pedidos("fazerCheckin"), [turnoID], "um pedido só")
    }

    // MARK: - Com a tela de outra vaga aberta: a avaliação

    func testAvaliacaoDoAvisoRecebeOVoto() {
        let app = abrirVindoDeUmAviso("turno-encerrado-verificado", tipo: "avaliacao_disponivel", de: turnoEncerradoA, para: turnoB)
        XCTAssertTrue(app.descendants(matching: .any)["tela-avaliacao"].waitForExistence(timeout: 10))
        tocarNoVisivel(app.buttons["Sim"], em: app)
        let enviar = app.buttons["botao-enviar-avaliacao"]
        XCTAssertTrue(enviar.isEnabled)

        tocarNaNotificacao(tipo: "avaliacao_disponivel", espera: 30)
        esperarAte(enviar, "isEnabled == false")

        XCTAssertFalse(enviar.isEnabled, "a escolha da avaliação anterior não vale nesta")
        tocarNoVisivel(app.buttons["Sim"], em: app)
        tocar(enviar)
        XCTAssertEqual(esperarPedidoNovo("avaliar", depoisDe: 0), turnoB, "o voto tem de ser do turno do aviso")
    }

    func testAvaliacaoAbertaPorDentroDoTurnoNaoFicaSobreOTurnoDoAviso() {
        let app = abrirVindoDeUmAviso("turno-encerrado-verificado", tipo: "lembrete_3h", de: turnoEncerradoA, para: turnoB)
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        tocarNoVisivel(app.buttons["botao-abrir-avaliacao"], em: app)
        XCTAssertTrue(app.descendants(matching: .any)["tela-avaliacao"].waitForExistence(timeout: 10))

        tocarNaNotificacao(tipo: "lembrete_3h", espera: 30)
        esperarSair(app.descendants(matching: .any)["tela-avaliacao"])

        XCTAssertFalse(app.descendants(matching: .any)["tela-avaliacao"].exists, "a avaliação era do turno anterior")
        conferirATelaDaOutraVaga(app)
    }

    func testAvisoDaMesmaAvaliacaoMantemAEscolha() {
        let app = abrirVindoDeUmAviso("turno-encerrado-verificado", tipo: "avaliacao_disponivel", de: turnoEncerradoA,
                                      para: turnoEncerradoA)
        XCTAssertTrue(app.descendants(matching: .any)["tela-avaliacao"].waitForExistence(timeout: 10))
        tocarNoVisivel(app.buttons["Sim"], em: app)
        let enviar = app.buttons["botao-enviar-avaliacao"]

        tocarNaNotificacao(tipo: "avaliacao_disponivel", espera: 30)
        XCTAssertTrue(sistema.staticTexts["Aviso simulado: avaliacao_disponivel"].waitForNonExistence(timeout: 10))

        XCTAssertFalse(enviar.waitForNonExistence(timeout: 3), "o aviso da mesma avaliação mantém a tela")
        XCTAssertTrue(enviar.isEnabled, "e a escolha")
    }

    // MARK: - Abrir o app

    private func argumentos(_ cenario: String, _ outros: [String]) -> [String] {
        ["-FRILA_SCENARIO", cenario, "-FRILA_OUTRA_VAGA", "-FRILA_PERMISSAO_PUSH", "sistema",
         "-FRILA_REGISTRO_DE_PEDIDOS", registro, "-FRILA_LIBERAR_COM", liberacao] + outros
    }

    /// Abre o app com a notificação do aviso agendada; o app fica aberto até ela ser tocada.
    private func abrirComAvisoAgendado(_ cenario: String, tipo: String, id: String, em segundos: Int = 20,
                                       outros: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos(cenario, ["-FRILA_PUSH", tipo, "-FRILA_PUSH_ID", id,
                                                   "-FRILA_PUSH_NOTIFICACAO_EM", "\(segundos)"] + outros)
        app.launch()
        permitirNotificacoes(app, esperaDoAviso: 3, naListaDeVagas: false)
        XCTAssertTrue(app.descendants(matching: .any)["push-simulado-agendado"].waitForExistence(timeout: 15),
                      "a notificação deve ser agendada no sistema")
        return app
    }

    /// A tela de `de` também vem de um aviso: agenda a notificação de `para`, fecha o app e o reabre como quem tocou no
    /// aviso de `de`. A notificação agendada chega depois, com o app aberto.
    private func abrirVindoDeUmAviso(_ cenario: String, tipo: String, de: String, para: String,
                                     outros: [String] = []) -> XCUIApplication {
        let agendando = abrirComAvisoAgendado(cenario, tipo: tipo, id: para, em: 25)
        agendando.terminate()
        let app = XCUIApplication()
        app.launchArguments = argumentos(cenario, ["-FRILA_PUSH", tipo, "-FRILA_PUSH_ID", de] + outros)
        app.launch()
        return app
    }

    // MARK: - Na tela

    private func conferirATelaDaOutraVaga(_ app: XCUIApplication) {
        XCTAssertTrue(aFuncaoDaVagaDoAviso(app).waitForExistence(timeout: 10), "a tela é a do turno do aviso")
    }

    private func abrirPorMeusTurnos(_ app: XCUIApplication, _ id: String) {
        tocar(app.tabBars.buttons["Meus turnos"])
        tocar(app.buttons["meu-turno-\(id.uppercased())"])
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
    }

    /// Toca em "Fazer check-in" e passa pela explicação que antecede o pedido de permissão.
    private func pedirChegada(_ app: XCUIApplication) {
        XCTAssertTrue(app.descendants(matching: .any)["tela-meu-turno"].waitForExistence(timeout: 10))
        tocarNoVisivel(app.buttons["fazer-checkin"], em: app)
        XCTAssertTrue(app.descendants(matching: .any)["explicacao-localizacao"].waitForExistence(timeout: 5))
        tocarNoVisivel(app.buttons["permitir-localizacao"], em: app)
    }

    /// Uma ida e volta pela tela aberta: quando a folha fecha, o app já tratou a resposta solta antes.
    private func idaEVoltaPelaAjuda(_ app: XCUIApplication) {
        abrirFolha(app, botao: "botao-ajuda-turno", folha: "folha-suporte-turno")
        tocar(app.buttons["botao-fechar-suporte"])
        XCTAssertTrue(app.descendants(matching: .any)["folha-suporte-turno"].waitForNonExistence(timeout: 10))
    }

    private func esperarAte(_ elemento: XCUIElement, _ condicao: String) {
        let expectativa = XCTNSPredicateExpectation(predicate: NSPredicate(format: condicao), object: elemento)
        // Espera sem reprovar: quem reprova é a conferência que vem depois.
        _ = XCTWaiter.wait(for: [expectativa], timeout: 10)
    }

    /// Só a tela da outra vaga tem este identificador.
    private func aVagaDoAviso(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["funcao-vaga-detalhe-\(vagaB.uppercased())"]
    }

    /// Só a tela do turno da outra vaga mostra a função dela.
    private func aFuncaoDaVagaDoAviso(_ app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", funcaoDaVagaB)).firstMatch
    }

    /// Espera sem reprovar: quem diz para onde a ação vai é a conferência do pedido, mais adiante.
    private func esperar(_ elemento: XCUIElement) {
        _ = elemento.waitForExistence(timeout: 10)
    }

    private func esperarSair(_ elemento: XCUIElement) {
        _ = elemento.waitForNonExistence(timeout: 10)
    }

    private func primeiroBotao(_ app: XCUIApplication, _ prefixo: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", prefixo)).firstMatch
    }

    private func abrirVagaPelaLista(_ app: XCUIApplication, _ id: String) {
        let vaga = app.descendants(matching: .any)["vaga-contratante-\(id.uppercased())"].firstMatch
        XCTAssertTrue(vaga.waitForExistence(timeout: 15), "a vaga aparece em Minhas vagas")
        tocarNoVisivel(vaga, em: app)
        XCTAssertTrue(app.descendants(matching: .any)["funcao-vaga-detalhe-\(id.uppercased())"].waitForExistence(timeout: 10))
    }

    private func abrirTurnoPelaPendencia(_ app: XCUIApplication, _ id: String) {
        let turno = app.buttons["acompanhar-turno-\(id.uppercased())"]
        XCTAssertTrue(turno.waitForExistence(timeout: 15), "o turno aparece no topo de Minhas vagas")
        tocarNoVisivel(turno, em: app)
        XCTAssertTrue(app.descendants(matching: .any)["turno-do-contratante"].waitForExistence(timeout: 10))
    }

    private func abrirFolha(_ app: XCUIApplication, botao: String, folha: String) {
        let alvo = primeiroBotao(app, botao)
        XCTAssertTrue(alvo.waitForExistence(timeout: 10), "o botão \(botao) aparece")
        tocarNoVisivel(alvo, em: app)
        XCTAssertTrue(app.descendants(matching: .any)[folha].waitForExistence(timeout: 10), "a folha abre")
    }

    /// Confirma o cancelamento na folha que estiver aberta; sem folha, abre a da tela que ficou.
    private func cancelar(_ app: XCUIApplication, botao: String, motivo: String) {
        if !app.descendants(matching: .any)["folha-de-cancelamento"].exists {
            abrirFolha(app, botao: botao, folha: "folha-de-cancelamento")
        }
        tocarNoVisivel(app.buttons["motivo-\(motivo)"], em: app)
        tocarNoVisivel(app.buttons["confirmar-cancelamento"], em: app)
    }

    private func pedirAjuda(_ app: XCUIApplication) {
        if !app.descendants(matching: .any)["folha-suporte-turno"].exists {
            abrirFolha(app, botao: "botao-ajuda-turno", folha: "folha-suporte-turno")
        }
        tocarNoVisivel(app.descendants(matching: .any)["opcao-motivo-atraso_imprevisto"].firstMatch, em: app)
        let relato = app.descendants(matching: .any)["campo-relato-suporte"].firstMatch
        tocarNoVisivel(relato, em: app)
        relato.typeText("Prova do aviso")
        fecharTecladoPeloOk(app)
        tocarNoVisivel(app.buttons["botao-enviar-email-suporte"], em: app)
    }

    // MARK: - O que o dublê recebeu

    /// Solta a resposta segurada e espera o dublê devolvê-la.
    private func soltar(_ pedido: String) {
        XCTAssertTrue(FileManager.default.createFile(atPath: liberacao, contents: nil))
        XCTAssertNotNil(esperarPedidoNovo("\(pedido)-respondido", depoisDe: 0))
    }

    private func pedidos(_ nome: String) -> [String] {
        let texto = (try? String(contentsOfFile: registro, encoding: .utf8)) ?? ""
        return texto.split(separator: "\n").compactMap { linha in
            let partes = linha.split(separator: " ")
            return partes.count == 2 && partes[0] == nome ? String(partes[1]) : nil
        }
    }

    /// Espera o pedido seguinte aos que já havia e devolve o id dele.
    private func esperarPedidoNovo(_ nome: String, depoisDe antes: Int, timeout: TimeInterval = 15) -> String? {
        let limite = Date().addingTimeInterval(timeout)
        while Date() < limite {
            let todos = pedidos(nome)
            if todos.count > antes { return todos[antes] }
            Thread.sleep(forTimeInterval: 0.2)
        }
        XCTFail("o pedido \(nome) não chegou ao dublê")
        return nil
    }
}
