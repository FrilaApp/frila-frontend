import FrilaDominio
import Observation
import SwiftUI

/// Abas de navegação principal do profissional, conforme os quadros "Vagas" e "MeuTurno" do MidFi do Fabrício.
public enum AbaDoProfissional: Hashable, Sendable {
    case vagas
    case turnos
    /// As candidaturas da conta, com as que esperam a escolha da casa nas vagas de seleção (#10).
    case candidaturas
    case conta
}

/// Destinos do fluxo de quem procura turno.
public enum RotaDoProfissional: Hashable, Sendable {
    case meuPerfil
    case ajustarFuncoes(vagaID: UUID)
    case detalhe(vagaID: UUID)
    case resultado(vaga: Vaga, resultado: ResultadoDaCandidatura, comDadosDaConfirmacao: Bool = true)
    case meuTurno(turno: Turno)
    case avaliacao(turnoID: UUID)
    /// A vaga de um aviso (#8): o detalhe, ou a tela de vaga indisponível.
    case vagaDoAviso(vagaID: UUID)
    /// O turno de um aviso (#8), que só traz o id: a tela o procura entre os turnos da conta.
    case turnoDoAviso(turnoID: UUID)
    /// A chamada direta de um aviso (I5b), que abre o detalhe autenticado da chamada.
    case chamadaDoAviso(chamadaID: UUID)
}

/// Destinos da pilha de navegação da aba Candidaturas.
public enum DestinoDaAbaCandidaturas: Hashable, Sendable {
    case vaga(Candidatura)
    case turno(Turno)
}

/// Pilha de navegação do fluxo. É a entrada que a notificação do tipo vaga (S2 #8) vai usar:
/// `abrirVaga` empilha o detalhe, nunca candidata sozinho.
@MainActor @Observable
public final class RoteadorDoProfissional {
    public var caminho: [RotaDoProfissional] = []
    public var aba: AbaDoProfissional = .vagas
    /// Conta os avisos abertos (#8): as listas são relidas a cada um, porque o aviso diz que algo mudou.
    public internal(set) var avisosAbertos = 0
    /// Sobrevive à saída do detalhe enquanto `candidatar` ainda está em voo. O roteador, e não a
    /// view que iniciou a chamada, decide o destino do resultado definitivo.
    var candidaturaEmAndamento: CandidaturaViewModel?

    public init() {}

    public func abrirVaga(id: UUID) {
        aba = .vagas
        caminho = [.detalhe(vagaID: id)]
    }

    public func abrirMeusTurnos() {
        aba = .turnos
    }

    /// O turno que a chamada aceita acabou de criar. Só há o id: a tela o procura entre os turnos da conta.
    public func abrirTurno(id: UUID) {
        aba = .vagas
        caminho = [.turnoDoAviso(turnoID: id)]
    }

    public func abrirAvaliacao(turnoID: UUID) {
        // A rota de avaliação pertence ao NavigationStack que usa `caminho`.
        aba = .vagas
        caminho.append(.avaliacao(turnoID: turnoID))
    }

    public func abrirCandidaturas() {
        caminho = []
        aba = .candidaturas
    }

    public func voltarParaLista() {
        caminho = []
        aba = .vagas
    }

    /// A conta saiu, a sessão caiu ou outra conta entrou. Além de voltar para a lista, solta a candidatura que ainda
    /// estiver em voo: o roteador é do app, não da conta, e sem isto o resultado da conta anterior (com a vaga dela)
    /// reabria para a conta seguinte. `voltarParaLista` não faz isso de propósito: dentro da mesma conta, a pessoa
    /// sai do detalhe e o resultado da própria candidatura ainda tem de abrir.
    public func reiniciarParaOutraConta() {
        candidaturaEmAndamento = nil
        voltarParaLista()
    }

    public func ajustarFuncoes(vagaID: UUID, resultado: ResultadoDaCandidatura) {
        guard case .inelegivel(.funcaoIncompativel) = resultado else { return }
        caminho.append(.ajustarFuncoes(vagaID: vagaID))
    }

