package br.com.frila.core.rede

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Em que está o pedido de um item. [dado] é o que a tela precisa para se mostrar de novo; [dono] é quem mandou, que já se
 * atualiza sozinho.
 */
class Envio(val situacao: Situacao, val dado: Any? = null, val dono: Any? = null) {
    enum class Situacao { EM_ANDAMENTO, FALHOU, ACEITO }
}

/**
 * Os pedidos da sessão, um por item. O pedido roda em [escopo], e não no da tela: sair dela não o corta, e quem volta ao item vê o
 * andamento ou a falha. "Na fila" não entra: quem sabe é a fila. Só em memória; sair da conta, trocar de conta ou a sessão expirar
 * esvazia ([limpar]).
 */
class EnviosDaSessao(
    private val escopo: CoroutineScope,
    /** Somado ao [escopo] em cada pedido. Só é lido ao enviar: criar o registro não toca a linha principal. */
    private val contextoDoPedido: () -> CoroutineContext = { EmptyCoroutineContext },
) {
    private val _envios = MutableStateFlow<Map<String, Envio>>(emptyMap())
    val envios: StateFlow<Map<String, Envio>> = _envios.asStateFlow()
    private var sessao = 0

    fun de(chave: String): Envio? = _envios.value[chave]

    /**
     * O item como está e cada novidade dele, com `null` quando ele sai sem nada a guardar. Termina quando não há mais pedido no ar:
     * quem acompanha não fica preso.
     */
    fun acompanhar(chave: String): Flow<Envio?> = flow {
        var visto = de(chave)
        emit(visto)
        while (visto?.situacao == Envio.Situacao.EM_ANDAMENTO) {
            val anterior = visto
            visto = envios.first { it[chave] !== anterior }[chave]
            emit(visto)
        }
    }

    /**
     * Manda o pedido de [chave]; com um no ar, não manda outro e devolve `null`. O [pedido] trata as próprias falhas e devolve o que
     * fica no registro, ou `null` para não ficar nada. A resposta que chega depois de [limpar] não entra.
     */
    fun enviar(chave: String, dono: Any, emAndamento: Any? = null, pedido: suspend () -> Envio?): Job? {
        val daSessao = synchronized(this) {
            if (de(chave)?.situacao == Envio.Situacao.EM_ANDAMENTO) return null
            _envios.value = _envios.value + (chave to Envio(Envio.Situacao.EM_ANDAMENTO, emAndamento, dono))
            sessao
        }
        return escopo.launch(contextoDoPedido()) {
            var fim: Envio? = null
            try {
                fim = pedido()
            } finally {
                terminar(daSessao, chave, fim?.let { Envio(it.situacao, it.dado, dono) })
            }
        }
    }

    @Synchronized private fun terminar(daSessao: Int, chave: String, fim: Envio?) {
        if (daSessao != sessao) return
        _envios.value = if (fim == null) _envios.value - chave else _envios.value + (chave to fim)
    }

    /** A pessoa já viu, ou o que foi lido superou. Um pedido no ar não se esquece. */
    @Synchronized fun esquecer(chave: String) {
        if (de(chave)?.situacao != Envio.Situacao.EM_ANDAMENTO) _envios.value = _envios.value - chave
    }

    @Synchronized fun limpar() {
        sessao++
        _envios.value = emptyMap()
    }
}
