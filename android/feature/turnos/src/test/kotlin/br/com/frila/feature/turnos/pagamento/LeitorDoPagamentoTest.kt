package br.com.frila.feature.turnos.pagamento

import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDaCasa
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Espelha `PagamentoViewModelTests` do iOS: ordem das respostas, falhas e o prazo do Pix. */
@OptIn(ExperimentalCoroutinesApi::class)
class LeitorDoPagamentoTest {

    private val fonte = FonteDeTeste()
    private var ms = 50_000L
    private var hora = INICIO
    private val copiados = mutableListOf<String>()
    private val modelo = ModeloDoPagamentoDaCasa("t1", fonte, { ms }, { hora }) { copiados += it }
    private val leitura get() = modelo.leitor.estado.value
    private val estadoLido get() = leitura.pagamento?.estado?.codigo
    private val pix get() = modelo.pix.value

    private fun responder(vararg respostas: RespostaDoPagamentoDaCasa?) {
        val fila = respostas.toMutableList()
        fonte.casa = { if (fila.size > 1) fila.removeAt(0) else fila.first() }
    }

    private fun semRede() {
        fonte.casa = { throw IOException("sem rede") }
    }

    @Test
    fun `no zero bloqueia copiar, pede uma leitura so e nao vira vencido sozinho`() = runTest {
        responder(casa("aguardando_pagamento", pixPor = 10))
        modelo.carregar()
        assertEquals(10, pix.segundos)
        ms += 9_001
        modelo.passo()
        assertEquals(1, pix.segundos)
        assertEquals(1, fonte.leituras)
        semRede()
        ms += 999
        repeat(5) {
            modelo.passo()
            ms += 1_000
        }
        assertEquals(0, pix.segundos)
        assertEquals(2, fonte.leituras)
        modelo.copiarPix()
        assertTrue(copiados.isEmpty())
        assertEquals("aguardando_pagamento", estadoLido)
        assertTrue(leitura.desatualizado)
    }

    @Test
    fun `o prazo e conferido na hora do toque`() = runTest {
        responder(casa("aguardando_pagamento", pixPor = 10))
        modelo.carregar()
        ms += 10_000
        modelo.copiarPix()
        assertTrue(copiados.isEmpty())
        assertEquals(0, pix.segundos)
    }

    @Test
    fun `pix novo libera copiar de novo e nao herda o aviso de copiado`() = runTest {
        responder(casa("aguardando_pagamento", pixPor = 10), casa("aguardando_pagamento", em = 11, pixPor = 600, codigo = "NOVO"))
        modelo.carregar()
        modelo.copiarPix()
        assertTrue(pix.copiado)
        ms += 11_000
        modelo.passo()
        assertEquals(EstadoDoPix(segundos = 600, copiado = false), pix)
        modelo.copiarPix()
        assertEquals(listOf(CODIGO_DE_TESTE, "NOVO"), copiados)
    }

    @Test
    fun `mudar a hora do aparelho nao muda o prazo`() = runTest {
        responder(casa("aguardando_pagamento", pixPor = 600))
        modelo.carregar()
        hora = hora.plusSeconds(86_400)
        modelo.passo()
        assertEquals(600, pix.segundos)
        assertEquals(1, fonte.leituras)
    }

    @Test
    fun `a demora da rede encurta o prazo, e reler o mesmo pix mantem o aviso`() = runTest {
        fonte.casa = {
            ms += 4_000
            casa("aguardando_pagamento", pixPor = 10)
        }
        modelo.carregar()
        assertEquals(6, pix.segundos)
        modelo.copiarPix()
        modelo.carregar()
        assertTrue(pix.copiado)
    }

    @Test
    fun `servidor que repete o prazo zerado nao vira leitura a cada segundo`() = runTest {
        responder(casa("aguardando_pagamento", pixPor = 0))
        modelo.carregar()
        repeat(5) {
            modelo.passo()
            ms += 1_000
        }
        assertEquals(1, fonte.leituras)
    }

    @Test
    fun `sem pix nao ha o que copiar`() = runTest {
        responder(casa("pago"))
        modelo.carregar()
        modelo.passo()
        modelo.copiarPix()
        assertTrue(copiados.isEmpty())
        assertEquals(1, fonte.leituras)
    }

