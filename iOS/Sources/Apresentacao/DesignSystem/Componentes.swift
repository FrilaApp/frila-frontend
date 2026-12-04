import FrilaDominio
import SwiftUI
#if canImport(UIKit) && os(iOS)
import UIKit
#endif

/// Estilo tátil canônico para botões do Frila (escala 0,96, mola interpolante 350/25).
/// Com Reduzir Movimento ativo: sem escala (1,0 imediato), mantendo atenuação de opacidade (0,92).
public struct EstiloBotaoTatil: ButtonStyle {
    public let reduceMotion: Bool
    public let scale: CGFloat
    /// Altura mínima do rótulo. O padrão é o alvo de 44 pt; só o botão do mapa, de 30 pt por decisão do usuário, a reduz.
    public let alturaMinima: CGFloat

    @Environment(\.accessibilityReduceMotion) private var envReduceMotion

    public init(
        reduceMotion: Bool = false,
        scale: CGFloat = FrilaMovimento.pressScaleBotao,
        alturaMinima: CGFloat = FrilaMetrica.alvoMinimo
    ) {
        self.reduceMotion = reduceMotion
        self.scale = scale
        self.alturaMinima = alturaMinima
    }

    public func makeBody(configuration: Configuration) -> some View {
        let isReduceActive = reduceMotion || envReduceMotion
        configuration.label
            .scaleEffect(isReduceActive ? 1.0 : (configuration.isPressed ? scale : 1.0))
            .opacity(configuration.isPressed ? 0.92 : 1.0)
            .animation(
                FrilaMovimento.animacao(FrilaMovimento.molaTatil, reduzir: isReduceActive),
                value: configuration.isPressed
            )
            .frame(minHeight: alturaMinima)
            .contentShape(Rectangle())
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, isPressed in
                isPressed
            }
    }
}

/// Estilo tátil para chips e pílulas compactas (escala 0,94, mola 380/24).
/// Garante que o alvo de toque permaneça ≥ 44 pt no layout do container.
/// Com Reduzir Movimento ativo: sem escala (1,0 imediato), mantendo atenuação de opacidade (0,92).
public struct EstiloChipTatil: ButtonStyle {
    public let reduceMotion: Bool
    public let scale: CGFloat

    @Environment(\.accessibilityReduceMotion) private var envReduceMotion

    public init(reduceMotion: Bool = false, scale: CGFloat = FrilaMovimento.pressScaleChip) {
        self.reduceMotion = reduceMotion
        self.scale = scale
    }

    public func makeBody(configuration: Configuration) -> some View {
        let isReduceActive = reduceMotion || envReduceMotion
        configuration.label
            .scaleEffect(isReduceActive ? 1.0 : (configuration.isPressed ? scale : 1.0))
            .opacity(configuration.isPressed ? 0.92 : 1.0)
            .animation(
                FrilaMovimento.animacao(FrilaMovimento.molaTatilChip, reduzir: isReduceActive),
                value: configuration.isPressed
            )
            .frame(minHeight: FrilaMetrica.alvoMinimo)
            .contentShape(Rectangle())
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, isPressed in
                isPressed
            }
    }
}

public extension ButtonStyle where Self == EstiloBotaoTatil {
    static var tatil: EstiloBotaoTatil { EstiloBotaoTatil() }
    static func tatil(
        reduceMotion: Bool = false,
        scale: CGFloat = FrilaMovimento.pressScaleBotao,
        alturaMinima: CGFloat = FrilaMetrica.alvoMinimo
    ) -> EstiloBotaoTatil {
        EstiloBotaoTatil(reduceMotion: reduceMotion, scale: scale, alturaMinima: alturaMinima)
    }
}

public extension ButtonStyle where Self == EstiloChipTatil {
    static var chipTatil: EstiloChipTatil { EstiloChipTatil() }
    static func chipTatil(reduceMotion: Bool = false, scale: CGFloat = FrilaMovimento.pressScaleChip) -> EstiloChipTatil {
        EstiloChipTatil(reduceMotion: reduceMotion, scale: scale)
    }
}

/// Os dois botões do sistema do Fabrício (`Botoes.swift` do redesign; DESIGN.md do protótipo, "Componentes").
/// O toque troca a cor do fundo em 120 ms (D-DS-03), sem encolher o botão.
public struct EstiloDoBotaoFrila: ButtonStyle {
    public enum Papel: Equatable, Sendable { case primario, secundario }

    private let papel: Papel
    private let emConferencia: Bool
    private let alturaMinima: CGFloat
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento

    public init(papel: Papel, emConferencia: Bool = false, alturaMinima: CGFloat = FrilaMetrica.alturaDoCampo) {
        self.papel = papel
        self.emConferencia = emConferencia
        self.alturaMinima = alturaMinima
    }