    public func candidatar(viewModel: CandidaturaViewModel) async {
        if let candidaturaEmAndamento, candidaturaEmAndamento !== viewModel, candidaturaEmAndamento.enviando {
            viewModel.indicarOutroEnvioEmAndamento()
            return
        }
        guard !viewModel.enviando else { return }
        candidaturaEmAndamento = viewModel
        defer {
            if candidaturaEmAndamento === viewModel {
                candidaturaEmAndamento = nil
            }
        }
        let avisosNoToque = avisosAbertos
        await viewModel.candidatar()
        guard candidaturaEmAndamento === viewModel,
              case let .concluida(resultado) = viewModel.estado,
              resultado.abreTelaPropria else { return }
        // O que deu certo aparece nas listas, e a tela de um aviso aberto durante o envio fica na frente, salvo se a
        // pessoa está na própria vaga. O que não valeu não aparece nelas: o resultado abre.
        let vagaID = viewModel.vaga.id
        let naPropriaVaga = caminho.last == .detalhe(vagaID: vagaID) || caminho.last == .vagaDoAviso(vagaID: vagaID)
        guard !resultado.apareceNasListas || avisosAbertos == avisosNoToque || naPropriaVaga else { return }
        caminho = [.resultado(vaga: viewModel.vaga, resultado: resultado,
                              comDadosDaConfirmacao: viewModel.dadosDaConfirmacaoLidos)]
    }
}

/// Lista de vagas -> detalhe (#104) -> candidatura e resultado (#105), e aba Meus turnos (#109).
public struct FluxoDoProfissional<Barra: View>: View {
    @Environment(\.monitorDeConexao) private var monitor
    @State private var contaID: UUID?
    @State private var recuperandoIdentidade = false
    /// A conta é a de demonstração da Apple: o servidor a isenta da janela do check-out (o app só sabe pelo e-mail).
    @State private var contaDeDemonstracao = false
    private let api: any ApiCliente
    private let repositorioTurnos: any TurnoRepositorio
    private let relogio: any Relogio
    private let localizacao: (any LeitorDeLocalizacao)?
    private let fila: (any FilaDeAcoes)?
    @Bindable private var roteador: RoteadorDoProfissional
    @State private var feed: FeedVagasViewModel
    @State private var turnosViewModel: MeusTurnosViewModel
    @State private var candidaturasViewModel: MinhasCandidaturasViewModel
    /// Uma lista de chamadas recebidas por sessão, para as duas entradas da Conta (a aba e a rota pela lista de vagas).
    @State private var chamadasRecebidas: ChamadasRecebidasViewModel
    @State private var caminhoTurnos: [Turno] = []
    /// A presença e o "a caminho" de cada turno, um por sessão, para qualquer das três pilhas que o mostre.
    @State private var envios = EnviosDosTurnos()
    /// A pilha da aba Candidaturas: a vaga ou turno aberto por ela fica nela, e o voltar cai na lista.
    @State private var caminhoCandidaturas: [DestinoDaAbaCandidaturas] = []
    private let barra: () -> Barra
    private let sair: () -> Void

