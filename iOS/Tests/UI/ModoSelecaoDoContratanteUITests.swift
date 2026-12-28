import XCTest

/// O modo seleção do lado de quem contrata (#10), no dublê: a casa vê os candidatos com perfil e
/// reputação, escolhe com confirmação e vê quem ficou com a posição. Os candidatos e a vaga são os
/// de `candidatos.json` e de `vaga.json`.
@MainActor
final class ModoSelecaoDoContratanteUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"
    private let vagaID = "40000000-0000-0000-0000-000000000001"
    private let ana = "70000000-0000-0000-0000-000000000001"
    private let bruno = "70000000-0000-0000-0000-000000000002"
    private let carla = "70000000-0000-0000-0000-000000000003"

    private func abrir(_ argumentos: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        return app
    }

    /// Abre Minhas vagas no cenário e entra no detalhe da vaga de seleção.
    private func abrirVaga(cenario: String, extras: [String] = []) -> XCUIApplication {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", cenario] + extras)
        let vaga = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(vaga.waitForExistence(timeout: 15))
        abrirDetalhe(de: vaga, em: app)
        return app
    }

    /// Toca no cartão e espera o detalhe abrir. Com a máquina sob carga, o toque pode cair no meio
    /// de uma atualização da lista e se perder: se o detalhe não abriu, toca de novo, uma vez.
    private func abrirDetalhe(de cartao: XCUIElement, em app: XCUIApplication) {
        let detalhe = app.descendants(matching: .any)["detalhe-vaga-contratante"]
        cartao.tap()
        if !detalhe.waitForExistence(timeout: 10), cartao.exists, cartao.isHittable { cartao.tap() }
        XCTAssertTrue(detalhe.waitForExistence(timeout: 10), "o detalhe da vaga não abriu")
    }

    /// Rola até o elemento ficar longe da barra de navegação e da borda de baixo, para o toque não
    /// cair fora dele. Sobe ou desce, conforme o lado em que ele está.
    private func rolarAte(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 10) {
        let janela = app.windows.firstMatch.frame
        for _ in 0..<tentativas {
            guard elemento.exists else {
                app.swipeUp()
                continue
            }
            let quadro = elemento.frame
            if elemento.isHittable {
                if quadro.midY >= 100 && quadro.midY <= (janela.height - 40) { return }
                if quadro.minY >= 100 && quadro.maxY <= (janela.height - 30) { return }
            }
            if quadro.minY < 100 {
                app.swipeDown()
            } else {
                app.swipeUp()
            }
        }
    }

    /// A vaga segue aberta e a lista esvazia porque a casa confirmou quem havia: houve candidato, e o
    /// vazio não pode dizer o contrário, nem na hora nem ao reabrir a vaga.
    func testDepoisDeConfirmarOUltimoCandidatoOVazioNaoDizQueNinguemSeCandidatou() {
        let app = abrirVaga(cenario: "selecao-ultimo-candidato")

        let escolher = app.buttons["escolher-candidato-\(ana)"]
        XCTAssertTrue(escolher.waitForExistence(timeout: 10))
        rolarAte(escolher, em: app)
        escolher.tap()
        let pergunta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        pergunta.buttons["confirmar-escolha-botao"].firstMatch.tap()

        let resultado = app.descendants(matching: .any)["resultado-da-escolha"]
        XCTAssertTrue(resultado.waitForExistence(timeout: 10))
        XCTAssertEqual(resultado.label, "Você confirmou Ana Cunha.")
        conferirOVazioNeutro(em: app)

        app.navigationBars.buttons.element(boundBy: 0).tap()
        let cartao = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 5))
        abrirDetalhe(de: cartao, em: app)
        conferirOVazioNeutro(em: app)
    }

    private func conferirOVazioNeutro(em app: XCUIApplication) {
        func comTexto(_ texto: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", texto)).firstMatch
        }
        XCTAssertTrue(comTexto("Nenhum candidato esperando agora").waitForExistence(timeout: 10))
        XCTAssertFalse(comTexto("Ninguém se candidatou").exists)
        XCTAssertTrue(comTexto("Toque em Atualizar candidatos.").exists)
        XCTAssertFalse(comTexto("assim que se candidatarem").exists, "o vazio não promete candidatos")
    }

    // MARK: Critério 1

    func testEscolherUmCandidatoConfirmaSoEleELiberaOsOutros() {
        let app = abrir(["-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "selecao-com-candidatos"])

        // A lista de Minhas vagas já diz que a vaga é de seleção e quantos esperam a escolha.
        let cartao = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 15))
        XCTAssertTrue(cartao.label.contains("Modo seleção"), cartao.label)
        XCTAssertTrue(cartao.label.contains("4 candidatos aguardando sua escolha"), cartao.label)
        XCTAssertTrue(cartao.label.contains("0 de 1 confirmada"), cartao.label)
        abrirDetalhe(de: cartao, em: app)

        // Quatro candidatos, cada um com a reputação e o denominador; sem histórico diz que não há.
        XCTAssertTrue(app.descendants(matching: .any)["candidatos-da-vaga"].waitForExistence(timeout: 10))
        let dadosDoBruno = app.descendants(matching: .any)["dados-do-candidato-\(bruno)"]
        XCTAssertTrue(dadosDoBruno.waitForExistence(timeout: 10))
        XCTAssertTrue(dadosDoBruno.label.contains("Bruno Tavares"), dadosDoBruno.label)
        XCTAssertTrue(dadosDoBruno.label.contains("10 de 12 chamariam de novo"), dadosDoBruno.label)
        XCTAssertTrue(dadosDoBruno.label.contains("Compareceu a 18 de 20 turnos"), dadosDoBruno.label)
        XCTAssertTrue(app.descendants(matching: .any)["dados-do-candidato-\(ana)"].label.contains("7 de 7 chamariam de novo"))
        let dadosDaCarla = app.descendants(matching: .any)["dados-do-candidato-\(carla)"]
        rolarAte(dadosDaCarla, em: app)
        XCTAssertTrue(dadosDaCarla.label.contains("Sem histórico"), dadosDaCarla.label)

        // O perfil público do candidato abre a partir da lista.
        let perfil = app.buttons["perfil-do-candidato-\(bruno)"]
        rolarAte(perfil, em: app)
        XCTAssertEqual(perfil.label, "Ver perfil público de Bruno Tavares")
        perfil.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-contratante"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["10 de 12 chamariam de novo"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()

        // Escolher pergunta antes; cancelar não escolhe ninguém.
        let escolher = app.buttons["escolher-candidato-\(bruno)"]
        XCTAssertTrue(escolher.waitForExistence(timeout: 5))
        rolarAte(escolher, em: app)
        XCTAssertEqual(escolher.label, "Escolher Bruno Tavares")
        escolher.tap()
        let pergunta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        let aviso = pergunta.staticTexts.element(boundBy: 1).label
        XCTAssertTrue(aviso.contains("Você vai confirmar Bruno Tavares nesta vaga"), aviso)
        XCTAssertTrue(aviso.contains("É a última posição: os outros candidatos serão avisados"), aviso)
        pergunta.buttons["cancelar-escolha-botao"].firstMatch.tap()
        XCTAssertTrue(escolher.waitForExistence(timeout: 5))
        XCTAssertFalse(app.descendants(matching: .any)["resultado-da-escolha"].exists)

        escolher.tap()
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        pergunta.buttons["confirmar-escolha-botao"].firstMatch.tap()

        // Só ele foi confirmado: a lista de candidatos some, e a posição mostra quem ficou.
        let resultado = app.descendants(matching: .any)["resultado-da-escolha"]
        XCTAssertTrue(resultado.waitForExistence(timeout: 10))
        XCTAssertTrue(resultado.label.contains("Você confirmou Bruno Tavares. Os outros candidatos foram avisados"), resultado.label)
        XCTAssertTrue(resultado.label.contains("Os outros candidatos foram avisados"), resultado.label)
        XCTAssertTrue(app.descendants(matching: .any)["selecao-concluida"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["escolher-candidato-\(bruno)"].exists)
        XCTAssertFalse(app.buttons["escolher-candidato-\(ana)"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["dados-do-candidato-\(carla)"].exists)
        XCTAssertTrue(app.staticTexts["Vaga preenchida"].exists)
        XCTAssertTrue(app.staticTexts["Bruno Tavares"].exists)
        XCTAssertFalse(app.buttons["Ver contato liberado"].exists)

        // De volta à lista, o cartão mostra o confirmado e que a seleção terminou.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(cartao.waitForExistence(timeout: 5))
        XCTAssertTrue(cartao.label.contains("1 de 1 confirmada"), cartao.label)
        XCTAssertTrue(cartao.label.contains("Bruno Tavares"), cartao.label)
        XCTAssertTrue(cartao.label.contains("seleção concluída"), cartao.label)
    }

    // MARK: Critério 4

    func testEscolhaQuePerdeACorridaExplicaERecarrega() {
        let app = abrirVaga(cenario: "escolha-perde-corrida")

        let escolher = app.buttons["escolher-candidato-\(ana)"]
        XCTAssertTrue(escolher.waitForExistence(timeout: 10))
        rolarAte(escolher, em: app)
        escolher.tap()
        let pergunta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        pergunta.buttons["confirmar-escolha-botao"].firstMatch.tap()

        // Outro membro da casa chegou antes: a tela explica e já mostra quem ficou com a posição.
        let falha = app.descendants(matching: .any)["falha-da-escolha"]
        XCTAssertTrue(falha.waitForExistence(timeout: 10))
        XCTAssertEqual(falha.label, "Erro: Outra pessoa da sua equipe preencheu a última posição antes. Atualizamos a lista.")
        XCTAssertFalse(app.descendants(matching: .any)["resultado-da-escolha"].exists)
        XCTAssertFalse(app.buttons["escolher-candidato-\(ana)"].exists)
        XCTAssertFalse(app.buttons["escolher-candidato-\(carla)"].exists)
        XCTAssertTrue(app.staticTexts["Vaga preenchida"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Bruno Tavares"].exists)
        XCTAssertFalse(app.staticTexts["Ana Cunha"].exists)
    }

    func testAvisoDeFalhaNaEscolhaFicaVisivelEmAX5() {
        let app = abrirVaga(cenario: "escolha-perde-corrida", extras: ["-UIPreferredContentSizeCategoryName", Self.ax5])

        let escolher = app.buttons["escolher-candidato-\(ana)"]
        XCTAssertTrue(escolher.waitForExistence(timeout: 10))
        rolarAte(escolher, em: app)
        escolher.tap()
        let pergunta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        pergunta.buttons["confirmar-escolha-botao"].firstMatch.tap()

        let falha = app.descendants(matching: .any)["falha-da-escolha"]
        XCTAssertTrue(falha.waitForExistence(timeout: 10))

        let tela = app.windows.firstMatch.frame
        let visivel = NSPredicate { _, _ in
            falha.isHittable && falha.frame.minY >= 0 && falha.frame.minY < tela.height - 80
        }
        let expectativa = expectation(for: visivel, evaluatedWith: falha)
        let resultado = XCTWaiter.wait(for: [expectativa], timeout: 5)
        XCTAssertEqual(
            resultado,
            .completed,
            "aviso de falha fora da vista em AX5: frame=\(falha.frame), tela=\(tela), isHittable=\(falha.isHittable)"
        )
    }

    // MARK: Critério 2, do lado da casa

    func testSelecaoQueFechouSemEscolhaAbrePeloAvisoEDizOQueAconteceu() {
        // O aviso `selecao_encerrada` (tipo 18) leva a casa à vaga, como os outros avisos de vaga.
        let app = abrir([
            "-FRILA_ABRIR_MINHAS_VAGAS", "-FRILA_SCENARIO", "selecao-encerrada-sem-escolha",
            "-FRILA_AVISO", "selecao_encerrada", "-FRILA_AVISO_ID", vagaID,
        ])

        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: 15))
        let fechada = app.descendants(matching: .any)["selecao-fechada-sem-escolha"]
        XCTAssertTrue(fechada.waitForExistence(timeout: 10))
        XCTAssertEqual(fechada.label, "Alerta: A seleção fechou 24 horas antes do início sem nenhuma escolha. Os candidatos foram avisados e liberados.")
        XCTAssertFalse(app.buttons["escolher-candidato-\(ana)"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["dados-do-candidato-\(ana)"].exists)
        XCTAssertTrue(app.staticTexts["Encerrada, ninguém aceitou"].exists)
        XCTAssertTrue(app.staticTexts["Posição fechada sem escolha"].exists)
        // A vaga fechada pode ser publicada de novo, com outra data.
        XCTAssertTrue(app.buttons["republicar-detalhe-vaga-\(vagaID)"].exists)

        app.navigationBars.buttons.element(boundBy: 0).tap()
        let cartao = app.buttons["vaga-contratante-\(vagaID)"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Encerradas"].exists)
        XCTAssertTrue(cartao.label.contains("fechou sem escolha"), cartao.label)
    }

    // MARK: D7: selo "da sua equipe"

    func testSeloDaSuaEquipeMarcaSoQuemEDaEquipeENaoReordenaOsCandidatos() {
        let app = abrirVaga(cenario: "selecao-com-candidato-da-equipe")

        // Bruno está na equipe de confiança da casa: o selo tem texto, e fica junto do nome.
        XCTAssertTrue(app.descendants(matching: .any)["candidatos-da-vaga"].waitForExistence(timeout: 10))
        let dadosDaAna = app.descendants(matching: .any)["dados-do-candidato-\(ana)"]
        let dadosDoBruno = app.descendants(matching: .any)["dados-do-candidato-\(bruno)"]
        XCTAssertTrue(dadosDoBruno.waitForExistence(timeout: 10))
        XCTAssertTrue(dadosDoBruno.label.contains("Da sua equipe"), dadosDoBruno.label)
        XCTAssertFalse(dadosDaAna.label.contains("Da sua equipe"), dadosDaAna.label)
        rolarAte(app.descendants(matching: .any)["dados-do-candidato-\(carla)"], em: app)
        XCTAssertFalse(app.descendants(matching: .any)["dados-do-candidato-\(carla)"].label.contains("Da sua equipe"))

        // A ordem continua a de chegada: Ana, que chegou primeiro, fica acima de Bruno, que é da equipe.
        rolarAte(dadosDaAna, em: app)
        XCTAssertTrue(dadosDaAna.exists && dadosDoBruno.exists)
        XCTAssertLessThan(dadosDaAna.frame.minY, dadosDoBruno.frame.minY, "o selo não pode pôr Bruno antes de Ana")

        // O prazo de escolha está na tela (MS-RF02): 24 horas antes do início.
        let prazo = app.staticTexts["prazo-de-escolha"]
        rolarAte(prazo, em: app)
        XCTAssertTrue(prazo.exists)
        XCTAssertTrue(prazo.label.hasPrefix("Escolha até ") && prazo.label.hasSuffix(", quando a vaga fecha."), prazo.label)
    }

    // MARK: D6: lembrete da escolha

    func testLembreteDaSelecaoAbreOsCandidatosDaVagaPeloToqueNoPush() {
        // `selecao_lembrete` (0.2.38) pelo caminho inteiro do push: o roteador leva a casa à vaga.
        let app = abrir(["-FRILA_SCENARIO", "selecao-com-candidatos", "-FRILA_PUSH", "selecao_lembrete", "-FRILA_PUSH_ID", vagaID])

        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.descendants(matching: .any)["candidatos-da-vaga"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any)["dados-do-candidato-\(ana)"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["escolher-candidato-\(ana)"].exists, "o toque abre a lista; quem escolhe é a pessoa")
        XCTAssertFalse(app.descendants(matching: .any)["resultado-da-escolha"].exists)
    }

    func testLembreteDaSelecaoComAVagaJaFechadaExplicaEmVezDeListaVazia() {
        let app = abrir(["-FRILA_SCENARIO", "selecao-encerrada-sem-escolha", "-FRILA_PUSH", "selecao_lembrete", "-FRILA_PUSH_ID", vagaID])

        XCTAssertTrue(app.descendants(matching: .any)["detalhe-vaga-contratante"].waitForExistence(timeout: 15))
        let fechada = app.descendants(matching: .any)["selecao-fechada-sem-escolha"]
        XCTAssertTrue(fechada.waitForExistence(timeout: 10))
        XCTAssertTrue(fechada.label.hasPrefix("Alerta: A seleção fechou 24 horas antes do início sem nenhuma escolha."), fechada.label)
        XCTAssertFalse(app.descendants(matching: .any)["candidatos-vazio"].exists, "a vaga fechada explica, e não mostra lista vazia")
        XCTAssertFalse(app.buttons["escolher-candidato-\(ana)"].exists)
    }

    // MARK: Critério 3 e MS-RF01

    func testPublicarComMenosDe24HorasNaoOfereceASelecaoEPublicaEmUrgencia() {
        let app = abrir(["-FRILA_SCENARIO", "contratante-sem-estabelecimento", "-FRILA_CADASTRO_UI_TEST"])
        let continuar = app.buttons["continuar-cadastro"]
        XCTAssertTrue(continuar.waitForExistence(timeout: 15))
        continuar.tap()
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        // O formulário abre em urgência; o início padrão é daqui a 3 horas, então "Seleção" não aparece.
        let modo = app.descendants(matching: .any)["modo-vaga-picker"]
        rolarAte(modo, em: app)
        XCTAssertTrue(modo.exists)
        XCTAssertTrue(modo.buttons["Urgência"].isSelected)
        XCTAssertFalse(modo.buttons["Seleção"].exists, "com 24 horas ou menos a opção Seleção não é oferecida")
        let explicacao = app.staticTexts["modo-vaga-explicacao"]
        XCTAssertEqual(explicacao.label, "O primeiro profissional que aceitar é confirmado na hora.")
        let indisponivel = app.staticTexts["modo-selecao-indisponivel"]
        XCTAssertTrue(indisponivel.exists)
        XCTAssertEqual(indisponivel.label, "A seleção fica disponível para vagas que começam em mais de 24 horas.")
        XCTAssertFalse(app.staticTexts["prazo-de-escolha-publicacao"].exists)

        // A vaga em urgência é publicada, e o fluxo termina em Minhas vagas.
        let publicar = app.buttons["publicar-vaga-botao"]
        rolarAte(publicar, em: app)
        publicar.tap()
        concluirCelebracao(app)
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
    }

    func testPublicarEmSelecaoComMaisDe24HorasMostraOPrazoDeEscolhaEAvisaQuandoEleECurto() {
        // O início daqui a 30 horas: a seleção cabe, com 6 horas para escolher (D2).
        let app = abrir(["-FRILA_SCENARIO", "contratante-sem-estabelecimento", "-FRILA_CADASTRO_UI_TEST", "-FRILA_PUBLICAR_INICIO_EM_HORAS", "30"])
        let continuar = app.buttons["continuar-cadastro"]
        XCTAssertTrue(continuar.waitForExistence(timeout: 15))
        continuar.tap()
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let modo = app.descendants(matching: .any)["modo-vaga-picker"]
        rolarAte(modo, em: app)
        XCTAssertTrue(modo.buttons["Seleção"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["modo-selecao-indisponivel"].exists)
        modo.buttons["Seleção"].tap()
        XCTAssertTrue(modo.buttons["Seleção"].isSelected)
        let prazo = app.staticTexts["prazo-de-escolha-publicacao"]
        XCTAssertTrue(prazo.waitForExistence(timeout: 5))
        XCTAssertTrue(prazo.label.hasPrefix("Você terá até ") && prazo.label.hasSuffix(" para escolher. Depois disso a vaga fecha sozinha."), prazo.label)
        let curto = app.descendants(matching: .any)["prazo-de-escolha-curto"]
        XCTAssertTrue(curto.waitForExistence(timeout: 5))
        XCTAssertTrue(curto.label.contains("menos de 12 horas"), curto.label)

        // Publicada em seleção: Minhas vagas mostra o cartão como seleção, sem candidato ainda.
        let publicar = app.buttons["publicar-vaga-botao"]
        rolarAte(publicar, em: app)
        publicar.tap()
        concluirCelebracao(app)
        XCTAssertTrue(app.descendants(matching: .any)["minhas-vagas"].waitForExistence(timeout: 15))
        let cartao = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Modo seleção")).firstMatch
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        XCTAssertTrue(cartao.label.contains("nenhum candidato ainda"), cartao.label)
    }

    // MARK: Acessibilidade

    func testCandidatosNoMaiorTamanhoDeLetraTemRotuloEAlvoMinimo() {
        let app = abrirVaga(cenario: "selecao-com-candidatos", extras: ["-UIPreferredContentSizeCategoryName", Self.ax5])
        let largura = app.windows.firstMatch.frame.width

        for (id, nome) in [(ana, "Ana Cunha"), (bruno, "Bruno Tavares")] {
            let dados = app.descendants(matching: .any)["dados-do-candidato-\(id)"]
            rolarAte(dados, em: app)
            XCTAssertTrue(dados.exists)
            XCTAssertTrue(dados.label.contains(nome), dados.label)
            XCTAssertLessThanOrEqual(dados.frame.maxX, largura, "os dados de \(nome) passaram da largura da tela")

            let perfil = app.buttons["perfil-do-candidato-\(id)"]
            if !perfil.isHittable { rolarAte(perfil, em: app) }
            XCTAssertTrue(perfil.isHittable)
            XCTAssertEqual(perfil.label, "Ver perfil público de \(nome)")
            XCTAssertAlvoMinimo(perfil.frame.height)

            let escolher = app.buttons["escolher-candidato-\(id)"]
            if !escolher.isHittable { rolarAte(escolher, em: app) }
            XCTAssertTrue(escolher.isHittable)
            XCTAssertEqual(escolher.label, "Escolher \(nome)")
            XCTAssertAlvoMinimo(escolher.frame.height)
            XCTAssertAlvoMinimo(escolher.frame.width)
            XCTAssertLessThanOrEqual(escolher.frame.maxX, largura)
        }

        // O alerta de confirmação cabe e responde no tamanho grande.
        let escolher = app.buttons["escolher-candidato-\(bruno)"]
        escolher.tap()
        let pergunta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(pergunta.waitForExistence(timeout: 5))
        XCTAssertTrue(pergunta.buttons["confirmar-escolha-botao"].firstMatch.isHittable)
        pergunta.buttons["cancelar-escolha-botao"].firstMatch.tap()
        XCTAssertTrue(escolher.waitForExistence(timeout: 5))
    }

    // MARK: I3 - Perfil rico e novos campos do candidato (CA1 e CA2)

    func testCartaoComPerfilRicoEMinimoPermitemAvaliarESelecionar() {
        let app = abrirVaga(cenario: "selecao-com-candidatos")

        // 1. Candidato com diária e duração preenchidas (Bruno Tavares):
        // vê a diária, duração e o detalhe autorizado do serviço (CA1).
        let servicosDoBruno = app.descendants(matching: .any)["servicos-do-candidato-\(bruno)"]
        rolarAte(servicosDoBruno, em: app)
        XCTAssertTrue(servicosDoBruno.waitForExistence(timeout: 10))
        XCTAssertTrue(servicosDoBruno.label.contains("por diária de 8 h"), servicosDoBruno.label)
        XCTAssertTrue(servicosDoBruno.label.contains("180"), servicosDoBruno.label)
        XCTAssertTrue(servicosDoBruno.label.contains("Uniforme próprio"), servicosDoBruno.label)

        // Também vê os campos novos: apresentação, cursos, idiomas
        let apresentacaoDoBruno = app.descendants(matching: .any)["apresentacao-do-candidato-\(bruno)"]
        XCTAssertTrue(apresentacaoDoBruno.exists)
        XCTAssertTrue(apresentacaoDoBruno.label.contains("Garçom e bartender há mais de 5 anos"))

        let cursosDoBruno = app.descendants(matching: .any)["cursos-do-candidato-\(bruno)"]
        XCTAssertTrue(cursosDoBruno.exists)
        XCTAssertTrue(cursosDoBruno.label.contains("Boas práticas de manipulação de alimentos"))

        // Abre o perfil público de Bruno e vê os blocos ricos na tela de perfil público
        let perfilDoBruno = app.buttons["perfil-do-candidato-\(bruno)"]
        rolarAte(perfilDoBruno, em: app)
        perfilDoBruno.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-contratante"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-servicos"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-sobre-mim"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-cursos"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()

        // 2. Candidato sem foto ou apresentação (Carla Menezes, CA2):
        // abre cartão e perfil, continua podendo avaliar e selecionar sem tela quebrada
        let dadosDaCarla = app.descendants(matching: .any)["dados-do-candidato-\(carla)"]
        rolarAte(dadosDaCarla, em: app)
        XCTAssertTrue(dadosDaCarla.waitForExistence(timeout: 5))
        XCTAssertFalse(app.descendants(matching: .any)["servicos-do-candidato-\(carla)"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["apresentacao-do-candidato-\(carla)"].exists)

        let perfilDaCarla = app.buttons["perfil-do-candidato-\(carla)"]
        rolarAte(perfilDaCarla, em: app)
        perfilDaCarla.tap()
        XCTAssertTrue(app.descendants(matching: .any)["perfil-publico-contratante"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.descendants(matching: .any)["perfil-publico-servicos"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["perfil-publico-sobre-mim"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()

        // Seleciona Carla com sucesso, provando que o fluxo não quebra
        let escolherCarla = app.buttons["escolher-candidato-\(carla)"]
        rolarAte(escolherCarla, em: app)
        XCTAssertTrue(escolherCarla.waitForExistence(timeout: 5))
        escolherCarla.tap()
        let alerta = app.alerts["Confirmar a escolha?"]
        XCTAssertTrue(alerta.waitForExistence(timeout: 5))
        alerta.buttons["confirmar-escolha-botao"].firstMatch.tap()

        let resultado = app.descendants(matching: .any)["resultado-da-escolha"]
        XCTAssertTrue(resultado.waitForExistence(timeout: 10))
        XCTAssertTrue(resultado.label.contains("Você confirmou Carla Menezes"))
    }
}
