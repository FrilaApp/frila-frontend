package br.com.frila.feature.vagas.publicacao

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Aviso do valor da diária no formulário de publicação. Regra e textos iguais aos do iOS
 * (AvisoDoValorDaDiaria.swift:6-17): abaixo de R$ 50,00 e acima de R$ 2.000,00 avisam; as bordas contam como dentro.
 */
class AvisoValorDiariaTest {

    @Test
    fun `abaixo de 50 reais avisa valor muito baixo`() {
        assertEquals("Valor muito baixo.", avisoValorDiaria(4_999L))
        assertEquals("Valor muito baixo.", avisoValorDiaria(1L))
    }

    @Test
    fun `acima de 2000 reais avisa valor muito alto`() {
        assertEquals("Valor muito alto, confira.", avisoValorDiaria(200_001L))
        assertEquals("Valor muito alto, confira.", avisoValorDiaria(9_999_999_999L))
    }

    @Test
    fun `as bordas de 50 e 2000 reais contam como dentro da faixa`() {
        assertNull(avisoValorDiaria(5_000L))
        assertNull(avisoValorDiaria(200_000L))
    }

    @Test
    fun `valor dentro da faixa nao avisa`() {
        assertNull(avisoValorDiaria(14_000L))
    }

    @Test
    fun `zero, negativo e nulo nao avisam`() {
        assertNull(avisoValorDiaria(0L))
        assertNull(avisoValorDiaria(-1L))
        assertNull(avisoValorDiaria(null))
    }

    @Test
    fun `os textos do aviso sao os do iOS`() {
        assertEquals("Valor muito baixo.", TextosPublicarVaga.VALOR_MUITO_BAIXO)
        assertEquals("Valor muito alto, confira.", TextosPublicarVaga.VALOR_MUITO_ALTO)
    }
}
