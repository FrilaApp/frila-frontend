package br.com.frila.feature.suporte

import br.com.frila.core.rede.BloqueioDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Versão da frase da regra que a tela mostra. Muda só se a frase mudar. */
const val VERSAO_DA_REGRA_DO_BLOQUEIO = "2026-12-27"

/**
 * O aceite na tela de bloquear (`recursos.aceite_do_bloqueio`). [ligado] diz se a frase aparece; [bloquear] é o bloqueio de quem
 * a viu, com a versão dela. Desligada ou não lida, a tela e o pedido são os de sempre.
 */
class AceiteDoBloqueio(
    val ligado: suspend () -> Boolean,
    val bloquear: suspend (alvoTipo: String, alvoId: String) -> BloqueioDto,
)

private const val PRAZO_DO_RECURSO_MS = 2_000L

/** Leitura que falha ou demora vale como não lida: a tela traz telefones de emergência e não espera. */
internal suspend fun <T> noPrazo(leitura: suspend () -> T): T? = withTimeoutOrNull(PRAZO_DO_RECURSO_MS) {
    try {
        leitura()
    } catch (cancelamento: CancellationException) {
        throw cancelamento
    } catch (_: Exception) {
        null
    }
}
