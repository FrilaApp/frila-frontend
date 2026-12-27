import FrilaDominio
import SwiftUI

/// "Por que recebo vagas" (RF27), com os critérios em grupos de linhas e o pedido de revisão.
/// A folha de Meu perfil fornece a pilha de navegação e o Fechar.
public struct TelaPorQueReceboVagas: View {
    /// Em `@State`, e não `@Bindable`: a folha de Meu perfil recria esta view a cada re-render do
    /// perfil, e o view model criado no `init` tem de sobreviver a isso para a carga da `.task`
    /// chegar à tela.
    @State private var viewModel: PorQueReceboVagasViewModel
    @FocusState private var focoNoRelato: Bool
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @State private var casaParaSair: EquipeDeConfiancaDoProfissional?

    public init(viewModel: PorQueReceboVagasViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    public init(api: any ApiCliente) {
        self.init(viewModel: PorQueReceboVagasViewModel(api: api))
    }

    public var body: some View {
        ScrollViewReader { rolagem in
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    Text(verbatim: TextosPerfilConta.explicacaoVagas)
                        .font(FrilaTipo.corpo)
                        .foregroundStyle(FrilaCor.texto)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("perfil-explicacao-vagas")
                        .frame(maxWidth: .infinity, alignment: .leading)
                    criterios
                    secaoContestar
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.top, FrilaEspaco.bloco)
                .padding(.bottom, FrilaEspaco.grupo)
            }
            .scrollDismissesKeyboard(.interactively)
            // O identificador da tela fica só na rolagem: no conjunto, ele trocaria o dos botões do rodapé.
            .accessibilityIdentifier("tela-por-que-recebo")
            .rodapeAncoradoSe(formularioAberto) { rodape }
            // O formulário abre no fim da folha, onde o grupo preso o esconderia.
            .onChange(of: formularioAberto) { _, aberto in
                guard aberto else { return }
                Task { @MainActor in
                    await Task.yield()
                    rolagem.scrollTo(AlvoDaEscrita.ultimaLinha, anchor: .bottom)
                }
            }
            .frilaSegueAEscrita(rolagem, escrevendo: focoNoRelato, texto: viewModel.relato, alvo: AlvoDaEscrita.ultimaLinha)
            .frilaBarraOkNoTeclado(quando: focoNoRelato) { focoNoRelato = false }
        }
        .frilaKeyboardDismissScope()
        .background(FrilaCor.fundo)
        .navigationTitle(Text(verbatim: TextosPerfilConta.porQueRecebo))
        .navigationBarTitleDisplayMode(.inline)
        .task { await viewModel.carregar() }
        .alert(
            Text(verbatim: casaParaSair.map { TextosPorQueReceboVagas.perguntaDeSaida($0.nome) } ?? ""),
            isPresented: Binding(get: { casaParaSair != nil }, set: { if !$0 { casaParaSair = nil } }),
            presenting: casaParaSair
        ) { casa in
            Button(role: .cancel) {} label: { Text(verbatim: TextosPorQueReceboVagas.cancelar) }
            Button(role: .destructive) {
                Task { await viewModel.sair(da: casa) }
            } label: {
                Text(verbatim: TextosPorQueReceboVagas.confirmarSaida)
            }
            .accessibilityIdentifier("confirmar-saida-da-equipe")
        } message: { _ in
            Text(verbatim: TextosPorQueReceboVagas.avisoDeSaida)
        }
    }

    // MARK: Critérios

    @ViewBuilder
    private var criterios: some View {
        switch viewModel.estado {
        case .carregando:
            EstadoCarregando()
        case .vazio:
            // Sair da última equipe pode deixar a tela sem critério nenhum: o que houve continua dito.
            avisosDaEquipe
            EstadoVazio(verbatim: TextosPorQueReceboVagas.vazioTitulo, mensagem: TextosPorQueReceboVagas.vazioMensagem)
                .accessibilityIdentifier("criterios-vazio")
        case .semRede:
            EstadoErro(verbatim: TextosPorQueReceboVagas.erroSemRede) { Task { await viewModel.carregar() } }
                .accessibilityIdentifier("criterios-sem-rede")
        case .erro:
            EstadoErro(verbatim: TextosPorQueReceboVagas.erroCarregar) { Task { await viewModel.carregar() } }
                .accessibilityIdentifier("criterios-erro")
        case let .conteudo(criterios):
            cartao(TextosPorQueReceboVagas.secaoFuncao, identificador: "criterios-funcoes") {
                if criterios.funcoes.isEmpty {
                    linha(TextosPorQueReceboVagas.semFuncao)
                } else {
                    ForEach(criterios.funcoes) { funcao in linha(funcao.nome) }
                }
            }
            cartao(TextosPorQueReceboVagas.secaoHorarios, identificador: "criterios-horarios",
                   nota: criterios.disponibilidades.isEmpty ? nil : TextosPorQueReceboVagas.horariosExplicacao) {
                if criterios.disponibilidades.isEmpty {
                    linha(TextosPorQueReceboVagas.semHorarios)
                } else {
                    ForEach(criterios.disponibilidades, id: \.self) { janela in
                        linha(PorQueReceboVagasViewModel.descricao(janela))
                    }
                }
            }
            cartao(TextosPorQueReceboVagas.secaoDistancia, identificador: "criterios-distancia") {
                linha(PorQueReceboVagasViewModel.descricaoDistancia(criterios.distanciaMaximaKm))
            }
            cartao(TextosPorQueReceboVagas.secaoEquipes, identificador: "criterios-equipes",
                   nota: criterios.equipesDeConfianca.isEmpty ? nil : TextosPorQueReceboVagas.equipesExplicacao,
                   comAcoes: !criterios.equipesDeConfianca.isEmpty) {
                if criterios.equipesDeConfianca.isEmpty {
                    linha(TextosPorQueReceboVagas.semEquipes)
                } else {
                    ForEach(criterios.equipesDeConfianca) { equipe in linhaDaEquipe(equipe) }
                }
            }
            avisosDaEquipe
            cartao(TextosPorQueReceboVagas.secaoFrequencia, identificador: "criterios-frequencia") {
                linha(TextosPorQueReceboVagas.frequencia(criterios.notificacoesNoMaximoACadaMin))
            }
        }
    }

    /// Um critério: o nome em rótulo de grupo, as linhas de leitura num grupo de linhas e, se houver, a nota logo abaixo.
    /// O bloco inteiro é um elemento só para o leitor de tela, com o identificador do critério; com botão dentro
    /// (`comAcoes`), os filhos continuam separados, para o botão poder ser tocado.
    private func cartao(_ titulo: String, identificador: String, nota textoDaNota: String? = nil, comAcoes: Bool = false,
                        @ViewBuilder conteudo: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            FrilaGrupoDeLinhas(verbatim: titulo, linhasComIcone: false) {
                conteudo()
            }
            if let textoDaNota { nota(textoDaNota) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: comAcoes ? .contain : .combine)
        .accessibilityIdentifier(identificador)
    }

    /// Uma casa da equipe de confiança, com "Sair" ao lado; em texto grande, o botão vai para baixo do nome.
    private func linhaDaEquipe(_ equipe: EquipeDeConfiancaDoProfissional) -> some View {
        let empilhada = tamanhoDoTexto.isAccessibilitySize
        let layout = empilhada
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0))
            : AnyLayout(HStackLayout(spacing: FrilaEspaco.item))
        let saindo = viewModel.saindoDa == equipe.estabelecimentoID
        return layout {
            Text(verbatim: equipe.nome)
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button { casaParaSair = equipe } label: {
                Text(verbatim: saindo ? TextosPorQueReceboVagas.saindo : TextosPorQueReceboVagas.sair)
            }
            .buttonStyle(.frilaAcaoDiscreta)
            .disabled(viewModel.saindoDa != nil)
            .accessibilityLabel(Text(verbatim: TextosPorQueReceboVagas.sairDaEquipeDe(equipe.nome)))
            .accessibilityIdentifier("sair-da-equipe-\(equipe.estabelecimentoID.uuidString)")
        }
        .padding(.horizontal, FrilaMedidaDeLinha.margem)
        .padding(.vertical, empilhada ? FrilaEspaco.item : 0)
        .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alvo, alignment: .leading)
    }

    @ViewBuilder
    private var avisosDaEquipe: some View {
        if let aviso = viewModel.avisoDaEquipe {
            AvisoFrila(verbatim: aviso, tom: .informativo)
                .accessibilityIdentifier("aviso-da-equipe")
        }
        if let erro = viewModel.erroDaEquipe {
            AvisoFrila(verbatim: erro, tom: .erro)
                .accessibilityIdentifier("erro-da-equipe")
        }
    }

    /// Linha de leitura de um grupo: o valor em corpo, com a margem e o alvo mínimo das linhas do sistema.
    private func linha(_ texto: String) -> some View {
        Text(verbatim: texto)
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, FrilaMedidaDeLinha.margem)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alvo, alignment: .leading)
    }

    private func nota(_ texto: String) -> some View {
        Text(verbatim: texto)
            .font(FrilaTipo.apoio)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: Contestar

    private var secaoContestar: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosPorQueReceboVagas.secaoContestar)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)

            if let protocolo = viewModel.protocolo {
                cartaoProtocolo(protocolo)
            } else if viewModel.contestacaoJaAberta {
                AvisoFrila(verbatim: TextosPorQueReceboVagas.contestacaoJaAberta, tom: .informativo)
                    .accessibilityIdentifier("status-revisao-ja-aberta")
            } else if viewModel.mostrarFormulario {
                formulario
            } else {
                nota(TextosPorQueReceboVagas.contestarExplicacao)
                BotaoPrimario(verbatim: TextosPorQueReceboVagas.botaoContestar) {
                    viewModel.abrirFormulario()
                }
                .accessibilityIdentifier("botao-contestar-despacho")
                .padding(.top, FrilaEspaco.item)
            }

            // Com o formulário aberto, o erro vai junto do botão, no pé.
            if let erro = viewModel.mensagemErro, !formularioAberto {
                AvisoFrila(verbatim: erro, tom: .erro)
                    .accessibilityIdentifier("aviso-erro-revisao")
            }
        }
    }

    /// O pedido de revisão: rótulo visível acima do campo, a dica e o contador (o 10 é o mínimo, não um limite) e os dois
    /// botões. Problema não tem cor: o visto do relato válido e o contador vão em tinta.
    private var formulario: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosPorQueReceboVagas.labelRelato)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)

            TextField(
                text: $viewModel.relato,
                prompt: Text(verbatim: TextosPorQueReceboVagas.promptRelato).foregroundStyle(FrilaCor.textoSecundario),
                axis: .vertical
            ) {
                Text(verbatim: TextosPorQueReceboVagas.labelRelato)
            }
            .lineLimit(4...8)
            .textFieldStyle(.plain)
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .caixaDoCampoFrila(emFoco: focoNoRelato)
            .focused($focoNoRelato)
            .accessibilityIdentifier("campo-relato-despacho")
            .frilaFormField(id: "despacho-relato", isFocused: focoNoRelato, onDismiss: { focoNoRelato = false })
            .frilaAlvoDaUltimaLinha()

            HStack(alignment: .firstTextBaseline, spacing: FrilaEspaco.item) {
                if viewModel.relatoValido {
                    Image(systemName: "checkmark")
                        .font(FrilaTipo.legenda.weight(.semibold))
                        .foregroundStyle(FrilaCor.texto)
                        .accessibilityIdentifier("icone-relato-valido-despacho")
                }
                Text(verbatim: TextosPorQueReceboVagas.dicaRelato)
                    .font(FrilaTipo.legenda)
                    .foregroundStyle(viewModel.relatoValido ? FrilaCor.texto : FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer()
                // V24: o 10 é o mínimo, não um limite. Acima dele o contador para em "10/10",
                // com o visto, em vez de "40/10", que parecia ter passado do limite.
                Text(verbatim: Self.contador(viewModel.relato))
                    .font(FrilaTipo.legenda.monospacedDigit())
                    .foregroundStyle(viewModel.relatoValido ? FrilaCor.texto : FrilaCor.textoSecundario)
                    .accessibilityIdentifier("contador-relato-despacho")
                    .accessibilityLabel(Text(verbatim: viewModel.relatoValido ? TextosPorQueReceboVagas.relatoValidoAcessibilidade : Self.contador(viewModel.relato)))
            }
        }
    }

    private var formularioAberto: Bool {
        viewModel.protocolo == nil && !viewModel.contestacaoJaAberta && viewModel.mostrarFormulario
    }

    /// Ancorado embaixo, como na conta suspensa: o erro do envio, "Enviar pedido" e "Cancelar", empilhados em todos os
    /// tamanhos (lado a lado, "Enviar pedido" já quebrava em duas linhas no tamanho padrão).
    @ViewBuilder
    private var rodape: some View {
        if let erro = viewModel.mensagemErro {
            MensagemJuntoAoBotao(verbatim: erro)
                .accessibilityIdentifier("aviso-erro-revisao")
        }
        BotaoPrimario(verbatim: TextosPorQueReceboVagas.botaoEnviar, carregando: viewModel.enviando) {
            // Com o teclado aberto, a resposta ficaria fora de vista.
            focoNoRelato = false
            Task { await viewModel.contestar() }
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityIdentifier("botao-enviar-revisao")

        BotaoSecundario(verbatim: TextosPorQueReceboVagas.cancelar) {
            viewModel.cancelarFormulario()
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityIdentifier("botao-cancelar-revisao")
    }

    /// Caracteres do relato até o mínimo de 10: "3/10" e, a partir dele, "10/10".
    static func contador(_ relato: String) -> String {
        "\(min(relato.trimmingCharacters(in: .whitespacesAndNewlines).count, 10))/10"
    }

    /// O protocolo do pedido enviado: o fato e os três dados (número, data e prazo), cada um com o rótulo em apoio acima.
    private func cartaoProtocolo(_ protocolo: Protocolo) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
            FrilaLinhaDeDado(icone: "checkmark") {
                Text(verbatim: TextosPorQueReceboVagas.pedidoEnviado)
                    .font(FrilaTipo.rotuloSecundario)
            }
            .accessibilityIdentifier("status-revisao-enviada")

            dado(TextosPorQueReceboVagas.protocoloNumero) {
                // V23: o UUID inteiro quebrava deixando um "3" sozinho na linha. O número que o
                // suporte usa é o curto (contrato 0.2.40), o mesmo da Ajuda no turno: "#A0000000".
                Text(verbatim: "#" + protocolo.protocoloCurto)
                    .font(FrilaTipo.corpo.monospaced())
                    .textSelection(.enabled)
                    .accessibilityIdentifier("protocolo-revisao-despacho")
            }

            dado(TextosPorQueReceboVagas.protocoloData) {
                Text(verbatim: Self.formatarData(protocolo.criadaEm))
                    .font(FrilaTipo.corpo)
            }

            dado(TextosPorQueReceboVagas.prazoRespostaTitulo) {
                Text(verbatim: Self.formatarDataCivil(protocolo.prazoRespostaAte))
                    .font(FrilaTipo.rotuloSecundario)
                    .accessibilityIdentifier("prazo-resposta-revisao")
            }

            nota(TextosPorQueReceboVagas.mensagemEnviado)
        }
        .cartaoFrila()
    }

    private func dado(_ rotulo: String, @ViewBuilder valor: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
            Text(verbatim: rotulo)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
            valor()
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private static func formatarData(_ data: Date) -> String {
        let formatador = DateFormatter()
        formatador.locale = FormatadorFrila.locale
        formatador.timeZone = FormatadorFrila.fuso
        formatador.dateFormat = "dd/MM/yyyy"
        return formatador.string(from: data)
    }

    private static func formatarDataCivil(_ data: DataCivil) -> String {
        String(format: "%02d/%02d/%04d", data.dia, data.mes, data.ano)
    }
}
