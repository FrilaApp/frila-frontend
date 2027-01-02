import Foundation
import FrilaDominio
import OSLog
import Supabase

public final class SupabaseApiCliente: ApiCliente, ObservadorDeSessao, @unchecked Sendable {
    let cliente: SupabaseClient
    let urlBase: URL
    let chavePublicavel: String
    let sessaoHTTP: URLSession
    /// O servidor termina a exclusão em até 12 s (10 s de prazo e 2 s para gravar).
    private let fimDaExclusaoNoServidor: Duration
    private let decodificador = ContratoAPI.decodificador()
    private let telemetria: any TelemetryReporter
    /// Só a rota e a quantidade de itens descartados vão ao log; nunca o conteúdo da resposta.
    private static let log = Logger(subsystem: "com.frila.org.app", category: "contrato")
    /// Entrada, demonstração, saída e encerramento por 401 passam por aqui, um de cada vez.
    let filaDeSessao = FilaDeSessao()
    public let travaDeExclusao = TravaDeExclusaoDeConta()
    private let armazenamentoDeDispositivo: any ArmazenamentoDeDeviceToken
    /// O que foi achado na última leitura da credencial, para distinguir "não há" de "não deu para ler".
    private let leituraDaCredencial: LeituraDaCredencial
    private let tentativasDeDenuncia: TentativasDeDenuncia
    /// A configuração lida por último, para quem só precisa dos recursos sem fazer outro pedido.
    private let travaDosRecursos = NSLock()
    private nonisolated(unsafe) var recursosLidos: RecursosDoApp?
    /// A chave documental só vive em memória enquanto o desafio OTP correspondente está aberto.
    private var documentoPorDesafio: [String: String] = [:]

    public convenience init(url: URL, chavePublicavel: String, telemetria: any TelemetryReporter = TelemetryNula()) {
        self.init(url: url, chavePublicavel: chavePublicavel, telemetria: telemetria, sessaoHTTP: Self.sessaoComPrazo())
    }

    /// A sessão HTTP e o armazenamento da sessão só mudam nos testes, que respondem às chamadas
    /// sem rede e guardam a sessão em memória, fora do Keychain.
    init(
        url: URL,
        chavePublicavel: String,
        telemetria: any TelemetryReporter,
        sessaoHTTP: URLSession,
        armazenamentoDaSessao: ArmazenamentoDeSessaoEmMemoria? = nil,
        armazenamentoDeDispositivo: (any ArmazenamentoDeDeviceToken)? = nil,
        tentativasDeDenuncia: (any ArmazenamentoDasTentativas)? = nil,
        fimDaExclusaoNoServidor: Duration = .seconds(12)
    ) {
        // A sessão de autenticação fica no Keychain só deste aparelho (`SessaoNoKeychainDoAparelho`):
        // o armazenamento padrão do supabase-swift a deixava ir no backup para outro iPhone.
        let guardaDaSessao: any AuthLocalStorage = if let armazenamentoDaSessao { armazenamentoDaSessao } else { SessaoNoKeychainDoAparelho() }
        let leituraDaCredencial = LeituraDaCredencial(guardaDaSessao)
        self.leituraDaCredencial = leituraDaCredencial
        let auth = SupabaseClientOptions.AuthOptions(
            storage: leituraDaCredencial, autoRefreshToken: true, emitLocalSessionAsInitialSession: true)
        let guardaDasTentativas: any ArmazenamentoDasTentativas = tentativasDeDenuncia
            ?? (armazenamentoDaSessao != nil ? TentativasEmMemoria() : TentativasNoKeychain())
        self.tentativasDeDenuncia = TentativasDeDenuncia(armazenamento: guardaDasTentativas)
        self.armazenamentoDeDispositivo = armazenamentoDeDispositivo
            ?? (armazenamentoDaSessao != nil ? ArmazenamentoDeDeviceTokenEmMemoria() : DispositivoNoKeychainDoAparelho())
        let options = SupabaseClientOptions(
            db: .init(decoder: ContratoAPI.decodificador()),
            auth: auth,
            global: .init(session: sessaoHTTP)
        )
        self.urlBase = url
        self.chavePublicavel = chavePublicavel
        self.sessaoHTTP = sessaoHTTP
        self.fimDaExclusaoNoServidor = fimDaExclusaoNoServidor
        cliente = SupabaseClient(supabaseURL: url, supabaseKey: chavePublicavel, options: options)
        self.telemetria = telemetria
    }

    /// A configuração de URLSession com prazos sensatos (15 s requisição, 60 s recurso, sem esperar conectividade).
    public static func configuracaoComPrazo() -> URLSessionConfiguration {
        let configuracao = URLSessionConfiguration.default
        configuracao.timeoutIntervalForRequest = 15
        configuracao.timeoutIntervalForResource = 60
        configuracao.waitsForConnectivity = false
        return configuracao
    }

    /// A sessão compartilhada espera 60 s por resposta; com 4G ruim a tela ficava esse tempo girando.
    /// Aqui cada pedido tem 15 s e o conjunto 60 s. Sem rede, a falha vem na hora (não espera conectar).
    public static func sessaoComPrazo() -> URLSession {
        #if DEBUG
        URLSession(configuration: configuracaoComPrazo(), delegate: RegistroDeRotasComErro(), delegateQueue: nil)
        #else
        URLSession(configuration: configuracaoComPrazo())
        #endif
    }

    // MARK: Entrada

    public func solicitarCodigo(email: String) async throws {
        do {
            // O modelo de e-mail do contrato leva só o código de seis dígitos ({{ .Token }}), sem link.
            try await cliente.auth.signInWithOTP(email: email)
        } catch {
            throw mapear(error)
        }
    }

    public func solicitarCodigoDeRecuperacao(email: String) async throws {
        do {
            try Task.checkCancellation()
            // Recuperação de senha nunca deve criar usuário novo no Auth.
            try await cliente.auth.signInWithOTP(email: email, shouldCreateUser: false)
        } catch is CancellationError {
            throw CancellationError()
        } catch let authError as AuthError {
            // A resposta é a mesma para qualquer e-mail: a recusa do serviço de contas não sobe. Sobem o limite geral de
            // pedidos e a barreira ou o servidor fora do ar. Nada deste pedido vai para a telemetria.
            if case let .api(_, _, dados, resposta) = authError {
                let codigo = Self.codigoDoServicoDeContas(dados, resposta)
                switch resposta.statusCode {
                case 429: if let codigo, codigo != "over_request_rate_limit" { return }
                case 400..<500: return
                default: if codigo != nil { return }
                }
            }
            throw mapear(authError)
        } catch {
            throw mapear(error)
        }
    }

    /// O código do erro que o próprio Auth escreveu. O SDK pede a versão nova da API: o Auth a repete no cabeçalho da
    /// resposta e põe o código em `code`. Sem o cabeçalho, só `error_code` é dele: um `code` ali é de outra camada.
    private static func codigoDoServicoDeContas(_ dados: Data, _ resposta: HTTPURLResponse) -> String? {
        let campo = resposta.value(forHTTPHeaderField: "X-Supabase-Api-Version") == nil ? "error_code" : "code"
        return (try? JSONSerialization.jsonObject(with: dados) as? [String: Any])?[campo] as? String
    }

    public func verificarCodigo(email: String, codigo: String) async throws {
        do {
            try await filaDeSessao.executar { [cliente] in
                _ = try await cliente.auth.verifyOTP(email: email, token: codigo, type: .email)
            }
        } catch {
            throw mapear(error)
        }
    }

    public func entrarComSenha(email: String, senha: String) async throws -> ResultadoEntradaComSenha {
        try await entrarComSenha(identificador: email, senha: senha)
    }

