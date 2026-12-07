import FrilaDominio
import SwiftUI
import UIKit

public struct EstadoVisibilidadeDeSenha: Equatable, Sendable {
    public private(set) var senhaVisivel: Bool
    public private(set) var confirmacaoVisivel: Bool

    public init(senhaVisivel: Bool = false, confirmacaoVisivel: Bool = false) {
        self.senhaVisivel = senhaVisivel
        self.confirmacaoVisivel = confirmacaoVisivel
    }

    public mutating func alternarSenha() {
        senhaVisivel.toggle()
    }

    public mutating func alternarConfirmacao() {
        confirmacaoVisivel.toggle()
    }

    public mutating func ocultarTudo() {
        senhaVisivel = false
        confirmacaoVisivel = false
    }
}

public struct TelaDefinirSenha: View {
    @State private var viewModel: DefinirSenhaViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.colorScheme) private var esquemaDeCores
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @Environment(\.verticalSizeClass) private var classeVertical

    private let permitirPular: Bool
    private let aoConcluir: (() -> Void)?

    @State private var campoFocado: Campo?
    @State private var visibilidade = EstadoVisibilidadeDeSenha()
    @State private var focoCampos = FocoCamposSenha()
    @State private var tecladoAberto = false

    private enum Campo: Hashable {
        case senha
        case confirmacao
    }

    @MainActor
    private final class FocoCamposSenha {
        weak var confirmacao: UITextField?

        func focarConfirmacao() -> Bool {
            guard let campo = confirmacao, campo.isEnabled, campo.window != nil else { return false }
            return campo.becomeFirstResponder()
        }
    }

    public init(
        api: any ApiCliente,
        permitirPular: Bool = false,
        manterDispositivoAtual: Bool = false,
        aoConcluir: (() -> Void)? = nil
    ) {
        _viewModel = State(initialValue: DefinirSenhaViewModel(api: api, manterDispositivoAtual: manterDispositivoAtual))
        self.permitirPular = permitirPular
        self.aoConcluir = aoConcluir
    }

    public var body: some View {
        ScrollViewReader { scrollProxy in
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
                        Text("Definir senha", bundle: bundleApresentacao)
                            .font(FrilaTipo.tituloDaTela)
                            .foregroundStyle(FrilaCor.texto)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityAddTraits(.isHeader)

                        Text("Crie ou atualize a senha desta conta para entrar sem depender do código por e-mail. Você continua podendo usar o código quando quiser.", bundle: bundleApresentacao)
                            .font(FrilaTipo.apoio)
                            .foregroundStyle(FrilaCor.textoSecundario)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }

                VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                    VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                        Text("Nova senha", bundle: bundleApresentacao)
                            .font(FrilaTipo.rotuloDeGrupo)
                            .foregroundStyle(FrilaCor.textoSecundario)

                        CampoDeSenhaComVisibilidade(
                            texto: $viewModel.senha,
                            senhaVisivel: Binding(
                                get: { visibilidade.senhaVisivel },
                                set: { novo in
                                    if novo != visibilidade.senhaVisivel {
                                        visibilidade.alternarSenha()
                                    }
                                }
                            ),
                            placeholder: String(localized: "Mínimo de 8 caracteres", bundle: bundleApresentacao),
                            rotuloAcessibilidade: String(localized: "Nova senha", bundle: bundleApresentacao),
                            identificadorCampo: "definir-senha-campo",
                            identificadorBotao: "definir-senha-alternar-visibilidade",
                            returnKeyType: .next,
                            habilitado: !viewModel.carregando,
                            estaFocado: Binding(
                                get: { campoFocado == .senha },
                                set: { focado in
                                    if focado {
                                        campoFocado = .senha
                                    } else if campoFocado == .senha {
                                        campoFocado = nil
                                    }
                                }
                            ),
                            ocultarPorSeguranca: scenePhase != .active,
                            aoSubmeter: {
                                if !focoCampos.focarConfirmacao() {
                                    campoFocado = .confirmacao
                                }
                            }
                        )
                        .frilaFormField(
                            id: "definir-senha-campo",
                            isFocused: campoFocado == .senha,
                            onDismiss: { campoFocado = nil }
                        )
                    }
                    .id(Campo.senha)

                    VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                        Text("Confirmar senha", bundle: bundleApresentacao)
                            .font(FrilaTipo.rotuloDeGrupo)
                            .foregroundStyle(FrilaCor.textoSecundario)

                        CampoDeSenhaComVisibilidade(
                            texto: $viewModel.confirmacao,
                            senhaVisivel: Binding(
                                get: { visibilidade.confirmacaoVisivel },
                                set: { novo in
                                    if novo != visibilidade.confirmacaoVisivel {
                                        visibilidade.alternarConfirmacao()
                                    }
                                }
                            ),
                            placeholder: String(localized: "Repita a nova senha", bundle: bundleApresentacao),
                            rotuloAcessibilidade: String(localized: "Confirmar senha", bundle: bundleApresentacao),
                            identificadorCampo: "definir-senha-confirmacao",
                            identificadorBotao: "definir-senha-confirmacao-alternar-visibilidade",
                            returnKeyType: .done,
                            habilitado: !viewModel.carregando,
                            estaFocado: Binding(
                                get: { campoFocado == .confirmacao },
                                set: { focado in
                                    if focado {
                                        campoFocado = .confirmacao
                                    } else if campoFocado == .confirmacao {
                                        campoFocado = nil
                                    }
                                }
                            ),
                            ocultarPorSeguranca: scenePhase != .active,
                            aoCriarCampo: { focoCampos.confirmacao = $0 },
                            aoSubmeter: { salvar() }
                        )
                        .frilaFormField(
                            id: "definir-senha-confirmacao",
                            isFocused: campoFocado == .confirmacao,
                            onDismiss: { campoFocado = nil }
                        )
                    }
                    .id(Campo.confirmacao)

                    if viewModel.concluido {
                        Text("Senha salva nesta conta.", bundle: bundleApresentacao)
                            .font(FrilaTipo.apoio)
                            .foregroundStyle(FrilaCor.texto)
                            .accessibilityIdentifier("definir-senha-sucesso")
                    }
                }
            }
            .padding(.top, FrilaEspaco.bloco)
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.bottom, FrilaEspaco.secao)
            .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(FrilaCor.fundo.ignoresSafeArea())
        .navigationTitle(Text("Senha da conta", bundle: bundleApresentacao))
        .navigationBarTitleDisplayMode(.inline)
        .rodapeAncorado {
            if let erro = viewModel.erro {
                MensagemJuntoAoBotao(verbatim: erro)
                    .accessibilityIdentifier("definir-senha-erro")
            }

            if permitirPular {
                BotaoSecundario(verbatim: String(localized: "Agora não", bundle: bundleApresentacao)) {
                    concluirOuFechar()
                }
                .disabled(viewModel.carregando)
                .accessibilityIdentifier("definir-senha-pular")
            }

            BotaoPrimario("Salvar senha", carregando: viewModel.carregando) {
                salvar()
            }
            .disabled(viewModel.carregando)
            .accessibilityIdentifier("definir-senha-salvar")
        }
        .frilaKeyboardDismissScope()
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in tecladoAberto = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in tecladoAberto = false }
        .onChange(of: viewModel.senha) { _, _ in viewModel.erro = nil }
        .onChange(of: viewModel.confirmacao) { _, _ in viewModel.erro = nil }
        .onChange(of: scenePhase) { _, novaFase in
            if novaFase != .active {
                visibilidade.ocultarTudo()
            }
        }
        .onChange(of: campoFocado) { _, novoCampo in
            guard let novoCampo else { return }
            withAnimation(FrilaMovimento.animacao(.easeInOut(duration: 0.2), reduzir: reduzirMovimento)) {
                scrollProxy.scrollTo(novoCampo, anchor: .top)
            }
        }
        .onDisappear {
            visibilidade.ocultarTudo()
        }
        }
    }

    private func salvar() {
        guard !viewModel.carregando else { return }
        visibilidade.ocultarTudo()
        campoFocado = nil
        Task {
            if await viewModel.salvar() {
                concluirOuFechar()
            }
        }
    }

    private func concluirOuFechar() {
        if let aoConcluir {
            aoConcluir()
        } else {
            dismiss()
        }
    }
}

