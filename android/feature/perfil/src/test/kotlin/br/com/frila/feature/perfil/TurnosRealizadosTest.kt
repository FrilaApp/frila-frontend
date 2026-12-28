package br.com.frila.feature.perfil

import org.junit.Assert.assertEquals
import org.junit.Test

class TurnosRealizadosTest {
    @Test
    fun umTurnoVaiNoSingular() {
        assertEquals("1 turno realizado", textoTurnosRealizados(1))
        assertEquals("0 turnos realizados", textoTurnosRealizados(0))
        assertEquals("8 turnos realizados", textoTurnosRealizados(8))
    }
}
