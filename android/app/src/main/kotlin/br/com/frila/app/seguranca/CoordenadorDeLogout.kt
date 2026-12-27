package br.com.frila.app.seguranca

import android.content.Context
import br.com.frila.app.SessaoComCacheVagas
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.ServicoDispositivo
import br.com.frila.core.rede.contaDaSessaoParaTelemetria
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.perfil.CompressorDeFotoPerfil
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Resultado estruturado da execução da limpeza segura de logout (Cartão 101 / LGPD).
 */
data class ResultadoLimpezaLogout(
    val sessaoVazia: Boolean,
    val arquivosDeImagemRemovidos: Int,
    val corrotinasCanceladas: Boolean,
    val clienteKtorRecriado: Boolean,
)

/**
 * Coordenador central de limpeza segura de dados em logout e encerramento de sessão (Cartão 101).
 *
 * Em conformidade com a LGPD (minimização e descarte de dados sensíveis) e segurança RN15:
 * 1. Sessão vazia: limpa credenciais, tokens de acesso/refresh, flag de biometria e cache de vagas da conta.
 * 2. Cache de imagens limpo: expurga arquivos em cache (fotos temporárias de ocorrências,
 *    relatórios PDF) e avatares persistidos no armazenamento privado da conta que saiu.
 * 3. Corrotinas canceladas: interrompe corrotinas ativas em segundo plano da sessão para impedir
 *    requisições fantasmas ou vazamento de tarefas assíncronas.
 * 4. Cliente Ktor recriado: fecha o cliente HTTP anterior e reinstancia um cliente novo,
 *    descartando caches em memória do plugin Auth e conexões abertas.
 */
