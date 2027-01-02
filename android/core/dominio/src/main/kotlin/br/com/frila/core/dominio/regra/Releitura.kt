package br.com.frila.core.dominio.regra

/**
 * A regra das telas de editar quando releem o servidor, campo a campo: o que a pessoa mudou desde a última leitura fica; o
 * que ela não tocou acompanha o servidor.
 */
fun <T> naReleitura(naTela: T, lidoAntes: T, lidoAgora: T): T = if (naTela == lidoAntes) lidoAgora else naTela
