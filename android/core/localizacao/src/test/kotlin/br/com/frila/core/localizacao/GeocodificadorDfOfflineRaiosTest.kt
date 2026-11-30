package br.com.frila.core.localizacao

import br.com.frila.core.dominio.modelo.Coordenada
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Raios de corte do geocodificador offline. As bordas usam a própria distância Haversine entre o
 * ponto e o centroide como raio: igual aceita (`<=`), um nanômetro a menos recusa.
 */
class GeocodificadorDfOfflineRaiosTest {

    // Fercal e Brazlândia ficam a mais de 6 km de qualquer polo urbano catalogado.
    private val fercal = Coordenada(-15.583333, -47.883333)
    private val brazlandia = Coordenada(-15.666667, -48.200000)

    private fun ao(centro: Coordenada, deslocLat: Double, deslocLon: Double = 0.0) =
        Coordenada(centro.latitude + deslocLat, centro.longitude + deslocLon)

    @Test
    fun `RA no raio exato e aceita e um pouco abaixo e recusada`() {
        val ponto = ao(fercal, 0.1)
        val d = ponto.distanciaKmAte(fercal)

        assertEquals("Fercal", GeocodificadorDfOffline.resolverRegiaoAdministrativa(ponto, raioMaximoKm = d))
        assertNull(GeocodificadorDfOffline.resolverRegiaoAdministrativa(ponto, raioMaximoKm = d - 1e-9))
    }

    @Test
    fun `RA padrao corta em 35 km`() {
        // ~33,4 km ao norte de Fercal (a mais próxima): dentro. ~38,9 km: fora.
        assertEquals("Fercal", GeocodificadorDfOffline.resolverRegiaoAdministrativa(ao(fercal, 0.30)))
        assertNull(GeocodificadorDfOffline.resolverRegiaoAdministrativa(ao(fercal, 0.35)))
    }

    @Test
    fun `entre duas RAs vence a mais proxima`() {
        val pertoDeBrazlandia = ao(brazlandia, 0.01, 0.01)
        assertEquals("Brazlândia", GeocodificadorDfOffline.resolverRegiaoAdministrativa(pertoDeBrazlandia))
        val pertoDeFercal = ao(fercal, 0.01, 0.01)
        assertEquals("Fercal", GeocodificadorDfOffline.resolverRegiaoAdministrativa(pertoDeFercal))
    }

    @Test
    fun `polo no raio exato e aceito e um pouco abaixo e recusado`() {
        val asaSul = Coordenada(-15.8150, -47.9150)
        val ponto = ao(asaSul, -0.02)
        val d = ponto.distanciaKmAte(asaSul)

        assertEquals("Asa Sul", GeocodificadorDfOffline.resolverPoloUrbano(ponto, raioMaximoKm = d))
        assertNull(GeocodificadorDfOffline.resolverPoloUrbano(ponto, raioMaximoKm = d - 1e-9))
    }

    @Test
    fun `polo padrao corta em 10 km`() {
        // O polo Planaltina é isolado: nenhum outro polo fica perto dele.
        val planaltina = Coordenada(-15.6167, -47.6500)
        val aNoveEMeio = Coordenada(-15.6167, -47.5613)
        val aDezEMeio = Coordenada(-15.6167, -47.5520)
        assertTrue(aNoveEMeio.distanciaKmAte(planaltina) in 9.3..9.7)
        assertTrue(aDezEMeio.distanciaKmAte(planaltina) in 10.3..10.7)

        assertEquals("Planaltina", GeocodificadorDfOffline.resolverPoloUrbano(aNoveEMeio))
        assertNull(GeocodificadorDfOffline.resolverPoloUrbano(aDezEMeio))
    }

    @Test
    fun `a RA vem do polo ate 6 km, alem disso vale o centroide mais proximo`() {
        // O polo Sobradinho e o centroide de Sobradinho II ficam a ~2,6 km um do outro, na direção noroeste.
        val poloSobradinho = Coordenada(-15.6500, -47.7833)
        val aCincoEMeio = Coordenada(-15.6150, -47.8183)
        assertTrue(aCincoEMeio.distanciaKmAte(poloSobradinho) in 5.3..5.7)
        // Dentro de 6 km do polo, a RA do polo (Sobradinho) vence o centroide mais próximo (Sobradinho II).
        assertEquals("Sobradinho", GeocodificadorDfOffline.resolverRegiaoAdministrativa(aCincoEMeio))

        val aSeteKm = Coordenada(-15.6050, -47.8283)
        assertTrue(aSeteKm.distanciaKmAte(poloSobradinho) in 6.7..7.3)
        // Passou dos 6 km do polo: vale o centroide mais próximo.
        assertEquals("Sobradinho II", GeocodificadorDfOffline.resolverRegiaoAdministrativa(aSeteKm))
    }

    @Test
    fun `formatarExibicao so usa o polo ate 6 km`() {
        val poloSobradinho = Coordenada(-15.6500, -47.7833)
        val aCincoEMeio = Coordenada(-15.6150, -47.8183)
        val aSeteKm = Coordenada(-15.6050, -47.8283)
        assertTrue(aCincoEMeio.distanciaKmAte(poloSobradinho) in 5.3..5.7)
        assertTrue(aSeteKm.distanciaKmAte(poloSobradinho) in 6.7..7.3)

        // Dentro de 6 km do polo: sai o polo (nome igual ao da RA, então aparece só uma vez).
        assertEquals("Sobradinho", GeocodificadorDfOffline.formatarExibicao(aCincoEMeio))
        // Além de 6 km: sai só a RA do centroide mais próximo, sem o polo.
        assertEquals("Sobradinho II", GeocodificadorDfOffline.formatarExibicao(aSeteKm))
    }

    @Test
    fun `formatarExibicao longe de tudo cai no rotulo generico`() {
        assertEquals("Brasília / DF", GeocodificadorDfOffline.formatarExibicao(Coordenada(-16.6869, -49.2648)))
    }
}
