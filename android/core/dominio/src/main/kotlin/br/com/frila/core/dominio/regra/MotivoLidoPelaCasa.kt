package br.com.frila.core.dominio.regra

import java.text.Normalizer

private const val MOTIVO_ANTIGO_DE_SAUDE = "problema de saude"
private const val MOTIVO_NO_LUGAR = "Imprevisto pessoal"
private val ACENTOS = Regex("\\p{Mn}+")

/**
 * A casa não vê dado de saúde: o motivo antigo "Problema de saúde", com maiúsculas e acentos ou sem, vira "Imprevisto pessoal", sem o
 * detalhe que vinha depois dos dois-pontos. Os outros motivos passam iguais (iOS: `CancelamentoDaPosicao.semDadoDeSaude`).
 */
fun motivoSemDadoDeSaude(motivo: String?): String? {
    val visivel = semMarcaDeTexto(motivo) ?: return null
    val comparavel = Normalizer.normalize(visivel.trim(), Normalizer.Form.NFD).replace(ACENTOS, "").lowercase()
    return if (comparavel.startsWith(MOTIVO_ANTIGO_DE_SAUDE)) MOTIVO_NO_LUGAR else visivel
}
