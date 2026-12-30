import XCTest
import UIKit

/// Testes de interface para os achados de acessibilidade corrigidos na entrada e no profissional (#139).
/// Cada controle possui alvo mínimo de 44x44 pt no tamanho padrão; em XXXL, cartão de vaga e filtros
/// permanecem tocáveis e dentro da largura da tela.
@MainActor
final class AcessibilidadeDoProfissionalUITests: XCTestCase {
    private static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"

    // MARK: - 1. Entrada e Cadastro

    func testEntradaECadastroAlvosERotulos() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_ENTRADA", "-FRILA_SCENARIO", "primeiro-acesso"]
        app.launch()

        // 1. TelaEntradaComSenha -> Criar conta -> TelaEntrada: rotulo do email deve ser "E-mail"
        abrirCriarContaPelaEntrada(app)
        let email = app.textFields["entrada-email"]
        XCTAssertTrue(email.waitForExistence(timeout: 10))
        XCTAssertEqual(email.label, "E-mail")
        email.tap()
        email.digitarEEsperar("novo@frila.app")
        tocarFechandoTeclado(app.buttons["entrada-receber-codigo"], em: app)

        // 2. TelaCodigo: campo de codigo
        let codigo = app.textFields["Código de acesso"]
        XCTAssertTrue(codigo.waitForExistence(timeout: 10))
        codigo.tap()
        codigo.typeText("123456")
        if app.buttons["codigo-entrar"].waitForExistence(timeout: 2) {
            app.buttons["codigo-entrar"].tap()
        }

        // 2b. TelaDefinirSenha obrigatoria apos OTP de cadastro
        definirSenhaObrigatoria(app)

