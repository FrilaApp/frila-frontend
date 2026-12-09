import FrilaDominio
import SwiftUI

/// Recuperação explícita de senha nesta primeira fatia: o app ainda não possui esquema de URL nem
/// `associated-domains` configurados, então a recuperação usa `shouldCreateUser: false` para validar
/// a titularidade pelo código de 6 dígitos na conta existente (mesmo `auth.uid()`) e em seguida
/// abre a tela de definir nova senha.
public struct TelaRecuperacaoSenha: View {
    @Bindable var viewModel: RecuperacaoSenhaViewModel
    var aoVoltar: (String) -> Void
    var aoAvancarParaCodigo: (String) -> Void

    @Environment(\.colorScheme) private var esquemaDeCores
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @Environment(\.verticalSizeClass) private var classeVertical
    @FocusState private var campoFocado: Bool
    @State private var tecladoAberto: Bool = false
    @State private var tarefaDeEnvio: Task<Void, Never>?
    @State private var controleDoCampo = ControleDoCampoEmail()

    public init(
        viewModel: RecuperacaoSenhaViewModel,
        aoVoltar: @escaping (String) -> Void,
        aoAvancarParaCodigo: @escaping (String) -> Void
    ) {
        self.viewModel = viewModel
        self.aoVoltar = aoVoltar
        self.aoAvancarParaCodigo = aoAvancarParaCodigo
    }

    public var body: some View {
        ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
                        if IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: esquemaDeCores, tamanhoDoTexto: tamanhoDoTexto, classeVertical: classeVertical) {
                            IlustracaoDeBoasVindas(ativa: !tecladoAberto)
                                .frame(maxWidth: .infinity, maxHeight: 180)
                                .mask { IlustracaoDeBoasVindas.esmaecimentoDaBase }
                                .accessibilityHidden(true)
                        }

                        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                            Text("Recuperar senha", bundle: bundleApresentacao)
                                .font(FrilaTipo.tituloDaTela)
                                .foregroundStyle(FrilaCor.texto)
                                .fixedSize(horizontal: false, vertical: true)
                                .accessibilityAddTraits(.isHeader)

                            Text("Enviaremos um código de 6 dígitos para confirmar seu e-mail. Depois de validar o código, você poderá criar uma nova senha na mesma conta. Se você entrava só com código, é por aqui que cria sua senha.", bundle: bundleApresentacao)
                                .font(FrilaTipo.apoio)
                                .foregroundStyle(FrilaCor.textoSecundario)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }

                    VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                        Text("E-mail", bundle: bundleApresentacao)
                            .font(FrilaTipo.rotuloDeGrupo)
                            .foregroundStyle(FrilaCor.textoSecundario)

                        CampoEmailComDominio(
                            texto: $viewModel.email,
                            habilitado: !viewModel.carregando,
                            aoEnviar: enviarCodigo,
                            controle: controleDoCampo,
                            identificadorAcessibilidade: "recuperacao-email",
                            textContentType: .emailAddress,
                            returnKeyType: .send
                        )
                        .frame(minHeight: FrilaMetrica.alturaDoCampo)
                        .zIndex(1)
                        .accessibilityLabel(Text("E-mail", bundle: bundleApresentacao))
                        .accessibilityIdentifier("recuperacao-email")

                        if let mensagemNeutra = viewModel.mensagemNeutra {
                            Text(verbatim: mensagemNeutra)
                                .font(FrilaTipo.apoio)
                                .foregroundStyle(FrilaCor.textoSecundario)
                                .fixedSize(horizontal: false, vertical: true)
                                .accessibilityIdentifier("recuperacao-estado-neutro")
                        }
                    }
                }
                .padding(.top, FrilaEspaco.item)
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.bottom, FrilaEspaco.secao)
                .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(FrilaCor.fundo.ignoresSafeArea())
            .navigationBarBackButtonHidden(true)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        cancelarESair()
                    } label: {
                        Image(systemName: "chevron.left")
                            .foregroundStyle(FrilaCor.texto)
                            .frame(minWidth: FrilaMetrica.alvo, minHeight: FrilaMetrica.alvo)
                    }
                    .accessibilityLabel(Text("Voltar", bundle: bundleApresentacao))
                    .accessibilityIdentifier("recuperacao-voltar")
                }
            }
            .rodapeAncorado {
                if let erro = viewModel.erro {
                    MensagemJuntoAoBotao(verbatim: erro)
                        .accessibilityIdentifier("recuperacao-erro")
                }

                BotaoPrimario("Receber código", carregando: viewModel.carregando) {
                    enviarCodigo()
                }
                .disabled(viewModel.carregando)
                .accessibilityIdentifier("recuperacao-enviar-codigo")
        }
        .background(HabilitadorGestoVoltarNativo())
        .frilaKeyboardDismissScope()
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in tecladoAberto = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in tecladoAberto = false }
        .onChange(of: viewModel.email) { _, _ in
            viewModel.erro = nil
            viewModel.mensagemNeutra = nil
        }
        .onDisappear {
            tarefaDeEnvio?.cancel()
            viewModel.cancelarTentativaAtual()
        }
    }

    private func enviarCodigo() {
        if controleDoCampo.completarAntesDeEnviar?() == true { return }
        guard !viewModel.carregando else { return }
        campoFocado = false
        tarefaDeEnvio?.cancel()
        tarefaDeEnvio = Task {
            guard let resultado = await viewModel.solicitarRecuperacao(), !Task.isCancelled else { return }
            if case let .avancarParaCodigo(emailConfirmado) = resultado {
                aoAvancarParaCodigo(emailConfirmado)
            }
        }
    }

    private func cancelarESair() {
        tarefaDeEnvio?.cancel()
        viewModel.cancelarTentativaAtual()
        aoVoltar(viewModel.email)
    }
}

/// Reabilita o gesto nativo de voltar da borda esquerda quando `navigationBarBackButtonHidden(true)`
/// é usado para manter o botão `recuperacao-voltar` customizado na barra.
private struct HabilitadorGestoVoltarNativo: UIViewControllerRepresentable {
    func makeCoordinator() -> Coordenador { Coordenador() }

    func makeUIViewController(context: Context) -> Controlador {
        Controlador(coordenador: context.coordinator)
    }

    func updateUIViewController(_ uiViewController: Controlador, context: Context) {
        uiViewController.habilitar()
    }

    final class Coordenador: NSObject, UIGestureRecognizerDelegate {
        weak var navigationController: UINavigationController?

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            (navigationController?.viewControllers.count ?? 0) > 1
        }
    }

    final class Controlador: UIViewController {
        let coordenador: Coordenador

        init(coordenador: Coordenador) {
            self.coordenador = coordenador
            super.init(nibName: nil, bundle: nil)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { nil }

        override func didMoveToParent(_ parent: UIViewController?) {
            super.didMoveToParent(parent)
            habilitar()
        }

        func habilitar() {
            guard let nav = navigationController else { return }
            coordenador.navigationController = nav
            nav.interactivePopGestureRecognizer?.isEnabled = true
            nav.interactivePopGestureRecognizer?.delegate = coordenador
        }
    }
}
