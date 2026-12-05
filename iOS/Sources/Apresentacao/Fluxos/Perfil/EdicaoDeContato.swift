import SwiftUI
import UIKit

/// Estado da edição de contato no lugar. Um contato por vez. Sem estado de erro: valor inválido não
/// confirma e segue editando; tocar fora descarta o rascunho.
@MainActor @Observable
final class EdicaoDeContato {
    private(set) var campo: CampoDeContato?
    private(set) var salvando = false
    var rascunho = ""
    var focado = false

    func iniciar(_ campo: CampoDeContato, valor: String) {
        guard self.campo == nil else { return }
        rascunho = valor
        salvando = false
        self.campo = campo
    }

    func comecarASalvar() { salvando = true }

    func encerrar() {
        campo = nil
        salvando = false
        focado = false
        rascunho = ""
    }

    /// Descartar o rascunho. Enquanto grava, o fim do foco não cancela.
    func cancelar() {
        guard !salvando else { return }
        encerrar()
    }

    /// O valor pronto para gravar, ou nulo se o texto ainda não é um contato válido.
    static func normalizar(_ campo: CampoDeContato, _ texto: String) -> String? {
        switch campo {
        case .email:
            let limpo = texto.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !limpo.contains(where: \.isWhitespace) else { return nil }
            let partes = limpo.split(separator: "@", omittingEmptySubsequences: false)
            guard partes.count == 2, !partes[0].isEmpty else { return nil }
            let dominio = partes[1]
            guard dominio.contains("."), !dominio.hasPrefix("."), !dominio.hasSuffix("."), !dominio.contains("..") else { return nil }
            return limpo
        }
    }
}

/// Campo de texto UIKit que toma o foco assim que entra na janela, no mesmo ciclo em que a pílula some:
/// o teclado sobe junto, sem esperar animação nem temporizador.
final class CampoQueTomaFoco: UITextField {
    private var pediuFoco = false

    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil, !pediuFoco else { return }
        pediuFoco = true
        becomeFirstResponder()
    }
}

struct CampoDeEdicaoDeContato: UIViewRepresentable {
    let edicao: EdicaoDeContato
    let campo: CampoDeContato
    let identificador: String
    let aoConfirmar: () -> Void

    func makeCoordinator() -> Coordenador { Coordenador(self) }

    func makeUIView(context: Context) -> CampoQueTomaFoco {
        let campoDeTexto = CampoQueTomaFoco()
        campoDeTexto.font = .preferredFont(forTextStyle: .body)
        campoDeTexto.adjustsFontForContentSizeCategory = true
        campoDeTexto.textColor = FrilaCor.textoUIKit
        campoDeTexto.tintColor = FrilaCor.textoUIKit
        campoDeTexto.borderStyle = .none
        campoDeTexto.autocorrectionType = .no
        campoDeTexto.spellCheckingType = .no
        campoDeTexto.autocapitalizationType = .none
        campoDeTexto.keyboardType = .emailAddress
        campoDeTexto.returnKeyType = .done
        campoDeTexto.accessibilityIdentifier = identificador
        campoDeTexto.delegate = context.coordinator
        campoDeTexto.text = edicao.rascunho
        campoDeTexto.setContentHuggingPriority(.defaultLow, for: .horizontal)
        campoDeTexto.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return campoDeTexto
    }

    func updateUIView(_ campoDeTexto: CampoQueTomaFoco, context: Context) {
        context.coordinator.ponte = self
        if campoDeTexto.text != edicao.rascunho { campoDeTexto.text = edicao.rascunho }
    }

    @MainActor
    final class Coordenador: NSObject, UITextFieldDelegate {
        var ponte: CampoDeEdicaoDeContato

        init(_ ponte: CampoDeEdicaoDeContato) { self.ponte = ponte }

        func textFieldDidBeginEditing(_ campo: UITextField) {
            ponte.edicao.focado = true
        }

        func textFieldDidEndEditing(_ campo: UITextField) {
            ponte.edicao.focado = false
            ponte.edicao.cancelar()
        }

        func textFieldShouldReturn(_ campo: UITextField) -> Bool {
            ponte.aoConfirmar()
            if ponte.edicao.salvando || ponte.edicao.campo == nil { campo.resignFirstResponder() }
            return false
        }

        func textField(_ campo: UITextField, shouldChangeCharactersIn intervalo: NSRange, replacementString novo: String) -> Bool {
            let anterior = campo.text ?? ""
            let nsAnterior = anterior as NSString
            guard intervalo.location != NSNotFound, intervalo.location + intervalo.length <= nsAnterior.length else { return false }
            let provisorio = nsAnterior.replacingCharacters(in: intervalo, with: novo)
            let formatado = provisorio.filter { !$0.isWhitespace }
            let posicao = min(intervalo.location + novo.filter { !$0.isWhitespace }.count, (formatado as NSString).length)
            campo.text = formatado
            ponte.edicao.rascunho = formatado
            if let alvo = campo.position(from: campo.beginningOfDocument, offset: posicao) {
                campo.selectedTextRange = campo.textRange(from: alvo, to: alvo)
            }
            return false
        }
    }
}
