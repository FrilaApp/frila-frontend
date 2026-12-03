package br.com.frila.feature.vagas.candidaturas

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Os títulos das seções de Minhas candidaturas presos ao literal do iOS (`CandidaturaEmSelecao.swift:34-36`), não à constante do Android. */
class TextosCandidaturasIosTest {

    @Test
    fun `os titulos das tres secoes sao os do iOS`() {
        assertEquals("Aguardando resposta", TextosCandidaturas.AGUARDANDO)
        assertEquals("Confirmadas", TextosCandidaturas.CONFIRMADAS)
        assertEquals("Anteriores", TextosCandidaturas.ANTERIORES)
    }
}
