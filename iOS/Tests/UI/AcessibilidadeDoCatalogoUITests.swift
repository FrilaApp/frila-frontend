import XCTest

/// Critérios 2 e 3 do #139, medidos no catálogo: Dynamic Type no maior tamanho de acessibilidade
/// (AX5) e alvo de 44 pt com rótulo em todo controle.
@MainActor
final class AcessibilidadeDoCatalogoUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"
    private static var naCI: Bool {
        ProcessInfo.processInfo.environment["CI"] != nil
            || ProcessInfo.processInfo.environment["TEST_RUNNER_CI"] != nil
            || ProcessInfo.processInfo.environment["GITHUB_ACTIONS"] != nil
    }
    private var appAtual: XCUIApplication?

    override func tearDown() {
        if let appAtual, let testRun, testRun.failureCount > 0 {
            let anexo = XCTAttachment(screenshot: appAtual.screenshot())
            anexo.name = "falha-\(name)"
            anexo.lifetime = .keepAlways
            add(anexo)
        }
        appAtual = nil
        super.tearDown()
    }

    private func abrirCatalogo(tamanho: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        appAtual = app
        app.launchArguments = ["-FRILA_ABRIR_CATALOGO", "-FRILA_SCENARIO", "success"]
        if let tamanho { app.launchArguments += ["-UIPreferredContentSizeCategoryName", tamanho] }
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        XCTAssertTrue(app.navigationBars["Frila UI"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Continuar"].waitForExistence(timeout: 10))
        return app
    }

    /// Rola até o elemento ficar totalmente visível na área segura e espera a rolagem parar.
    /// Um elemento na borda inferior pode ter `isHittable == true` pelo XCTest mesmo estando
    /// cortado pela tela ou sob a área do indicador de início (home indicator), onde toques
    /// com deslocamento caem fora da área útil.
    private func trazerParaATela(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 8) {
        let janela = app.windows.firstMatch.frame
        let margemSuperior: CGFloat = 120
        let margemInferior: CGFloat = 60

        for _ in 0..<tentativas {
            guard elemento.exists else {
                app.swipeUp()
                continue
            }
            let quadro = elemento.frame
            let direcao = direcaoParaTrazerParaATela(
                quadro: quadro,
                alturaJanela: janela.height,
                margemSuperior: margemSuperior,
                margemInferior: margemInferior,
                isHittable: elemento.isHittable
            )
            switch direcao {
            case .nenhuma:
                break
            case .rolarParaBaixo:
                app.swipeDown()
            case .rolarParaCima:
                app.swipeUp()
            }
            if direcao == .nenhuma { break }
        }

        esperarEstabilizacaoDeFrame(elemento)
    }

    /// Percorre a primeira metade do catálogo em AX5 (do topo até a âncora `abrir-folha-exemplo`) e confere
    /// corte (truncamento), rótulo e alvo de 44 pt (#9bWsp2he, #991).
    func testTodoControleTemRotuloEAlvoMinimoEmAX5PrimeiraMetade() {
        let app = abrirCatalogo(tamanho: Self.ax5)
        let ancora = app.buttons["abrir-folha-exemplo"]
        percorrerEValidarControlesEmAX5(
            em: app,
            apos: nil,
            ate: ancora,
            auditarTopo: true,
            auditarFim: false,
            minimoControles: 9,
            etapa: "primeira-metade"
        )
    }

    /// Percorre a segunda metade do catálogo em AX5 (após a âncora `abrir-folha-exemplo` até `abrir-licencas`)
    /// e confere corte (truncamento), rótulo e alvo de 44 pt (#9bWsp2he, #991).
    func testTodoControleTemRotuloEAlvoMinimoEmAX5SegundaMetade() {
        let app = abrirCatalogo(tamanho: Self.ax5)
        let ancora = app.buttons["abrir-folha-exemplo"]
        let fim = app.buttons["abrir-licencas"]
        percorrerEValidarControlesEmAX5(
            em: app,
            apos: ancora,
            ate: fim,
            auditarTopo: false,
            auditarFim: true,
            minimoControles: 4,
            etapa: "segunda-metade"
        )
    }

    private func rolarAteAncora(_ ancora: XCUIElement, em app: XCUIApplication, teto: Int = 60) {
        var alcancou = false
        for _ in 0..<teto {
            if ancora.exists && ancora.isHittable {
                alcancou = true
                break
            }
            if ancora.exists && ancora.frame.maxY < 0 {
                app.swipeDown()
            } else {
                app.swipeUp()
            }
        }
        if ancora.exists && !ancora.isHittable {
            trazerParaATela(ancora, em: app, tentativas: 4)
        }
        XCTAssertTrue(alcancou || ancora.isHittable, "o percurso não alcançou a âncora intermediária do catálogo")
    }

    private func percorrerEValidarControlesEmAX5(
        em app: XCUIApplication,
        apos ancoraInicial: XCUIElement?,
        ate ancoraFinal: XCUIElement,
        auditarTopo: Bool,
        auditarFim: Bool,
        minimoControles: Int,
        etapa: String
    ) {
        var conferidos = Set<String>()
        var problemas: [String] = []

        let pastaEvidencias = "/Users/cauecarneiro/Documents/Projetos/Apps/.workers/evidencias/fila-13-10/estranho-ax5-catalogo"
        let janela = app.windows.firstMatch.frame

        if let ancoraInicial {
            rolarAteAncora(ancoraInicial, em: app)
        }

        // 1. Auditoria inicial contra corte de texto (E32 / .textClipped)
        if auditarTopo {
            problemas.append(contentsOf: auditarTextoCortado(em: app, etapa: "topo"))
        }

        var alcancouFim = false
        var jaPassouDaAncoraInicial = (ancoraInicial == nil)
        var ultimaAssinatura = ""
        let tetoDeSeguranca = 60

        func coletarControlesVisiveis(_ controles: [XCUIElement]) {
            let yMinimoExclusivo: CGFloat?
            if !jaPassouDaAncoraInicial, let ancoraInicial {
                if ancoraInicial.exists && ancoraInicial.frame.maxY > 0 {
                    yMinimoExclusivo = ancoraInicial.frame.minY + 1
                } else {
                    jaPassouDaAncoraInicial = true
                    yMinimoExclusivo = nil
                }
            } else {
                yMinimoExclusivo = nil
            }

            let yMaximoInclusivo: CGFloat = (ancoraFinal.exists && !ancoraFinal.frame.isEmpty && janela.intersects(ancoraFinal.frame))
                ? ancoraFinal.frame.minY + 1
                : .infinity

            for controle in controles {
                guard controle.exists else { continue }
                let quadro = controle.frame
                guard janela.intersects(quadro) else { continue }
                if let yMin = yMinimoExclusivo, quadro.minY <= yMin { continue }
                if quadro.minY > yMaximoInclusivo { continue }
                let chave = "\(controle.elementType.rawValue)|\(controle.identifier)|\(controle.label)"
                guard !conferidos.contains(chave) else { continue }
                guard controle.isHittable else { continue }
                conferidos.insert(chave)

                let label = controle.label.trimmingCharacters(in: .whitespaces)
                if label.isEmpty && controle.placeholderValue?.isEmpty != false {
                    problemas.append("sem rótulo: \(controle.elementType) \(controle.identifier)")
                }
                if !AlvoMinimo.atende(quadro.height) || !AlvoMinimo.atende(quadro.width) {
                    problemas.append("alvo \(Int(quadro.width))×\(Int(quadro.height)) pt: \(controle.label)")
                }

                // 2. Asserção contra corte/truncamento nos controles: dentro da janela e sem elisão (...)
                if quadro.minX < 0 || quadro.maxX > janela.width {
                    problemas.append("controle vaza lateralmente da janela (\(quadro.minX)...\(quadro.maxX) pt): \(label)")
                }
                if label.contains("…") || label.contains("...") {
                    problemas.append("controle com texto elidido/truncado em AX5: \(label)")
                }
            }
        }

        for _ in 0..<tetoDeSeguranca {
            let controles = app.buttons.allElementsBoundByIndex + app.textFields.allElementsBoundByIndex
            coletarControlesVisiveis(controles)

            if ancoraFinal.exists && ancoraFinal.isHittable {
                alcancouFim = true
                break
            }

            let assinaturaAtual = controles
                .filter { $0.exists && janela.intersects($0.frame) }
                .map { "\($0.identifier)_\(Int($0.frame.origin.y))" }
                .joined(separator: ";")
            if !assinaturaAtual.isEmpty && assinaturaAtual == ultimaAssinatura {
                // A tela não moveu após rolagem (atingiu o limite inferior de rolagem)
                break
            }
            ultimaAssinatura = assinaturaAtual

            app.swipeUp()
        }

        if ancoraFinal.exists && !ancoraFinal.isHittable {
            trazerParaATela(ancoraFinal, em: app, tentativas: 4)
            let controles = app.buttons.allElementsBoundByIndex + app.textFields.allElementsBoundByIndex
            coletarControlesVisiveis(controles)
        }

        XCTAssertTrue(alcancouFim || ancoraFinal.isHittable, "o percurso (\(etapa)) não alcançou o fim esperado no catálogo")
        XCTAssertGreaterThanOrEqual(conferidos.count, minimoControles, "o percurso (\(etapa)) não encontrou os controles esperados do catálogo")
        XCTContext.runActivity(named: "Controles conferidos (\(etapa)): \(conferidos.count)") { _ in }

        // 3. Auditoria final contra corte de texto (.textClipped) ao alcançar o fim do catálogo
        if auditarFim {
            problemas.append(contentsOf: auditarTextoCortado(em: app, etapa: "fim"))
        }

        if !problemas.isEmpty {
            let captura = app.screenshot()
            let anexo = XCTAttachment(screenshot: captura)
            anexo.name = "falha-catalogo-ax5-corte"
            anexo.lifetime = .keepAlways
            add(anexo)
            try? captura.pngRepresentation.write(to: URL(fileURLWithPath: "\(pastaEvidencias)/falha-catalogo-ax5-corte.png"))
        }

        XCTAssertTrue(problemas.isEmpty, problemas.joined(separator: "\n"))
    }

    private func auditarTextoCortado(em app: XCUIApplication, etapa: String) -> [String] {
        var achados: [String] = []
        do {
            try app.performAccessibilityAudit(for: [.textClipped]) { achado in
                let elementoDesc = achado.element.map { "\($0)" } ?? "-"
                // O UITextField do sistema tem rolagem horizontal interna e reporta falso positivo em AX5 (AuditoriaDeAcessibilidadeUITests:110)
                if elementoDesc.contains("TextField") {
                    return true
                }
                let detalhe = achado.detailedDescription.replacingOccurrences(of: "\n", with: " ")
                achados.append("texto cortado (audit \(etapa)): \(achado.compactDescription) | \(elementoDesc) | \(detalhe)")
                return false
            }
        } catch {
            achados.append("falha na auditoria de acessibilidade (\(etapa)): \(error)")
        }
        return achados
    }

    /// O alvo de 44 pt só vale se a borda também responde: um frame transparente sem
    /// `contentShape` mede 44 pt e não recebe o toque fora do texto.
    func testToqueNaBordaDaPilulaAlternaOFiltro() {
        let app = abrirCatalogo()
        let pilula = app.buttons["Perto de mim"]
        XCTAssertTrue(pilula.waitForExistence(timeout: 5))
        XCTAssertTrue(pilula.isSelected, "o catálogo abre com o filtro ligado")
        // Com as seções do Hi-Fi (paleta, tipografia, peças do Estúdio) a pílula nasce abaixo
        // da dobra; o toque por coordenada não rola sozinho como `tap()` faz.
        trazerParaATela(pilula, em: app)

        pilula.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)).tap()

        XCTAssertFalse(pilula.isSelected, "o toque na borda de cima da pílula não chegou ao botão")
    }

    /// Pílula de filtro comunica seleção além da cor (#71): expõe valor de acessibilidade e traço (.isSelected).
    func testPilulaDeFiltroNaoDependeApenasDeCor() {
        let app = abrirCatalogo()
        let pilula = app.buttons["Perto de mim"]
        XCTAssertTrue(pilula.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(pilula.isSelected, "o catálogo abre com o filtro ligado")
        XCTAssertEqual(pilula.value as? String, "filtro ativo", "Pílula de filtro selecionada deve comunicar estado ativo")

        pilula.tap()

        let filtroDesmarcado = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "exists == true AND isSelected == false AND value != %@", "filtro ativo"),
            object: pilula
        )
        XCTAssertEqual(XCTWaiter.wait(for: [filtroDesmarcado], timeout: Espera.aparecer), .completed,
                       "O toque deve atualizar a seleção e o valor de acessibilidade da pílula")

        XCTAssertFalse(pilula.isSelected)
        XCTAssertNotEqual(pilula.value as? String, "filtro ativo", "Pílula desmarcada não deve ter valor ativo")
    }

    func testToqueNaBordaDoSimSeleciona() {
        let app = abrirCatalogo()
        let sim = app.buttons["Sim"]
        trazerParaATela(sim, em: app, tentativas: 6)
        XCTAssertTrue(sim.isHittable)
        XCTAssertFalse(sim.isSelected)

        sim.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.1)).tap()

        XCTAssertTrue(sim.isSelected, "o toque no canto do Sim não chegou ao botão")
    }

    /// Botão de largura total com o texto no meio: a lateral fica longe do texto.
    func testToqueNaLateralDoBotaoSecundarioDispara() {
        let app = XCUIApplication()
        appAtual = app
        app.launchArguments = ["-FRILA_ABRIR_CATALOGO", "-FRILA_SCENARIO", "vaga-preenchida"]
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        let botao = app.buttons["Simular vaga preenchida"]
        XCTAssertTrue(botao.waitForExistence(timeout: 10))
        trazerParaATela(botao, em: app)
        XCTAssertTrue(botao.isHittable)

        botao.coordinate(withNormalizedOffset: CGVector(dx: 0.04, dy: 0.5)).tap()

        let apareceu = app.staticTexts["Esta vaga acabou de ser preenchida. Volte para a lista e escolha outra vaga."].waitForExistence(timeout: 5)
        if !apareceu {
            let captura = XCTAttachment(screenshot: app.screenshot())
            captura.name = "falha-toque-lateral"
            captura.lifetime = .keepAlways
            add(captura)
        }
        XCTAssertTrue(apareceu, "o toque na lateral do botão não chegou à ação")
    }

    /// Capturas do catálogo em AX5, anexadas ao resultado, para conferir texto cortado.
    /// Na CI a captura é desativada para evitar o timeout de screenshot da infra do runner,
    /// mantendo a conferência de navegação e layout até o fim do catálogo.
    func testCapturasDoCatalogoEmAX5() {
        let app = abrirCatalogo(tamanho: Self.ax5)
        let fim = app.buttons["abrir-licencas"]
        let janela = app.windows.firstMatch.frame
        let tetoDeSeguranca = 60
        var alcancouFim = false
        var ultimaAssinatura = ""

        for indice in 0..<tetoDeSeguranca {
            if !Self.naCI {
                let opcoes = XCTExpectedFailure.Options()
                opcoes.isStrict = false
                XCTExpectFailure("Captura de tela sujeita a timeout no simulador", options: opcoes) {
                    let captura = XCTAttachment(screenshot: app.screenshot())
                    captura.name = String(format: "catalogo-ax5-%02d", indice)
                    captura.lifetime = .keepAlways
                    self.add(captura)
                }
            }
            if fim.exists && fim.isHittable {
                alcancouFim = true
                break
            }

            let controles = app.buttons.allElementsBoundByIndex + app.textFields.allElementsBoundByIndex
            let assinaturaAtual = controles
                .filter { $0.exists && janela.intersects($0.frame) }
                .map { "\($0.identifier)_\(Int($0.frame.origin.y))" }
                .joined(separator: ";")
            if !assinaturaAtual.isEmpty && assinaturaAtual == ultimaAssinatura {
                // A tela não moveu após rolagem (atingiu o limite inferior de rolagem)
                break
            }
            ultimaAssinatura = assinaturaAtual

            app.swipeUp()
        }
        if fim.exists && !fim.isHittable {
            trazerParaATela(fim, em: app, tentativas: 4)
        }
        XCTAssertTrue(alcancouFim || fim.isHittable, "o percurso em AX5 não alcançou o fim do catálogo")
    }
}
