import FrilaDominio
import SwiftUI

/// Entrada por e-mail (#13, T6 do redesign): a marca, o título, o campo de e-mail e, ancorados embaixo, o texto
/// legal, a mensagem do envio e o botão "Receber código". Sem Apple e Google (fora do lote). A marca é o destino do
/// rótulo da abertura animada, e a arte da Turma fica entre a marca e o título.
public struct TelaEntrada: View {
    @Bindable var viewModel: EntradaViewModel
    var aoAvancarParaCodigo: (String) -> Void
    var aoEntrarComSenha: ((String) -> Void)?

    @Environment(\.colorScheme) private var esquemaDeCores
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @Environment(\.verticalSizeClass) private var classeVertical
    @State private var erroLocal: String?
    @State private var controleDoCampo = ControleDoCampoEmail()
    /// Com o teclado aberto (aqui ou na tela do código, por cima), a arte para de flutuar.
    @State private var tecladoAberto = false

    public init(
        viewModel: EntradaViewModel,
        aoAvancarParaCodigo: @escaping (String) -> Void,
        aoEntrarComSenha: ((String) -> Void)? = nil
    ) {
        self.viewModel = viewModel
        self.aoAvancarParaCodigo = aoAvancarParaCodigo
        self.aoEntrarComSenha = aoEntrarComSenha
    }

