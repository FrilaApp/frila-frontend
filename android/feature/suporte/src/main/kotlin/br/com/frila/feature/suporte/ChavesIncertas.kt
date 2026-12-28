package br.com.frila.feature.suporte

/** Versão da frase da regra que a tela mostra no bloqueio. Muda só se a frase mudar. */
const val VERSAO_DA_REGRA_DO_BLOQUEIO = "2026-12-27"

/**
 * As chaves das denúncias sem resposta, guardadas por conta: sobrevivem ao app fechado, e repetir o mesmo pedido não abre outro
 * protocolo. Guarda só o resumo (SHA-256) do pedido e a chave, nunca o relato nem a imagem.
 */
interface ChavesIncertas {
    fun chave(resumo: String): String?
    fun guardar(resumo: String, chave: String)
    fun esquecer(resumo: String)

    /** O servidor confirmou: a chave não vale de novo, mesmo que apagar falhe. */
    fun confirmar(resumo: String, chave: String) = esquecer(resumo)

    /** Se o servidor já confirmou esta chave com o app aberto, mesmo que por outra tela. */
    fun confirmada(chave: String): Boolean = false

    object Nenhuma : ChavesIncertas {
        override fun chave(resumo: String): String? = null
        override fun guardar(resumo: String, chave: String) = Unit
        override fun esquecer(resumo: String) = Unit
    }
}