    /// As cores de cada estado. O primário em conferência (desligado ou esperando a resposta) fica no lugar, com o
    /// mesmo rótulo, em `borda` e `textoSecundario`: é o único estado desabilitado do produto.
    public static func cores(papel: Papel, emConferencia: Bool, pressionado: Bool) -> (fundo: Color, rotulo: Color, borda: Color?) {
        switch papel {
        case .primario where emConferencia: (FrilaCor.borda, FrilaCor.textoSecundario, nil)
        case .primario: (pressionado ? FrilaCor.acaoPressionada : FrilaCor.acao, FrilaCor.sobreAcao, nil)
        case .secundario: (pressionado ? FrilaCor.superficiePressionada : FrilaCor.superficie, FrilaCor.texto, FrilaCor.borda)
        }
    }

    public func makeBody(configuration: Configuration) -> some View {
        let cores = Self.cores(papel: papel, emConferencia: emConferencia, pressionado: configuration.isPressed)
        let forma = FrilaForma.capsulaQueCresce(alturaMinima: alturaMinima)
        configuration.label
            .font(papel == .primario ? FrilaTipo.botaoPrimario : FrilaTipo.rotuloSecundario)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, FrilaEspaco.bloco)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: alturaMinima)
            .foregroundStyle(cores.rotulo)
            .background(cores.fundo, in: forma)
            .overlay { if let borda = cores.borda { forma.strokeBorder(borda, lineWidth: 1) } }
            .contentShape(forma)
            .animation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento, somenteOpacidade: true),
                       value: configuration.isPressed)
            .animation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento, somenteOpacidade: true),
                       value: emConferencia)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressionado in pressionado }
    }
}

/// Botão primário: cápsula da `acao` (laranja), rótulo branco em negrito de 20 pt. No máximo um por tela.
public struct BotaoPrimario: View {
    private let titulo: Text
    private let carregando: Bool
    private let alturaMinima: CGFloat
    private let acao: () -> Void
    @Environment(\.isEnabled) private var habilitado

    public init(_ titulo: LocalizedStringKey, carregando: Bool = false, alturaMinima: CGFloat = FrilaMetrica.alturaDoCampo,
                acao: @escaping () -> Void) {
        self.titulo = Text(titulo, bundle: bundleApresentacao)
        self.carregando = carregando
        self.alturaMinima = alturaMinima
        self.acao = acao
    }

    public init(verbatim titulo: String, carregando: Bool = false, alturaMinima: CGFloat = FrilaMetrica.alturaDoCampo,
                acao: @escaping () -> Void) {
        self.titulo = Text(verbatim: titulo)
        self.carregando = carregando
        self.alturaMinima = alturaMinima
        self.acao = acao
    }

    public var body: some View {
        // Enquanto a ação roda, o botão fica em conferência: no lugar, com o mesmo rótulo, sem indicador girando
        // (valor padrão da chave "Botão carregando" do Laboratório dele, D-DS-19).
        Button(action: acao) { titulo }
            .buttonStyle(EstiloDoBotaoFrila(papel: .primario, emConferencia: carregando || !habilitado, alturaMinima: alturaMinima))
            .disabled(carregando)
            .accessibilityLabel(titulo)
            .accessibilityValue(carregando ? Text("Carregando", bundle: bundleApresentacao) : Text(verbatim: ""))
    }
}

/// Botão secundário: superfície com fio de 1 pt em `borda` e rótulo em tinta, 600 de 16 pt.
public struct BotaoSecundario: View {
    private let titulo: Text
    private let acao: () -> Void

    public init(_ titulo: LocalizedStringKey, acao: @escaping () -> Void) {
        self.titulo = Text(titulo, bundle: bundleApresentacao)
        self.acao = acao
    }

    public init(verbatim titulo: String, acao: @escaping () -> Void) {
        self.titulo = Text(verbatim: titulo)
        self.acao = acao
    }

    public var body: some View {
        Button(action: acao) { titulo }
            .buttonStyle(EstiloDoBotaoFrila(papel: .secundario))
    }
}

/// Link e ação discreta (DESIGN.md do protótipo): texto sublinhado no corpo, com alvo de 48 pt.
/// O link, em tinta, abre outra tela ou refaz um envio ("Trocar e-mail", "Reenviar código"). A ação discreta, em
/// `textoSecundario`, é só para risco e suporte (cancelar, sair, excluir, denunciar, pedir ajuda) e fica no fim da tela.
public struct EstiloDeLinkFrila: ButtonStyle {
    private let discreto: Bool
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento

    public init(discreto: Bool = false) { self.discreto = discreto }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(FrilaTipo.corpo)
            .underline()
            .foregroundStyle(discreto ? FrilaCor.textoSecundario : FrilaCor.texto)
            .multilineTextAlignment(.leading)
            .frame(minWidth: FrilaMetrica.alvoMinimo, minHeight: FrilaMetrica.alvo, alignment: .leading)
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? 0.6 : 1)
            .animation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento, somenteOpacidade: true),
                       value: configuration.isPressed)
    }
}

public extension ButtonStyle where Self == EstiloDeLinkFrila {
    static var frilaLink: EstiloDeLinkFrila { EstiloDeLinkFrila() }
    static var frilaAcaoDiscreta: EstiloDeLinkFrila { EstiloDeLinkFrila(discreto: true) }
}

