import FrilaDominio
import SwiftUI

private struct SaidaDaContaExcluidaChave: EnvironmentKey {
    static let defaultValue: SaidaDaContaExcluida? = nil
}

extension EnvironmentValues {
    /// Posta na raiz do app: vale para a exclusão aberta de qualquer tela.
    public var saidaDaContaExcluida: SaidaDaContaExcluida? {
        get { self[SaidaDaContaExcluidaChave.self] }
        set { self[SaidaDaContaExcluidaChave.self] = newValue }
    }
}

/// Exclusão de conta (#25): o aviso, o que acontece, os turnos futuros, a confirmação e o botão da exclusão, tudo no
/// conteúdo rolável, nessa ordem. O Fabrício não desenhou esta tela: extrapolada do sistema (ação de risco sem laranja
/// e sem vermelho; a consequência vem escrita, e o botão repete a ação).
public struct TelaExclusaoDeConta: View {
    @State private var viewModel: ExclusaoDeContaViewModel
    @State private var mostrarDialogoConfirmacao = false
    @State private var confirmouNoDialogo = false
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @Environment(\.saidaDaContaExcluida) private var saidaDaContaExcluida
    @Environment(AvisoDeContaExcluida.self) private var avisoDaEntrada: AvisoDeContaExcluida?
    private let formatador = FormatadorFrila()

    public init(viewModel: ExclusaoDeContaViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    private static let idDoAviso = "aviso-erro-exclusao"

    public var body: some View {
        ScrollViewReader { leitor in
            conteudo
                // O aviso nasce no fim do conteúdo, fora da vista de quem voltou da janela da Apple: a tela vai até ele.
                .onChange(of: viewModel.excluindo) { _, excluindo in
                    guard !excluindo, viewModel.mensagemErro != nil else { return }
                    Task { @MainActor in
                        await Task.yield()
                        withAnimation(FrilaMovimento.animacao(.default, reduzir: reduzirMovimento)) {
                            leitor.scrollTo(Self.idDoAviso, anchor: .top)
                        }
                    }
                }
        }
    }

    private var conteudo: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                Text(verbatim: TextosExclusaoDeConta.titulo)
                    .font(FrilaTipo.tituloDaTela)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)

