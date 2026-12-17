package br.com.frila.feature.entrada.senha

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import br.com.frila.core.rede.DocumentoLogin

/** Só mascara documentos completos sem pontuação; e-mails e entradas parciais permanecem editáveis. */
internal object DocumentoVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val original = text.text
        if (!DocumentoLogin.formatoValido(original) || DocumentoLogin.normalizar(original) != original.uppercase()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val mascara = DocumentoLogin.mascarar(original)
        val posicoes = mascara.indices.filter { mascara[it] !in ".-/" }
        return TransformedText(AnnotatedString(mascara), object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                if (offset == original.length) mascara.length else posicoes[offset]

            override fun transformedToOriginal(offset: Int): Int = posicoes.count { it < offset }
        })
    }
}
