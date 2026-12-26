import SwiftUI

/// Telas com campo de várias linhas: o botão fica preso embaixo, e a rolagem traz a linha que se digita para acima dele.
/// No iOS 27 o sistema não conta o que está preso no pé ao seguir o cursor: o campo cresce por baixo do botão e a tela não
/// vai atrás.
///
/// Quem monta a folha põe `frilaSegueAEscrita` na rolagem e `frilaAlvoDaUltimaLinha` no campo.
enum AlvoDaEscrita: Hashable {
    /// Logo abaixo do campo.
    case ultimaLinha
}

/// O que a folha acompanha enquanto se escreve: o campo (o alvo dele), o texto e se o foco está num campo longo.
struct EscritaNaFolha<Campo: Hashable>: Equatable {
    let escrevendo: Bool
    let campo: Campo
    let texto: String

    /// O texto mudou no campo que já estava em foco. Trocar de campo ou ganhar o foco não é digitar.
    static func digitou(de antes: Self, para depois: Self) -> Bool {
        antes.escrevendo && depois.escrevendo && antes.campo == depois.campo && antes.texto != depois.texto
    }

    /// Só digitar no fim do texto puxa a folha: corrigir uma palavra no meio não tira a pessoa de lá.
    static func digitouNoFim(de antes: Self, para depois: Self) -> Bool {
        digitou(de: antes, para: depois) && depois.texto.hasPrefix(antes.texto)
    }
}

extension View {
    /// Marca, logo abaixo do campo e do tamanho do "OK" que flutua sobre o teclado, onde a rolagem para para mostrar a
    /// última linha. Folha com mais de um campo dá um alvo a cada um.
    func frilaAlvoDaUltimaLinha(_ alvo: some Hashable = AlvoDaEscrita.ultimaLinha) -> some View {
        overlay(alignment: .bottom) {
            Color.clear
                .frame(height: FrilaMetrica.alvo + FrilaEspaco.bloco)
                .alignmentGuide(.bottom) { $0[.top] }
                .allowsHitTesting(false)
                .accessibilityHidden(true)
                .id(alvo)
        }
    }

    /// Na rolagem: traz a linha escrita à vista, ao abrir o teclado e ao escrever no fim do texto.
    func frilaSegueAEscrita(_ rolagem: ScrollViewProxy, escrevendo: Bool, texto: String, alvo: some Hashable) -> some View {
        modifier(SegueAEscrita(rolagem: rolagem, escrevendo: escrevendo, texto: texto, alvo: alvo))
    }
}

private struct SegueAEscrita<Alvo: Hashable>: ViewModifier {
    let rolagem: ScrollViewProxy
    let escrevendo: Bool
    let texto: String
    let alvo: Alvo
    /// Uma vez por foco: em telefone grande o sistema repete o aviso de teclado aberto a cada arrasto, e sem isto a folha
    /// puxaria de volta quem está rolando. E só até a primeira tecla: o aviso pode chegar atrasado, já no meio do texto.
    @State private var ajustarAoAbrirOTeclado = false
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento

    func body(content: Content) -> some View {
        content
            .frilaAoAbrirOTeclado {
                guard ajustarAoAbrirOTeclado else { return }
                ajustarAoAbrirOTeclado = false
                mostrar()
            }
            .onChange(of: escrevendo) { ajustarAoAbrirOTeclado = escrevendo }
            .onChange(of: EscritaNaFolha(escrevendo: escrevendo, campo: alvo, texto: texto)) { antes, depois in
                if EscritaNaFolha.digitou(de: antes, para: depois) { ajustarAoAbrirOTeclado = false }
                if EscritaNaFolha.digitouNoFim(de: antes, para: depois) { mostrar() }
            }
    }

    private func mostrar() {
        withAnimation(FrilaMovimento.animacao(FrilaMotion.disclosureExpand, reduzir: reduzirMovimento)) {
            rolagem.scrollTo(alvo, anchor: .bottom)
        }
    }
}

private extension View {
    @ViewBuilder
    func frilaAoAbrirOTeclado(_ acao: @escaping () -> Void) -> some View {
        #if canImport(UIKit) && os(iOS)
        onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in acao() }
        #else
        self
        #endif
    }
}
