package br.com.frila.app

import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** A fonte simulada só produz o que a conferência aceita, e os casos de teste manual fazem o que dizem. */
class FonteDoPagamentoSimuladaTest {

    private var agora = Instant.parse("2026-12-22T12:00:00Z")
    private fun casa(fonte: FonteDoPagamentoSimulada) = runBlocking { fonte.pagamentoDaCasa("t1") }
    private fun fonte(estado: String) = FonteDoPagamentoSimulada(estado) { agora }

    @Test
    fun `todos os estados passam na conferencia`() {
        for (estado in EstadoDoPagamentoDaCasa.entries) {
            assertEquals(estado, casa(fonte(estado.codigo))?.let(PagamentoDaCasa::de)?.estado)
        }
        for (estado in EstadoDoPagamentoDoProfissional.entries) {
            val lido = runBlocking { fonte(estado.codigo).pagamentoDoProfissional("t1") }
            assertEquals(estado, lido?.let(PagamentoDoProfissional::de)?.estado)
        }
    }

    @Test
    fun `casos de teste manual`() {
        assertNull(casa(fonte("sem_pagamento")))
        assertEquals(22_000L, casa(fonte("devolvido_com_valor"))?.let(PagamentoDaCasa::de)?.valorDevolvido?.centavos)
        assertNull(casa(fonte("qualquer"))?.let(PagamentoDaCasa::de))
        val curto = fonte("pix_curto")
        val semRede = fonte("sem_rede")
        assertEquals(10, casa(curto)?.pix?.segundosRestantes)
        assertEquals("aguardando_pagamento", casa(semRede)?.estado)
        agora = agora.plusSeconds(10)
        assertEquals("vencido", casa(curto)?.estado)
        assertThrows(IOException::class.java) { casa(semRede) }
    }

    @Test
    fun `variacoes do contrato`() {
        val tolerancia = casa(fonte("prazo_encerrado"))?.let(PagamentoDaCasa::de)
        assertEquals(EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO, tolerancia?.estado)
        assertNull(tolerancia?.pix)
        assertEquals(true, casa(fonte("pago_com_outro"))?.let(PagamentoDaCasa::de)?.outroPagamentoEmAnalise)
        val confirmado = runBlocking { fonte("em_analise_confirmado").pagamentoDoProfissional("t1") }
        assertEquals(true, confirmado?.let(PagamentoDoProfissional::de)?.turnoConfirmado)
        assertEquals("c1", runBlocking { fonte("aguardando_casa").posicaoComPagamento("c1") })
        assertNull(runBlocking { fonte("sem_pagamento").posicaoComPagamento("c1") })
    }
}
