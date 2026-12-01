package br.com.frila.core.dominio.regra

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Cobre o ramo em que `(soma * 10) % 11` dá 10 e o dígito verificador vira 0.
 * Os CPFs são sintéticos, calculados pelo algoritmo módulo 11 (nenhum é de pessoa real).
 */
class ValidadorCpfRestoDezTest {

    @Test
    fun `primeiro digito com resto 10 vale zero`() {
        // soma1 * 10 % 11 = 10 -> dv1 = 0; o segundo dígito sai de resto diferente de 10.
        assertTrue(ValidadorCpf.ehValido("52601815906"))
        assertTrue(ValidadorCpf.ehValido("526.018.159-06"))
    }

    @Test
    fun `segundo digito com resto 10 vale zero`() {
        // soma2 * 10 % 11 = 10 -> dv2 = 0; o primeiro dígito sai de resto diferente de 10.
        assertTrue(ValidadorCpf.ehValido("76842684650"))
        assertTrue(ValidadorCpf.ehValido("768.426.846-50"))
    }

    @Test
    fun `os dois digitos com resto 10 valem zero`() {
        assertTrue(ValidadorCpf.ehValido("94996572400"))
    }

    @Test
    fun `resto 10 nao aceita outro digito alem de zero`() {
        assertFalse(ValidadorCpf.ehValido("52601815916"))
        assertFalse(ValidadorCpf.ehValido("76842684651"))
        assertFalse(ValidadorCpf.ehValido("94996572410"))
        assertFalse(ValidadorCpf.ehValido("94996572401"))
    }
}
