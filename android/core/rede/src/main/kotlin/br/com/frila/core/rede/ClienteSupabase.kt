package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.RefreshTokensParams
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.plugin
import io.ktor.client.request.HttpSendPipeline
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext

/** Erro de API com o código fechado de domínio e os dados crus da resposta. */
class ErroDaApi(
    val codigo: CodigoErroAPI,
    val codigoOriginal: String,
    val detalhes: String?,
    val mensagemCrua: String,
    val statusHttp: Int? = null,
) : Exception("ErroDaApi(codigo=$codigo, codigoOriginal=$codigoOriginal)") {
    /**
     * `SEM_REDE` por tempo esgotado depois de a requisição ter saído (o servidor pode ter recebido e feito): quem tem uma ação de uso único
     * (aceitar um convite) não pode dizer "sem conexão" nem sugerir tentar de novo como se nada tivesse acontecido.
     */
    val foiTempoEsgotado: Boolean get() = codigo == CodigoErroAPI.SEM_REDE && codigoOriginal == CODIGO_TEMPO_ESGOTADO

    /** Sem resposta, mas o pedido pode ter chegado: o prazo venceu ou a conexão caiu no meio. Quem não chegou a conectar não entra. */
    val podeTerChegado: Boolean get() = foiTempoEsgotado || (codigo == CodigoErroAPI.SEM_REDE && codigoOriginal == CODIGO_CONEXAO_INTERROMPIDA)

    /**
     * Sem resposta conclusiva do servidor (prazo, conexão interrompida no meio ou 5xx sem código):
     * resposta com código do servidor (conhecido ou não), 4xx e pedido que nem saiu não entram.
     */
    val foiRespostaPerdida: Boolean
        get() = podeTerChegado || (statusHttp != null && statusHttp >= 500 && codigoOriginal.isBlank())

    companion object {
        /** O `codigoOriginal` de um `SEM_REDE` em que a conexão caiu depois de aberta, antes de a resposta chegar. */
        const val CODIGO_CONEXAO_INTERROMPIDA = "conexao_interrompida"

        /** O `codigoOriginal` de um `SEM_REDE` por tempo esgotado da requisição ou do socket (a conexão não falhou antes de enviar). */
        const val CODIGO_TEMPO_ESGOTADO = "tempo_esgotado"
    }

    /**
     * Os `details` do servidor lidos como [CodigoErroAPI], para a tela comparar o valor do domínio e não um texto solto
     * (`403 sem_permissao` com `details: recurso_desligado`; `422 republicacao_indisponivel` com `details: ja_republicada`).
     * `null` sem `details` ou quando o texto não é um valor conhecido (ex.: `conta_suspensa` vale como código, `temporario` não).
     */
    val detalhesComoCodigo: CodigoErroAPI? by lazy {
        val texto = detalhes ?: return@lazy null
        try {
            ClienteSupabase.jsonFrila.decodeFromString(CodigoErroAPI.serializer(), ClienteSupabase.jsonFrila.encodeToString(String.serializer(), texto))
                .takeIf { it != CodigoErroAPI.DESCONHECIDO }
        } catch (_: SerializationException) {
            null
        }
    }
}

/**
 * A conta que confirmou a exclusão não é mais a do aparelho, ou a sessão acabou: nada foi mandado (paridade com o
 * `SessaoDaExclusaoMudou` do iOS, `ExclusaoDeContaPorta.swift`).
 */
class SessaoDaExclusaoMudou : Exception("a sessão do aparelho não é mais a da conta que confirmou a exclusão")

/** O envio de uma ação confere a sessão. Este é o erro próprio dessa conferência, distinto de rede e do servidor. */
class SessaoMudou : Exception("a sessão não confere")

/** Marca o pedido de renovação da credencial, que serve à sessão e não à ação em curso. */
private val RENOVACAO_DA_SESSAO = AttributeKey<Unit>("RenovacaoDaSessao")

/**
 * A conta (o `sub` do token) a que um pedido está preso. Quem a põe no pedido garante que ele só sai com o token dessa conta:
 * a conferência é feita em cada envio, sobre o `Authorization` que vai mesmo para a rede.
 */
