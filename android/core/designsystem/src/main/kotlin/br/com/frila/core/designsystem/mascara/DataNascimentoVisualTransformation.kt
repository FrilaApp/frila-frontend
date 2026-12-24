package br.com.frila.core.designsystem.mascara

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * VisualTransformation para formatação visual de data de nascimento (dd/mm/aaaa).
 * Mantém a entrada de texto bruta (somente dígitos) intocada e mapeia as posições
 * do cursor bidirecionalmente sem saltos ou colisões.
 */
class DataNascimentoVisualTransformation : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val digitos = text.text.filter { it in '0'..'9' }.take(8)

        val out = buildString {
            for (i in digitos.indices) {
                append(digitos[i])
                if ((i == 1 || i == 3) && i != digitos.lastIndex) {
                    append('/')
                }
            }
        }

        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val clamped = offset.coerceIn(0, digitos.length)
                return when {
                    clamped <= 2 -> clamped
                    clamped <= 4 -> (clamped + 1).coerceAtMost(out.length)
                    else -> (clamped + 2).coerceAtMost(out.length)
                }
            }

            override fun transformedToOriginal(offset: Int): Int {
                val clamped = offset.coerceIn(0, out.length)
                return when {
                    clamped <= 2 -> clamped
                    clamped <= 5 -> (clamped - 1).coerceAtLeast(2)
                    else -> (clamped - 2).coerceAtLeast(4)
                }.coerceIn(0, digitos.length)
            }
        }

        return TransformedText(AnnotatedString(out), offsetMapping)
    }
}
