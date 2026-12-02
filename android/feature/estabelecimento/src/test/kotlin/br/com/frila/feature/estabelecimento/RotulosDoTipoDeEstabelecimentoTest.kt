package br.com.frila.feature.estabelecimento

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 328: o rótulo pt-BR e a chave de fio de cada tipo de estabelecimento, pelo literal (chaves do schema `TipoEstabelecimento`). */
class RotulosDoTipoDeEstabelecimentoTest {

    @Test
    fun `cada tipo tem a chave do contrato e o rotulo em portugues`() {
        val esperado = listOf(
            Triple(TipoEstabelecimento.ALIMENTACAO, "food_service", "Alimentação"),
            Triple(TipoEstabelecimento.EVENTO, "evento", "Evento"),
            Triple(TipoEstabelecimento.VAREJO, "varejo", "Varejo"),
            Triple(TipoEstabelecimento.LOGISTICA, "logistica", "Logística"),
            Triple(TipoEstabelecimento.SERVICO_DOMESTICO, "servico_domestico", "Serviço doméstico"),
            Triple(TipoEstabelecimento.OUTRO, "outro", "Outro"),
        )
        esperado.forEach { (tipo, chave, rotulo) ->
            assertEquals(chave, tipo.chave, "chave de $tipo")
            assertEquals(rotulo, tipo.rotulo, "rotulo de $tipo")
        }
    }

    @Test
    fun `existem exatamente seis tipos, na ordem de exibicao`() {
        assertEquals(
            listOf("Alimentação", "Evento", "Varejo", "Logística", "Serviço doméstico", "Outro"),
            TipoEstabelecimento.entries.map { it.rotulo },
        )
    }
}