                avisoPrincipal
                secaoConsequencias
                secaoTurnosFuturos
                secaoConfirmacao
                acaoDeExcluir
            }
            .padding(.top, FrilaEspaco.item)
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.bottom, FrilaEspaco.secao)
            .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(FrilaCor.fundo.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(FrilaCor.fundo, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .task { await viewModel.carregar() }
        // A exclusão só começa com a folha já fechada: a janela da Apple não é pedida durante a transição.
        .sheet(isPresented: $mostrarDialogoConfirmacao, onDismiss: excluirSeConfirmou) { confirmacaoFinal }
        .accessibilityIdentifier("tela-exclusao-de-conta")
    }

    /// Confirmação da ação irreversível. Era um `confirmationDialog` do sistema, e nos tamanhos de
    /// acessibilidade o título e a mensagem empurravam o Cancelar para fora da tela (QA de 04/10).
    /// Aqui o texto rola e os dois botões ficam presos ao rodapé, o Cancelar primeiro.
    private var confirmacaoFinal: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                // Só com texto grande: no tamanho padrão a palavra desce inteira para a linha de baixo, sem hífen.
                Text(verbatim: tamanhoDoTexto.isAccessibilitySize
                    ? Self.tituloComHifen(TextosExclusaoDeConta.dialogoTitulo)
                    : TextosExclusaoDeConta.dialogoTitulo)
                    .accessibilityLabel(Text(verbatim: TextosExclusaoDeConta.dialogoTitulo))
                    .font(FrilaTipo.tituloDaTela)
                    .foregroundStyle(FrilaCor.texto)
                    .lineLimit(nil)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: TextosExclusaoDeConta.dialogoMensagem)
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.texto)
                    .lineLimit(nil)
                    .fixedSize(horizontal: false, vertical: true)
                if viewModel.vaiPedirApple {
                    Text(verbatim: TextosExclusaoDeConta.avisoDaApple)
                        .font(FrilaTipo.corpo)
                        .foregroundStyle(FrilaCor.texto)
                        .lineLimit(nil)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("aviso-apple-exclusao-dialogo")
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, FrilaEspaco.grupo)
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.bottom, FrilaEspaco.grupo)
        }
        .rodapeAncorado {
            BotaoSecundario(verbatim: TextosExclusaoDeConta.cancelar) {
                mostrarDialogoConfirmacao = false
            }
            .accessibilityIdentifier("botao-cancelar-exclusao-dialogo")

            Button(role: .destructive) {
                confirmouNoDialogo = true
                mostrarDialogoConfirmacao = false
            } label: {
                Text(verbatim: TextosExclusaoDeConta.dialogoConfirmar)
                    .capsulaDestrutiva()
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("botao-confirmar-exclusao-dialogo")
        }
        .background(FrilaCor.fundo.ignoresSafeArea())
        .task { await viewModel.atualizarAvisoDaApple() }
        .presentationDetents([.large])
        .presentationCornerRadius(FrilaRaio.folha)
        .presentationDragIndicator(.visible)
    }

    /// A saída do app, deixando na entrada o aviso de que a conta foi excluída.
    private var saidaComAviso: SaidaDaContaExcluida? {
        guard let saidaDaContaExcluida else { return nil }
        return { [viewModel, avisoDaEntrada] conta in
            avisoDaEntrada?.texto = TextosExclusaoDeConta.contaExcluida(turnosCancelados: viewModel.turnosCancelados)
            let saiu = await saidaDaContaExcluida(conta)
            if !saiu { avisoDaEntrada?.texto = nil }
            return saiu
        }
    }

    private func excluirSeConfirmou() {
        guard confirmouNoDialogo else { return }
        confirmouNoDialogo = false
        Task { await viewModel.confirmarExclusao(saindoPor: saidaComAviso) }
    }

    /// Em texto grande a palavra mais longa do título não cabe na linha e quebrava no meio, sem hífen. O hífen
    /// opcional (U+00AD) só aparece onde a palavra precisa quebrar, e o rótulo falado segue sem ele.
    private static func tituloComHifen(_ titulo: String) -> String {
        titulo.replacingOccurrences(of: "definitivamente", with: "definitiva\u{00AD}mente")
    }

    private var avisoPrincipal: some View {
        AvisoFrila(verbatim: TextosExclusaoDeConta.avisoConsequencias, tom: .alerta)
            .accessibilityIdentifier("aviso-consequencias-exclusao")
    }

    private var secaoConsequencias: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
            rotuloDeSecao(TextosExclusaoDeConta.secaoOQueAcontece)

            FrilaLinhaDeDado(icone: "person.crop.circle.badge.minus") {
                Text(verbatim: TextosExclusaoDeConta.consequenciaDados)
            }
            FrilaLinhaDeDado(icone: "calendar.badge.minus") {
                Text(verbatim: TextosExclusaoDeConta.consequenciaTurnos)
            }
            FrilaLinhaDeDado(icone: "clock.badge.xmark") {
                Text(verbatim: TextosExclusaoDeConta.consequenciaPrazo)
            }
        }
    }

    private func rotuloDeSecao(_ texto: String) -> some View {
        Text(verbatim: texto)
            .font(FrilaTipo.rotuloDeGrupo)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityAddTraits(.isHeader)
    }

    private var secaoTurnosFuturos: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotuloDeSecao(TextosExclusaoDeConta.tituloTurnosFuturos)

            if viewModel.carregandoTurnos {
                HStack(spacing: FrilaEspaco.item) {
                    ProgressView()
                    Text(verbatim: TextosExclusaoDeConta.carregandoTurnos)
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.textoSecundario)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else if viewModel.turnosFuturos.isEmpty && !viewModel.listaTurnosIndisponivel {
                Text(verbatim: TextosExclusaoDeConta.semTurnosFuturos)
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .accessibilityIdentifier("texto-sem-turnos-futuros")
            } else if !viewModel.turnosFuturos.isEmpty {
                FrilaGrupoDeLinhas(linhasComIcone: false) {
                    ForEach(viewModel.turnosFuturos) { turno in
                        VStack(alignment: .leading, spacing: FrilaEspaco.fio) {
                            Text(verbatim: turno.vaga.funcao)
                                .font(FrilaTipo.nome)
                                .foregroundStyle(FrilaCor.texto)
                            Text(verbatim: turno.contraparte.nome)
                                .font(FrilaTipo.apoio)
                                .foregroundStyle(FrilaCor.textoSecundario)
                            Text(verbatim: formatador.intervalo(turno.vaga.periodo))
                                .font(FrilaTipo.apoio)
                                .foregroundStyle(FrilaCor.textoSecundario)
                            Text(verbatim: DadoRemovido.endereco(turno.vaga.local))
                                .font(FrilaTipo.apoio)
                                .foregroundStyle(FrilaCor.textoSecundario)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(FrilaMedidaDeLinha.margem)
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("item-turno-futuro-\(turno.id)")
                    }
                }
            }
            if let aviso = viewModel.avisoListaTurnos {
                AvisoFrila(verbatim: aviso, tom: .informativo)
                    .accessibilityIdentifier("aviso-lista-turnos-exclusao")
                if viewModel.listaTurnosIndisponivel {
                    BotaoSecundario(verbatim: TextosExclusaoDeConta.tentarNovamente) {
                        Task { await viewModel.carregar() }
                    }
                }
            }
        }
    }

    private var secaoConfirmacao: some View {
        Toggle(isOn: $viewModel.confirmouConsequencias) {
            Text(verbatim: TextosExclusaoDeConta.confirmacaoCheck)
                .font(FrilaTipo.rotuloSecundario)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
        .toggleStyle(.switch)
        .tint(FrilaCor.selecao)
        .frame(minHeight: FrilaMetrica.alvo)
        .accessibilityIdentifier("toggle-confirmar-consequencias")
    }

    /// A mensagem do erro e o botão, no fim do conteúdo, depois da confirmação.
    @ViewBuilder
    private var acaoDeExcluir: some View {
        VStack(spacing: FrilaEspaco.item) {
            if let erro = viewModel.mensagemErro {
                AvisoFrila(verbatim: erro, tom: .alerta)
                    .accessibilityIdentifier(Self.idDoAviso)
                    .id(Self.idDoAviso)
            }
            botaoExcluir
            if viewModel.podeExcluirSemApple {
                BotaoSecundario(verbatim: TextosExclusaoDeConta.excluirMesmoAssim) {
                    Task { await viewModel.confirmarExclusao(saindoPor: saidaComAviso, semApple: true) }
                }
                .disabled(!viewModel.confirmouConsequencias || viewModel.excluindo)
                .accessibilityIdentifier("botao-excluir-mesmo-assim")
            }
        }
    }

    /// Com "Excluir mesmo assim" ao lado, o botão principal diz o que ele faz: pede a Apple outra vez.
    private var rotuloDoBotaoExcluir: String {
        if viewModel.excluindo { return TextosExclusaoDeConta.excluindo }
        return viewModel.podeExcluirSemApple ? TextosExclusaoDeConta.tentarDeNovo : TextosExclusaoDeConta.botaoExcluir
    }

    /// Ação de risco: sem laranja e sem vermelho, no desenho do botão secundário. Desligado (sem a confirmação ou
    /// enquanto exclui), fica no lugar com o fundo de controle e o rótulo em apoio.
    private var botaoExcluir: some View {
        let habilitado = viewModel.confirmouConsequencias && !viewModel.excluindo && !viewModel.exclusaoConcluida
        let forma = FrilaForma.capsulaQueCresce()
        return Button(role: .destructive) {
            mostrarDialogoConfirmacao = true
        } label: {
            Text(verbatim: rotuloDoBotaoExcluir)
                .font(FrilaTipo.rotuloSecundario)
                .multilineTextAlignment(.center)
                .foregroundStyle(habilitado ? FrilaCor.texto : FrilaCor.textoSecundario)
                .padding(.horizontal, FrilaEspaco.bloco)
                .padding(.vertical, FrilaEspaco.item)
                .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alturaDoCampo)
                .background(habilitado ? FrilaCor.superficie : FrilaCor.controle, in: forma)
                .overlay(forma.strokeBorder(FrilaCor.borda, lineWidth: 1))
                .contentShape(forma)
        }
        .buttonStyle(.plain)
        .disabled(!habilitado)
        .accessibilityIdentifier("botao-excluir-conta-definitivo")
    }
}