public extension View {
    /// Rótulo de ação de risco (cancelar turno, excluir conta, remover foto). No sistema do Fabrício o produto não usa
    /// vermelho: a ação de risco tem o desenho do botão secundário, e a consequência vem escrita na confirmação.
    /// O nome ficou de quando era uma cápsula de contorno vermelho.
    func capsulaDestrutiva() -> some View {
        font(FrilaTipo.rotuloSecundario)
            .multilineTextAlignment(.center)
            .foregroundStyle(FrilaCor.texto)
            .padding(.horizontal, FrilaEspaco.bloco)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alturaDoCampo)
            .background(FrilaCor.superficie, in: FrilaForma.capsulaQueCresce())
            .overlay(FrilaForma.capsulaQueCresce().strokeBorder(FrilaCor.borda, lineWidth: 1))
            .contentShape(FrilaForma.capsulaQueCresce())
    }
}

/// Campo de texto (DESIGN.md do protótipo): 48 pt, `superficie`, fio em `bordaDoCampo`, raio 16; com foco, o fio
/// vira 2 pt em tinta. O título é a dica dentro do campo e o nome acessível; o rótulo visível acima, em rótulo de
/// grupo, é de quem monta a tela. `emFoco` vem do `@FocusState` da tela, para o campo não ter um foco só dele.
public struct CampoFrila: View {
    @Environment(\.erroDeCampoFrila) private var erroDeCampo
    private let titulo: Text
    private let emFoco: Bool
    @Binding private var texto: String

    public init(_ titulo: LocalizedStringKey, texto: Binding<String>, emFoco: Bool = false) {
        self.titulo = Text(titulo, bundle: bundleApresentacao)
        self.emFoco = emFoco
        _texto = texto
    }

    public init(verbatim titulo: String, texto: Binding<String>, emFoco: Bool = false) {
        self.titulo = Text(verbatim: titulo)
        self.emFoco = emFoco
        _texto = texto
    }

    public var body: some View {
        TextField(text: $texto, prompt: titulo.foregroundStyle(FrilaCor.textoSecundario)) { titulo }
            .textFieldStyle(.plain)
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .caixaDoCampoFrila(emFoco: emFoco)
            .accessibilityLabel(titulo)
            .modifier(ErroLidoComoValor(texto: texto, erro: erroDeCampo))
    }
}

/// A caixa do campo, para os campos que não são o `CampoFrila` (máscara, seletor): a mesma superfície, o mesmo fio
/// e o mesmo foco.
public struct CaixaDoCampoFrila: ViewModifier {
    private let emFoco: Bool
    private let aoTocar: (() -> Void)?

    public init(emFoco: Bool = false, aoTocar: (() -> Void)? = nil) {
        self.emFoco = emFoco
        self.aoTocar = aoTocar
    }

    public func body(content: Content) -> some View {
        let forma = RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous)
        let base = content
            .padding(.horizontal, FrilaEspaco.bloco)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alturaDoCampo, alignment: .leading)
            .background {
                ZStack {
                    RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous)
                        .fill(FrilaCor.superficieDoCampo)
                    #if canImport(UIKit) && os(iOS)
                    FrilaCaixaFocoBridge(aoTocar: aoTocar)
                        .accessibilityHidden(true)
                    #endif
                }
            }
            .overlay(forma.strokeBorder(emFoco ? FrilaCor.texto : FrilaCor.bordaDoCampo, lineWidth: emFoco ? 2 : 1))
        if let aoTocar {
            base
                .contentShape(Rectangle())
                .onTapGesture(perform: aoTocar)
        } else {
            base
        }
    }
}

#if canImport(UIKit) && os(iOS)

/// Garante que tocar em qualquer ponto da caixa (inclusive padding/borda fora da linha intrínseca
/// do `TextField` ou `CampoMascara`) foque o campo de texto correspondente no 1º toque.
private struct FrilaCaixaFocoBridge: UIViewRepresentable {
    var aoTocar: (() -> Void)?

    func makeUIView(context: Context) -> FrilaCaixaFocoView {
        let view = FrilaCaixaFocoView()
        view.aoTocar = aoTocar
        return view
    }

    func updateUIView(_ uiView: FrilaCaixaFocoView, context: Context) {
        uiView.aoTocar = aoTocar
    }
}

private final class FrilaCaixaFocoView: UIView {
    var aoTocar: (() -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isAccessibilityElement = false
        accessibilityElementsHidden = true
        let tap = UITapGestureRecognizer(target: self, action: #selector(aoTocarNaCaixa))
        tap.cancelsTouchesInView = false
        addGestureRecognizer(tap)
    }

    required init?(coder: NSCoder) { nil }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard self.point(inside: point, with: event) else { return nil }
        return encontrarCampoNaCaixa() != nil || aoTocar != nil ? self : nil
    }

    @objc private func aoTocarNaCaixa() {
        aoTocar?()
        if let campo = encontrarCampoNaCaixa(), !campo.isFirstResponder {
            campo.becomeFirstResponder()
        }
    }