private final class CampoSeguroInternoUITextField: UITextField {
    var aoMudarEstadoDeCaptura: (() -> Void)?

    override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        if #available(iOS 17.0, *),
           traitCollection.sceneCaptureState != previousTraitCollection?.sceneCaptureState {
            aoMudarEstadoDeCaptura?()
        }
    }
}

struct CampoDeSenhaComVisibilidade: View {
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @Binding var texto: String
    @Binding var senhaVisivel: Bool
    let placeholder: String
    let rotuloAcessibilidade: String
    let identificadorCampo: String
    let identificadorBotao: String
    let returnKeyType: UIReturnKeyType
    let habilitado: Bool
    @Binding var estaFocado: Bool
    let ocultarPorSeguranca: Bool
    var textContentType: UITextContentType = .newPassword
    var aoCriarCampo: ((UITextField) -> Void)? = nil
    let aoSubmeter: () -> Void

    var body: some View {
        HStack(spacing: FrilaEspaco.minimo) {
            CampoDeSenhaSeguroUIKit(
                texto: $texto,
                senhaVisivel: $senhaVisivel,
                placeholder: placeholder,
                rotuloAcessibilidade: rotuloAcessibilidade,
                identificadorAcessibilidade: identificadorCampo,
                returnKeyType: returnKeyType,
                habilitado: habilitado,
                estaFocado: $estaFocado,
                ocultarPorSeguranca: ocultarPorSeguranca,
                textContentType: textContentType,
                aoCriarCampo: aoCriarCampo,
                aoSubmeter: aoSubmeter
            )

            Button {
                withAnimation(FrilaMovimento.animacao(FrilaMovimento.transicaoDeEstado, reduzir: reduzirMovimento)) {
                    senhaVisivel.toggle()
                }
            } label: {
                Image(systemName: senhaVisivel ? "eye.slash" : "eye")
                    .font(.body)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .frame(width: FrilaMetrica.alvo, height: FrilaMetrica.alvo)
                    .contentShape(Rectangle())
                    .contentTransition(.opacity)
            }
            .buttonStyle(.plain)
            .disabled(!habilitado)
            .accessibilityLabel(Text(senhaVisivel ? "Ocultar senha" : "Mostrar senha", bundle: bundleApresentacao))
            .accessibilityValue(Text(senhaVisivel ? "Visível" : "Oculta", bundle: bundleApresentacao))
            .accessibilityIdentifier(identificadorBotao)
            .frilaKeyboardPassThrough(id: identificadorBotao)
        }
        .frame(minHeight: FrilaMetrica.alturaDoCampo)
        .padding(.leading, FrilaEspaco.bloco)
        .padding(.trailing, FrilaEspaco.minimo)
        .background(FrilaCor.superficie, in: RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous)
                .strokeBorder(FrilaCor.borda, lineWidth: 1)
        )
    }
}

