import SwiftUI
@testable import FrilaApresentacao
import UIKit

/// O campo de digitar o valor montado numa janela e em edição, como na tela: sem isto não há seleção para testar.
@MainActor
struct CampoDoValorEmJanela {
    private let janela: UIWindow
    let campo: UITextField

    init?(_ texto: Binding<String>) {
        let tela = UIHostingController(rootView: CampoValorVaga(texto: texto))
        janela = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 100))
        janela.rootViewController = tela
        janela.makeKeyAndVisible()
        tela.view.layoutIfNeeded()
        func procurar(_ view: UIView) -> UITextField? {
            (view as? UITextField) ?? view.subviews.lazy.compactMap(procurar).first
        }
        guard let achado = procurar(tela.view) else { return nil }
        campo = achado
        _ = campo.becomeFirstResponder()
    }

    /// Uma tecla (ou o apagar, com texto vazio) como o UIKit entrega: com seleção, o intervalo é o dela.
    func tecla(_ texto: String) {
        let fim = (campo.text ?? "").utf16.count
        var intervalo = NSRange(location: texto.isEmpty ? max(0, fim - 1) : fim, length: texto.isEmpty ? min(1, fim) : 0)
        if let selecao = campo.selectedTextRange, !selecao.isEmpty {
            intervalo = NSRange(location: campo.offset(from: campo.beginningOfDocument, to: selecao.start),
                                length: campo.offset(from: selecao.start, to: selecao.end))
        }
        _ = campo.delegate?.textField?(campo, shouldChangeCharactersIn: intervalo, replacementString: texto)
    }

    func selecionar(_ inicio: Int, _ tamanho: Int) {
        guard let de = campo.position(from: campo.beginningOfDocument, offset: inicio),
              let ate = campo.position(from: de, offset: tamanho) else { return }
        campo.selectedTextRange = campo.textRange(from: de, to: ate)
    }

    func selecionarTudo() {
        campo.selectedTextRange = campo.textRange(from: campo.beginningOfDocument, to: campo.endOfDocument)
    }

    /// Pelo caminho da colagem, o mesmo do menu "Colar".
    func colar(_ texto: String) {
        UIPasteboard.general.string = texto
        campo.paste(nil)
    }

    func fechar() { janela.isHidden = true }
}
