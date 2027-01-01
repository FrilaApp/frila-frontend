import SwiftUI
#if canImport(UIKit) && os(iOS)
import UIKit
#endif

public extension View {
    /// O grupo ancorado embaixo das telas de entrada e de formulário (D-DS-09 do redesign): um fio de `borda` em cima,
    /// o conteúdo e o botão primário, com 8 pt entre eles. Com o teclado aberto, sobe junto com ele.
    /// A mensagem do botão (`MensagemJuntoAoBotao`) e o texto do que o toque faz vão dentro do grupo, antes do botão.
    func rodapeAncorado<Conteudo: View>(@ViewBuilder _ conteudo: () -> Conteudo) -> some View {
        safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: FrilaEspaco.item) {
                conteudo()
            }
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.top, FrilaEspaco.bloco)
            .padding(.bottom, FrilaEspaco.item)
            .frame(maxWidth: .infinity)
            .modifier(RodapeAcimaDoTeclado())
            .background { FundoDoRodape() }
            .overlay(alignment: .top) {
                Rectangle()
                    .fill(FrilaCor.divisoria)
                    .frame(height: 1)
                    .accessibilityHidden(true)
            }
        }
    }
}

extension View {
    /// `naTela` fica verdadeiro com o teclado de tela aberto. Com teclado físico só a barra dele aparece, e não conta.
    func frilaTecladoNaTela(_ naTela: Binding<Bool>) -> some View {
        modifier(TecladoNaTela(naTela: naTela))
    }
}

private struct TecladoNaTela: ViewModifier {
    @Binding var naTela: Bool

    func body(content: Content) -> some View {
        #if canImport(UIKit) && os(iOS)
        content
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { aviso in
                guard let tela = (aviso.object as? UIScreen)?.bounds,
                      let quadro = aviso.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                // O teclado inteiro passa disto; a barra sozinha, não.
                naTela = tela.maxY - quadro.minY > 150
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
                naTela = false
            }
        #else
        content
        #endif
    }
}

/// O fundo dos rodapés presos. Desce até o pé da tela e até o teclado: sem isto, o conteúdo aparecia abaixo do botão,
/// na faixa do indicador de início ou atrás do "OK".
struct FundoDoRodape: View {
    var body: some View {
        cor.ignoresSafeArea(edges: .bottom)
    }

    private var cor: Color {
        #if DEBUG
        // Só para teste de tela: com a cor da tela, um vazio no rodapé não se distingue do que está atrás dele.
        if ProcessInfo.processInfo.arguments.contains("-FRILA_RODAPE_EM_COR_DE_PROVA") { return FrilaCor.provaDoRodape }
        #endif
        return FrilaCor.fundo
    }
}

/// Mensagem junto ao botão (DESIGN.md do protótipo): o erro ou o resultado da ação, logo acima do botão que a
/// disparou. Em tinta, no corpo, sem vermelho, sem ícone e sem cartão (D-DS-13: problema não tem cor).
/// O leitor de tela anuncia a mensagem quando ela aparece ou muda.
public struct MensagemJuntoAoBotao: View {
    private let texto: String

    public init(verbatim texto: String) { self.texto = texto }

    public var body: some View {
        Text(verbatim: texto)
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            // O mesmo anúncio dos avisos do app: não repete a fala em redesenho e fala de novo se a mensagem mudar.
            .modifier(AnunciarAoAparecer(anuncio: .init(texto: texto, tom: .informativo)))
    }
}

/// Quanto o rodapé preso subiu além do que o sistema deu (ver `RodapeAcimaDoTeclado`). A rolagem que segue a escrita lê
/// isto para refazer a conta: o rodapé sobe depois de o teclado já ter aparecido.
struct SubidaDoRodape: PreferenceKey {
    static let defaultValue: CGFloat = 0

    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// O sistema nem sempre deixa o rodapé preso inteiro acima do teclado e da barra do "OK": com toque de verdade, o pé dele
/// pode ficar atrás da barra, e o toque no botão se perde. Depois que o teclado assenta, o rodapé sobe o que ficou abaixo
/// do topo do teclado. Onde o sistema já acerta, a sobra é zero. Usado pelos rodapés presos (`rodapeAncorado`,
/// `rodapeAncoradoSe` e `rodapeAncoradoDoPerfilSe`).
struct RodapeAcimaDoTeclado: ViewModifier {
    /// Recolhido, o rodapé não sobe nem avisa que subiu, mas segue ouvindo o teclado.
    private let recolhido: Bool

    init(recolhido: Bool = false) { self.recolhido = recolhido }

    #if canImport(UIKit) && os(iOS)
    /// O topo do teclado encostado no pé da tela, com a barra dele; `nil` sem teclado.
    @State private var topoDoTeclado: CGFloat?
    /// Entre o aviso de que o teclado vai sumir e o de que vai aparecer. Fechando, o sistema ainda informa um quadro só
    /// com a barra do "OK" no pé, e o rodapé ficava essa altura acima do lugar até o teclado seguinte.
    @State private var escondendo = false
    /// O pé do rodapé na tela. A sobra entra por dentro dele, então este valor não muda por causa dela.
    @State private var fim: CGFloat = 0

    private var sobra: CGFloat {
        guard !recolhido, let topoDoTeclado else { return 0 }
        return max(0, fim - topoDoTeclado)
    }

    func body(content: Content) -> some View {
        content
            .padding(.bottom, sobra)
            .preference(key: SubidaDoRodape.self, value: sobra)
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: { fim = $0 }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidChangeFrameNotification)) { aviso in
                guard let tela = (aviso.object as? UIScreen)?.bounds,
                      let quadro = aviso.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                // O teclado flutuante do iPad e o que está fora da tela não contam.
                let encostado = quadro.minY < tela.maxY && quadro.maxY >= tela.maxY
                topoDoTeclado = encostado && !escondendo ? quadro.minY : nil
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in
                escondendo = false
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
                escondendo = true
                topoDoTeclado = nil
            }
    }
    #else
    func body(content: Content) -> some View { content }
    #endif
}