    public func entrarComSenha(identificador: String, senha: String) async throws -> ResultadoEntradaComSenha {
        do {
            return try await filaDeSessao.executar { [self] in
                try Task.checkCancellation()
                let ehEmail = identificador.contains("@")
                let deviceToken = ehEmail
                    ? armazenamentoDeDispositivo.obter(email: identificador)
                    : armazenamentoDeDispositivo.obter(documento: identificador)
                let resposta: ContratoAPI.AutenticarSenhaRespostaDTO = try await cliente.functions.invoke(
                    "autenticar-senha",
                    options: FunctionInvokeOptions(
                        body: ContratoAPI.AutenticarSenhaRequisicao(
                            email: ehEmail ? identificador : nil,
                            identificador: ehEmail ? nil : identificador,
                            senha: senha,
                            deviceToken: deviceToken
                        )
                    ),
                    decoder: decodificador
                )
                switch resposta.status {
                case "autenticado":
                    guard let sessao = resposta.sessao else {
                        throw ErroDaApi(codigo: .respostaInvalida)
                    }
                    _ = try await cliente.auth.setSession(accessToken: sessao.accessToken, refreshToken: sessao.refreshToken)
                    if !ehEmail, let usuarioID = cliente.auth.currentSession?.user.id {
                        armazenamentoDeDispositivo.associar(documento: identificador, usuarioID: usuarioID)
                    }
                    return .autenticado(precisaDefinirSenha: resposta.precisaDefinirSenha ?? false)
                case "desafio_otp":
                    if resposta.descartarDeviceToken == true {
                        if ehEmail {
                            armazenamentoDeDispositivo.remover(email: identificador)
                        } else {
                            armazenamentoDeDispositivo.remover(documento: identificador)
                        }
                    }
                    guard let desafioID = resposta.desafioID, !desafioID.isEmpty else {
                        throw ErroDaApi(codigo: .respostaInvalida)
                    }
                    documentoPorDesafio.removeAll()
                    if !ehEmail { documentoPorDesafio[desafioID] = identificador }
                    let expiraEm = resposta.expiraEm.flatMap(ContratoAPI.instante)
                    let reenviarEmSegundos = ConfiguracaoApp.normalizarCooldownOTP(resposta.reenviarEmSegundos)
                    return .desafioOTP(desafioID: desafioID, expiraEm: expiraEm, reenviarEmSegundos: reenviarEmSegundos)
                default:
                    throw ErroDaApi(codigo: .respostaInvalida)
                }
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw mapear(error)
        }
    }

    public func confirmarDispositivoOTP(
        origem: OrigemConfirmacaoDispositivoOTP,
        codigo: String,
        lembrarDispositivo: Bool
    ) async throws -> ResultadoConfirmacaoDispositivoOTP {
        do {
            return try await filaDeSessao.executar { [self] in
                try Task.checkCancellation()
                let requisicao: ContratoAPI.ConfirmarDispositivoOTPRequisicao
                let emailExplicito: String?
                let documentoDoDesafio: String?
                switch origem {
                case let .loginDispositivo(desafioID):
                    requisicao = .init(
                        tipo: "login_dispositivo",
                        desafioID: desafioID,
                        email: nil,
                        codigo: codigo,
                        lembrarDispositivo: lembrarDispositivo
                    )
                    emailExplicito = nil
                    documentoDoDesafio = documentoPorDesafio[desafioID]
                case let .cadastro(email):
                    requisicao = .init(
                        tipo: "cadastro",
                        desafioID: nil,
                        email: email,
                        codigo: codigo,
                        lembrarDispositivo: lembrarDispositivo
                    )
                    emailExplicito = email
                    documentoDoDesafio = nil
                case let .recuperacao(email):
                    requisicao = .init(
                        tipo: "recuperacao",
                        desafioID: nil,
                        email: email,
                        codigo: codigo,
                        lembrarDispositivo: lembrarDispositivo
                    )
                    emailExplicito = email
                    documentoDoDesafio = nil
                }
                let resposta: ContratoAPI.ConfirmarDispositivoOTPRespostaDTO = try await cliente.functions.invoke(
                    "confirmar-dispositivo-otp",
                    options: FunctionInvokeOptions(body: requisicao),
                    decoder: decodificador
                )
                _ = try await cliente.auth.setSession(
                    accessToken: resposta.sessao.accessToken,
                    refreshToken: resposta.sessao.refreshToken
                )
                if case let .loginDispositivo(desafioID) = origem { documentoPorDesafio.removeValue(forKey: desafioID) }
                var dispositivoLembrado = false
                if lembrarDispositivo, let deviceToken = resposta.deviceToken, !deviceToken.isEmpty {
                    let emailDaConta = emailExplicito ?? cliente.auth.currentSession?.user.email
                    if let documentoDoDesafio {
                        do {
                            try armazenamentoDeDispositivo.salvar(token: deviceToken, documento: documentoDoDesafio)
                            if let usuarioID = cliente.auth.currentSession?.user.id {
                                armazenamentoDeDispositivo.associar(documento: documentoDoDesafio, usuarioID: usuarioID)
                            }
                            dispositivoLembrado = true
                        } catch { dispositivoLembrado = false }
                    }
                    if let emailDaConta, !emailDaConta.isEmpty {
                        try? armazenamentoDeDispositivo.salvar(token: deviceToken, email: emailDaConta)
                        dispositivoLembrado = true
                    }
                }
                return ResultadoConfirmacaoDispositivoOTP(
                    precisaDefinirSenha: resposta.precisaDefinirSenha ?? false,
                    dispositivoLembrado: dispositivoLembrado
                )
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw mapear(error)
        }
    }

    public func reenviarDispositivoOTP(desafioID: String) async throws -> ResultadoReenvioDispositivoOTP {
        do {
            return try await filaDeSessao.executar { [self] in
            try Task.checkCancellation()
            let resposta: ContratoAPI.ReenviarDispositivoOTPRespostaDTO = try await cliente.functions.invoke(
                "reenviar-dispositivo-otp",
                options: FunctionInvokeOptions(body: ContratoAPI.ReenviarDispositivoOTPRequisicao(desafioID: desafioID)),
                decoder: decodificador
            )
            if let documento = documentoPorDesafio.removeValue(forKey: desafioID) {
                documentoPorDesafio[resposta.desafioID] = documento
            }
            return ResultadoReenvioDispositivoOTP(
                desafioID: resposta.desafioID,
                expiraEm: resposta.expiraEm.flatMap(ContratoAPI.instante),
                reenviarEmSegundos: ConfiguracaoApp.normalizarCooldownOTP(resposta.reenviarEmSegundos)
            )
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw mapear(error)
        }
    }

    public func definirSenha(_ novaSenha: String, manterDispositivoAtual: Bool) async throws {
        do {
            try await filaDeSessao.executar { [self] in
                try Task.checkCancellation()
                let sessaoAtual = cliente.auth.currentSession
                let sessaoUsada = sessaoAtual?.accessToken
                let emailAtual = sessaoAtual?.user.email
                let deviceTokenAtual: String? = if manterDispositivoAtual, let emailAtual {
                    armazenamentoDeDispositivo.obter(email: emailAtual)
                } else {
                    nil
                }
                do {
                    let resposta: ContratoAPI.DefinirSenhaRespostaDTO = try await cliente.functions.invoke(
                        "definir-senha",
                        options: FunctionInvokeOptions(
                            body: ContratoAPI.DefinirSenhaRequisicao(
                                novaSenha: novaSenha,
                                manterDispositivoAtual: manterDispositivoAtual,
                                deviceTokenAtual: deviceTokenAtual,
                                refreshToken: sessaoAtual?.refreshToken
                            )
                        ),
                        decoder: decodificador
                    )
                    if let novaSessao = resposta.sessao {
                        _ = try await cliente.auth.setSession(
                            accessToken: novaSessao.accessToken,
                            refreshToken: novaSessao.refreshToken
                        )
                    }
                    if !manterDispositivoAtual {
                        if let emailAtual {
                            armazenamentoDeDispositivo.remover(email: emailAtual)
                        } else {
                            armazenamentoDeDispositivo.removerTodos()
                        }
                    }
                } catch {
                    let tipado = mapear(error)
                    let preservaSessao = tipado.codigoOriginal == "reauthentication_needed"
                        || tipado.codigoOriginal == "reautenticacao_necessaria"
                        || tipado.codigoOriginal == "dispositivo_nao_verificado"
                    if !preservaSessao, Self.comprovaSessaoInvalida(error) || Self.comprovaSessaoInvalidaNoAuth(error) {
                        _ = await encerrarDentroDaFila(sessaoUsada: sessaoUsada)
                    }
                    throw error
                }
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw mapear(error)
        }
    }

    public func revogarDispositivos() async throws -> Int {
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        let emailAtual = cliente.auth.currentSession?.user.email
        let usuarioID = cliente.auth.currentSession?.user.id
        do {
            let resposta: ContratoAPI.RevogarDispositivosRespostaDTO = try await cliente.functions.invoke(
                "revogar-dispositivos",
                options: FunctionInvokeOptions(body: ContratoAPI.RevogarDispositivosRequisicao()),
                decoder: decodificador
            )
            if let emailAtual {
                armazenamentoDeDispositivo.remover(email: emailAtual)
            } else {
                armazenamentoDeDispositivo.removerTodos()
            }
            if let usuarioID { armazenamentoDeDispositivo.removerDocumento(usuarioID: usuarioID) }
            return resposta.dispositivosRevogados
        } catch {
            let tipado = mapear(error)
            if tipado.codigoOriginal != "dispositivo_nao_verificado", Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            throw tipado
        }
    }

    public func estadoAutenticacao() async throws -> EstadoAutenticacao {
        let dto: ContratoAPI.EstadoAutenticacaoDTO = try await rpc("estado_autenticacao")
        return dto.dominio()
    }

    public func possuiSessao() async -> Bool {
        // Lê a sessão guardada no Keychain e a renova se o token de acesso venceu.
        (try? await cliente.auth.session) != nil
    }

    public func entrarDemonstracao(email: String, codigo: String) async throws {
        do {
            try await filaDeSessao.executar { [self] in
                let sessaoUsada = cliente.auth.currentSession?.accessToken
                do {
                    let sessao: ContratoAPI.SessaoDTO = try await cliente.functions.invoke(
                        "entrar-demonstracao",
                        options: FunctionInvokeOptions(body: ContratoAPI.EntrarDemonstracao(email: email, codigo: codigo)),
                        decoder: decodificador
                    )
                    _ = try await cliente.auth.setSession(accessToken: sessao.accessToken, refreshToken: sessao.refreshToken)
                } catch {
                    // Já está dentro da fila: encerra aqui mesmo, sem entrar nela de novo.
                    if Self.comprovaSessaoInvalida(error) {
                        _ = await encerrarDentroDaFila(sessaoUsada: sessaoUsada)
                    }
                    throw error
                }
            }
        } catch {
            throw mapear(error)
        }
    }

    // MARK: Conta e perfil

    public func informarDocumento(_ documento: String) async throws -> Conta {
        let dto: ContratoAPI.UsuarioDTO = try await rpc("informar_documento", params: ContratoAPI.InformarDocumento(documento: documento))
        return try dto.dominio()
    }

    public func minhaConta() async throws -> Conta {
        let usuario: ContratoAPI.UsuarioDTO = try await rpc("minha_conta")
        return try converter { try usuario.dominio() }
    }

    public func criarConta(_ cadastro: CadastroConta) async throws -> Conta {
        let usuario: ContratoAPI.UsuarioDTO = try await rpc("criar_conta", params: ContratoAPI.CriarConta(cadastro))
        return try converter { try usuario.dominio() }
    }

    public func criarPerfilProfissional(_ dados: DadosPerfilProfissional) async throws -> PerfilProfissional {
        let perfil: ContratoAPI.PerfilProfissionalDTO = try await rpc(
            "criar_perfil_profissional",
            params: ContratoAPI.DadosPerfilProfissionalDTO(dados)
        )
        return try converter { try perfil.dominio() }
    }

    public func meuPerfilProfissional() async throws -> PerfilProfissional {
        let perfil: ContratoAPI.PerfilProfissionalDTO = try await rpc("meu_perfil_profissional")
        return try converter { try perfil.dominio() }
    }

    public func meusServicos() async throws -> [ServicoNoPerfil] {
        try await servicosComVersao().servicos
    }

    public func servicosComVersao() async throws -> ServicosComVersao {
        let perfil: ContratoAPI.ServicosDoPerfil = try await rpc("meu_perfil_detalhado")
        return perfil.dominio()
    }

    public func definirServicos(_ servicos: [ServicoOferecido]) async throws -> [ServicoNoPerfil] {
        try await definirServicos(servicos, versaoVista: nil).servicos
    }

    public func definirServicos(_ servicos: [ServicoOferecido], versaoVista: String?) async throws -> ServicosComVersao {
        let perfil: ContratoAPI.ServicosDoPerfil = try await rpc(
            "definir_servicos",
            params: ContratoAPI.DefinirServicosDTO(servicos: servicos.map(ContratoAPI.ServicoOferecidoDTO.init), versaoVista: versaoVista)
        )
        return perfil.dominio()
    }

    public func especialidades(funcaoID: UUID) async throws -> [Especialidade] {
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            let itens: [ContratoAPI.EspecialidadeDTO] = try await cliente.from("especialidade")
                .select("id,funcao_id,nome,ativo").eq("funcao_id", value: funcaoID)
                .eq("ativo", value: true).order("nome").execute().value
            return itens.map { $0.dominio() }
        } catch {
            if Self.comprovaSessaoInvalida(error) { _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada) }
            throw mapear(error)
        }
    }

    public func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional {
        let perfil: ContratoAPI.PerfilProfissionalDTO = try await rpc(
            "atualizar_perfil_profissional",
            params: ContratoAPI.AlteracaoPerfilProfissionalDTO(alteracao)
        )
        return try converter { try perfil.dominio() }
    }

    public func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        let perfil: ContratoAPI.PerfilProfissionalDetalhadoDTO = try await rpc("meu_perfil_detalhado")
        return try converter { try perfil.dominio() }
    }

    public func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado {
        let perfil: ContratoAPI.PerfilProfissionalDetalhadoDTO = try await rpc(
            "atualizar_apresentacao_profissional",
            params: ContratoAPI.ApresentacaoDoProfissionalDTO(apresentacao)
        )
        return try converter { try perfil.dominio() }
    }

    public func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado {
        let perfil: ContratoAPI.PerfilProfissionalDetalhadoDTO = try await rpc(
            "definir_regioes_atendidas",
            params: ContratoAPI.RegioesAtendidasDTO(regioes: regioes.regioes, atendeTodoDF: regioes.atendeTodoDF, versaoVista: regioes.versaoVista)
        )
        return try converter { try perfil.dominio() }
    }

    // MARK: Por que recebo vagas (RF27)

    public func criteriosDeNotificacao() async throws -> CriteriosDeNotificacao {
        let resposta: ContratoAPI.CriteriosDeNotificacaoDTO = try await rpc("criterios_de_notificacao")
        return try converter { try resposta.dominio() }
    }

    public func pedirRevisaoDespacho(relato: String) async throws -> Protocolo {
        let resposta: ContratoAPI.ProtocoloDTO = try await rpc(
            "pedir_revisao_despacho",
            params: ContratoAPI.PedirRevisaoDespacho(relato: relato)
        )
        return try converter { try resposta.dominio() }
    }

    // MARK: Estabelecimento

    public func cadastrarEstabelecimento(_ cadastro: CadastroEstabelecimento) async throws -> Estabelecimento {
        let resposta: ContratoAPI.EstabelecimentoDTO = try await rpc(
            "cadastrar_estabelecimento",
            params: ContratoAPI.CadastroEstabelecimentoDTO(cadastro)
        )
        return try converter { try resposta.dominio() }
    }

    public func meusEstabelecimentos() async throws -> [EstabelecimentoDaConta] {
        try await meusEstabelecimentosConferidos().itens
    }

    public func meusEstabelecimentosConferidos() async throws -> ListaConferida<EstabelecimentoDaConta> {
        try await lista("meus_estabelecimentos") { (item: ContratoAPI.EstabelecimentoDaContaDTO) in item.dominio() }
    }

    public func meuEstabelecimento(id: UUID) async throws -> Estabelecimento {
        let resposta: ContratoAPI.MeuEstabelecimentoDTO = try await rpc(
            "meu_estabelecimento",
            params: ContratoAPI.EstabelecimentoParametros(estabelecimentoID: id)
        )
        return try converter { try resposta.dominio() }
    }

    // MARK: Equipe da casa (RF21, US24)

    /// 0.2.103. Leitura (o contrato a descreve em GET; vai por POST como as outras): só o administrador.
    public func membrosDaCasa(estabelecimentoID: UUID) async throws -> [MembroDaCasa] {
        try await lista(
            "membros_do_estabelecimento", params: ContratoAPI.EstabelecimentoParametros(estabelecimentoID: estabelecimentoID)
        ) { (item: ContratoAPI.MembroDoEstabelecimentoDTO) in item.dominio() }
    }

    /// 0.2.73. Não é retentada pela camada de rede: cada convite gerado é um token novo.
    public func convidarMembro(estabelecimentoID: UUID, email: String, papel: PapelMembro) async throws -> ConviteDeMembro {
        let resposta: ContratoAPI.ConviteMembroDTO = try await rpc(
            "convidar_membro",
            params: ContratoAPI.ConvidarMembroParametros(estabelecimentoID: estabelecimentoID, email: email, papel: papel)
        )
        return resposta.dominio()
    }

    /// 0.2.73. O token é de uso único e não vai para log nem para a telemetria (`rpc` só registra o nome e o código).
    public func aceitarConviteDeMembro(token: String) async throws -> MembroAdicionado {
        let resposta: ContratoAPI.MembroAdicionadoDTO = try await rpc(
            "aceitar_convite_membro", params: ContratoAPI.AceitarConviteParametros(token: token)
        )
        return resposta.dominio()
    }

    /// 0.2.158. Leitura (GET no contrato; vai por POST como as outras): só o administrador.
    public func convitesDaCasa(estabelecimentoID: UUID) async throws -> [ConvitePendente] {
        try await lista(
            "convites_do_estabelecimento", params: ContratoAPI.EstabelecimentoParametros(estabelecimentoID: estabelecimentoID)
        ) { (item: ContratoAPI.ConvitePendenteDTO) in item.dominio() }
    }

    /// 0.2.158. Não é retentada: repetir o cancelamento responde `404`, e quem decide é a lista relida.
    public func cancelarConviteDeMembro(conviteID: UUID) async throws {
        let _: ContratoAPI.ConviteCanceladoDTO = try await rpc(
            "cancelar_convite_membro", params: ContratoAPI.CancelarConviteParametros(conviteID: conviteID)
        )
    }

    public func removerMembro(estabelecimentoID: UUID, membroID: UUID) async throws {
        let _: ContratoAPI.ConfirmacaoDeMembroDTO = try await rpc(
            "remover_membro", params: ContratoAPI.RemoverMembroParametros(estabelecimentoID: estabelecimentoID, membroID: membroID)
        )
    }

    public func transferirAdministracao(estabelecimentoID: UUID, novoAdministradorID: UUID) async throws {
        let _: ContratoAPI.ConfirmacaoDeMembroDTO = try await rpc(
            "transferir_administracao",
            params: ContratoAPI.TransferirAdministracaoParametros(estabelecimentoID: estabelecimentoID, novoAdminID: novoAdministradorID)
        )
    }

    public func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel {
        let params = ContratoAPI.PainelParametros(
            estabelecimentoID: id,
            de: ContratoAPI.texto(periodo.inicio),
            ate: ContratoAPI.texto(periodo.fim)
        )
        let resposta: ContratoAPI.PainelDTO = try await rpc("painel_estabelecimento", params: params)
        Self.registrarDescartados(resposta.descartados, rpc: "painel_estabelecimento")
        return try converter { try resposta.dominio() }
    }

    // MARK: Equipe de confiança (RF18, UC11)

    public func equipeDeConfianca(estabelecimentoID: UUID) async throws -> [PerfilPublico] {
        try await lista(
            "equipe_de_confianca", params: ContratoAPI.EstabelecimentoParametros(estabelecimentoID: estabelecimentoID)
        ) { (item: ContratoAPI.PerfilPublicoDTO) in item.dominio() }
    }

    public func incluirNaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe {
        let resposta: ContratoAPI.MembroDaEquipeDTO = try await rpc("incluir_na_equipe", params: ContratoAPI.MembroDaEquipeDTO(membro))
        return resposta.dominio()
    }

    public func removerDaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe {
        let resposta: ContratoAPI.MembroDaEquipeDTO = try await rpc("remover_da_equipe", params: ContratoAPI.MembroDaEquipeDTO(membro))
        return resposta.dominio()
    }

    public func sairDaEquipe(estabelecimentoID: UUID) async throws {
        // O sucesso é `{}`: não há o que ler.
        let _: RespostaSemCampos = try await rpc(
            "sair_da_equipe", params: ContratoAPI.EstabelecimentoParametros(estabelecimentoID: estabelecimentoID)
        )
    }

    // MARK: Catálogo e vagas

    public func valoresParaComparar() async throws -> [ValorParaComparar] {
        try await lista("valores_para_comparar") { (linha: ContratoAPI.ValorParaCompararDTO) in try linha.dominio() }
    }

    public func funcoes() async throws -> [Funcao] {
        // Leitura de tabela, fora do `rpc()`: o 401 precisa encerrar a sessão do mesmo jeito.
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            return try await executarComRetentativaSeTransiente(podeRetentar: true) { [cliente] in
                let resposta: [ContratoAPI.FuncaoDTO] = try await cliente
                    .from("funcao")
                    .select("id,nome,categoria,formato_padrao,grupo_busca,dica_perfil,exemplo_perfil")
                    .eq("ativo", value: true)
                    .execute()
                    .value
                return resposta.map { $0.dominio() }
            }
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            throw mapear(error)
        }
    }