    private func encontrarCampoNaCaixa() -> UIView? {
        guard let window else { return nil }
        let caixaNaJanela = convert(bounds, to: window).insetBy(dx: -2, dy: -2)
        var ancestral = superview
        for _ in 0..<4 {
            guard let atual = ancestral else { break }
            if let encontrado = buscarCampo(em: atual, dentroDe: caixaNaJanela, janela: window) {
                return encontrado
            }
            ancestral = atual.superview
        }
        return nil
    }

    private func buscarCampo(em view: UIView, dentroDe caixa: CGRect, janela: UIWindow) -> UIView? {
        if (view is UITextField || view is UITextView), view.isUserInteractionEnabled, !view.isHidden {
            let rect = view.convert(view.bounds, to: janela)
            if !rect.isEmpty, caixa.intersects(rect) {
                return view
            }
        }
        for subview in view.subviews where !subview.isHidden {
            if let encontrado = buscarCampo(em: subview, dentroDe: caixa, janela: janela) {
                return encontrado
            }
        }
        return nil
    }
}
#endif

public extension View {
    func caixaDoCampoFrila(emFoco: Bool = false, aoTocar: (() -> Void)? = nil) -> some View {
        modifier(CaixaDoCampoFrila(emFoco: emFoco, aoTocar: aoTocar))
    }

    /// Barra "OK" acima de teclados numéricos/decimais sem tecla Return.
    func frilaBarraOkNoTeclado(quando ativo: Bool = true, fechar: @escaping () -> Void) -> some View {
        toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                if ativo {
                    Spacer()
                    Button(String(localized: "OK", bundle: bundleApresentacao)) {
                        fechar()
                    }
                }
            }
        }
    }
}


/// Faz o erro do campo ser lido como parte do valor ("texto, Erro: mensagem") e não como dica,
/// que o VoiceOver pode omitir. Sem erro, o campo mantém o valor padrão do sistema.
struct ErroLidoComoValor: ViewModifier {
    let texto: String
    let erro: String?

    static func valor(texto: String, erro: String?) -> String? {
        guard let erro, !erro.isEmpty else { return nil }
        let prefixo = String(localized: "Erro: ", bundle: bundleApresentacao)
        return texto.isEmpty ? prefixo + erro : "\(texto), \(prefixo)\(erro)"
    }

    func body(content: Content) -> some View {
        if let valor = Self.valor(texto: texto, erro: erro) {
            content.accessibilityValue(Text(verbatim: valor))
        } else {
            content
        }
    }
}

public struct CampoCodigo: View {
    @Environment(\.erroDeCampoFrila) private var erroDeCampo
    @Binding private var codigo: String

    public init(codigo: Binding<String>) { _codigo = codigo }

    public var body: some View {
        TextField(text: $codigo, prompt: Text("Código de acesso", bundle: bundleApresentacao)) {
            Text("Código de acesso", bundle: bundleApresentacao)
        }
            .keyboardType(.numberPad)
            .textContentType(.oneTimeCode)
            .font(FrilaTipo.secao.monospacedDigit())
            .multilineTextAlignment(.center)
            .padding(.horizontal, FrilaEspaco.medio)
            .frame(minHeight: FrilaMetrica.alturaDoCampo)
            .background(FrilaCor.superficieDoCampo, in: RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous).strokeBorder(FrilaCor.bordaDoCampo, lineWidth: 1))
            .accessibilityHint(Text("Digite os seis números enviados para seu e-mail", bundle: bundleApresentacao))
            .modifier(ErroLidoComoValor(texto: codigo, erro: erroDeCampo))
    }
}

public struct FiltroPill: View {
    private let titulo: Text
    private let selecionado: Bool
    private let acao: () -> Void

    public init(_ titulo: LocalizedStringKey, selecionado: Bool, acao: @escaping () -> Void) {
        self.titulo = Text(titulo, bundle: bundleApresentacao)
        self.selecionado = selecionado
        self.acao = acao
    }

    public init(verbatim titulo: String, selecionado: Bool, acao: @escaping () -> Void) {
        self.titulo = Text(verbatim: titulo)
        self.selecionado = selecionado
        self.acao = acao
    }

    public static func valorAcessibilidade(selecionado: Bool) -> String {
        selecionado ? String(localized: "filtro ativo", bundle: bundleApresentacao) : ""
    }

    /// Duração do pop de seleção antes de a mola devolver o chip ao tamanho normal.
    private static let duracaoDoPop: TimeInterval = 0.12

    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @State private var emPop = false

