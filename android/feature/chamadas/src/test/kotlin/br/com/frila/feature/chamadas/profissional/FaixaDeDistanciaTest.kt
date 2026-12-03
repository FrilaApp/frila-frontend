package br.com.frila.feature.chamadas.profissional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 319: os rótulos da faixa de distância, assertados pelo literal. */
class FaixaDeDistanciaTest {

    @Test
    fun `cada faixa tem o seu rotulo`() {
        assertEquals("Até 5 km", TextosChamadaProfissional.faixaDeDistancia("ate_5_km"))
        assertEquals("De 5 a 15 km", TextosChamadaProfissional.faixaDeDistancia("de_5_a_15_km"))
        assertEquals("Mais de 15 km", TextosChamadaProfissional.faixaDeDistancia("mais_de_15_km"))
    }

    @Test
    fun `faixa desconhecida ou vazia cai em Mais de 15 km`() {
        assertEquals("Mais de 15 km", TextosChamadaProfissional.faixaDeDistancia("faixa_nova"))
        assertEquals("Mais de 15 km", TextosChamadaProfissional.faixaDeDistancia(""))
        assertEquals("Mais de 15 km", TextosChamadaProfissional.faixaDeDistancia("ATE_5_KM"))
    }
}