    public func resolverServico(termo: String) async throws -> [Funcao] {
        let termoLimpo = termo.trimmingCharacters(in: .whitespacesAndNewlines)
        guard termoLimpo.count >= 2 else { return [] }
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            return try await executarComRetentativaSeTransiente(podeRetentar: true) { [cliente] in
                let resposta: [ContratoAPI.FuncaoDTO] = try await cliente
                    .rpc("resolver_servico", params: ["termo": termoLimpo])
                    .execute()
                    .value
                return resposta.map { $0.dominio() }
            }
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            throw mapear(error)
        }
    }

    public func regioesAdministrativas() async throws -> [RegiaoAdministrativa] {
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            return try await executarComRetentativaSeTransiente(podeRetentar: true) { [cliente] in
                let resposta: [ContratoAPI.RegiaoAdministrativaDTO] = try await cliente
                    .from("regiao_administrativa")
                    .select("id,numero,nome,ativo")
                    .eq("ativo", value: true)
                    .order("id", ascending: true)
                    .execute()
                    .value
                return resposta.map { $0.dominio() }
            }
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            throw mapear(error)
        }
    }

    public func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
        try await rpc("chamar_profissional", params: ContratoAPI.ChamarProfissional(pedido: pedido))
    }

    public func responderChamada(id: UUID, resposta: RespostaChamada, motivoRecusa: MotivoRecusaChamada?) async throws -> ResultadoChamada {
        let dto: ContratoAPI.ResultadoChamadaDTO = try await rpc(
            "responder_chamada",
            params: ContratoAPI.ResponderChamada(chamadaID: id, resposta: resposta, motivoRecusa: motivoRecusa)
        )
        return try dto.dominio()
    }

    public func cancelarChamada(id: UUID) async throws -> Chamada {
        try await rpc("cancelar_chamada", params: ContratoAPI.CancelarChamada(chamadaID: id))
    }

    public func minhasChamadas(estado: EstadoChamada? = nil, cursor: String? = nil, limite: Int? = nil) async throws -> [ChamadaResumo] {
        try await paginaDeMinhasChamadas(estado: estado, cursor: cursor, limite: limite).itens
    }

    public func paginaDeMinhasChamadas(estado: EstadoChamada? = nil, cursor: String? = nil, limite: Int? = nil) async throws -> PaginaChamadas {
        struct Params: Encodable {
            let estado: EstadoChamada?
            let cursor: String?
            let limite: Int?
        }
        let pagina: ContratoAPI.PaginaChamadasDTO = try await rpc(
            "minhas_chamadas",
            params: Params(estado: estado, cursor: cursor, limite: limite)
        )
        return PaginaChamadas(itens: try pagina.itens.map { try $0.dominio() }, proximoCursor: pagina.proximoCursor)
    }

    public func detalheChamada(id: UUID) async throws -> ChamadaDetalhe {
        struct Params: Encodable {
            let chamadaID: UUID
            enum CodingKeys: String, CodingKey { case chamadaID = "chamada_id" }
        }
        let dto: ContratoAPI.ChamadaDetalheDTO = try await rpc("detalhe_chamada", params: Params(chamadaID: id))
        return try dto.dominio()
    }

    public func publicarAPartirDaChamada(vagaID: UUID, chave: UUID, modo: ModoPreenchimento? = nil) async throws -> VagaPublicada {
        let resposta: ContratoAPI.VagaPublicadaDTO = try await rpc(
            "publicar_a_partir_da_chamada",
            params: ContratoAPI.PublicarAPartirDaChamada(vagaID: vagaID, chave: chave, modo: modo)
        )
        return try resposta.dominio()
    }

    public func definirPreferenciaChamadas(_ preferencias: AlteracaoPreferenciaChamadas) async throws -> PreferenciaChamadas {
        let formatador = DateFormatter()
        formatador.dateFormat = "yyyy-MM-dd"
        formatador.timeZone = TimeZone(identifier: "America/Sao_Paulo")
        let dataTexto = preferencias.pausadoAte.map { formatador.string(from: $0) }

        let dto: ContratoAPI.PreferenciaChamadasDTO = try await rpc(
            "definir_preferencia_chamadas",
            params: ContratoAPI.DefinirPreferenciaChamadas(
                aceitaDeQuemJaTrabalhou: preferencias.aceitaDeQuemJaTrabalhou,
                pausadoAte: dataTexto,
                removerPausa: preferencias.removerPausa,
                antecedenciaMinimaH: preferencias.antecedenciaMinimaH,
                aceitaDe: preferencias.aceitaDe?.rawValue,
                aceitaChamadas: preferencias.aceitaChamadas,
                versaoTextoBusca: preferencias.versaoTextoBusca
            )
        )
        return try dto.dominio()
    }

    /// 0.2.88. `POST` mesmo sendo leitura: a busca grava o contador do limite. Não entra nas RPCs
    /// de leitura retentadas, para uma retentativa não gastar duas buscas do limite de 60 por hora.
    public func buscarProfissionais(_ filtro: FiltroBuscaProfissionais, cursor: String? = nil, limite: Int? = nil) async throws -> PaginaBuscaProfissionais {
        let dto: ContratoAPI.RespostaBuscarProfissionais = try await rpc(
            "buscar_profissionais",
            params: ContratoAPI.BuscarProfissionais(filtro: filtro, cursor: cursor, limite: limite)
        )
        let (pagina, descartados) = dto.dominio()
        Self.registrarDescartados(descartados, rpc: "buscar_profissionais")
        return pagina
    }

    /// 0.2.90. Não é retentada: o servidor já devolve o aceite que existe para a mesma versão, mas não há por que
    /// repetir o envio de uma ação do usuário sem saber se a primeira chegou.
    public func aceitarTermos(versao: String) async throws -> AceiteDeTermos {
        let dto: ContratoAPI.AceiteDeTermosDTO = try await rpc("aceitar_termos", params: ContratoAPI.AceitarTermos(termosVersao: versao))
        return dto.dominio()
    }

    public func publicarVaga(_ publicacao: PublicacaoVaga) async throws -> VagaPublicada {
        let resposta: ContratoAPI.VagaPublicadaDTO = try await rpc("publicar_vaga", params: ContratoAPI.NovaVaga(publicacao))
        return resposta.dominio()
    }

    /// 0.2.96. Não é retentada pela camada de rede: o reenvio é do chamador, com a mesma `chave` da escala, que o
    /// servidor devolve sem publicar de novo.
    public func publicarEscala(_ escala: PublicacaoEscala) async throws -> EscalaPublicada {
        let resposta: ContratoAPI.EscalaPublicadaDTO = try await rpc("publicar_escala", params: ContratoAPI.NovaEscala(escala))
        return resposta.dominio()
    }

    public func republicarVaga(id: UUID, periodo: Periodo, chave: UUID) async throws -> VagaPublicada {
        let params = ContratoAPI.RepublicarVaga(
            vagaID: id,
            inicioEm: ContratoAPI.texto(periodo.inicio),
            fimEm: ContratoAPI.texto(periodo.fim),
            chave: chave
        )
        let resposta: ContratoAPI.VagaPublicadaDTO = try await rpc("republicar_vaga", params: params)
        return resposta.dominio()
    }

    public func republicarPosicoesRestantes(vagaID: UUID, chave: UUID) async throws -> VagaPublicada {
        let params = ContratoAPI.RepublicarPosicoesRestantes(vagaID: vagaID, chave: chave)
        let resposta: ContratoAPI.VagaPublicadaDTO = try await rpc("republicar_posicoes_restantes", params: params)
        return resposta.dominio()
    }

    public func vagasAbertas(_ filtro: FiltroVagas) async throws -> [VagaNaLista] {
        try await lista("vagas_abertas", params: ContratoAPI.FiltroVagasDTO(filtro)) { (item: ContratoAPI.VagaNaListaDTO) in try item.dominio() }
    }

    public func detalheDaVaga(id: UUID) async throws -> Vaga {
        let resposta: ContratoAPI.VagaDTO = try await rpc("detalhe_vaga", params: ContratoAPI.ID("vaga_id", id))
        return try converter { try resposta.dominio() }
    }

    public func candidatar(vagaID: UUID) async throws -> ResultadoCandidatura {
        let resposta: ContratoAPI.CandidaturaDTO = try await rpc("candidatar", params: ContratoAPI.ID("vaga_id", vagaID))
        return resposta.dominio()
    }

    public func perfilPublico(id: UUID) async throws -> PerfilPublico {
        let resposta: ContratoAPI.PerfilPublicoDTO = try await rpc("perfil_publico", params: ContratoAPI.ID("id", id))
        return resposta.dominio()
    }

    // MARK: Modo seleção (contrato 0.2.24)

    public func candidatosDaVaga(id: UUID) async throws -> [Candidato] {
        try await lista("candidatos_da_vaga", params: ContratoAPI.ID("vaga_id", id)) { (item: ContratoAPI.CandidatoDTO) in item.dominio() }
    }

    public func escolherCandidato(candidaturaID: UUID) async throws -> ResultadoConfirmacao {
        let resposta: ContratoAPI.ResultadoConfirmacaoDTO = try await rpc(
            "escolher_candidato",
            params: ContratoAPI.ID("candidatura_id", candidaturaID)
        )
        return resposta.dominio()
    }

    public func retirarCandidatura(id: UUID) async throws -> Candidatura {
        let resposta: ContratoAPI.MinhaCandidaturaDTO = try await rpc("retirar_candidatura", params: ContratoAPI.ID("candidatura_id", id))
        return try converter { try resposta.dominio() }
    }

    public func minhasCandidaturas(estado: EstadoCandidatura?) async throws -> [Candidatura] {
        try await lista("minhas_candidaturas", params: ContratoAPI.MinhasCandidaturasParametros(estado: estado)) {
            (item: ContratoAPI.MinhaCandidaturaDTO) in try item.dominio()
        }
    }

    // MARK: Turno

    public func meusTurnos() async throws -> [Turno] {
        try await meusTurnosConferidos().itens
    }

    public func meusTurnosConferidos() async throws -> ListaConferida<Turno> {
        try await lista("meus_turnos") { (item: ContratoAPI.TurnoDTO) in try item.dominio() }
    }

    public func turnosDaCasa(estabelecimentoID: UUID) async throws -> [Turno] {
        try await turnosDaCasaConferidos(estabelecimentoID: estabelecimentoID).itens
    }

    public func turnosDaCasaConferidos(estabelecimentoID: UUID) async throws -> ListaConferida<Turno> {
        try await lista("meus_turnos", params: ContratoAPI.ID("estabelecimento_id", estabelecimentoID)) {
            (item: ContratoAPI.TurnoDTO) in try item.dominio()
        }
    }

    public func avisarACaminho(turnoID: UUID) async throws -> ResultadoACaminho {
        let resposta: ContratoAPI.ResultadoACaminhoDTO = try await rpc("avisar_a_caminho", params: ContratoAPI.ID("turno_id", turnoID))
        return resposta.dominio()
    }

    public func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try await fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm, sinais: nil)
    }

    public func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date, sinais: SinaisDoCheckin?) async throws -> ResultadoRegistro {
        let params = ContratoAPI.RegistroDeCheckin(
            presenca: ContratoAPI.RegistroDePresenca(
                turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: ContratoAPI.texto(registradoEm)
            ),
            sinais: sinais.map(ContratoAPI.SinaisDoCheckinDTO.init)
        )
        let resposta: ContratoAPI.ResultadoRegistroDTO = try await rpc("fazer_checkin", params: params)
        return resposta.dominio()
    }

    public func fazerCheckout(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try await registrarPresenca("fazer_checkout", turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }

    public func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao {
        let valor: ContratoAPI.AvaliacaoDTO = try await rpc("avaliar", params: ContratoAPI.Avaliar(turnoID: turnoID, resposta: resposta))
        return valor.dominio()
    }

    // MARK: Turno do contratante

    public func confirmarCheckinManual(turnoID: UUID) async throws -> ResultadoRegistro {
        let resposta: ContratoAPI.ResultadoRegistroDTO = try await rpc("confirmar_checkin_manual", params: ContratoAPI.ID("turno_id", turnoID))
        return resposta.dominio()
    }

    public func gerarCodigoCheckin(turnoID: UUID) async throws -> CodigoDeCheckin {
        let resposta: ContratoAPI.CodigoDeCheckinDTO = try await rpc("gerar_codigo_checkin", params: ContratoAPI.ID("turno_id", turnoID))
        return resposta.dominio(turnoIDFallback: turnoID)
    }

    /// Fora de `rpcsDeLeitura` de propósito: a tentativa errada fica gravada no servidor, e repetir sozinho
    /// contaria outra e anteciparia o bloqueio (0.2.69).
    public func validarCodigoCheckin(turnoID: UUID, codigo: String, distanciaMetros: Int?) async throws -> ResultadoRegistro {
        let params = ContratoAPI.ValidarCodigoDeCheckin(turnoID: turnoID, codigo: codigo, distanciaMetros: distanciaMetros)
        let resposta: ContratoAPI.ResultadoRegistroDTO = try await rpc("validar_codigo_checkin", params: params)
        return resposta.dominio()
    }

    public func reabrirPorAtraso(posicaoID: UUID) async throws -> ResultadoCancelamento {
        let resposta: ContratoAPI.ResultadoCancelamentoDTO = try await rpc("reabrir_por_atraso", params: ContratoAPI.ID("posicao_id", posicaoID))
        return resposta.dominio()
    }

    // MARK: Cancelamento

    public func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento {
        let resposta: ContratoAPI.ResultadoCancelamentoDTO = try await rpc(
            "cancelar_posicao",
            params: ContratoAPI.CancelarPosicao(posicaoID: id, motivo: motivo)
        )
        return resposta.dominio()
    }

    public func cancelarVaga(id: UUID, motivo: String) async throws -> VagaCancelada {
        let resposta: ContratoAPI.VagaCanceladaDTO = try await rpc("cancelar_vaga", params: ContratoAPI.CancelarVaga(vagaID: id, motivo: motivo))
        return resposta.dominio()
    }

    // MARK: Confiança e direitos

    public func abrirSuporte(turnoID: UUID, categoria: CategoriaSuporte, chave: UUID) async throws -> Protocolo {
        let params = ContratoAPI.AbrirSuporte(turnoID: turnoID, categoria: categoria, chave: chave)
        let resposta: ContratoAPI.ProtocoloDTO = try await rpc("abrir_suporte", params: params)
        return try converter { try resposta.dominio() }
    }

    public func denunciar(_ denuncia: Denuncia) async throws -> Protocolo {
        let conta = cliente.auth.currentSession?.user.id
        let chave = conta.map { tentativasDeDenuncia.reservar(denuncia, conta: $0) } ?? denuncia.chave
        do {
            let resposta: ContratoAPI.ProtocoloDTO = try await rpc("denunciar", params: ContratoAPI.Denunciar(denuncia.comChave(chave)))
            let protocolo = try converter { try resposta.dominio() }
            if let conta { tentativasDeDenuncia.esquecer(chave, conta: conta) }
            return protocolo
        } catch let erro as ErroDaApi where erro.codigo == .campoInvalido || erro.codigo == .campoObrigatorio {
            // Recusa do servidor: nada foi gravado com esta chave.
            if let conta { tentativasDeDenuncia.esquecer(chave, conta: conta) }
            throw erro
        }
    }

    public func bloquear(_ alvo: Alvo) async throws -> Bloqueio {
        try await bloquear(alvo, regraDoBloqueio: nil)
    }

    public func bloquear(_ alvo: Alvo, regraDoBloqueio: String?) async throws -> Bloqueio {
        do {
            let resposta: ContratoAPI.BloqueioDTO = try await rpc(
                "bloquear", params: ContratoAPI.Bloquear(alvo, regraDoBloqueio: regraDoBloqueio))
            return resposta.dominio()
        } catch let erro as ErroDaApi where regraDoBloqueio != nil && erro.codigoOriginal == "PGRST202" {
            // Servidor sem o parâmetro: o bloqueio vai sem ele, uma vez.
            return try await bloquear(alvo, regraDoBloqueio: nil)
        }
    }

    public func bloqueios() async throws -> [ItemBloqueio] {
        let resposta: [ContratoAPI.ItemBloqueioDTO] = try await rpc("listar_bloqueios")
        return resposta.map { $0.dominio() }
    }

    public func desbloquear(_ alvo: Alvo) async throws -> Bloqueio {
        let resposta: ContratoAPI.BloqueioDTO = try await rpc("desbloquear", params: ContratoAPI.Desbloquear(alvo))
        return resposta.dominio()
    }

    public func situacaoDaConta() async throws -> SituacaoDaConta {
        let resposta: ContratoAPI.SituacaoDaContaDTO = try await rpc("situacao_da_conta")
        return try converter { try resposta.dominio() }
    }

    public func contestarSuspensao(relato: String) async throws -> Protocolo {
        let resposta: ContratoAPI.ProtocoloDTO = try await rpc("contestar_suspensao", params: ContratoAPI.ContestarSuspensao(relato: relato))
        return try converter { try resposta.dominio() }
    }

    public func exportarMeusDados() async throws -> Data {
        let relogio = ContinuousClock()
        let inicio = relogio.now
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            let dados: Data = try await cliente.functions.invoke("exportar-meus-dados") { data, _ in data }
            return dados
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            let tipado = mapear(error)
            await telemetria.registrarErroDaApi(codigo: tipado.codigoOriginal, rpc: "exportar-meus-dados", duracao: inicio.duration(to: relogio.now))
            throw tipado
        }
    }

    public func exportarTurnos(_ pedido: PedidoExportacaoTurnos) async throws -> ResultadoExportacaoTurnos {
        let relogio = ContinuousClock()
        let inicio = relogio.now
        let sessaoUsada = cliente.auth.currentSession?.accessToken
        do {
            return try await cliente.functions.invoke(
                "exportar-turnos",
                options: FunctionInvokeOptions(body: ContratoAPI.ExportarTurnos(pedido))
            ) { dados, resposta in
                try Self.arquivoExportado(dados: dados, resposta: resposta, formato: pedido.formato)
            }
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            let tipado = mapear(error)
            await telemetria.registrarErroDaApi(codigo: tipado.codigoOriginal, rpc: "exportar-turnos", duracao: inicio.duration(to: relogio.now))
            throw tipado
        }
    }

    /// O 204 é o período sem turnos. No 200, o arquivo só passa se vier no tipo pedido e com
    /// conteúdo: um JSON de erro com status 200 não pode virar `.pdf` na planilha de compartilhar.
    static func arquivoExportado(dados: Data, resposta: HTTPURLResponse, formato: FormatoExportacao) throws -> ResultadoExportacaoTurnos {
        if resposta.statusCode == 204 { return .semTurnos }
        let esperado = formato == .csv ? "text/csv" : "application/pdf"
        let recebido = (resposta.value(forHTTPHeaderField: "Content-Type") ?? "")
            .split(separator: ";").first.map { $0.trimmingCharacters(in: .whitespaces).lowercased() }
        guard recebido == esperado, !dados.isEmpty else {
            throw ErroDaApi(codigo: .respostaInvalida, codigoOriginal: "arquivo_inesperado")
        }
        return .arquivo(dados)
    }

    // MARK: Aplicativo e dispositivo

    /// 0.2.65: sem `versao_app`, o servidor manda todos os `recursos` desligados, como manda ao app
    /// 1.0 e ao 1.1. A versão só decide os recursos; o bloqueio por `versao_minima` continua no app.
    public func configuracaoDoApp() async throws -> ConfiguracaoApp {
        struct Params: Encodable {
            let plataforma = "ios"
            /// Ausente no bundle, a chave não vai, e o servidor responde como para o app sem versão.
            let versaoApp = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String

            enum CodingKeys: String, CodingKey {
                case plataforma
                case versaoApp = "versao_app"
            }
        }
        let resposta: ContratoAPI.ConfiguracaoDoAppDTO = try await rpc("configuracao_do_app", params: Params())
        let configuracao = resposta.dominio()
        travaDosRecursos.withLock { recursosLidos = configuracao.recursos }
        return configuracao
    }

    public func recursosDaSessao() async -> RecursosDoApp? {
        travaDosRecursos.withLock { recursosLidos }
    }

    public func registrarDispositivo(tokenFCM: String) async throws -> Dispositivo {
        try await registrarDispositivo(tokenFCM: tokenFCM, versaoApp: nil)
    }

    public func registrarDispositivo(tokenFCM: String, versaoApp: String?) async throws -> Dispositivo {
        let resposta: ContratoAPI.DispositivoDTO = try await rpc(
            "registrar_dispositivo",
            params: ContratoAPI.RegistrarDispositivo(tokenFCM: tokenFCM, versaoApp: versaoApp)
        )
        return resposta.dominio()
    }

    public func removerDispositivo(tokenFCM: String) async throws {
        let _: ContratoAPI.RemocaoDTO = try await rpc("remover_dispositivo", params: ContratoAPI.RemoverDispositivo(tokenFCM: tokenFCM))
    }

    // MARK: Foto de perfil (contrato 0.2.54, RN37 e RN46)

    public func solicitarUploadMidia(_ pedido: PedidoDeUploadDeMidia) async throws -> UploadDeMidia {
        let resposta: ContratoAPI.UploadMidiaDTO = try await rpc("solicitar_upload_midia", params: ContratoAPI.SolicitarUploadMidia(pedido))
        return resposta.dominio()
    }

    public func confirmarUploadMidia(id: UUID) async throws -> Midia {
        let resposta: ContratoAPI.MidiaDTO = try await rpc("confirmar_upload_midia", params: ContratoAPI.ID("midia_id", id))
        return resposta.dominio()
    }

    public func removerMidia(id: UUID) async throws -> Midia {
        let resposta: ContratoAPI.MidiaDTO = try await rpc("remover_midia", params: ContratoAPI.ID("midia_id", id))
        return resposta.dominio()
    }

    public func minhasMidias() async throws -> [Midia] {
        try await lista("minhas_midias") { (item: ContratoAPI.MidiaDTO) in item.dominio() }
    }

    public func pedirNovaAnaliseMidia(id: UUID) async throws -> Midia {
        let resposta: ContratoAPI.MidiaDTO = try await rpc("pedir_nova_analise_midia", params: ContratoAPI.ID("midia_id", id))
        return resposta.dominio()
    }

    // MARK: Telemetria (RN15, RNF08, contrato 0.2.41)

    public func registrarEvento(_ registro: RegistroDeEvento) async throws -> Bool {
        let resposta: ContratoAPI.RegistrarEventoRespostaDTO = try await rpc(
            "registrar_evento",
            params: ContratoAPI.RegistrarEvento(registro)
        )
        return resposta.registrado
    }

    public func sair(tokenFCM: String?) async {
        if let tokenFCM { try? await removerDispositivo(tokenFCM: tokenFCM) }
        // Logout normal encerra apenas a sessão local e preserva o `device_token` de confiança (0.2.112).
        try? await filaDeSessao.executar { [self] in
            documentoPorDesafio.removeAll()
            if let conta = cliente.auth.currentSession?.user.id { tentativasDeDenuncia.limpar(conta: conta) }
            try? await cliente.auth.signOut(scope: .local)
        }
    }

    // MARK: Encerramento por sessão inválida (contrato 0.2.18, RF25)

    /// O que aconteceu com a sessão depois de um erro que comprova que ela não vale mais.
    enum ResultadoDoEncerramento: Equatable, Sendable {
        /// Não havia sessão quando a chamada saiu: nada a encerrar.
        case semSessaoNaChamada
        /// A sessão já não estava guardada quando o erro chegou (outro encerramento veio antes).
        case jaEncerrada
        /// Uma entrada nova trocou a sessão enquanto a chamada estava em voo: a nova fica.
        case sessaoTrocada
        /// Depois do `signOut` local, o SDK não devolve mais sessão ao ler o armazenamento.
        /// Não prova remoção persistente: o SDK devolve nil também quando a leitura falha.
        case semSessaoAposEncerrar
        /// O SDK continua devolvendo a sessão: a remoção falhou (o armazenamento engole o erro).
        case sessaoContinuaGuardada
    }

    /// Só o código original prova que a sessão não vale mais: `nao_autenticado` do backend ou
    /// `PGRST301` do PostgREST numa RPC, ou o status 401 de uma Edge Function (o gateway recusa o
    /// JWT; `entrar-demonstracao` nunca responde 401 por conta própria). O `42501` também vira
    /// `.naoAutenticado` para a tela, mas sozinho não encerra: com sessão válida ele é falta de
    /// privilégio (403), e derrubar a sessão aí seria errado.
    static func comprovaSessaoInvalida(_ error: Error) -> Bool {
        if let postgrest = error as? PostgrestError {
            return postgrest.code == "nao_autenticado" || postgrest.code == "PGRST301"
        }
        if case let FunctionsError.httpError(status, _) = error {
            return status == 401
        }
        return false
    }

    /// Em chamadas autenticadas do Auth (como `PUT /auth/v1/user` ao definir senha), um 401 com
    /// `reauthentication_needed` indica que a sessão continua válida e precisa apenas de nova
    /// verificação (OTP), sem derrubar a sessão atual. Qualquer outro 401 comprova sessão inválida.
    static func comprovaSessaoInvalidaNoAuth(_ error: Error) -> Bool {
        if case let AuthError.api(_, codigoDoAuth, _, resposta) = error {
            return resposta.statusCode == 401 && codigoDoAuth.rawValue != "reauthentication_needed"
        }
        return false
    }

    func encerrarPorSessaoInvalida(sessaoUsada: String?) async -> ResultadoDoEncerramento {
        (try? await filaDeSessao.executar { [self] in await encerrarDentroDaFila(sessaoUsada: sessaoUsada) })
            ?? .sessaoContinuaGuardada
    }

    /// Chamada só de dentro da fila, que garante que nenhuma entrada termine entre a comparação e o
    /// `signOut`. Uma renovação automática do SDK não passa pela fila (limite conhecido, ver README).
    private func encerrarDentroDaFila(sessaoUsada: String?) async -> ResultadoDoEncerramento {
        documentoPorDesafio.removeAll()
        guard let sessaoUsada else { return .semSessaoNaChamada }
        guard let atual = cliente.auth.currentSession?.accessToken else { return .jaEncerrada }
        guard atual == sessaoUsada else { return .sessaoTrocada }
        // Quem entrar de novo nesta conta não herda a chave de um envio antigo sem resposta.
        if let conta = cliente.auth.currentSession?.user.id { tentativasDeDenuncia.limpar(conta: conta) }
        do {
            // No supabase-swift 2.55.2 o escopo local também chama `POST /logout`, depois de remover a
            // sessão e emitir `.signedOut`. Falha nessa chamada não desfaz a remoção; o estado real é
            // conferido abaixo em vez de presumido.
            try await cliente.auth.signOut(scope: .local)
        } catch {}
        return cliente.auth.currentSession == nil ? .semSessaoAposEncerrar : .sessaoContinuaGuardada
    }

    /// Só para os testes: lê o armazenamento sem rede e sem renovar.
    var haSessaoGuardada: Bool { cliente.auth.currentSession != nil }

    /// Repassa só o `.signedOut` do SDK. O evento não prova que o armazenamento apagou a sessão.
    public func encerramentos() -> AsyncStream<Void> { encerramentos(aoFicarPronto: nil) }

    /// O SDK registra o ouvinte dentro de uma `Task` e emite `.initialSession` assim que ele está
    /// registrado; esse primeiro evento é o sinal de pronto que os testes esperam, em vez de `sleep`.
    func encerramentos(aoFicarPronto: (@Sendable () -> Void)?) -> AsyncStream<Void> {
        let eventos = cliente.auth.authStateChanges
        return AsyncStream { continuacao in
            let tarefa = Task {
                for await (evento, _) in eventos {
                    switch evento {
                    case .initialSession: aoFicarPronto?()
                    case .signedOut: continuacao.yield()
                    default: break
                    }
                }
                continuacao.finish()
            }
            continuacao.onTermination = { _ in tarefa.cancel() }
        }
    }

    // MARK: Chamada

    private func registrarPresenca(_ nome: String, turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        let params = ContratoAPI.RegistroDePresenca(
            turnoID: turnoID,
            distanciaMetros: distanciaMetros,
            registradoEm: ContratoAPI.texto(registradoEm)
        )
        let resposta: ContratoAPI.ResultadoRegistroDTO = try await rpc(nome, params: params)
        return resposta.dominio()
    }

    /// Funções RPC do contrato estritamente de consulta (idempotentes e seguras para retentativa).
    /// Chamadas com efeito colateral (candidaturas, publicações, check-in, etc.) nunca entram aqui.
    public static let rpcsDeLeitura: Set<String> = [
        "minha_conta",
        "meu_perfil_profissional",
        "criterios_de_notificacao",
        "valores_para_comparar",
        "meus_estabelecimentos",
        "meu_estabelecimento",
        "membros_do_estabelecimento",
        "convites_do_estabelecimento",
        "painel_estabelecimento",
        "equipe_de_confianca",
        "vagas_abertas",
        "detalhe_vaga",
        "perfil_publico",
        "minhas_candidaturas",
        "candidatos_da_vaga",
        "minhas_vagas",
        "meus_turnos",
        "situacao_da_conta",
        "estado_autenticacao",
        "historico_profissional",
        "avaliacoes_do_turno",
        "configuracao_do_app",
        "minhas_midias",
    ]

    /// Falhas transitórias de rede que justificam uma retentativa imediata em leituras idempotentes
    /// (oscilação de sinal 4G, timeout de requisição ou perda passageira de conexão).
    /// Casos persistentes (sem conexão com a internet, dados móveis desativados, roaming desligado)
    /// NÃO são retentados para permitir que a interface responda de imediato pelo cache local.
    public static let codigosDeRedeTransiente: Set<URLError.Code> = [
        .networkConnectionLost, .timedOut, .cannotFindHost, .cannotConnectToHost, .dnsLookupFailed,
    ]

    public static func ehErroTransienteDeRede(_ error: Error) -> Bool {
        if let urlError = error as? URLError {
            return codigosDeRedeTransiente.contains(urlError.code)
        }
        if case let FunctionsError.httpError(codigo, _) = error, [502, 503, 504].contains(codigo) {
            return true
        }
        return false
    }

    private func executarComRetentativaSeTransiente<T>(
        podeRetentar: Bool,
        operacao: () async throws -> T
    ) async throws -> T {
        do {
            return try await operacao()
        } catch {
            guard podeRetentar, !Task.isCancelled, Self.ehErroTransienteDeRede(error) else {
                throw error
            }
            try? await Task.sleep(for: .milliseconds(150))
            guard !Task.isCancelled else { throw error }
            return try await operacao()
        }
    }

    // As leituras que o contrato descreve em GET vão por POST: o PostgREST aceita os dois para
    // qualquer função, e o POST não esbarra na transação somente-leitura do GET.
    /// Os pedidos que só saem com a sessão esperada anotada (`SessaoDaAcao.esperada`).
    static let rpcsDaSessaoEsperada: Set<String> = [
        "fazer_checkin", "fazer_checkout", "avaliar", "publicar_vaga", "republicar_vaga", "cancelar_posicao", "cancelar_vaga",
        "candidatar", "bloquear", "desbloquear", "criar_perfil_profissional", "atualizar_perfil_profissional",
        "atualizar_apresentacao_profissional", "definir_regioes_atendidas", "definir_servicos",
    ]

    private func rpc<Resposta: Decodable>(_ nome: String, params: some Encodable = SemParametros()) async throws -> Resposta {
        let esperada = SessaoDaAcao.esperada
        if esperada == nil, Self.rpcsDaSessaoEsperada.contains(nome) { throw SessaoDaAcaoRecusada() }
        let relogio = ContinuousClock()
        let inicio = relogio.now
        // A sessão com que a chamada sai, só em memória e nunca registrada. Serve para um 401 que
        // chegue depois de uma entrada nova não derrubar a sessão nova.
        var sessaoUsada = cliente.auth.currentSession?.accessToken
        let podeRetentar = Self.rpcsDeLeitura.contains(nome)
        do {
            return try await executarComRetentativaSeTransiente(podeRetentar: podeRetentar) {
                guard let esperada else { return try await cliente.rpc(nome, params: params).execute().value }
                // Cada tentativa confere, renova se preciso e monta o pedido com o token conferido.
                _ = try tokenDa(esperada)
                _ = try await cliente.auth.session
                let token = try tokenDa(esperada)
                sessaoUsada = token
                return try await banco(com: token).rpc(nome, params: params).execute().value
            }
        } catch let recusada as SessaoDaAcaoRecusada {
            throw recusada
        } catch {
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            let tipado = mapear(error)
            await telemetria.registrarErroDaApi(codigo: tipado.codigoOriginal, rpc: nome, duracao: inicio.duration(to: relogio.now))
            throw tipado
        }
    }

    /// O token da sessão esperada, se ela ainda for a aberta. Uma leitura só da credencial.
    private func tokenDa(_ esperada: SessaoDaAcao) throws -> String {
        guard let atual = cliente.auth.currentSession, Self.sessao(de: atual) == esperada else { throw SessaoDaAcaoRecusada() }
        return atual.accessToken
    }

    /// Um cliente do banco com o token escolhido.
    private func banco(com token: String) -> PostgrestClient {
        PostgrestClient(
            url: urlBase.appendingPathComponent("rest/v1"),
            headers: ["apikey": chavePublicavel, "Authorization": "Bearer \(token)"],
            fetch: { [sessaoHTTP] in try await sessaoHTTP.data(for: $0) },
            decoder: ContratoAPI.decodificador()
        )
    }

    public func sessaoDaAcao() -> LeituraDaSessao {
        guard let atual = cliente.auth.currentSession else {
            return leituraDaCredencial.haviaAlgoIlegivel ? .ilegivel : .semSessao
        }
        return Self.sessao(de: atual).map { .aberta($0) } ?? .ilegivel
    }

    /// Sem `session_id` legível no token, a sessão é desconhecida.
    private static func sessao(de sessao: Session) -> SessaoDaAcao? {
        let partes = sessao.accessToken.split(separator: ".")
        guard partes.count == 3 else { return nil }
        var base64 = partes[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        base64 += String(repeating: "=", count: (4 - base64.count % 4) % 4)
        guard let dados = Data(base64Encoded: base64),
              let campos = try? JSONSerialization.jsonObject(with: dados) as? [String: Any],
              let geracao = campos["session_id"] as? String, !geracao.isEmpty else { return nil }
        return SessaoDaAcao(contaID: sessao.user.id, geracao: geracao)
    }

    /// Lista do contrato em que um item com valor que este app não conhece (enum novo, campo fora
    /// do formato ou do domínio) sai da lista em vez de derrubar a resposta inteira. A resposta que
    /// não é uma lista continua falhando por inteiro: `respostaInvalida`.
    private func lista<Item: Decodable, Dominio: Sendable>(
        _ nome: String, params: some Encodable = SemParametros(), converter: (Item) throws -> Dominio
    ) async throws -> [Dominio] {
        let conferida: ListaConferida<Dominio> = try await lista(nome, params: params, converter: converter)
        return conferida.itens
    }

    /// A mesma leitura, dizendo quantos itens ficaram de fora. Chama-se `lista` também: é por esse nome, com a RPC escrita
    /// no primeiro argumento, que o conferidor de contrato da CI sabe que o app a usa.
    private func lista<Item: Decodable, Dominio: Sendable>(
        _ nome: String, params: some Encodable = SemParametros(), converter: (Item) throws -> Dominio
    ) async throws -> ListaConferida<Dominio> {
        let resposta: [ItemTolerante<Item>] = try await rpc(nome, params: params)
        let (itens, descartados) = resposta.validos(converter)
        Self.registrarDescartados(descartados, rpc: nome)
        return ListaConferida(itens, descartados: descartados)
    }

    private static func registrarDescartados(_ quantidade: Int, rpc: String) {
        guard quantidade > 0 else { return }
        log.warning("itens_fora_do_contrato rpc=\(rpc, privacy: .public) descartados=\(quantidade, privacy: .public)")
    }

    private func converter<Valor>(_ conversao: () throws -> Valor) throws -> Valor {
        do {
            return try conversao()
        } catch let erro as ErroDeConversao {
            throw ErroDaApi(codigo: .respostaInvalida, detalhes: erro.campo)
        } catch {
            throw ErroDaApi(codigo: .respostaInvalida)
        }
    }

    /// O que a `URLSession` devolve quando a rede não serve, e não só quando ela não existe: tempo
    /// esgotado, conexão que caiu no meio, DNS e host inalcançáveis, dados móveis bloqueados. Para o
    /// app é tudo `semRede`: Meus turnos abre do cache, a tela inicial vem do destino guardado e a
    /// fila espera a conexão voltar. Erro de TLS fica de fora: não é falta de rede, e esconder isso
    /// atrás do cache mascararia um problema de verdade.
    static let codigosDeRedeIndisponivel: Set<URLError.Code> = [
        .notConnectedToInternet, .networkConnectionLost, .timedOut, .cannotFindHost, .cannotConnectToHost,
        .dnsLookupFailed, .dataNotAllowed, .internationalRoamingOff,
    ]

    /// Falhas em que a conexão nem chegou a existir: nenhum byte do pedido saiu.
    static let codigosDeRedeSemEnvio: Set<URLError.Code> = [
        .notConnectedToInternet, .cannotFindHost, .cannotConnectToHost, .dnsLookupFailed, .dataNotAllowed,
        .internationalRoamingOff,
    ]

    private func mapear(_ error: Error) -> ErroDaApi {
        if let erro = error as? ErroDaApi { return erro }
        if let auth = error as? AuthError { return Self.mapear(auth) }
        if let postgrest = error as? PostgrestError {
            return DecodificadorErroAPI.mapear(codigo: postgrest.code, detalhes: postgrest.details)
        }
        if case let FunctionsError.httpError(codigo, dados) = error {
            return DecodificadorErroAPI.mapear(statusCode: codigo, dados: dados)
        }
        // 429 sem o envelope do contrato (o gateway na frente do PostgREST): é o limite, como o
        // `limite_excedido` da busca (0.2.88). Os outros status sem envelope seguem como antes.
        if let http = error as? HTTPError, http.response.statusCode == 429 {
            return DecodificadorErroAPI.mapear(statusCode: 429, dados: http.data)
        }
        if error is DecodingError {
            return ErroDaApi(codigo: .respostaInvalida)
        }
        if let urlError = error as? URLError, Self.codigosDeRedeIndisponivel.contains(urlError.code) {
            return ErroDaApi(codigo: .semRede, nadaFoiEnviado: Self.codigosDeRedeSemEnvio.contains(urlError.code))
        }
        return ErroDaApi(codigo: .desconhecido, codigoOriginal: String(reflecting: type(of: error)))
    }

    /// `/otp` e `/verify` falham como `AuthError`, e não como `PostgrestError`. O contrato promete
    /// `429 limite_excedido` no envio e `401 nao_autenticado` na confirmação; o GoTrue responde o
    /// código errado ou vencido com 403 `otp_expired`, que vale o mesmo para a tela. O status HTTP
    /// decide antes do `error_code`, que muda de campo conforme a versão da API do Auth.
    static func mapear(_ auth: AuthError) -> ErroDaApi {
        switch auth {
        case let .api(_, codigoDoAuth, _, resposta):
            let original = codigoDoAuth.rawValue
            if original == "reauthentication_needed" {
                return ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "reauthentication_needed")
            }
            if original == "invalid_credentials" {
                return ErroDaApi(codigo: .naoAutenticado, codigoOriginal: original)
            }
            if original == "weak_password" || original == "same_password" {
                return ErroDaApi(codigo: .campoInvalido, codigoOriginal: original, detalhes: "senha")
            }
            if original == "otp_disabled" || original == "user_not_found" {
                return ErroDaApi(codigo: .naoEncontrado, codigoOriginal: original)
            }
            switch resposta.statusCode {
            case 429:
                return ErroDaApi(codigo: .limiteExcedido, codigoOriginal: original)
            case 401, 403:
                return ErroDaApi(codigo: .naoAutenticado, codigoOriginal: original)
            case 400 where codigoDoAuth == .validationFailed || original == "email_address_invalid",
                 422 where codigoDoAuth == .validationFailed || original == "email_address_invalid":
                // E-mail que o Auth recusa: a tela aponta o campo, como no 422 das RPCs. O `where`
                // vale só para o padrão em que está escrito, por isso aparece nos dois.
                return ErroDaApi(codigo: .campoInvalido, codigoOriginal: original, detalhes: "email")
            default:
                if codigoDoAuth == .overEmailSendRateLimit || codigoDoAuth == .overRequestRateLimit {
                    return ErroDaApi(codigo: .limiteExcedido, codigoOriginal: original)
                }
                if codigoDoAuth == .otpExpired {
                    return ErroDaApi(codigo: .naoAutenticado, codigoOriginal: original)
                }
                return ErroDaApi(codigo: .desconhecido, codigoOriginal: original)
            }
        case .sessionMissing:
            return ErroDaApi(codigo: .naoAutenticado, codigoOriginal: auth.errorCode.rawValue)
        default:
            return ErroDaApi(codigo: .desconhecido, codigoOriginal: auth.errorCode.rawValue)
        }
    }
}

