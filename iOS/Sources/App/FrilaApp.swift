import FrilaApresentacao
import FrilaDados
import FrilaDominio
import FrilaInfraestrutura
#if DEBUG
import MapKit
import UserNotifications
#endif
import os
import OSLog
import SwiftData
import SwiftUI

@main
struct FrilaApp: App {
    private static let logger = Logger(subsystem: "com.frila.org.app", category: "ambiente")
    #if DEBUG
    /// Ativado apenas quando os testes de interface passam `-FRILA_SEM_ANIMACOES`.
    /// Lido uma vez só no lançamento para não consultar `ProcessInfo` a cada transação SwiftUI (#111).
    private static let desativarAnimacoes: Bool = ProcessInfo.processInfo.arguments.contains("-FRILA_SEM_ANIMACOES")
    #endif
    /// O sistema entrega o token do APNs e as notificações ao delegate, que é dono dos roteadores (#8).
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegado
    private let inicializacao: Inicializacao
    private let versao: String
    private let armazenamento: ArmazenamentoSwiftData?

    init() {
        RelatorioDeFalhas.iniciarSeConfigurado()
        let versao = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.0.0"
        self.versao = versao
        let armazenamento: ArmazenamentoSwiftData?
        do {
            let container = try PersistenciaFrila.criarContainer()
            armazenamento = ArmazenamentoSwiftData(modelContainer: container)
        } catch {
            Logger(subsystem: "com.frila.org.app", category: "cache")
                .error("cache_indisponivel tipo=\(String(reflecting: type(of: error)), privacy: .public)")
            armazenamento = nil
        }
        self.armazenamento = armazenamento
        // Os registradores de telemetria das telas guardam o evento sem rede neste banco. Fora dos
        // testes: o app hospeda a suíte unitária e o banco real não deve ver os eventos dela.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil {
            FilaDeTelemetriaDoApp.ligar(armazenamento)
        }

        do throws(ErroDeConfiguracao) {
            let ambiente = try ConfiguracaoAmbiente()
            Self.logger.notice("inicio \(ambiente.resumoParaLog, privacy: .public) versao=\(versao, privacy: .public)")
            let api = try Self.cliente(para: ambiente)
            #if DEBUG
            if api is ApiClienteEmMemoria {
                UserDefaultsArmazenamentoAvaliacoes().limpar()
                CacheEquipeDeConfianca.compartilhado.limpar()
                CacheDeLeituras.compartilhado.limpar()
            }
            if Self.desativarAnimacoes {
                MainActor.assumeIsolated {
                    UIView.setAnimationsEnabled(false)
                }
            }
            #endif
            let aparelho = Self.aparelhoDePush(para: api)
            let verificador = Self.verificadorDeIdade(para: api)
            inicializacao = .pronta(Dependencias(
                api: api, localizacao: Self.leitorDeLocalizacao(para: api), aparelho: aparelho,
                permissao: Self.permissaoDePush(para: api), canal: Self.canalDePush(para: api, aparelho: aparelho),
                verificadorDeIdade: verificador
            ))
        } catch {
            Self.logger.error("inicio configuracao_invalida \(error.description, privacy: .public)")
            inicializacao = .configuracaoInvalida(error)
        }
    }

    var body: some Scene {
        WindowGroup {
            Group {
                switch inicializacao {
                case let .pronta(dependencias):
                    #if DEBUG || FRILA_BETA
                    if ControleModoDesign.compartilhado.ativo, ProcessInfo.processInfo.arguments.contains("-FRILA_DEMO_ENTRADA") {
                        TelaEntrada(viewModel: EntradaViewModel(api: dependencias.api), aoAvancarParaCodigo: { _ in })
                            .disabled(true)
                    } else {
                        PortaoDeAtualizacao(viewModel: AtualizacaoObrigatoriaViewModel(api: dependencias.api, versaoAtual: versao)) {
                            EntradaDoApp(dependencias, armazenamento: armazenamento, navegacao: delegado.navegacao)
                        }
                    }
                    #else
                    PortaoDeAtualizacao(viewModel: AtualizacaoObrigatoriaViewModel(api: dependencias.api, versaoAtual: versao)) {
                        EntradaDoApp(dependencias, armazenamento: armazenamento, navegacao: delegado.navegacao)
                    }
                    #endif
                case let .configuracaoInvalida(erro):
                    TelaDeConfiguracaoInvalida(erro: erro)
                }
            }
            // A abertura animada cobre o app só na abertura a frio; ele monta e carrega por baixo, sem esperar por ela.
            .aberturaAFrio()
            #if DEBUG || FRILA_BETA
            .modoDebugDesignSeAtivo()
            #endif
            // Abre sempre no claro; o escuro é escolha da pessoa (Conta > Aparência). Os argumentos de teste vencem.
            .aparenciaEscolhida(forcado: Self.esquemaDeCorDosArgumentos)
            // Tema neutro do MidFi: seleção (aba ativa, links, controles) no preenchimento escuro, não no azul do sistema.
            .tint(FrilaCor.primaria)
            .toggleStyle(.frila)
            // Ao desativar a cena, uma janela opaca acima das folhas e telas modais cobre
            // telefone, endereço e relato antes da foto do seletor de apps (A4).
            .cortinaDePrivacidade()
            #if DEBUG
            .transaction { transaction in
                if Self.desativarAnimacoes {
                    transaction.disablesAnimations = true
                    transaction.animation = nil
                }
            }
            #endif
            #if FRILA_ENSAIO_FALHA
            .overlay(alignment: .bottomLeading) { BotaoDeFalhaDoEnsaio() }
            #endif
        }
    }

    #if DEBUG
    private static var esquemaDeCorDosArgumentos: ColorScheme? {
        let args = ProcessInfo.processInfo.arguments
        if args.contains("-FRILA_MODO_ESCURO") {
            return .dark
        } else if args.contains("-FRILA_MODO_CLARO") {
            return .light
        }
        return nil
    }
    #else
    private static var esquemaDeCorDosArgumentos: ColorScheme? { nil }
    #endif

    #if DEBUG
    /// `-FRILA_CONTA_AO_SAIR suspensa,reativada`: o que muda no servidor enquanto a pessoa está fora do app, um item a
    /// cada ida para o segundo plano. Só contra o dublê.
    private static func mudarContaAoSair(_ duble: ApiClienteEmMemoria) {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: "-FRILA_CONTA_AO_SAIR"), argumentos.indices.contains(indice + 1) else { return }
        let mudancas = argumentos[indice + 1].split(separator: ",")
            .compactMap { ApiClienteEmMemoria.MudancaForaDoApp(rawValue: String($0)) }
        let fila = OSAllocatedUnfairLock(initialState: mudancas)
        NotificationCenter.default.addObserver(
            forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
        ) { _ in
            guard let mudanca = fila.withLock({ $0.isEmpty ? nil : $0.removeFirst() }) else { return }
            if mudanca == .aviso { NotificationCenter.default.post(name: .frilaAvisoSimuladoDaConta, object: nil) }
            Task { await duble.mudarForaDoApp(mudanca) }
        }
    }
    #endif

    private static func cliente(para ambiente: ConfiguracaoAmbiente) throws(ErroDeConfiguracao) -> any ApiCliente {
        switch ambiente.selecao {
        case .emMemoria:
            #if DEBUG
            let duble = ApiClienteEmMemoria.pelosArgumentos()
            mudarContaAoSair(duble)
            return duble
            #else
            // O dublê e os argumentos de lançamento ficam fora do Release (#96), que nunca abre com
            // dados simulados.
            throw ErroDeConfiguracao(ambiente: ambiente.ambiente, motivo: .simuladoForaDoLocal)
            #endif
        case let .supabase(url, chavePublicavel):
            #if DEBUG || FRILA_MEDICAO
            // Medição (#73): a sessão HTTP soma os bytes de cada requisição.
            if RegistroDeMedicoes.ativo {
                return SupabaseApiCliente(url: url, chavePublicavel: chavePublicavel, telemetria: TelemetriaCrashlytics(),
                                          sessaoMedida: MedidorDeRede.sessao())
            }
            #endif
            return SupabaseApiCliente(url: url, chavePublicavel: chavePublicavel, telemetria: TelemetriaCrashlytics())
        }
    }

    /// Um leitor para o app inteiro. Só o dublê em memória (esquema Local) aceita o GPS simulado de
    /// `-FRILA_LOCALIZACAO`; com Supabase é sempre o CoreLocation.
    private static func leitorDeLocalizacao(para api: any ApiCliente) -> any LeitorDeLocalizacao {
        #if DEBUG
        if api is ApiClienteEmMemoria, let simulado = LeitorDeLocalizacaoSimulado.pelosArgumentos() {
            return simulado
        }
        #endif
        return LeitorDeLocalizacaoDoSistema()
    }

    /// Um por app: o token de push e a conta a que o aparelho está entregue (#162), no Keychain. O
    /// dublê em memória (esquema Local) guarda num item separado: o vínculo precisa sobreviver ao
    /// app fechado, que é quando o toque numa notificação o abre. O `vinculo_id` vai também ao App
    /// Group, de onde a extensão de notificação o lê (#253); ali é um só para os três esquemas,
    /// porque a extensão não sabe em qual deles o app está.
    private static func aparelhoDePush(para api: any ApiCliente) -> AparelhoDePush {
        guard api is ApiClienteEmMemoria else {
            return AparelhoDePush(api: api, armazenamento: ArmazenamentoDoAparelhoNoKeychain(), vinculoCompartilhado: VinculoNoGrupoDoApp())
        }
        // Sem carência na troca de conta: o dublê não tem servidor nem aviso a caminho, e as contas
        // dele se revezam no mesmo simulador a cada cenário.
        return AparelhoDePush(api: api, armazenamento: ArmazenamentoDoAparelhoNoKeychain(servico: "com.frila.org.app.push.local"),
                              vinculoCompartilhado: VinculoNoGrupoDoApp(), carenciaNaTrocaDeConta: 0)
    }

    /// O token chega pelo FCM. No esquema Local não há Firebase: o dublê recebe um token simulado, e
    /// o registro, o vínculo e o destino do toque rodam como rodariam com o servidor.
    private static func canalDePush(para api: any ApiCliente, aparelho: AparelhoDePush) -> any CanalDePush {
        CanalDePushDoAparelho(tokenSimulado: api is ApiClienteEmMemoria ? "token-simulado-do-esquema-local" : nil) { token in
            await aparelho.receber(token: token)
        }
    }

    /// A permissão de notificação é a do sistema. Só o dublê em memória (esquema Local) a simula,
    /// e concedida, para o pedido de verdade não entrar nos testes de interface: lá,
    /// `-FRILA_PERMISSAO_PUSH <nao-pedida|negada|sistema>` escolhe outro estado, e
    /// `-FRILA_PERMISSAO_PUSH_RESPOSTA negada` faz a pessoa recusar o pedido.
    private static func permissaoDePush(para api: any ApiCliente) -> any PermissaoDePush {
        #if DEBUG
        if api is ApiClienteEmMemoria {
            let argumentos = ProcessInfo.processInfo.arguments
            func valor(_ nome: String) -> String? {
                guard let indice = argumentos.firstIndex(of: nome), argumentos.indices.contains(indice + 1) else { return nil }
                return argumentos[indice + 1]
            }
            let pedido = valor("-FRILA_PERMISSAO_PUSH")
            if pedido == "sistema" { return PermissaoDePushDoSistema() }
            let simulada = PermissaoDePushSimulada(
                estado: pedido.flatMap(EstadoDaPermissaoDePush.init(rawValue:)) ?? .concedida,
                resposta: valor("-FRILA_PERMISSAO_PUSH_RESPOSTA").flatMap(EstadoDaPermissaoDePush.init(rawValue:)) ?? .concedida
            )
            // `-FRILA_PERMISSAO_PUSH_AO_SAIR negada`: a pessoa sai do app e muda a permissão nos Ajustes.
            if let aoSair = valor("-FRILA_PERMISSAO_PUSH_AO_SAIR").flatMap(EstadoDaPermissaoDePush.init(rawValue:)) {
                NotificationCenter.default.addObserver(
                    forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
                ) { _ in simulada.mudarNosAjustes(para: aoSair) }
            }
            return simulada
        }
        #endif
        return PermissaoDePushDoSistema()
    }

    /// Verificador de maioridade via Declared Age Range (iOS 26.2+, RN20 / Cartão #215).
    /// No esquema Local com ApiClienteEmMemoria, aceita argumento `-FRILA_DECLARED_AGE_RANGE <abaixo-de-18|18-ou-mais|recusou|indisponivel>`.
    private static func verificadorDeIdade(para api: any ApiCliente) -> any VerificadorDeIdade {
        #if DEBUG
        if api is ApiClienteEmMemoria {
            let argumentos = ProcessInfo.processInfo.arguments
            func valor(_ nome: String) -> String? {
                guard let indice = argumentos.firstIndex(of: nome), argumentos.indices.contains(indice + 1) else { return nil }
                return argumentos[indice + 1]
            }
            if valor("-FRILA_VERIFICADOR_IDADE") == "sistema" {
                return VerificadorDeIdadeDoSistema()
            }
            return VerificadorDeIdadeSimulado.pelosArgumentos(argumentos)
        }
        #endif
        return VerificadorDeIdadeDoSistema()
    }
}

