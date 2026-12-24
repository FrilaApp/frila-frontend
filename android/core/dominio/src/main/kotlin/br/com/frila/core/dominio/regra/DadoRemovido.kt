package br.com.frila.core.dominio.regra

/** O que a tela diz no lugar do dado que o servidor removeu, como na web. Não diz de quem era a conta: pode ser só de quem publicou. */
object TextosDadoRemovido {
    const val ENDERECO = "Endereço removido, por exclusão de conta"
    const val NOME = "Nome removido, por exclusão de conta"
    const val NOME_PELA_MODERACAO = "Nome removido pela moderação"
}

/** O que o servidor grava no lugar do endereço, de quem recebe e dos textos da vaga quando uma conta é excluída. Não é texto para a tela. */
private const val MARCA = "[removido por exclusão de conta]"

/** A moderação só grava a dela em quem recebe. */
private const val MARCA_DA_MODERACAO = "[removido pela moderação]"

/** O dado foi removido por exclusão de conta: não há o que abrir no mapa nem copiar. */
fun foiRemovido(texto: String?): Boolean = texto?.trim() == MARCA

/** Tira a marca dos textos livres (traje, observações): `null` quando o dado foi removido ou não veio. */
fun semMarca(texto: String?): String? = texto?.takeUnless(::foiRemovido)

fun enderecoNaTela(local: String): String = semMarca(local) ?: TextosDadoRemovido.ENDERECO

/**
 * "SQN 108, Asa Norte". Com o endereço removido, ou ainda não liberado (o servidor manda uma frase no lugar), a região segue depois de um
 * ponto: não é a continuação de um endereço.
 */
fun enderecoComRegiao(local: String, regiao: String, liberado: Boolean = true): String =
    if (foiRemovido(local) || !liberado) "${enderecoNaTela(local)} · $regiao" else "$local, $regiao"

fun nomeNaTela(nome: String): String = when (nome.trim()) {
    MARCA -> TextosDadoRemovido.NOME
    MARCA_DA_MODERACAO -> TextosDadoRemovido.NOME_PELA_MODERACAO
    else -> nome
}