        // 3. TelaCadastro: checkbox de termos com alvos >= 44x44 pt
        let termos = app.buttons["cadastro-termos"]
        XCTAssertTrue(termos.waitForExistence(timeout: 10))
        // Com o rodapé ancorado do redesign, os termos nascem atrás do botão "Continuar": o XCTest os dá como
        // tocáveis, mas o toque cairia no rodapé. Arrasta o conteúdo (pelo meio da tela, que o rodapé fixo não rola)
        // até a caixa ficar inteira acima do botão.
        let continuar = app.buttons["cadastro-continuar"]
        XCTAssertTrue(continuar.waitForExistence(timeout: Espera.aparecer))
        for _ in 0..<4 where !termos.isHittable || termos.frame.maxY > continuar.frame.minY {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)))
        }
        XCTAssertLessThanOrEqual(termos.frame.maxY, continuar.frame.minY, "a caixa dos Termos deve ficar acima do rodapé")
        XCTAssertAlvoMinimo(termos.frame.width)
        XCTAssertAlvoMinimo(termos.frame.height)
        XCTAssertTrue(termos.isHittable)

        // Alterna opcao pelo toque
        tocarFechandoTeclado(termos, em: app)
        XCTAssertTrue(termos.isSelected)
    }

    // MARK: - 2. Vagas e Filtros (Tamanho Padrão)

    func testVagasEFiltrosAlvosNoTamanhoPadrao() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success"]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))

        let filtroFuncao = app.descendants(matching: .any)["filtro-funcao"]
        XCTAssertTrue(filtroFuncao.waitForExistence(timeout: Espera.aparecer))
        XCTAssertAlvoMinimo(filtroFuncao.frame.height)

        let filtroData = app.descendants(matching: .any)["filtro-data"]
        XCTAssertTrue(filtroData.waitForExistence(timeout: Espera.aparecer))
        XCTAssertAlvoMinimo(filtroData.frame.height)

        let filtroDistancia = app.descendants(matching: .any)["filtro-distancia"]
        XCTAssertTrue(filtroDistancia.waitForExistence(timeout: Espera.aparecer))
        XCTAssertAlvoMinimo(filtroDistancia.frame.height)

        let primeira = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        XCTAssertTrue(primeira.waitForExistence(timeout: 10))
        XCTAssertTrue(primeira.isHittable)
    }

    // MARK: - 3. Vagas e Filtros (XXXL)

    func testVagasEFiltrosEmTamanhoXXXL() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-UIPreferredContentSizeCategoryName", Self.ax5]
        app.launch()

        XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
        let larguraTela = app.windows.firstMatch.frame.width

        let filtroFuncao = app.descendants(matching: .any)["filtro-funcao"]
        XCTAssertTrue(filtroFuncao.waitForExistence(timeout: 10))
        XCTAssertTrue(filtroFuncao.isHittable)
        XCTAssertLessThanOrEqual(filtroFuncao.frame.maxX, larguraTela)

        let filtroData = app.descendants(matching: .any)["filtro-data"]
        XCTAssertTrue(filtroData.waitForExistence(timeout: 10))
        XCTAssertTrue(filtroData.isHittable)
        XCTAssertLessThanOrEqual(filtroData.frame.maxX, larguraTela)

        let filtroDistancia = app.descendants(matching: .any)["filtro-distancia"]
        XCTAssertTrue(filtroDistancia.waitForExistence(timeout: 10))
        XCTAssertTrue(filtroDistancia.isHittable)
        XCTAssertLessThanOrEqual(filtroDistancia.frame.maxX, larguraTela)

        let primeira = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'vaga-'")).firstMatch
        XCTAssertTrue(primeira.waitForExistence(timeout: 10))
        // Onde o cartão cabe (tela mais alta que a do iPhone de 4,7 pol.), ele segue tocável sem rolar e menor que a tela.
        let alturaTela = app.windows.firstMatch.frame.height
        print("MEDIDA cartão da vaga em AX5: tela=\(alturaTela) cartão=\(primeira.frame.height)")
        if alturaTela > 667 {
            XCTAssertTrue(primeira.isHittable, "O cartão da vaga deve continuar tocável em XXXL")
            XCTAssertLessThan(primeira.frame.height, alturaTela, "A altura do cartão não deve exceder a altura da tela")
        }
        // Na tela pequena os filtros tomam a primeira tela e o cartão passa da altura dela: rola até ele e toca na parte à
        // vista, como a pessoa faz.
        let topo = app.navigationBars.firstMatch.frame.maxY
        let base = app.tabBars.firstMatch.frame.minY
        for _ in 0..<8 where primeira.frame.minY > base - 160 { app.swipeUp(velocity: .slow) }
        XCTAssertLessThanOrEqual(primeira.frame.minY, base - 160, "o cartão vem à vista rolando")
        XCTAssertLessThanOrEqual(primeira.frame.maxX, larguraTela, "o cartão cabe na largura")
        let visivel = (max(primeira.frame.minY, topo) + min(primeira.frame.maxY, base)) / 2
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: primeira.frame.midX, dy: visivel)).tap()
        XCTAssertTrue(app.descendants(matching: .any)["tela-detalhe-vaga"].waitForExistence(timeout: 10), "o toque no cartão abre a vaga")
    }

    // MARK: - 4. Detalhe da Vaga

    func testDetalheDaVagaAlvosSemDenunciarBloquear() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001"]
        app.launch()

        // Denunciar e Bloquear moram só no perfil do estabelecimento (decisão de 30/10/2026).
        XCTAssertFalse(app.buttons["denunciar"].exists)
        XCTAssertFalse(app.buttons["bloquear"].exists)

        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: 10))
        XCTAssertAlvoMinimo(candidatar.frame.height)
    }

    func testDetalheDaVagaEmTamanhoXXXL() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001", "-UIPreferredContentSizeCategoryName", Self.ax5]
        app.launch()

        let candidatar = app.buttons["candidatar"]
        if !candidatar.waitForExistence(timeout: 10) {
            XCTFail("DEBUG: \(app.debugDescription)")
            return
        }
        XCTAssertTrue(candidatar.isHittable, "A ação de candidatar deve ser tocável no rodapé em XXXL")
    }

    // MARK: - 5. Perfil Profissional

    func testPerfilProfissionalAlvosDeDisponibilidadeEAdicao() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        conferirDisponibilidade(ax5: false)
    }

    func testPerfilProfissionalSeletoresEmAX5() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        conferirDisponibilidade(ax5: true)
    }

    func testMeuPerfilContatosNoTamanhoPadrao() {
        conferirContatosDoPerfil(ax5: false)
    }

    func testMeuPerfilContatosEmAX5SemPartirValores() {
        conferirContatosDoPerfil(ax5: true)
    }

    /// A raiz da Conta (#652) empilha o rótulo acima do valor nos dois contatos, em qualquer tamanho de
    /// texto, e o valor quebra de linha em vez de rolar na horizontal (`ContatoCopiavel`, `quebraLinha`).
    /// Funções e horários viraram uma linha só, "Funções e horários", com os dois valores dentro e sem
    /// rótulo próprio. O teste confere o que o usuário vê agora: ordem, alinhamento, texto inteiro, nada
    /// fora da tela e fonte que cresce com o Dynamic Type.
    private func conferirContatosDoPerfil(ax5: Bool) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success"]
        if ax5 { app.launchArguments += ["-UIPreferredContentSizeCategoryName", Self.ax5] }
        app.launch()
        defer { app.terminate() }
        let perfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(perfil.waitForExistence(timeout: 10))
        perfil.tap()
        XCTAssertTrue(app.buttons["perfil-funcoes-horarios"].waitForExistence(timeout: 10))
        capturarDisponibilidade(app, nome: ax5 ? "perfil-ax5" : "perfil-padrao")

        // O corpo tem 15 pt de base; no tamanho padrão uma linha mede cerca de 18 pt. Em AX5 a mesma linha
        // precisa ter pelo menos o dobro da altura de uma linha de corpo do tamanho padrão.
        let fontePadrao = UIFont.preferredFont(forTextStyle: .body, compatibleWith: UITraitCollection(preferredContentSizeCategory: .large))
        for (id, esperado) in [("perfil-email", "ana.cunha@frila.app")] {
            let rotulo = app.staticTexts["\(id)-rotulo"]
            let valor = app.staticTexts["\(id)-valor"]
            guard rotulo.exists && valor.exists else {
                XCTFail("Rótulo e valor identificáveis: \(id)")
                return
            }
            if ax5 {
                for _ in 0..<10 where !valor.isHittable { app.swipeUp() }
                XCTAssertTrue(valor.isHittable, id)
                XCTAssertGreaterThanOrEqual(valor.frame.height, fontePadrao.lineHeight * 2, "\(id): a fonte acompanha Dynamic Type sem encolher")
            }
            XCTAssertGreaterThanOrEqual(valor.frame.minY, rotulo.frame.maxY - 1, "\(id): rótulo acima do valor")
            XCTAssertLessThan(abs(valor.frame.minX - rotulo.frame.minX), 2, "\(id): rótulo e valor alinhados à esquerda")
            XCTAssertEqual(valor.label, esperado, "\(id): o contato inteiro, sem corte")
            XCTAssertGreaterThanOrEqual(valor.frame.minX, app.frame.minX, "\(id): valor dentro da tela")
            XCTAssertLessThanOrEqual(valor.frame.maxX, app.frame.maxX, "\(id): valor dentro da tela")
            if ax5 && id == "perfil-email" {
                capturarDisponibilidade(app, nome: "perfil-ax5-contatos-fim")
            }
        }

        let funcoes = app.staticTexts["perfil-funcoes-valor"]
        let horarios = app.staticTexts["perfil-horarios-valor"]
        XCTAssertTrue(funcoes.exists && horarios.exists, "Funções e horários: valores identificáveis")
        XCTAssertEqual(funcoes.label, "Garçom")
        XCTAssertEqual(horarios.label, "2 horários cadastrados")
        if ax5 {
            for _ in 0..<10 where !horarios.isHittable { app.swipeUp() }
            XCTAssertTrue(funcoes.isHittable && horarios.isHittable)
            XCTAssertGreaterThanOrEqual(horarios.frame.minY, funcoes.frame.maxY - 1, "horários abaixo das funções")
            for _ in 0..<4 where funcoes.frame.minY < 130 {
                let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.04, dy: 0.30))
                let fim = app.coordinate(withNormalizedOffset: CGVector(dx: 0.04, dy: 0.43))
                inicio.press(forDuration: 0.05, thenDragTo: fim)
            }
            XCTAssertGreaterThanOrEqual(funcoes.frame.minY, 130)
            capturarDisponibilidade(app, nome: "perfil-ax5-funcoes-horarios")
        } else {
            XCTAssertGreaterThanOrEqual(horarios.frame.minY, funcoes.frame.maxY - 1, "horários abaixo das funções")
            XCTAssertLessThan(abs(horarios.frame.minX - funcoes.frame.minX), 2, "funções e horários alinhados")
        }
    }

    private func conferirDisponibilidade(ax5: Bool) {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success"]
        if ax5 { app.launchArguments += ["-UIPreferredContentSizeCategoryName", Self.ax5] }
        app.launch()

        let btnPerfil = app.tabBars.buttons["Conta"]
        XCTAssertTrue(btnPerfil.waitForExistence(timeout: 10))
        btnPerfil.tap()

        let btnFuncoes = app.buttons["perfil-funcoes-horarios"]
        XCTAssertTrue(btnFuncoes.waitForExistence(timeout: 10))
        capturarDisponibilidade(app, nome: ax5 ? "perfil-ax5" : "perfil-padrao")
        for _ in 0..<8 where !btnFuncoes.isHittable { app.swipeUp() }
        btnFuncoes.tap()

        let faixa = app.descendants(matching: .any)["faixa-semanal"]
        XCTAssertTrue(faixa.waitForExistence(timeout: 10), "A faixa semanal substituiu o seletor de dia e a roleta de hora.")
        capturarDisponibilidade(app, nome: ax5 ? "horarios-ax5" : "horarios-padrao")
    }

    private func capturarDisponibilidade(_ app: XCUIApplication, nome: String) {
        let anexo = XCTAttachment(screenshot: app.screenshot())
        anexo.name = nome
        anexo.lifetime = .keepAlways
        add(anexo)
    }

    // MARK: - 6. Candidatura e Contato do Turno

    func testResultadoCandidaturaConfirmadaNaoTemContato() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001"]
        app.launch()

        let candidatar = app.buttons["candidatar"]
        XCTAssertTrue(candidatar.waitForExistence(timeout: 10))
        candidatar.tap()

        XCTAssertTrue(app.descendants(matching: .any)["resultado-confirmada"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.descendants(matching: .any)["contato-do-turno"].exists)
        XCTAssertFalse(app.buttons["botao-whatsapp"].exists)
    }

    // MARK: - 7. Meu turno: WhatsApp, Avaliar turno e Ver avaliação (#20, QA do Loki)

    /// O alvo de 44 pt fica dentro do `Link`/`NavigationLink`: antes, o frame ficava por fora e só o
    /// texto (20 pt) recebia o toque. Os cartões contêm os filhos sem encobrir seus identificadores.
    func testMeuTurnoLinksTemAlvoMinimo() {
        let turnoID = "22000000-0000-0000-0000-000000000001"
        for (cenario, botoes) in [("turno-encerrado", ["botao-abrir-no-mapa", "botao-abrir-avaliacao"]), ("turno-avaliado", ["botao-ver-avaliacao"])] {
            let app = XCUIApplication()
            app.launchArguments = ["-FRILA_SCENARIO", cenario, "-FRILA_CACHE_VAZIO_UI_TEST"]
            app.launch()
            XCTAssertTrue(app.navigationBars["Vagas no DF"].waitForExistence(timeout: 10))
            app.tabBars.buttons["Meus turnos"].tap()
            let cartao = app.buttons["meu-turno-\(turnoID)"]
            XCTAssertTrue(cartao.waitForExistence(timeout: 10))
            cartao.tap()
            XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: Espera.aparecer))
            for identificador in botoes {
                let botao = app.buttons[identificador].firstMatch
                XCTAssertTrue(botao.waitForExistence(timeout: 10), "\(cenario): \(identificador)")
                XCTAssertAlvoMinimo(botao.frame.height, "\(cenario): \(identificador) tem \(botao.frame.height) pt")
            }
            app.terminate()
        }
    }

    private func abrirTurnoCancelado(tamanho: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "turno-cancelado", "-FRILA_CACHE_VAZIO_UI_TEST"]
        if let tamanho { app.launchArguments += ["-UIPreferredContentSizeCategoryName", tamanho] }
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Meus turnos"].waitForExistence(timeout: 10))
        app.tabBars.buttons["Meus turnos"].tap()
        let cartao = app.buttons["meu-turno-22000000-0000-0000-0000-000000000001"]
        XCTAssertTrue(cartao.waitForExistence(timeout: 10))
        cartao.tap()
        XCTAssertTrue(app.navigationBars["Meu turno"].waitForExistence(timeout: Espera.aparecer))
        return app
    }

    /// Com o endereço liberado também: quem teve o turno cancelado não vai ao local.
    func testTurnoCanceladoMostraOEnderecoSemMapa() {
        let app = abrirTurnoCancelado()
        defer { app.terminate() }
        let endereco = app.staticTexts["endereco-do-turno"]
        XCTAssertTrue(endereco.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(endereco.label.isEmpty)
        for id in ["atalho-mapas", "botao-abrir-no-mapa", "abrir-no-mapa"] {
            XCTAssertFalse(app.descendants(matching: .any)[id].exists, "sem rota no turno cancelado: \(id)")
        }
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "endereco-cancelado-liberado"
        captura.lifetime = .keepAlways
        add(captura)
    }

    func testEnderecoEQuemRecebeDoTurnoCanceladoNaoCortamEmAX5() {
        let app = abrirTurnoCancelado(tamanho: Self.ax5)
        defer { app.terminate() }
        let endereco = app.staticTexts["endereco-do-turno"]
        let quemRecebe = app.staticTexts["quem-recebe-no-turno"]
        XCTAssertTrue(endereco.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(quemRecebe.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(app.buttons["atalho-mapas"].exists, "sem rota no turno cancelado")
        // No tamanho máximo, quem recebe fica abaixo do endereço.
        XCTAssertGreaterThanOrEqual(quemRecebe.frame.minY, endereco.frame.maxY)
        let largura = app.windows.firstMatch.frame.width
        let fonte = UIFont.preferredFont(forTextStyle: .subheadline, compatibleWith: UITraitCollection(preferredContentSizeCategory: .accessibilityExtraExtraExtraLarge))
        for texto in [endereco, quemRecebe] {
            XCTAssertGreaterThanOrEqual(texto.frame.minX, 0)
            XCTAssertLessThanOrEqual(texto.frame.maxX, largura)
            let medida = UILabel()
            medida.font = fonte
            medida.text = texto.label
            medida.numberOfLines = 0
            let altura = medida.sizeThatFits(CGSize(width: texto.frame.width, height: .greatestFiniteMagnitude)).height
            XCTAssertGreaterThanOrEqual(texto.frame.height, altura - 2, "todo o texto tem espaço para suas linhas")
        }
        // Em AX5 o título, o estado e a data do turno ocupam a primeira dobra: o endereço vem rolando, com
        // arrasto medido e pausa no fim, para não passar da barra do topo.
        let barraDoTopo = app.navigationBars["Meu turno"]
        let abas = app.tabBars.firstMatch
        for _ in 0..<6 where endereco.frame.maxY > abas.frame.minY {
            let falta = endereco.frame.maxY - abas.frame.minY + 24
            let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: -min(falta, 300))),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        XCTAssertTrue(endereco.isHittable, "o endereço deve ficar acessível após a rolagem")
        XCTAssertGreaterThanOrEqual(endereco.frame.minY, barraDoTopo.frame.maxY, "o endereço aparece inteiro abaixo da barra do topo")
        XCTAssertLessThanOrEqual(endereco.frame.maxY, abas.frame.minY, "o endereço aparece inteiro acima das abas")

        // Quem recebe vem logo depois.
        for _ in 0..<6 where quemRecebe.frame.maxY > app.tabBars.firstMatch.frame.minY {
            app.swipeUp(velocity: .slow)
        }
        XCTAssertTrue(quemRecebe.isHittable, "quem recebe deve ficar acessível após a rolagem")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "turno-cancelado-AX5"
        captura.lifetime = .keepAlways
        add(captura)
    }

    /// Em AX5, Quando e Valor lado a lado no Grid quebravam o valor no meio do número (QA rodada 5).
    func testDetalheDaVagaEmAX5EmpilhaQuandoEValorSemQuebrarOValor() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "success", "-FRILA_VAGA_ID", "40000000-0000-0000-0000-000000000001", "-UIPreferredContentSizeCategoryName", Self.ax5]
        app.launch()
        defer { app.terminate() }

        let quando = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Quando,'")).firstMatch
        let valor = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Valor,'")).firstMatch
        let numero = app.staticTexts.matching(NSPredicate(format: "label CONTAINS '120,00' AND NOT (label BEGINSWITH 'Valor')")).firstMatch
        XCTAssertTrue(quando.waitForExistence(timeout: 10))
        XCTAssertTrue(valor.exists && numero.exists)

        XCTAssertGreaterThanOrEqual(valor.frame.minY, quando.frame.maxY, "Em AX5 o Valor fica abaixo do Quando")
        XCTAssertLessThanOrEqual(valor.frame.maxX, app.windows.firstMatch.frame.width)
        let linha = UIFont.preferredFont(forTextStyle: .body, compatibleWith: UITraitCollection(preferredContentSizeCategory: .accessibilityExtraExtraExtraLarge)).lineHeight
        XCTAssertLessThan(numero.frame.height, linha * 1.5, "O valor cabe numa linha só, sem quebrar o número")
    }

    /// Em AX5, o aviso de sem conexão empurrava o Tentar novamente para baixo da barra de abas (QA rodada 5).
    func testSemConexaoEmAX5DeixaTentarNovamenteAcimaDaBarraDeAbas() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_SCENARIO", "sem-rede", "-UIPreferredContentSizeCategoryName", Self.ax5]
        app.launch()
        defer { app.terminate() }

        XCTAssertTrue(app.descendants(matching: .any)["vagas-sem-conexao"].waitForExistence(timeout: 10))
        let tentar = app.buttons["vagas-tentar-de-novo"]
        XCTAssertTrue(tentar.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(tentar.isHittable, "O Tentar novamente fica tocável sem rolar")
        let barra = app.tabBars.firstMatch
        if barra.exists {
            XCTAssertLessThanOrEqual(tentar.frame.maxY, barra.frame.minY + 1, "O botão fica acima da barra de abas flutuante")
        }
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "vagas-sem-conexao-AX5"
        captura.lifetime = .keepAlways
        add(captura)
    }

}
