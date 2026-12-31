import FrilaDominio
import SwiftUI

struct BotaoChamarDeNovo: View {
    let api: any ApiCliente
    let profissionalID: UUID
    let estabelecimentoID: UUID
    var vagaAnterior: VagaResumo?
    @State private var aberto = false
    @Environment(BloqueiosDaSessao.self) private var bloqueiosDaSessao: BloqueiosDaSessao?
    @State private var bloqueiosLocais = BloqueiosDaSessao()
    private var bloqueios: BloqueiosDaSessao { bloqueiosDaSessao ?? bloqueiosLocais }

    var body: some View {
        if !bloqueios.contem(id: profissionalID) {
            BotaoSecundario(verbatim: TextosChamadaDireta.titulo) { aberto = true }
                .accessibilityIdentifier("chamar-de-novo-\(profissionalID)")
                .sheet(isPresented: $aberto) {
                    NavigationStack {
                        TelaChamadaDireta(viewModel: ChamadaDiretaViewModel(api: api, profissionalID: profissionalID,
                            estabelecimentoID: estabelecimentoID, vagaAnterior: vagaAnterior), api: api)
                    }
                    .presentationCornerRadius(FrilaRaio.folha)
                }
        }
    }
}

/// A folha "Chamar profissional": os termos da chamada (função, horário, responsável, valor total e inclusos) e o envio.
/// Desenho (R6): rótulo visível acima de cada campo, o aviso de "preenchido com a última vaga" no topo e, ancorados
/// embaixo, o que falta e o botão laranja "Enviar chamada" (o único da folha). O resumo da chamada enviada vem no lugar
/// do formulário.
public struct TelaChamadaDireta: View {
    private enum Campo: Hashable { case responsavel, recado }

    @State private var viewModel: ChamadaDiretaViewModel
    @FocusState private var campoEmFoco: Campo?
    @Environment(\.dismiss) private var fechar
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    /// O campo do valor é do UIKit e não entra no `campoEmFoco`.
    @State private var valorEmEdicao = false
    @State private var tecladoNaTela = false
    /// O "Ok" do valor pede a volta ao cartão do "Confirmo" quando o teclado terminar de sair.
    @State private var voltaAoConfirmo = FrilaVoltaAoValor()
    private static let alvoDaVolta = "aviso-e-cartao-do-confirmo"
    /// Leva ao Acompanhar chamadas depois do envio (V11); sem ela, o resumo aparece sem o link.
    private let api: (any ApiCliente)?

    public init(viewModel: ChamadaDiretaViewModel, api: (any ApiCliente)? = nil) {
        _viewModel = State(initialValue: viewModel)
        self.api = api
    }

    /// O formulário está na tela: o recurso está ligado e a chamada ainda não saiu.
    private var formularioVisivel: Bool { viewModel.resultado == nil && viewModel.recursoHabilitado }

    private var escrevendoORecado: Bool { campoEmFoco == .recado }

    /// Digitando o valor, o rodapé sai: numa tela pequena ele cobria a chave do "Confirmo", que é o passo seguinte.
    private var digitandoOValor: Bool { valorEmEdicao && tecladoNaTela }

    private var textoEmEdicao: String { campoEmFoco == .responsavel ? viewModel.responsavel : viewModel.recado }

