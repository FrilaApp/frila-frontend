import UIKit
import XCTest

/// O fundo dos rodapés presos cobre o que está atrás: ao lado do botão e abaixo dele, até o pé da tela ou o teclado. O app
/// pinta o rodapé de magenta (`-FRILA_RODAPE_EM_COR_DE_PROVA`): com a cor da tela, um vazio ali não se distinguia do fundo.
@MainActor
final class FundoDoRodapeUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func abrir(_ argumentos: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = argumentos + ["-FRILA_RODAPE_EM_COR_DE_PROVA", "-FRILA_MODO_CLARO", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
        return app
    }

    func testFolhaDeSuporte() throws {
        let app = abrir(["-FRILA_ABRIR_SUPORTE_TURNO", "-FRILA_SCENARIO", "success", "-FRILA_CACHE_VAZIO_UI_TEST"])
        let botao = app.buttons["botao-enviar-email-suporte"]
        XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))

        try conferirOFundo(botao, em: app, nome: "suporte")

        // Com o teclado aberto, o fundo desce até ele, por trás da barra do "OK".
        app.textFields["campo-relato-suporte"].firstMatch.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        esperarEstabilizacaoDeFrame(botao)
        try conferirOFundo(botao, em: app, nome: "suporte-com-teclado")
    }

    func testPerfilDoProfissional() throws {
        let app = abrir(["-FRILA_SCENARIO", "perfil-rico-habilitado"])
        XCTAssertTrue(app.tabBars.buttons["Conta"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Conta"].tap()
        tocar(app.buttons["perfil-funcoes-horarios"], timeout: Espera.aparecer)
        let botao = app.buttons["botao-salvar-perfil"]
        XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))

        try conferirOFundo(botao, em: app, nome: "perfil")
    }

    func testTurnoDaCasa() throws {
        let turnoID = "82000000-0000-0000-0000-000000000001"
        let app = abrir(["-FRILA_SCENARIO", "checkin-manual-pendente"])
        tocar(app.buttons["acompanhar-turno-\(turnoID)"], timeout: 15)
        let botao = app.buttons["confirmar-presenca-\(turnoID)"]
        XCTAssertTrue(botao.waitForExistence(timeout: Espera.aparecer))

        try conferirOFundo(botao, em: app, nome: "turno-da-casa")
    }

    private func conferirOFundo(_ botao: XCUIElement, em app: XCUIApplication, nome: String,
                                file: StaticString = #filePath, line: UInt = #line) throws {
        esperarEstabilizacaoDeFrame(botao)
        let captura = app.screenshot()
        let anexo = XCTAttachment(screenshot: captura)
        anexo.name = "rodape-\(nome)"
        anexo.lifetime = .keepAlways
        add(anexo)

        let foto = try XCTUnwrap(captura.image.cgImage)
        let escala = CGFloat(foto.width) / app.frame.width
        let pontos = try XCTUnwrap(Pontos(foto))
        let quadro = botao.frame
        let fundo = pontos.cor(x: 4 * escala, y: quadro.midY * escala)
        XCTAssertTrue(ehDaProva(fundo), "o rodapé está na cor de prova: \(fundo)", file: file, line: line)

        // O rodapé acaba no teclado ou no pé da tela. A barra de abas flutua por cima dele, afastada das margens.
        let comTeclado = app.keyboards.firstMatch.exists
        let pe = comTeclado ? app.keyboards.firstMatch.frame.minY : app.frame.maxY
        var meio = pe
        let abas = app.tabBars.firstMatch
        if abas.exists, abas.frame.minY > quadro.maxY { meio = min(meio, abas.frame.minY) }
        var fora = 0
        var lidos = 0
        func conferir(_ x: CGFloat, _ y: CGFloat) {
            lidos += 1
            if !ehDaProva(pontos.cor(x: x * escala, y: y * escala)) { fora += 1 }
        }
        // Nas duas margens, do botão até o pé. Com o teclado, só à esquerda: o "OK" flutua à direita.
        let margens: [CGFloat] = comTeclado ? [2, 6, 10] : [2, 6, 10, app.frame.width - 10, app.frame.width - 2]
        for y in stride(from: quadro.minY, to: pe - 2, by: 2) {
            for x in margens { conferir(x, y) }
        }
        // Embaixo do botão, na largura toda, até a barra de abas quando houver.
        if !comTeclado {
            for y in stride(from: quadro.maxY + 2, to: meio - 2, by: 2) {
                for x in stride(from: 48, to: app.frame.width - 48, by: 4) { conferir(x, y) }
            }
        }
        XCTAssertGreaterThan(lidos, 0, file: file, line: line)
        XCTAssertEqual(fora, 0, "\(nome): algo aparece atrás do rodapé", file: file, line: line)
    }

    /// Magenta, também tingido pelo vidro do teclado ou pela sombra da barra de abas. O fundo da tela e o texto não são.
    private func ehDaProva(_ cor: [UInt8]) -> Bool {
        Int(cor[0]) - Int(cor[1]) > 60 && Int(cor[2]) - Int(cor[1]) > 60
    }

    /// Os pontos de uma captura, desenhados num formato conhecido para ler a cor de um lugar.
    private struct Pontos {
        private let dados: [UInt8]
        private let largura: Int
        private let altura: Int

        init?(_ imagem: CGImage) {
            largura = imagem.width
            altura = imagem.height
            var destino = [UInt8](repeating: 0, count: largura * altura * 4)
            let desenhou = destino.withUnsafeMutableBytes { memoria in
                guard let contexto = CGContext(data: memoria.baseAddress, width: imagem.width, height: imagem.height,
                                               bitsPerComponent: 8, bytesPerRow: imagem.width * 4,
                                               space: CGColorSpaceCreateDeviceRGB(),
                                               bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
                contexto.draw(imagem, in: CGRect(x: 0, y: 0, width: imagem.width, height: imagem.height))
                return true
            }
            guard desenhou else { return nil }
            dados = destino
        }

        func cor(x: CGFloat, y: CGFloat) -> [UInt8] {
            let coluna = min(max(Int(x), 0), largura - 1)
            let linha = min(max(Int(y), 0), altura - 1)
            let inicio = (linha * largura + coluna) * 4
            return Array(dados[inicio..<inicio + 3])
        }
    }
}