private enum Inicializacao {
    case pronta(Dependencias)
    case configuracaoInvalida(ErroDeConfiguracao)
}

/// O que o app monta uma vez, na abertura, quando a configuração do ambiente é válida.
private struct Dependencias {
    let api: any ApiCliente
    let localizacao: any LeitorDeLocalizacao
    let aparelho: AparelhoDePush
    let permissao: any PermissaoDePush
    let canal: any CanalDePush
    let verificadorDeIdade: any VerificadorDeIdade
}

/// Decide o que o app abre. Com o dublê (esquema Local), ou com sessão guardada no Dev e no Prod, abre
/// a lista de vagas do profissional (#104). Sem sessão, fica a tela de antes: a entrada por código é de
/// outro cartão. Quando a sessão é encerrada (401 ou saída), reavalia.
/// Limite: `possuiSessao()` pode precisar da rede para renovar; offline com sessão guardada, cai na
/// tela de antes até a próxima abertura.
private struct EntradaDoApp: View {
    #if DEBUG
    // A tela pode ser reconstruída: a fila e os modelos do teste precisam usar o mesmo banco.
    private static let armazenamentoDeTeste = try? ArmazenamentoSwiftData(
        modelContainer: PersistenciaFrila.criarContainer(emMemoria: true)
    )
    #endif
    let api: any ApiCliente
    let armazenamento: ArmazenamentoSwiftData?
    let localizacao: any LeitorDeLocalizacao
    let aparelho: AparelhoDePush
    let canal: any CanalDePush
    let verificadorDeIdade: any VerificadorDeIdade
    private let telemetria: RegistradorDeTelemetria
    private let repositorioTurnos: any TurnoRepositorio
    @Environment(\.scenePhase) private var fase
    @State private var roteador: RoteadorDoProfissional
    @State private var roteadorDoContratante: RoteadorDoContratante
    /// O ponto único do toque num push (#8): confere a conta e manda para um dos dois roteadores acima.
    @State private var roteadorDePush: RoteadorDePush
    /// A permissão de notificação, a tela de explicação e o aviso fixo de quem está sem ela (#8).
    @State private var permissaoDePush: PermissaoDePushModelo
    /// A atualização automática das listas: desce para as telas pelo ambiente.
    @State private var atualizacao: AtualizacaoAutomatica
    @State private var contaID: UUID?
    @State private var sincronizadorDaFila: SincronizadorAcoes?
    @State private var avisoDeContaExcluida = AvisoDeContaExcluida()
    @State private var destinoAtual: DestinoDaConta?
    @State private var geracaoDaEntrada: Int = 0
    @State private var carregandoDestino: Bool = true
    @State private var erroAoAvaliar: String?
    #if DEBUG
    @State private var mostrandoCatalogo = false
    @State private var rotaInicialAplicada = false
    @State private var pushSimuladoAgendado = false
    #endif

