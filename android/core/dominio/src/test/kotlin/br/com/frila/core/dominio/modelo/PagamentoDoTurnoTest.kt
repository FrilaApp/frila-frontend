package br.com.frila.core.dominio.modelo

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Espelha `PagamentoDoTurnoTests` do iOS: só vira pagamento o que dá para mostrar com segurança. */
class PagamentoDoTurnoTest {

    private val data = Instant.parse("2026-12-22T12:00:00Z")
    private val pix = PixDoPagamento("PIX-SIMULADO-NAO-PAGUE", 900, data.plusSeconds(900))
    private val base = RespostaDoPagamentoDaCasa("p1", "pago", 20_000, 2_000, 22_000, atualizadoEm = data)

    private fun dele(estado: String?, valor: Long? = 20_000, confirmado: Boolean? = true, em: Instant? = data, posicao: String? = "p1") =
        RespostaDoPagamentoDoProfissional(posicao, estado, valor, confirmado, em)

    @Test
    fun `cada estado da casa e os valores vem do servidor`() {
        val codigos = listOf(
            "gerando_pix", "aguardando_pagamento", "pago", "vencido", "falha", "em_analise", "devolucao_em_andamento",
            "devolucao_nao_concluida", "devolvido", "devolvido_em_parte",
        )
        val lidos = codigos.map {
            val resposta = base.copy(
                estado = it,
                pix = pix.takeIf { _ -> it == "aguardando_pagamento" },
                valorDevolvidoCentavos = 10_000L.takeIf { _ -> it == "devolvido_em_parte" },
            )
            PagamentoDaCasa.de(resposta)
        }
        assertEquals(EstadoDoPagamentoDaCasa.entries, lidos.map { it?.estado })
        // Total que não é a soma: quem faz a conta é o servidor.
        val outro = PagamentoDaCasa.de(base.copy(totalCentavos = 23_500))
        assertEquals(listOf(20_000L, 2_000L, 23_500L), listOf(outro?.diaria, outro?.taxa, outro?.total).map { it?.centavos })
        assertNotNull(PagamentoDaCasa.de(base.copy(taxaCentavos = 0, totalCentavos = 20_000)))
    }

    @Test
    fun `cada estado do profissional`() {
        val codigos = listOf(
            "aguardando_casa", "confirmado_retido", "a_caminho", "recebido", "em_analise", "devolucao_em_andamento", "cancelado",
        )
        val lidos = codigos.map { PagamentoDoProfissional.de(dele(it)) }
        assertEquals(EstadoDoPagamentoDoProfissional.entries, lidos.map { it?.estado })
        assertEquals(20_000L, lidos.first()?.valor?.centavos)
    }

    @Test
    fun `estado desconhecido, ausente ou do outro lado nao vira pagamento`() {
        for (estado in listOf(null, "", "PAGO", "recebido", "revisao_manual")) {
            assertNull(PagamentoDaCasa.de(base.copy(estado = estado)), "casa: $estado")
        }
        for (estado in listOf(null, "", "pago", "devolvido", "revisao_manual")) {
            assertNull(PagamentoDoProfissional.de(dele(estado)), "profissional: $estado")
        }
    }

    @Test
    fun `valor ou data ausente ou incoerente nao vira pagamento`() {
        val ruins = listOf(
            base.copy(diariaCentavos = null), base.copy(diariaCentavos = 0),
            base.copy(taxaCentavos = null), base.copy(taxaCentavos = -1),
            base.copy(totalCentavos = null), base.copy(totalCentavos = 19_999),
            base.copy(diariaCentavos = 1_000, taxaCentavos = 2_000, totalCentavos = 1_500),
            base.copy(atualizadoEm = null),
        )
        ruins.forEachIndexed { i, resposta -> assertNull(PagamentoDaCasa.de(resposta), "caso $i") }
        assertNull(PagamentoDoProfissional.de(dele("recebido", valor = null)))
        assertNull(PagamentoDoProfissional.de(dele("recebido", valor = 0)))
        assertNull(PagamentoDoProfissional.de(dele("recebido", em = null)))
        assertNull(PagamentoDoProfissional.de(dele("recebido", confirmado = null)))
        assertNull(PagamentoDoProfissional.de(dele("recebido", posicao = null)))
        assertNull(PagamentoDaCasa.de(base.copy(posicaoId = null)))
        assertNull(PagamentoDaCasa.de(base.copy(outroPagamentoEmAnalise = null)))
        assertEquals(true, PagamentoDaCasa.de(base.copy(outroPagamentoEmAnalise = true))?.outroPagamentoEmAnalise)
    }

    @Test
    fun `pix so existe aguardando pagamento`() {
        val aguardando = base.copy(estado = "aguardando_pagamento")
        // Sem Pix é prazo encerrado, na tolerância: a Casa continua aguardando.
        assertNotNull(PagamentoDaCasa.de(aguardando))
        assertNull(PagamentoDaCasa.de(aguardando)?.pix)
        assertNull(PagamentoDaCasa.de(base.copy(pix = pix)))
        assertNull(PagamentoDaCasa.de(aguardando.copy(pix = pix.copy(copiaECola = " "))))
        assertNull(PagamentoDaCasa.de(aguardando.copy(pix = pix.copy(segundosRestantes = -1))))
        assertEquals(0, PagamentoDaCasa.de(aguardando.copy(pix = pix.copy(segundosRestantes = 0)))?.pix?.segundosRestantes)
    }

    @Test
    fun `valor devolvido e o que o servidor informar, e so depois de devolvido`() {
        val devolvido = base.copy(estado = "devolvido")
        assertNotNull(PagamentoDaCasa.de(devolvido))
        assertNull(PagamentoDaCasa.de(devolvido)?.valorDevolvido)
        assertEquals(30_000L, PagamentoDaCasa.de(devolvido.copy(valorDevolvidoCentavos = 30_000))?.valorDevolvido?.centavos)
        assertNull(PagamentoDaCasa.de(devolvido.copy(valorDevolvidoCentavos = 0)))
        val andamento = PagamentoDaCasa.de(base.copy(estado = "devolucao_em_andamento", valorDevolvidoCentavos = 22_000))
        assertNotNull(andamento)
        assertNull(andamento?.valorDevolvido)
        val parte = base.copy(estado = "devolvido_em_parte")
        assertNull(PagamentoDaCasa.de(parte))
        assertNull(PagamentoDaCasa.de(parte.copy(valorDevolvidoCentavos = 0)))
        assertEquals(10_000L, PagamentoDaCasa.de(parte.copy(valorDevolvidoCentavos = 10_000))?.valorDevolvido?.centavos)
    }

    @Test
    fun `pix e valores nao aparecem em texto`() {
        val casa = base.copy(estado = "aguardando_pagamento", pix = pix)
        val profissional = dele("recebido")
        val textos = listOf(pix, casa, PagamentoDaCasa.de(casa)!!, profissional, PagamentoDoProfissional.de(profissional)!!).map { "$it" }
        for (texto in textos) {
            assertFalse(listOf("PIX-SIMULADO", "20000", "22000", "2000").any { it in texto }, texto)
        }
    }
}
