import FrilaDominio
import Observation
import SwiftUI

public enum AbaDoContratante: Hashable, Sendable {
    case vagas
    case conta
}

/// O que o aviso de uma casa pede para abrir: o push traz só o id do turno ou da vaga, sem dizer a casa.
public enum AlvoDoAvisoDaCasa: Equatable, Sendable {
    case turno(UUID)
    case vaga(UUID)

    init?(rota: RotaDoContratante?) {
        switch rota {
        case let .turno(turnoID): self = .turno(turnoID)
        case let .vaga(vagaID): self = .vaga(vagaID)
        case .acompanharChamadas, nil: return nil
        }
    }

    func esta(em painel: Painel) -> Bool {
        switch self {
        case let .turno(turnoID): painel.vagas.contains { $0.posicoes.contains { $0.turnoID == turnoID } }
        case let .vaga(vagaID): painel.vagas.contains { $0.vaga.id == vagaID }
        }
    }
}

/// O que a procura da casa de um aviso achou.
public enum CasaDoAviso: Equatable, Sendable {
    /// Nada a fazer: é da casa em uso.
    case semTroca
    /// É de outra casa da conta, que passou a ser a casa em uso.
    case trocouPara(EstabelecimentoDaConta)
    /// Nenhuma casa da conta tem o que o aviso pede: a pessoa pode não fazer mais parte dela.
    case nenhumaCasa
    /// Alguma leitura não respondeu, e não apareceu nas que responderam.
    case semResposta
    /// É de outra casa, mas há um formulário aberto: a casa em uso fica, para o que foi escrito não se perder.
    case deOutraCasa(EstabelecimentoDaConta)
}

public enum EstadoDoFluxoContratante: Equatable, Sendable {
    case carregando
    case cadastro(Conta)
    case vagas(EstabelecimentoDaConta)
    case erro(mensagem: String)
    case offline
}

@MainActor @Observable
public final class FluxoDoContratanteViewModel {
    public private(set) var estado: EstadoDoFluxoContratante = .carregando
    /// As casas de que a conta é membro, como o servidor as devolveu na última leitura (`meus_estabelecimentos`).
    public private(set) var casas: [EstabelecimentoDaConta] = []
    /// A casa que a conta escolheu em "Trocar de casa". Só vive na memória deste modelo, que é da sessão: sair da conta, a sessão
    /// vencer ou entrar com outra conta tira o fluxo da tela (`destinoAtual = nil`) e o modelo vai junto, então a escolha volta a
    /// `nil`. Toda leitura confere se a conta ainda é membro dela; se não é, vale a primeira casa.
    public private(set) var escolhidaID: UUID?
    /// As guardas de dinheiro (escala e busca) de cada casa: ver `GuardasPorCasa`. Trocar de casa não apaga a da outra.
    public let guardas = GuardasPorCasa()
    private let meusEstabelecimentos: @Sendable () async throws -> [EstabelecimentoDaConta]
    private let minhaConta: @Sendable () async throws -> Conta
    private let painelDaCasa: @Sendable (UUID) async throws -> Painel
    private var carregando = false
    /// Quantos avisos abertos já tiveram a casa conferida: a tela que reaparece não procura de novo.
    public private(set) var avisosConferidos = 0

    public convenience init(api: any ApiCliente) {
        // O calendário é lido aqui, no ator principal: o leitor do painel corre fora dele.
        let calendario = MinhasVagasViewModel.calendarioSaoPaulo
        self.init(meusEstabelecimentos: { try await api.meusEstabelecimentos() },
                  minhaConta: { try await api.minhaConta() },
                  painelDaCasa: { casaID in
                      guard let de = calendario.date(byAdding: .day, value: -365, to: Date()),
                            let ate = calendario.date(byAdding: .day, value: 365, to: Date()) else {
                          throw ErroDaApi(codigo: .campoInvalido)
                      }
                      return try await api.painelEstabelecimento(id: casaID, periodo: try Periodo(inicio: de, fim: ate))
                  })
    }

    public init(
        meusEstabelecimentos: @escaping @Sendable () async throws -> [EstabelecimentoDaConta],
        minhaConta: @escaping @Sendable () async throws -> Conta,
        painelDaCasa: @escaping @Sendable (UUID) async throws -> Painel = { _ in throw ErroDaApi(codigo: .desconhecido) }
    ) {
        self.meusEstabelecimentos = meusEstabelecimentos
        self.minhaConta = minhaConta
        self.painelDaCasa = painelDaCasa
    }