    public init(
        api: any ApiCliente,
        contaID: UUID? = nil,
        roteador: RoteadorDoProfissional,
        repositorioTurnos: (any TurnoRepositorio)? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        localizacao: (any LeitorDeLocalizacao)? = nil,
        fila: (any FilaDeAcoes)? = nil,
        sair: @escaping () -> Void = {},
        @ViewBuilder barra: @escaping () -> Barra
    ) {
        self.api = api
        _contaID = State(initialValue: contaID)
        let repo = repositorioTurnos ?? api
        self.repositorioTurnos = repo
        self.relogio = relogio
        self.localizacao = localizacao
        self.fila = fila
        self.roteador = roteador
        _feed = State(initialValue: FeedVagasViewModel(api: api, relogio: relogio))
        _turnosViewModel = State(initialValue: MeusTurnosViewModel(repositorio: repo))
        _candidaturasViewModel = State(initialValue: MinhasCandidaturasViewModel(api: api, repositorioTurnos: repo))
        _chamadasRecebidas = State(initialValue: ChamadasRecebidasViewModel(api: api))
        self.barra = barra
        self.sair = sair
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_MEUS_TURNOS") || ProcessInfo.processInfo.arguments.contains("-FRILA_ABA_TURNOS") {
            roteador.aba = .turnos
        } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CANDIDATURAS") || ProcessInfo.processInfo.arguments.contains("-FRILA_ABA_CANDIDATURAS") {
            roteador.aba = .candidaturas
        } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PERFIL") || ProcessInfo.processInfo.arguments.contains("-FRILA_ABA_CONTA") {
            roteador.aba = .conta
        }
        #endif
    }

    public var body: some View {
        TabView(selection: $roteador.aba) {
            NavigationStack(path: $roteador.caminho) {
                TelaVagas(viewModel: feed) { roteador.caminho.append(.detalhe(vagaID: $0)) }
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            barra()
                                .accessibilityShowsLargeContentViewer()
                        }
                    }
                    .navigationDestination(for: RotaDoProfissional.self) { rota in
                        switch rota {
                        case .meuPerfil:
                            TelaMeuPerfilProfissional(api: api, chamadasRecebidas: chamadasRecebidas, sair: sair)
                        case let .ajustarFuncoes(vagaID):
                            TelaPerfilProfissional(api: api, modo: .edicao) {
                                roteador.abrirVaga(id: vagaID)
                            }
                        case let .detalhe(vagaID):
                            // A lista pode estar velha: vale o que o detalhe diz, como na vaga do aviso.
                            DestinoDaVagaDoAviso(
                                vagaID: vagaID, api: api, repositorio: repositorioTurnos,
                                candidatar: candidatar, voltarParaLista: voltarParaLista, naoEncontradaNoDetalhe: true
                            ) { destinoDoMeuTurno($0) }
                            // Um aviso ou outro destino troca a rota no mesmo lugar da pilha: sem identidade pelo id, o
                            // SwiftUI reaproveita a tela e o que ela guarda.
                            .id(vagaID)
                        case let .resultado(vaga, resultado, comDadosDaConfirmacao):
                            TelaResultadoDaCandidatura(
                                vaga: vaga, resultado: resultado, comDadosDaConfirmacao: comDadosDaConfirmacao, api: api, verCandidaturas: { roteador.abrirCandidaturas() },
                                ajustarFuncoes: { roteador.ajustarFuncoes(vagaID: vaga.id, resultado: resultado) },
                                sair: sair, voltarParaLista: voltarParaLista
                            )
                        case let .meuTurno(turno):
                            destinoDoMeuTurno(turno)
                        case let .vagaDoAviso(vagaID):
                            DestinoDaVagaDoAviso(
                                vagaID: vagaID, api: api, repositorio: repositorioTurnos,
                                candidatar: candidatar, voltarParaLista: voltarParaLista
                            ) { destinoDoMeuTurno($0) }
                            .id(vagaID)
                        case let .turnoDoAviso(turnoID):
                            DestinoDoTurnoDoAviso(turnoID: turnoID, repositorio: repositorioTurnos, verMeusTurnos: { roteador.abrir(.meusTurnos) }) {
                                destinoDoMeuTurno($0)
                            }
                            .id(turnoID)
                        case let .chamadaDoAviso(chamadaID):
                            TelaDetalheChamadaRecebida(viewModel: ChamadaRecebidaViewModel(
                                chamadaID: chamadaID, api: api,
                                aoTerminarDeResponder: { Task { await chamadasRecebidas.carregar() } }
                            ))
                        case let .avaliacao(turnoID):
                            if let contaID {
                                DestinoDaAvaliacaoDoAviso(turnoID: turnoID, contaID: contaID, api: api, fila: fila,
                                                          relogio: relogio, repositorio: repositorioTurnos, envios: envios) {
                                    Task { await turnosViewModel.atualizar() }
                                }
                                .id(turnoID)
                            } else {
                                EstadoErro(verbatim: TextosDoProfissional.Avaliacao.erroSemRede) {
                                    Task { await recuperarIdentidade() }
                                }
                                .disabled(recuperandoIdentidade)
                                .padding(FrilaEspaco.medio)
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                .background(FrilaCor.fundo)
                                .navigationTitle(TextosDoProfissional.Avaliacao.titulo)
                                .accessibilityIdentifier("avaliacao-sem-conexao")
                            }
                        }
                    }
            }
            .tint(FrilaCor.primaria)
            .tabItem {
                Label(TextosDoProfissional.Lista.titulo, systemImage: "briefcase")
            }
            .tag(AbaDoProfissional.vagas)

            NavigationStack(path: $caminhoTurnos) {
                TelaMeusTurnos(viewModel: turnosViewModel) { turno in
                    caminhoTurnos.append(turno)
                }
                .navigationDestination(for: Turno.self) { turno in
                    destinoDoMeuTurno(turno)
                }
            }
            .tint(FrilaCor.primaria)
            .tabItem {
                Label(TextosDoProfissional.Turnos.tituloMeusTurnos, systemImage: "calendar")
            }
            .tag(AbaDoProfissional.turnos)

            NavigationStack(path: $caminhoCandidaturas) {
                TelaMinhasCandidaturas(viewModel: candidaturasViewModel, abrir: abrirCandidatura)
                    .navigationDestination(for: DestinoDaAbaCandidaturas.self) { destino in
                        switch destino {
                        case let .vaga(candidatura):
                            // A mesma tela do aviso (detalhe com a candidatura enviada, ou a explicação
                            // de por que a vaga não está mais disponível), mas nesta pilha: quem veio
                            // da aba Candidaturas volta para ela.
                            DestinoDaVagaDoAviso(
                                vagaID: candidatura.vaga.id, api: api, repositorio: repositorioTurnos,
                                candidatar: candidatarPelaAbaCandidaturas, voltarParaLista: { caminhoCandidaturas = [] },
                                rotuloDoVoltar: TextosDaCandidaturaEmSelecao.verCandidaturas
                            ) { destinoDoMeuTurno($0) }
                        case let .turno(turno):
                            destinoDoMeuTurno(turno)
                        }
                    }
            }
            .tint(FrilaCor.primaria)
            .tabItem {
                Label(TextosDaCandidaturaEmSelecao.titulo, systemImage: "paperplane")
            }
            .tag(AbaDoProfissional.candidaturas)

            NavigationStack {
                TelaMeuPerfilProfissional(api: api, chamadasRecebidas: chamadasRecebidas, sair: sair)
            }
            .tint(FrilaCor.primaria)
            .tabItem {
                Label(String(localized: "Conta", bundle: bundleApresentacao), systemImage: "person.crop.circle")
            }
            .tag(AbaDoProfissional.conta)
        }
        // Barra de abas do desenho do Fabrício: o ícone da aba ativa vai na cor de ação. Cada aba devolve a tinta ao
        // seu conteúdo (`.tint(FrilaCor.primaria)` acima), para link e controle nativo não virarem texto laranja.
        .tint(FrilaCor.acao)
        .environment(feed.bloqueios)
        .environment(\.abrirTurnoAceito) { [roteador] in roteador.abrirTurno(id: $0) }
        // Antes de qualquer releitura: a lista também é atualizada de fora, com a aba Turnos ainda por abrir.
        .onAppear { turnosViewModel.monitor = monitor }
        .task { await descobrirContaDeDemonstracao() }
        .onChange(of: feed.bloqueios.alvos) {
            // O servidor também retirou vagas: reinicia os offsets para não pular itens.
            Task { await feed.atualizar() }
        }
        .onChange(of: roteador.avisosAbertos) { atualizarListas() }
        .onChange(of: caminhoCandidaturas) { _, caminho in
            // De volta à lista: a candidatura retirada no detalhe aparece como retirada.
            guard caminho.isEmpty else { return }
            let candidaturas = candidaturasViewModel
            Task { await candidaturas.atualizar() }
        }
        .onChange(of: roteador.aba) { _, aba in
            // A candidatura enviada ou retirada em Vagas aparece na aba assim que a pessoa chega nela.
            guard aba == .candidaturas else { return }
            let candidaturas = candidaturasViewModel
            Task { await candidaturas.atualizar() }
        }
    }
}