class CoordenadorDeLogout(
    private val armazenamentoDeSessao: ArmazenamentoDeSessao,
    private val diretorioCache: File? = null,
    private val diretorioArquivos: File? = null,
    private val escopoDeCorrotinas: CoroutineScope? = null,
    private val gestorClienteKtor: GestorClienteKtor? = null,
    private val servicoDispositivo: ServicoDispositivo? = null,
    /** Token FCM atual do aparelho; `null` (ou sem provedor) pula a chamada remota, como no iOS. */
    private val provedorDeTokenFcm: (suspend () -> String?)? = null,
    private val tempoMaximoRemocaoMs: Long = TEMPO_MAXIMO_REMOCAO_PADRAO_MS,
    /** Escopo de aplicação para as tentativas remotas após a limpeza local. */
    private val escopoDaRemocao: CoroutineScope? = null,
    /** Só o motivo, nunca o token nem a sessão (o app manda ao Log). */
    private val registrarFalha: (String) -> Unit = {},
) : ArmazenamentoDeSessao by armazenamentoDeSessao {

    /** Construtor para uso em ambiente Android real a partir de [Context]. */
    constructor(
        armazenamentoDeSessao: ArmazenamentoDeSessao,
        contexto: Context,
        escopoDeCorrotinas: CoroutineScope? = null,
        gestorClienteKtor: GestorClienteKtor? = null,
        servicoDispositivo: ServicoDispositivo? = null,
        provedorDeTokenFcm: (suspend () -> String?)? = null,
        tempoMaximoRemocaoMs: Long = TEMPO_MAXIMO_REMOCAO_PADRAO_MS,
        escopoDaRemocao: CoroutineScope? = null,
        registrarFalha: (String) -> Unit = {},
    ) : this(
        armazenamentoDeSessao = armazenamentoDeSessao,
        diretorioCache = contexto.cacheDir,
        diretorioArquivos = contexto.filesDir,
        escopoDeCorrotinas = escopoDeCorrotinas,
        gestorClienteKtor = gestorClienteKtor,
        servicoDispositivo = servicoDispositivo,
        provedorDeTokenFcm = provedorDeTokenFcm,
        tempoMaximoRemocaoMs = tempoMaximoRemocaoMs,
        escopoDaRemocao = escopoDaRemocao,
        registrarFalha = registrarFalha,
    )

    /**
     * Intercepta a limpeza de sessão delegada para garantir a execução coordenada
     * de todos os expurgos seguros locais (RN15 / LGPD). Mantém o desligamento do push para as demais
     * saídas locais. O Sair explícito também pede revogação no Auth, via [sairDaConta].
     */
    override fun limparSessao() {
        val tokenDeAcesso = armazenamentoDeSessao.obterSessao()?.accessToken
        deslogar()
        if (tokenDeAcesso != null) encerrarRemotoEmSegundoPlano(tokenDeAcesso)
    }

    /**
     * Limpa o aparelho antes da rede. Pede uma vez o desligamento do push e a revogação desta sessão.
     * Offline ou falha remota deixam a revogação sem confirmação. Sem fila, refresh ou persistência de credenciais.
     */
    fun sairDaConta() {
        val sessao = when (val armazenamento = armazenamentoDeSessao) {
            is SessaoComCacheVagas -> armazenamento.retirarSessao()
            else -> armazenamento.obterSessao()?.takeIf { armazenamento.limparSeRefreshTokenIgual(it.refreshToken) }
        } ?: return
        completarSeAindaSemSessao()
        encerrarRemotoEmSegundoPlano(sessao.accessToken, encerrarNoAuth = true)
    }

    /**
     * Sair condicional: só encerra se a sessão guardada ainda tem o refresh token [esperado], e então passa pela mesma
     * limpeza completa do [limparSessao] ([deslogar]). Se a sessão mudou (outra conta entrou), não apaga nem limpa nada.
     *
     * Não é o caminho da renovação recusada em produção: o cliente apaga pelo `SessaoComCacheVagas` e avisa
     * [encerrarAposRecusa] (#793). Os dois completam a limpeza fora do lock do armazenamento, então conferem antes que
     * nenhuma conta entrou depois do apagar ([completarSeAindaSemSessao]).
     */
    override fun limparSeRefreshTokenIgual(esperado: String): Boolean {
        val tokenDeAcesso = armazenamentoDeSessao.obterSessao()?.accessToken
        if (!armazenamentoDeSessao.limparSeRefreshTokenIgual(esperado)) return false
        completarSeAindaSemSessao()
        if (tokenDeAcesso != null) encerrarRemotoEmSegundoPlano(tokenDeAcesso)
        return true
    }

    /**
     * A saída depois de excluir [conta]: a mesma limpeza do [limparSessao], só se a sessão guardada ainda é dela. Se outra
     * conta entrou com o pedido no ar, nada dela é apagado (paridade com `SaidaDaConta.sair(contaExcluida:)` do iOS).
     * Comparar e apagar é uma operação só do armazenamento; se o token da mesma conta foi renovado no meio, tenta de novo.
     */
    fun encerrarContaExcluida(conta: String) {
        repeat(TENTATIVAS_DE_ENCERRAR) {
            val sessao = armazenamentoDeSessao.obterSessao() ?: return
            if (contaDaSessaoParaTelemetria(sessao) != conta) return
            if (limparSeRefreshTokenIgual(sessao.refreshToken)) return
        }
        registrarFalha("a sessão da conta excluída não saiu do aparelho")
    }

    private fun encerrarRemotoEmSegundoPlano(tokenDeAcesso: String, encerrarNoAuth: Boolean = false) {
        val escopo = escopoDaRemocao ?: return
        escopo.launch {
            val servico = servicoDispositivo
            val provedor = provedorDeTokenFcm
            if (servico != null && provedor != null) {
                tentarRemoto("remover_dispositivo") {
                    val tokenFcm = provedor()
                    if (!tokenFcm.isNullOrBlank()) servico.removerDispositivo(tokenFcm, tokenDeAcesso)
                }
            }
            if (encerrarNoAuth && gestorClienteKtor != null) {
                tentarRemoto("logout no Auth") {
                    val status = gestorClienteKtor.clienteAtual.encerrarSessaoAtual(tokenDeAcesso)
                    if (!status.isSuccess()) registrarFalha("logout no Auth respondeu HTTP ${status.value}")
                }
            }
        }
    }

    private suspend fun tentarRemoto(operacao: String, executar: suspend () -> Unit) {
        try {
            withTimeout(tempoMaximoRemocaoMs) { executar() }
        } catch (_: TimeoutCancellationException) {
            registrarFalha("$operacao passou do prazo de ${tempoMaximoRemocaoMs / 1000} s")
        } catch (cancelado: CancellationException) {
            throw cancelado
        } catch (erro: Exception) {
            registrarFalha("$operacao falhou: ${erro::class.simpleName}")
        }
    }

    /**
     * Logout completo: tenta `remover_dispositivo` com a sessão ainda válida e só então limpa
     * tudo (cartão 0G88x7YT, RN15). A chamada remota é só uma tentativa: falha de rede, erro da API,
     * exceção do provedor do token ou estouro de [tempoMaximoRemocaoMs] nunca impedem
     * [deslogar]. Roda em [NonCancellable] para que o cancelamento de quem chamou também não
     * deixe a sessão de pé.
     */
    suspend fun deslogarRemovendoDispositivo(): ResultadoLimpezaLogout = withContext(NonCancellable) {
        tentarRemoverDispositivo()
        deslogar()
    }

    private suspend fun tentarRemoverDispositivo() {
        val servico = servicoDispositivo ?: return
        val provedor = provedorDeTokenFcm ?: return
        withTimeoutOrNull(tempoMaximoRemocaoMs) {
            runCatching {
                val token = provedor()
                if (!token.isNullOrBlank()) servico.removerDispositivo(token)
            }
        }
    }

    /**
     * Executa a limpeza segura de todos os dados locais da conta.
     */
    fun deslogar(): ResultadoLimpezaLogout {
        // 1. Sessão vazia: limpa tokens, biometria e cache de vagas
        armazenamentoDeSessao.limparSessao()
        return completarLimpezaDoLogout()
    }

    /**
     * #793: o Auth recusou o refresh e o cliente já tirou a sessão do armazenamento. Completa a limpeza do Sair (cache de imagens,
     * corrotinas da sessão, cliente novo). Sem `remover_dispositivo`: o token de acesso que o pediria já foi recusado.
     */
    fun encerrarAposRecusa(): ResultadoLimpezaLogout? = completarSeAindaSemSessao()

    /**
     * A limpeza depois de um apagar condicional roda fora do lock do armazenamento. Se outra conta entrou nesse meio, o que
     * está no aparelho (cache, corrotinas, cliente) já é dela: não limpa nada e devolve `null`. Resta a janela entre esta
     * leitura e a limpeza, que só um lock comum com o login fecharia.
     */
    private fun completarSeAindaSemSessao(): ResultadoLimpezaLogout? =
        if (armazenamentoDeSessao.obterSessao() != null) null else completarLimpezaDoLogout()

    /** Passos 2 a 4 do [deslogar], depois que a sessão já saiu do armazenamento. */
    private fun completarLimpezaDoLogout(): ResultadoLimpezaLogout {
        // 2. Cache de imagens limpo: expurga arquivos de imagem/temporários
        val arquivosRemovidos = limparCacheDeImagens()

        // 3. Corrotinas canceladas: cancela todas as corrotinas filhas ativas no escopo da sessão
        val corrotinasCanceladas = cancelarCorrotinasEmSegundoPlano()

        // 4. Cliente Ktor recriado: fecha o cliente antigo e cria nova instância
        val novoCliente = gestorClienteKtor?.recriar()

        return ResultadoLimpezaLogout(
            sessaoVazia = !armazenamentoDeSessao.estaAutenticado() && armazenamentoDeSessao.obterSessao() == null,
            arquivosDeImagemRemovidos = arquivosRemovidos,
            corrotinasCanceladas = corrotinasCanceladas,
            clienteKtorRecriado = novoCliente != null && !novoCliente.estaFechado,
        )
    }

    /**
     * Remove todos os arquivos e diretórios de [diretorioCache] e os avatares/temporários de [diretorioArquivos].
     * Preserva arquivos não relacionados a imagens (como preferências do DataStore).
     */
    fun limparCacheDeImagens(): Int {
        var removidos = 0
        diretorioCache?.listFiles()?.forEach { arquivo ->
            if (arquivo.deleteRecursively()) {
                removidos++
            }
        }
        diretorioArquivos?.let(CompressorDeFotoPerfil::pastasDaFoto).orEmpty().flatMap { pasta ->
            pasta.listFiles { arquivo ->
                arquivo.name.startsWith(CompressorDeFotoPerfil.PREFIXO_ARQUIVO_AVATAR) ||
                    arquivo.name.endsWith(".tmp") ||
                    arquivo.name.startsWith("avatar_")
            }.orEmpty().asList()
        }.forEach { arquivo ->
            // Que não pôde ser apagado é esvaziado (descartar): a foto de quem saiu não pode seguir legível para a próxima conta.
            if (CompressorDeFotoPerfil.descartar(arquivo)) {
                removidos++
            }
        }
        return removidos
    }

    /**
     * Cancela todas as corrotinas filhas ativas em segundo plano. Devolve `false` quando não há
     * escopo configurado: nada foi cancelado e o resultado não pode afirmar o contrário.
     */
    fun cancelarCorrotinasEmSegundoPlano(): Boolean {
        val contexto = escopoDeCorrotinas?.coroutineContext ?: return false
        contexto.cancelChildren()
        return true
    }

    private companion object {
        const val TEMPO_MAXIMO_REMOCAO_PADRAO_MS = 5_000L
        const val TENTATIVAS_DE_ENCERRAR = 3
    }
}