    /// `preferida` é a casa que a pessoa acabou de abrir (aceitou um convite, por exemplo); sem ela vale a escolha anterior e, sem
    /// esta, a primeira casa na ordem do servidor.
    public func carregar(preferindo preferida: UUID? = nil) async {
        guard !carregando else { return }
        carregando = true
        estado = .carregando
        defer { carregando = false }
        do {
            let lidas = try await meusEstabelecimentos()
            casas = lidas
            if let casa = Self.casa(entre: lidas, preferida: preferida ?? escolhidaID) {
                escolhidaID = casa.id
                estado = .vagas(casa)
            } else {
                escolhidaID = nil
                estado = .cadastro(try await minhaConta())
            }
        } catch is CancellationError {
            // A saída da tela cancela o carregamento, sem apresentar uma falha de rede.
        } catch {
            casas = []
            let erro = error as? ErroDaApi ?? ErroDaApi(codigo: .desconhecido)
            estado = erro.codigo == .semRede ? .offline : .erro(mensagem: MensagemDoErroAPI.texto(erro))
        }
    }

    /// Troca de casa: só diz de qual delas o app fala agora. Não vai ao servidor; a casa tem de estar na última lista lida.
    public func escolher(_ id: UUID) {
        guard let casa = casas.first(where: { $0.id == id }) else { return }
        escolhidaID = id
        estado = .vagas(casa)
    }

    /// Procura a casa do turno ou da vaga de um aviso: primeiro na casa em uso, depois nas outras da conta, com a lista
    /// de casas lida de novo. Só troca de casa depois de achar, cada leitura tem prazo, e quem trocou de casa durante a
    /// procura fica onde escolheu. Depois de cada espera, a procura de um aviso que já não é o mais novo para.
    public func abrirACasa(do alvo: AlvoDoAvisoDaCasa, aviso: Int, podeTrocar: @MainActor () -> Bool = { true },
                           prazo: Duration = .seconds(20)) async -> CasaDoAviso {
        // Um "Tentar novamente" de um aviso antigo não vale depois de um mais novo.
        guard aviso >= avisosConferidos else { return .semTroca }
        let emUso: EstabelecimentoDaConta?
        switch estado {
        case let .vagas(casa): emUso = casa
        case .cadastro: emUso = nil
        case .carregando, .erro, .offline: return .semTroca
        }
        avisosConferidos = aviso
        // A conta já não tem casa nenhuma (a última saiu com o app fechado): não há onde procurar.
        guard let emUso else { return .nenhumaCasa }
        let lerCasas = meusEstabelecimentos
        let lerPainel = painelDaCasa
        var semResposta = false
        do {
            let lidas = try await PrazoDaAbertura.esperar(prazo) { try await lerCasas() }
            guard aviso == avisosConferidos else { return .semTroca }
            casas = lidas
        } catch is CancellationError {
            return .semTroca
        } catch {
            semResposta = true
        }
        let naOrdem = casas.filter { $0.id == emUso.id } + casas.filter { $0.id != emUso.id }
        for casa in naOrdem {
            do {
                let painel = try await PrazoDaAbertura.esperar(prazo) { try await lerPainel(casa.id) }
                guard aviso == avisosConferidos else { return .semTroca }
                guard alvo.esta(em: painel) else { continue }
                guard casa.id != emUso.id, case let .vagas(agora) = estado, agora.id == emUso.id else { return .semTroca }
                // Perguntado agora, depois da última espera: a publicação ou a escala podem ter sido abertas enquanto
                // a procura esperava.
                guard podeTrocar() else { return .deOutraCasa(casa) }
                escolher(casa.id)
                return .trocouPara(casa)
            } catch is CancellationError {
                return .semTroca
            } catch {
                semResposta = true
            }
        }
        guard aviso == avisosConferidos else { return .semTroca }
        return semResposta ? .semResposta : .nenhumaCasa
    }

    /// O "OK" do aviso sem casa só limpa a navegação se nenhum aviso chegou depois.
    public func fecharAvisoSemCasa(aviso: Int, no roteador: RoteadorDoContratante) {
        guard roteador.avisosAbertos == aviso else { return }
        roteador.voltarParaAsVagas()
    }

