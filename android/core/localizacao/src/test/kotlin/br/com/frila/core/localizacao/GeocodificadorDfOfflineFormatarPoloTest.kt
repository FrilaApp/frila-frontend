package br.com.frila.core.localizacao

import br.com.frila.core.dominio.modelo.Coordenada
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `formatarExibicao` com um polo cujo nome difere da RA (Noroeste, em Plano Piloto): só aí o rótulo
 * "Polo, RA" aparece, então só aí o corte de 6 km do polo é observável.
 */
class GeocodificadorDfOfflineFormatarPoloTest {

    private val noroeste = Coordenada(-15.7500, -47.9100)

    @Test
    fun `ponto entre 5 e 6 km do polo sai com polo e RA`() {
        val ponto = Coordenada(-15.725, -47.955)
        assertTrue(ponto.distanciaKmAte(noroeste) in 5.3..5.7)

        assertEquals("Noroeste, Plano Piloto", GeocodificadorDfOffline.formatarExibicao(ponto))
    }

    @Test
    fun `ponto logo alem de 6 km do polo sai so com a RA mais proxima`() {
        val ponto = Coordenada(-15.695, -47.93)
        assertTrue(ponto.distanciaKmAte(noroeste) in 6.3..6.7)

        assertEquals("Varjão", GeocodificadorDfOffline.formatarExibicao(ponto))
    }

    @Test
    fun `ponto bem alem de 6 km do polo sai so com a RA mais proxima`() {
        val ponto = Coordenada(-15.69, -47.98)
        assertTrue(ponto.distanciaKmAte(noroeste) > 9.0)

        assertEquals("SCIA / Estrutural", GeocodificadorDfOffline.formatarExibicao(ponto))
    }

    @Test
    fun `polo com o mesmo nome da RA sai sem repetir`() {
        assertEquals("Lago Sul", GeocodificadorDfOffline.formatarExibicao(Coordenada(-15.8400, -47.8700)))
    }
}