    /// O chip não muda de largura nem de altura entre os dois estados: o mesmo peso de fonte, sem
    /// glifo extra, e o mesmo fio de 1 pt (transparente quando ativo). Só a cor troca, com uma
    /// transição curta, e o pop de mola acontece apenas ao selecionar.
    public var body: some View {
        Button(action: acao) {
            titulo
                .font(FrilaTipo.meta.weight(.medium))
                .padding(.horizontal, FrilaEspaco.faixa)
                .frame(minHeight: FrilaMetrica.alturaDoChip)
                // Chip marcado: tinta com texto branco (DESIGN.md, Chip); inativo sobre a superfície com fio em `borda`.
                .foregroundStyle(selecionado ? FrilaCor.sobreSelecao : FrilaCor.texto)
                .background(selecionado ? FrilaCor.selecao : FrilaCor.superficie, in: FrilaForma.chipQueCresce)
                .overlay(FrilaForma.chipQueCresce.strokeBorder(selecionado ? Color.clear : FrilaCor.borda, lineWidth: 1))
                .animation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento), value: selecionado)
                .scaleEffect(emPop ? FrilaMotion.chipOvershootScale : 1)
                .animation(FrilaMovimento.animacao(FrilaMotion.chipActivationSpring, reduzir: reduzirMovimento), value: emPop)
                // Chip visual de 36 pt dentro de um alvo de toque de 48 pt.
                .frame(minHeight: FrilaMetrica.alvo)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onChange(of: selecionado) { antes, agora in
            guard agora, !antes, !reduzirMovimento else { return }
            emPop = true
            DispatchQueue.main.asyncAfter(deadline: .now() + Self.duracaoDoPop) { emPop = false }
        }
        .sensoryFeedback(.selection, trigger: selecionado)
        .accessibilityAddTraits(selecionado ? .isSelected : [])
        .accessibilityValue(Self.valorAcessibilidade(selecionado: selecionado))
    }
}

/// Selo de status da pele nova (DESIGN.md, Selo de status): retângulo de raio 10 e 28 pt de altura mínima, 15 pt em peso 600,
/// ícone opcional de 16 pt a 4 pt do texto. Não é interativo (a cápsula toca, o selo informa) e cresce com o Dynamic Type.
public struct SeloDeStatus: View {
    public enum Estilo: Equatable, Sendable {
        /// Urgência: roxo com texto branco (4,5:1).
        case urgencia
        /// Por seleção, aguardando a casa, concluído: contorno em `borda` sobre o fundo, texto em tinta.
        case contorno
        /// "Você foi escolhida" e "Confirmado": amarelo com tinta fixa (15:1).
        case destaque
        /// "A caminho" e "Presença marcada": a tinta, com texto invertido.
        case andamento
        /// "Vaga fechou": tinta suave, com texto invertido.
        case encerrado
    }

    private let titulo: Text
    private let estilo: Estilo
    private let icone: String?

    public init(_ titulo: LocalizedStringKey, estilo: Estilo, icone: String? = nil) {
        self.titulo = Text(titulo, bundle: bundleApresentacao)
        self.estilo = estilo
        self.icone = icone
    }

    public init(verbatim titulo: String, estilo: Estilo, icone: String? = nil) {
        self.titulo = Text(verbatim: titulo)
        self.estilo = estilo
        self.icone = icone
    }

    public static func cores(_ estilo: Estilo) -> (fundo: Color, texto: Color, borda: Color?) {
        switch estilo {
        case .urgencia: (FrilaCor.destaqueRoxo, FrilaCor.sobreAcao, nil)
        case .contorno: (FrilaCor.fundo, FrilaCor.texto, FrilaCor.borda)
        case .destaque: (FrilaCor.destaqueAmarelo, FrilaCor.sobreDestaque, nil)
        case .andamento: (FrilaCor.primaria, FrilaCor.sobrePrimaria, nil)
        case .encerrado: (FrilaCor.textoSecundario, FrilaCor.sobrePrimaria, nil)
        }
    }