private struct SemParametros: Encodable {}
private struct RespostaSemCampos: Decodable {}

/// Fila FIFO para as mutações de sessão iniciadas pelo app. Um `actor` sozinho não serializa: ele
/// é reentrante em cada `await`. Aqui cada operação espera a anterior terminar, e a troca de
/// `ultima` acontece sem `await` no meio, então duas chamadas nunca se intercalam.
///
/// Invariante: uma operação que já está na fila nunca chama `executar` de novo, nem `rpc()` ou
/// `encerrarPorSessaoInvalida`, que entram na fila. Ela esperaria a si mesma para sempre. De dentro
/// da fila, o encerramento é `encerrarDentroDaFila`.
actor FilaDeSessao {
    private var ultima: Task<Void, Never>?

    func executar<Valor: Sendable>(_ operacao: @escaping @Sendable () async throws -> Valor) async throws -> Valor {
        let anterior = ultima
        let tarefa = Task { () async throws -> Valor in
            await anterior?.value
            return try await operacao()
        }
        ultima = Task { _ = try? await tarefa.value }
        return try await tarefa.value
    }
}

/// Repassa ao armazenamento da sessão e anota o que a última leitura achou.
private final class LeituraDaCredencial: AuthLocalStorage, @unchecked Sendable {
    private let base: any AuthLocalStorage
    private let trava = NSLock()
    private var achado = false

