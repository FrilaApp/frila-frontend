package br.com.frila.feature.estabelecimento

import org.junit.Assert.assertEquals
import org.junit.Test

/** O rótulo do botão preso ao literal do iOS (`CadastroEstabelecimento.swift:17`, `buscarEndereco`), não à constante. */
class TextosBuscaDeEnderecoIosTest {

    @Test
    fun `o botao de buscar endereco e o texto do iOS`() {
        assertEquals("Buscar endereço", TextosCadastroEstabelecimento.BUSCAR_ENDERECO)
    }
}