    public var body: some View {
        let cores = Self.cores(estilo)
        HStack(spacing: FrilaEspaco.minimo) {
            if let icone {
                Image(systemName: icone)
                    .font(FrilaTipo.meta.weight(.semibold))
                    .accessibilityHidden(true)
            }
            titulo
                .font(FrilaTipo.meta.weight(.semibold))
                .fixedSize(horizontal: false, vertical: true)
        }
        // Selo com borda: ela conta dentro do padding (3×7), para todo selo ter a mesma altura.
        .padding(.horizontal, cores.borda == nil ? FrilaEspaco.pequeno : 7)
        .padding(.vertical, cores.borda == nil ? FrilaEspaco.minimo : 3)
        .frame(minHeight: FrilaMetrica.alturaDoSelo)
        .foregroundStyle(cores.texto)
        .background(cores.fundo, in: RoundedRectangle(cornerRadius: FrilaRaio.selo, style: .continuous))
        .overlay {
            if let borda = cores.borda {
                RoundedRectangle(cornerRadius: FrilaRaio.selo, style: .continuous).strokeBorder(borda, lineWidth: 1)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

public struct SeloReputacao: View {
    private let reputacao: Reputacao
    public init(_ reputacao: Reputacao) { self.reputacao = reputacao }

    public static func descricao(_ reputacao: Reputacao) -> String {
        guard !reputacao.semHistorico else { return String(localized: "Sem histórico", bundle: bundleApresentacao) }
        return String(localized: "\(reputacao.positivas) de \(reputacao.total) chamariam de novo", bundle: bundleApresentacao)
    }

    public static func descricaoComparecimento(_ reputacao: Reputacao) -> String? {
        guard !reputacao.semHistorico, reputacao.turnosConsiderados > 0 else { return nil }
        if reputacao.turnosConsiderados == 1 {
            return String(localized: "Compareceu a \(reputacao.turnosRealizados) de \(reputacao.turnosConsiderados) turno", bundle: bundleApresentacao)
        }
        return String(localized: "Compareceu a \(reputacao.turnosRealizados) de \(reputacao.turnosConsiderados) turnos", bundle: bundleApresentacao)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.minimo) {
            Label {
                Text(verbatim: Self.descricao(reputacao))
                    .font(FrilaTipo.nota.weight(.semibold))
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
            } icon: {
                Image(systemName: reputacao.semHistorico ? "person.crop.circle.badge.questionmark" : "person.badge.shield.checkmark")
                    .foregroundStyle(FrilaCor.textoSecundario)
            }
            if reputacao.semHistorico {
                Text(String(localized: "Ainda não há turnos considerados.", bundle: bundleApresentacao))
                    .font(FrilaTipo.nota)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                if let comparecimento = Self.descricaoComparecimento(reputacao) {
                    Text(verbatim: comparecimento)
                        .font(FrilaTipo.nota)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        // Reputação do MidFi: neutra, sem verde; o número em semibold carrega o destaque.
        .foregroundStyle(FrilaCor.textoSecundario)
        .accessibilityElement(children: .combine)
    }
}

public struct AvisoFrila: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @Environment(\.locale) private var locale

    public enum Tom: Equatable, Sendable { case informativo, alerta, erro }
    private let conteudo: ConteudoDoAnuncio
    private let tom: Tom

    public init(_ texto: String.LocalizationValue, tom: Tom = .informativo) {
        self.conteudo = .localizado(texto)
        self.tom = tom
    }

    public init(verbatim: String, tom: Tom = .informativo) {
        self.conteudo = .literal(verbatim)
        self.tom = tom
    }

    public var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: FrilaEspaco.pequeno) {
                    Image(systemName: icone)
                        .foregroundStyle(cor)
                        .accessibilityHidden(true)
                    textoView
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: FrilaEspaco.pequeno) {
                    Image(systemName: icone)
                        .foregroundStyle(cor)
                        .accessibilityHidden(true)
                    textoView
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(Text(verbatim: Self.rotuloAcessibilidade(texto: String(textoResolvido.characters), tom: tom)))
        .modifier(AnunciarAoAparecer(anuncio: .init(texto: String(textoResolvido.characters), tom: tom)))
        .font(FrilaTipo.aviso)
        .foregroundStyle(FrilaCor.texto)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(FrilaEspaco.medio)
        // Bloco de aviso: preenchimento neutro de controle, raio 16. Problema não tem cor (D-DS-13): o tom vai no
        // ícone e no prefixo falado, nunca em vermelho ou amarelo lavado.
        .background(fundo, in: RoundedRectangle(cornerRadius: FrilaRaio.interno, style: .continuous))
    }

    public static func prefixo(tom: Tom) -> String {
        switch tom {
        case .alerta:
            return String(localized: "Alerta: ", bundle: bundleApresentacao)
        case .erro:
            return String(localized: "Erro: ", bundle: bundleApresentacao)
        case .informativo:
            return ""
        }
    }

    public static func rotuloAcessibilidade(texto: String, tom: Tom) -> String {
        "\(prefixo(tom: tom))\(texto)"
    }

    private var textoResolvido: AttributedString { conteudo.resolver(locale: locale) }
    private var textoView: Text { conteudo.texto(locale: locale) }

    private var cor: Color { FrilaCor.texto }
    private var fundo: Color { FrilaCor.controle }
    private var icone: String { switch tom { case .informativo: "info.circle.fill"; case .alerta: "exclamationmark.triangle.fill"; case .erro: "xmark.octagon.fill" } }
}


public struct CartaoVaga: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    private let vaga: VagaNaLista
    private let agora: Date
    private let formatador = FormatadorFrila()
    public init(_ vaga: VagaNaLista, agora: Date = .now) {
        self.vaga = vaga
        self.agora = agora
    }

    public var body: some View {
        // Placa de museu da origem (`FrilaOpportunityCard`): entidade em caixa alta, título, grade de
        // dados entre dois fios, valor em métrica compacta; reputação fecha o cartão.
        VStack(alignment: .leading, spacing: FrilaEspaco.compacto) {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: FrilaEspaco.minimo) { cabecalho; valor }
            } else {
                // Lado a lado quando cabem numa linha; empilhados nos tamanhos grandes, em que o HStack
                // quebrava a função no meio da palavra ("Gar-çom") para caber ao lado do valor.
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .top, spacing: FrilaEspaco.compacto) { cabecalho; Spacer(minLength: 0); valor }
                    VStack(alignment: .leading, spacing: FrilaEspaco.minimo) { cabecalho; valor }
                }
            }
            VStack(alignment: .leading, spacing: FrilaEspaco.pequeno) {
                linha("clock") { Text(verbatim: FormatoDataVaga.cartao(vaga.periodo, agora: agora)) }
                linha("mappin") { Text(verbatim: localizacao) }
                linha("checkmark") { Text(verbatim: textoBeneficios) }
                linha("person") { Text(verbatim: posicoesTexto) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, FrilaEspaco.pequeno)
            .overlay(alignment: .top) { fio }
            .overlay(alignment: .bottom) { fio }
            reputacaoEstabelecimento
        }
        .font(FrilaTipo.meta)
        .foregroundStyle(FrilaCor.texto)
        .frame(maxWidth: .infinity, alignment: .leading)
        .cartaoFrila()
        .accessibilityElement(children: .combine)
        .accessibilityLabel(rotuloDeAcessibilidade)
    }