    init(_ dependencias: Dependencias, armazenamento: ArmazenamentoSwiftData?, navegacao: NavegacaoDoApp) {
        let api = dependencias.api
        let localizacao = dependencias.localizacao
        let telemetria = RegistradorDeTelemetria(api: api)
        self.api = api
        self.telemetria = telemetria
        aparelho = dependencias.aparelho
        canal = dependencias.canal
        verificadorDeIdade = dependencias.verificadorDeIdade
        _permissaoDePush = State(initialValue: PermissaoDePushModelo(permissao: dependencias.permissao, telemetria: telemetria, abrirAjustes: {
            guard let ajustes = URL(string: UIApplication.openNotificationSettingsURLString) else { return }
            UIApplication.shared.open(ajustes)
        }))
        _roteador = State(initialValue: navegacao.profissional)
        _roteadorDoContratante = State(initialValue: navegacao.contratante)
        _roteadorDePush = State(initialValue: navegacao.push)
        _atualizacao = State(initialValue: navegacao.atualizacao)
        #if DEBUG
        // Sem fila reproduz a indisponibilidade do armazenamento no fluxo real, somente no Local.
        // Deve preceder os fallbacks de cache para que nenhum banco de teste reponha a fila.
        let armazenamento: ArmazenamentoSwiftData? = if api is ApiClienteEmMemoria,
            ProcessInfo.processInfo.arguments.contains("-FRILA_SEM_FILA_UI_TEST") {
            nil
        } else if api is ApiClienteEmMemoria,
            ProcessInfo.processInfo.arguments.contains("-FRILA_CACHE_VAZIO_UI_TEST") {
            Self.armazenamentoDeTeste
        } else if api is ApiClienteEmMemoria,
                  ProcessInfo.processInfo.arguments.contains("-FRILA_SEM_CACHE_UI_TEST") {
            nil
        } else {
            armazenamento ?? (api is ApiClienteEmMemoria ? Self.armazenamentoDeTeste : nil)
        }
        #endif
        self.armazenamento = armazenamento
        self.localizacao = localizacao
        if let armazenamento {
            self.repositorioTurnos = TurnosComCache(buscar: { try await api.meusTurnos() }, cache: armazenamento)
        } else {
            self.repositorioTurnos = api
        }
    }

    // A cadeia de modificadores da entrada fica numa expressão própria (`conteudoComCicloDeVida`):
    // juntas, as duas passavam do tempo de checagem de tipos do compilador da CI.
    var body: some View {
        conteudoComCicloDeVida
            .environment(atualizacao)
            .environment(\.monitorDeConexao, Self.monitorDasTelas)
            .environment(\.ferramentasDaFoto, Self.ferramentasDaFoto(para: api))
            .environment(\.saidaDaContaExcluida) { conta in await sairDaContaExcluida(conta) }
            .environment(avisoDeContaExcluida)
            // Quem entra depois não herda o aviso da conta excluída.
            .onChange(of: contaID) { _, conta in
                if conta != nil { avisoDeContaExcluida.texto = nil }
            }
            // Com a sessão pronta, o que a fila guarda sai. Sem conta, a nova tentativa agendada é cancelada.
            .onChange(of: contaID) { _, conta in
                guard let sincronizadorDaFila else { return }
                Task {
                    if conta == nil { await sincronizadorDaFila.encerrar() } else { await sincronizadorDaFila.sincronizar() }
                }
            }
            // Sem destino é sessão terminada: o que foi pedido nela não age na próxima.
            .onChange(of: destinoAtual == nil) { _, saiu in
                if saiu { SessaoDaConta.compartilhada.encerrar() }
            }
            // A atualização automática só relê com uma conta dentro de um dos dois fluxos: na entrada,
            // no cadastro e na conta suspensa nada é pedido. Saída, encerramento e troca de conta
            // passam por `destinoAtual = nil`, e isso zera os intervalos da conta anterior.
            .onChange(of: Self.temFluxo(destinoAtual), initial: true) { (_: Bool, ativa: Bool) in
                atualizacao.mudarSessao(ativa: ativa)
            }
    }

    /// Quem diz às telas se o aparelho tem rede, para separar "sem conexão" de "não deu para carregar" e reler na volta.
    private static let monitorDasTelas: any MonitorDeConexao = {
        #if DEBUG
        // Nos testes de tela do cenário sem rede, o aparelho também está sem rede: o Mac não está.
        let argumentos = ProcessInfo.processInfo.arguments
        if let indice = argumentos.firstIndex(of: "-FRILA_SCENARIO"), argumentos.indices.contains(indice + 1),
           argumentos[indice + 1] == "sem-rede" {
            return AparelhoSemRede()
        }
        #endif
        return MonitorDeConexaoDoSistema()
    }()

    /// As peças do aparelho da foto de perfil (contrato 0.2.54). No esquema Local o dublê libera a
    /// verificação (ou bloqueia, por `-FRILA_FOTO_VERIFICACAO`) e não envia.
    private static func ferramentasDaFoto(para api: any ApiCliente) -> FerramentasDaFoto {
        #if DEBUG
        if api is ApiClienteEmMemoria {
            return FerramentasDaFoto(
                preparador: PreparadorDeFotoDoSistema(),
                verificador: VerificadorLocalDeFotoSimulado.pelosArgumentos(),
                enviador: EnviadorDeMidiaSimulado()
            )
        }
        #endif
        return FerramentasDaFoto(
            preparador: PreparadorDeFotoDoSistema(),
            verificador: VerificadorLocalDeFotoDoSistema(),
            enviador: EnviadorDeMidiaHTTP()
        )
    }

    private static func temFluxo(_ destino: DestinoDaConta?) -> Bool {
        switch destino {
        case .profissional?, .contratante?: true
        default: false
        }
    }

