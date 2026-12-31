import XCTest

/// Histórico e exportação de turnos (#23) contra o dublê do esquema Local.
@MainActor
final class HistoricoDeTurnosUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testProfissionalExportaCSVDesteMesEAbreCompartilhamento() {
        let app = abrir(cenario: "success", item: "perfil-historico-turnos")
        XCTAssertTrue(app.buttons["historico-este-mes"].isSelected, "Este mês é o período inicial")
        XCTAssertTrue(app.staticTexts["historico-resumo-periodo"].exists, "O período escolhido aparece por extenso")
        anexar(app, "historico-profissional")

        app.buttons["historico-exportar"].tap()

        XCTAssertTrue(folhaDeCompartilharApareceu(app), "O CSV vai para a folha de compartilhar")
        anexar(app, "historico-profissional-compartilhar")
    }

    func testContratanteExportaPDFDoMesPassadoEAbreCompartilhamento() {
        let app = abrir(cenario: "contratante", item: "estabelecimento-historico-turnos")
        let mesPassado = app.buttons["historico-mes-passado"]
        tocar(mesPassado)
        // O formato é um grupo (`historico-formato`) de duas linhas com visto, no lugar do controle segmentado.
        XCTAssertTrue(app.descendants(matching: .any)["historico-formato"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["historico-formato-csv"].isSelected, "CSV é o formato inicial")
        // Em tela pequena a linha do PDF nasce sob o "Exportar".
        tocarNoVisivel(app.buttons["historico-formato-pdf"], em: app, acimaDe: app.buttons["historico-exportar"],
                       respiroDoRodape: 16, inteiro: true)
        esperarSelecionado(app.buttons["historico-formato-pdf"], true)
        XCTAssertFalse(app.buttons["historico-formato-csv"].isSelected, "a escolha é única")
        esperarSelecionado(mesPassado, true)
        XCTAssertTrue(mesPassado.isSelected)
        anexar(app, "historico-contratante")

        tocar(app.buttons["historico-exportar"])

        XCTAssertTrue(folhaDeCompartilharApareceu(app), "O PDF do estabelecimento vai para a folha de compartilhar")
        anexar(app, "historico-contratante-compartilhar")
    }

    func testPeriodoSemTurnosAvisaENaoAbreCompartilhamento() {
        let app = abrir(cenario: "exportar-turnos-sem-turnos", item: "perfil-historico-turnos")

        app.buttons["historico-exportar"].tap()

        let aviso = app.descendants(matching: .any)["historico-sem-turnos"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "O 204 mostra que o período não tem turnos")
        XCTAssertTrue(aviso.label.contains("Nenhum turno nesse período"))
        verificarAVista(aviso, app)
        XCTAssertFalse(app.otherElements["ActivityListView"].exists, "Sem turnos, nada vai para o compartilhar")
        XCTAssertFalse(app.navigationBars["UIActivityContentView"].exists)
        anexar(app, "historico-sem-turnos")

        // O aviso fala do pedido anterior: mudar o período o tira da tela.
        app.buttons["historico-mes-passado"].tap()
        XCTAssertFalse(aviso.exists)
    }

    func testErroDeRedeMostraMensagemETentarNovamente() {
        let app = abrir(cenario: "exportar-sem-rede", item: "perfil-historico-turnos")

        app.buttons["historico-exportar"].tap()

        let erro = app.descendants(matching: .any)["historico-erro"]
        XCTAssertTrue(erro.waitForExistence(timeout: 5), "Sem rede, a tela explica o erro")
        XCTAssertTrue(app.buttons["historico-tentar-novamente"].exists, "E oferece tentar de novo")
        verificarAVista(app.buttons["historico-tentar-novamente"], app)
        anexar(app, "historico-erro-de-rede")
    }

    func testIntervaloMaximoExcedidoExplicaLimiteSemOferecerReenvio() {
        let app = abrir(cenario: "exportar-intervalo-maximo-excedido", item: "perfil-historico-turnos")
        app.buttons["historico-exportar"].tap()
        let erro = app.descendants(matching: .any)["historico-erro"]
        XCTAssertTrue(erro.waitForExistence(timeout: 10))
        XCTAssertTrue(erro.label.contains("até 30 dias"))
        XCTAssertFalse(app.buttons["historico-tentar-novamente"].exists)
        XCTAssertFalse(app.otherElements["ActivityListView"].exists)
        app.buttons["historico-intervalo"].tap()
        XCTAssertFalse(erro.exists, "mudar o período limpa a recusa")
        XCTAssertTrue(app.descendants(matching: .any)["historico-de"].exists)
    }

    func testIntervaloLivreNoMaiorTextoCabeNaTelaEExporta() {
        let app = abrir(
            cenario: "success", item: "perfil-historico-turnos",
            extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        )
        let largura = app.windows.firstMatch.frame.width
        for atalho in ["historico-este-mes", "historico-mes-passado", "historico-intervalo"] {
            XCTAssertLessThanOrEqual(app.buttons[atalho].frame.maxX, largura, "\(atalho) não pode sair da tela no maior texto")
        }

        app.buttons["historico-intervalo"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["historico-de"].waitForExistence(timeout: 5), "O intervalo livre mostra a data inicial")
        XCTAssertTrue(app.descendants(matching: .any)["historico-ate"].exists, "e a data final")
        anexar(app, "historico-intervalo-maior-texto")

        let exportar = app.buttons["historico-exportar"]
        app.swipeUp()
        XCTAssertTrue(exportar.isHittable, "Exportar continua alcançável no maior texto")
        exportar.tap()
        XCTAssertTrue(folhaDeCompartilharApareceu(app), "O intervalo livre também exporta")
    }

    /// Redesenho (R7): o formato é uma lista com visto (escolha única), que cresce com o texto em qualquer tamanho; o
    /// controle segmentado do sistema, que não acompanhava o Dynamic Type, saiu (QA de 04/10, achado 4).
    func testEmAX5OFormatoViraPilulasQueCrescemComOTexto() {
        let app = abrir(
            cenario: "success", item: "perfil-historico-turnos",
            extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        )
        let csv = app.buttons["historico-formato-csv"]
        let pdf = app.buttons["historico-formato-pdf"]
        XCTAssertTrue(csv.waitForExistence(timeout: 5), "Em AX5 o formato aparece na lista com visto")
        XCTAssertFalse(app.segmentedControls["historico-formato"].exists)
        XCTAssertTrue(csv.isSelected, "CSV é o formato inicial")
        for _ in 0..<6 where !pdf.isHittable { app.swipeUp() }

        tocarNoVisivel(pdf, em: app, acimaDe: app.buttons["historico-exportar"],
                       respiroDoRodape: 16, inteiro: true)

        esperarSelecionado(pdf, true)
        esperarSelecionado(csv, false)
        XCTAssertTrue(pdf.isSelected)
        XCTAssertFalse(csv.isSelected)
        XCTAssertGreaterThan(pdf.frame.height, 44 + 8, "Em AX5 a linha cresce além do mínimo de 44 pt")
        anexar(app, "historico-formato-ax5")
    }

    private static let dataEstavel = "2026-10-15T12:00:00Z"

    private func abrir(cenario: String, item: String, extras: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", cenario,
            "-FRILA_RELOGIO_AGORA", Self.dataEstavel
        ] + extras
        app.launch()

        let botaoPerfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(botaoPerfil.waitForExistence(timeout: 10), "O botão do perfil deve estar visível")
        botaoPerfil.tap()

        let entrada = app.buttons[item]
        XCTAssertTrue(entrada.waitForExistence(timeout: 5), "O perfil deve ter a entrada do histórico de turnos")
        for _ in 0..<8 where !entrada.isHittable { app.swipeUp() }
        entrada.tap()

        XCTAssertTrue(app.buttons["historico-exportar"].waitForExistence(timeout: 5), "A tela do histórico abre com o botão Exportar")
        return app
    }

    /// `exists` não basta: no iPhone SE o resultado nasce abaixo da dobra, atrás da barra de abas, e
    /// a tela precisa rolar até ele. Espera a rolagem por até 3 s.
    private func verificarAVista(_ elemento: XCUIElement, _ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let barra = app.tabBars.firstMatch
        let limite = barra.exists ? barra.frame.minY : app.windows.firstMatch.frame.maxY
        let prazo = Date().addingTimeInterval(3)
        while elemento.frame.maxY > limite, Date() < prazo {
            RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        }
        XCTAssertLessThanOrEqual(elemento.frame.maxY, limite, "O resultado precisa ficar à vista, acima da barra de abas", file: file, line: line)
    }

    private func folhaDeCompartilharApareceu(_ app: XCUIApplication) -> Bool {
        app.otherElements["ActivityListView"].waitForExistence(timeout: 5)
            || app.navigationBars["UIActivityContentView"].waitForExistence(timeout: 5)
            || app.collectionViews.firstMatch.waitForExistence(timeout: 5)
            || app.sheets.firstMatch.waitForExistence(timeout: 5)
    }

    func testCapturasHistoricoDeTurnosUX06() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", "success",
            "-FRILA_RELOGIO_AGORA", Self.dataEstavel
        ]
        app.launch()

        let botaoPerfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(botaoPerfil.waitForExistence(timeout: 10), "O botão do perfil deve estar visível")
        botaoPerfil.tap()

        let entrada = app.buttons["perfil-historico-turnos"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 5), "O perfil deve ter a entrada do histórico de turnos")
        salvarCaptura(app, "03-tela-vizinha-perfil")

        for _ in 0..<8 where !entrada.isHittable { app.swipeUp() }
        entrada.tap()

        XCTAssertTrue(app.buttons["historico-exportar"].waitForExistence(timeout: 5), "A tela do histórico abre com o botão Exportar")

        let intervalo = app.buttons["historico-intervalo"]
        XCTAssertTrue(intervalo.waitForExistence(timeout: 5))
        intervalo.tap()

        let ate = app.descendants(matching: .any)["historico-ate"]
        XCTAssertTrue(ate.waitForExistence(timeout: 5))
        ate.tap()

        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        salvarCaptura(app, "01-historico-turnos-seletor-padrao")
    }

    func testCapturaHistoricoDeTurnosXXXL() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-FRILA_SCENARIO", "success",
            "-FRILA_RELOGIO_AGORA", Self.dataEstavel,
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"
        ]
        app.launch()

        let botaoPerfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(botaoPerfil.waitForExistence(timeout: 10), "O botão do perfil deve estar visível")
        botaoPerfil.tap()

        let entrada = app.buttons["perfil-historico-turnos"]
        XCTAssertTrue(entrada.waitForExistence(timeout: 5), "O perfil deve ter a entrada do histórico de turnos")
        for _ in 0..<8 where !entrada.isHittable { app.swipeUp() }
        entrada.tap()

        XCTAssertTrue(app.buttons["historico-exportar"].waitForExistence(timeout: 5), "A tela do histórico abre com o botão Exportar")

        let intervalo = app.buttons["historico-intervalo"]
        XCTAssertTrue(intervalo.waitForExistence(timeout: 5))
        intervalo.tap()

        let ate = app.descendants(matching: .any)["historico-ate"]
        XCTAssertTrue(ate.waitForExistence(timeout: 5))
        ate.tap()

        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        salvarCaptura(app, "02-historico-turnos-seletor-xxxl")
    }

    private func anexar(_ app: XCUIApplication, _ nome: String) {
        salvarCaptura(app, nome)
    }

    private func salvarCaptura(_ app: XCUIApplication, _ nome: String) {
        let captura = app.screenshot()
        let anexo = XCTAttachment(screenshot: captura)
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)

        if let diretorio = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_DIR"], !diretorio.isEmpty {
            let destino = URL(fileURLWithPath: diretorio).appendingPathComponent("\(nome).png")
            do {
                try FileManager.default.createDirectory(at: URL(fileURLWithPath: diretorio), withIntermediateDirectories: true)
                try captura.pngRepresentation.write(to: destino)
            } catch {
                XCTFail("Falha ao exportar captura para \(destino.path): \(error)")
            }
        }
    }
}
