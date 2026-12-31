import SwiftUI
import UIKit

/// Campo de texto com máscara síncrona em UIKit, evitando perda de teclas rápidas.
/// Segue o padrão arquitetural de `CampoValorVaga`.
@MainActor
public struct CampoMascara: UIViewRepresentable {
    @Binding private var texto: String
    private let placeholder: String
    private let rotuloAcessibilidade: String
    private let identificadorAcessibilidade: String?
    private let teclado: UIKeyboardType
    private let tipoConteudo: UITextContentType?
    private let formatar: (String, String) -> String
    /// Reflete se o campo está em edição, para o chamador registrá-lo no escopo de teclado
    /// (`.frilaFormField(id:isFocused:)`). Opcional: sem ele o campo se comporta como antes.
    private let emEdicao: Binding<Bool>?
    /// Só o toque no "OK" do teclado sem Return: fechar arrastando não passa por aqui.
    private let aoConfirmar: (@MainActor () -> Void)?
    @Environment(\.isEnabled) private var habilitado

    public init(
        texto: Binding<String>,
        placeholder: String,
        rotuloAcessibilidade: String,
        identificadorAcessibilidade: String? = nil,
        teclado: UIKeyboardType = .numberPad,
        tipoConteudo: UITextContentType? = nil,
        emEdicao: Binding<Bool>? = nil,
        aoConfirmar: (@MainActor () -> Void)? = nil,
        formatar: @escaping (String, String) -> String
    ) {
        _texto = texto
        self.emEdicao = emEdicao
        self.aoConfirmar = aoConfirmar
        self.placeholder = placeholder
        self.rotuloAcessibilidade = rotuloAcessibilidade
        self.identificadorAcessibilidade = identificadorAcessibilidade
        self.teclado = teclado
        self.tipoConteudo = tipoConteudo
        self.formatar = formatar
    }

    public func makeCoordinator() -> Coordenador {
        Coordenador(texto: $texto, formatar: formatar, emEdicao: emEdicao)
    }

