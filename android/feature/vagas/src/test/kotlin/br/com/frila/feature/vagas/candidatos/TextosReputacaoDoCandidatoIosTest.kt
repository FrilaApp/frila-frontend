package br.com.frila.feature.vagas.candidatos

import org.junit.Assert.assertEquals
import org.junit.Test

/** Os textos de reputação do cartão do candidato presos aos literais do iOS (`SeloReputacao.descricao`, `Componentes.swift:473-474`), não às constantes. */
class TextosReputacaoDoCandidatoIosTest {

    @Test
    fun `sem historico e o texto do iOS`() {
        assertEquals("Sem histórico", TextosCandidatosDaVaga.SEM_HISTORICO)
    }

    @Test
    fun `a reputacao diz N de M chamariam de novo, como o iOS`() {
        assertEquals("4 de 5 chamariam de novo", TextosCandidatosDaVaga.AVALIACOES.format(4, 5))
    }
}