extension FluxoDoProfissional {
    private func candidatar(_ viewModel: CandidaturaViewModel) async {
        let avisosNoToque = roteador.avisosAbertos
        await roteador.candidatar(viewModel: viewModel)
        if viewModel.estado == .concluida(.vagaEncerrada) { feed.retirarEncerrada(id: viewModel.vaga.id) }
        // As listas relidas quando o aviso abriu ainda não tinham a resposta.
        if roteador.avisosAbertos != avisosNoToque { atualizarListas() }
    }

    private func descobrirContaDeDemonstracao() async {
        guard let conta = try? await api.minhaConta() else { return }
        contaDeDemonstracao = DemonstracaoContas.ehEmailDeDemonstracao(conta.email)
    }

    private func recuperarIdentidade() async {
        guard !recuperandoIdentidade else { return }
        recuperandoIdentidade = true
        defer { recuperandoIdentidade = false }
        contaID = try? await IdentidadeDaAvaliacao.obter(api: api, cache: fila as? any CacheLocal)
    }

    /// Presença, avaliação ou cancelamento aceito atualiza Meus turnos, que é de onde a tela reabre.
    private func destinoDoMeuTurno(_ turno: Turno) -> some View {
        let turnos = turnosViewModel
        return DestinoDoMeuTurno(
            turno: turno, api: api, contaID: contaID, relogio: relogio, localizacao: localizacao, fila: fila,
            isentoDaJanelaDoCheckout: contaDeDemonstracao, envios: envios
        ) {
            Task { await turnos.atualizar() }
        }
    }