private struct CampoDeSenhaSeguroUIKit: UIViewRepresentable {
    @Binding var texto: String
    @Binding var senhaVisivel: Bool
    let placeholder: String
    let rotuloAcessibilidade: String
    let identificadorAcessibilidade: String
    let returnKeyType: UIReturnKeyType
    let habilitado: Bool
    @Binding var estaFocado: Bool
    let ocultarPorSeguranca: Bool
    let textContentType: UITextContentType
    let aoCriarCampo: ((UITextField) -> Void)?
    let aoSubmeter: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(self)
    }

    func makeUIView(context: Context) -> CampoSeguroInternoUITextField {
        let campo = CampoSeguroInternoUITextField(frame: .zero)
        campo.delegate = context.coordinator
        campo.isSecureTextEntry = true
        campo.textContentType = textContentType
        campo.autocorrectionType = .no
        campo.spellCheckingType = .no
        campo.smartQuotesType = .no
        campo.smartDashesType = .no
        campo.smartInsertDeleteType = .no
        if #available(iOS 17.0, *) {
            campo.inlinePredictionType = .no
        }
        campo.autocapitalizationType = .none
        campo.returnKeyType = returnKeyType
        campo.font = UIFont.preferredFont(forTextStyle: .body)
        campo.adjustsFontForContentSizeCategory = true
        campo.textColor = FrilaCor.textoUIKit
        campo.tintColor = campo.textColor
        campo.backgroundColor = .clear
        campo.borderStyle = .none
        campo.clipsToBounds = true
        campo.placeholder = placeholder
        campo.accessibilityLabel = rotuloAcessibilidade
        campo.accessibilityIdentifier = identificadorAcessibilidade
        campo.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        campo.setContentHuggingPriority(.defaultLow, for: .horizontal)
        campo.addTarget(context.coordinator, action: #selector(Coordinator.textoMudou(_:)), for: .editingChanged)
        context.coordinator.configurarObservadores(em: campo)
        aoCriarCampo?(campo)
        return campo
    }

    func updateUIView(_ uiView: CampoSeguroInternoUITextField, context: Context) {
        context.coordinator.pai = self
        let emCapturaOuInativo = ocultarPorSeguranca || context.coordinator.capturaAtiva(para: uiView)
        if emCapturaOuInativo, senhaVisivel {
            Task { @MainActor in
                senhaVisivel = false
            }
        }
        let deveFicarSeguro = !senhaVisivel || emCapturaOuInativo
        if uiView.isSecureTextEntry != deveFicarSeguro {
            let offsetInicio = uiView.selectedTextRange.map {
                uiView.offset(from: uiView.beginningOfDocument, to: $0.start)
            }
            let offsetFim = uiView.selectedTextRange.map {
                uiView.offset(from: uiView.beginningOfDocument, to: $0.end)
            }
            let textoAtual = uiView.text ?? ""
            uiView.isSecureTextEntry = deveFicarSeguro
            // Ao voltar a ocultar, insertText limpa a flag interna do UIKit que apagaria o campo
            // na próxima digitação (D1), e reatribuir text em seguida evita que o iOS revele o
            // último caractere como se tivesse acabado de ser digitado.
            if deveFicarSeguro, !textoAtual.isEmpty {
                uiView.text = ""
                uiView.insertText(textoAtual)
                uiView.text = textoAtual
            }
            if let offsetInicio, let offsetFim,
               let inicio = uiView.position(from: uiView.beginningOfDocument, offset: offsetInicio),
               let fim = uiView.position(from: uiView.beginningOfDocument, offset: offsetFim) {
                uiView.selectedTextRange = uiView.textRange(from: inicio, to: fim)
            }
        }
        if uiView.text != texto {
            uiView.text = texto
        }
        uiView.isEnabled = habilitado
        uiView.placeholder = placeholder
        uiView.accessibilityLabel = rotuloAcessibilidade
        uiView.accessibilityIdentifier = identificadorAcessibilidade
        if estaFocado != context.coordinator.ultimoEstaFocadoAplicado {
            context.coordinator.ultimoEstaFocadoAplicado = estaFocado
            if estaFocado, !uiView.isFirstResponder, habilitado, uiView.window != nil {
                uiView.becomeFirstResponder()
            } else if !estaFocado, uiView.isFirstResponder {
                uiView.resignFirstResponder()
            }
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: CampoSeguroInternoUITextField, context: Context) -> CGSize? {
        let largura = proposal.width ?? uiView.intrinsicContentSize.width
        let altura = max(FrilaMetrica.alturaDoCampo, ceil(uiView.intrinsicContentSize.height))
        return CGSize(width: largura, height: altura)
    }

    @MainActor
    final class Coordinator: NSObject, UITextFieldDelegate {
        var pai: CampoDeSenhaSeguroUIKit
        var ultimoEstaFocadoAplicado: Bool = false
        private weak var campo: CampoSeguroInternoUITextField?

        init(_ pai: CampoDeSenhaSeguroUIKit) {
            self.pai = pai
        }

        deinit {
            NotificationCenter.default.removeObserver(self)
        }

        func configurarObservadores(em campo: CampoSeguroInternoUITextField) {
            self.campo = campo

            campo.aoMudarEstadoDeCaptura = { [weak self] in
                Task { @MainActor in
                    guard let self, let campo = self.campo else { return }
                    if self.capturaAtiva(para: campo), self.pai.senhaVisivel {
                        self.pai.senhaVisivel = false
                    }
                }
            }

            let centro = NotificationCenter.default
            centro.addObserver(
                self,
                selector: #selector(aoPerderFocoDeAplicacao),
                name: UIApplication.willResignActiveNotification,
                object: nil
            )
            centro.addObserver(
                self,
                selector: #selector(aoMudarCapturaDeTela),
                name: UIScreen.capturedDidChangeNotification,
                object: nil
            )
        }

        @objc private func aoPerderFocoDeAplicacao() {
            if pai.senhaVisivel {
                pai.senhaVisivel = false
            }
        }

        @objc private func aoMudarCapturaDeTela() {
            guard let campo else { return }
            if capturaAtiva(para: campo), pai.senhaVisivel {
                pai.senhaVisivel = false
            }
        }

        func capturaAtiva(para textField: UITextField) -> Bool {
            if #available(iOS 17.0, *), textField.traitCollection.sceneCaptureState == .active {
                return true
            }
            if let screen = textField.window?.windowScene?.screen, screen.isCaptured {
                return true
            }
            return UIScreen.main.isCaptured
        }

        func textFieldDidBeginEditing(_ textField: UITextField) {
            ultimoEstaFocadoAplicado = true
            if !pai.estaFocado {
                pai.estaFocado = true
            }
        }

        func textFieldDidEndEditing(_ textField: UITextField) {
            ultimoEstaFocadoAplicado = false
            if pai.estaFocado {
                pai.estaFocado = false
            }
        }

        func textFieldShouldReturn(_ textField: UITextField) -> Bool {
            pai.aoSubmeter()
            return false
        }

        @objc func textoMudou(_ textField: UITextField) {
            let novoTexto = textField.text ?? ""
            if pai.texto != novoTexto {
                pai.texto = novoTexto
            }
        }
    }
}
