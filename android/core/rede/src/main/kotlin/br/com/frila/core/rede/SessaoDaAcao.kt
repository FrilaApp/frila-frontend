package br.com.frila.core.rede

import br.com.frila.core.seguranca.Sessao
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/**
 * De quem é um toque: a conta (`sub`) e a sessão (`session_id`) da credencial, lidas do mesmo token. A renovação mantém as
 * duas; cada entrada no app abre outra sessão, mesmo com a mesma conta.
 */
data class SessaoDaAcao(val conta: String, val sessao: String)

/** De quem a credencial diz que é; `null` enquanto ela não diz. Não confere a assinatura. */
fun sessaoDaAcao(sessao: Sessao?): SessaoDaAcao? = sessaoDoToken(sessao?.accessToken)

internal fun sessaoDoToken(token: String?): SessaoDaAcao? {
    val conta = contaDoToken(token) ?: return null
    val sessao = textoDoToken(token, "session_id") ?: return null
    return SessaoDaAcao(conta, sessao)
}

/** O que o cliente exige da credencial nos pedidos de uma ação. [sessao] nula: basta a conta (o reenvio da fila). */
internal class ExigenciaDaAcao(private val conta: String, private val sessao: String?) : AbstractCoroutineContextElement(Chave) {
    companion object Chave : CoroutineContext.Key<ExigenciaDaAcao>

    /**
     * [tokens] são os que vão no pedido. O toque sai com a conta e a sessão dele; o reenvio, com a conta dele. Os dois
     * saem com credencial.
     */
    fun aceita(tokens: List<String>): Boolean =
        tokens.isNotEmpty() && tokens.all {
            if (sessao == null) contaDoToken(it) == conta else sessaoDoToken(it) == SessaoDaAcao(conta, sessao)
        }
}

/** Roda [bloco] como ação de um toque: os pedidos dele só saem com a credencial dessa conta e dessa sessão. */
suspend fun <T> comoAcaoDe(sessao: SessaoDaAcao, bloco: suspend () -> T): T =
    withContext(ExigenciaDaAcao(sessao.conta, sessao.sessao)) { bloco() }

/** Roda [bloco] como reenvio de uma ação guardada: ela é da [conta], em qualquer sessão dela. */
suspend fun <T> comoReenvioDe(conta: String, bloco: suspend () -> T): T = withContext(ExigenciaDaAcao(conta, null)) { bloco() }

/**
 * O retrato de um toque, colhido antes de qualquer espera: com quem ele é enviado, guardado na fila e o que a resposta
 * ainda pode mudar. Uma tela montada sem sessão configurada não exige nada.
 */
class PedidoDaSessao private constructor(
    private val sessao: SessaoDaAcao?,
    /** A geração da fila no toque: quem grava nela grava nessa geração. */
    val geracaoDaFila: Long?,
    private val atual: (() -> SessaoDaAcao?)?,
) {
    /** A conta do toque; nula na tela que não exige sessão. */
    val conta: String? get() = sessao?.conta

    /** A sessão do aparelho ainda é a do toque? */
    fun aindaVale(): Boolean = atual == null || atual.invoke() == sessao

    suspend fun <T> enviar(bloco: suspend () -> T): T = if (sessao == null) bloco() else comoAcaoDe(sessao, bloco)

    /**
     * O que a tela diz quando o toque falha e o motivo é a sessão: ele não valeu, e pode ser dado de novo. Nulo: a falha é
     * outra, e a tela a trata como as demais. A decisão é só daqui.
     */
    fun avisoDeSessao(erro: Throwable): String? = SEM_SESSAO.takeIf { erro is SessaoMudou || !aindaVale() }

    companion object {
        const val SEM_SESSAO = "Não deu para conferir sua sessão. Tente de novo."

        /** O retrato do toque; `null` enquanto a sessão, quando exigida, não é conhecida. */
        fun colher(atual: (() -> SessaoDaAcao?)?, fila: FilaDeAcoes?): PedidoDaSessao? {
            // A geração da fila é colhida antes da sessão.
            val geracao = fila?.geracao()
            if (atual == null) return PedidoDaSessao(null, geracao, null)
            return atual()?.let { PedidoDaSessao(it, geracao, atual) }
        }
    }
}
