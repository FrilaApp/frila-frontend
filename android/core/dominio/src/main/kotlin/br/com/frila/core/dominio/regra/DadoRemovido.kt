package br.com.frila.core.dominio.regra

/** O que a tela diz no lugar do dado que o servidor removeu, como na web. Não diz de quem era a conta: pode ser só de quem publicou. */
object TextosDadoRemovido {
    const val ENDERECO = "Endereço removido, por exclusão de conta"
    const val NOME = "Nome removido, por exclusão de conta"
    const val NOME_PELA_MODERACAO = "Nome removido pela moderação"
    const val ENDERECO_PELO_PRAZO = "Endereço removido pelo fim do prazo de guarda"
    const val NOME_PELO_PRAZO = "Nome removido pelo fim do prazo de guarda"
}

/** O que o servidor grava no lugar do endereço, de quem recebe e dos textos da vaga quando uma conta é excluída. Não é texto para a tela. */
private const val MARCA = "[removido por exclusão de conta]"

/** A moderação só grava a dela em quem recebe. */
private const val MARCA_DA_MODERACAO = "[removido pela moderação]"

/** O fim do prazo de guarda: vai no endereço e em quem recebe; dos textos livres não sobra nada. */
private const val MARCA_DO_PRAZO = "Expurgado (LGPD)"

private val MARCAS_DE_TEXTO = setOf(MARCA, MARCA_DA_MODERACAO, MARCA_DO_PRAZO)

/** O dado foi removido por exclusão de conta ou pelo fim do prazo de guarda: não há o que abrir no mapa nem copiar. */
fun foiRemovido(texto: String?): Boolean = texto?.trim().let { it == MARCA || it == MARCA_DO_PRAZO }

/** Turno sem endereço. */
fun enderecoNaoAparece(local: String?): Boolean = local == MARCA

/** Tira a marca dos textos livres (traje, observações): `null` quando o dado foi removido ou não veio. */
fun semMarca(texto: String?): String? = texto?.takeUnless(::foiRemovido)

/** Tira as três marcas internas (`exclusão`, `moderação`, `LGPD`) de textos livres como o motivo da desistência. */
fun semMarcaDeTexto(texto: String?): String? = texto?.takeUnless { it.trim() in MARCAS_DE_TEXTO }

fun enderecoNaTela(local: String): String = when (local.trim()) {
    MARCA -> TextosDadoRemovido.ENDERECO
    MARCA_DO_PRAZO -> TextosDadoRemovido.ENDERECO_PELO_PRAZO
    else -> local
}

/**
 * "SQN 108, Asa Norte". Com o endereço removido, ou ainda não liberado (o servidor manda uma frase no lugar), a região segue depois de um
 * ponto: não é a continuação de um endereço.
 */
fun enderecoComRegiao(local: String, regiao: String, liberado: Boolean = true): String =
    if (foiRemovido(local) || !liberado) "${enderecoNaTela(local)} · $regiao" else "$local, $regiao"

fun nomeNaTela(nome: String): String = when (nome.trim()) {
    MARCA -> TextosDadoRemovido.NOME
    MARCA_DA_MODERACAO -> TextosDadoRemovido.NOME_PELA_MODERACAO
    MARCA_DO_PRAZO -> TextosDadoRemovido.NOME_PELO_PRAZO
    else -> nome
}
