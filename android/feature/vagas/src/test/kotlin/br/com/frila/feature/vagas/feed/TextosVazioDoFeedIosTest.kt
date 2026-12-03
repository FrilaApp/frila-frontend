package br.com.frila.feature.vagas.feed

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Os textos do feed vazio presos aos literais do iOS (`TextosDoProfissional.swift`, `Lista`), escritos por extenso e conferidos um a
 * um contra o .swift. Os testes de tela comparam com a constante, então mudar o texto não derrubava nada.
 */
class TextosVazioDoFeedIosTest {

    @Test
    fun `os textos de sem vagas abertas sao os do iOS`() {
        // iOS TextosDoProfissional.swift:54
        assertEquals("Nenhuma vaga aberta agora.", TextosVazioDoFeed.SEM_FILTROS_TITULO)
        // iOS TextosDoProfissional.swift:55
        assertEquals("Volte mais tarde para ver novas vagas.", TextosVazioDoFeed.SEM_FILTROS_MENSAGEM)
    }

    @Test
    fun `os textos de filtros que escondem tudo e o Limpar filtros sao os do iOS`() {
        // iOS TextosDoProfissional.swift:57
        assertEquals("Nenhuma vaga com esses filtros.", TextosVazioDoFeed.COM_FILTROS_TITULO)
        // iOS TextosDoProfissional.swift:58
        assertEquals("Tente outros filtros para ver mais vagas.", TextosVazioDoFeed.COM_FILTROS_MENSAGEM)
        // iOS TextosDoProfissional.swift:59
        assertEquals("Limpar filtros", TextosVazioDoFeed.LIMPAR_FILTROS)
    }
}