    private var conteudoComCicloDeVida: some View {
        Group {
            #if DEBUG
            // Entrada isolada para o UI test do cadastro; a entrada por código fará a ligação de produto.
            if api is ApiClienteEmMemoria, ProcessInfo.processInfo.arguments.contains("-FRILA_FLUXO_CONTRATANTE_SEM_REDE_UI_TEST") {
                // Falha isolada do carregamento do fluxo, sem derrubar a avaliação da sessão.
                FluxoDoContratante(api: ApiClienteEmMemoria(cenario: .semRede), fila: nil, sair: acaoDeSair)
            } else if api is ApiClienteEmMemoria, ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_AVALIACAO_UI_TEST") {
                DestinoDaAvaliacaoParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_MINHAS_VAGAS") {
                let estabelecimento = EstabelecimentoDaConta(
                    id: UUID(uuidString: "30000000-0000-0000-0000-000000000001")!,
                    nome: "Bistrô Ipê",
                    papel: .administrador
                )
                TelaMinhasVagas(
                    viewModel: MinhasVagasViewModel(api: api, estabelecimento: estabelecimento),
                    api: api,
                    fila: armazenamento,
                    roteador: roteadorDoContratante
                )
                .task { aplicarAvisoDosArgumentos() }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO") {
                let apiCadastro = ProcessInfo.processInfo.arguments.contains("-FRILA_CADASTRO_UI_TEST")
                    ? ApiClienteEmMemoria(cenario: .primeiroAcesso) : api
                if let armazenamento {
                    TelaCadastroEstabelecimento(api: apiCadastro, fila: armazenamento, responsavelNome: "Conta de teste", sair: acaoDeSair)
                } else {
                    EstadoCarregando()
                }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_SUPORTE_TURNO") {
                TelaSuporteTurnoParaTeste()
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_HISTORICO_TURNOS") {
                NavigationStack { TelaHistoricoDeTurnos(api: api) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_LICENCAS") {
                NavigationStack { TelaLicencas() }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_POR_QUE_RECEBO_VAGAS") {
                NavigationStack { TelaPorQueReceboVagas(api: api) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PERFIL_PROFISSIONAL") {
                NavigationStack { TelaPerfilProfissional(api: api, modo: .edicao) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_APRESENTACAO") {
                NavigationStack { TelaApresentacaoERegioes(api: api) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_EXCLUSAO_CONTA") {
                NavigationStack { TelaExclusaoDeConta(viewModel: ExclusaoDeContaViewModel(api: api, aoConcluir: acaoDeSair)) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_EQUIPE_CONFIANCA") {
                NavigationStack { TelaEquipeDeConfianca(api: api, estabelecimentoID: UUID(uuidString: "30000000-0000-0000-0000-000000000001")!) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PERFIL_ESTABELECIMENTO") {
                NavigationStack { TelaPerfilEstabelecimento(api: api, sair: acaoDeSair) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_AJUDA_PERFIL") {
                NavigationStack { TelaAjudaPerfil(enderecos: .padrao) }
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_EXPLICACAO_PUSH") {
                TelaExplicacaoDoPush(modelo: permissaoDePush, perfil: .profissional)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_MEU_TURNO_DETALHE") {
                TelaMeuTurnoParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PRESENCA_TURNO") {
                TelaPresencaParaTeste(api: api, localizacao: localizacao)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_SECAO_CANDIDATOS") {
                TelaCandidatosParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_REPUBLICAR_VAGA") {
                TelaRepublicarVagaParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_AVALIACAO_CONTRATANTE") {
                TelaAvaliacaoContratanteParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_FOLHA_CANCELAMENTO") {
                TelaCancelamentoParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_FOLHA_DENUNCIA") {
                TelaFolhaDenunciaParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_PERFIL_PUBLICO_TESTE") {
                TelaPerfilPublicoParaTeste(api: api)
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_DETALHE_LICENCA") {
                TelaDetalheLicencaParaTeste()
            } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CATALOGO") {
                catalogo
            } else {
                fluxoOuTelaSemSessao
            }
            #else
            fluxoOuTelaSemSessao
            #endif
        }
        #if DEBUG || FRILA_MEDICAO
        .overlay(alignment: .bottomTrailing) {
            if RegistroDeMedicoes.ativo { BotaoDeMedicoes() }
        }
        #endif
        #if DEBUG
        .overlay {
            if pushSimuladoAgendado {
                Color.clear
                    .frame(width: 1, height: 1)
                    .accessibilityIdentifier("push-simulado-agendado")
            }
        }
        #endif
        .modifier(GuardaDeDocumento(api: api, repositorio: repositorioTurnos, fila: armazenamento,
                                   habilitada: Self.temFluxo(destinoAtual) || destinoAtual == .funcoesEHorarios, contaID: contaID, presencaVisivel: roteador.aba == .turnos, sair: acaoDeSair,
                                   abrirTurnos: { roteador.abrirMeusTurnos() }))
        .environment(permissaoDePush)
        .sheet(isPresented: $permissaoDePush.explicacaoVisivel) {
            TelaExplicacaoDoPush(modelo: permissaoDePush, perfil: destinoAtual == .contratante ? .contratante : .profissional)
        }
        .task { await avaliarSessao() }
        .task { await permissaoDePush.atualizar() }
        // O token de push passa a ser da conta que está no aparelho, a cada abertura com sessão e a
        // cada entrada (#162). Sem token, ainda não há o que registrar. O roteador do push fica
        // sabendo de quem é o aparelho antes do registro, com o vínculo guardado, para o toque que
        // abriu o app não esperar a rede, e de novo depois, com o vínculo que o servidor confirmou.
        // Só fica registrado quem tem a permissão: sem ela, o token sai do servidor (contrato de
        // `registrar_dispositivo`), e volta quando a permissão vier.
        .task(id: ContaNaTela(contaID: contaID, destino: destinoAtual, permissao: permissaoDePush.estado)) {
            guard let contaID, let permissao = permissaoDePush.estado else { return }
            await informarContaAoPush(contaID)
            if permissao == .concedida {
                // Quem entra depois de uma saída só volta a receber do sistema quando o servidor
                // confirma o token para ela: a ordem está em `AparelhoDePush.ligar`.
                await aparelho.ligar(para: contaID, canal: canal)
            } else {
                await aparelho.suspender()
            }
            await informarContaAoPush(contaID)
            #if DEBUG
            if !Task.isCancelled { aplicarPushDosArgumentos() }
            #endif
            await descartarAvisosDeAntesDoVinculo()
        }
        // O token do FCM chega depois da entrada, e o registro dele termina fora da tarefa acima: o
        // roteador do push fica sabendo do vínculo novo por aqui.
        .task {
            for await _ in await aparelho.mudancasDoVinculo() {
                if let contaID { await informarContaAoPush(contaID) }
                Task { await descartarAvisosDeAntesDoVinculo() }
            }
        }
        // Suspensão e reativação não têm tela própria no payload: a conta é reavaliada, e é a
        // situação dela que decide o que abre.
        .onChange(of: roteadorDePush.reavaliacoesDaConta) {
            Task { await avaliarSessao() }
        }
        #if DEBUG
        .onReceive(NotificationCenter.default.publisher(for: .frilaAvisoSimuladoDaConta)) { _ in
            roteadorDePush.tocar(payload: ["tipo": TipoDeAviso.suspensao.rawValue], entregueEm: .now)
        }
        #endif
        // Sem ampliar o observador (que só avisa encerramento): ao voltar a ficar ativo, a entrada
        // confere a sessão de novo. Cobre quem entrou pela seção de validação (Debug) e saiu do app.
        .onChange(of: fase) { antiga, nova in
            // Sem a tela de carregamento: ela desmontaria a entrada, e quem foi buscar o código no
            // e-mail voltaria para a tela do e-mail.
            if nova == .active, destinoAtual == nil { Task { await avaliarSessao(mostrandoCarregamento: false) } }
            // A pessoa pode ter mudado a permissão de notificação nos Ajustes.
            if TelemetriaCicloDeVida.deveRegistrarAbertura(de: antiga, para: nova) {
                Task { await permissaoDePush.atualizar() }
                Task { await telemetria.registrar(.appAberto) }
            }
        }
        .task {
            guard let observador = api as? any ObservadorDeSessao else { return }
            for await _ in observador.encerramentos() {
                UserDefaultsArmazenamentoAvaliacoes().limpar()
                CacheEquipeDeConfianca.compartilhado.limpar()
                CacheDeLeituras.compartilhado.limpar()
                await aparelho.desvincular()
                await canal.suspenderEntrega()
                await canal.limparEntregues()
                roteadorDePush.semSessao()
                contaID = nil
                roteador.reiniciarParaOutraConta()
                geracaoDaEntrada &+= 1
                carregandoDestino = true
                destinoAtual = nil
                await avaliarSessao()
            }
        }
        .task { await acompanharOffline() }
    }

    /// Quem diz à fila que há conexão. Nos testes de tela da saída na fila, ela "cai e volta" quando o app volta à frente.
    private var monitorDaFila: any MonitorDeConexao {
        #if DEBUG
        if api is ApiClienteEmMemoria, ProcessInfo.processInfo.arguments.contains(where: { $0 == "-FRILA_SAIDA_NA_FILA" || $0 == "-FRILA_ENTRADA_NA_FILA" }) {
            return ConexaoQueVoltaComOApp()
        }
        #endif
        return MonitorDeConexaoDoSistema()
    }

    /// Cache e fila offline (#111): a fila sai quando a conexão volta, e a sessão encerrada apaga o
    /// que este aparelho guardou da conta. Sem o banco local, o app funciona só com rede.
    private func acompanharOffline() async {
        guard let armazenamento else { return }
        #if DEBUG
        // Reproduz o check-in guardado antes do cancelamento, somente no dublê Local.
        if api is ApiClienteEmMemoria,
           ProcessInfo.processInfo.arguments.contains("-FRILA_CHECKIN_CANCELADO_NA_FILA_UI_TEST"),
           let turno = try? await api.meusTurnos().first(where: { $0.cancelado }) {
            try? await armazenamento.enfileirar(AcaoPendente(
                tipo: .checkin, turnoID: turno.id,
                instanteDoToque: Date(timeIntervalSince1970: 1_800_000_000), chave: UUID()
            ))
        }
        #endif
        let sincronizador = SincronizadorAcoes(fila: armazenamento, api: api, avaliacaoJaRegistrada: { acao in
            guard let turnoID = acao.turnoID, let contaID = acao.contaID else { return }
            UserDefaultsArmazenamentoAvaliacoes().registrarSemResposta(para: turnoID, contaID: contaID)
        }, avaliacaoRecusada: { acao in
            guard let turnoID = acao.turnoID, let contaID = acao.contaID else { return }
            UserDefaultsArmazenamentoAvaliacoes().remover(para: turnoID, contaID: contaID)
        })
        sincronizadorDaFila = sincronizador
        let telemetria = telemetria
        // Ao reconectar e na abertura com rede: primeiro as ações (que podem gerar eventos), depois a telemetria.
        let reenvio = ReenvioAoReconectar(monitor: monitorDaFila) { [api] in
            // Abertura sem internet: os recursos são lidos quando a conexão voltar.
            if await api.recursosDaSessao() == nil { _ = try? await api.configuracaoDoApp() }
            await sincronizador.sincronizar()
            await telemetria.reenviar()
        }
        let saida = SaidaDaConta(api: api, armazenamento: armazenamento, aparelho: aparelho, canal: canal,
                                limparAvaliacoes: {
                                    UserDefaultsArmazenamentoAvaliacoes().limpar()
                                    CacheEquipeDeConfianca.compartilhado.limpar()
                                    CacheDeLeituras.compartilhado.limpar()
                                })
        let observador = api as? any ObservadorDeSessao
        await withTaskGroup(of: Void.self) { grupo in
            grupo.addTask { await reenvio.acompanhar() }
            if let observador {
                grupo.addTask { await saida.acompanharEncerramentos(de: observador) }
            }
        }
    }

    @ViewBuilder
    private var fluxoOuTelaSemSessao: some View {
        #if DEBUG
        if deveAbrirEntrada, destinoAtual == nil {
            FluxoDeEntrada(api: api, verificadorDeIdade: verificadorDeIdade) { destino in
                aplicarDestinoManual(destino)
            }
            .id(geracaoDaEntrada)
        } else {
            conteudoPrincipal
        }
        #else
        conteudoPrincipal
        #endif
    }

    @ViewBuilder
    private var conteudoPrincipal: some View {
        if carregandoDestino {
            EstadoCarregando()
        } else if let erroAoAvaliar {
            VStack(spacing: FrilaEspaco.medio) {
                AvisoFrila(verbatim: erroAoAvaliar, tom: .erro)
                BotaoSecundario("Tentar novamente") {
                    Task { await avaliarSessao() }
                }
            }
            .padding(FrilaEspaco.medio)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(FrilaCor.fundo.ignoresSafeArea())
        } else if let destinoAtual {
            switch destinoAtual {
            case .profissional:
                fluxoProfissionalView
            case .funcoesEHorarios:
                let contaDoCadastro = contaID
                CriacaoDoPerfilProfissional(api: api, sair: acaoDeSair) {
                    // Uma resposta atrasada não reabre Vagas depois de sair ou trocar de conta.
                    guard destinoAtual == .funcoesEHorarios, contaID == contaDoCadastro else { return }
                    aplicarDestinoIdentificado(.profissional)
                }
            case .contratante:
                fluxoContratanteView
            case let .cadastro(email):
                FluxoDeEntrada(api: api, verificadorDeIdade: verificadorDeIdade, rotaInicial: .cadastro(email: email ?? "")) { destino in
                    aplicarDestinoManual(destino)
                }
                .id(geracaoDaEntrada)
            case let .contaSuspensa(situacao):
                TelaContaSuspensa(
                    viewModel: ContaSuspensaViewModel(
                        situacao: situacao,
                        api: api,
                        contaAindaVale: SessaoDaConta.compartilhada.conferencia(),
                        rascunho: SessaoDaConta.compartilhada.rascunho,
                        aoReativar: {
                            Task { await avaliarSessao() }
                        },
                        sair: acaoDeSair
                    ),
                    api: api
                )
            case .definirSenhaObrigatoria:
                NavigationStack {
                    TelaDefinirSenha(api: api, permitirPular: false, manterDispositivoAtual: true) {
                        Task { await avaliarSessao() }
                    }
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("Sair") { acaoDeSair() }
                                .accessibilityIdentifier("definir-senha-sair")
                        }
                    }
                }
            }
        } else {
            FluxoDeEntrada(api: api, verificadorDeIdade: verificadorDeIdade) { destino in
                aplicarDestinoManual(destino)
            }
            .id(geracaoDaEntrada)
        }
    }

    /// Diz ao roteador do push quem está no aparelho. A tarefa cancelada, ou de uma conta que já
    /// não é a da tela, não informa nada.
    private func informarContaAoPush(_ contaID: UUID) async {
        let vinculo = await aparelho.vinculo()
        // Sem destino, a conta ainda está sendo avaliada: informar agora decidiria um toque pendente
        // sem saber o fluxo dela.
        guard !Task.isCancelled, contaID == self.contaID, let destinoAtual else { return }
        let fluxo: FluxoDaConta = switch destinoAtual {
        case .profissional: .profissional
        case .contratante: .contratante
        // A conta suspensa não tem fluxo: só os avisos da conta (suspensão e reativação) a reavaliam.
        case .funcoesEHorarios, .cadastro, .contaSuspensa, .definirSenhaObrigatoria: .nenhum
        }
        roteadorDePush.contaAtiva(ContaNoAparelho(contaID: contaID, fluxo: fluxo, vinculo: vinculo))
    }

    /// O que foi entregue antes de o aparelho ser da conta que está na tela não é dela: sai da
    /// central. Na troca de conta o vínculo só vale depois da carência, e o que chegar nela sai
    /// quando ela acaba.
    private func descartarAvisosDeAntesDoVinculo() async {
        guard !Task.isCancelled else { return }
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal)
    }

    private func aplicarDestinoManual(_ destino: DestinoAposEntrada) {
        // Uma nova autenticação nunca herda o ID da conta anterior nem o estado de código usado.
        contaID = nil
        geracaoDaEntrada &+= 1
        destinoAtual = nil
        carregandoDestino = true
        Task {
            do {
                contaID = try await IdentidadeDaAvaliacao.obter(api: api, cache: armazenamento, permitirCache: false)
                roteador.reiniciarParaOutraConta()
                aplicarDestinoIdentificado(destino)
            } catch let erroApi as ErroDaApi {
                erroAoAvaliar = MensagemDoErroAPI.texto(erroApi)
            } catch {
                erroAoAvaliar = String(localized: "Não foi possível concluir esta ação. Tente novamente.", bundle: bundleApresentacao)
            }
            carregandoDestino = false
        }
    }

    private func aplicarDestinoIdentificado(_ destino: DestinoAposEntrada) {
        switch destino {
        case .profissional:
            DestinoGuardado.salvar(.profissional)
            destinoAtual = .profissional
        case .funcoesEHorarios:
            DestinoGuardado.salvar(.funcoesEHorarios)
            destinoAtual = .funcoesEHorarios
        case .contratante:
            DestinoGuardado.salvar(.contratante)
            destinoAtual = .contratante
        case let .contaSuspensa(situacao):
            destinoAtual = .contaSuspensa(situacao)
        }
    }

    @ViewBuilder
    private var fluxoContratanteView: some View {
        #if DEBUG
        FluxoDoContratante(api: api, fila: armazenamento, roteador: roteadorDoContratante, sair: acaoDeSair)
            // Aviso da casa simulado: a mesma entrada que o push vai usar (S2 #8). Abre a vaga ou o
            // turno; nunca confirma presença nem reabre vaga sozinho.
            .task { aplicarAvisoDosArgumentos() }
        #else
        FluxoDoContratante(api: api, fila: armazenamento, roteador: roteadorDoContratante, sair: acaoDeSair)
        #endif
    }

    @ViewBuilder
    private var fluxoProfissionalView: some View {
        #if DEBUG
        FluxoDoProfissional(api: api, contaID: contaID, roteador: roteador, repositorioTurnos: repositorioTurnos, localizacao: localizacao, fila: armazenamento, sair: acaoDeSair) {
            Button { mostrandoCatalogo = true } label: {
                Label("Catálogo", systemImage: "books.vertical")
            }
            .accessibilityShowsLargeContentViewer()
            .accessibilityHint("Abre o catálogo de componentes, só em Debug")
        }
        .id(contaID)
        .sheet(isPresented: $mostrandoCatalogo) { catalogo }
        .task {
            // Roteador de destino com vaga_id simulado (#105 C3): a mesma entrada que o push do tipo
            // vaga vai usar (S2 #8). Abre o detalhe; nunca candidata sozinho.
            guard !rotaInicialAplicada else { return }
            if api is ApiClienteEmMemoria, let turnoID = Self.turnoIDDosArgumentos() {
                rotaInicialAplicada = true
                roteador.abrirAvaliacao(turnoID: turnoID)
                return
            }
            guard let vagaID = Self.vagaIDDosArgumentos() else { return }
            rotaInicialAplicada = true
            roteador.abrirVaga(id: vagaID)
        }
        #else
        FluxoDoProfissional(api: api, contaID: contaID, roteador: roteador, repositorioTurnos: repositorioTurnos, localizacao: localizacao, fila: armazenamento, sair: acaoDeSair)
            .id(contaID)
        #endif
    }

    #if DEBUG
    private var deveAbrirEntrada: Bool {
        let args = ProcessInfo.processInfo.arguments
        if args.contains("-FRILA_ENTRADA") { return true }
        if let indice = args.firstIndex(of: "-FRILA_SCENARIO"), args.indices.contains(indice + 1) {
            let cenario = args[indice + 1]
            return ["primeiro-acesso", "entrada", "codigo-errado", "codigo-expirado", "menor-de-idade"].contains(cenario)
        }
        return false
    }

    /// `-FRILA_VAGA_ID <uuid>`: só existe em Debug, e a leitura também fica dentro do bloco.
    private static func vagaIDDosArgumentos() -> UUID? {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: "-FRILA_VAGA_ID"), argumentos.indices.contains(indice + 1) else { return nil }
        return UUID(uuidString: argumentos[indice + 1])
    }

    /// `-FRILA_AVISO <tipo> -FRILA_AVISO_ID <uuid>`: abre o destino de um aviso da casa, como o toque
    /// no push (#8) vai abrir. O id é o `vaga_id` em `vaga_vazia` e o `turno_id` nos outros tipos.
    private func aplicarAvisoDosArgumentos() {
        let argumentos = ProcessInfo.processInfo.arguments
        guard !rotaInicialAplicada,
              let tipo = argumentos.firstIndex(of: "-FRILA_AVISO"), argumentos.indices.contains(tipo + 1),
              let id = argumentos.firstIndex(of: "-FRILA_AVISO_ID"), argumentos.indices.contains(id + 1),
              let aviso = AvisoDoContratante(
                  tipo: argumentos[tipo + 1],
                  payload: ["vaga_id": argumentos[id + 1], "turno_id": argumentos[id + 1]]
              ) else { return }
        rotaInicialAplicada = true
        roteadorDoContratante.abrir(aviso)
    }

    /// `-FRILA_PUSH <tipo> -FRILA_PUSH_ID <uuid>`: o toque num push, pelo caminho inteiro do #8, só
    /// contra o dublê. O id vai como `vaga_id` e como `turno_id`, e o roteador usa o que o tipo pede.
    /// Os avisos de chamada direta levam o id da chamada em `-FRILA_PUSH_CHAMADA_ID` (`chamada_id`).
    /// Com `-FRILA_PUSH_DE_ANTES`, o aviso chegou antes de o aparelho ser da conta e não abre nada.
    /// Com `-FRILA_PUSH_NOTIFICACAO_EM <segundos>`, o payload vai numa notificação local: quem a
    /// mostra e entrega o toque é o sistema, pelo `AppDelegate`, com o app aberto, em segundo plano
    /// ou fechado, como no push de verdade. Precisa da permissão do sistema (`-FRILA_PERMISSAO_PUSH sistema`).
    /// Com `-FRILA_PUSH_TOQUE_COM <caminho>`, o toque é entregue quando o teste cria o arquivo, sem gesto na tela: um gesto
    /// do XCTest com um alerta do app aberto o fecharia antes.
    private func aplicarPushDosArgumentos() {
        let argumentos = ProcessInfo.processInfo.arguments
        guard api is ApiClienteEmMemoria, !rotaInicialAplicada,
              let tipo = argumentos.firstIndex(of: "-FRILA_PUSH"), argumentos.indices.contains(tipo + 1) else { return }
        var payload = ["tipo": argumentos[tipo + 1]]
        if let id = argumentos.firstIndex(of: "-FRILA_PUSH_ID"), argumentos.indices.contains(id + 1) {
            payload["vaga_id"] = argumentos[id + 1]
            payload["turno_id"] = argumentos[id + 1]
        }
        if let pos = argumentos.firstIndex(of: "-FRILA_PUSH_POSICAO_ID"), argumentos.indices.contains(pos + 1) {
            payload["posicao_id"] = argumentos[pos + 1]
        }
        if let chamada = argumentos.firstIndex(of: "-FRILA_PUSH_CHAMADA_ID"), argumentos.indices.contains(chamada + 1) {
            payload["chamada_id"] = argumentos[chamada + 1]
        }
        if let gatilho = argumentos.firstIndex(of: "-FRILA_PUSH_TOQUE_COM"), argumentos.indices.contains(gatilho + 1) {
            rotaInicialAplicada = true
            let (arquivo, aviso, push, listas) = (argumentos[gatilho + 1], payload, roteadorDePush, atualizacao)
            Task { @MainActor in
                for _ in 0..<1_200 where !FileManager.default.fileExists(atPath: arquivo) {
                    try? await Task.sleep(for: .milliseconds(100))
                }
                guard FileManager.default.fileExists(atPath: arquivo) else { return }
                if case .abrir = push.tocar(payload: aviso, entregueEm: .now) { listas.avisoChegou() }
            }
            return
        }
        if let espera = argumentos.firstIndex(of: "-FRILA_PUSH_NOTIFICACAO_EM"), argumentos.indices.contains(espera + 1),
           let segundos = TimeInterval(argumentos[espera + 1]), segundos > 0 {
            // Sem a permissão o sistema recusa a notificação: espera a pessoa conceder.
            guard permissaoDePush.estado == .concedida else { return }
            rotaInicialAplicada = true
            let conteudo = UNMutableNotificationContent()
            conteudo.title = "Frila"
            conteudo.body = "Aviso simulado: \(argumentos[tipo + 1])"
            conteudo.userInfo = payload
            let pedido = UNNotificationRequest(
                identifier: UUID().uuidString, content: conteudo,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: segundos, repeats: false)
            )
            // O sinal do teste só sai com o agendamento confirmado: quem o vê encerra o app.
            UNUserNotificationCenter.current().add(pedido) { @Sendable erro in
                guard erro == nil else { return }
                Task { @MainActor in pushSimuladoAgendado = true }
            }
            return
        }
        rotaInicialAplicada = true
        let entregueEm: Date = argumentos.contains("-FRILA_PUSH_DE_ANTES") ? .distantPast : .now
        roteadorDePush.tocar(payload: payload, entregueEm: entregueEm)
    }

