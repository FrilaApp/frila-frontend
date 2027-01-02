package br.com.frila.core.rede

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Envio(val situacao: Situacao, val dado: Any? = null, val dono: Any? = null) {
    enum class Situacao { EM_ANDAMENTO, FALHOU, ACEITO }
}

/** Casca sem efeito: os nomes que os testes usam. */
class EnviosDaSessao(private val escopo: CoroutineScope) {
    val envios: StateFlow<Map<String, Envio>> = MutableStateFlow<Map<String, Envio>>(emptyMap()).asStateFlow()

    fun de(chave: String): Envio? = null

    fun enviar(chave: String, dono: Any, emAndamento: Any? = null, pedido: suspend () -> Envio?): Job? = null

    fun esquecer(chave: String) = Unit

    fun limpar() = Unit
}
