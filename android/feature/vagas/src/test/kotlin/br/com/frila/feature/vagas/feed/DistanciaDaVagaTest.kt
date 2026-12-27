package br.com.frila.feature.vagas.feed

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DistanciaDaVagaTest {

    @Test
    fun `com o endereco a distancia e ate a casa`() {
        assertEquals(DistanciaDaVaga("4,2 km", "de distância"), distanciaDaVaga(4.2, enderecoLiberado = true))
        assertEquals(DistanciaDaVaga("5,0 km", "de distância"), distanciaDaVaga(5.0, enderecoLiberado = true))
    }

    @Test
    fun `sem o endereco a distancia e ate o centro da regiao, e nunca so ate X km`() {
        assertEquals(DistanciaDaVaga("até 5 km", "do centro da região"), distanciaDaVaga(5.0, enderecoLiberado = false))
        assertEquals(DistanciaDaVaga("até 10 km", "do centro da região"), distanciaDaVaga(10.0, enderecoLiberado = false))
        assertEquals(DistanciaDaVaga("até 7,5 km", "do centro da região"), distanciaDaVaga(7.5, enderecoLiberado = false))
    }
}