    init(_ base: any AuthLocalStorage) {
        self.base = base
    }

    /// A última leitura falhou, ou trouxe algo que não virou sessão.
    var haviaAlgoIlegivel: Bool { trava.withLock { achado } }

    func store(key: String, value: Data) throws { try base.store(key: key, value: value) }

    func retrieve(key: String) throws -> Data? {
        do {
            let valor = try base.retrieve(key: key)
            trava.withLock { achado = valor != nil }
            return valor
        } catch {
            trava.withLock { achado = true }
            throw error
        }
    }

    func remove(key: String) throws { try base.remove(key: key) }
}

/// Armazenamento da sessão em memória, só para os testes (que não podem importar o Supabase nem
/// tocar o Keychain). `falharAoRemover` simula o Keychain recusando a remoção.
final class ArmazenamentoDeSessaoEmMemoria: AuthLocalStorage, @unchecked Sendable {
    private let trava = NSLock()
    private var valores: [String: Data] = [:]
    private let falharAoRemover: Bool

    init(falharAoRemover: Bool = false) {
        self.falharAoRemover = falharAoRemover
    }

    func store(key: String, value: Data) throws {
        trava.withLock { valores[key] = value }
    }

    func retrieve(key: String) throws -> Data? {
        trava.withLock { valores[key] }
    }

