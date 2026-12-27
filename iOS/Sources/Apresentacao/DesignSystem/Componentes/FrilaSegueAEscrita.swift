import SwiftUI

/// Telas com campo de várias linhas: o botão fica preso embaixo, e a rolagem traz a linha que se digita para acima dele.
/// No iOS 27 o sistema não conta o que está preso no pé ao seguir o cursor: o campo cresce por baixo do botão e a tela não
/// vai atrás.
///
/// Quem monta a folha põe `frilaSegueAEscrita` na rolagem e `frilaAlvoDaUltimaLinha` no campo.
enum AlvoDaEscrita: Hashable {
    /// Logo abaixo do campo.
    case ultimaLinha
    /// Logo abaixo do "Responsável no local" das folhas de chamada.
    case responsavel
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

    /// Se o ajuste de "o teclado abriu" continua à espera depois desta mudança. Ganhar o foco arma; trocar de campo só
    /// pode desarmar, porque o aviso atrasado já vale para o campo novo; a primeira tecla encerra.
    static func ajustePendente(_ pendia: Bool, de antes: Self, para depois: Self, cursorSempreNoFim: Bool) -> Bool {
        guard antes.escrevendo == depois.escrevendo else {
            return depois.escrevendo && (cursorSempreNoFim || depois.texto.isEmpty)
        }
        guard antes.campo == depois.campo else { return pendia && (cursorSempreNoFim || depois.texto.isEmpty) }
        return pendia && !digitou(de: antes, para: depois)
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

    /// Na rolagem: traz a linha escrita à vista, ao escrever no fim do texto e ao abrir o teclado com o cursor no fim.
    /// `cursorSempreNoFim` é para o campo que só escreve no fim, como o de valor; nos outros, só o campo vazio garante.
    func frilaSegueAEscrita(_ rolagem: ScrollViewProxy, escrevendo: Bool, texto: String, alvo: some Hashable,
                            cursorSempreNoFim: Bool = false) -> some View {
        modifier(SegueAEscrita(rolagem: rolagem, escrevendo: escrevendo, texto: texto, alvo: alvo,
                               cursorSempreNoFim: cursorSempreNoFim))
    }
}

private struct SegueAEscrita<Alvo: Hashable>: ViewModifier {
    let rolagem: ScrollViewProxy
    let escrevendo: Bool
    let texto: String
    let alvo: Alvo
    let cursorSempreNoFim: Bool
    /// Só com o cursor no fim com certeza: num texto longo a pessoa toca no meio, e puxar para o fim
    /// (na hora ou na tecla seguinte) tira de vista o que ela escreve. Uma vez por foco, e só até a primeira tecla: o
    /// aviso de teclado aberto se repete em arrasto e pode chegar atrasado.
    @State private var ajustarAoAbrirOTeclado = false
    /// O rodapé preso pode subir logo depois do ajuste de "o teclado abriu" e cobrir o campo que acabou de aparecer:
    /// nesse caso o ajuste se repete, uma vez e só antes da primeira tecla.
    @State private var repetirSeORodapeSubir = false
    @State private var subidaDoRodape: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .frilaAoAbrirOTeclado {
                guard ajustarAoAbrirOTeclado else { return }
                ajustarAoAbrirOTeclado = false
                repetirSeORodapeSubir = true
                mostrar()
            }
            .onPreferenceChange(SubidaDoRodape.self) { [$subidaDoRodape] nova in $subidaDoRodape.wrappedValue = nova }
            .onChange(of: subidaDoRodape) { antes, depois in
                guard depois > antes, repetirSeORodapeSubir else { return }
                repetirSeORodapeSubir = false
                mostrar()
            }
            .onChange(of: EscritaNaFolha(escrevendo: escrevendo, campo: alvo, texto: texto)) { antes, depois in
                repetirSeORodapeSubir = false
                ajustarAoAbrirOTeclado = EscritaNaFolha.ajustePendente(ajustarAoAbrirOTeclado, de: antes, para: depois,
                                                                       cursorSempreNoFim: cursorSempreNoFim)
                if EscritaNaFolha.digitouNoFim(de: antes, para: depois) { mostrar() }
            }
    }

    /// Sem animação: a rolagem animada ficava pendente e levava a folha de volta ao fim quando o teclado reabria.
    private func mostrar() {
        rolagem.scrollTo(alvo, anchor: .bottom)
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
