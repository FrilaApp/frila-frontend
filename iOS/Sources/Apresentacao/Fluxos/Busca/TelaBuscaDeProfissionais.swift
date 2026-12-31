import FrilaDominio
import SwiftUI

/// Busca de profissionais (CD-B01 a CD-B11): filtros, lista, seleção de até 3, chamar e "Publicar para todos".
/// Atrás da chave `buscaProfissionais`.
///
/// Desenho (R6): o Fabrício não desenhou o lado da casa; a tela segue o que ele desenhou para escolher (T2, a lista de
/// vagas): rótulo visível acima de cada campo, cartões em `superficie`, estado vazio sem ícone e, ancorado embaixo,
/// o único botão laranja, "Chamar selecionados". "Buscar" e a lista de resultados não levam laranja.
public struct TelaBuscaDeProfissionais: View {
    /// Vem de fora: vive enquanto a busca existir (não só enquanto a folha está aberta), para um envio incerto
    /// continuar travado mesmo se a tela for fechada e aberta de novo.
    private let viewModel: BuscaDeProfissionaisViewModel
    @State private var funcoes: [Funcao] = []
    @State private var regioes: [RegiaoAdministrativa] = []
    @State private var casa: Estabelecimento?
    @State private var catalogoCarregado = false
    @State private var catalogoComErro = false
    @State private var usarHorario = false
    @State private var inicio: Date
    @State private var fim: Date
    @State private var rascunhoDaChamada: RascunhoDaChamadaDaBusca?
    @State private var rascunhoRecusado: RascunhoDaChamadaDaBusca?
    @State private var bloqueiosLocais = BloqueiosDaSessao()
    @Environment(BloqueiosDaSessao.self) private var bloqueiosDaSessao: BloqueiosDaSessao?
    @Environment(\.dismiss) private var fechar
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto

    private let api: any ApiCliente
    private let estabelecimentoID: UUID
    private let aoPublicarParaTodos: (RascunhoDeVagaDaBusca) -> Void
    private var bloqueios: BloqueiosDaSessao { bloqueiosDaSessao ?? bloqueiosLocais }

    // O fato e a dica do estado vazio, no desenho do estado vazio (o texto antigo era uma frase só).
    private static let semResultadoFato = String(localized: "Nenhum profissional encontrado com esses filtros.", bundle: bundleApresentacao)
    private static let semResultadoDica = String(localized: "Você pode publicar a vaga para todos.", bundle: bundleApresentacao)

    public init(viewModel: BuscaDeProfissionaisViewModel, api: any ApiCliente, estabelecimentoID: UUID,
                aoPublicarParaTodos: @escaping (RascunhoDeVagaDaBusca) -> Void) {
        self.viewModel = viewModel
        let amanha = Date.now.addingTimeInterval(24 * 3600)
        _inicio = State(initialValue: amanha)
        _fim = State(initialValue: amanha.addingTimeInterval(4 * 3600))
        self.api = api
        self.estabelecimentoID = estabelecimentoID
        self.aoPublicarParaTodos = aoPublicarParaTodos
    }

