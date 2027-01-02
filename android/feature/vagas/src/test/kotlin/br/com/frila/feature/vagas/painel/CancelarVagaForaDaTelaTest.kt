package br.com.frila.feature.vagas.painel

import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.VagaCanceladaDto
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** O cancelamento da vaga termina mesmo com a tela fechada, e quem volta à vaga vê o andamento, a falha ou o aceite. */
class CancelarVagaForaDaTelaTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val chegou = CompletableDeferred<Unit>()
    private val liberar = CompletableDeferred<Unit>()
    private val pedidos = AtomicInteger()
    private var semRede = false
    private val chave = "cancelar-vaga:v1"

    private fun tela(escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) = CancelarVagaViewModel(
        vagaId = "v1",
        inicioDaVaga = Instant.parse("2031-11-01T21:00:00Z"),
        cancelar = { _, _ ->
            pedidos.incrementAndGet()
            chegou.complete(Unit)
            liberar.await()
            if (semRede) throw IOException("sem rede")
            VagaCanceladaDto("v1", "cancelada", 1)
        },
        relogio = { Instant.parse("2031-10-01T12:00:00Z") },
        escopo = escopo,
        envios = registro,
    )

    private fun CancelarVagaViewModel.mandar(): Job? {
        escolherMotivo(motivos.first())
        mudarDetalhes("motivo sintetico")
        return confirmar()
    }

    private suspend fun mandarESair() {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        tela(escopoDaTela).mandar()
        withTimeout(5_000) { chegou.await() }
        escopoDaTela.cancel()
    }

    private suspend fun responder() {
        liberar.complete(Unit)
        withTimeout(5_000) { registro.envios.first { it[chave]?.situacao != Envio.Situacao.EM_ANDAMENTO } }
    }

    @Test
    fun `sair com o pedido no ar nao o corta, e a proxima tela mostra o aceite`() = runBlocking<Unit> {
        mandarESair()
        responder()

        val volta = tela()

        assertTrue(volta.estado.value.concluida)
        assertNull(registro.de(chave))
    }

    @Test
    fun `com o pedido no ar, quem volta ve o andamento e nao manda outro`() = runBlocking<Unit> {
        mandarESair()
        val volta = tela()

        assertTrue(volta.estado.value.enviando)
        assertNull(volta.mandar())
        assertEquals(1, pedidos.get())
        responder()
        withTimeout(5_000) { volta.estado.first { it.concluida } }
    }

    @Test
    fun `a falha aparece para quem volta, com o motivo que foi escrito`() = runBlocking<Unit> {
        semRede = true
        mandarESair()
        responder()

        val volta = tela()

        assertEquals(TextosCancelarVaga.FALHA_GENERICA, volta.estado.value.erro)
        assertEquals("motivo sintetico", volta.estado.value.detalhes)
        assertTrue(volta.estado.value.podeConfirmar)
    }

    @Test
    fun `o pedido de outra tela que acaba sem desfecho solta o Enviando`() = runBlocking<Unit> {
        val fim = CompletableDeferred<Unit>()
        registro.enviar(chave, Any(), EstadoCancelarVaga(aviso = "", enviando = true)) {
            fim.await()
            null
        }
        val volta = tela()
        assertTrue(volta.estado.value.enviando)

        fim.complete(Unit)

        withTimeout(5_000) { volta.estado.first { !it.enviando } }
    }

    @Test
    fun `o painel a vista rele quando o pedido da casa termina`() = runBlocking<Unit> {
        val leituras = AtomicInteger()
        val painel = MinhasVagasViewModel(
            estabelecimentoId = "casa",
            buscarPainel = { _, _, _ ->
                leituras.incrementAndGet()
                Result.success(PainelDto("casa", emptyList(), emptyList()))
            },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            envios = registro,
        )
        withTimeout(5_000) { painel.carregar().join() }
        val fim = CompletableDeferred<Unit>()
        registro.enviar(chave, Any()) {
            fim.await()
            null
        }

        fim.complete(Unit)

        withTimeout(5_000) { while (leituras.get() < 2) kotlinx.coroutines.delay(10) }
    }
}