    fileprivate static func turnoIDDosArgumentos() -> UUID? {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: "-FRILA_AVALIACAO_TURNO_ID"), argumentos.indices.contains(indice + 1) else { return nil }
        return UUID(uuidString: argumentos[indice + 1])
    }

    // A simulação de conflito chama `candidatar`: só roda contra o dublê, nunca contra um Supabase de
    // verdade, para não criar candidatura real em nenhum ambiente.
    private var catalogo: some View {
        CatalogoDesignSystem(api: api, permitirSimulacaoDeConflito: api is ApiClienteEmMemoria)
    }
    #endif

    private func avaliarSessao(mostrandoCarregamento: Bool = true) async {
        #if DEBUG
        if deveAbrirEntrada {
            carregandoDestino = false
            return
        }
        #endif

        if mostrandoCarregamento { carregandoDestino = true }
        let possuiSessao = await api.possuiSessao()
        // Sem sessão e sem erro na tela, a entrada continua onde estava (e-mail, código ou cadastro).
        if !mostrandoCarregamento, !possuiSessao, erroAoAvaliar == nil { return }
        carregandoDestino = true
        erroAoAvaliar = nil
        guard possuiSessao else {
            roteadorDePush.semSessao()
            contaID = nil
            destinoAtual = nil
            carregandoDestino = false
            return
        }

        if let estado = try? await api.estadoAutenticacao() {
            if estado.autenticado, !estado.dispositivoVerificado {
                await api.sair(tokenFCM: nil)
                roteadorDePush.semSessao()
                contaID = nil
                geracaoDaEntrada &+= 1
                destinoAtual = nil
                carregandoDestino = false
                return
            }
            if estado.precisaDefinirSenha {
                contaID = nil
                destinoAtual = .definirSenhaObrigatoria
                carregandoDestino = false
                return
            }
        }

        do {
            let destino = try await DestinoDaConta.avaliarComRecuperacaoOffline(api: api)
            if destino.tipoGuardavel != nil {
                do {
                    contaID = try await IdentidadeDaAvaliacao.obter(api: api, cache: armazenamento)
                } catch let erro as ErroDaApi where erro.codigo == .semRede {
                    // O destino guardado continua disponível sem identidade. Só a avaliação depende dela.
                    contaID = nil
                }
            } else {
                contaID = nil
            }
            destinoAtual = destino
            carregandoDestino = false
        } catch let erroApi as ErroDaApi {
            erroAoAvaliar = MensagemDoErroAPI.texto(erroApi)
            carregandoDestino = false
        } catch {
            erroAoAvaliar = String(localized: "Não foi possível concluir esta ação. Tente novamente.", bundle: bundleApresentacao)
            carregandoDestino = false
        }
    }

    private var acaoDeSair: () -> Void {
        { Task { await sairDaConta() } }
    }

    @MainActor
    private func sairDaConta() async {
        roteadorDePush.semSessao()
        contaID = nil
        geracaoDaEntrada &+= 1
        carregandoDestino = true
        destinoAtual = nil
        // A saída suspende a entrega do sistema neste aparelho, antes e depois de falar com o
        // servidor, e tira da central o que a conta recebeu, para quem pegar o aparelho depois (RN15).
        await saidaDaConta.sair()
        roteador.reiniciarParaOutraConta()
        // A pilha do contratante também volta ao início: sem isso a próxima entrada reabria a vaga
        // que estava aberta na hora de sair (E2E de 21/10).
        roteadorDoContratante.voltarParaAsVagas()
        destinoAtual = nil
        await avaliarSessao()
    }

    /// A saída depois da exclusão: com outra conta no aparelho, antes ou no meio do caminho, a tela
    /// e a sessão dela ficam como estão.
    @MainActor
    private func sairDaContaExcluida(_ conta: UUID) async -> Bool {
        guard let porta = api as? any ExclusaoDeContaPorta else { return false }
        if let atual = await porta.contaDaSessao(), atual != conta { return true }
        roteadorDePush.semSessao()
        contaID = nil
        geracaoDaEntrada &+= 1
        carregandoDestino = true
        destinoAtual = nil
        let saiu = await saidaDaConta.sair(contaExcluida: conta, porta: porta)
        if let atual = await porta.contaDaSessao(), atual != conta {
            await avaliarSessao()
            return true
        }
        roteador.reiniciarParaOutraConta()
        roteadorDoContratante.voltarParaAsVagas()
        destinoAtual = nil
        await avaliarSessao()
        return saiu
    }

    private var saidaDaConta: SaidaDaConta {
        SaidaDaConta(api: api, armazenamento: armazenamento, aparelho: aparelho, canal: canal,
                     limparAvaliacoes: {
                         UserDefaultsArmazenamentoAvaliacoes().limpar()
                         CacheEquipeDeConfianca.compartilhado.limpar()
                         CacheDeLeituras.compartilhado.limpar()
                     })
    }
}