    public var body: some View {
        @Bindable var viewModel = viewModel
        return ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                filtros
                if catalogoComErro && !catalogoCarregado { catalogoIndisponivel }
                if viewModel.enviando {
                    // Envio em curso: a seleção fica parada até a resposta (ou o prazo) chegar.
                    Text(verbatim: TextosBuscaDeProfissionais.enviando)
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.textoSecundario)
                        .accessibilityIdentifier("busca-enviando")
                }
                if viewModel.travadoPeloIncerto { envioIncerto }
                situacao
                if let aviso = viewModel.avisoDeLimiteDeSelecao {
                    AvisoFrila(verbatim: aviso, tom: .informativo)
                        .accessibilityIdentifier("busca-aviso-limite")
                }
                if !viewModel.resultados.isEmpty { lista }
            }
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.top, FrilaEspaco.item)
            .padding(.bottom, FrilaEspaco.grupo)
            // Preso à largura visível: nenhum controle mais largo que a tela alarga a rolagem inteira.
            .containerRelativeFrame(.horizontal)
        }
        .background(FrilaCor.fundo)
        .navigationTitle(Text(verbatim: TextosBuscaDeProfissionais.titulo))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                // Fechar e arrastar ficam livres mesmo com envio em curso ou incerto (ninguém fica preso offline): a guarda
                // segura o ViewModel, e reabrir mostra o envio ou o pendente com o mesmo trabalho e as mesmas chaves.
                Button { fechar() } label: { Text(verbatim: TextosBuscaDeProfissionais.fechar) }
                    .accessibilityIdentifier("busca-fechar")
            }
        }
        // Em texto de acessibilidade o grupo do pé passaria de um terço da tela e cobriria o "Buscar": vai para o fim da lista.
        .rodapeAncoradoSe(!viewModel.resultados.isEmpty && !tamanhoDoTexto.isAccessibilitySize) { rodapeDaLista }
        .task { await carregarCatalogo() }
        .sheet(item: $rascunhoDaChamada) { rascunho in
            FolhaDeChamadaDaBusca(rascunho: rascunho, fechar: { rascunhoDaChamada = nil }, enviar: { Task { await enviarChamadas() } },
                                  aoEscreverORecado: { if rascunho.guardado != nil { viewModel.escreverNaCorrecao($0) } })
        }
        .alert(Text(verbatim: TextosChamadaDireta.j7Titulo), isPresented: $viewModel.mostrarJ7) {
            Button(role: .cancel) { viewModel.mostrarJ7 = false } label: { Text(verbatim: TextosBuscaDeProfissionais.fechar) }
            Button { Task { await reenviarComJ7() } } label: { Text(verbatim: TextosChamadaDireta.j7Confirmar) }
                .accessibilityIdentifier("busca-j7-confirmar")
        } message: { Text(verbatim: TextosChamadaDireta.j7Mensagem) }
        .sheet(isPresented: $viewModel.mostrarTermosDaVagaAberta) {
            // 0.2.95: a vaga já aberta do trabalho tem outros termos. Só sai com Confirmar; fechar a folha é Cancelar.
            if let folha = TelaTermosDaVagaAbertaProvisoria(modelo: viewModel) {
                ScrollView { folha }
                    .background(FrilaCor.fundo)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
                    .presentationCornerRadius(FrilaRaio.folha)
            }
        }
    }

    // MARK: Filtros

    private var filtros: some View {
        @Bindable var viewModel = viewModel
        return VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
            Text(verbatim: TextosBuscaDeProfissionais.filtros)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityAddTraits(.isHeader)
            campoDeEscolha(
                TextosBuscaDeProfissionais.servico,
                escolhido: funcoes.first { $0.id == viewModel.funcaoID }?.nome ?? TextosBuscaDeProfissionais.escolhaOServico,
                id: "busca-servico"
            ) {
                Picker(selection: $viewModel.funcaoID) {
                    Text(verbatim: TextosBuscaDeProfissionais.escolhaOServico).tag(UUID?.none)
                    ForEach(funcoes) { funcao in Text(verbatim: funcao.nome).tag(UUID?.some(funcao.id)) }
                } label: { Text(verbatim: TextosBuscaDeProfissionais.servico) }
            }
            campoDeEscolha(
                TextosBuscaDeProfissionais.regiao,
                escolhido: regioes.first { $0.id == viewModel.regiaoID }?.nome ?? TextosBuscaDeProfissionais.regiaoDoEstabelecimento,
                id: "busca-regiao"
            ) {
                Picker(selection: $viewModel.regiaoID) {
                    Text(verbatim: TextosBuscaDeProfissionais.regiaoDoEstabelecimento).tag(Int?.none)
                    ForEach(regioes) { regiao in Text(verbatim: regiao.nome).tag(Int?.some(regiao.id)) }
                } label: { Text(verbatim: TextosBuscaDeProfissionais.regiao) }
            }
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                Toggle(isOn: $usarHorario) {
                    Text(verbatim: TextosBuscaDeProfissionais.buscarPorHorario).font(FrilaTipo.corpo)
                }
                .accessibilityIdentifier("busca-usar-horario")
                .modifier(LinhaDeControleDaCasa())
                if usarHorario {
                    LinhaDeDataDaCasa(rotulo: TextosBuscaDeProfissionais.inicio, data: $inicio, faixa: Date.now...Date.distantFuture)
                        .accessibilityIdentifier("busca-inicio")
                    LinhaDeDataDaCasa(rotulo: TextosBuscaDeProfissionais.termino, data: $fim, faixa: inicio...Date.distantFuture)
                        .accessibilityIdentifier("busca-fim")
                }
            }
            BotaoSecundario(verbatim: TextosBuscaDeProfissionais.buscar) { Task { await buscar() } }
                .disabled(!viewModel.podeBuscar)
                .accessibilityIdentifier("buscar-profissionais")
        }
    }

    /// Escolha única por menu do sistema, com o rótulo visível acima. A caixa inteira é o rótulo do menu: abre com o toque
    /// em qualquer ponto dela, e não só em cima da palavra.
    private func campoDeEscolha<Opcoes: View>(
        _ nome: String, escolhido: String, id: String, @ViewBuilder _ opcoes: () -> Opcoes
    ) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: nome)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityHidden(true)
            Menu {
                opcoes().pickerStyle(.inline).labelsHidden()
            } label: {
                HStack {
                    Text(verbatim: escolhido)
                        .font(FrilaTipo.corpo)
                        .foregroundStyle(FrilaCor.texto)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: FrilaEspaco.item)
                    Image(systemName: "chevron.down")
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.textoSecundario)
                        .accessibilityHidden(true)
                }
                .caixaDoCampoFrila()
            }
            // Perto do rodapé o menu abre para cima, e o sistema inverteria a ordem alfabética.
            .menuOrder(.fixed)
            .accessibilityLabel(Text(verbatim: nome))
            .accessibilityValue(Text(verbatim: escolhido))
            .accessibilityIdentifier(id)
        }
    }

    /// Ordem alfabética como a pessoa espera: sem diferença de maiúscula nem de acento.
    static func emOrdemAlfabetica(_ funcoes: [Funcao]) -> [Funcao] {
        funcoes.sorted { $0.nome.localizedStandardCompare($1.nome) == .orderedAscending }
    }

    // MARK: Avisos que travam a busca

    private var catalogoIndisponivel: some View {
        // O erro da ação fica logo acima do botão que a repete (D-DS-13).
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            MensagemJuntoAoBotao(verbatim: TextosBuscaDeProfissionais.catalogoIndisponivel)
                .accessibilityIdentifier("busca-catalogo-erro")
            BotaoSecundario(verbatim: TextosBuscaDeProfissionais.tentarDeNovo) { Task { await carregarCatalogo() } }
                .accessibilityIdentifier("busca-catalogo-tentar-de-novo")
        }
    }

    private var envioIncerto: some View {
        // Um envio que levou o trabalho ficou incerto: nada de busca nova nem de trocar a seleção até resolver.
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            MensagemJuntoAoBotao(verbatim: TextosBuscaDeProfissionais.envioIncerto)
                .accessibilityIdentifier("busca-envio-incerto")
            BotaoSecundario(verbatim: TextosBuscaDeProfissionais.tentarDeNovo) { chamarSelecionados() }
                .disabled(!podeChamarAgora)
                .accessibilityIdentifier("busca-tentar-de-novo")
        }
    }

    // MARK: Estados

    @ViewBuilder
    private var situacao: some View {
        switch viewModel.estado {
        case .ocioso, .resultados:
            EmptyView()
        case .carregando:
            Text(verbatim: TextosBuscaDeProfissionais.buscando)
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .frame(maxWidth: .infinity)
                .padding(.top, FrilaEspaco.bloco)
        case .vazio:
            VStack(spacing: 0) {
                EstadoVazio(verbatim: Self.semResultadoFato, mensagem: Self.semResultadoDica)
                    .accessibilityIdentifier("busca-vazia")
                if let rascunho = viewModel.rascunhoParaPublicarParaTodos {
                    BotaoSecundario(verbatim: TextosChamadaDireta.publicarParaTodos) { aoPublicarParaTodos(rascunho) }
                        // Largura do rótulo; com texto grande, a largura toda, para o rótulo quebrar em vez de vazar.
                        .fixedSize(horizontal: !tamanhoDoTexto.isAccessibilitySize, vertical: false)
                        .accessibilityIdentifier("publicar-para-todos-busca")
                }
            }
            .frame(maxWidth: .infinity)
        case .indisponivel:
            AvisoFrila(verbatim: TextosBuscaDeProfissionais.indisponivel, tom: .informativo)
                .accessibilityIdentifier("busca-indisponivel")
        case .termosPendentes:
            // `termos_pendentes` (0.2.90): aceitar repete a busca com os mesmos filtros; sem aceite, segue bloqueada.
            TelaAceiteDeTermosProvisoria(modelo: viewModel)
                .cartaoFrila()
        case let .erro(mensagem):
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                MensagemJuntoAoBotao(verbatim: mensagem)
                    .accessibilityIdentifier("busca-erro")
                BotaoSecundario(verbatim: TextosBuscaDeProfissionais.tentarDeNovo) { Task { await buscar() } }
                    .disabled(!viewModel.podeBuscar)
            }
        }
    }

    // MARK: Lista

    private var lista: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosBuscaDeProfissionais.profissionais)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityAddTraits(.isHeader)
            // Preguiçosa, como era a lista: o marcador do fim só nasce quando chega perto da tela, e é ele que pede a
            // página seguinte. Com a lista inteira montada de uma vez, o marcador pedia todas as páginas de uma vez.
            LazyVStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                ForEach(viewModel.resultados) { cartao in linha(cartao) }
                if viewModel.temMais {
                    Color.clear.frame(height: 1)
                        .onAppear { Task { await viewModel.carregarMais() } }
                        .accessibilityHidden(true)
                }
            }
            if viewModel.carregandoMais {
                Text(verbatim: TextosBuscaDeProfissionais.buscando)
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .frame(maxWidth: .infinity)
            }
            if let erro = viewModel.erroAoCarregarMais {
                VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                    MensagemJuntoAoBotao(verbatim: erro)
                    BotaoSecundario(verbatim: TextosBuscaDeProfissionais.carregarMais) { Task { await viewModel.carregarMais() } }
                }
            }
            if tamanhoDoTexto.isAccessibilitySize {
                VStack(alignment: .leading, spacing: FrilaEspaco.item) { rodapeDaLista }
                    .padding(.top, FrilaEspaco.item)
            }
        }
    }

    /// O botão laranja da tela: chamar as pessoas escolhidas. A contagem fica logo acima dele.
    @ViewBuilder
    private var rodapeDaLista: some View {
        Text(verbatim: TextosBuscaDeProfissionais.selecionados(viewModel.selecionados.count))
            .font(FrilaTipo.apoio)
            .foregroundStyle(FrilaCor.textoSecundario)
            .frame(maxWidth: .infinity, alignment: .leading)
        // Uma frase só: aqui com a folha fechada, e junto do recado quando ela abre.
        if let aviso = viewModel.avisoDoRecado, rascunhoDaChamada == nil {
            MensagemJuntoAoBotao(verbatim: aviso).accessibilityIdentifier("busca-recado-recusado")
        }
        BotaoPrimario(verbatim: TextosBuscaDeProfissionais.chamarSelecionados, carregando: viewModel.enviando) { chamarSelecionados() }
            .disabled(!podeChamarAgora)
            .accessibilityIdentifier("chamar-selecionados")
    }

    /// Um resultado num cartão: a marca de seleção à esquerda, o cartão que abre o perfil e, embaixo, o resultado da
    /// chamada a essa pessoa. Escolhido, o cartão ganha o fio de 2 pt em tinta (além do check, que não depende de cor).
    private func linha(_ cartao: CartaoProfissional) -> some View {
        let selecionado = viewModel.estaSelecionado(cartao.id)
        let forma = RoundedRectangle(cornerRadius: FrilaRaio.cartao, style: .continuous)
        // Em texto de acessibilidade a marca vai acima: ao lado, ela tiraria do cartão a largura do texto (#827).
        let disposicao = tamanhoDoTexto.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: FrilaEspaco.item))
            : AnyLayout(HStackLayout(alignment: .top, spacing: FrilaEspaco.item))
        return VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            disposicao {
                Button { viewModel.alternarSelecao(cartao.id) } label: {
                    Image(systemName: selecionado ? "checkmark.circle.fill" : "circle")
                        .font(.title2)
                        .foregroundStyle(selecionado ? FrilaCor.texto : FrilaCor.bordaDoCampo)
                        .frame(minWidth: FrilaMetrica.alvo, minHeight: FrilaMetrica.alvo)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(viewModel.travadoPeloIncerto || viewModel.enviando)
                .accessibilityLabel(Text(verbatim: selecionado ? TextosBuscaDeProfissionais.desmarcar(cartao.nome)
                                                                 : TextosBuscaDeProfissionais.selecionar(cartao.nome)))
                .accessibilityIdentifier("selecionar-profissional-\(cartao.id)")
                NavigationLink {
                    TelaPerfilPublico(perfil: Self.perfilResumido(cartao), api: api, bloqueios: bloqueios)
                        .navigationTitle(Text(verbatim: cartao.nome))
                } label: {
                    CartaoDaBuscaProvisorio(cartao: cartao)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("perfil-profissional-\(cartao.id)")
            }
            if let resultado = viewModel.resultadosDaChamada[cartao.id] {
                Text(verbatim: Self.texto(resultado))
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("resultado-chamada-\(cartao.id)")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .cartaoFrila()
        .overlay { if selecionado { forma.strokeBorder(FrilaCor.texto, lineWidth: 2) } }
    }

    /// Só o necessário para abrir o perfil; a tela do perfil lê o resto pelo id.
    private static func perfilResumido(_ cartao: CartaoProfissional) -> PerfilPublico {
        PerfilPublico(id: cartao.id, tipo: .profissional, nome: cartao.nome, funcoes: [cartao.servico.funcao.nome],
                      reputacao: cartao.reputacao)
    }

    private static func texto(_ resultado: ResultadoDaChamadaDaBusca) -> String {
        switch resultado {
        case .enviada: TextosBuscaDeProfissionais.resultadoEnviada
        case .pedeConfirmacaoDeRecorrencia: TextosBuscaDeProfissionais.resultadoPedeConfirmacao
        case let .erro(mensagem): mensagem
        case .naoEnviada: TextosBuscaDeProfissionais.resultadoNaoEnviada
        case let .pedeConfirmacaoDosTermos(termos):
            // 0.2.95: espera a casa confirmar os termos da vaga já aberta (a folha abaixo).
            String(localized: "Esta chamada vai com os termos da vaga já aberta: \(TelaTermosDaVagaAbertaProvisoria.linha(termos))",
                   bundle: bundleApresentacao)
        }
    }

    // MARK: Ações

    private func carregarCatalogo() async {
        guard !catalogoCarregado else { return }
        let api = api
        let id = estabelecimentoID
        catalogoComErro = false
        guard let dados = try? await PrazoDaAbertura.esperar(.seconds(15), {
            (try await api.funcoes(), try await api.regioesAdministrativas(), try await api.meuEstabelecimento(id: id))
        }) else {
            // Sem o catálogo o Buscar não liga: mostra o erro e deixa tentar de novo.
            catalogoComErro = true
            return
        }
        funcoes = Self.emOrdemAlfabetica(dados.0)
        regioes = dados.1.filter { $0.ativo != false }
        casa = dados.2
        if viewModel.funcaoID == nil { viewModel.funcaoID = dados.0.first?.id }
        catalogoCarregado = true
    }

    private func buscar() async {
        viewModel.horario = usarHorario ? try? Periodo(inicio: inicio, fim: fim) : nil
        await viewModel.buscar()
    }

    /// Pode chamar agora: com envio registrado o reenvio não precisa da casa nem da folha.
    private var podeChamarAgora: Bool {
        viewModel.podeChamar && (viewModel.temEnvioRegistrado || casa != nil)
    }

    /// 1º envio do serviço buscado: abre a folha. Depois dele (pendente ou feito), reenvia o MESMO trabalho direto, sem
    /// folha nova: uma folha nova traria outro horário (agora + 24 h) e o servidor abriria uma 2ª vaga para quem ainda não
    /// foi chamado. Outro serviço é outro trabalho e abre a sua folha. Com o recado recusado, abre sempre a folha.
    private func chamarSelecionados() {
        if viewModel.temEnvioRegistrado && viewModel.avisoDoRecado == nil {
            Task { await viewModel.reenviar() }
        } else {
            abrirChamada()
        }
    }

    private func abrirChamada() {
        // Recado recusado com o envio guardado: a folha da correção, só com o recado liberado.
        if viewModel.avisoDoRecado != nil, let guardado = viewModel.trabalhoEnviado, let valor = viewModel.valorDoEnvio {
            rascunhoDaChamada = RascunhoDaChamadaDaBusca(correcaoDe: guardado, valor: valor, recado: viewModel.recadoEmCorrecao,
                                                          aviso: viewModel.avisoDoRecado)
            return
        }
        guard let casa else { return }
        // Recusado sem envio guardado: a folha volta com o que foi escrito. Busca nova: a folha nasce em branco.
        if viewModel.avisoDoRecado != nil, let rascunhoRecusado {
            rascunhoDaChamada = rascunhoRecusado
            return
        }
        rascunhoDaChamada = RascunhoDaChamadaDaBusca(horario: usarHorario ? try? Periodo(inicio: inicio, fim: fim) : nil,
                                                      responsavel: casa.nome)
    }

    /// O trabalho leva o serviço da busca feita (o da lista), e não o do seletor, que pode ter mudado sem Buscar.
    private func enviarChamadas() async {
        if let rascunho = rascunhoDaChamada, rascunho.guardado != nil {
            rascunhoDaChamada = nil
            rascunhoRecusado = nil
            await viewModel.corrigirRecado(rascunho.recadoOuNada)
            return
        }
        guard let rascunho = rascunhoDaChamada, let casa, let funcaoID = viewModel.funcaoDaBusca,
              let trabalho = rascunho.trabalho(casa: casa, funcaoID: funcaoID) else { return }
        rascunhoDaChamada = nil
        await viewModel.chamar(trabalho: trabalho, recado: rascunho.recadoOuNada)
        rascunho.avisoDoRecado = viewModel.avisoDoRecado
        rascunhoRecusado = viewModel.avisoDoRecado == nil ? nil : rascunho
    }

    private func reenviarComJ7() async {
        await viewModel.reenviar(confirmoRecorrencia: true)
    }
}

/// A folha "Chamar profissionais" da busca: valor total, horário, responsável e recado, iguais para cada pessoa escolhida.
/// O que falta e o botão laranja "Enviar chamadas" ficam ancorados embaixo.
private struct FolhaDeChamadaDaBusca: View {
    private enum Campo: Hashable { case valor, responsavel, recado }

    @Bindable var rascunho: RascunhoDaChamadaDaBusca
    let fechar: () -> Void
    let enviar: () -> Void
    let aoEscreverORecado: (String) -> Void
    @FocusState private var campoEmFoco: Campo?
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    /// O teclado de tela está aberto. Com teclado físico só a barra dele aparece, e não conta.
    @State private var tecladoNaTela = false

    /// O "Ok" do valor pede a volta ao cartão do "Confirmo" quando o teclado terminar de sair.
    @State private var voltaAoConfirmo = FrilaVoltaAoValor()
    private static let cartaoDoConfirmo = "cartao-do-confirmo"

    /// Digitando o valor, o rodapé sai: numa tela pequena ele cobria a chave do "Confirmo", que é o passo seguinte.
    private var digitandoOValor: Bool { campoEmFoco == .valor && tecladoNaTela }

    var body: some View {
        NavigationStack {
            ScrollViewReader { leitor in
                ScrollView {
                    VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                        Text(verbatim: TextosBuscaDeProfissionais.folhaExplicacao)
                            .font(FrilaTipo.apoio)
                            .foregroundStyle(FrilaCor.textoSecundario)
                            .fixedSize(horizontal: false, vertical: true)
                        if let guardado = rascunho.guardado, let valor = rascunho.valorGuardado {
                            resumoTravado(guardado, valor: valor)
                        } else {
                            campo(TextosChamadaDireta.valor) {
                                CampoFrila(verbatim: TextosChamadaDireta.valor, texto: $rascunho.valorTexto, emFoco: campoEmFoco == .valor)
                                    .focused($campoEmFoco, equals: .valor)
                                    .keyboardType(.decimalPad)
                                    .accessibilityIdentifier("busca-valor-total")
                                    .frilaFormField(id: "busca-valor-total", isFocused: campoEmFoco == .valor) {
                                        campoEmFoco = nil
                                    }
                                // B-124: só avisa; o envio não depende do aviso.
                                if let aviso = rascunho.avisoDoValor {
                                    Text(verbatim: aviso)
                                        .font(FrilaTipo.apoio)
                                        .foregroundStyle(FrilaCor.textoSecundario)
                                        .fixedSize(horizontal: false, vertical: true)
                                        .accessibilityIdentifier("aviso-valor-busca")
                                }
                            }
                            FrilaGrupoDeLinhas(linhasComIcone: false) {
                                Toggle(isOn: $rascunho.totalConfirmado) {
                                    Text(verbatim: TextosChamadaDireta.total).font(FrilaTipo.corpo)
                                }
                                .accessibilityIdentifier("busca-confirmo-total")
                                .modifier(LinhaDeControleDaCasa())
                                .onChange(of: rascunho.totalConfirmado) { _, ligada in
                                    // Só ao ligar. Quem a desliga sozinho é o valor mudado, no meio da digitação.
                                    guard ligada else { return }
                                    campoEmFoco = nil
                                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                                }
                            }
                            .id(Self.cartaoDoConfirmo)
                            FrilaGrupoDeLinhas(linhasComIcone: false) {
                                LinhaDeDataDaCasa(rotulo: TextosBuscaDeProfissionais.inicio, data: $rascunho.inicio,
                                                  faixa: Date.distantPast...Date.distantFuture)
                                LinhaDeDataDaCasa(rotulo: TextosBuscaDeProfissionais.termino, data: $rascunho.fim,
                                                  faixa: Date.distantPast...Date.distantFuture)
                            }
                            campo(TextosChamadaDireta.responsavel) {
                                CampoFrila(verbatim: TextosChamadaDireta.responsavel, texto: $rascunho.responsavel,
                                           emFoco: campoEmFoco == .responsavel)
                                    .focused($campoEmFoco, equals: .responsavel)
                                    .accessibilityIdentifier("busca-responsavel")
                                    .frilaFormField(id: "busca-responsavel", isFocused: campoEmFoco == .responsavel) {
                                        campoEmFoco = nil
                                    }
                            }
                        }
                        campo(TextosChamadaDireta.recado) {
                            TextField(text: $rascunho.recado, axis: .vertical) { Text(verbatim: TextosChamadaDireta.recado) }
                                .textFieldStyle(.plain)
                                .font(FrilaTipo.corpo)
                                .foregroundStyle(FrilaCor.texto)
                                .lineLimit(3...6)
                                .focused($campoEmFoco, equals: .recado)
                                .accessibilityIdentifier("busca-recado")
                                .caixaDoCampoFrila(emFoco: campoEmFoco == .recado)
                                .frilaFormField(id: "busca-recado", isFocused: campoEmFoco == .recado) {
                                    campoEmFoco = nil
                                }
                                .frilaAlvoDaUltimaLinha()
                            if let avisoDoRecado = rascunho.avisoDoRecado {
                                Text(verbatim: avisoDoRecado)
                                    .font(FrilaTipo.corpo.weight(.semibold))
                                    .foregroundStyle(FrilaCor.texto)
                                    .fixedSize(horizontal: false, vertical: true)
                                    .accessibilityIdentifier("busca-recado-recusado")
                            }
                        }
                        .id(Campo.recado)
                        .onChange(of: rascunho.recado) { _, recado in aoEscreverORecado(recado) }
                        if tamanhoDoTexto.isAccessibilitySize {
                            VStack(alignment: .leading, spacing: FrilaEspaco.item) { acaoDoEnvio }
                        }
                    }
                    .padding(.horizontal, FrilaEspaco.grupo)
                    .padding(.top, FrilaEspaco.item)
                    .padding(.bottom, FrilaEspaco.grupo)
                    .containerRelativeFrame(.horizontal)
                }
                .modifier(FrilaRepeteAVoltaAoAssentar(volta: $voltaAoConfirmo) { mostrarOConfirmo(leitor) })
                .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidHideNotification)) { _ in
                    if voltaAoConfirmo.tecladoSaiu() { mostrarOConfirmo(leitor) }
                }
                .onChange(of: campoEmFoco) { _, campo in
                    if campo != nil { voltaAoConfirmo.comecouAEditar() }
                }
                .onChange(of: rascunho.avisoDoRecado, initial: true) { _, aviso in
                    if aviso != nil { leitor.scrollTo(Campo.recado, anchor: .top) }
                }
                // Antes do seguidor da escrita: é por dentro dele que o rodapé avisa quanto subiu.
                .rodapeAncoradoSe(!tamanhoDoTexto.isAccessibilitySize, recolhido: digitandoOValor) { acaoDoEnvio }
                .frilaSegueAEscrita(leitor, escrevendo: escrevendoORecado, texto: rascunho.recado, alvo: AlvoDaEscrita.ultimaLinha)
            }
            .scrollDismissesKeyboard(.interactively)
            // Cobre também a área do teclado: sem o rodapé, aparecia o branco da folha atrás do "Ok".
            .background(FrilaCor.fundo.ignoresSafeArea())
            .navigationTitle(Text(verbatim: TextosBuscaDeProfissionais.folhaTitulo))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { fechar() } label: { Text(verbatim: TextosBuscaDeProfissionais.fechar) }
                }
            }
            .frilaBarraOkNoTeclado(quando: campoEmFoco == .valor || escrevendoORecado) {
                if campoEmFoco == .valor { voltaAoConfirmo.confirmouOValor() }
                campoEmFoco = nil
            }
        }
        .frilaKeyboardDismissScope()
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { aviso in
            guard let tela = (aviso.object as? UIScreen)?.bounds,
                  let quadro = aviso.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
            // O teclado inteiro passa disto; a barra sozinha, não.
            tecladoNaTela = tela.maxY - quadro.minY > 150
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
            tecladoNaTela = false
        }
    }

    private var escrevendoORecado: Bool { campoEmFoco == .recado }

    /// Com a chave ainda desligada, rola o mínimo até o cartão dela ficar inteiro (já inteiro, nada se mexe). Na letra
    /// máxima o cartão não cabe: vai o começo dele ao alto, para a frase se ler desde o início.
    private func mostrarOConfirmo(_ leitor: ScrollViewProxy) {
        guard !rascunho.totalConfirmado else { return }
        leitor.scrollTo(Self.cartaoDoConfirmo, anchor: tamanhoDoTexto.isAccessibilitySize ? .top : nil)
    }

    /// O envio guardado, só para ler: na correção do recado, nada disso muda.
    private func resumoTravado(_ guardado: PublicacaoVaga, valor: Dinheiro) -> some View {
        FrilaGrupoDeLinhas(verbatim: TextosChamadaDireta.resumoDaChamada, linhasComIcone: false) {
            linhaTravada(TextosChamadaDireta.valor, FormatadorFrila().dinheiro(valor), id: "busca-travado-valor")
            linhaTravada(TextosChamadaDireta.horario,
                         FormatoDeHorarioDoTurno().comDia(inicio: guardado.periodo.inicio, fim: guardado.periodo.fim),
                         id: "busca-travado-horario")
            linhaTravada(TextosChamadaDireta.responsavel, guardado.responsavelLocal, id: "busca-travado-responsavel")
            linhaTravada(TextosBuscaDeProfissionais.regiao, guardado.regiaoAdministrativa, id: "busca-travado-regiao")
        }
    }

    private func linhaTravada(_ rotulo: String, _ valor: String, id: String) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
            Text(verbatim: rotulo).font(FrilaTipo.apoio)
            Text(verbatim: valor).font(FrilaTipo.corpo).fixedSize(horizontal: false, vertical: true)
        }
        .foregroundStyle(FrilaCor.textoSecundario)
        .modifier(LinhaDeControleDaCasa())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(id)
    }

    /// O que falta e o botão laranja. Ancorados embaixo; em texto de acessibilidade, no fim do formulário.
    @ViewBuilder
    private var acaoDoEnvio: some View {
        if let falta = rascunho.oQueFalta {
            Text(verbatim: falta)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        BotaoPrimario(verbatim: TextosBuscaDeProfissionais.enviarChamadas) {
            // Se o recado for recusado, a folha volta: com o teclado aberto, a frase ficaria atrás dele.
            campoEmFoco = nil
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            enviar()
        }
            .disabled(!rascunho.podeEnviar)
            .accessibilityIdentifier("busca-enviar-chamadas")
    }

    /// O rótulo visível acima do campo, em rótulo de grupo.
    private func campo<Conteudo: View>(_ rotulo: String, @ViewBuilder _ conteudo: () -> Conteudo) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: rotulo)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityHidden(true)
            conteudo()
        }
    }
}