    /// Relê a lista de casas sem trocar a tela (depois de aceitar um convite, a conta pode ter uma casa a mais). Quem estava no
    /// cadastro passa para Minhas vagas assim que tem uma casa; se a casa em uso deixou de ser da conta, a leitura inteira recomeça.
    public func atualizarCasas() async {
        let leitura = meusEstabelecimentos
        guard let lidas = try? await PrazoDaAbertura.esperar(.seconds(20), { try await leitura() }) else { return }
        casas = lidas
        switch estado {
        case let .vagas(atual) where !lidas.contains(where: { $0.id == atual.id }):
            await carregar()
        case .cadastro, .erro, .offline:
            if let casa = Self.casa(entre: lidas, preferida: escolhidaID) {
                escolhidaID = casa.id
                estado = .vagas(casa)
            }
        default:
            break
        }
    }

    /// A casa em uso: a que o perfil da Conta carregou ou, se a leitura do perfil falhou (404 de bloqueio, rede), a escolhida da
    /// lista de casas. É ela que decide as linhas "Equipe da casa" e "Trocar de casa", que não dependem do perfil.
    public func casaEmUso(doPerfil casa: EstabelecimentoDaConta?) -> EstabelecimentoDaConta? {
        casa ?? casas.first { $0.id == escolhidaID }
    }

    /// O fim da sessão (sair da conta, sessão vencida, outra conta): a casa escolhida, as casas lidas e todas as guardas se vão.
    /// O modelo é do fluxo, que sai da tela nesses casos; este método deixa a regra escrita e testada.
    public func encerrarSessao() {
        escolhidaID = nil
        casas = []
        avisosConferidos = 0
        guardas.apagarTudo()
        estado = .carregando
    }

    private static func casa(entre casas: [EstabelecimentoDaConta], preferida: UUID?) -> EstabelecimentoDaConta? {
        casas.first(where: { $0.id == preferida }) ?? casas.first
    }
}

/// Entrada do contratante: primeiro estabelecimento da API ou cadastro com o responsável da conta,
/// organizados em abas nativas com Minhas vagas e Conta (LOG-007).
public struct FluxoDoContratante: View {
    @State private var aba: AbaDoContratante = .vagas
    @State private var mostrarConfirmacaoDeSaida = false
    private let api: any ApiCliente
    private let fila: (any FilaDeAcoes)?
    private let sair: () -> Void
    private let roteador: RoteadorDoContratante?
    @State private var model: FluxoDoContratanteViewModel
    @State private var mostrandoExclusaoDeConta = false
    /// O nome da casa para onde um aviso de turno levou, e o turno cuja casa não deu para saber.
    @State private var casaDoAviso = ""
    @State private var mostrandoCasaDoAviso = false
    /// A procura que não teve resposta, com o número do aviso dela: os dois andam juntos.
    @State private var semResposta: (alvo: AlvoDoAvisoDaCasa, aviso: Int)?
    @State private var mostrandoFalhaDaCasa = false
    @State private var mostrandoAvisoSemCasa = false
    @State private var avisoSemCasa = 0
    /// A escala de evento aberta, para o aviso de outra casa não trocar de casa por cima dela.
    @State private var escalando = false
    @State private var publicando = ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PUBLICAR")

    /// O roteador é a entrada dos avisos da casa (`checkin_manual_pendente`, `atraso_15min` e
    /// `vaga_vazia`), que o push (#8) vai usar.
    public init(api: any ApiCliente, fila: (any FilaDeAcoes)?, roteador: RoteadorDoContratante? = nil, sair: @escaping () -> Void) {
        self.api = api
        self.fila = fila
        self.roteador = roteador
        self.sair = sair
        _model = State(initialValue: FluxoDoContratanteViewModel(api: api))
    }

