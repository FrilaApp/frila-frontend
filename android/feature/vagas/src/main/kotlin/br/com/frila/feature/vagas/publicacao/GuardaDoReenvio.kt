package br.com.frila.feature.vagas.publicacao

import java.time.Instant

/** O pedido com resultado incerto de cada item, guardado acima da tela. */
open class GuardaDoReenvio<T : Any> {
    /** O que está guardado para o item e a geração de agora, lidos juntos. */
    fun abrir(item: String): Pair<T?, Int> = null to 0

    /** Guarda [valor], ou tira o item se nulo; só na geração em que a tela nasceu. */
    fun manter(item: String, valor: T?, geracao: Int) {}

    fun limpar() {}
}

/** A publicação de cada casa, com o corpo e a `chave`. */
class GuardaDaPublicacao : GuardaDoReenvio<EstadoPublicarVaga>()

/** A `chave` e o horário de uma republicação, e o que a tela dizia. */
class RepublicacaoPendente(val chave: String, val inicio: Instant, val fim: Instant, val mensagem: String)

/** A republicação de cada vaga. */
class GuardaDaRepublicacao : GuardaDoReenvio<RepublicacaoPendente>()