    /// "Vaga preenchida" e os outros resultados voltam para a lista (#105 C4), que é atualizada.
    private func voltarParaLista() {
        roteador.voltarParaLista()
        atualizarListas()
    }

    private func atualizarListas() {
        let feed = feed
        let turnos = turnosViewModel
        let candidaturas = candidaturasViewModel
        Task {
            await feed.atualizar()
            await turnos.atualizar()
            await candidaturas.atualizar()
        }
    }

    /// A candidatura confirmada com turno abre o turno pelo turnoID. Sem turno_id (servidor
    /// antigo), vai a Meus turnos. As outras abrem a vaga dentro da própria aba: o detalhe
    /// com a candidatura enviada, ou a tela que diz por que a vaga não está mais disponível.
    private func abrirCandidatura(_ candidatura: Candidatura) {
        switch candidaturasViewModel.destinoAoTocar(em: candidatura) {
        case let .turno(turno):
            caminhoCandidaturas = [.turno(turno)]
        case .meusTurnos:
            roteador.abrirMeusTurnos()
        case .vaga:
            caminhoCandidaturas = [.vaga(candidatura)]
        }
    }

    /// Candidatar-se de novo pela aba Candidaturas (a retirada cuja vaga ainda está aberta). O
    /// resultado com tela própria abre na pilha de Vagas: a aba acompanha, e esta pilha volta ao
    /// início, para "Ver minhas candidaturas" cair na lista.
    private func candidatarPelaAbaCandidaturas(_ viewModel: CandidaturaViewModel) async {
        await candidatar(viewModel)
        guard case let .concluida(resultado) = viewModel.estado, resultado.abreTelaPropria else { return }
        caminhoCandidaturas = []
        // A aba só muda se o resultado abriu: a tela de um aviso pode ter ficado na frente.
        if case .resultado? = roteador.caminho.last { roteador.aba = .vagas }
    }
}