/// A conta, o fluxo e a permissão de notificação: quando um deles muda, o registro do aparelho e o
/// roteador do push são atualizados.
private struct ContaNaTela: Equatable {
    let contaID: UUID?
    let destino: DestinoDaConta?
    let permissao: EstadoDaPermissaoDePush?
}

/// O cadastro mantém seu modelo enquanto há erro e usa a mesma saída dos demais fluxos.
private struct CriacaoDoPerfilProfissional: View {
    @State private var mostrarConfirmacaoDeSaida = false
    @State private var viewModel: PerfilProfissionalViewModel
    private let api: any ApiCliente
    let sair: () -> Void
    let aoConcluir: () -> Void

    init(api: any ApiCliente, sair: @escaping () -> Void, aoConcluir: @escaping () -> Void) {
        self.api = api
        self.sair = sair
        self.aoConcluir = aoConcluir
        #if DEBUG
        if api is ApiClienteEmMemoria,
           ProcessInfo.processInfo.arguments.contains("-FRILA_BUSCA_PERFIL_UI_TEST") {
            // Só a busca externa é simulada: cadastro, seleção e envio usam o fluxo de produto.
            _viewModel = State(initialValue: PerfilProfissionalViewModel(api: api, buscarPontoBase: { _ in
                let item = MKMapItem(placemark: MKPlacemark(coordinate:
                    CLLocationCoordinate2D(latitude: -15.8267, longitude: -47.9218)))
                item.name = "Guará II"
                return [item]
            }))
            return
        }
        #endif
        _viewModel = State(initialValue: PerfilProfissionalViewModel(api: api, modo: .criacao))
    }