internal val CONTA_DO_PEDIDO = AttributeKey<String>("ContaDoPedido")

/** O que o Auth diz de uma conta. Token vencido ou sessão encerrada não provam que ela foi apagada: ficam em [DESCONHECIDA]. */
enum class SituacaoDaConta { ATIVA, APAGADA, DESCONHECIDA }

/** Fornece o token de acesso atual para cada requisição (nulo quando não há sessão). */
fun interface ProvedorDeToken {
    fun tokenDeAcesso(): String?
}

/**
 * Onde um erro de resposta da API é avisado para a telemetria de falhas (L1-7d). Só o código do erro, a rota e a duração: nunca a URL inteira,
 * o corpo, o token, e-mail, nome ou telefone. Quem implementa decide se grava (o Crashlytics sai com a coleta desligada).
 */
fun interface RegistroDeErroDaApi {
    fun registrar(codigo: String, rpc: String, duracaoNs: Long)
}

/**
 * Cliente HTTP para o backend Supabase do Frila. Timeouts e headers iguais ao iOS
 * (15s por requisição, 60s para o conjunto); mapeia o envelope de erro PostgREST (`code`)
 * para [CodigoErroAPI] do `:core:dominio`.
 */
class ClienteSupabase(
    val baseUrl: String,
    private val apiKey: String,
    private val provedorDeToken: ProvedorDeToken = ProvedorDeToken { null },
    private val armazenamentoDeSessao: ArmazenamentoDeSessao? = null,
    /** RNF01/RNF04: fail-fast pré-voo e interrupção de retry quando a conectividade cai. */
    private val monitorDeConectividade: MonitorDeConectividade? = null,
    private val engine: HttpClientEngine? = null,
    private val json: Json = jsonFrila,
    /** L1-7d: avisado a cada resposta de erro da API (ver [RegistroDeErroDaApi]); nulo (padrão) não avisa ninguém. */
    private val registroDeErros: RegistroDeErroDaApi? = null,
    /**
     * #793: chamado depois que o Auth recusou o refresh e a sessão saiu do armazenamento, para o app completar a limpeza que o
     * Sair faz (cache de imagens, corrotinas da sessão, cliente novo). Não é chamado se outra conta já tinha entrado.
     */
    private val aoRecusarSessao: () -> Unit = {},
) : Closeable {
    private val _fechado = AtomicBoolean(false)
    val estaFechado: Boolean get() = _fechado.get()

    val http: HttpClient = criarHttp(comCredenciais = true)

    /**
     * Cliente para URLs assinadas do Storage: sem `apikey`, sem `Authorization`, sem refresh de
     * token e sem log de URL. O token da própria URL é a única credencial que o Storage deve ver.
     */
    val httpSemCredenciais: HttpClient get() = synchronized(bloqueioSemCredenciais) {
        _httpSemCredenciais ?: criarHttp(comCredenciais = false).also { _httpSemCredenciais = it }
    }

    private val bloqueioSemCredenciais = Any()
    private var _httpSemCredenciais: HttpClient? = null

    /**
     * #789: o token que o plugin `Auth` guarda em memória (o último de `loadTokens` ou `refreshTokens`).
     * Antes de cada pedido ele é comparado com a sessão guardada; se divergirem (sessão limpa, outra conta
     * entrou), o Auth esquece o dele e relê a sessão. Sem isto, a conta que entrava depois de um "Sair" no
     * mesmo processo mandava o token da anterior.
     */
    @Volatile
    private var tokenEmMemoriaNoAuth: String? = null

    override fun close() {
        if (_fechado.compareAndSet(false, true)) {
            http.close()
            synchronized(bloqueioSemCredenciais) { _httpSemCredenciais?.close() }
        }
    }

    private fun criarHttp(comCredenciais: Boolean): HttpClient =
        if (engine != null) {
            HttpClient(engine) { configurar(json, comCredenciais) }
        } else {
            HttpClient { configurar(json, comCredenciais) }
        }

    private fun HttpClientConfig<*>.configurar(json: Json, comCredenciais: Boolean) {
        install(ContentNegotiation) { json(json) }
        // RNF01/RNF04: fail-fast pré-voo — se já sabemos que estamos offline, aborta em 0ms
        // sem tentar o engine, sem esperar timeout nem acionar retry. `onRequest` roda antes de
        // qualquer I/O de verdade (fase `Before` do pipeline de envio).
        install(
            createClientPlugin("FailFastSemConectividade") {
                onRequest { _, _ ->
                    if (monitorDeConectividade?.estaConectado == false) {
                        throw ErroDaApi(
                            codigo = CodigoErroAPI.SEM_REDE,
                            codigoOriginal = "sem_rede",
                            detalhes = null,
                            mensagemCrua = "Sem conexão com a internet",
                        )
                    }
                }
            },
        )
        if (comCredenciais) {
            // Instalado antes do Auth: roda antes de ele pôr o `Authorization` do token em memória.
            install(
                createClientPlugin("TokenDaSessaoVigente") {
                    val clienteHttp = client
                    onRequest { _, _ ->
                        if (tokenDeAcessoAtual() != tokenEmMemoriaNoAuth) {
                            clienteHttp.plugin(Auth).providers.filterIsInstance<BearerAuthProvider>().forEach { it.clearToken() }
                            tokenEmMemoriaNoAuth = null
                        }
                    }
                },
            )
            install(Auth) {
                bearer {
                    loadTokens {
                        (
                            armazenamentoDeSessao?.obterSessao()?.paraBearerTokens()
                                ?: provedorDeToken.tokenDeAcesso()?.let { BearerTokens(it, "") }
                            ).also { tokenEmMemoriaNoAuth = it?.accessToken }
                    }
                    refreshTokens {
                        renovarTokens(this).also { tokenEmMemoriaNoAuth = it?.accessToken }
                    }
                }
            }
            install(Logging) { level = LogLevel.INFO }
            // Entre a pessoa confirmar e o pedido sair, outra conta pode entrar no aparelho. O token só é escolhido no envio, então
            // é aqui, com o cabeçalho já pronto e em cada envio (o reenvio depois de um 401 também passa), que a conta é conferida.
            install(
                createClientPlugin("PedidoPresoAConta") {
                    client.sendPipeline.intercept(HttpSendPipeline.Before) {
                        // De quem é a ação vai no contexto de quem a pediu (ver [comoAcaoDe] e [comoReenvioDe]).
                        currentCoroutineContext()[ExigenciaDaAcao]?.let { exigida ->
                            val doPedido = context.headers.getAll(HttpHeaders.Authorization).orEmpty()
                                .map { it.removePrefix("Bearer ") }
                            // Cliente sem armazenamento de sessão envia sem credencial.
                            val semCredencialNenhuma = armazenamentoDeSessao == null && doPedido.isEmpty()
                            if (RENOVACAO_DA_SESSAO !in context.attributes && !semCredencialNenhuma && !exigida.aceita(doPedido)) {
                                throw SessaoMudou()
                            }
                        }
                        val esperada = context.attributes.getOrNull(CONTA_DO_PEDIDO) ?: return@intercept
                        val enviados = context.headers.getAll(HttpHeaders.Authorization).orEmpty()
                        if (enviados.isEmpty() || enviados.any { contaDoToken(it.removePrefix("Bearer ")) != esperada }) {
                            throw SessaoDaExclusaoMudou()
                        }
                    }
                },
            )
        }
        install(HttpTimeout) {
            connectTimeoutMillis = TIMEOUT_CONEXAO_MS
            requestTimeoutMillis = TIMEOUT_REQUISICAO_MS
            socketTimeoutMillis = TIMEOUT_SOCKET_MS
        }
        install(HttpRequestRetry) {
            maxRetries = MAX_TENTATIVAS_RETRY
            exponentialDelay(base = 2.0, maxDelayMs = RETRY_DELAY_MAXIMO_MS, randomizationMs = RETRY_JITTER_MS)

            // RNF01 + idempotência estrita: só GET (leitura) pode retentar sozinho. Mutações
            // (POST de candidatar, fazer_checkin, avaliar, cancelar, excluir-conta, ...) nunca
            // podem ser retentadas automaticamente — duplicaria o efeito colateral no backend.
            retryIf { requisicao, resposta ->
                requisicao.method == HttpMethod.Get &&
                    resposta.status.value in STATUS_TRANSITORIOS &&
                    monitorDeConectividade?.estaConectado != false
            }
            retryOnExceptionIf { requisicao, causa ->
                requisicao.method == HttpMethod.Get &&
                    causa.isFalhaTransitoriaDeRede() &&
                    monitorDeConectividade?.estaConectado != false
            }
        }
        // RNF01: converte falhas de conectividade (sem resposta HTTP nenhuma) em ErroDaApi
        // com CodigoErroAPI.SEM_REDE, a mesma exceção que os ViewModels já tratam para
        // mensagem amigável (ex.: PerfilViewModel.mensagemDeErro) — sem isto, essas exceções
        // cruas do Ktor/JVM derrubavam a tela em vez de cair no `catch (erro: ErroDaApi)`.
        HttpResponseValidator {
            handleResponseExceptionWithRequest { causa, _ ->
                if (causa is CancellationException) return@handleResponseExceptionWithRequest
                if (causa.isFalhaTransitoriaDeRede()) {
                    throw ErroDaApi(
                        codigo = CodigoErroAPI.SEM_REDE,
                        // Timeout da requisição ou do socket: a requisição já saiu, e o servidor pode ter feito o que se pediu. Falha ao conectar
                        // (ConnectTimeout, host, sem rota) nunca chegou lá: segue "sem_rede".
                        // A conexão que caiu depois de aberta também pode ter entregado o pedido.
                        codigoOriginal = when (causa) {
                            is HttpRequestTimeoutException, is SocketTimeoutException -> ErroDaApi.CODIGO_TEMPO_ESGOTADO
                            is ConnectTimeoutException,
                            is ConnectException,
                            is NoRouteToHostException,
                            is UnknownHostException,
                            is SSLHandshakeException,
                            is SSLPeerUnverifiedException,
                            -> "sem_rede"
                            else -> ErroDaApi.CODIGO_CONEXAO_INTERROMPIDA
                        },
                        detalhes = null,
                        mensagemCrua = causa.message ?: "Falha de conectividade",
                    )
                }
            }
        }
        if (comCredenciais) {
            defaultRequest {
                header("apikey", apiKey)
                tokenDeAcessoAtual()?.let { token ->
                    header("Authorization", "Bearer $token")
                }
            }
        }
    }

    private fun tokenDeAcessoAtual(): String? =
        armazenamentoDeSessao?.obterSessao()?.accessToken ?: provedorDeToken.tokenDeAcesso()

    private suspend fun renovarTokens(parametros: RefreshTokensParams): BearerTokens? {
        val armazenamento = armazenamentoDeSessao ?: return null
        val sessaoAtual = armazenamento.obterSessao() ?: return null
        // A renovação é da conta cuja chamada tomou 401, não de quem estiver guardado agora. A âncora é o token que a própria
        // chamada mandou: no Ktor 2.3.12 o `oldTokens` vem do `AuthTokenHolder`, que outra chamada pode ter recarregado com a
        // sessão de quem entrou depois (revisão do #1136). Se o token enviado não é o da sessão guardada (outra conta entrou, ou
        // a chamada foi sem token), não há o que renovar: a chamada volta 401 para quem a fez, sem usar nem girar o token da nova.
        val tokenEnviado = parametros.response.call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        if (tokenEnviado != sessaoAtual.accessToken) return null

        return try {
            val resposta = parametros.client.post(urlCompleta(CAMINHO_RENOVACAO)) {
                with(parametros) { markAsRefreshTokenRequest() }
                attributes.put(RENOVACAO_DA_SESSAO, Unit)
                contentType(ContentType.Application.Json)
                setBody(RenovarTokenDto(refreshToken = sessaoAtual.refreshToken))
            }
            if (!resposta.status.isSuccess()) {
                // Só o Auth recusando o token encerra a sessão. 5xx, 429 e afins são falha
                // passageira: a sessão fica e a próxima chamada tenta renovar de novo.
                if (resposta.status.value in STATUS_DE_TOKEN_RECUSADO && armazenamento.limparSeRefreshTokenIgual(sessaoAtual.refreshToken)) {
                    aoRecusarSessao()
                }
                return null
            }
            val renovada = resposta.body<SessaoDto>()
            val sessaoPersistida = renovada.paraSessao(vinculoId = sessaoAtual.vinculoId)
                .copy(email = sessaoAtual.email)
            // #794: a renovação pode ter ficado em voo enquanto a pessoa saiu e outra conta entrou. A resposta só vale para
            // a sessão que a originou; senão é descartada: não grava e não devolve o token da conta anterior. Comparar e
            // gravar é uma operação só do armazenamento, sem brecha para a troca de conta entre os dois passos.
            if (!armazenamento.salvarSeRefreshTokenIgual(sessaoAtual.refreshToken, sessaoPersistida)) return null
            sessaoPersistida.paraBearerTokens()
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            // Rede caída, tempo esgotado ou resposta ilegível: falha passageira, a sessão fica.
            null
        }
    }

    fun urlCompleta(caminho: String): String = "$baseUrl$caminho"

    /** Só a sessão cujo bearer veio do Sair. Sem Auth automático, refresh ou token da próxima conta. */
    suspend fun encerrarSessaoAtual(tokenDeAcesso: String): HttpStatusCode =
        httpSemCredenciais.post(urlCompleta("/auth/v1/logout?scope=local")) {
            header("apikey", apiKey)
            header(HttpHeaders.Authorization, "Bearer $tokenDeAcesso")
        }.status

    /**
     * Pergunta ao Auth (`GET /auth/v1/user`) o que houve com a conta dona de [tokenDeAcesso]. Sem Auth automático: a conferência não
     * renova nem encerra a sessão guardada. Nunca lança por falha de rede ou de resposta: sem certeza, [SituacaoDaConta.DESCONHECIDA].
     */
    suspend fun conferirConta(tokenDeAcesso: String): SituacaoDaConta = try {
        val resposta = httpSemCredenciais.get(urlCompleta("/auth/v1/user")) {
            header("apikey", apiKey)
            header(HttpHeaders.Authorization, "Bearer $tokenDeAcesso")
        }
        when {
            resposta.status.isSuccess() -> SituacaoDaConta.ATIVA
            erroDaResposta(resposta).codigoOriginal == "user_not_found" -> SituacaoDaConta.APAGADA
            else -> SituacaoDaConta.DESCONHECIDA
        }
    } catch (erro: CancellationException) {
        throw erro
    } catch (_: Exception) {
        SituacaoDaConta.DESCONHECIDA
    }

    /** Monta a URL de uma RPC do Supabase: `/rest/v1/rpc/<nome>` (POST escreve, GET lê). */
    fun urlRpc(nome: String): String = urlCompleta("/rest/v1/rpc/$nome")

    /**
     * Monta a URL de uma Edge Function do Supabase: `/functions/v1/<nome>`. Usada por operações
     * que precisam de privilégio além do RLS do PostgREST — ex.: `excluir-conta` apaga a
     * credencial em `auth.users`, o que só a Edge Function pode fazer (RF25/RN15/UC16).
     */
    fun urlFunction(nome: String): String = urlCompleta("/functions/v1/$nome")

    /**
     * Decodifica a resposta em [T] se 2xx; se não, decodifica o envelope de erro PostgREST
     * e lança [ErroDaApi] com o `code` já mapeado para [CodigoErroAPI] (desconhecido vira
     * [CodigoErroAPI.DESCONHECIDO], nunca derruba o parse do envelope).
     */
    suspend inline fun <reified T> corpoOuErro(resposta: HttpResponse): T {
        if (resposta.status.isSuccess()) {
            return resposta.body()
        }
        throw erroDaResposta(resposta)
    }

    /**
     * Monta o [ErroDaApi] de uma resposta não 2xx. Nunca lança outra coisa: corpo vazio, HTML de proxy,
     * JSON sem `message` ou com `code` numérico (formato do Auth) viram um [ErroDaApi] decidido pelo status
     * HTTP, e quem chama (ViewModel) só precisa tratar [ErroDaApi]. [CancellationException] propaga.
     */
    suspend fun erroDaResposta(resposta: HttpResponse): ErroDaApi {
        val envelope = try {
            resposta.body<ErroPostgrestDto>()
        } catch (cancelamento: CancellationException) {
            throw cancelamento
        } catch (_: Exception) {
            ErroPostgrestDto()
        }
        val codigoCru = envelope.code ?: envelope.errorCode ?: ""
        val erro = ErroDaApi(
            codigo = mapearCodigo(codigoCru, resposta.status, envelope.errorCode),
            codigoOriginal = envelope.errorCode ?: codigoCru,
            detalhes = envelope.details,
            mensagemCrua = envelope.message ?: envelope.msg ?: "",
            statusHttp = resposta.status.value,
        )
        avisarTelemetria(erro, resposta)
        return erro
    }

    /**
     * Avisa o [RegistroDeErroDaApi] (L1-7d) com só o código, o nome da rota e a duração: nunca a URL, a query, o corpo nem o token. Código e rota
     * fora do formato `[a-z0-9_-]` não passam (viram `desconhecido` e `outro`), para um texto livre do servidor nunca chegar à telemetria. Quem
     * recebe o aviso não pode derrubar a chamada: qualquer falha dele é engolida.
     */
    private fun avisarTelemetria(erro: ErroDaApi, resposta: HttpResponse) {
        val registro = registroDeErros ?: return
        try {
            val codigo = erro.codigoOriginal.takeIf { FORMATO_SEGURO_DO_CODIGO.matches(it) } ?: "desconhecido"
            val rota = resposta.request.url.encodedPath.substringAfterLast('/').takeIf { FORMATO_SEGURO_DA_ROTA.matches(it) } ?: "outro"
            val milissegundos = (resposta.responseTime.timestamp - resposta.requestTime.timestamp).coerceAtLeast(0)
            registro.registrar(codigo, rota, milissegundos * 1_000_000)
        } catch (_: Exception) {
            // Telemetria nunca derruba a chamada.
        }
    }

    companion object {
        private val FORMATO_SEGURO_DO_CODIGO = Regex("^[a-z0-9_]{1,64}$")
        private val FORMATO_SEGURO_DA_ROTA = Regex("^[a-z0-9_-]{1,64}$")

        const val TIMEOUT_CONEXAO_MS = 10_000L
        const val TIMEOUT_REQUISICAO_MS = 15_000L
        const val TIMEOUT_SOCKET_MS = 30_000L
        const val MAX_TENTATIVAS_RETRY = 3
        const val RETRY_DELAY_MAXIMO_MS = 4_000L
        const val RETRY_JITTER_MS = 500L

        /** HTTP 502/503/504: falha transitória do servidor/proxy, não do pedido em si (RNF01). */
        val STATUS_TRANSITORIOS = setOf(
            HttpStatusCode.BadGateway.value,
            HttpStatusCode.ServiceUnavailable.value,
            HttpStatusCode.GatewayTimeout.value,
        )

        /** Respostas do Auth que dizem "este token não vale mais": só elas apagam a sessão. */
        val STATUS_DE_TOKEN_RECUSADO = setOf(
            HttpStatusCode.BadRequest.value,
            HttpStatusCode.Unauthorized.value,
            HttpStatusCode.Forbidden.value,
        )

        private const val CAMINHO_RENOVACAO = "/auth/v1/token?grant_type=refresh_token"

        val jsonFrila: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            // MEDIDO: kotlinx.serialization omite por padrão um campo cujo valor bate com o
            // default da data class (`encodeDefaults = false`). Vários DTOs de corpo de
            // requisição têm default só por conveniência no client (ex.: `plataforma =
            // "android"`, `tipo = "email"`), mas o contrato exige o campo presente
            // (`required: [token_fcm, plataforma]` em `/rpc/registrar_dispositivo`). Sem isto,
            // o corpo saía faltando um campo obrigatório sempre que o chamador usava o default.
            encodeDefaults = true
        }

        /**
         * Mapeia o `code` cru do envelope PostgREST para [CodigoErroAPI], reusando o próprio
         * serializer do enum (as mesmas anotações `@SerialName` de `:core:dominio`) em vez de
         * duplicar a tabela de nomes aqui. `PGRST301` (JWT expirado) não é snake_case do
         * domínio e não está no enum: tratado como não-autenticado, igual ao iOS
         * (`iOS/Sources/Dados/DecodificadorErroAPI.swift`).
         */
        fun mapearCodigo(codeCru: String, status: HttpStatusCode, errorCodeDoAuth: String? = null): CodigoErroAPI {
            val codigoAuth = errorCodeDoAuth ?: codeCru
            if (codigoAuth == "reauthentication_needed" || codigoAuth == "invalid_credentials") {
                return CodigoErroAPI.NAO_AUTENTICADO
            }
            if (codigoAuth == "weak_password" || codigoAuth == "same_password") {
                return CodigoErroAPI.CAMPO_INVALIDO
            }
            if (codigoAuth == "otp_disabled" || codigoAuth == "user_not_found") {
                return CodigoErroAPI.NAO_ENCONTRADO
            }
            if (codeCru == "PGRST301" || status == HttpStatusCode.Unauthorized) {
                return CodigoErroAPI.NAO_AUTENTICADO
            }
            val doDominio = try {
                jsonFrila.decodeFromString(CodigoErroAPI.serializer(), "\"$codeCru\"")
            } catch (_: SerializationException) {
                CodigoErroAPI.DESCONHECIDO
            }
            if (doDominio != CodigoErroAPI.DESCONHECIDO) return doDominio
            // O Auth (GoTrue) não usa os códigos do domínio: 429 e `over_*_rate_limit` são o mesmo limite do iOS.
            val limiteDoAuth = status.value == 429 || errorCodeDoAuth in CODIGOS_DE_LIMITE_DO_AUTH
            return if (limiteDoAuth) CodigoErroAPI.LIMITE_EXCEDIDO else CodigoErroAPI.DESCONHECIDO
        }

        private val CODIGOS_DE_LIMITE_DO_AUTH = setOf("over_email_send_rate_limit", "over_request_rate_limit")
    }
}

