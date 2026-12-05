package br.com.frila.core.designsystem.mascara

import androidx.compose.ui.text.AnnotatedString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MascaraVisualTransformationTest {

    private val cpfTransformation = CpfVisualTransformation()

    @Test
    fun `CpfVisualTransformation formata 11 digitos corretamente`() {
        val transformed = cpfTransformation.filter(AnnotatedString("12345678901"))
        assertEquals("123.456.789-01", transformed.text.text)
    }

    @Test
    fun `CpfVisualTransformation mapeia offsets progressivamente sem estourar limites`() {
        val raw = "12345678901"
        val transformed = cpfTransformation.filter(AnnotatedString(raw))
        val mapper = transformed.offsetMapping

        // Início
        assertEquals(0, mapper.originalToTransformed(0))
        assertEquals(0, mapper.transformedToOriginal(0))

        // Primeiro bloco (123.)
        assertEquals(3, mapper.originalToTransformed(3))
        // Posição final
        assertEquals(14, mapper.originalToTransformed(11))
        assertEquals(11, mapper.transformedToOriginal(14))

        // Valores fora do limite são limitados com segurança (clamp)
        assertEquals(14, mapper.originalToTransformed(20))
        assertEquals(11, mapper.transformedToOriginal(20))
    }

}
