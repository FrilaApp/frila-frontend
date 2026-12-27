import XCTest

extension XCTestCase {
    /// O começo e o fim do aviso passam pela área livre da tela, sem barra nem rodapé por cima: dá para ler inteiro. Guarda
    /// uma captura de cada ponta. `rodape` é o que fica preso embaixo, se houver.
    @MainActor
    func conferirLeitura(_ aviso: XCUIElement, em app: XCUIApplication, rodape: XCUIElement? = nil, nome: String) {
        let janela = app.windows.firstMatch.frame
        let pe = rodape.map(\.frame.minY) ?? janela.maxY - 20
        let topo = janela.minY + 60
        func arrastar(_ pontos: CGFloat) {
            let meio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
            meio.press(forDuration: 0.1, thenDragTo: meio.withOffset(CGVector(dx: 0, dy: pontos)))
        }
        func capturar(_ ponta: String) {
            let captura = XCTAttachment(screenshot: app.screenshot())
            captura.name = "\(nome)-\(ponta)"
            captura.lifetime = .keepAlways
            add(captura)
        }
        for _ in 0..<25 where !(aviso.frame.minY >= topo && aviso.frame.minY <= pe - 60) {
            arrastar(aviso.frame.minY < topo ? 90 : -90)
        }
        XCTAssertTrue(aviso.frame.minY >= topo && aviso.frame.minY <= pe - 60, "o começo do aviso aparece: \(aviso.frame), pé \(pe)")
        capturar("comeco")
        for _ in 0..<25 where aviso.frame.maxY > pe { arrastar(-90) }
        XCTAssertTrue(aviso.frame.maxY <= pe && aviso.frame.maxY > topo, "o fim do aviso aparece: \(aviso.frame), pé \(pe)")
        capturar("fim")
        XCTAssertGreaterThanOrEqual(aviso.frame.minX, janela.minX)
        XCTAssertLessThanOrEqual(aviso.frame.maxX, janela.maxX)
    }
}
