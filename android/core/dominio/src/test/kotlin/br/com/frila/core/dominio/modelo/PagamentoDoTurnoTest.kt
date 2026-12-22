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
    private val base = RespostaDoPagamentoDaCasa("pago", 20_000, 2_000, 22_000, atualizadoEm = data)

    @Test
    fun `cada estado da casa e os valores vem do servidor`() {
        val codigos = listOf("aguardando_pagamento", "pago", "vencido", "falha", "devolucao_em_andamento", "devolvido")
        val lidos = codigos.map { PagamentoDaCasa.de(base.copy(estado = it, pix = pix.takeIf { _ -> it == "aguardando_pagamento" })) }
        assertEquals(EstadoDoPagamentoDaCasa.entries, lidos.map { it?.estado })
        // Total que não é a soma: quem faz a conta é o servidor.
        val outro = PagamentoDaCasa.de(base.copy(totalCentavos = 23_500))
        assertEquals(listOf(20_000L, 2_000L, 23_500L), listOf(outro?.diaria, outro?.taxa, outro?.total).map { it?.centavos })
        assertNotNull(PagamentoDaCasa.de(base.copy(taxaCentavos = 0, totalCentavos = 20_000)))
    }

    @Test
    fun `cada estado do profissional`() {
        val codigos = listOf("aguardando_casa", "confirmado_retido", "a_caminho", "recebido", "cancelado")
        val lidos = codigos.map { PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional(it, 20_000, data)) }
        assertEquals(EstadoDoPagamentoDoProfissional.entries, lidos.map { it?.estado })
        assertEquals(20_000L, lidos.first()?.valor?.centavos)
    }

    @Test
    fun `estado desconhecido, ausente ou do outro lado nao vira pagamento`() {
        for (estado in listOf(null, "", "PAGO", "recebido", "em_analise")) {
            assertNull(PagamentoDaCasa.de(base.copy(estado = estado)), "casa: $estado")
        }
        for (estado in listOf(null, "", "pago", "em_analise")) {
            assertNull(PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional(estado, 20_000, data)), "profissional: $estado")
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
        assertNull(PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional("recebido", null, data)))
        assertNull(PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional("recebido", 0, data)))
        assertNull(PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional("recebido", 20_000, null)))
    }

    @Test
    fun `pix so existe aguardando pagamento`() {
        val aguardando = base.copy(estado = "aguardando_pagamento")
        assertNull(PagamentoDaCasa.de(aguardando))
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
    }

    @Test
    fun `pix e valores nao aparecem em texto`() {
        val casa = base.copy(estado = "aguardando_pagamento", pix = pix)
        val profissional = RespostaDoPagamentoDoProfissional("recebido", 20_000, data)
        val textos = listOf(pix, casa, PagamentoDaCasa.de(casa)!!, profissional, PagamentoDoProfissional.de(profissional)!!).map { "$it" }
        for (texto in textos) {
            assertFalse(listOf("PIX-SIMULADO", "20000", "22000", "2000").any { it in texto }, texto)
        }
    }
}