    private var fio: some View {
        Rectangle().fill(FrilaCor.divisoria).frame(height: 1).accessibilityHidden(true)
    }

    private var cabecalho: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.fio) {
            Text(verbatim: vaga.estabelecimento.nome)
                .font(FrilaTipo.resumo)
                .textCase(.uppercase)
                .fixedSize(horizontal: false, vertical: true)
            Text(verbatim: vaga.funcao.nome)
                .font(FrilaTipo.tituloDoCartao)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var valor: some View {
        VStack(alignment: dynamicTypeSize.isAccessibilitySize ? .leading : .trailing, spacing: FrilaEspaco.fio) {
            FrilaPriceTag(texto: formatador.dinheiro(vaga.valor), leitura: rotuloAcessibilidadeValor, tamanho: 28)
            Text("por pessoa", bundle: bundleApresentacao).font(FrilaTipo.nota).foregroundStyle(FrilaCor.textoSecundario)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(rotuloAcessibilidadeValor)
    }

    public var rotuloAcessibilidadeValor: String {
        FrilaMoney.spoken(cents: vaga.valor.centavos, por: "pessoa")
    }

    private func linha(_ icone: String, @ViewBuilder texto: () -> Text) -> some View {
        HStack(spacing: FrilaEspaco.pequeno) {
            Image(systemName: icone)
                .font(FrilaTipo.meta)
                .foregroundStyle(FrilaCor.textoSecundario)
                .frame(width: 16)
                .accessibilityHidden(true)

            texto()
                .font(FrilaTipo.meta)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var localizacao: String {
        let regiaoLimpa = vaga.regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines)
        let regiaoOuLocal = regiaoLimpa.isEmpty ? vaga.local : regiaoLimpa
        return "\(distancia), \(regiaoOuLocal)"
    }

    private var textoBeneficios: String {
        switch (vaga.inclusos.refeicao, vaga.inclusos.transporte) {
        case (true, true):
            return String(localized: "Refeição e transporte inclusos", bundle: bundleApresentacao)
        case (true, false):
            return String(localized: "Refeição inclusa, sem transporte", bundle: bundleApresentacao)
        case (false, true):
            return String(localized: "Sem refeição, transporte incluso", bundle: bundleApresentacao)
        case (false, false):
            return String(localized: "Sem refeição nem transporte", bundle: bundleApresentacao)
        }
    }

    private var posicoesTexto: String {
        let modo = FormatoDataVaga.modoEfetivo(modo: vaga.modo, posicoesAbertas: vaga.posicoesAbertas,
                                             inicio: vaga.periodo.inicio, agora: agora)
        return TextosDoProfissional.Lista.posicoes(vaga.posicoesAbertas, modo: modo)
    }

    @ViewBuilder
    private var reputacaoEstabelecimento: some View {
        let reputacao = vaga.estabelecimento.reputacao
        if reputacao.semHistorico {
            HStack(alignment: .top, spacing: FrilaEspaco.pequeno) {
                Image(systemName: "person.badge.shield.checkmark")
                    .font(FrilaTipo.meta)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .frame(width: 16)
                    .accessibilityHidden(true)

                Text("Ainda sem avaliações.", bundle: bundleApresentacao)
                    .font(FrilaTipo.nota.weight(.semibold))
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
            }
        } else {
            HStack(alignment: .top, spacing: FrilaEspaco.pequeno) {
                Image(systemName: "person.badge.shield.checkmark")
                    .font(FrilaTipo.meta)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .frame(width: 16)
                    .accessibilityHidden(true)

                (Text("\(reputacao.positivas) de \(reputacao.total)", bundle: bundleApresentacao)
                    .font(FrilaTipo.nota.weight(.semibold))
                    .foregroundStyle(FrilaCor.texto)
                + Text(" avaliações indicam que trabalhariam lá de novo", bundle: bundleApresentacao)
                    .font(FrilaTipo.nota)
                    .foregroundStyle(FrilaCor.textoSecundario))
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var reputacaoTexto: String {
        let reputacao = vaga.estabelecimento.reputacao
        if reputacao.semHistorico {
            return String(localized: "Ainda sem avaliações.", bundle: bundleApresentacao)
        } else {
            return String(localized: "\(reputacao.positivas) de \(reputacao.total) avaliações indicam que trabalhariam lá de novo", bundle: bundleApresentacao)
        }
    }

    public var rotuloDeAcessibilidade: String {
        let partes = [
            String(localized: "Vaga de \(vaga.funcao.nome)", bundle: bundleApresentacao),
            vaga.estabelecimento.nome,
            FormatoDataVaga.cartao(vaga.periodo, agora: agora),
            rotuloAcessibilidadeValor,
            "a \(localizacao)",
            textoBeneficios,
            posicoesTexto,
            reputacaoTexto
        ]
        return partes.joined(separator: ", ")
    }

    private var distancia: String {
        formatador.distancia(vaga.distanciaKm)
    }
}

public struct RespostaSimNao: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @Binding private var resposta: Bool?
    private let rotuloAcessibilidade: Text

    public init(resposta: Binding<Bool?>, rotuloAcessibilidade: LocalizedStringKey = "Chamaria de novo?") {
        self._resposta = resposta
        self.rotuloAcessibilidade = Text(rotuloAcessibilidade, bundle: bundleApresentacao)
    }

    public init(resposta: Binding<Bool?>, verbatim rotuloAcessibilidade: String) {
        self._resposta = resposta
        self.rotuloAcessibilidade = Text(verbatim: rotuloAcessibilidade)
    }

    public var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: FrilaEspaco.pequeno))
            : AnyLayout(HStackLayout(spacing: FrilaEspaco.pequeno))
        layout {
            escolha("Sim", valor: true, icone: "hand.thumbsup.fill")
            escolha("Não", valor: false, icone: "hand.thumbsdown.fill")
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(rotuloAcessibilidade)
    }

    public static func exibeCheckmark(opcao: Bool, resposta: Bool?) -> Bool {
        opcao == resposta
    }

    private func escolha(_ titulo: LocalizedStringKey, valor: Bool, icone: String) -> some View {
        Button { resposta = valor } label: {
            HStack(spacing: FrilaEspaco.minimo) {
                if Self.exibeCheckmark(opcao: valor, resposta: resposta) {
                    Image(systemName: "checkmark")
                        .accessibilityIdentifier(valor ? "icone-checkmark-sim" : "icone-checkmark-nao")
                }
                Label {
                    Text(titulo, bundle: bundleApresentacao)
                } icon: {
                    Image(systemName: icone)
                }
            }
            .font(FrilaTipo.botao)
            .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alturaDoCampo)
            .foregroundStyle(resposta == valor ? FrilaCor.sobreSelecao : FrilaCor.texto)
            .background(resposta == valor ? FrilaCor.selecao : FrilaCor.superficie, in: FrilaForma.capsulaQueCresce())
            .overlay(FrilaForma.capsulaQueCresce().strokeBorder(resposta == valor ? Color.clear : FrilaCor.borda, lineWidth: 1))
            .animation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento), value: resposta)
            .contentShape(FrilaForma.capsulaQueCresce())
        }
        .buttonStyle(.tatil)
        .accessibilityLabel(Text(titulo, bundle: bundleApresentacao))
        .accessibilityValue(FrilaAcessibilidade.textoSelecao(selecionado: resposta == valor))
        .accessibilityAddTraits(resposta == valor ? .isSelected : [])
        .accessibilityIdentifier(valor ? "resposta-sim" : "resposta-nao")
    }
}