    public var body: some View {
        TabView(selection: $aba) {
            conteudoPrincipal
                .tint(FrilaCor.primaria)
                .tabItem {
                    Label(String(localized: "Minhas vagas", bundle: bundleApresentacao), systemImage: "briefcase")
                }
                .tag(AbaDoContratante.vagas)

            NavigationStack {
                TelaPerfilEstabelecimento(api: api, casaEscolhida: model.escolhidaID, entradasDaCasa: entradasDaCasa, sair: sair)
            }
            .tint(FrilaCor.primaria)
            .tabItem {
                Label(String(localized: "Conta", bundle: bundleApresentacao), systemImage: "person.crop.circle")
            }
            .tag(AbaDoContratante.conta)
        }
        // Barra de abas do desenho do Fabrício: o ícone da aba ativa vai na cor de ação. Cada aba devolve a tinta ao
        // seu conteúdo (`.tint(FrilaCor.primaria)` acima), para link e controle nativo não virarem texto laranja.
        .tint(FrilaCor.acao)
        .sheet(isPresented: $mostrarConfirmacaoDeSaida) { confirmacaoDeSaida }
        .sheet(isPresented: $mostrandoExclusaoDeConta) {
            NavigationStack {
                TelaExclusaoDeConta(
                    viewModel: ExclusaoDeContaViewModel(
                        api: api,
                        aoConcluir: {
                            mostrandoExclusaoDeConta = false
                            sair()
                        }
                    )
                )
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Button(String(localized: "Fechar", bundle: bundleApresentacao)) {
                            mostrandoExclusaoDeConta = false
                        }
                        .frame(minWidth: FrilaMetrica.alvoMinimo, minHeight: FrilaMetrica.alvoMinimo)
                        .accessibilityShowsLargeContentViewer()
                    }
                }
            }
        }
        .task { await model.carregar() }
        .task(id: GatilhoDaCasaDoAviso(avisos: roteador?.avisosAbertos ?? 0, carregado: model.estado != .carregando)) {
            guard let roteador, roteador.avisosAbertos > model.avisosConferidos,
                  let alvo = AlvoDoAvisoDaCasa(rota: roteador.caminho.last) else { return }
            await abrirACasa(do: alvo, aviso: roteador.avisosAbertos)
        }
        .alert(Text(verbatim: TextosDoTurnoDeOutraCasa.aviso(casaDoAviso)), isPresented: $mostrandoCasaDoAviso) {
            Button(String(localized: "OK", bundle: bundleApresentacao)) {}
        }
        .alert(Text(verbatim: TextosDoTurnoDeOutraCasa.falha(semResposta?.alvo)), isPresented: $mostrandoFalhaDaCasa) {
            Button(String(localized: "Tentar novamente", bundle: bundleApresentacao)) {
                guard let semResposta else { return }
                Task { await abrirACasa(do: semResposta.alvo, aviso: semResposta.aviso) }
            }
            Button(String(localized: "Fechar", bundle: bundleApresentacao), role: .cancel) {}
        }
        .alert(Text(verbatim: TextosDoTurnoDeOutraCasa.nenhumaCasa), isPresented: $mostrandoAvisoSemCasa) {
            // Sem casa que tenha o que o aviso pede, a tela de "não encontramos" não fica para trás.
            Button(String(localized: "OK", bundle: bundleApresentacao)) {
                if let roteador { model.fecharAvisoSemCasa(aviso: avisoSemCasa, no: roteador) }
            }
        }
        .onChange(of: roteador?.avisosAbertos) {
            if roteador?.avisosAbertos != nil {
                aba = .vagas
            }
        }
    }

    private func abrirACasa(do alvo: AlvoDoAvisoDaCasa, aviso: Int) async {
        // Com publicação ou escala abertas, trocar de casa recriaria a tela e o que foi escrito se perderia.
        switch await model.abrirACasa(do: alvo, aviso: aviso, podeTrocar: { !publicando && !escalando }) {
        case .semTroca:
            break
        case let .trocouPara(casa):
            casaDoAviso = casa.nome
            mostrandoCasaDoAviso = true
        case let .deOutraCasa(casa):
            // A casa fica: o aviso diz de qual é, e a tela do turno que não é daqui não fica para trás.
            roteador?.voltarParaAsVagas()
            casaDoAviso = casa.nome
            mostrandoCasaDoAviso = true
        case .nenhumaCasa:
            avisoSemCasa = aviso
            mostrandoAvisoSemCasa = true
        case .semResposta:
            semResposta = (alvo, aviso)
            mostrandoFalhaDaCasa = true
        }
    }

    @ViewBuilder
    private var conteudoPrincipal: some View {
        conteudo
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(FrilaCor.fundo.ignoresSafeArea())
    }

    @ViewBuilder
    private var conteudo: some View {
        switch model.estado {
        case .carregando:
            EstadoCarregando()
        case let .cadastro(conta):
            TelaCadastroEstabelecimento(api: api, fila: fila, responsavelNome: conta.nome, sair: sair,
                                       excluirConta: { mostrandoExclusaoDeConta = true },
                                       aoPublicarPrimeiraVaga: { Task { await model.carregar() } })
        case let .vagas(estabelecimento):
            DestinoDasVagasDoContratante(
                api: api,
                fila: fila,
                estabelecimento: estabelecimento,
                roteador: roteador,
                guardas: model.guardas,
                publicando: $publicando,
                escalando: $escalando,
                sair: sair
            )
            // Trocar de casa recria Minhas vagas, a publicação e a busca: nada de uma casa fica na tela da outra.
            .id(estabelecimento.id)
        case let .erro(mensagem):
            erro(mensagem)
        case .offline:
            // Não há estabelecimentos em cache neste fluxo. Não prometemos mostrar dados salvos.
            erro(MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede)))
        }
    }

    private func erro(_ mensagem: String) -> some View {
        EstadoErro(verbatim: mensagem) { Task { await model.carregar() } }
    }

    /// As linhas da equipe da casa, do convite e da troca de casa, no topo da Conta.
    private func entradasDaCasa(_ casa: EstabelecimentoDaConta?) -> AnyView {
        // Sem a casa do perfil (a leitura dele falhou, 404 incluso), a da lista de casas segura as linhas da Conta.
        let emUso = model.casaEmUso(doPerfil: casa)
        return AnyView(
            EntradasDaCasaNaConta(
                api: api,
                casa: emUso,
                casas: model.casas,
                aoEscolherCasa: { id in
                    publicando = false
                    escalando = false
                    model.escolher(id)
                },
                aoAtualizarCasas: { Task { await model.atualizarCasas() } },
                aoAbrirCasa: { id in
                    publicando = false
                    escalando = false
                    Task {
                        await model.carregar(preferindo: id)
                        aba = .vagas
                    }
                }
            )
        )
    }

    private var solicitarSaida: () -> Void {
        { mostrarConfirmacaoDeSaida = true }
    }

    /// Mesmo padrão da exclusão de conta: título rolável e ações fixas, Cancelar primeiro.
    private var confirmacaoDeSaida: some View {
        ScrollView {
            Text("Sair da conta?", bundle: bundleApresentacao)
                .font(FrilaTipo.tituloDeEstado)
                .foregroundStyle(FrilaCor.texto)
                .lineLimit(nil)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(FrilaEspaco.medio)
        }
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: FrilaEspaco.pequeno) {
                BotaoSecundario(verbatim: String(localized: "Cancelar", bundle: bundleApresentacao)) {
                    mostrarConfirmacaoDeSaida = false
                }
                .accessibilityIdentifier("botao-cancelar-saida-dialogo")
                Button(role: .destructive) {
                    mostrarConfirmacaoDeSaida = false
                    sair()
                } label: {
                    Text("Sair", bundle: bundleApresentacao)
                        .font(FrilaTipo.botao)
                        .multilineTextAlignment(.center)
                        .lineLimit(nil)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.vertical, FrilaEspaco.pequeno)
                        .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alturaDoCampo)
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .foregroundStyle(FrilaCor.sobrePrimaria)
                .background(FrilaCor.perigo, in: Capsule())
                .accessibilityIdentifier("botao-confirmar-saida-dialogo")
            }
            .padding(FrilaEspaco.medio)
            .background(FrilaCor.fundo)
        }
        .background(FrilaCor.fundo)
        .presentationDetents([.large])
        .presentationCornerRadius(FrilaRaio.folha)
        .presentationDragIndicator(.visible)
    }
}

