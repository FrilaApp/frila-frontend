#if canImport(UIKit)
import Testing
import UIKit
@testable import FrilaApresentacao

@Suite("Teclado: toque em chave")
@MainActor
struct TecladoSobreChaveTests {
    @Test("A chave e as subviews dela ficam fora do fechamento automático do teclado")
    func chaveFicaDeFora() {
        let chave = UISwitch()
        let interna = UIView()
        chave.addSubview(interna)
        #expect(FrilaPassiveKeyboardTapRecognizer.pertenceAChave(chave))
        #expect(FrilaPassiveKeyboardTapRecognizer.pertenceAChave(interna))
    }

    @Test("Texto, botão e toque sem view seguem fechando o teclado")
    func demaisSeguem() {
        #expect(!FrilaPassiveKeyboardTapRecognizer.pertenceAChave(UILabel()))
        #expect(!FrilaPassiveKeyboardTapRecognizer.pertenceAChave(UIButton()))
        #expect(!FrilaPassiveKeyboardTapRecognizer.pertenceAChave(nil))
    }
}
#endif
