package br.com.frila.feature.turnos.pagamento

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * O que o servidor já respondeu sobre haver pagamento em cada posição ou candidatura, guardado enquanto a tela está aberta: um cartão que sai da
 * área visível e volta não pergunta de novo. Usada só na thread principal.
 */
class MemoriaDoPagamento internal constructor(private val escopo: CoroutineScope, comPagamento: List<String> = emptyList()) {
    /** Chave perguntada para a posição com pagamento; vazio é "não há". */
    private val respostas = mutableStateMapOf<String, String>().apply { comPagamento.chunked(2).forEach { put(it[0], it[1]) } }
    private val nomes = mutableStateMapOf<String, String>()
    private val pedidos = mutableMapOf<String, Job>()

    internal fun nome(chave: String): String? = nomes[chave]

    internal fun anotarNome(chave: String, nome: String?) {
        if (nome == null) nomes.remove(chave) else nomes[chave] = nome
    }

    /** Muda quando as respostas deixam de valer: os cartões na tela perguntam de novo. */
    internal var versao by mutableIntStateOf(0)
        private set

    /** Pares chave e posição, para sobreviver à recriação da tela. */
    internal val comPagamento: List<String>
        get() = respostas.filterValues { it.isNotEmpty() }.flatMap { listOf(it.key, it.value) }

    internal fun posicao(chave: String): String? = respostas[chave]?.ifEmpty { null }

    /** Uma pergunta por chave. A falha ([ler] nulo) não é resposta: não muda a linha, e a próxima aparição pergunta de novo. */
    internal fun perguntar(chave: String, ler: suspend () -> String?) {
        if (chave in pedidos) return
        val pedido = escopo.launch(start = CoroutineStart.LAZY) {
            val resposta = ler()
            ensureActive()
            if (resposta == null) pedidos.remove(chave) else respostas[chave] = resposta
        }
        pedidos[chave] = pedido
        pedido.start()
    }

    /** As respostas deixam de valer, mas a linha que está na tela fica até a nova resposta chegar. */
    internal fun esquecer() {
        pedidos.values.forEach { it.cancel() }
        pedidos.clear()
        versao++
    }
}

private class UltimaVista(var releitura: Int, var pausou: Boolean = false)

/** Dura o que a tela durar. Esquece quando [releitura] muda (a lista foi relida) e na volta do segundo plano. */
@Composable
fun lembrarMemoriaDoPagamento(releitura: Int = 0): MemoriaDoPagamento {
    val escopo = rememberCoroutineScope()
    val memoria = rememberSaveable(
        saver = listSaver<MemoriaDoPagamento, String>(save = { it.comPagamento }, restore = { MemoriaDoPagamento(escopo, it) }),
    ) { MemoriaDoPagamento(escopo) }
    val visto = remember { UltimaVista(releitura) }
    LaunchedEffect(releitura) {
        if (visto.releitura != releitura) memoria.esquecer()
        visto.releitura = releitura
    }
    LifecycleResumeEffect(memoria) {
        if (visto.pausou) memoria.esquecer()
        visto.pausou = false
        onPauseOrDispose { visto.pausou = true }
    }
    return memoria
}