private fun Sessao.paraBearerTokens(): BearerTokens = BearerTokens(
    accessToken = accessToken,
    refreshToken = refreshToken,
)

/**
 * Falha de conectividade/timeout transitória (RNF01): nunca inclui [CancellationException] —
 * essa precisa propagar intacta para a coroutine ser cancelada normalmente, não virar erro de
 * rede. Tipos cobertos: timeout de conexão/socket/requisição, host inalcançável e falhas de IO
 * genéricas do engine (conexão caiu no meio, etc.).
 */
private fun Throwable.isFalhaTransitoriaDeRede(): Boolean = when (this) {
    is CancellationException -> false
    is ConnectTimeoutException,
    is SocketTimeoutException,
    is HttpRequestTimeoutException,
    is UnknownHostException,
    is IOException,
    -> true
    else -> false
}

/**
 * Classifica dúvida no envio seguindo a regra da web: prazo, conexão interrompida, 5xx sem código
 * e sucesso sem corpo (ou resposta ilegível) são dúvida; recusa com código do servidor (conhecido ou
 * não), 4xx e pedido que nem chegou a sair do aparelho (`sem_rede` antes do envio, erro de conexão/DNS) não.
 */
fun Throwable.foiRespostaPerdida(): Boolean = when (this) {
    is TimeoutCancellationException -> true
    is ErroDaApi -> foiRespostaPerdida
    is ConnectTimeoutException,
    is ConnectException,
    is NoRouteToHostException,
    is UnknownHostException,
    is SSLHandshakeException,
    is SSLPeerUnverifiedException,
    -> false
    is CancellationException -> false
    else -> true
}

private fun SessaoDto.paraSessao(vinculoId: String?): Sessao = Sessao(
    accessToken = accessToken,
    refreshToken = refreshToken,
    tokenType = tokenType,
    expiresIn = expiresIn,
    vinculoId = vinculoId,
)
