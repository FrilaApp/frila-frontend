import XCTest

/// Sem a leitura do perfil, as telas de edição mostram o erro e o botão de tentar de novo, sem formulário nem "Salvar".
@MainActor
final class SalvarDepoisDeLerUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ tela: String, cenario: String, ax5: Bool) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, tela, "-FRILA_MODO_CLARO", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
            + (ax5 ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : [])
        app.launch()
        return app
    }

    private func foto(_ app: XCUIApplication, _ nome: String) {
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = nome
        captura.lifetime = .keepAlways
        add(captura)
    }

    private func leituraFalha(_ tela: String, tentar: String, salvar: String, nome: String, ax5: Bool) {
        let app = abrir(tela, cenario: "perfil-profissional-com-erro-de-rede", ax5: ax5)
        XCTAssertTrue(app.buttons[tentar].waitForExistence(timeout: Espera.aparecer), "o erro oferece tentar de novo")
        XCTAssertFalse(app.buttons[salvar].exists, "sem a leitura não há Salvar")
        foto(app, "\(nome)\(ax5 ? "-ax5" : "")")
    }

    func testFuncoesEHorariosSemLeitura() {
        leituraFalha("-FRILA_ABRIR_PERFIL_PROFISSIONAL", tentar: "perfil-tentar-carregar", salvar: "botao-salvar-perfil",
                     nome: "funcoes-sem-leitura", ax5: false)
    }

    func testFuncoesEHorariosSemLeituraEmAX5() {
        leituraFalha("-FRILA_ABRIR_PERFIL_PROFISSIONAL", tentar: "perfil-tentar-carregar", salvar: "botao-salvar-perfil",
                     nome: "funcoes-sem-leitura", ax5: true)
    }

    func testApresentacaoSemLeitura() {
        leituraFalha("-FRILA_ABRIR_APRESENTACAO", tentar: "apresentacao-tentar-de-novo", salvar: "botao-salvar-apresentacao",
                     nome: "apresentacao-sem-leitura", ax5: false)
    }

    func testApresentacaoSemLeituraEmAX5() {
        leituraFalha("-FRILA_ABRIR_APRESENTACAO", tentar: "apresentacao-tentar-de-novo", salvar: "botao-salvar-apresentacao",
                     nome: "apresentacao-sem-leitura", ax5: true)
    }

    func testApresentacaoComLeituraTemSalvar() {
        let app = abrir("-FRILA_ABRIR_APRESENTACAO", cenario: "perfil-rico-habilitado", ax5: false)
        XCTAssertTrue(app.buttons["botao-salvar-apresentacao"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["apresentacao-tentar-de-novo"].exists)
    }
}