/// "Excluir conta" para quem parou no meio do cadastro e ainda não tem a aba Conta (App Store 5.1.1(v): quem cria
/// conta pelo app precisa poder excluí-la por ele, e com a Apple a conta nasce já na entrada). Sem cadastro não há
/// turnos a listar.
public struct ExclusaoDeContaNoCadastro: View {
    private let api: any ApiCliente
    private let aoSair: @MainActor @Sendable () -> Void
    @State private var mostrando = false
    @Environment(\.saidaDaContaExcluida) private var saidaDoApp

    /// `aoSair` é para quem guarda o passo do cadastro e precisa voltar à entrada depois da saída.
    public init(api: any ApiCliente, aoSair: @escaping @MainActor @Sendable () -> Void = {}) {
        self.api = api
        self.aoSair = aoSair
    }

    /// A saída do app, avisando depois quem guarda o passo do cadastro.
    private var saidaEVolta: SaidaDaContaExcluida? {
        guard let saidaDoApp else { return nil }
        let aoSair = self.aoSair
        return { @MainActor conta in
            let saiu = await saidaDoApp(conta)
            if saiu { aoSair() }
            return saiu
        }
    }

    public var body: some View {
        Button {
            mostrando = true
        } label: {
            Text(verbatim: TextosPerfilConta.excluir)
        }
        .buttonStyle(.frilaAcaoDiscreta)
        .accessibilityIdentifier("cadastro-excluir-conta")
        .sheet(isPresented: $mostrando) {
            NavigationStack {
                TelaExclusaoDeConta(
                    viewModel: ExclusaoDeContaViewModel(api: api, buscarTurnos: { [] }, aoConcluir: {
                        mostrando = false
                        aoSair()
                    })
                )
                .environment(\.saidaDaContaExcluida, saidaEVolta)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Button(String(localized: "Fechar", bundle: bundleApresentacao)) { mostrando = false }
                            .frame(minWidth: FrilaMetrica.alvoMinimo, minHeight: FrilaMetrica.alvoMinimo)
                            .accessibilityShowsLargeContentViewer()
                    }
                }
            }
        }
    }
}
