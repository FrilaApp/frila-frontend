package br.com.frila.core.rede

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodigoOAuthValidoTest {

    private fun valido(codigo: String?) = SegurancaOAuthSocial.ehCodigoValido(codigo)

    @Test
    fun `nulo e recusado`() {
        assertFalse(valido(null))
    }

    @Test
    fun `tamanho aceito vai de 4 a 512`() {
        assertFalse(valido("abc"))
        assertTrue(valido("abcd"))
        assertTrue(valido("a".repeat(512)))
        assertFalse(valido("a".repeat(513)))
        assertFalse(valido(""))
    }

    @Test
    fun `aceita os extremos ASCII imprimiveis 0x21 e 0x7E`() {
        assertTrue(valido("!!!!"))
        assertTrue(valido("~~~~"))
        assertTrue(valido("ab!~"))
    }

    @Test
    fun `recusa o espaco 0x20 e o DEL 0x7F`() {
        assertFalse(valido("abc d"))
        assertFalse(valido("    "))
        assertFalse(valido("abc\u007F"))
    }

    @Test
    fun `recusa controle e nao ASCII`() {
        assertFalse(valido("abc\n"))
        assertFalse(valido("abc\t"))
        assertFalse(valido("abcé"))
    }
}