    func remove(key: String) throws {
        struct RemocaoRecusada: Error {}
        if falharAoRemover { throw RemocaoRecusada() }
        trava.withLock { valores[key] = nil }
    }
}

// MARK: - Exclusão de Conta (Porta ExclusaoDeContaPorta)

extension SupabaseApiCliente: ExclusaoDeContaPorta {
    public func contaDaSessao() async -> UUID? {
        cliente.auth.currentSession?.user.id
    }

    public func temIdentidadeApple() async -> Bool {
        guard let usuario = cliente.auth.currentSession?.user else { return false }
        if usuario.identities?.contains(where: { $0.provider == "apple" }) == true { return true }
        // Sessão guardada sem a lista de identidades: o servidor repete os provedores em `app_metadata`.
        return usuario.appMetadata["providers"]?.arrayValue?.contains(.string("apple")) == true
    }

    public func encerrarSessao(de conta: UUID) async {
        // Na mesma fila das entradas: a conferência e a saída não são separadas por um login.
        try? await filaDeSessao.executar { [self] in
            tentativasDeDenuncia.limpar(conta: conta)
            guard cliente.auth.currentSession?.user.id == conta else { return }
            documentoPorDesafio.removeAll()
            try? await cliente.auth.signOut(scope: .local)
        }
    }

