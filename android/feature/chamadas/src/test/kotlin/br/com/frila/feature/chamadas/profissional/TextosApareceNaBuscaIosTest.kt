package br.com.frila.feature.chamadas.profissional

import org.junit.Assert.assertEquals
import org.junit.Test

/** O aviso de que o profissional aparece na busca preso ao literal do iOS (`TextosBuscaDeProfissionais.swift:68`, `apareceNaBusca`), não à constante. */
class TextosApareceNaBuscaIosTest {

    @Test
    fun `o aviso de aparece na busca e o texto do iOS`() {
        assertEquals("Você aparece na busca de profissionais.", TextosChamadaProfissional.APARECE_NA_BUSCA)
    }
}
