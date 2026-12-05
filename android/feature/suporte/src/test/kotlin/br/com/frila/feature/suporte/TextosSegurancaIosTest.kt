package br.com.frila.feature.suporte

import org.junit.Assert.assertEquals
import org.junit.Test

/** O efeito do bloqueio preso ao literal do iOS (`TextosDaSeguranca.swift:15`, `efeitoBloqueio`), não à constante do Android. */
class TextosSegurancaIosTest {

    @Test
    fun `o efeito do bloqueio promete desfazer no perfil, como o iOS`() {
        assertEquals(
            "Vocês não voltam a se cruzar em notificações, listas ou candidaturas. O bloqueio vale para todo o estabelecimento e você pode desfazer quando quiser no seu perfil.",
            TextosSuporte.BLOQUEIO_EFEITO,
        )
    }
}