    public var body: some View {
        GeometryReader { geometry in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                        RotuloDaMarca()
                            .frame(height: 32)
                            // O rótulo do fim da abertura pousa aqui e vira este.
                            .destinoDoRotuloDaAbertura()
                        // A arte e o título formam um bloco: a base da arte esmaece no fundo e o título começa logo abaixo.
                        VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
                            // No tema escuro, em texto grande ou altura compacta a arte sai para priorizar o formulário.
                            if IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: esquemaDeCores, tamanhoDoTexto: tamanhoDoTexto, classeVertical: classeVertical) {
                                arte
                            }
                            cabecalho
                        }
                        formulario
                    }

                    Spacer(minLength: FrilaEspaco.grupo)

                    VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                        // Com texto grande, o legal desce para o fim do conteúdo: ancorado, ele tomaria a tela.
                        if tamanhoDoTexto.isAccessibilitySize {
                            textoLegal
                        }

                        Text("Classificação indicativa: 18 anos", bundle: bundleApresentacao)
                            .font(FrilaTipo.legenda)
                            .foregroundStyle(FrilaCor.textoSecundario)
                            .accessibilityIdentifier("entrada-classificacao-indicativa")

                        #if FRILA_BETA
                        SeloBeta()
                        #endif
                    }
                }
                .frame(minHeight: max(0, geometry.size.height - FrilaEspaco.grupo * 2), alignment: .top)
                .padding(.top, FrilaEspaco.grupo)
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.bottom, FrilaEspaco.grupo)
                .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(FrilaCor.fundo.ignoresSafeArea())
        }
        .navigationBarBackButtonHidden(true)
        .onChange(of: viewModel.email) { _, _ in
            if erroLocal != nil {
                erroLocal = nil
            }
            if viewModel.erro != nil {
                viewModel.erro = nil
            }
        }
        .rodapeAncorado {
            // O que o toque faz fica escrito antes do botão, no mesmo grupo.
            if !tamanhoDoTexto.isAccessibilitySize {
                textoLegal
            }

            if let erro = viewModel.erro {
                MensagemJuntoAoBotao(verbatim: erro)
                    .accessibilityIdentifier("entrada-erro")
            }

            BotaoPrimario("Receber código", carregando: viewModel.carregando) {
                // Com ghost, o primeiro toque completa e o segundo envia, como no Return.
                if controleDoCampo.completarAntesDeEnviar?() == true { return }
                executarEnvio()
            }
            .disabled(viewModel.carregando)
            .accessibilityIdentifier("entrada-receber-codigo")

            if let aoEntrarComSenha {
                Button {
                    aoEntrarComSenha(viewModel.email)
                } label: {
                    Text("Entrar com senha", bundle: bundleApresentacao)
                }
                .buttonStyle(.frilaLink)
                .disabled(viewModel.carregando)
                .accessibilityIdentifier("entrada-com-senha")
            }
        }
        .frilaKeyboardDismissScope()
        .frilaRegistrarAberturaDeLinkUITest()
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in tecladoAberto = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in tecladoAberto = false }
        #if DEBUG || FRILA_BETA
        .exemploDebugEntrada()
        #endif
    }

    private var textoLegal: some View {
        Text(Self.textoLegalComLinksSublinhados(bundle: bundleApresentacao))
            .font(FrilaTipo.legenda)
            .foregroundStyle(FrilaCor.textoSecundario)
            .tint(FrilaCor.texto)
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    public static func textoLegalComLinksSublinhados(bundle: Bundle = bundleApresentacao) -> AttributedString {
        var texto = AttributedString(
            localized: "Ao continuar, você aceita os [Termos de Uso](https://frilabr.com/termos) e a [Política de Privacidade](https://frilabr.com/privacidade).",
            bundle: bundle
        )
        for run in texto.runs where run.link != nil {
            texto[run.range].underlineStyle = .single
        }
        return texto
    }

    /// A Turma dá as boas-vindas, com a chave e o copo soltos. Decorativa: o leitor de tela pula.
    private var arte: some View {
        IlustracaoDeBoasVindas(ativa: !tecladoAberto)
            .frame(maxWidth: .infinity, maxHeight: 180)
            // A base esmaece no fundo da tela: a figura não termina num corte reto.
            .mask { Self.esmaecimentoDaBase }
            .accessibilityHidden(true)
    }

    /// Opaco até 80% da altura; dali até a base, cai para zero numa curva de suavidade dupla (6t⁵ − 15t⁴ + 10t³),
    /// sem marca onde o esmaecimento começa nem onde termina. 24 paradas para não formar faixas.
    private static let esmaecimentoDaBase = LinearGradient(
        stops: [Gradient.Stop(color: .black, location: 0)] + (0...24).map { passo in
            let t = Double(passo) / 24
            let opacidade = 1 - t * t * t * (t * (t * 6 - 15) + 10)
            return Gradient.Stop(color: .black.opacity(opacidade), location: 0.80 + 0.20 * t)
        },
        startPoint: .top, endPoint: .bottom
    )

    private var cabecalho: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text("Turnos avulsos no DF, perto de você.", bundle: bundleApresentacao)
                .font(FrilaTipo.tituloDaTela)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)

            Text("Confirmamos seu e-mail com um código de 6 dígitos uma única vez. Depois você cria sua senha para os próximos acessos.", bundle: bundleApresentacao)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var formulario: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text("E-mail", bundle: bundleApresentacao)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)

            CampoEmailComDominio(texto: $viewModel.email, habilitado: !viewModel.carregando, aoEnviar: executarEnvio, controle: controleDoCampo)
                .frame(minHeight: FrilaMetrica.alturaDoCampo)
                .zIndex(1)
                .overlay(
                    // O que falta no campo vira o contorno de 2 pt em tinta, como o foco: problema não tem cor.
                    RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous)
                        .strokeBorder(erroLocal != nil ? FrilaCor.texto : Color.clear, lineWidth: erroLocal != nil ? 2 : 0)
                        .allowsHitTesting(false)
                )
                .accessibilityLabel(Text("E-mail", bundle: bundleApresentacao))
                .accessibilityIdentifier("entrada-email")

            if let erro = erroLocal {
                MensagemJuntoAoBotao(verbatim: erro)
            }
        }
    }

    private func executarEnvio() {
        guard !viewModel.carregando else { return }

        let emailLimpo = viewModel.email.trimmingCharacters(in: .whitespacesAndNewlines)
        if emailLimpo.isEmpty {
            erroLocal = String(localized: "Digite seu e-mail para receber o código.", bundle: bundleApresentacao)
            return
        }

        guard viewModel.emailValido else {
            erroLocal = String(localized: "Confira o e-mail. Use um endereço como nome@exemplo.com.", bundle: bundleApresentacao)
            return
        }

        erroLocal = nil
        Task {
            if await viewModel.solicitarCodigo() {
                aoAvancarParaCodigo(viewModel.email)
            }
        }
    }
}
