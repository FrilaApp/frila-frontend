package br.com.frila.feature.entrada.codigo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Os mesmos casos de `ExtratorDeCodigoTests.swift` (iOS), com as respostas escritas por extenso. */
class ExtratorDeCodigoTest {

    @Test
    fun `so digitos`() {
        assertEquals("123456", ExtratorDeCodigo.extrair("123456"))
    }

    @Test
    fun `com sujeira ao redor`() {
        assertEquals("123456", ExtratorDeCodigo.extrair("Seu código: 123456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("  \n123456\n "))
        assertEquals("123456", ExtratorDeCodigo.extrair("Código 123456. Vale por 10 minutos."))
        assertEquals("482913", ExtratorDeCodigo.extrair("Seu código Frila: 482913. Não compartilhe"))
    }

    @Test
    fun `espaco e traco dentro do codigo`() {
        assertEquals("123456", ExtratorDeCodigo.extrair("123 456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("123-456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("Código: 12 34 56"))
        assertEquals("123456", ExtratorDeCodigo.extrair("123\u00A0456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("123\u2011456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("123\u2013456"))
    }

    @Test
    fun `vazio ou sem numeros`() {
        assertNull(ExtratorDeCodigo.extrair(""))
        assertNull(ExtratorDeCodigo.extrair("   "))
        assertNull(ExtratorDeCodigo.extrair("sem código aqui"))
    }

    @Test
    fun `digitos de menos ou de mais`() {
        assertNull(ExtratorDeCodigo.extrair("12345"))
        assertNull(ExtratorDeCodigo.extrair("1234567"))
        assertNull(ExtratorDeCodigo.extrair("12345678"))
    }

    @Test
    fun `varios numeros aceita so quando ha um codigo possivel`() {
        assertEquals("123456", ExtratorDeCodigo.extrair("Pedido 12345678, código 123456"))
        assertEquals("123456", ExtratorDeCodigo.extrair("Código 123456, expira em 10 min"))
        assertEquals("123456", ExtratorDeCodigo.extrair("123456 e depois 123456"))
        assertNull(ExtratorDeCodigo.extrair("123456 ou 654321"))
    }
}