    public func excluirConta(conta: UUID, codigoDaApple: String?) async throws -> ExclusaoDeConta {
        // Antes de qualquer renovação: se já é outra conta, ou nenhuma, nada sai.
        guard let guardada = cliente.auth.currentSession, guardada.user.id == conta else { throw SessaoDaExclusaoMudou() }
        let relogio = ContinuousClock()
        let inicio = relogio.now
        var sessaoUsada = guardada.accessToken
        do {
            // `session` renova o token vencido. A conferência se repete na sessão que vai no pedido.
            let sessao = try await cliente.auth.session
            guard sessao.user.id == conta else { throw SessaoDaExclusaoMudou() }
            sessaoUsada = sessao.accessToken
            let resposta: DTOExclusaoDeConta = try await funcoesPresas(ao: sessaoUsada).invoke(
                "excluir-conta",
                options: FunctionInvokeOptions(body: RequisicaoExclusaoConta(codigoDaApple: codigoDaApple)),
                decoder: decodificador
            )
            tentativasDeDenuncia.limpar(conta: conta)
            return try converter { try resposta.dominio() }
        } catch let mudou as SessaoDaExclusaoMudou {
            throw mudou
        } catch {
            let tipado = mapear(error)
            await telemetria.registrarErroDaApi(codigo: tipado.codigoOriginal, rpc: "excluir-conta", duracao: inicio.duration(to: relogio.now))
            let podeTerExcluido = Self.podeTerExcluido(error)
            if podeTerExcluido || tipado.codigo == .naoAutenticado {
                // Conferir cedo demais diria "não foi excluída" no meio da exclusão.
                if podeTerExcluido { try? await relogio.sleep(until: inicio + fimDaExclusaoNoServidor) }
                switch await contaDepoisDoPedido(token: sessaoUsada) {
                case .apagada: throw ContaJaExcluida()
                case .desconhecida where podeTerExcluido: throw ExclusaoNaoConfirmada()
                case .existe, .desconhecida: break
                }
            }
            if Self.comprovaSessaoInvalida(error) {
                _ = await encerrarPorSessaoInvalida(sessaoUsada: sessaoUsada)
            }
            throw tipado
        }
    }

