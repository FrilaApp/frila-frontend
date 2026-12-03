package br.com.frila.feature.turnos

import org.junit.Assert.assertEquals
import org.junit.Test

/** O aviso do estabelecimento bloqueado preso ao literal do iOS (`TextosDaSeguranca.swift:10`, `voceBloqueouEstabelecimento`), não à constante. */
class TextosMeusTurnosIosTest {

    @Test
    fun `o aviso de estabelecimento bloqueado e o texto do iOS`() {
        assertEquals("Você bloqueou este estabelecimento", TextosMeusTurnos.VOCE_BLOQUEOU_ESTABELECIMENTO)
    }
}