/// Minhas vagas e, a partir dela, a publicação de uma vaga nova. A publicação toma o lugar da
/// lista, como no primeiro acesso, e não uma folha por cima dela: assim a explicação da
/// notificação, que é uma folha da raiz do app, pode aparecer depois de publicar (#8).
private struct DestinoDasVagasDoContratante: View {
    private let api: any ApiCliente
    private let fila: (any FilaDeAcoes)?
    private let roteador: RoteadorDoContratante?
    private let sair: (() -> Void)?
    private let abrirPerfil: (() -> Void)?
    @State private var model: MinhasVagasViewModel
    @State private var publicacao: PublicacaoDaCasaViewModel
    /// O que a busca vazia leva para a publicação ("Publicar para todos"); `nil` na publicação de sempre.
    @State private var rascunhoDaBusca: RascunhoDeVagaDaBusca?
    /// A guarda da busca mora aqui, acima de `TelaMinhasVagas`: publicar uma vaga troca a lista pela publicação e tira a
    /// tela da hierarquia. Com um envio em curso ou incerto, a busca (a trava, o trabalho e as chaves) volta com a lista
    /// (DINHEIRO: sem ela, a busca recomeçaria limpa e a folha nova abriria uma 2ª vaga).
    @State private var guardaDaBusca: GuardaDaBuscaDeProfissionais
    @Binding private var publicando: Bool
    /// A escala de evento toma o lugar da lista, como a publicação de uma vaga.
    @Binding private var escalando: Bool
    /// Guarda a escala que saiu sem resposta conhecida (com a chave) enquanto a pessoa cancela e reabre a tela.
    @State private var guardaDaEscala: GuardaDaEscala
    @Environment(PermissaoDePushModelo.self) private var permissaoDePush: PermissaoDePushModelo?

