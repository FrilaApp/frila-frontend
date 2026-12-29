import XCTest

/// Casa sem CNPJ (contrato 0.2.131): antes da confirmação não há mapa nem rota para o centro da região.
@MainActor
final class EnderecoEscondidoUITests: XCTestCase {
    private static let ax5 = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]

    func testSemOEnderecoNaoHaMapaNemRotaEDepoisDaConfirmacaoTudoAparece() { conferir([], nome: "padrao") }

    func testSemOEnderecoEmAX5() { conferir(Self.ax5, nome: "ax5") }

    /// Quem teve o turno cancelado não vai ao local: nem atalho nem botão de mapa, com o endereço ou sem ele.
    func testCanceladoSemEnderecoNaoOfereceMapa() { conferirCancelado([], nome: "cancelado") }

    func testCanceladoSemEnderecoEmAX5NaoOfereceMapa() { conferirCancelado(Self.ax5, nome: "cancelado-ax5") }

    private func conferirCancelado(_ extras: [String], nome: String) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-cancelado", "-FRILA_CACHE_VAZIO_UI_TEST", "-FRILA_ENDERECO_ESCONDIDO"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        tocar(app.tabBars.buttons["Meus turnos"])
        tocar(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch)

        let endereco = app.descendants(matching: .any)["endereco-do-turno"].firstMatch
        XCTAssertTrue(endereco.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(endereco.label, "Endereço após a confirmação", "o texto do servidor, como veio")
        for id in ["atalho-mapas", "botao-abrir-no-mapa", "abrir-no-mapa"] {
            XCTAssertFalse(app.descendants(matching: .any)[id].exists, "sem rota no turno cancelado: \(id)")
        }
        trazer(endereco, em: app)
        fotografar(app, "\(nome)-texto-de-regiao")
    }

    private func conferir(_ extras: [String], nome: String) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_ENDERECO_ESCONDIDO"] + extras
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()

        let cartao = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        XCTAssertTrue(cartao.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(cartao.label.contains("do centro da região"), cartao.label)
        fotografar(app, "\(nome)-1-lista")
        tocar(cartao)

        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: Espera.aparecer))
        let distancia = texto(app, contendo: "do centro da região")
        XCTAssertTrue(distancia.waitForExistence(timeout: Espera.aparecer), "a distância diz até onde foi medida")
        XCTAssertTrue(texto(app, contendo: "Endereço após a confirmação").exists, "o texto do servidor, como veio")
        XCTAssertFalse(app.buttons["abrir-no-mapa"].exists, "sem rota para um lugar que não é o da vaga")
        XCTAssertFalse(app.descendants(matching: .any)["bloco-mapa-com-acao"].exists, "sem pino")
        trazer(distancia, em: app)
        fotografar(app, "\(nome)-2-detalhe")

        tocar(app.buttons["candidatar"])
        XCTAssertTrue(app.descendants(matching: .any)["resultado-confirmada"].waitForExistence(timeout: Espera.aparecer))
        fotografar(app, "\(nome)-3-confirmada")
        tocar(app.buttons["voltar-para-lista"])
        tocar(app.tabBars.buttons["Meus turnos"])
        tocar(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'meu-turno-'")).firstMatch)

        let endereco = app.descendants(matching: .any)["endereco-do-turno"].firstMatch
        XCTAssertTrue(endereco.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(endereco.label.contains("após a confirmação"), "confirmado, o endereço aparece: \(endereco.label)")
        let rota = app.buttons["botao-abrir-no-mapa"].firstMatch
        XCTAssertTrue(rota.waitForExistence(timeout: Espera.aparecer), "confirmado, a rota volta")
        trazer(rota, em: app)
        fotografar(app, "\(nome)-4-turno")
    }

    private func texto(_ app: XCUIApplication, contendo trecho: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", trecho)).firstMatch
    }

    /// Só para a foto: rola até o elemento ficar no meio da tela.
    private func trazer(_ elemento: XCUIElement, em app: XCUIApplication) {
        for _ in 0..<8 where elemento.frame.midY > app.frame.height * 0.6 {
            app.swipeUp(velocity: .slow)
        }
    }

    private func fotografar(_ app: XCUIApplication, _ nome: String) {
        let foto = XCTAttachment(screenshot: app.screenshot())
        foto.name = "endereco-\(nome)"
        foto.lifetime = .keepAlways
        add(foto)
    }
}