    /// O pedido pode ter chegado e feito efeito: prazo vencido, conexão que caiu no meio, erro do servidor ou resposta
    /// ilegível. Pedido que nem saiu do aparelho e recusa clara (4xx) não excluem nada.
    private static func podeTerExcluido(_ erro: Error) -> Bool {
        if let rede = erro as? URLError {
            return ![.notConnectedToInternet, .dataNotAllowed, .internationalRoamingOff, .cannotFindHost, .dnsLookupFailed,
                     .cannotConnectToHost, .secureConnectionFailed].contains(rede.code)
        }
        if case let FunctionsError.httpError(status, _) = erro { return status >= 500 }
        return !(erro is AuthError)
    }

    private enum ContaDepoisDoPedido { case existe, apagada, desconhecida }

    /// Pergunta pela conta com o token que foi no pedido, sem renovar nem encerrar a sessão. Só a resposta "pessoa não
    /// encontrada" vale como apagada: sessão vencida não prova exclusão.
    private func contaDepoisDoPedido(token: String) async -> ContaDepoisDoPedido {
        var pedido = URLRequest(url: urlBase.appendingPathComponent("auth/v1/user"), timeoutInterval: 8)
        pedido.setValue(chavePublicavel, forHTTPHeaderField: "apikey")
        pedido.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        guard let (dados, resposta) = try? await sessaoHTTP.data(for: pedido),
              let status = (resposta as? HTTPURLResponse)?.statusCode else { return .desconhecida }
        if status == 200 { return .existe }
        struct Recusa: Decodable { let error_code: String? }
        return (try? JSONDecoder().decode(Recusa.self, from: dados))?.error_code == "user_not_found" ? .apagada : .desconhecida
    }

    /// O `cliente.functions` do SDK troca o `Authorization` pelo da sessão do momento do envio. Este
    /// manda o token que recebeu, para o pedido de uma conta nunca sair com a sessão de outra.
    func funcoesPresas(ao token: String) -> FunctionsClient {
        FunctionsClient(
            url: urlBase.appendingPathComponent("functions/v1"),
            headers: ["apikey": chavePublicavel, "Authorization": "Bearer \(token)"],
            fetch: { [sessaoHTTP] in
                var pedido = $0
                // O SDK pede 150 s. Passados 15, a tela confere a conta em vez de esperar.
                pedido.timeoutInterval = 15
                return try await sessaoHTTP.data(for: pedido)
            },
            decoder: ContratoAPI.decodificador()
        )
    }
}

