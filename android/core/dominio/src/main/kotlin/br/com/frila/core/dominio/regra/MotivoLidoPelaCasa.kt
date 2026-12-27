package br.com.frila.core.dominio.regra

import java.text.Normalizer

private const val MOTIVO_ANTIGO_DE_SAUDE = "problema de saude"
private const val MOTIVO_NO_LUGAR = "Imprevisto pessoal"
private val ACENTOS = Regex("\\p{Mn}+")
private val INVISIVEIS = Regex("\\p{Cf}+")
private val ESPACOS = Regex("[\\s\\u00A0\\p{Zs}]+")

/**
 * A casa não vê dado de saúde: o motivo antigo "Problema de saúde", com maiúsculas, acentos ou espaços extras, vira "Imprevisto pessoal",
 * sem o detalhe que vinha depois dos dois-pontos. Os outros motivos passam iguais (iOS: `CancelamentoDaPosicao.semDadoDeSaude`).
 */
fun motivoSemDadoDeSaude(motivo: String?): String? {
    val visivel = semMarcaDeTexto(motivo) ?: return null
    val comparavel = Normalizer.normalize(visivel, Normalizer.Form.NFD)
        .replace(ACENTOS, "")
        .replace(INVISIVEIS, "")
        .replace(ESPACOS, " ")
        .trim()
        .lowercase()
    return if (comparavel.startsWith(MOTIVO_ANTIGO_DE_SAUDE)) MOTIVO_NO_LUGAR else visivel
}