    var body: some View {
        conteudoDaTela
            .sheet(isPresented: $mostrarConfirmacaoDeSaida) { confirmacaoDeSaida }
    }

    @ViewBuilder
    private var conteudoDaTela: some View {
        NavigationStack {
            TelaPerfilProfissional(viewModel: viewModel, aoSalvar: aoConcluir)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { mostrarConfirmacaoDeSaida = true } label: {
                            Text("Sair", bundle: bundleApresentacao)
                        }
                        .accessibilityShowsLargeContentViewer()
                        .accessibilityIdentifier("criacao-perfil-sair")
                    }
                }
        }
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
                ExclusaoDeContaNoCadastro(api: api)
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

private struct TelaInicialDaFundacao: View {
    var body: some View {
        VStack(spacing: FrilaEspaco.compacto) {
            Image(systemName: "briefcase.fill")
                .font(FrilaTipo.tituloGrande)
                .foregroundStyle(FrilaCor.primaria)
            Text("Frila")
                .font(FrilaTipo.tituloGrande)
                .foregroundStyle(FrilaCor.texto)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(FrilaCor.fundo.ignoresSafeArea())
        .accessibilityElement(children: .combine)
    }
}

/// Dev e Prod sem Supabase param aqui, com o motivo, em vez de abrir com dados simulados.
private struct TelaDeConfiguracaoInvalida: View {
    let erro: ErroDeConfiguracao

    var body: some View {
        ContentUnavailableView {
            Label("Configuração incompleta", systemImage: "exclamationmark.triangle.fill")
        } description: {
            Text(verbatim: erro.description)
        }
        .background(FrilaCor.fundo.ignoresSafeArea())
        .accessibilityIdentifier("configuracao-invalida")
    }
}

#if DEBUG
/// Usa a tela de produto e um armazenamento isolado, apenas contra o dublê Local.
private struct DestinoDaAvaliacaoParaTeste: View {
    @State private var viewModel: AvaliacaoTurnoViewModel

    init(api: any ApiCliente) {
        let contaID = UUID(uuidString: "10000000-0000-0000-0000-000000000001")!
        let turnoID = EntradaDoApp.turnoIDDosArgumentos() ?? UUID(uuidString: "22000000-0000-0000-0000-000000000001")!
        let armazenamento = ArmazenamentoAvaliacoesEmMemoria()
        if ProcessInfo.processInfo.arguments.contains("-FRILA_AVALIACAO_SALVA_UI_TEST") {
            armazenamento.salvar(resposta: false, para: turnoID, contaID: contaID)
        }
        _viewModel = State(initialValue: AvaliacaoTurnoViewModel(turnoID: turnoID, contaID: contaID,
                                                              api: api, armazenamento: armazenamento))
    }

    var body: some View {
        NavigationStack { TelaAvaliacao(viewModel: viewModel) }
    }
}

/// Apresenta a folha de suporte de turno com armazenamento de estado estável para UI test (#21).
private struct TelaSuporteTurnoParaTeste: View {
    @State private var viewModel: SuporteTurnoViewModel

    init() {
        let dados = ContextoSuporteTurno(
            turnoID: UUID(uuidString: "11111111-2222-3333-4444-555555555555")!,
            funcao: "Garçom",
            contratante: "Bar do Lago",
            profissional: "Lucas Silva",
            inicio: Date(timeIntervalSince1970: 1775000000),
            fim: Date(timeIntervalSince1970: 1775014400),
            endereco: "CLS 405 Bloco C, Asa Sul, Brasília - DF"
        )
        _viewModel = State(initialValue: SuporteTurnoViewModel(dados: dados))
    }

    var body: some View {
        FolhaSuporteTurno(viewModel: viewModel)
    }
}

private struct TelaMeuTurnoParaTeste: View {
    let api: any ApiCliente
    @State private var viewModel: MeuTurnoViewModel?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let viewModel {
                NavigationStack {
                    TelaMeuTurno(viewModel: viewModel)
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let agora = Date()
            let inicio = agora.addingTimeInterval(3600)
            let fim = agora.addingTimeInterval(5 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto", periodo: periodo, valor: Dinheiro(centavos: 15000))
                let reputacao = Reputacao(positivas: 10, total: 10, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
                let contraparte = PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar do Lago", reputacao: reputacao)
                let turno = Turno(id: UUID(), posicaoID: UUID(), vaga: vaga, contraparte: contraparte, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false)
                viewModel = MeuTurnoViewModel(turno: turno, api: api)
            }
        }
    }
}

private struct TelaPresencaParaTeste: View {
    let api: any ApiCliente
    let localizacao: any LeitorDeLocalizacao
    @State private var presencaVM: PresencaDoTurnoViewModel?
    @State private var meuTurnoVM: MeuTurnoViewModel?

    init(api: any ApiCliente, localizacao: any LeitorDeLocalizacao) {
        self.api = api
        self.localizacao = localizacao
    }

