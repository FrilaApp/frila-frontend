import SwiftUI

/// A regra de levar a pessoa de volta à página do valor quando o teclado dele sai pelo "OK" (Publicar vaga).
struct FrilaVoltaAoValor: Equatable {
    private(set) var pendente = false
    /// A volta foi dada com a folha ainda rolando sozinha, o que passa por cima dela: falta repeti-la.
    private(set) var faltaRepetir = false
    private var rolando = false

    mutating func confirmouOValor() { pendente = true }

    /// Outro campo, ou o valor outra vez: a pessoa seguiu adiante. Sem isto, um toque em outro campo antes de o teclado
    /// sair deixaria a volta guardada, e a tela pularia para o valor quando ela fechasse o outro teclado.
    mutating func comecouAEditar() { seguiuAdiante() }

    /// Salto de etapa ou dedo na folha, mesmo antes de o teclado sair: quem foi ler outra coisa não é puxado de volta.
    mutating func seguiuAdiante() {
        pendente = false
        faltaRepetir = false
    }

    /// Se é para voltar ao valor agora. A volta vale uma vez.
    mutating func tecladoSaiu() -> Bool {
        guard pendente else { return false }
        pendente = false
        faltaRepetir = rolando
        return true
    }

    /// A fase da rolagem mudou. Se é para voltar ao valor outra vez: só ao assentar, uma vez. O dedo na folha cancela
    /// a volta, a primeira e a repetida.
    mutating func rolagemMudou(parada: Bool, noDedo: Bool) -> Bool {
        rolando = !parada
        if noDedo { seguiuAdiante() }
        guard parada, faltaRepetir else { return false }
        faltaRepetir = false
        return true
    }
}

/// Ao fechar o teclado, o sistema desce a rolagem pela altura dele, animando, e o `keyboardDidHide` chega no meio: a
/// volta dada ali é desfeita pela própria animação. O fim dela só se conhece pela fase da rolagem, que existe a partir
/// do iOS 18; no 17 a volta é dada uma vez, como antes.
struct FrilaRepeteAVoltaAoAssentar: ViewModifier {
    @Binding var volta: FrilaVoltaAoValor
    let voltar: () -> Void

    func body(content: Content) -> some View {
        if #available(iOS 18.0, macOS 15.0, *) {
            content.onScrollPhaseChange { _, fase in
                if volta.rolagemMudou(parada: fase == .idle, noDedo: fase == .tracking || fase == .interacting) { voltar() }
            }
        } else {
            content
        }
    }
}

/// A volta pedida pelo "OK": dada quando o teclado termina de sair e repetida quando a rolagem assenta.
struct FrilaVoltaAoSairDoTeclado: ViewModifier {
    @Binding var volta: FrilaVoltaAoValor
    let voltar: () -> Void

    func body(content: Content) -> some View {
        #if os(iOS)
        content
            .modifier(FrilaRepeteAVoltaAoAssentar(volta: $volta, voltar: voltar))
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidHideNotification)) { _ in
                if volta.tecladoSaiu() { voltar() }
            }
        #else
        content
        #endif
    }
}
