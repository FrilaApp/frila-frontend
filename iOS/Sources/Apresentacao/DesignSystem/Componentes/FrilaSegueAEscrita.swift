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

/// Os ajustes que a folha ainda deve, e o que a pessoa já fez contra eles. Arrastar é escolher o que ver: desarma os
/// ajustes pendentes e a repetição a cada mudança do teclado, até digitar ou ir para outro foco.
struct AjustesDaEscrita: Equatable {
    private(set) var aoAbrirOTeclado = false
    private(set) var seORodapeSubir = false
    private(set) var arrastou = false

    /// A escrita mudou (foco, campo ou texto). Devolve se é para mostrar a linha agora.
    mutating func mudou<Campo>(de antes: EscritaNaFolha<Campo>, para depois: EscritaNaFolha<Campo>, cursorSempreNoFim: Bool) -> Bool {
        seORodapeSubir = false
        let outroFoco = antes.escrevendo != depois.escrevendo || antes.campo != depois.campo
        if outroFoco || EscritaNaFolha.digitou(de: antes, para: depois) { arrastou = false }
        aoAbrirOTeclado = !arrastou
            && EscritaNaFolha.ajustePendente(aoAbrirOTeclado, de: antes, para: depois, cursorSempreNoFim: cursorSempreNoFim)
        return EscritaNaFolha.digitouNoFim(de: antes, para: depois)
    }

    mutating func arrastouAFolha() {
        arrastou = true
        aoAbrirOTeclado = false
        seORodapeSubir = false
    }

    /// O teclado terminou de abrir. Devolve se é para mostrar a linha.
    mutating func tecladoAbriu() -> Bool {
        guard aoAbrirOTeclado, !arrastou else { return false }
        aoAbrirOTeclado = false
        seORodapeSubir = true
        return true
    }

    /// O rodapé preso subiu. Devolve se é para mostrar a linha outra vez.
    mutating func rodapeSubiu() -> Bool {
        guard seORodapeSubir, !arrastou else { return false }
        seORodapeSubir = false
        return true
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
    /// `acompanhaOTeclado` é para o campo que tem de continuar inteiro à vista quando o teclado muda de altura.
    func frilaSegueAEscrita(_ rolagem: ScrollViewProxy, escrevendo: Bool, texto: String, alvo: some Hashable,
                            cursorSempreNoFim: Bool = false, acompanhaOTeclado: Bool = false) -> some View {
        modifier(SegueAEscrita(rolagem: rolagem, escrevendo: escrevendo, texto: texto, alvo: alvo,
                               cursorSempreNoFim: cursorSempreNoFim, acompanhaOTeclado: acompanhaOTeclado))
    }
}

private struct SegueAEscrita<Alvo: Hashable>: ViewModifier {
    let rolagem: ScrollViewProxy
    let escrevendo: Bool
    let texto: String
    let alvo: Alvo
    let cursorSempreNoFim: Bool
    let acompanhaOTeclado: Bool
    /// Só com o cursor no fim com certeza: num texto longo a pessoa toca no meio, e puxar para o fim
    /// (na hora ou na tecla seguinte) tira de vista o que ela escreve. Uma vez por foco, e só até a primeira tecla: o
    /// aviso de teclado aberto se repete em arrasto e pode chegar atrasado. O rodapé preso pode subir logo depois do
    /// ajuste de "o teclado abriu" e cobrir o campo que acabou de aparecer: nesse caso o ajuste se repete, uma vez.
    @State private var ajustes = AjustesDaEscrita()
    @State private var subidaDoRodape: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .frilaAoAbrirOTeclado {
                if ajustes.tecladoAbriu() { mostrar() }
            }
            .frilaAoMudarOTeclado {
                // Sem âncora: só rola se o alvo não estiver inteiro à vista.
                if acompanhaOTeclado, !ajustes.arrastou { rolagem.scrollTo(alvo) }
            }
            // Pelo dedo, e não pelo conteúdo: a folha andando sob um toque parado não é arraste.
            .simultaneousGesture(DragGesture(minimumDistance: 10, coordinateSpace: .global).onChanged { _ in
                if !ajustes.arrastou { ajustes.arrastouAFolha() }
            })
            .onPreferenceChange(SubidaDoRodape.self) { [$subidaDoRodape] nova in $subidaDoRodape.wrappedValue = nova }
            .onChange(of: subidaDoRodape) { antes, depois in
                if depois > antes, ajustes.rodapeSubiu() { mostrar() }
            }
            .onChange(of: EscritaNaFolha(escrevendo: escrevendo, campo: alvo, texto: texto)) { antes, depois in
                if ajustes.mudou(de: antes, para: depois, cursorSempreNoFim: cursorSempreNoFim) { mostrar() }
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

    @ViewBuilder
    func frilaAoMudarOTeclado(_ acao: @escaping () -> Void) -> some View {
        #if canImport(UIKit) && os(iOS)
        onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidChangeFrameNotification)) { _ in acao() }
        #else
        self
        #endif
    }
}