    var body: some View {
        Group {
            if let presencaVM {
                NavigationStack {
                    ScrollView {
                        SecaoDePresenca(viewModel: presencaVM, turno: meuTurnoVM)
                            .padding(FrilaEspaco.medio)
                    }
                    .background(FrilaCor.fundo.ignoresSafeArea())
                    .navigationTitle("Presença")
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let agora = Date()
            let inicio = agora.addingTimeInterval(-15 * 60)
            let fim = agora.addingTimeInterval(4 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto", periodo: periodo, valor: Dinheiro(centavos: 15000))
                let reputacao = Reputacao(positivas: 10, total: 10, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
                let contraparte = PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar do Lago", reputacao: reputacao)
                let turno = Turno(id: UUID(), posicaoID: UUID(), vaga: vaga, contraparte: contraparte, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false)
                let pVM = PresencaDoTurnoViewModel(turno: turno, api: api, localizacao: localizacao)
                let mVM = MeuTurnoViewModel(turno: turno, api: api, presenca: pVM)
                presencaVM = pVM
                meuTurnoVM = mVM
            }
        }
    }
}

private struct TelaCandidatosParaTeste: View {
    let api: any ApiCliente
    @State private var vaga: VagaNoPainel?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let vaga {
                NavigationStack {
                    ScrollView {
                        SecaoDeCandidatos(
                            vaga: vaga,
                            api: api,
                            relerVaga: { vaga },
                            abrirPerfil: { _ in }
                        )
                        .padding(FrilaEspaco.medio)
                    }
                    .background(FrilaCor.fundo.ignoresSafeArea())
                    .navigationTitle("Candidatos")
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let agora = Date()
            let inicio = agora.addingTimeInterval(72 * 3600)
            let fim = inicio.addingTimeInterval(4 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                let resumo = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto", periodo: periodo, valor: Dinheiro(centavos: 15000))
                let v = VagaNoPainel(
                    vaga: resumo,
                    modo: .selecao,
                    estado: .publicada,
                    alertaVagaVazia: false,
                    candidatosPendentes: 2,
                    posicoes: [PosicaoNoPainel(id: UUID(), estado: .aberta, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false)]
                )
                self.vaga = v
            }
        }
    }
}

private struct TelaRepublicarVagaParaTeste: View {
    let api: any ApiCliente
    @State private var viewModel: RepublicarVagaViewModel?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let viewModel {
                TelaRepublicarVaga(viewModel: viewModel)
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let agora = Date()
            let inicio = agora.addingTimeInterval(-24 * 3600)
            let fim = agora.addingTimeInterval(-20 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                let resumo = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto", periodo: periodo, valor: Dinheiro(centavos: 15000))
                let vaga = VagaNoPainel(
                    vaga: resumo,
                    modo: .urgencia,
                    estado: .encerrada,
                    alertaVagaVazia: false,
                    candidatosPendentes: 0,
                    posicoes: []
                )
                viewModel = RepublicarVagaViewModel(vagaOriginal: vaga, api: api)
            }
        }
    }
}

private struct TelaAvaliacaoContratanteParaTeste: View {
    let api: any ApiCliente
    @State private var acompanhamento: AcompanhamentoViewModel?
    @State private var turno: TurnoAcompanhado?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let acompanhamento, let turno {
                NavigationStack {
                    DestinoAvaliacaoDoContratante(viewModel: acompanhamento, turno: turno, api: api)
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let casaID = UUID(uuidString: "30000000-0000-0000-0000-000000000001")!
            let contaID = UUID(uuidString: "10000000-0000-0000-0000-000000000001")!
            let agora = Date()
            let vm = AcompanhamentoViewModel(api: api, estabelecimentoID: casaID, agora: { agora }, contaID: contaID)
            let turnoID = UUID()
            let posicaoID = UUID()
            let inicio = agora.addingTimeInterval(-5 * 3600)
            let fim = agora.addingTimeInterval(-1 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                let resumo = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto", periodo: periodo, valor: Dinheiro(centavos: 15000))
                let reputacao = Reputacao(positivas: 5, total: 5, taxaComparecimento: nil, turnosConsiderados: 5, turnosRealizados: 5)
                let profissional = PerfilPublico(id: UUID(), tipo: .profissional, nome: "Lucas Silva", reputacao: reputacao)
                let posicao = PosicaoNoPainel(
                    id: posicaoID,
                    estado: .cumprida,
                    profissional: profissional,
                    turnoID: turnoID,
                    verificacao: .verificado,
                    emAtraso: false
                )
                let t = TurnoAcompanhado(vaga: resumo, posicao: posicao)
                self.turno = t
                self.acompanhamento = vm
            }
        }
    }
}

private struct TelaCancelamentoParaTeste: View {
    let api: any ApiCliente
    @State private var viewModel: CancelamentoViewModel?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let viewModel {
                FolhaDeCancelamento(viewModel: viewModel, fechar: {})
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let agora = Date()
            let inicio = agora.addingTimeInterval(3600)
            let fim = agora.addingTimeInterval(5 * 3600)
            if let periodo = try? Periodo(inicio: inicio, fim: fim) {
                viewModel = CancelamentoViewModel(
                    lado: .profissional,
                    posicaoID: UUID(),
                    turnoID: UUID(),
                    periodo: periodo,
                    api: api,
                    relogio: RelogioDoSistema(),
                    fila: nil,
                    aoConcluir: { _ in }
                )
            }
        }
    }
}

private struct TelaFolhaDenunciaParaTeste: View {
    let api: any ApiCliente
    @State private var viewModel: SegurancaViewModel?

    init(api: any ApiCliente) {
        self.api = api
    }

    var body: some View {
        Group {
            if let viewModel {
                FolhaDeDenuncia(model: viewModel)
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let reputacao = Reputacao(positivas: 10, total: 10, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
            let perfil = PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar do Lago", reputacao: reputacao)
            viewModel = SegurancaViewModel(
                perfil: perfil,
                turnoID: UUID(),
                api: api,
                bloqueios: BloqueiosDaSessao()
            )
        }
    }
}

private struct TelaPerfilPublicoParaTeste: View {
    let api: any ApiCliente
    let bloqueios: BloqueiosDaSessao
    @State private var perfil: PerfilPublico?

    init(api: any ApiCliente) {
        self.api = api
        self.bloqueios = BloqueiosDaSessao()
    }

    var body: some View {
        Group {
            if let perfil {
                NavigationStack {
                    TelaPerfilPublico(perfil: perfil, api: api, bloqueios: bloqueios)
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            let id = UUID(uuidString: "80000000-0000-0000-0000-000000000001")!
            let reputacao = Reputacao(positivas: 7, total: 7, taxaComparecimento: 1.0, turnosConsiderados: 7, turnosRealizados: 7)
            let p = PerfilPublico(id: id, tipo: .profissional, nome: "Ana Cunha", funcoes: ["Garçom"], reputacao: reputacao)
            self.perfil = p
        }
    }
}

private struct TelaDetalheLicencaParaTeste: View {
    @State private var licenca: LicencaDePacote?

    var body: some View {
        Group {
            if let licenca {
                NavigationStack {
                    TelaDetalheDaLicenca(licenca)
                }
            } else {
                EstadoCarregando()
            }
        }
        .task {
            if let carregadas = try? Licencas.carregar(), let primeira = carregadas.first {
                licenca = primeira
            } else {
                licenca = LicencaDePacote(
                    id: "exemplo",
                    nome: "Frila Framework",
                    versao: "1.0.0",
                    revisao: "abc1234",
                    url: URL(string: "https://github.com/FrilaApp")!,
                    tipo: "Apache-2.0",
                    texto: "Apache License Version 2.0, January 2004 http://www.apache.org/licenses/",
                    aviso: "Copyright 2026 Frila"
                )
            }
        }
    }
}
#endif

#if DEBUG
private struct AparelhoSemRede: MonitorDeConexao {
    func estados() -> AsyncStream<Bool> {
        AsyncStream { continuacao in continuacao.yield(false) }
    }
}

private struct ConexaoQueVoltaComOApp: MonitorDeConexao {
    func estados() -> AsyncStream<Bool> {
        AsyncStream { continuacao in
            continuacao.yield(true)
            let tarefa = Task {
                let voltas = NotificationCenter.default.notifications(named: UIApplication.willEnterForegroundNotification)
                for await _ in voltas.map({ _ in true }) {
                    continuacao.yield(false)
                    continuacao.yield(true)
                }
            }
            continuacao.onTermination = { _ in tarefa.cancel() }
        }
    }
}
#endif