public enum FrilaAcessibilidade {
    public static func valorSelecao(selecionado: Bool) -> String {
        selecionado
            ? String(localized: "Selecionado", bundle: bundleApresentacao)
            : String(localized: "Não selecionado", bundle: bundleApresentacao)
    }

    public static func textoSelecao(selecionado: Bool) -> Text {
        Text(selecionado ? "Selecionado" : "Não selecionado", bundle: bundleApresentacao)
    }
}

public struct FolhaFrila<Conteudo: View>: View {
    private let titulo: Text
    @ViewBuilder private let conteudo: () -> Conteudo
    public init(_ titulo: LocalizedStringKey, @ViewBuilder conteudo: @escaping () -> Conteudo) { self.titulo = Text(titulo, bundle: bundleApresentacao); self.conteudo = conteudo }
    public init(verbatim titulo: String, @ViewBuilder conteudo: @escaping () -> Conteudo) { self.titulo = Text(verbatim: titulo); self.conteudo = conteudo }

    public var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.medio) {
            Capsule().fill(FrilaCor.puxador).frame(width: 36, height: 5).frame(maxWidth: .infinity).accessibilityHidden(true)
            titulo
                .font(FrilaTipo.tituloDaFolha)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            conteudo()
        }
        .padding(FrilaEspaco.grande)
        .background(FrilaCor.superficie)
        .elevacaoFrila(.folha)
    }
}

public extension FrilaMoney {
    static func spoken(_ valor: Dinheiro, por unidade: String? = nil) -> String {
        spoken(cents: valor.centavos, por: unidade)
    }
}

public extension FormatadorFrila {
    func dinheiroFalado(_ valor: Dinheiro, por unidade: String? = nil) -> String {
        FrilaMoney.spoken(cents: valor.centavos, por: unidade)
    }
}
