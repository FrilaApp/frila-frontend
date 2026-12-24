import XCTest

/// Publicar vaga a partir de Minhas vagas: o contratante que já tem estabelecimento publica a
/// segunda vaga sem passar pelo cadastro. No dublê, pelo fluxo de produto.
@MainActor
final class PublicarVagaEmMinhasVagasUITests: XCTestCase {
    private func abrir(_ outros: [String] = [], cenario: String = "contratante") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_CACHE_VAZIO_UI_TEST"] + outros
        app.launch()
        return app
    }

    private func vagas(_ app: XCUIApplication) -> XCUIElementQuery {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-contratante-'"))
    }

    /// Preenche o Estúdio e publica. A função vem do roteiro de teste (`-FRILA_CADASTRO_UI_TEST`,
    /// a primeira do catálogo: Garçom): a roleta acoplada da origem não é um `UIPickerView`, e o
    /// XCUITest não a gira. O responsável e o valor são trocados aqui, para provar o que o usuário
    /// digita e o que a fila restaura.
    private func preencherEPublicar(_ app: XCUIApplication) {
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        // O endereço da casa vem preenchido: é o que a leitura do cadastro traz.
        XCTAssertEqual(app.textFields["endereco-vaga-campo"].value as? String, "CLS 405, Asa Sul, Brasília - DF")

        let funcao = app.descendants(matching: .any)["funcao-vaga-picker"]
        XCTAssertTrue(funcao.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(funcao.label.contains("Garçom"), funcao.label)

        let responsavel = app.textFields["responsavel-local-campo"]
        rolarAte(responsavel, em: app)
        substituirTexto(responsavel, por: "Marina")

        ajustarValorPorTurno(app, para: 160)
        let publicar = app.buttons["publicar-vaga-botao"]
        rolarAte(publicar, em: app)
        tocar(publicar)
    }

    func testContratanteComEstabelecimentoPublicaASegundaVagaEElaApareceNaLista() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST"])

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let antes = vagas(app).count
        let entrada = app.buttons["publicar-vaga-entrada"]
        XCTAssertTrue(entrada.isHittable, "a entrada fica à vista com a lista cheia, e não só na lista vazia")
        tocar(entrada)

        preencherEPublicar(app)
        concluirCelebracao(app)

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 10))
        // Concluir fecha também o formulário de publicação, não só a folha "Vaga Publicada!" (P-083, item 6).
        XCTAssertFalse(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 3), "o formulário não fica aberto atrás")
        let depois = NSPredicate(format: "count == %d", antes + 1)
        expectation(for: depois, evaluatedWith: vagas(app))
        waitForExpectations(timeout: 10)
        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].exists)
    }

    func testCancelarVoltaParaMinhasVagasSemPublicar() {
        let app = abrir()

        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 15))
        let antes = vagas(app).count
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        tocar(app.buttons["cancelar-publicacao"])

        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(vagas(app).count, antes)
    }

    func testPublicarPorMinhasVagasMostraAExplicacaoDaNotificacao() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-FRILA_PERMISSAO_PUSH", "nao-pedida"])

        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.descendants(matching: .any)["explicacao-do-push"].exists)
        tocar(app.buttons["publicar-vaga-entrada"])

        preencherEPublicar(app)
        concluirCelebracao(app)

        XCTAssertTrue(app.staticTexts["Ative as notificações"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Confirmação de quem vai trabalhar"].exists)
    }

    func testPublicarPorMinhasVagasOfereceModoSelecao() {
        // MS-RF01 (0.2.38): a opção Seleção só aparece com o início a mais de 24 horas. O início
        // de teste só é lido junto de `-FRILA_CADASTRO_UI_TEST` (veja `carregarFuncoes`).
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-FRILA_PUBLICAR_INICIO_EM_HORAS", "30"])

        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].waitForExistence(timeout: 15))
        app.buttons["publicar-vaga-entrada"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        let modo = app.descendants(matching: .any)["modo-vaga-picker"]
        rolarAte(modo, em: app)
        XCTAssertTrue(modo.exists, "o formulário de publicação por Minhas vagas oferece o seletor de modo")
        XCTAssertTrue(modo.buttons["Urgência"].isSelected)
        XCTAssertTrue(modo.buttons["Seleção"].exists)

        let explicacao = app.staticTexts["modo-vaga-explicacao"]
        XCTAssertEqual(explicacao.label, "O primeiro profissional que aceitar é confirmado na hora.")

        modo.buttons["Seleção"].tap()
        XCTAssertTrue(modo.buttons["Seleção"].isSelected)
        XCTAssertTrue(explicacao.label.contains("O início precisa estar a mais de 24 horas"), explicacao.label)
    }

    func testPublicarPorMinhasVagasSemAntecedenciaNaoOfereceSelecao() {
        // MS-RF01 (0.2.38): com o início a 24 horas ou menos, o formulário só oferece Urgência.
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-FRILA_PUBLICAR_INICIO_EM_HORAS", "6"])

        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].waitForExistence(timeout: 15))
        app.buttons["publicar-vaga-entrada"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        let modo = app.descendants(matching: .any)["modo-vaga-picker"]
        rolarAte(modo, em: app)
        XCTAssertTrue(modo.exists, "o seletor de modo continua na tela")
        XCTAssertTrue(modo.buttons["Urgência"].isSelected)
        XCTAssertFalse(modo.buttons["Seleção"].exists, "sem 24 horas de antecedência, Seleção não é oferecida")
    }

    func testErroAoLerEstabelecimentoMostraMensagemEVoltarReencontraLista() {
        let app = abrir(cenario: "erro-ao-ler-meu-estabelecimento")

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))

        let entrada = app.buttons["publicar-vaga-entrada"]
        XCTAssertTrue(entrada.waitForExistence(timeout: Espera.aparecer))
        entrada.tap()

        let telaErro = app.descendants(matching: .any)["publicar-vaga-erro"]
        XCTAssertTrue(telaErro.waitForExistence(timeout: 10), "ao falhar a leitura de meu_estabelecimento, a tela de erro é exibida")
        XCTAssertTrue(app.staticTexts["Não foi possível concluir esta ação. Tente novamente."].exists)

        let voltar = app.buttons["voltar-para-minhas-vagas"]
        XCTAssertTrue(voltar.waitForExistence(timeout: Espera.aparecer))
        voltar.tap()

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 10))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["publicar-vaga-entrada"].exists)
    }

    func testPublicarSemRedeMostraAvisoVoltarEVagaContinuaPendente() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST"], cenario: "publicar-sem-rede")

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let antes = vagas(app).count

        let entrada = app.buttons["publicar-vaga-entrada"]
        XCTAssertTrue(entrada.waitForExistence(timeout: Espera.aparecer))
        entrada.tap()

        // 1. Antes de publicar, o botão de fechar é "Cancelar" e não há aviso de publicação contínua
        let botaoFechar = app.buttons["cancelar-publicacao"]
        XCTAssertTrue(botaoFechar.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(botaoFechar.label, "Cancelar")
        XCTAssertFalse(app.descendants(matching: .any)["aviso-publicacao-continua"].exists)

        // 2. Preenche e publica sem rede
        preencherEPublicar(app)

        // 3. Permanece no formulário: aviso informativo aparece e o botão vira "Voltar"
        let avisoContinua = app.descendants(matching: .any)["aviso-publicacao-continua"]
        XCTAssertTrue(avisoContinua.waitForExistence(timeout: Espera.aparecer), "o aviso informativo de que a publicação continua deve aparecer")
        XCTAssertTrue(app.staticTexts["A publicação continua e será concluída quando a conexão voltar."].exists)
        XCTAssertFalse(app.descendants(matching: .any)["aviso-erro-publicacao"].exists, "não deve exibir banner vermelho de erro sem rede")
        XCTAssertEqual(botaoFechar.label, "Voltar", "o botão de fechar passa a ser 'Voltar' quando a publicação ficou na fila")

        // 4. Toca em "Voltar" e volta para Minhas vagas
        botaoFechar.tap()

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 10))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(vagas(app).count, antes, "a vaga não foi criada no servidor, continua pendente na fila")

        // 5. Ao abrir o formulário novamente, a vaga continua pendente (restaurada da fila com os campos preenchidos)
        entrada.tap()
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))
        XCTAssertTrue(avisoContinua.waitForExistence(timeout: Espera.aparecer), "a vaga pendente na fila reabre com o aviso de continuação")
        XCTAssertFalse(app.descendants(matching: .any)["aviso-erro-publicacao"].exists, "não deve exibir aviso vermelho ao reabrir pendência")
        XCTAssertEqual(botaoFechar.label, "Voltar")

        let botaoTentarNovamente = app.buttons["publicar-vaga-botao"]
        XCTAssertTrue(botaoTentarNovamente.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(botaoTentarNovamente.label, "Tentar novamente")

        let campoResponsavel = app.textFields["responsavel-local-campo"]
        XCTAssertTrue(campoResponsavel.exists)
        XCTAssertEqual(campoResponsavel.value as? String, "Marina")

        // A régua do Estúdio mostra o valor restaurado da fila.
        XCTAssertTrue(app.sliders["valor-vaga-campo"].exists)
        XCTAssertEqual(app.sliders["valor-vaga-campo"].value as? String, "160", "a régua restaura o valor da fila")
        XCTAssertTrue(mostraDinheiro(app, 160))
    }

    func testPublicarVagaEmAX5SeletorDeDataETocavel() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        let app = abrir(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let entrada = app.buttons["publicar-vaga-entrada"]
        tocar(entrada)

        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        let campoValor = app.sliders["valor-vaga-campo"]
        let campoPosicoes = app.descendants(matching: .any)["posicoes-vaga-campo"]
        rolarAte(campoValor, em: app)
        XCTAssertTrue(campoValor.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(campoPosicoes.waitForExistence(timeout: Espera.aparecer))
        XCTAssertGreaterThan(campoPosicoes.frame.width, 150, "Campo de posições deve ter largura útil em coluna no tamanho XXXL")

        let dpInicio = app.descendants(matching: .any)["datepicker-inicio"]
        rolarAte(dpInicio, em: app)
        XCTAssertTrue(dpInicio.waitForExistence(timeout: Espera.aparecer), "Campo Início deve existir")
        XCTAssertTrue(dpInicio.isHittable, "Campo Início deve ser tocável em AX5")

        let dpFim = app.descendants(matching: .any)["datepicker-fim"]
        rolarAte(dpFim, em: app)
        XCTAssertTrue(dpFim.waitForExistence(timeout: Espera.aparecer), "Campo Fim deve existir")
        XCTAssertTrue(dpFim.isHittable, "Campo Fim deve ser tocável em AX5")

        rolarAte(campoValor, em: app)
        salvarCaptura("03-publicar-vaga-xxxl")
    }

    /// R8b, item 9b: em AX5, arrastar a tela do Estúdio pelo meio não pode mudar início nem término (roda dentro da rolagem
    /// giraria com o dedo). O seletor do Estúdio abre numa camada própria, fora da rolagem; o teste fixa isso.
    func testEmAX5RolarPeloCentroNaoMudaNenhumHorario() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let inicio = app.descendants(matching: .any)["datepicker-inicio"]
        let fim = app.descendants(matching: .any)["datepicker-fim"]
        rolarAte(inicio, em: app)
        XCTAssertTrue(inicio.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(fim.waitForExistence(timeout: Espera.aparecer))
        func leitura() -> [String] {
            [inicio, fim].map { "\($0.label)|\(String(describing: $0.value ?? ""))" }
        }
        let antes = leitura()

        let janela = app.windows.firstMatch
        let alto = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        let baixo = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
        for _ in 0..<4 { alto.press(forDuration: 0.05, thenDragTo: baixo) }
        for _ in 0..<4 { baixo.press(forDuration: 0.05, thenDragTo: alto) }

        XCTAssertEqual(app.pickerWheels.count, 0, "nenhuma roda solta na rolagem do Estúdio em AX5")
        XCTAssertEqual(leitura(), antes, "rolar pelo centro não muda o início nem o término")
    }

    /// Etapa "Valor" com a letra do sistema no máximo: tudo dentro da largura da tela, e a vaga sai com o valor escolhido.
    /// O caso que pesa é o iPhone SE; em tela maior o teste também vale.
    func testEtapaValorComALetraMaximaCabeNaTelaEPublica() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let antes = vagas(app).count
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let responsavel = app.textFields["responsavel-local-campo"]
        rolarAte(responsavel, em: app)
        substituirTexto(responsavel, por: "Marina")
        fecharTeclado(app)

        rolarAte(app.buttons["preset-valor-100"], em: app)
        salvarCaptura("etapa-valor-letra-maxima-topo")
        ajustarValorPorTurno(app, para: 160)
        let mais = app.buttons["posicoes-vaga-mais"]
        rolarAte(mais, em: app)
        salvarCaptura("etapa-valor-letra-maxima-meio")

        let janela = app.windows.firstMatch.frame
        let total = app.descendants(matching: .any).matching(identifier: "total-vaga-calculado").firstMatch
        let doValor = [100, 120, 140, 160, 200].map { app.buttons["preset-valor-\($0)"] }
        for elemento in doValor + [app.sliders["valor-vaga-campo"], app.buttons["posicoes-vaga-menos"], mais, total] {
            XCTAssertTrue(elemento.exists, "\(elemento)")
            XCTAssertGreaterThanOrEqual(elemento.frame.minX, janela.minX, "\(elemento.label) sai pela esquerda")
            XCTAssertLessThanOrEqual(elemento.frame.maxX, janela.maxX, "\(elemento.label) sai pela direita")
        }
        rolarAte(total, em: app)
        salvarCaptura("etapa-valor-letra-maxima-fim")

        tocar(app.buttons["publicar-vaga-botao"])
        concluirCelebracao(app)
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 10))
        expectation(for: NSPredicate(format: "count == %d", antes + 1), evaluatedWith: vagas(app))
        waitForExpectations(timeout: 10)
    }

    func testCapturaPublicarVagaFimAcompanhaInicioPadrao() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST", "-FRILA_PUBLICAR_INICIO_EM_HORAS", "30"])

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        tocar(app.buttons["publicar-vaga-entrada"])

        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        let dpInicio = app.descendants(matching: .any)["datepicker-inicio"]
        let dpFim = app.descendants(matching: .any)["datepicker-fim"]
        rolarAte(dpInicio, em: app)
        XCTAssertTrue(dpInicio.waitForExistence(timeout: 5))
        XCTAssertTrue(dpFim.waitForExistence(timeout: 5))

        salvarCaptura("06-publicar-vaga-fim-acompanha-inicio-padrao")
    }

    func testCapturasPublicarVagaUX02() {
        let app = abrir()

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        salvarCaptura("01-minhas-vagas-vizinha-padrao")

        let entrada = app.buttons["publicar-vaga-entrada"]
        tocar(entrada)

        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 10))

        let valor = app.sliders["valor-vaga-campo"]
        rolarAte(valor, em: app)
        ajustarValorPorTurno(app, para: 160)

        // O contador de vagas do Estúdio: botões de menos e mais em volta do número.
        let mais = app.buttons["posicoes-vaga-mais"]
        rolarAte(mais, em: app)
        XCTAssertTrue(mais.waitForExistence(timeout: 5))
        XCTAssertEqual(mais.label, "Adicionar uma vaga")
        let contador = app.descendants(matching: .any)["posicoes-vaga-campo"]
        XCTAssertTrue(contador.label.hasPrefix("1"), contador.label)
        tocar(mais)
        XCTAssertTrue(contador.label.hasPrefix("2"), contador.label)

        // O bloco do total combina os textos: o primeiro elemento com o identificador é o bloco inteiro.
        // O preço composto (`FrilaPriceTag`) chega como elemento "outro", e não como `StaticText`.
        let totalCalculado = app.descendants(matching: .any).matching(identifier: "total-vaga-calculado").firstMatch
        rolarAte(totalCalculado, em: app)
        XCTAssertTrue(totalCalculado.waitForExistence(timeout: 5))
        XCTAssertTrue(totalCalculado.label.contains("320"), totalCalculado.label)

        salvarCaptura("02-publicar-vaga-padrao")
    }

    /// Capturas do Publicar incompleto (P-083, itens 1 e 5): o aviso, "Quem recebe" marcado e "Escolha um valor"
    /// no lugar de R$ 0,00. Padrão e AX5; as imagens vão para `FRILA_CAPTURAS_DIR`.
    private func capturarPublicarIncompleto(_ sufixo: String, extras: [String] = []) {
        let app = abrir(extras)
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        salvarCaptura("g1-\(sufixo)-0-valor-sem-marca")

        let botaoPublicar = app.buttons["publicar-vaga-botao"]
        rolarAte(botaoPublicar, em: app)
        tocar(botaoPublicar)
        XCTAssertTrue(app.alerts.firstMatch.staticTexts["Confira os campos indicados."].waitForExistence(timeout: 5))
        salvarCaptura("g1-\(sufixo)-1-aviso")
        app.alerts.firstMatch.buttons["OK"].tap()

        let total = app.descendants(matching: .any).matching(identifier: "total-vaga-calculado").firstMatch
        rolarAte(total, em: app)
        salvarCaptura("g1-\(sufixo)-3-valor-marcado")
    }

    /// Só "Quem recebe" faltando (o roteiro de teste preenche o resto e este teste apaga o responsável):
    /// Publicar diz "Confira os campos indicados." e leva à etapa do Turno, com o campo marcado.
    private func capturarQuemRecebeMarcado(_ sufixo: String, extras: [String] = []) {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST"] + extras)
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let responsavel = app.textFields["responsavel-local-campo"]
        rolarAte(responsavel, em: app)
        responsavel.tap()
        let atual = (responsavel.value as? String) ?? ""
        responsavel.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: atual.count))
        fecharTeclado(app)

        let botaoPublicar = app.buttons["publicar-vaga-botao"]
        rolarAte(botaoPublicar, em: app)
        tocar(botaoPublicar)
        XCTAssertTrue(app.alerts.firstMatch.staticTexts["Confira os campos indicados."].waitForExistence(timeout: 5))
        app.alerts.firstMatch.buttons["OK"].tap()
        XCTAssertFalse(app.buttons["celebracao-concluir"].exists, "sem quem recebe a vaga não é publicada")
        rolarAte(responsavel, em: app)
        // Arrasto curto: o campo para sob o dock; sobe uns 20% da tela sem trocar de etapa.
        let janela = app.windows.firstMatch
        janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62))
            .press(forDuration: 0.1, thenDragTo: janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)))
        salvarCaptura("g1-\(sufixo)-2-quem-recebe-marcado")
    }

    func testCapturasDoPublicarIncompletoPadrao() {
        capturarPublicarIncompleto("padrao")
        capturarQuemRecebeMarcado("padrao")
    }

    func testCapturasDoPublicarIncompletoAX5() {
        let ax5 = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        capturarPublicarIncompleto("ax5", extras: ax5)
    }

    /// Arrastar a folha "Vaga Publicada!" para baixo também leva à lista: a vaga já foi publicada, e o
    /// formulário não pode ficar aberto com a chance de publicar de novo (P-083, item 6).
    func testArrastarAFolhaDaVagaPublicadaTambemFechaOFormulario() {
        let app = abrir(["-FRILA_CADASTRO_UI_TEST"])
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        tocar(app.buttons["publicar-vaga-entrada"])

        preencherEPublicar(app)
        XCTAssertTrue(app.buttons["celebracao-concluir"].waitForExistence(timeout: 20))
        let janela = app.windows.firstMatch
        janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1))
            .press(forDuration: 0.1, thenDragTo: janela.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 3))
    }

    /// Com obrigatório faltando, Publicar não publica, diz "Confira os campos indicados." (a mesma mensagem
    /// do Android) e leva à primeira etapa incompleta (aqui a função, que o cenário não preenche).
    func testPublicarComObrigatorioFaltandoNaoPublicaEVoltaAEtapaIncompleta() {
        let app = abrir()

        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let antes = vagas(app).count
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let botaoPublicar = app.buttons["publicar-vaga-botao"]
        rolarAte(botaoPublicar, em: app)
        tocar(botaoPublicar)

        XCTAssertFalse(app.buttons["celebracao-concluir"].waitForExistence(timeout: 3), "sem função a vaga não é publicada")
        let aviso = app.alerts.firstMatch.staticTexts["Confira os campos indicados."]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "Publicar incompleto explica o que aconteceu")
        app.alerts.firstMatch.buttons["OK"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].exists)
        let etapa = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Publicar vaga, etapa 1 de 3")).firstMatch
        XCTAssertTrue(etapa.waitForExistence(timeout: 5), "a barra volta à etapa da vaga, a primeira incompleta")
        salvarCaptura("01-etapa-incompleta")

        tocar(app.buttons["cancelar-publicacao"])
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(vagas(app).count, antes)
    }

    /// A função escolhida pela roleta da origem, sem o roteiro de teste preencher nada (Loki, #498).
    /// Também é a prova de que a etapa incompleta volta ao normal ao preencher: sem função, Publicar
    /// fica na etapa 1; com função, valor e responsável, a mesma vaga publica (o estúdio não escreve
    /// aviso por campo, a barra de etapas faz esse papel).
    func testEscolherFuncaoNaRoletaDestravaAPublicacao() {
        let app = abrir()
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        let antes = vagas(app).count
        tocar(app.buttons["publicar-vaga-entrada"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let botaoPublicar = app.buttons["publicar-vaga-botao"]
        rolarAte(botaoPublicar, em: app)
        tocar(botaoPublicar)
        XCTAssertFalse(app.buttons["celebracao-concluir"].waitForExistence(timeout: 3), "sem função a vaga não é publicada")
        // O aviso "Confira os campos indicados." cobre a tela até o OK.
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        app.alerts.firstMatch.buttons["OK"].tap()
        let etapaUm = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Publicar vaga, etapa 1 de 3")).firstMatch
        XCTAssertTrue(etapaUm.waitForExistence(timeout: 5), "a barra volta à etapa da vaga, a primeira incompleta")

        // A categoria fica como está (nenhuma escolhida): a roleta de função lista o catálogo inteiro.
        let categoria = app.descendants(matching: .any)["categoria-vaga-picker"]
        rolarAte(categoria, em: app)
        XCTAssertTrue(categoria.exists, "o campo fechado da categoria deve estar na tela")

        // Função: a linha 0 é o espaço neutro ("Nenhuma função"); o toque na linha de baixo gira
        // uma posição e confirma a primeira função da lista. O toque que abre a roleta pode cair
        // no ciclo de recolhimento de um toque anterior (coordenador de toque fora), daí a repetição.
        let funcao = app.descendants(matching: .any)["funcao-vaga-picker"]
        let roletaFuncao = app.descendants(matching: .any)["funcao-vaga-roleta"]
        for _ in 0..<3 where !roletaFuncao.exists {
            tocar(funcao)
            _ = roletaFuncao.waitForExistence(timeout: 3)
        }
        XCTAssertTrue(roletaFuncao.waitForExistence(timeout: Espera.aparecer), "a roleta de função deve abrir")
        roletaFuncao.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).tap()
        let escolheu = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "NOT (value IN %@)", ["Nenhuma função", "Nenhum selecionado", ""]),
            object: roletaFuncao
        )
        XCTAssertEqual(XCTWaiter.wait(for: [escolheu], timeout: 5), .completed, "a roleta deveria parar numa função: \(roletaFuncao.value ?? "nil")")
        let escolhida = roletaFuncao.value as? String ?? ""
        tocar(app.buttons["Recolher função"])
        XCTAssertTrue(funcao.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(funcao.label.contains(escolhida), "campo fechado: \(funcao.label); escolhida: \(escolhida)")

        let responsavel = app.textFields["responsavel-local-campo"]
        rolarAte(responsavel, em: app)
        substituirTexto(responsavel, por: "Marina")
        ajustarValorPorTurno(app, para: 160)

        rolarAte(botaoPublicar, em: app)
        tocar(botaoPublicar)
        concluirCelebracao(app)
        XCTAssertTrue(vagas(app).firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(vagas(app).count, antes + 1)
    }

    private func salvarCaptura(_ nome: String) {
        let captura = XCUIScreen.main.screenshot()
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

    /// Rolagem até o elemento: fecha o teclado (ele cobre o que está embaixo) e usa a rolagem
    /// comum dos testes, que respeita o alinhamento por seção do Estúdio.
    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication) {
        fecharTeclado(app)
        trazerParaAJanela(elemento, em: app)
    }
}