    @Test
    fun `resposta que nao da para mostrar fica neutra, mesmo depois de um estado valido`() = runTest {
        responder(casa("pago"), casa("revisao_manual", em = 1), casa("pago", em = 2), null)
        modelo.carregar()
        assertEquals("pago", estadoLido)
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Neutra, leitura.situacao)
        modelo.carregar()
        assertEquals("pago", estadoLido)
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Neutra, leitura.situacao)
    }

    @Test
    fun `falha de rede mantem o ultimo estado com a hora da leitura e sem parecer atual`() = runTest {
        responder(casa("pago"))
        modelo.carregar()
        hora = hora.plusSeconds(300)
        semRede()
        modelo.carregar()
        assertEquals("pago", estadoLido)
        assertTrue(leitura.desatualizado)
        assertEquals(INICIO, leitura.lidoEm)
        responder(casa("pago", em = 1))
        modelo.carregar()
        assertFalse(leitura.desatualizado)
        assertEquals(hora, leitura.lidoEm)
    }

    @Test
    fun `falha na primeira leitura nao mostra estado, e tentar de novo recupera`() = runTest {
        semRede()
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Falhou, leitura.situacao)
        assertFalse(leitura.emVoo)
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Falhou, leitura.situacao)
        responder(casa("pago"))
        modelo.carregar()
        assertEquals("pago", estadoLido)
    }

    @Test
    fun `resposta mais antiga nunca substitui a mais nova, nem depois de uma que nao se sabe mostrar`() = runTest {
        responder(casa("pago", em = 10), casa("vencido", em = 9), casa("revisao_manual", em = 20), casa("pago", em = 15))
        modelo.carregar()
        hora = hora.plusSeconds(60)
        modelo.carregar()
        assertEquals("pago", estadoLido)
        assertFalse(leitura.desatualizado)
        assertEquals(INICIO, leitura.lidoEm)
        modelo.carregar()
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Neutra, leitura.situacao)
    }

    @Test
    fun `resposta antiga tambem nao apaga o aviso de uma falha`() = runTest {
        responder(casa("pago", em = 10))
        modelo.carregar()
        semRede()
        modelo.carregar()
        responder(casa("vencido", em = 9))
        modelo.carregar()
        assertEquals("pago", estadoLido)
        assertTrue(leitura.desatualizado)
    }

    @Test
    fun `uma leitura por vez, e voltar do segundo plano pede outra em seguida, uma so`() = runTest {
        val porta = CompletableDeferred<Unit>()
        fonte.casa = {
            porta.await()
            casa("pago")
        }
        val primeira = launch { modelo.carregar() }
        runCurrent()
        assertTrue(leitura.emVoo)
        modelo.carregar()
        assertEquals(1, fonte.leituras)
        modelo.retomar()
        modelo.retomar()
        porta.complete(Unit)
        primeira.join()
        assertEquals(2, fonte.leituras)
        assertFalse(leitura.emVoo)
    }

    @Test
    fun `sair da tela no meio da leitura nao vira falha`() = runTest {
        fonte.casa = { CompletableDeferred<RespostaDoPagamentoDaCasa>().await() }
        val pedido = launch { modelo.carregar() }
        runCurrent()
        pedido.cancelAndJoin()
        assertEquals(SituacaoDaLeitura.Carregando, leitura.situacao)
        assertFalse(leitura.emVoo)
    }

    @Test
    fun `profissional le o lado dele`() = runTest {
        fonte.profissional = { dele("recebido") }
        val leitor = leitorDoProfissional("t1", fonte, { ms }, { hora })
        leitor.carregar()
        assertEquals("recebido", leitor.estado.value.pagamento?.estado?.codigo)
        fonte.profissional = { null }
        leitor.carregar()
        assertNull(leitor.estado.value.pagamento)
    }

    @Test
    fun `gerando o pix a tela rele sozinha, no intervalo, ate o estado mudar`() = runTest {
        responder(casa("gerando_pix"))
        modelo.carregar()
        ms += 2_999
        modelo.passo()
        assertEquals(1, fonte.leituras)
        semRede()
        ms += 1
        modelo.passo()
        assertEquals(2, fonte.leituras)
        assertEquals("gerando_pix", estadoLido)
        assertTrue(leitura.desatualizado)
        responder(casa("aguardando_pagamento", em = 6, pixPor = 900))
        ms += 3_000
        modelo.passo()
        assertEquals(900, pix.segundos)
        ms += 30_000
        modelo.passo()
        assertEquals(3, fonte.leituras)
    }

    @Test
    fun `resposta de outra posicao nao e mostrada, em nenhum dos lados`() = runTest {
        responder(casa("pago", posicao = "outra"))
        modelo.carregar()
        assertEquals(SituacaoDaLeitura.Neutra, leitura.situacao)
        fonte.profissional = { dele("recebido", posicao = "outra") }
        val leitor = leitorDoProfissional("t1", fonte, { ms }, { hora })
        leitor.carregar()
        assertEquals(SituacaoDaLeitura.Neutra, leitor.estado.value.situacao)
    }

    @Test
    fun `tempo do contador`() {
        assertEquals(listOf("0:09", "14:54", "1:02:03"), listOf(9, 894, 3_723).map(::tempo))
    }
}
