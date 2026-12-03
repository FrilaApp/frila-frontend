package br.com.frila.feature.vagas.publicacao

import org.junit.Assert.assertEquals
import org.junit.Test

/** Os dois textos do prazo de escolha presos ao literal do iOS (`PublicarVaga.swift:82-83`), não à constante do Android. */
class TextosDoPrazoDeEscolhaIosTest {

    @Test
    fun `o prazo exato de escolha e o texto do iOS`() {
        assertEquals(
            "Você terá até 11/11/2026 às 04:00 para escolher. Depois disso a vaga fecha sozinha.",
            TextosPublicarVaga.modoSelecaoPrazo("11/11/2026 às 04:00"),
        )
    }

    @Test
    fun `o aviso de prazo curto e o texto do iOS`() {
        assertEquals(
            "Prazo curto: você terá menos de 12 horas para escolher antes de a vaga fechar.",
            TextosPublicarVaga.MODO_SELECAO_PRAZO_CURTO,
        )
    }
}
