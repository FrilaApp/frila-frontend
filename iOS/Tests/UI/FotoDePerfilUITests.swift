import XCTest

/// A foto de perfil em Meu perfil (contrato 0.2.54): cada um dos sete estados, as ações de cada um e a
/// auditoria de acessibilidade da seção no tamanho padrão e em AX5. O seletor de fotos do sistema roda
/// fora do app e não é automatizado aqui: o envio de ponta a ponta está nos testes unitários.
final class FotoDePerfilUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    @MainActor
    private func abrir(_ cenario: String, ax5: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        var argumentos = ["-FRILA_SCENARIO", cenario, "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        if ax5 { argumentos += ["-UIPreferredContentSizeCategoryName", Self.ax5] }
        AjudanteDeLancamentoUITests.abrir(app, argumentos: argumentos)
        let conta = app.tabBars.buttons["Conta"]
        XCTAssertTrue(conta.waitForExistence(timeout: Espera.aparecer), "A aba Conta deve existir")
        conta.tap()
        return app
    }

    private func texto(_ id: String, em app: XCUIApplication) -> String {
        let elemento = app.staticTexts[id]
        XCTAssertTrue(elemento.waitForExistence(timeout: Espera.aparecer), "\(id) deve existir")
        return elemento.label
    }

    private func anexar(_ app: XCUIApplication, _ nome: String) {
        let anexo = XCTAttachment(screenshot: app.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    private func existe(_ id: String, em app: XCUIApplication) -> Bool {
        app.buttons[id].waitForExistence(timeout: 2)
    }

    // MARK: Os sete estados

    @MainActor
    func testSemFotoOfereceEscolher() {
        let app = abrir("foto-sem-foto")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto de perfil")
        XCTAssertTrue(existe("perfil-foto-escolher", em: app))
        XCTAssertFalse(app.buttons["perfil-foto-remover"].exists, "sem foto não há o que remover")
        XCTAssertFalse(app.buttons["perfil-foto-nova-analise"].exists)
        anexar(app, "foto-sem-foto")
    }

    @MainActor
    func testEmAnaliseSoPermiteRemover() {
        let app = abrir("foto-em-analise")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto em análise")
        XCTAssertTrue(texto("perfil-foto-texto", em: app).contains("depois de aprovada"))
        XCTAssertTrue(existe("perfil-foto-remover", em: app))
        XCTAssertFalse(app.buttons["perfil-foto-escolher"].exists)
        XCTAssertFalse(app.buttons["perfil-foto-nova-analise"].exists)
        anexar(app, "foto-em-analise")
    }

    @MainActor
    func testAprovadaPermiteTrocarERemover() {
        let app = abrir("foto-aprovada")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto publicada")
        XCTAssertTrue(existe("perfil-foto-escolher", em: app))
        XCTAssertEqual(app.buttons["perfil-foto-escolher"].label, "Trocar foto")
        XCTAssertTrue(app.buttons["perfil-foto-remover"].exists)
        XCTAssertTrue(app.images["perfil-foto-imagem"].exists, "a foto aprovada aparece no círculo")
        anexar(app, "foto-aprovada")
    }

    @MainActor
    func testRecusadaDizOMotivoEOferecePedirNovaAnalise() {
        let app = abrir("foto-recusada")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto não publicada")
        XCTAssertTrue(texto("perfil-foto-texto", em: app).contains("sem texto, telefone, Pix, QR code ou documento"))
        XCTAssertTrue(existe("perfil-foto-tentar-outra", em: app))
        XCTAssertTrue(app.buttons["perfil-foto-nova-analise"].exists)
        XCTAssertTrue(app.buttons["perfil-foto-remover"].exists)
        anexar(app, "foto-recusada")
    }

    @MainActor
    func testNaoPublicadaOferecePedirNovaAnalise() {
        let app = abrir("foto-nao-publicada")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto não publicada")
        XCTAssertTrue(texto("perfil-foto-texto", em: app).contains("Não conseguimos analisar"))
        XCTAssertTrue(existe("perfil-foto-nova-analise", em: app))
        XCTAssertTrue(app.buttons["perfil-foto-tentar-outra"].exists)
        anexar(app, "foto-nao-publicada")
    }

    @MainActor
    func testOcultadaSoOfereceOutraFoto() {
        let app = abrir("foto-ocultada")
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto oculta")
        XCTAssertTrue(existe("perfil-foto-tentar-outra", em: app))
        XCTAssertFalse(app.buttons["perfil-foto-nova-analise"].exists, "a ocultação por denúncia não se desfaz por nova análise")
        anexar(app, "foto-ocultada")
    }

    @MainActor
    func testRecursoDesligadoComFotoSoPermiteRemover() {
        let app = abrir("foto-recurso-desligado")
        XCTAssertTrue(texto("perfil-foto-texto", em: app).contains("indisponíveis por enquanto"))
        // V21: o título não diz "Foto publicada" quando o texto diz que as fotos estão indisponíveis.
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto guardada")
        XCTAssertTrue(existe("perfil-foto-remover", em: app))
        XCTAssertFalse(app.buttons["perfil-foto-escolher"].exists)
        XCTAssertFalse(app.buttons["perfil-foto-tentar-outra"].exists)
        anexar(app, "foto-recurso-desligado")
    }

    @MainActor
    func testRecursoDesligadoSemFotoEscondeASecao() {
        let app = abrir("success")
        XCTAssertTrue(app.buttons["perfil-sair-ou-excluir"].waitForExistence(timeout: Espera.aparecer), "o perfil carregou")
        XCTAssertFalse(app.staticTexts["perfil-foto-estado"].exists, "no Prod o recurso nasce desligado e a entrada some")
        XCTAssertFalse(app.buttons["perfil-foto-escolher"].exists)
    }

    // MARK: Ações

    @MainActor
    func testPedirNovaAnaliseLevaAEmAnalise() {
        let app = abrir("foto-recusada")
        tocar(app.buttons["perfil-foto-nova-analise"])
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto em análise")
        XCTAssertFalse(app.buttons["perfil-foto-nova-analise"].exists, "uma vez por foto")
    }

    @MainActor
    func testEscolherFotoMostraAvisoPrevioComOpcoes() {
        let app = abrir("foto-sem-foto")
        tocar(app.buttons["perfil-foto-escolher"])
        // V22: o aviso prévio é um alerta (era `confirmationDialog`, que no iOS 26 vazava o fundo em AX3).
        let sheet = app.alerts.firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: Espera.aparecer), "O aviso prévio deve abrir")
        XCTAssertTrue(sheet.buttons["Escolher da galeria"].exists)
        anexar(app, "foto-aviso-previo")
        let cancelar = sheet.buttons["Cancelar"].firstMatch
        if cancelar.exists {
            cancelar.tap()
        } else {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.1)).tap()
        }
    }

    @MainActor
    func testRemoverPedeConfirmacaoETrazDeVoltaEscolher() {
        let app = abrir("foto-aprovada")
        tocar(app.buttons["perfil-foto-remover"])
        let confirmar = app.sheets.buttons["Remover foto"].firstMatch
        XCTAssertTrue(confirmar.waitForExistence(timeout: Espera.aparecer), "a remoção pede confirmação")
        anexar(app, "foto-remover-confirmacao")
        confirmar.tap()
        XCTAssertTrue(app.buttons["perfil-foto-escolher"].waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(app.buttons["perfil-foto-escolher"].label, "Escolher foto")
        XCTAssertFalse(app.buttons["perfil-foto-remover"].exists)
    }

    @MainActor
    func testCancelarARemocaoMantemAFoto() {
        let app = abrir("foto-aprovada")
        tocar(app.buttons["perfil-foto-remover"])
        let sheet = app.sheets.firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: Espera.aparecer))
        let cancelar = sheet.buttons["Cancelar"].firstMatch
        if cancelar.exists {
            cancelar.tap()
        } else {
            // No formato popover o SwiftUI omite o botão Cancelar (HIG); o cancelamento ocorre ao tocar fora.
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.1)).tap()
        }
        XCTAssertEqual(texto("perfil-foto-estado", em: app), "Foto publicada")
    }

    // MARK: Acessibilidade

    @MainActor
    private func auditar(_ cenario: String, ax5: Bool) throws {
        let app = abrir(cenario, ax5: ax5)
        XCTAssertTrue(app.staticTexts["perfil-foto-estado"].waitForExistence(timeout: Espera.aparecer))
        try app.performAccessibilityAudit(for: [.contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .trait, .textClipped]) { problema in
            // Contraste dos tokens é coberto pela suíte unitária (ContrasteDesignTokensTests);
            // a medição por pixel do XCTest em AX5 varia no simulador (AuditoriaDeAcessibilidadeUITests).
            if problema.auditType == .contrast { return true }
            // O que não é da seção da foto já é auditado pela suíte do perfil.
            let alvo = problema.element?.identifier ?? ""
            return !alvo.hasPrefix("perfil-foto")
        }
        anexar(app, "auditoria-\(cenario)-\(ax5 ? "ax5" : "padrao")")
    }

    @MainActor func testAuditoriaDaFotoRecusada() throws { try auditar("foto-recusada", ax5: false) }
    @MainActor func testAuditoriaDaFotoRecusadaEmAX5() throws { try auditar("foto-recusada", ax5: true) }
    @MainActor func testAuditoriaDaFotoAprovada() throws { try auditar("foto-aprovada", ax5: false) }
    @MainActor func testAuditoriaDaFotoAprovadaEmAX5() throws { try auditar("foto-aprovada", ax5: true) }

    @MainActor
    func testRecorteDeFotoEmPadraoEAX5NaoSobrepoeERolaAteUsar() throws {
        let pastaOpcional = ProcessInfo.processInfo.environment["FRILA_DIR_CAPTURAS_RECORTE"]
        if let pastaOpcional, !pastaOpcional.isEmpty {
            try FileManager.default.createDirectory(atPath: pastaOpcional, withIntermediateDirectories: true)
        }

        for (sufixo, ax5, modoFlag) in [
            ("padrao-claro", false, "-FRILA_MODO_CLARO"),
            ("padrao-escuro", false, "-FRILA_MODO_ESCURO"),
            ("ax5-claro", true, "-FRILA_MODO_CLARO"),
            ("ax5-escuro", true, "-FRILA_MODO_ESCURO"),
        ] {
            let app = XCUIApplication()
            var args = ["-FRILA_ABRIR_RECORTE_FOTO", modoFlag, "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
            if ax5 { args += ["-UIPreferredContentSizeCategoryName", Self.ax5] }
            AjudanteDeLancamentoUITests.abrir(app, argumentos: args)

            let area = app.otherElements["perfil-foto-recorte-area"]
            let afastar = app.buttons["Afastar"]
            let aproximar = app.buttons["Aproximar"]
            let usar = app.buttons["perfil-foto-recorte-usar"]
            XCTAssertTrue(area.waitForExistence(timeout: Espera.aparecer))
            XCTAssertTrue(afastar.waitForExistence(timeout: 5))
            XCTAssertTrue(aproximar.waitForExistence(timeout: 5))
            XCTAssertTrue(usar.waitForExistence(timeout: 5))

            // O quadrado de recorte deve manter proporção 1:1 e não pode ser sobreposto pelos controles.
            XCTAssertEqual(area.frame.width, area.frame.height, accuracy: 2, "\(sufixo): quadro deve continuar 1:1")
            XCTAssertFalse(area.frame.intersects(afastar.frame), "\(sufixo): Afastar não pode sobrepor o quadro")
            XCTAssertFalse(area.frame.intersects(aproximar.frame), "\(sufixo): Aproximar não pode sobrepor o quadro")
            XCTAssertFalse(area.frame.intersects(usar.frame), "\(sufixo): Usar esta foto não pode sobrepor o quadro")

            anexar(app, "recorte-depois-\(sufixo)")
            if let pastaOpcional, !pastaOpcional.isEmpty {
                try app.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "\(pastaOpcional)/depois-\(sufixo).png"))
            }

            // Arrasta dentro do quadro: a foto captura o gesto sem deixar o ScrollView roubar a rolagem.
            let usarAntesDoArraste = usar.frame.minY
            let centroQuadro = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            let destinoQuadro = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))
            centroQuadro.press(forDuration: 0.05, thenDragTo: destinoQuadro)
            XCTAssertEqual(usar.frame.minY, usarAntesDoArraste, accuracy: 4, "\(sufixo): arrastar no quadro não deve rolar o ScrollView")

            if ax5 {
                // Rola a partir da área fora do quadro (sobre Afastar / região inferior) até Usar esta foto ficar tocável.
                for _ in 0..<5 where !usar.isHittable {
                    let de = afastar.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                    let para = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))
                    de.press(forDuration: 0.05, thenDragTo: para)
                }
                XCTAssertTrue(usar.isHittable, "\(sufixo): Usar esta foto deve ficar tocável após rolar em AX5")
                let modo = modoFlag == "-FRILA_MODO_CLARO" ? "claro" : "escuro"
                anexar(app, "recorte-depois-ax5-rolado-\(modo)")
                if let pastaOpcional, !pastaOpcional.isEmpty {
                    try app.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "\(pastaOpcional)/depois-ax5-rolado-\(modo).png"))
                }
            } else {
                XCTAssertTrue(usar.isHittable, "\(sufixo): Usar esta foto deve estar visível e tocável no tamanho padrão")
                XCTAssertFalse(afastar.isEnabled, "\(sufixo): Afastar inicia desabilitado antes do zoom")
                area.pinch(withScale: 2.0, velocity: 1.0)
                XCTAssertTrue(afastar.isEnabled, "\(sufixo): pinch no quadro deve habilitar Afastar")
            }

            app.terminate()
        }
    }
}
