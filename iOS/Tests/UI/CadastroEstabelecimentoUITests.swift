import XCTest

@MainActor
final class CadastroEstabelecimentoUITests: XCTestCase {
    private func abrir(argumentos: [String] = ["-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO", "-FRILA_CADASTRO_UI_TEST"]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += argumentos
        AjudanteDeLancamentoUITests.preparar(app)
        app.launch()
        _ = app.wait(for: .runningForeground, timeout: Espera.aparecer)
        return app
    }

    func testCadastroSegueParaPublicarVaga() {
        let app = abrir()

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Responsável"].exists)
        // Obrigatória desde o contrato 0.2.20: o roteiro de teste já a traz preenchida.
        XCTAssertTrue(app.staticTexts["Região Administrativa"].exists)
        tocar(app.buttons["continuar-cadastro"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        XCTAssertTrue(app.descendants(matching: .any)["publicar-vaga-formulario"].exists)
    }

    func testArrastarMarcadorMudaPontoParaDireitaECima() throws {
        let app = abrir()

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        let marcador = app.descendants(matching: .any)["marcador-mapa"]
        XCTAssertTrue(marcador.waitForExistence(timeout: 10))
        XCTAssertEqual(marcador.label, "Ponto do estabelecimento")

        let mapa = app.descendants(matching: .any)["mapa-estabelecimento"]
        XCTAssertTrue(mapa.waitForExistence(timeout: 10))
        app.swipeUp()
        XCTAssertEqual(mapa.label, "Mapa do estabelecimento")

        // Espera a câmera assentar com região válida (4 componentes) antes de iniciar o gesto.
        let cameraPronta = NSPredicate { _, _ in (mapa.value as? String)?.split(separator: ",").count == 4 }
        let expectativaCamera = XCTNSPredicateExpectation(predicate: cameraPronta, object: mapa)
        XCTAssertEqual(XCTWaiter.wait(for: [expectativaCamera], timeout: Espera.aparecer), .completed, "A câmera deve assentar antes do arrasto.")

        guard let valorInicial = marcador.value as? String,
              let (latInicial, lonInicial) = extrairCoordenadas(valorInicial) else {
            XCTFail("Não foi possível ler as coordenadas iniciais do marcador: \(String(describing: marcador.value))")
            return
        }
        let cameraInicial = try XCTUnwrap(mapa.value as? String)
        XCTAssertEqual(cameraInicial.split(separator: ",").count, 4, "O teste precisa ler o centro e a escala da câmera.")
        XCTAssertAlvoMinimo(marcador.frame.width)
        XCTAssertAlvoMinimo(marcador.frame.height)

        let frameInicial = marcador.frame
        let pontoInicial = CGPoint(x: frameInicial.midX, y: frameInicial.midY)
        let pontoDeSoltura = CGPoint(x: pontoInicial.x + 120, y: pontoInicial.y - 40)
        let referenciaEstatica = app.coordinate(withNormalizedOffset: .zero)
        let coordenadaInicial = referenciaEstatica.withOffset(CGVector(dx: pontoInicial.x, dy: pontoInicial.y))
        let coordenadaFinal = referenciaEstatica.withOffset(CGVector(dx: pontoDeSoltura.x, dy: pontoDeSoltura.y))

        // Segura 0.2s no destino para que o despachador processe todos os eventos de movimento antes da soltura.
        coordenadaInicial.press(forDuration: 0.2, thenDragTo: coordenadaFinal, withVelocity: .default, thenHoldForDuration: 0.2)

        // Espera a condição: marcador visível, valor geográfico atualizado e ponta do marcador no destino dentro da tolerância.
        let marcadorNoDestino = NSPredicate { _, _ in
            guard marcador.exists else { return false }
            guard let valorAtual = marcador.value as? String, valorAtual != valorInicial else { return false }
            let ponta = CGPoint(x: marcador.frame.midX, y: marcador.frame.midY + 15)
            return abs(ponta.x - pontoDeSoltura.x) <= 12 && abs(ponta.y - pontoDeSoltura.y) <= 12
        }
        let expectativaMarcador = XCTNSPredicateExpectation(predicate: marcadorNoDestino, object: marcador)
        XCTAssertEqual(XCTWaiter.wait(for: [expectativaMarcador], timeout: Espera.aparecer), .completed, "O marcador deve atualizar as coordenadas e assentar no destino do arrasto.")

        guard let valorFinal = marcador.value as? String,
              let (latFinal, lonFinal) = extrairCoordenadas(valorFinal) else {
            XCTFail("Não foi possível ler as coordenadas finais do marcador: \(String(describing: marcador.value))")
            return
        }

        // A ponta do símbolo é o ponto geográfico, 15 pt abaixo do centro da alça.
        let pontaFinal = CGPoint(x: marcador.frame.midX, y: marcador.frame.midY + 15)

        // Medição do deslocamento relativo da ponta do marcador a partir do ponto de partida lido na hora.
        let dxReal = pontaFinal.x - pontoInicial.x
        let dyReal = pontaFinal.y - pontoInicial.y
        XCTAssertEqual(dxReal, 120, accuracy: 12, "Deslocamento horizontal relativo deve ser 120 pt")
        XCTAssertEqual(dyReal, -40, accuracy: 12, "Deslocamento vertical relativo deve ser -40 pt")

        // A tolerância de 12 pt reprova o arrasto que parava no raio de 30 pt.
        XCTAssertEqual(pontaFinal.x, pontoDeSoltura.x, accuracy: 12)
        XCTAssertEqual(pontaFinal.y, pontoDeSoltura.y, accuracy: 12)
        XCTAssertEqual(mapa.value as? String, cameraInicial, "A câmera deve ficar parada durante o arrasto do marcador.")
        XCTAssertGreaterThan(latFinal, latInicial, "Latitude deve aumentar ao arrastar para cima (Norte). Inicial: \(latInicial), Final: \(latFinal)")
        XCTAssertGreaterThan(lonFinal, lonInicial, "Longitude deve aumentar ao arrastar para a direita (Leste). Inicial: \(lonInicial), Final: \(lonFinal)")
    }

    func testArrastarMapaLongeDoMarcadorNaoMudaPonto() throws {
        let app = abrir()

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        let marcador = app.descendants(matching: .any)["marcador-mapa"]
        XCTAssertTrue(marcador.waitForExistence(timeout: 10))

        let mapa = app.descendants(matching: .any)["mapa-estabelecimento"]
        XCTAssertTrue(mapa.waitForExistence(timeout: 10))
        prepararMapaParaGesto(mapa, em: app)

        guard let valorInicial = marcador.value as? String,
              let (latInicial, lonInicial) = extrairCoordenadas(valorInicial) else {
            XCTFail("Não foi possível ler as coordenadas iniciais do marcador: \(String(describing: marcador.value))")
            return
        }

        let cameraInicial = try XCTUnwrap(mapa.value as? String)
        XCTAssertEqual(cameraInicial.split(separator: ",").count, 4, "O teste precisa ler o centro e a escala da câmera.")
        let pontoLongeInicio = mapa.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.15))
        let pontoLongeFim = mapa.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.35))
        moverMapaAteMudarCamera(mapa, cameraInicial: cameraInicial, mensagem: "Arrastar fora do marcador deve mover a câmera.") {
            pontoLongeInicio.press(forDuration: 0.15, thenDragTo: pontoLongeFim)
        }
        esperarCameraParada(mapa, "A câmera deve parar depois do arrasto.")

        guard let valorFinal = marcador.value as? String,
              let (latFinal, lonFinal) = extrairCoordenadas(valorFinal) else {
            XCTFail("Não foi possível ler as coordenadas finais do marcador: \(String(describing: marcador.value))")
            return
        }

        XCTAssertNotEqual(mapa.value as? String, cameraInicial, "Arrastar fora do marcador deve mover a câmera.")
        XCTAssertEqual(latFinal, latInicial, accuracy: 0.000001, "Latitude não deve mudar ao arrastar fora do marcador.")
        XCTAssertEqual(lonFinal, lonInicial, accuracy: 0.000001, "Longitude não deve mudar ao arrastar fora do marcador.")

        // A referência do zoom só vale com a câmera parada: o arrasto ainda pode estar animando.
        esperarCameraParada(mapa, "A câmera deve parar antes da pinça.")
        let cameraAntesDoZoom = try XCTUnwrap(mapa.value as? String)
        // Não compare o tamanho da região: num mapa largo (392 x 140 pt) a pinça sintética faz o span de latitude
        // crescer e o de longitude encolher, então nenhum dos dois prova aproximação. O que o teste cobre é o ponto.
        moverMapaAteMudarCamera(mapa, cameraInicial: cameraAntesDoZoom, mensagem: "A pinça deve mexer na câmera do mapa.") {
            mapa.pinch(withScale: 1.5, velocity: 1)
        }
        esperarCameraParada(mapa, "A câmera deve parar depois da pinça.")
        // O zoom pode tirar o ponto do quadro; reabra a região antes de ler o marcador.
        mapa.pinch(withScale: 0.7, velocity: -1)
        XCTAssertTrue(marcador.waitForExistence(timeout: Espera.aparecer))
        XCTAssertEqual(marcador.value as? String, valorFinal, "O zoom não deve mudar o ponto.")
    }

    func testToqueNoMarcadorNaoMudaPonto() throws {
        let app = abrir()

        let marcador = app.descendants(matching: .any)["marcador-mapa"]
        XCTAssertTrue(marcador.waitForExistence(timeout: 10))
        let mapa = app.descendants(matching: .any)["mapa-estabelecimento"]
        XCTAssertTrue(mapa.waitForExistence(timeout: 10))
        app.swipeUp()
        let cameraPronta = NSPredicate { _, _ in (mapa.value as? String)?.split(separator: ",").count == 4 }
        let expectativaCamera = XCTNSPredicateExpectation(predicate: cameraPronta, object: mapa)
        XCTAssertEqual(XCTWaiter.wait(for: [expectativaCamera], timeout: Espera.aparecer), .completed, "A região da câmera deve estar carregada antes do toque.")

        let pontoInicial = try XCTUnwrap(marcador.value as? String)
        tocar(marcador)
        XCTAssertEqual(marcador.value as? String, pontoInicial, "Tocar sem arrastar deve preservar o ponto do check-in.")
    }

    func testMarcadorForaDoMapaNaoFicaTocavelSobreOFormulario() throws {
        let app = abrir()

        let marcador = app.descendants(matching: .any)["marcador-mapa"]
        XCTAssertTrue(marcador.waitForExistence(timeout: 10))
        let pontoInicial = try XCTUnwrap(marcador.value as? String)
        let mapa = app.descendants(matching: .any)["mapa-estabelecimento"]
        XCTAssertTrue(mapa.waitForExistence(timeout: 10))
        prepararMapaParaGesto(mapa, em: app)

        let cameraInicial = try XCTUnwrap(mapa.value as? String)
        let inicio = mapa.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        let fim = mapa.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.5))
        moverMapaAteMudarCamera(mapa, cameraInicial: cameraInicial, mensagem: "O gesto precisa mover o mapa até o ponto sair do quadro.") {
            inicio.press(forDuration: 0.15, thenDragTo: fim)
        }
        // A câmera publica durante a animação (.continuous): o marcador pode ainda estar visível numa leitura intermediária.
        let marcadorSumiu = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in !marcador.exists }, object: marcador)
        XCTAssertEqual(XCTWaiter.wait(for: [marcadorSumiu], timeout: Espera.aparecer), .completed, "O marcador deve desaparecer quando o ponto sai do quadro do mapa.")
        XCTAssertNotEqual(mapa.value as? String, cameraInicial, "O gesto precisa mover o mapa até o ponto sair do quadro.")
        XCTAssertFalse(marcador.exists, "O marcador deve desaparecer quando o ponto sai do quadro do mapa.")
        XCTAssertFalse(marcador.exists && marcador.isHittable, "O marcador fora do mapa não pode interceptar os campos do formulário.")
        let captura = XCTAttachment(screenshot: app.screenshot())
        captura.name = "marcador-fora-do-mapa"
        captura.lifetime = .keepAlways
        add(captura)

        // Reponha o mapa para conferir que esconder o marcador não alterou o ponto.
        fim.press(forDuration: 0.1, thenDragTo: inicio)
        XCTAssertTrue(marcador.waitForExistence(timeout: Espera.aparecer))
        XCTAssertTrue(marcador.isHittable)
        XCTAssertEqual(marcador.value as? String, pontoInicial)
    }

    /// Em letra máxima o botão preso no pé tomava quase metade de um iPhone SE, e o arraste de quem queria ler o formulário,
    /// começado nele, salvava o cadastro. Nesses tamanhos ele fica no fim da rolagem, e arrastar sobre ele só rola.
    func testEmAX5ArrastarSobreOBotaoDeSalvarNaoSalvaOCadastro() {
        let app = XCUIApplication()
        app.launchArguments = ["-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO", "-FRILA_CADASTRO_UI_TEST",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let botao = app.buttons["continuar-cadastro"]
        XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))
        XCTAssertFalse(botao.isHittable, "o botão não fica preso sobre o formulário")

        // Devagar e pela margem, até o botão entrar inteiro na tela.
        for _ in 0..<40 where !(botao.isHittable && botao.frame.maxY <= app.frame.maxY) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.7))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.35)),
                       withVelocity: .slow, thenHoldForDuration: 0.1)
        }
        XCTAssertTrue(botao.isHittable, "rolando, a pessoa chega ao botão")

        let antes = botao.frame.minY
        let dedo = botao.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2))
        dedo.press(forDuration: 0.05, thenDragTo: dedo.withOffset(CGVector(dx: 0, dy: 90)),
                   withVelocity: .default, thenHoldForDuration: 0.1)

        XCTAssertFalse(app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: 3), "nada foi salvo")
        XCTAssertGreaterThan(botao.frame.minY, antes, "o arraste rolou a tela")
    }

    func testPublicarVagaEmAccessibilityXXXLControlesDentroDaTelaETocaveis() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        let app = abrir(argumentos: [
            "-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO",
            "-FRILA_CADASTRO_UI_TEST",
            "-UIPreferredContentSizeCategoryName",
            "UICTContentSizeCategoryAccessibilityXXXL"
        ])

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        tocar(app.buttons["continuar-cadastro"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let larguraTela = app.windows.firstMatch.frame.width

        let botoesSim = app.descendants(matching: .button).allElementsBoundByIndex.filter { $0.label == "Sim" }
        XCTAssertEqual(botoesSim.count, 3, "Devem existir 3 seletores com botão Sim (refeição, transporte, material)")
        let botoesNao = app.descendants(matching: .button).allElementsBoundByIndex.filter { $0.label == "Não" }
        XCTAssertEqual(botoesNao.count, 3, "Devem existir 3 seletores com botão Não (refeição, transporte, material)")

        for indice in 0..<3 {
            let sim = botoesSim[indice]
            let nao = botoesNao[indice]
            trazerParaATela(sim, em: app)
            let quadroSim = sim.frame
            XCTAssertLessThanOrEqual(quadroSim.maxX, larguraTela, "Botão Sim[\(indice)] extrapolou a tela: maxX=\(quadroSim.maxX) > largura=\(larguraTela)")
            XCTAssertGreaterThanOrEqual(quadroSim.minX, 0, "Botão Sim[\(indice)] fora da tela à esquerda: minX=\(quadroSim.minX)")
            XCTAssertTrue(sim.isHittable, "Botão Sim[\(indice)] deve ser tocável")

            if !nao.isHittable { trazerParaATela(nao, em: app) }
            let quadroNao = nao.frame
            XCTAssertLessThanOrEqual(quadroNao.maxX, larguraTela, "Botão Não[\(indice)] extrapolou a tela: maxX=\(quadroNao.maxX) > largura=\(larguraTela)")
            XCTAssertGreaterThanOrEqual(quadroNao.minX, 0, "Botão Não[\(indice)] fora da tela à esquerda: minX=\(quadroNao.minX)")
            XCTAssertTrue(nao.isHittable, "Botão Não[\(indice)] deve ser tocável")
        }

        let dpInicio = app.descendants(matching: .any)["datepicker-inicio"]
        if dpInicio.exists {
            if !dpInicio.isHittable { trazerParaATela(dpInicio, em: app) }
            XCTAssertLessThanOrEqual(dpInicio.frame.maxX, larguraTela, "DatePicker Início em XXXL extrapolou a tela")
            XCTAssertGreaterThanOrEqual(dpInicio.frame.minX, 0, "DatePicker Início em XXXL fora à esquerda")
        }

        let dpFim = app.descendants(matching: .any)["datepicker-fim"]
        if dpFim.exists {
            if !dpFim.isHittable { trazerParaATela(dpFim, em: app) }
            XCTAssertLessThanOrEqual(dpFim.frame.maxX, larguraTela, "DatePicker Fim em XXXL extrapolou a tela")
            XCTAssertGreaterThanOrEqual(dpFim.frame.minX, 0, "DatePicker Fim em XXXL fora à esquerda")
        }

        let botaoPublicar = app.buttons["publicar-vaga-botao"]
        XCTAssertTrue(botaoPublicar.exists)
        if !botaoPublicar.isHittable { trazerParaATela(botaoPublicar, em: app) }
        XCTAssertTrue(botaoPublicar.isHittable)
        XCTAssertLessThanOrEqual(botaoPublicar.frame.maxX, larguraTela)
    }

    func testDatePickersContidosNaLarguraDaTelaNoTamanhoPadrao() {
        let app = abrir()

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        tocar(app.buttons["continuar-cadastro"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))

        let larguraTela = app.windows.firstMatch.frame.width

        let dpInicio = app.descendants(matching: .any)["datepicker-inicio"]
        XCTAssertTrue(dpInicio.waitForExistence(timeout: Espera.aparecer))
        trazerParaATela(dpInicio, em: app)
        XCTAssertGreaterThanOrEqual(dpInicio.frame.minX, 16, "DatePicker Início fora da margem esquerda: \(dpInicio.frame.minX) < 16")
        XCTAssertLessThanOrEqual(dpInicio.frame.maxX, larguraTela - 16, "DatePicker Início extrapolou a margem direita: \(dpInicio.frame.maxX) > \(larguraTela - 16)")

        let dpFim = app.descendants(matching: .any)["datepicker-fim"]
        XCTAssertTrue(dpFim.waitForExistence(timeout: Espera.aparecer))
        trazerParaATela(dpFim, em: app)
        XCTAssertGreaterThanOrEqual(dpFim.frame.minX, 16, "DatePicker Fim fora da margem esquerda: \(dpFim.frame.minX) < 16")
        XCTAssertLessThanOrEqual(dpFim.frame.maxX, larguraTela - 16, "DatePicker Fim extrapolou a margem direita: \(dpFim.frame.maxX) > \(larguraTela - 16)")
    }

    private func trazerParaATela(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 12) {
        if elemento.isHittable { return }
        let janela = app.windows.firstMatch
        let quadroJanela = janela.frame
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
                alturaJanela: quadroJanela.height,
                margemSuperior: margemSuperior,
                margemInferior: margemInferior,
                isHittable: elemento.isHittable
            )
            switch direcao {
            case .nenhuma:
                return
            case .rolarParaBaixo:
                app.swipeDown()
            case .rolarParaCima:
                // Em AX5 os DatePickers usam .wheel (largura 320 pt), que intercepta toques verticais no centro
                // da tela (dx: 0.5) girando a roda em vez de rolar a ScrollView. Rolar pela margem direita (dx: 0.90)
                // evita o seletor em roda e atinge diretamente a ScrollView.
                let inicio = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.90, dy: 0.85))
                let fim = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.90, dy: 0.15))
                inicio.press(forDuration: 0.01, thenDragTo: fim)
            }
        }
    }

    /// Traz o mapa inteiro para a tela, aguarda o scroll/frame assentar e a câmera inicial parar antes de injetar gestos.
    private func prepararMapaParaGesto(_ mapa: XCUIElement, em app: XCUIApplication) {
        trazerParaATela(mapa, em: app)
        esperarFrameAssentar(mapa)
        let tocavel = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == true"), object: mapa)
        XCTAssertEqual(XCTWaiter.wait(for: [tocavel], timeout: Espera.aparecer), .completed, "O mapa deve estar tocável antes do gesto.")
        let cameraPronta = NSPredicate { _, _ in (mapa.value as? String)?.split(separator: ",").count == 4 }
        let expectativaCamera = XCTNSPredicateExpectation(predicate: cameraPronta, object: mapa)
        XCTAssertEqual(XCTWaiter.wait(for: [expectativaCamera], timeout: Espera.aparecer), .completed, "A câmera deve assentar antes do gesto.")
        esperarCameraParada(mapa, "A câmera inicial deve parar antes do gesto.")
    }

    /// Executa o gesto no mapa e espera a câmera mudar; sob carga na CI, repete o gesto uma vez se o primeiro não chegou ao MapKit.
    private func moverMapaAteMudarCamera(
        _ mapa: XCUIElement,
        cameraInicial: String,
        mensagem: String,
        gesto: () -> Void
    ) {
        for tentativa in 0..<2 {
            gesto()
            let predicado = NSPredicate { _, _ in
                guard let valor = mapa.value as? String else { return false }
                return valor != cameraInicial && valor.split(separator: ",").count == 4
            }
            let expectativa = XCTNSPredicateExpectation(predicate: predicado, object: mapa)
            if XCTWaiter.wait(for: [expectativa], timeout: Espera.aparecer) == .completed {
                return
            }
            if tentativa == 0 {
                esperarFrameAssentar(mapa)
            }
        }
        XCTFail(mensagem)
    }

    /// Espera a câmera parar: o valor fica igual em duas leituras seguidas, 0,5 s uma da outra.
    private func esperarCameraParada(_ mapa: XCUIElement, _ mensagem: String) {
        let limite = Date().addingTimeInterval(Espera.aparecer)
        var anterior = mapa.value as? String
        while Date() < limite {
            Thread.sleep(forTimeInterval: 0.5)
            let atual = mapa.value as? String
            if let atual, atual == anterior, atual.split(separator: ",").count == 4 { return }
            anterior = atual
        }
        XCTFail(mensagem)
    }

    private func extrairCoordenadas(_ valor: String) -> (Double, Double)? {
        let partes = valor.split(separator: ",")
        guard partes.count == 2,
              let lat = Double(partes[0].trimmingCharacters(in: .whitespaces)),
              let lon = Double(partes[1].trimmingCharacters(in: .whitespaces)) else {
            return nil
        }
        return (lat, lon)
    }

    func testCapturasCadastroEstabelecimentoUX03() {
        let app = abrir()

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        let seletorRA = app.buttons["regiao-administrativa"]
        XCTAssertTrue(seletorRA.waitForExistence(timeout: 10))

        for _ in 0..<5 where !seletorRA.isHittable {
            app.swipeUp()
        }
        app.swipeUp()
        XCTAssertTrue(seletorRA.isHittable)
        salvarCaptura("01-cadastro-estabelecimento-padrao")

        tocar(app.buttons["continuar-cadastro"])
        XCTAssertTrue(esperarFormularioDePublicarVaga(app))
        salvarCaptura("03-tela-vizinha-publicar-vaga")
    }

    func testCapturaCadastroEstabelecimentoXXXL() throws {
        throw XCTSkip("Acessibilidade em AX5 adiada (decisão do Cauê, 21/10)")
        let app = abrir(argumentos: [
            "-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO",
            "-FRILA_CADASTRO_UI_TEST",
            "-UIPreferredContentSizeCategoryName",
            "UICTContentSizeCategoryAccessibilityXXXL"
        ])

        XCTAssertTrue(app.staticTexts["Dados do negócio"].waitForExistence(timeout: 10))
        salvarCaptura("04-cadastro-estabelecimento-topo-xxxl")

        let seletorRA = app.buttons["regiao-administrativa"]
        XCTAssertTrue(seletorRA.waitForExistence(timeout: 10))

        for _ in 0..<5 where !seletorRA.isHittable {
            app.swipeUp()
        }
        app.swipeUp()
        XCTAssertTrue(seletorRA.isHittable)
        salvarCaptura("02-cadastro-estabelecimento-xxxl")
    }

    func testMascaraDocumentoCPFECNPJNoTamanhoPadrao() {
        conferirMascaraDocumento(categoria: "UICTContentSizeCategoryL", sufixo: "padrao")
    }

    func testMascaraDocumentoCPFECNPJNoMaiorTextoAX5() {
        conferirMascaraDocumento(categoria: "UICTContentSizeCategoryAccessibilityXXXL", sufixo: "ax5")
    }

    private func conferirMascaraDocumento(categoria: String?, sufixo: String) {
        for (digitos, esperado, nome) in [("12345678901", "123.456.789-01", "cpf"), ("12345678000199", "12.345.678/0001-99", "cnpj"), ("12abc34501de35", "12.ABC.345/01DE-35", "cnpj-letras")] {
            var argumentos = ["-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO"]
            if let categoria { argumentos += ["-UIPreferredContentSizeCategoryName", categoria] }
            let app = abrir(argumentos: argumentos)
            defer { app.terminate() }
            let campo = app.textFields["CNPJ ou CPF"]
            XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer))
            guard rolarAteOCampoCaberAcimaDoRodape(campo, em: app) else { return }

            // Toca e só digita com o teclado aberto e o foco no campo (sem isso o typeText falha com
            // "Neither element nor any descendant has keyboard focus").
            campo.tap()
            let teclado = app.keyboards.firstMatch
            let foco = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hasKeyboardFocus == true"), object: campo)
            let tecladoAberto = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == true"), object: teclado)
            guard XCTWaiter.wait(for: [tecladoAberto, foco], timeout: Espera.aparecer) == .completed else {
                XCTFail("O toque no campo CNPJ ou CPF (\(nome), \(sufixo)) não abriu o teclado com foco: teclado=\(teclado.exists), frame=\(campo.frame), rodapé=\(app.descendants(matching: .any)["continuar-cadastro"].frame)")
                return
            }
            campo.typeText(digitos)
            // O campo pode ainda estar recebendo as teclas: espera chegar antes de comparar.
            let chegou = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", esperado), object: campo)
            _ = XCTWaiter.wait(for: [chegou], timeout: Espera.aparecer)
            XCTAssertEqual(campo.value as? String, esperado, "Máscara de \(nome) em \(sufixo): valor lido '\(campo.value as? String ?? "nil")' em vez de '\(esperado)'")
            salvarCaptura("mascara-\(nome)-\(sufixo)")
        }
    }

    /// Rola o formulário até o campo caber inteiro na área visível, isto é, acima do rodapé fixo
    /// ("Salvar e publicar"), que em AX5 cobre cerca de um terço da tela. `isHittable` e a borda da janela
    /// não bastam: com o centro do campo sob o rodapé, o toque cai no botão, a validação roda e a tela volta ao topo.
    /// Rola por arrastos curtos e espera o frame assentar a cada passo. Devolve `false` (com falha) se não couber.
    @discardableResult
    private func rolarAteOCampoCaberAcimaDoRodape(_ campo: XCUIElement, em app: XCUIApplication, tentativas: Int = 8) -> Bool {
        let janela = app.windows.firstMatch
        let altura = janela.frame.height
        let rodape = app.descendants(matching: .any)["continuar-cadastro"]
        let margem: CGFloat = 16
        let topoMinimo: CGFloat = 100 // abaixo da barra de status e da barra de navegação

        // Em letra de acessibilidade o botão rola com o formulário e pode estar abaixo da janela: o que vale é o menor dos dois.
        func limiteInferior() -> CGFloat {
            min(rodape.exists ? rodape.frame.minY : .infinity, janela.frame.maxY) - margem
        }
        func cabe() -> Bool {
            campo.exists && campo.frame.minY >= topoMinimo && campo.frame.maxY <= limiteInferior()
        }

        for _ in 0..<tentativas {
            esperarFrameAssentar(campo)
            if cabe() { return true }
            // Positivo = o conteúdo precisa subir. Alvo: o campo logo abaixo do topo mínimo.
            let alvoMinY = topoMinimo + 40
            let deslocamento = campo.frame.minY - alvoMinY
            // O arrasto fica inteiro na área visível (entre o topo mínimo e o rodapé): começar sobre o rodapé não rola nada.
            let baixo = limiteInferior() - 20
            let alto = topoMinimo + 20
            let passo = max(min(abs(deslocamento), baixo - alto), 40)
            let sobe = deslocamento >= 0
            let yInicio = sobe ? baixo : alto
            let yFim = sobe ? baixo - passo : alto + passo
            // Arrasto pela margem direita (longe de seletores em roda); a inércia é corrigida pelo passo seguinte.
            let inicio = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.90, dy: yInicio / altura))
            let fim = janela.coordinate(withNormalizedOffset: CGVector(dx: 0.90, dy: yFim / altura))
            inicio.press(forDuration: 0.01, thenDragTo: fim)
        }
        esperarFrameAssentar(campo)
        if cabe() { return true }
        XCTFail("O campo CNPJ ou CPF não coube na tela em AX5: frame=\(campo.frame), rodapé=\(rodape.frame), janela=\(janela.frame), limite inferior=\(limiteInferior())")
        return false
    }

    /// Espera o frame do elemento parar: igual em duas leituras seguidas, 0,3 s uma da outra.
    private func esperarFrameAssentar(_ elemento: XCUIElement) {
        let limite = Date().addingTimeInterval(Espera.aparecer)
        var anterior = elemento.frame
        while Date() < limite {
            Thread.sleep(forTimeInterval: 0.3)
            let atual = elemento.frame
            if atual == anterior { return }
            anterior = atual
        }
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
}

