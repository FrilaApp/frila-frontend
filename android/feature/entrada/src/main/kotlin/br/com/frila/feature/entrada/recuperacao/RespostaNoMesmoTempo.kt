package br.com.frila.feature.entrada.recuperacao

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async

/** Em quanto tempo "Recuperar senha" responde, no pedido e no reenvio, como na web. */
internal const val TEMPO_DA_RESPOSTA_MS = 1_500L

/**
 * Faz o [pedido] e devolve a falha que chegou até o fim de [aguardar]; `null` se deu certo ou se ele ainda não terminou. O pedido
 * segue no escopo depois disso, e o que chegar tarde não muda a tela.
 */
internal suspend fun CoroutineScope.falhaNoTempoDaResposta(aguardar: suspend (Job) -> Unit, pedido: suspend () -> Unit): Exception? {
    val envio = async {
        try {
            pedido()
            null
        } catch (cancelado: CancellationException) {
            throw cancelado
        } catch (erro: Exception) {
            erro
        }
    }
    try {
        aguardar(envio)
    } catch (cancelado: CancellationException) {
        envio.cancel()
        throw cancelado
    }
    return if (envio.isCompleted) envio.await() else null
}