    public func makeUIView(context: Context) -> UITextField {
        let campo = UITextField()
        campo.keyboardType = teclado
        campo.textContentType = tipoConteudo
        campo.borderStyle = .none
        campo.font = .preferredFont(forTextStyle: .body)
        campo.adjustsFontForContentSizeCategory = true
        campo.textColor = FrilaCor.textoUIKit
        campo.placeholder = placeholder
        campo.accessibilityLabel = rotuloAcessibilidade
        if let identificadorAcessibilidade {
            campo.accessibilityIdentifier = identificadorAcessibilidade
        }
        campo.autocorrectionType = .no
        campo.spellCheckingType = .no
        campo.setContentHuggingPriority(.defaultLow, for: .horizontal)
        campo.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        campo.addTarget(context.coordinator, action: #selector(Coordenador.editar(_:)), for: .editingChanged)
        campo.delegate = context.coordinator
        campo.text = texto
        if Self.tecladoSemReturn(teclado) {
            campo.inputAccessoryView = Self.barraOk(para: campo) { [weak coordenador = context.coordinator] in
                coordenador?.aoConfirmar?()
            }
        }
        return campo
    }

    public func updateUIView(_ campo: UITextField, context: Context) {
        context.coordinator.texto = $texto
        context.coordinator.formatar = formatar
        context.coordinator.emEdicao = emEdicao
        context.coordinator.aoConfirmar = aoConfirmar
        campo.isEnabled = habilitado
        // Sincroniza o foco programático (toque na caixa) e o fechamento (toque fora).
        if let emEdicao {
            if emEdicao.wrappedValue, !campo.isFirstResponder {
                DispatchQueue.main.async {
                    if emEdicao.wrappedValue, !campo.isFirstResponder, campo.window != nil {
                        campo.becomeFirstResponder()
                    }
                }
            } else if context.coordinator.ultimoEmEdicao, !emEdicao.wrappedValue, campo.isFirstResponder {
                campo.resignFirstResponder()
            }
            context.coordinator.ultimoEmEdicao = emEdicao.wrappedValue
        }
        if campo.text != texto {
            let formatado = formatar(texto, campo.text ?? "")
            campo.text = formatado
            context.coordinator.ultimoTextoAplicado = formatado
        }
    }

    /// Teclados numéricos não têm tecla Return: precisam de uma saída explícita.
    private static func tecladoSemReturn(_ tipo: UIKeyboardType) -> Bool {
        [.numberPad, .phonePad, .decimalPad, .asciiCapableNumberPad, .numbersAndPunctuation].contains(tipo)
    }

    /// Barra "Ok" acima do teclado. Só encerra a edição, sem enviar nem avançar o formulário.
    /// `aoConfirmar` só corre pelo toque no "OK": fechar o teclado arrastando não passa por aqui.
    static func barraOk(para campo: UITextField, aoConfirmar: (@MainActor () -> Void)? = nil) -> UIToolbar {
        let barra = UIToolbar(frame: CGRect(x: 0, y: 0, width: 0, height: 44))
        let ok = UIBarButtonItem(
            title: String(localized: "OK", bundle: bundleApresentacao),
            primaryAction: UIAction { [weak campo] _ in
                aoConfirmar?()
                campo?.resignFirstResponder()
            }
        )
        barra.items = [UIBarButtonItem(systemItem: .flexibleSpace), ok]
        barra.sizeToFit()
        return barra
    }

    @MainActor
    public final class Coordenador: NSObject, UITextFieldDelegate {
        var texto: Binding<String>
        var formatar: (String, String) -> String
        var emEdicao: Binding<Bool>?
        var aoConfirmar: (@MainActor () -> Void)?
        var ultimoTextoAplicado: String
        var ultimoEmEdicao: Bool

        init(texto: Binding<String>, formatar: @escaping (String, String) -> String, emEdicao: Binding<Bool>?) {
            self.texto = texto
            self.formatar = formatar
            self.emEdicao = emEdicao
            self.ultimoTextoAplicado = texto.wrappedValue
            self.ultimoEmEdicao = emEdicao?.wrappedValue ?? false
        }

        public func textFieldDidBeginEditing(_ campo: UITextField) {
            ultimoEmEdicao = true
            emEdicao?.wrappedValue = true
        }

        public func textFieldDidEndEditing(_ campo: UITextField) {
            ultimoEmEdicao = false
            emEdicao?.wrappedValue = false
        }

        public func textField(
            _ campo: UITextField,
            shouldChangeCharactersIn intervalo: NSRange,
            replacementString novo: String
        ) -> Bool {
            let textoAnterior = campo.text ?? ""
            let nsTexto = textoAnterior as NSString
            guard intervalo.location != NSNotFound,
                  intervalo.location + intervalo.length <= nsTexto.length else {
                return false
            }
            let textoProvisorio = nsTexto.replacingCharacters(in: intervalo, with: novo)
            let formatado = formatar(textoProvisorio, textoAnterior)

            campo.text = formatado
            ultimoTextoAplicado = formatado
            texto.wrappedValue = formatado

            ajustarCursor(
                em: campo,
                textoAnterior: textoAnterior,
                intervalo: intervalo,
                substituicao: novo,
                textoFormatado: formatado
            )
            return false
        }

        @objc public func editar(_ campo: UITextField) {
            let textoAtual = campo.text ?? ""
            let formatado = formatar(textoAtual, ultimoTextoAplicado)
            if campo.text != formatado {
                campo.text = formatado
            }
            campo.selectedTextRange = campo.textRange(from: campo.endOfDocument, to: campo.endOfDocument)
            ultimoTextoAplicado = formatado
            texto.wrappedValue = formatado
        }

        /// O que a pessoa digita, e não os separadores da máscara: o documento pode ter letras.
        private static func conta(_ caractere: Character) -> Bool { caractere.isNumber || caractere.isLetter }

        private func ajustarCursor(
            em campo: UITextField,
            textoAnterior: String,
            intervalo: NSRange,
            substituicao: String,
            textoFormatado: String
        ) {
            if (intervalo.location + intervalo.length >= textoAnterior.count) || substituicao.count > 1 || textoAnterior.isEmpty {
                campo.selectedTextRange = campo.textRange(from: campo.endOfDocument, to: campo.endOfDocument)
                return
            }

            let digitosAntes = textoAnterior.prefix(intervalo.location).filter(Self.conta).count
            let digitosInseridos = substituicao.filter(Self.conta).count
            let alvoDigitos = digitosAntes + digitosInseridos

            if alvoDigitos == 0 {
                let separadoresIniciais = textoFormatado.prefix { !Self.conta($0) }.utf16.count
                let pos = campo.position(from: campo.beginningOfDocument, offset: separadoresIniciais) ?? campo.endOfDocument
                campo.selectedTextRange = campo.textRange(from: pos, to: pos)
                return
            }

            var contagem = 0
            var indiceAlvo = textoFormatado.count
            for (indice, caractere) in textoFormatado.enumerated() {
                if Self.conta(caractere) {
                    contagem += 1
                    if contagem == alvoDigitos {
                        indiceAlvo = indice + 1
                        break
                    }
                }
            }

            while indiceAlvo < textoFormatado.count {
                let idx = textoFormatado.index(textoFormatado.startIndex, offsetBy: indiceAlvo)
                if !Self.conta(textoFormatado[idx]) {
                    indiceAlvo += 1
                } else {
                    break
                }
            }

            if let pos = campo.position(from: campo.beginningOfDocument, offset: indiceAlvo) {
                campo.selectedTextRange = campo.textRange(from: pos, to: pos)
            } else {
                campo.selectedTextRange = campo.textRange(from: campo.endOfDocument, to: campo.endOfDocument)
            }
        }
    }
}
