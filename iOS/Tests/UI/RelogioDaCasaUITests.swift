import XCTest

/// Na casa, o que depende da hora muda com a tela aberta, sem toque.
@MainActor
final class RelogioDaCasaUITests: XCTestCase {
    private let turnoID = "82000000-0000-0000-0000-000000000001"
    private let posicaoID = "82000000-0000-0000-0000-000000000002"
    private let vagaID = "40000000-0000-0000-0000-000000000001"

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ argumentos: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos + ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
        return app
    }

    /// Espera até `segundos` depois de `partida`.
    private func esperar(ate segundos: TimeInterval, de partida: Date) {
        let falta = partida.addingTimeInterval(segundos).timeIntervalSinceNow
        if falta > 0 { Thread.sleep(forTimeInterval: falta) }
    }

    /// A hora é 60 s depois de o app semear a vaga, o que acontece logo depois de `partida`: aos 50 s o botão tem de estar
    /// na tela, e aos 80 s não.
    private func conferirQueSaiNaHora(_ cancelar: XCUIElement, partida: Date) {
        esperar(ate: 50, de: partida)
        XCTAssertTrue(cancelar.exists, "pouco antes da hora o botão continua lá")

        XCTAssertTrue(cancelar.waitForNonExistence(timeout: max(1, partida.addingTimeInterval(80).timeIntervalSinceNow)),
                      "passada a hora o botão sai sozinho")
    }

    private func abrirDetalheDaVaga(_ argumentos: [String]) -> XCUIApplication {
        let app = abrir(argumentos)
        tocar(app.buttons["vaga-contratante-\(vagaID)"], timeout: 15)
        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    func testCancelarPosicaoSomeQuandoOTurnoTermina() {
        // A vaga de exemplo dura 4 h: começando há 4 h menos 60 s, termina daqui a 60 s.
        let partida = Date()
        let app = abrirDetalheDaVaga(["-FRILA_SCENARIO", "checkin-manual-pendente", "-FRILA_VAGA_COMECA_EM", "-14340"])
        let cancelar = app.buttons["cancelar-posicao-\(posicaoID)"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer), "antes do fim há o que cancelar")

        conferirQueSaiNaHora(cancelar, partida: partida)
    }

    func testCancelarVagaSomeQuandoAVagaComeca() {
        let partida = Date()
        let app = abrirDetalheDaVaga(["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_VAGA_COMECA_EM", "60"])
        let cancelar = app.buttons["cancelar-vaga-\(vagaID)"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer), "antes do início há o que cancelar")

        conferirQueSaiNaHora(cancelar, partida: partida)
    }

    func testHoraQuePassaComOAppAtrasValeNaVolta() {
        let partida = Date()
        let app = abrirDetalheDaVaga(["-FRILA_SCENARIO", "contratante", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_VAGA_COMECA_EM", "45"])
        let cancelar = app.buttons["cancelar-vaga-\(vagaID)"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: Espera.aparecer))

        XCUIDevice.shared.press(.home)
        esperar(ate: 60, de: partida)
        app.activate()

        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(cancelar.waitForNonExistence(timeout: 5), "de volta, a tela já vale pela hora de agora")
    }

    // MARK: Código da casa

    /// O servidor só abre a janela 20 s depois do primeiro pedido. Pela hora do aparelho ela abriu há mais de uma hora, longe
    /// da abertura: a pergunta sozinha é uma por minuto.
    private func abrirCodigoForaDaJanela() -> (XCUIApplication, XCUIElement) {
        let app = abrir(["-FRILA_SCENARIO", "checkin-por-codigo-casa", "-FRILA_CODIGO_ABRE_EM", "20"])
        tocar(app.buttons["acompanhar-turno-\(turnoID)"], timeout: 15)
        let fora = app.descendants(matching: .any)["codigo-da-casa-fora-da-janela"]
        XCTAssertTrue(fora.waitForExistence(timeout: Espera.aparecer), "o servidor ainda não abriu a janela")
        return (app, fora)
    }

    private func codigo(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["codigo-da-casa"]
    }

    func testCartaoDoCodigoSaiDeForaDaJanelaSozinho() {
        let (app, fora) = abrirCodigoForaDaJanela()

        XCTAssertTrue(codigo(app).waitForExistence(timeout: 90), "o código vem sozinho")
        XCTAssertFalse(fora.exists)
    }

    func testTentarDeNovoTrazOCodigoSemEsperarOMinuto() {
        let (app, _) = abrirCodigoForaDaJanela()
        Thread.sleep(forTimeInterval: 22)
        XCTAssertFalse(codigo(app).exists, "antes do minuto ninguém perguntou")

        tocar(app.buttons["tentar-codigo-da-casa"])

        XCTAssertTrue(codigo(app).waitForExistence(timeout: 5))
    }

    func testVoltarAoAppPerguntaNaHora() {
        let (app, _) = abrirCodigoForaDaJanela()

        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 22)
        app.activate()

        XCTAssertTrue(codigo(app).waitForExistence(timeout: 8), "de volta, o app pergunta sem esperar o minuto")
    }
}