extension FluxoDoProfissional where Barra == EmptyView {
    public init(
        api: any ApiCliente,
        contaID: UUID? = nil,
        roteador: RoteadorDoProfissional,
        repositorioTurnos: (any TurnoRepositorio)? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        localizacao: (any LeitorDeLocalizacao)? = nil,
        fila: (any FilaDeAcoes)? = nil,
        sair: @escaping () -> Void = {}
    ) {
        self.init(api: api, contaID: contaID, roteador: roteador, repositorioTurnos: repositorioTurnos, relogio: relogio, localizacao: localizacao, fila: fila, sair: sair) { EmptyView() }
    }
}

/// Destino do detalhe do turno (#109).
private struct DestinoDoMeuTurno: View {
    @State private var viewModel: MeuTurnoViewModel
    /// Pode chegar depois de a tela abrir (a conta é lida em segundo plano): a presença é avisada na mudança.
    private let isentoDaJanelaDoCheckout: Bool

    init(
        turno: Turno,
        api: any ApiCliente,
        contaID: UUID?,
        relogio: any Relogio,
        localizacao: (any LeitorDeLocalizacao)?,
        fila: (any FilaDeAcoes)?,
        isentoDaJanelaDoCheckout: Bool,
        envios: EnviosDosTurnos,
        aoRegistrar: @escaping @MainActor () -> Void
    ) {
        self.isentoDaJanelaDoCheckout = isentoDaJanelaDoCheckout
        // Sem leitor de localização (prévias), a tela fica sem a seção de presença.
        // A presença é a da sessão para este turno (`EnviosDosTurnos`); o resto da tela nasce do turno recém-lido.
        let presenca = localizacao.map { leitor in
            envios.presenca(turnoID: turno.id) {
                PresencaDoTurnoViewModel(
                    turno: turno,
                    api: api,
                    localizacao: leitor,
                    fila: fila,
                    relogio: relogio,
                    aoRegistrar: aoRegistrar,
                    cache: .compartilhado,
                    recursos: { (try? await api.configuracaoDoApp())?.recursos ?? .desligados },
                    isentoDaJanela: isentoDaJanelaDoCheckout
                )
            }
        }
        let tela = MeuTurnoViewModel(
            turno: turno, api: api, contaID: contaID, fila: fila, relogio: relogio, presenca: presenca,
            aoAvaliar: aoRegistrar, aoCancelar: aoRegistrar, cache: .compartilhado
        )
        envios.adotar(tela)
        _viewModel = State(initialValue: tela)
    }

    var body: some View {
        TelaMeuTurno(viewModel: viewModel)
            .task(id: isentoDaJanelaDoCheckout) {
                viewModel.presenca?.definir(isentoDaJanela: isentoDaJanelaDoCheckout)
            }
            // Antes de qualquer toque: o turno com que a tela foi aberta entra no envio que veio de outra.
            .onAppear { viewModel.retomarEnvios() }
    }
}

/// Mantém o formulário enquanto a leitura assíncrona do turno atualiza a tela do aviso.
private struct DestinoDaAvaliacaoDoAviso: View {
    @State private var viewModel: AvaliacaoTurnoViewModel

    init(turnoID: UUID, contaID: UUID, api: any ApiCliente, fila: (any FilaDeAcoes)?,
         relogio: any Relogio, repositorio: any TurnoRepositorio, envios: EnviosDosTurnos,
         aoAvaliar: @escaping () -> Void) {
        // Com um envio em curso ou com falha neste turno, é o mesmo modelo.
        if let guardada = envios.avaliacao(turnoID: turnoID) {
            _viewModel = State(initialValue: guardada)
            return
        }
        let novo = AvaliacaoTurnoViewModel(
            turnoID: turnoID, contaID: contaID, api: api, fila: fila, relogio: relogio,
            aoAvaliar: { _ in aoAvaliar() }, repositorioTurnos: repositorio
        )
        novo.aoComecarOEnvio = { [weak envios, weak novo] in if let novo { envios?.guardar(novo) } }
        _viewModel = State(initialValue: novo)
    }

    var body: some View { TelaAvaliacao(viewModel: viewModel) }
}