    init(
        api: any ApiCliente,
        fila: (any FilaDeAcoes)?,
        estabelecimento: EstabelecimentoDaConta,
        roteador: RoteadorDoContratante?,
        guardas: GuardasPorCasa,
        publicando: Binding<Bool>,
        escalando: Binding<Bool>,
        sair: (() -> Void)? = nil,
        abrirPerfil: (() -> Void)? = nil
    ) {
        self.api = api
        self.fila = fila
        self.roteador = roteador
        self.sair = sair
        self.abrirPerfil = abrirPerfil
        _publicando = publicando
        _escalando = escalando
        _model = State(initialValue: MinhasVagasViewModel(api: api, estabelecimento: estabelecimento))
        _publicacao = State(initialValue: PublicacaoDaCasaViewModel(api: api, estabelecimentoID: estabelecimento.id))
        let estabelecimentoID = estabelecimento.id
        // As guardas vêm do fluxo, acima do `.id` da casa: trocar de casa e voltar devolve as mesmas, com a chave de antes.
        _guardaDaBusca = State(initialValue: guardas.busca(de: estabelecimentoID) {
            BuscaDeProfissionaisViewModel(api: api, estabelecimentoID: estabelecimentoID)
        })
        _guardaDaEscala = State(initialValue: guardas.escala(de: estabelecimentoID))
    }

    var body: some View {
        Group {
            if escalando {
                DestinoDePublicarEscala(
                    api: api, estabelecimentoID: model.estabelecimentoID, guarda: guardaDaEscala,
                    aoConcluir: { escalando = false }, aoCancelar: { escalando = false }
                )
            } else if publicando, let fila {
                DestinoDePublicarVaga(
                    api: api, fila: fila, modelo: publicacao, rascunhoDaBusca: rascunhoDaBusca, sair: sair ?? {},
                    cancelar: { publicando = false; rascunhoDaBusca = nil },
                    aoPublicar: {
                        // A lista volta e é relida, com a vaga nova. A vaga publicada é também o
                        // momento de explicar a notificação a quem contrata (#8).
                        guard publicando else { return }
                        publicando = false
                        rascunhoDaBusca = nil
                        Task { await permissaoDePush?.oferecerAposPublicar() }
                    }
                )
                .toolbar(.hidden, for: .tabBar)
            } else {
                // Sem o banco local não há fila para a publicação: a entrada não aparece.
                TelaMinhasVagas(
                    viewModel: model,
                    api: api,
                    fila: fila,
                    roteador: roteador,
                    publicarVaga: fila == nil ? nil : { rascunhoDaBusca = nil; publicando = true },
                    publicarEscala: { escalando = true },
                    // Sem o banco local não há fila para publicar: a busca vazia não oferece "Publicar para todos".
                    publicarParaTodosDaBusca: fila == nil ? nil : { rascunho in
                        rascunhoDaBusca = rascunho
                        publicando = true
                    },
                    guardaDaBusca: guardaDaBusca,
                    sair: sair,
                    abrirPerfil: abrirPerfil
                )
            }
        }
        #if DEBUG
        .onAppear {
            if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PUBLICAR"), fila != nil {
                publicando = true
            }
        }
        #endif
    }
}

private struct GatilhoDaCasaDoAviso: Equatable {
    let avisos: Int
    /// Na abertura a frio o aviso chega antes das casas; sem casa nenhuma ele também precisa ser conferido.
    let carregado: Bool
}

enum TextosDoTurnoDeOutraCasa {
    static func aviso(_ casa: String) -> String {
        String(localized: "Este turno é de \(casa), outra casa da sua conta.", bundle: bundleApresentacao)
    }
    static let nenhumaCasa = String(localized: "Este aviso é de uma casa que não está na sua conta. Talvez você não faça mais parte dela.",
                                    bundle: bundleApresentacao)
    static func falha(_ alvo: AlvoDoAvisoDaCasa?) -> String {
        if case .vaga = alvo { return TextosDoAcompanhamento.falhaAoCarregarVaga }
        return TextosDoAcompanhamento.falhaAoCarregar
    }
}
