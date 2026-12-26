import SwiftUI

/// Telas com campo de várias linhas: o grupo do botão fica preso embaixo e, enquanto se escreve no campo ou na letra de
/// acessibilidade, solta e vai para o fim da rolagem. Preso acima do teclado, no iOS 27 ele cobria a linha que se digita:
/// o campo cresce por baixo do grupo e a tela não vai atrás.
///
/// Quem monta a folha põe `RodapeSoltoNoFim` no fim do conteúdo, `frilaSegueAEscrita` na rolagem e, quando há conteúdo
/// entre o campo e o fim, `frilaAlvoDaUltimaLinha` no campo.
enum AlvoDaEscrita: Hashable {
    /// Logo abaixo do campo.
    case ultimaLinha
    /// O fim do grupo solto: vale quando o campo é a última coisa antes dele.
    case fim

    /// Com o campo por último: na letra comum cabem o campo e o botão; na de acessibilidade, só a linha escrita.
    static func comOCampoPorUltimo(_ tamanho: DynamicTypeSize) -> AlvoDaEscrita {
        tamanho.isAccessibilitySize ? .ultimaLinha : .fim
    }
}

/// O grupo solto, no fim do conteúdo da rolagem. Preso, ele não ocupa nada aqui.
struct RodapeSoltoNoFim<Conteudo: View>: View {
    let solto: Bool
    let escrevendo: Bool
    @ViewBuilder let conteudo: Conteudo

    var body: some View {
        if solto {
            VStack(spacing: FrilaEspaco.item) { conteudo }
                // Folga para o "OK" do teclado, que flutua sobre o fim da folha.
                .padding(.bottom, escrevendo ? FrilaMetrica.alvo : 0)
                .id(AlvoDaEscrita.fim)
        }
    }
}

/// O que a folha acompanha enquanto se escreve: o campo (o alvo dele), o texto e se o foco está num campo longo.
struct EscritaNaFolha<Campo: Hashable>: Equatable {
    let escrevendo: Bool
    let campo: Campo
    let texto: String

    /// Só digitar no fim do texto puxa a folha. Trocar de campo não é digitar, mesmo quando o campo de antes estava
    /// vazio e todo texto "começa" por ele; corrigir uma palavra no meio também não tira a pessoa de lá.
    static func digitouNoFim(de antes: Self, para depois: Self) -> Bool {
        antes.escrevendo && depois.escrevendo && antes.campo == depois.campo
            && antes.texto != depois.texto && depois.texto.hasPrefix(antes.texto)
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

    /// Na rolagem: prende o grupo quando ele não está solto e traz a linha escrita à vista, ao abrir o teclado e ao
    /// escrever no fim do texto.
    func frilaSegueAEscrita(_ rolagem: ScrollViewProxy, escrevendo: Bool, texto: String, solto: Bool,
                            alvo: some Hashable, @ViewBuilder rodape: () -> some View) -> some View {
        rodapeAncoradoSe(!solto, rodape)
            .modifier(SegueAEscrita(rolagem: rolagem, escrevendo: escrevendo, texto: texto, alvo: alvo))
    }

    /// O mesmo para a folha sem grupo no pé: só a linha escrita vem à vista.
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
    /// puxaria de volta quem está rolando até o botão.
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
