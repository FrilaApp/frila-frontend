package br.com.frila.feature.vagas.detalhe

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * O texto da duração do turno. Este teste não pega API que falta no Android antigo (roda no JDK do computador, que tem
 * todas): quem pega é o `NewApi` do lint, fatal em `android/build.gradle.kts`.
 */
class DuracaoCurtaTest {
    @Test
    fun `horas cheias e horas com minutos`() {
        assertEquals("6 h", duracaoCurta(Duration.ofHours(6)))
        assertEquals("6 h 30 min", duracaoCurta(Duration.ofMinutes(390)))
        assertEquals("0 h 45 min", duracaoCurta(Duration.ofMinutes(45)))
        assertEquals("26 h", duracaoCurta(Duration.ofHours(26)))
    }
}
