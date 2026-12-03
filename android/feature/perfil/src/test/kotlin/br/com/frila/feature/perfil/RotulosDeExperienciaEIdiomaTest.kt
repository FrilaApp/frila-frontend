package br.com.frila.feature.perfil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 315: os rótulos de experiência e de idioma do perfil, assertados pelo literal; id desconhecido volta como veio. */
class RotulosDeExperienciaEIdiomaTest {

    @Test
    fun `cada faixa de experiencia tem o seu rotulo`() {
        val esperado = mapOf(
            "menos_de_1_ano" to "Menos de 1 ano",
            "de_1_a_3_anos" to "1 a 3 anos",
            "de_3_a_5_anos" to "3 a 5 anos",
            "de_5_a_10_anos" to "5 a 10 anos",
            "mais_de_10_anos" to "Mais de 10 anos",
        )
        esperado.forEach { (id, rotulo) -> assertEquals(rotulo, TextosApresentacaoERegioes.experiencia(id), "faixa $id") }
    }

    @Test
    fun `faixa desconhecida volta com o proprio id`() {
        assertEquals("de_10_a_20_anos", TextosApresentacaoERegioes.experiencia("de_10_a_20_anos"))
        assertEquals("", TextosApresentacaoERegioes.experiencia(""))
    }

    @Test
    fun `cada idioma tem o seu rotulo`() {
        val esperado = mapOf(
            "portugues" to "Português",
            "ingles" to "Inglês",
            "espanhol" to "Espanhol",
            "libras" to "Libras",
            "outro" to "Outro",
        )
        esperado.forEach { (id, rotulo) -> assertEquals(rotulo, TextosApresentacaoERegioes.idioma(id), "idioma $id") }
    }

    @Test
    fun `idioma desconhecido volta com o proprio id`() {
        assertEquals("frances", TextosApresentacaoERegioes.idioma("frances"))
        assertEquals("", TextosApresentacaoERegioes.idioma(""))
    }
}
