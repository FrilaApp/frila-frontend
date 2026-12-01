package br.com.frila.core.dominio.modelo

import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VagaInvariantesTest {

    private val inicio = LocalDateTime.of(2026, 12, 1, 10, 0)
    private val fim = LocalDateTime.of(2026, 12, 1, 14, 0)

    private fun vaga(
        total: Int = 2,
        preenchidas: Int = 0,
        de: LocalDateTime = inicio,
        ate: LocalDateTime = fim,
    ) = Vaga(
        id = "v1",
        funcao = "garcom",
        local = Coordenada(-15.79, -47.88),
        valorHora = Dinheiro(2500),
        inicio = de,
        fim = ate,
        posicoesTotais = total,
        posicoesPreenchidas = preenchidas,
        estado = EstadoVaga.ABERTA,
    )

    @Test
    fun `posicoes totais precisam ser positivas`() {
        assertThrows(IllegalArgumentException::class.java) { vaga(total = 0) }
        assertThrows(IllegalArgumentException::class.java) { vaga(total = -1) }
        vaga(total = 1)
    }

    @Test
    fun `preenchidas ficam entre zero e o total, com os dois extremos aceitos`() {
        vaga(total = 3, preenchidas = 0)
        vaga(total = 3, preenchidas = 3)
        assertThrows(IllegalArgumentException::class.java) { vaga(total = 3, preenchidas = 4) }
        assertThrows(IllegalArgumentException::class.java) { vaga(total = 3, preenchidas = -1) }
    }

    @Test
    fun `fim igual ao inicio e aceito e fim anterior e recusado`() {
        vaga(de = inicio, ate = inicio)
        assertThrows(IllegalArgumentException::class.java) { vaga(de = inicio, ate = inicio.minusSeconds(1)) }
    }

    @Test
    fun `possuiPosicoesRestantes nas bordas`() {
        assertTrue(vaga(total = 2, preenchidas = 0).possuiPosicoesRestantes)
        assertTrue(vaga(total = 2, preenchidas = 1).possuiPosicoesRestantes)
        assertFalse(vaga(total = 2, preenchidas = 2).possuiPosicoesRestantes)
    }

    @Test
    fun `sobreposicao e semiaberta nas duas pontas`() {
        val v = vaga()
        assertTrue(v.sobrepoeComHorario(inicio.minusHours(1), inicio.plusMinutes(1)))
        assertTrue(v.sobrepoeComHorario(fim.minusMinutes(1), fim.plusHours(1)))
        assertTrue(v.sobrepoeComHorario(inicio.plusHours(1), inicio.plusHours(2)))
        assertTrue(v.sobrepoeComHorario(inicio.minusHours(1), fim.plusHours(1)))
        // encosta no inicio: [x, inicio) não cruza
        assertFalse(v.sobrepoeComHorario(inicio.minusHours(2), inicio))
        // encosta no fim: [fim, y) não cruza
        assertFalse(v.sobrepoeComHorario(fim, fim.plusHours(2)))
        assertFalse(v.sobrepoeComHorario(fim.plusMinutes(1), fim.plusHours(2)))
        assertFalse(v.sobrepoeComHorario(inicio.minusHours(3), inicio.minusHours(2)))
    }
}
