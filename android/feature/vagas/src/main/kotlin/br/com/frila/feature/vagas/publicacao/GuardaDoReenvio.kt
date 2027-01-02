package br.com.frila.feature.vagas.publicacao

import java.time.Instant

/**
 * O pedido com resultado incerto de cada item, guardado acima da tela, como a `GuardaDaEscala`: voltar e tentar de novo manda a mesma
 * `chave`. Não reenvia sozinho. O logout, a troca e a expiração da sessão esvaziam, e a tela que nasceu antes não devolve nada.
 */
open class GuardaDoReenvio<T : Any> {
    private val porItem = HashMap<String, T>()
    private var geracaoAtual = 0

    /** O que está guardado para o item e a geração de agora, lidos juntos. */
    fun abrir(item: String): Pair<T?, Int> = synchronized(this) { porItem[item] to geracaoAtual }

    /** Guarda [valor]; só na geração em que a tela nasceu. */
    fun manter(item: String, valor: T, geracao: Int) {
        synchronized(this) {
            if (geracao == geracaoAtual) porItem[item] = valor
        }
    }

    /** Tira o item só se o guardado for o de quem pede ([daTela]): uma segunda tela do mesmo item não apaga a chave da outra. */
    fun tirar(item: String, geracao: Int, daTela: (T) -> Boolean) {
        synchronized(this) {
            if (geracao == geracaoAtual && porItem[item]?.let(daTela) == true) porItem.remove(item)
        }
    }

    fun limpar() {
        synchronized(this) {
            porItem.clear()
            geracaoAtual++
        }
    }
}

/** A publicação de cada casa, com o corpo e a `chave`. */
class GuardaDaPublicacao : GuardaDoReenvio<EstadoPublicarVaga>()

/** A `chave` e o horário de uma republicação, e o que a tela dizia. */
class RepublicacaoPendente(val chave: String, val inicio: Instant, val fim: Instant, val mensagem: String)

/** A republicação de cada vaga. */
class GuardaDaRepublicacao : GuardaDoReenvio<RepublicacaoPendente>()
