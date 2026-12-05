package br.com.frila.feature.vagas.feed

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A contagem do feed presa aos literais do iOS (`TextosDoProfissional.swift:36-48`, `contagem(total:haMais:)`), nos quatro casos, e
 * os textos do rodapé, próprios do Android (o feed do iOS carrega pelo último cartão, sem botão nem indicador com texto).
 */
class TextosDoFeedIosTest {

    @Test
    fun `a contagem de uma vaga carregada e a do iOS`() {
        assertEquals("1 vaga carregada, pela distância do seu ponto base.", textoDaContagem(total = 1, haMais = true))
    }

    @Test
    fun `a contagem de varias vagas carregadas e a do iOS`() {
        assertEquals("30 vagas carregadas, pela distância do seu ponto base.", textoDaContagem(total = 30, haMais = true))
    }

    @Test
    fun `a contagem de uma vaga, quando e tudo, e a do iOS`() {
        assertEquals("1 vaga, pela distância do seu ponto base.", textoDaContagem(total = 1, haMais = false))
    }

    @Test
    fun `a contagem de varias vagas, quando e tudo, e a do iOS`() {
        assertEquals("35 vagas, pela distância do seu ponto base.", textoDaContagem(total = 35, haMais = false))
    }

    @Test
    fun `os textos do rodape sao os fixados`() {
        assertEquals("Carregar mais vagas", TEXTO_CARREGAR_MAIS)
        assertEquals("Carregando mais vagas", TEXTO_CARREGANDO_MAIS)
    }
}