    public var body: some View {
        ScrollViewReader { rolagem in
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    if viewModel.carregando { EstadoCarregando() }
                    if let chamada = viewModel.resultado {
                        ResumoDaChamadaEnviada(chamada: chamada, valorCentavos: viewModel.valorCentavos,
                                               inicio: viewModel.inicio, fim: viewModel.fim,
                                               responsavel: viewModel.responsavel, api: api)
                    } else if viewModel.recursoHabilitado {
                        campos
                            .disabled(viewModel.tentativa != nil || viewModel.enviando)
                        // Em texto de acessibilidade o grupo do pé passaria de um terço da tela: vai para o fim do formulário.
                        if tamanhoDoTexto.isAccessibilitySize {
                            VStack(alignment: .leading, spacing: FrilaEspaco.item) { rodape }
                        }
                    }
                    // Sem o formulário na tela, não há botão de envio para levar a mensagem: ela vem em aviso de bloco.
                    if let erro = viewModel.erro, !formularioVisivel {
                        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                            AvisoFrila(verbatim: erro, tom: .erro)
                            if !viewModel.recursoHabilitado {
                                BotaoSecundario("Tentar novamente") { Task { await viewModel.carregar() } }
                            }
                        }
                    }
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.top, FrilaEspaco.item)
                .padding(.bottom, FrilaEspaco.grupo)
                // Preso à largura visível: nenhum controle mais largo que a tela alarga a rolagem inteira.
                .containerRelativeFrame(.horizontal)
            }
            .scrollDismissesKeyboard(.interactively)
            // Cobre também a área do teclado: sem o rodapé, apareceria o branco da folha atrás do "Ok".
            .background(FrilaCor.fundo.ignoresSafeArea())
            // V12: "Chamar de novo" fica no botão de quem já trabalhou com a casa; a folha diz o que faz.
            .navigationTitle(Text(verbatim: TextosChamadaDireta.tituloDaFolha))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { fechar() } label: { Text("Fechar", bundle: bundleApresentacao) }
                }
            }
            .modifier(FrilaVoltaAoSairDoTeclado(volta: $voltaAoConfirmo) { mostrarOConfirmo(rolagem) })
            .onChange(of: valorEmEdicao) { _, editando in
                if editando { voltaAoConfirmo.comecouAEditar() }
            }
            // O sistema rola só até o campo do valor, e aqui ele fica baixo: a chave, logo depois, ficaria sob o teclado.
            // Vale também com ela ligada, que desliga na primeira tecla. Na letra de acessibilidade o campo teria de sair.
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in
                guard valorEmEdicao, !tamanhoDoTexto.isAccessibilitySize else { return }
                rolagem.scrollTo(Self.alvoDaVolta)
            }
            .rodapeAncoradoSe(formularioVisivel && !tamanhoDoTexto.isAccessibilitySize, recolhido: digitandoOValor) { rodape }
            // O sistema rola só até a linha de texto e deixa a borda da caixa sob o rodapé. No responsável, de uma linha, a
            // caixa inteira aparece junto com o cursor, esteja ele onde estiver.
            .frilaSegueAEscrita(rolagem, escrevendo: campoEmFoco != nil, texto: textoEmEdicao, alvo: campoEmFoco ?? .recado,
                                cursorSempreNoFim: campoEmFoco == .responsavel,
                                // O teclado de texto é mais alto que o numérico e pode terminar de subir depois da troca de
                                // foco, sem o ajuste do sistema: o responsável volta a ficar inteiro à vista.
                                acompanhaOTeclado: campoEmFoco == .responsavel)
            .frilaBarraOkNoTeclado(quando: escrevendoORecado) { campoEmFoco = nil }
            // Vindo de outro campo o teclado já está aberto, sem um "abriu" para o ajuste esperar, e com a letra no máximo
            // o pé do responsável ficava sob o teclado. Sem âncora, só rola se a caixa não estiver inteira à vista.
            .onChange(of: campoEmFoco) { _, novo in
                #if DEBUG
                // Só para o teste de tela: imita a máquina lenta em que a rolagem corre antes de o teclado terminar de subir.
                if ProcessInfo.processInfo.arguments.contains("-FRILA_ATRASA_A_TROCA_DE_CAMPO") { Thread.sleep(forTimeInterval: 0.05) }
                #endif
                if novo != nil { voltaAoConfirmo.comecouAEditar() }
                if novo == .responsavel { rolagem.scrollTo(Campo.responsavel) }
            }
        }
        .alert(Text(verbatim: TextosChamadaDireta.j7Titulo), isPresented: $viewModel.mostrarJ7) {
            Button(role: .cancel) { viewModel.mostrarJ7 = false } label: { Text("Cancelar", bundle: bundleApresentacao) }
            Button {
                Task { await viewModel.enviar(confirmoRecorrencia: true) }
            } label: { Text(verbatim: TextosChamadaDireta.j7Confirmar) }
        } message: { Text(verbatim: TextosChamadaDireta.j7Mensagem) }
        .frilaTecladoNaTela($tecladoNaTela)
        .interactiveDismissDisabled(viewModel.enviando)
        .task { await viewModel.carregar() }
    }

    /// Com a chave ainda desligada, rola o mínimo até o cartão dela ficar inteiro (já inteiro, nada se mexe). Com aviso
    /// de valor o alvo começa nele, e os dois vêm juntos. Na letra de acessibilidade não cabem: o começo do alvo (o aviso,
    /// se houver) vai ao alto.
    private func mostrarOConfirmo(_ rolagem: ScrollViewProxy) {
        guard !viewModel.totalConfirmado else { return }
        rolagem.scrollTo(Self.alvoDaVolta, anchor: tamanhoDoTexto.isAccessibilitySize ? .top : nil)
    }

    /// O que o toque em "Enviar chamada" faz e o que falta para ele valer ficam logo acima do botão.
    @ViewBuilder
    private var rodape: some View {
        // O erro da ação fica logo acima do botão que a disparou (D-DS-13).
        if let erro = viewModel.erro {
            MensagemJuntoAoBotao(verbatim: erro)
        }
        if let falta = viewModel.oQueFalta {
            Text(verbatim: falta)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityHidden(true) // já é a dica do botão no VoiceOver
                .accessibilityIdentifier("chamada-o-que-falta")
        }
        BotaoPrimario(verbatim: TextosChamadaDireta.enviar, carregando: viewModel.enviando) {
            // Com o teclado aberto, a resposta ficaria fora de vista.
            campoEmFoco = nil
            Task { await viewModel.enviar() }
        }
        .disabled(!viewModel.podeEnviar)
        .accessibilityIdentifier("enviar-chamada")
        .accessibilityHint(viewModel.oQueFalta.map { Text(verbatim: $0) } ?? Text(verbatim: ""))
    }

    private var campos: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
            if viewModel.preenchidoPelaVagaAnterior {
                Text(verbatim: TextosChamadaDireta.preenchidoComUltimaVaga)
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("aviso-preenchido-vaga-anterior")
            }
            campoDeEscolha(Text("Função", bundle: bundleApresentacao)) {
                Picker(selection: $viewModel.funcaoID) {
                    ForEach(viewModel.funcoes) { funcao in
                        Text(verbatim: funcao.nome).tag(Optional(funcao.id))
                    }
                } label: { Text("Função", bundle: bundleApresentacao) }
            }
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                rotulo(Text("Local", bundle: bundleApresentacao))
                Text(verbatim: viewModel.local)
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            // V10: o seletor não oferece horário que já passou nem a menos de 2 h.
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                LinhaDeDataDaCasa(rotulo: String(localized: "Início", bundle: bundleApresentacao), data: $viewModel.inicio,
                                  faixa: viewModel.inicioMinimo...Date.distantFuture)
                    .accessibilityIdentifier("inicio-chamada")
                LinhaDeDataDaCasa(rotulo: String(localized: "Término", bundle: bundleApresentacao), data: $viewModel.fim,
                                  faixa: viewModel.faixaDoTermino)
                    .accessibilityIdentifier("termino-chamada")
            }
            // V9: o rótulo vai acima, visível; o leitor de tela lê o rótulo no próprio campo.
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                rotulo(Text(verbatim: TextosChamadaDireta.responsavel))
                CampoFrila(verbatim: TextosChamadaDireta.responsavel, texto: $viewModel.responsavel,
                           emFoco: campoEmFoco == .responsavel)
                    .focused($campoEmFoco, equals: .responsavel)
                    .textInputAutocapitalization(.words)
                    .accessibilityIdentifier("responsavel-chamada")
                    .frilaAlvoDaUltimaLinha(Campo.responsavel)
            }
            // O aviso e o cartão são um alvo só: no "Ok", quem vai à vista é o aviso, com o cartão logo abaixo.
            // Os espaços são os de antes: 8 pt do campo ao aviso e 16 pt até o cartão.
            VStack(alignment: .leading, spacing: viewModel.avisoDoValor == nil ? FrilaEspaco.grupo : FrilaEspaco.item) {
                VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                    rotulo(Text(verbatim: TextosChamadaDireta.valor))
                    HStack(spacing: FrilaEspaco.item) {
                        Text(verbatim: TextosChamadaDireta.moeda)
                            .font(FrilaTipo.corpo)
                            .foregroundStyle(FrilaCor.texto)
                            .accessibilityHidden(true)
                        CampoMascara(texto: $viewModel.valorTexto, placeholder: TextosChamadaDireta.valorExemplo,
                                     rotuloAcessibilidade: TextosChamadaDireta.valor,
                                     identificadorAcessibilidade: "total-chamada-centavos", teclado: .decimalPad,
                                     emEdicao: $valorEmEdicao,
                                     aoConfirmar: { voltaAoConfirmo.confirmouOValor() }) { novo, anterior in
                            ChamadaDiretaViewModel.valorDigitado(novo, anterior: anterior)
                        }
                    }
                    .caixaDoCampoFrila()
                }
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    // B-124: só avisa; o Enviar não depende do aviso.
                    if let aviso = viewModel.avisoDoValor {
                        Text(verbatim: aviso)
                            .font(FrilaTipo.apoio)
                            .foregroundStyle(FrilaCor.textoSecundario)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("aviso-valor-chamada")
                    }
                    FrilaGrupoDeLinhas(linhasComIcone: false) {
                        // O interruptor é só o controle (o quadro dele não leva o texto): o `ConferenciaVisualLote1e4UITests` lê a cor do
                        // trilho dentro do quadro do interruptor, e o texto em tinta ali contava como trilho ligado. O texto fica ao
                        // lado, com a mesma ação, e o leitor de tela lê o rótulo no próprio interruptor.
                        HStack(spacing: FrilaEspaco.enorme) {
                            Text(verbatim: TextosChamadaDireta.total)
                                .font(FrilaTipo.corpo)
                                .foregroundStyle(FrilaCor.texto)
                                .fixedSize(horizontal: false, vertical: true)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .contentShape(Rectangle())
                                .onTapGesture { viewModel.totalConfirmado.toggle() }
                                .accessibilityHidden(true)
                            Toggle(isOn: $viewModel.totalConfirmado) { Text(verbatim: TextosChamadaDireta.total) }
                                .labelsHidden()
                                .accessibilityIdentifier("confirmar-total-chamada")
                        }
                        .modifier(LinhaDeControleDaCasa())
                        .onChange(of: viewModel.totalConfirmado) { _, ligada in
                            // Só ao ligar. Quem a desliga sozinho é o valor mudado, no meio da digitação.
                            guard ligada else { return }
                            campoEmFoco = nil
                            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        }
                    }
                }
                .id(Self.alvoDaVolta)
            }
            FrilaGrupoDeLinhas(verbatim: TextosChamadaDireta.inclusosSecao, linhasComIcone: false) {
                Toggle(isOn: $viewModel.refeicao) { Text("Inclui refeição", bundle: bundleApresentacao).font(FrilaTipo.corpo) }
                    .modifier(LinhaDeControleDaCasa())
                Toggle(isOn: $viewModel.transporte) { Text("Inclui transporte", bundle: bundleApresentacao).font(FrilaTipo.corpo) }
                    .modifier(LinhaDeControleDaCasa())
                Toggle(isOn: $viewModel.materialProprio) { Text("Exige material próprio", bundle: bundleApresentacao).font(FrilaTipo.corpo) }
                    .modifier(LinhaDeControleDaCasa())
            }
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                rotulo(Text(verbatim: TextosChamadaDireta.recado))
                TextField(text: $viewModel.recado, axis: .vertical) { Text(verbatim: TextosChamadaDireta.recado) }
                    .textFieldStyle(.plain)
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.texto)
                    .lineLimit(3...6)
                    .focused($campoEmFoco, equals: .recado)
                    .accessibilityIdentifier("chamada-recado")
                    .caixaDoCampoFrila(emFoco: campoEmFoco == .recado)
                    .frilaAlvoDaUltimaLinha(Campo.recado)
                if viewModel.recado.tamanhoNoServidor > 300 {
                    Text(verbatim: TextosChamadaDireta.recadoLongo)
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.texto)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    /// O rótulo visível acima do campo, em rótulo de grupo. O campo já se anuncia pelo próprio nome.
    private func rotulo(_ texto: Text) -> some View {
        texto
            .font(FrilaTipo.rotuloDeGrupo)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityHidden(true)
    }

    /// Escolha única por menu, na caixa do campo (a lista de funções é curta; o menu é o do sistema).
    private func campoDeEscolha<Conteudo: View>(_ nome: Text, @ViewBuilder _ conteudo: () -> Conteudo) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotulo(nome)
            conteudo()
                .labelsHidden()
                .pickerStyle(.menu)
                .tint(FrilaCor.texto)
                .frame(maxWidth: .infinity, alignment: .leading)
                .caixaDoCampoFrila()
        }
    }
}
