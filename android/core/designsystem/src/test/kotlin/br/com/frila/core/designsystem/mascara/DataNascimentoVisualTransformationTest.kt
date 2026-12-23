package br.com.frila.core.designsystem.mascara

import androidx.compose.ui.text.AnnotatedString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DataNascimentoVisualTransformationTest {

    private val mascara = DataNascimentoVisualTransformation()

    @Test
    fun `formata 8 digitos como dd mm aaaa e mapeia cursor bidirecionalmente`() {
        val resultado = mascara.filter(AnnotatedString("10051990"))
        assertEquals("10/05/1990", resultado.text.text)

        assertEquals(0, resultado.offsetMapping.originalToTransformed(0))
        assertEquals(2, resultado.offsetMapping.originalToTransformed(2))
        assertEquals(4, resultado.offsetMapping.originalToTransformed(3))
        assertEquals(5, resultado.offsetMapping.originalToTransformed(4))
        assertEquals(7, resultado.offsetMapping.originalToTransformed(5))
        assertEquals(10, resultado.offsetMapping.originalToTransformed(8))

        assertEquals(0, resultado.offsetMapping.transformedToOriginal(0))
        assertEquals(2, resultado.offsetMapping.transformedToOriginal(2))
        assertEquals(2, resultado.offsetMapping.transformedToOriginal(3))
        assertEquals(4, resultado.offsetMapping.transformedToOriginal(5))
        assertEquals(4, resultado.offsetMapping.transformedToOriginal(6))
        assertEquals(8, resultado.offsetMapping.transformedToOriginal(10))
    }

    @Test
    fun `descarta nao digitos e limita em 8 digitos sem estourar cursor`() {
        val resultado = mascara.filter(AnnotatedString("10/05/1990abc99"))
        assertEquals("10/05/1990", resultado.text.text)
        assertEquals(10, resultado.offsetMapping.originalToTransformed(15))
        assertEquals(8, resultado.offsetMapping.transformedToOriginal(10))
    }

    @Test
    fun `entradas parciais recebem barras somente quando ha digitos apos a barra`() {
        assertEquals("", mascara.filter(AnnotatedString("")).text.text)
        assertEquals("10", mascara.filter(AnnotatedString("10")).text.text)
        assertEquals("10/0", mascara.filter(AnnotatedString("100")).text.text)
        assertEquals("10/05", mascara.filter(AnnotatedString("1005")).text.text)
        assertEquals("10/05/1", mascara.filter(AnnotatedString("10051")).text.text)
    }
}
