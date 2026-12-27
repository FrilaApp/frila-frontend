package br.com.frila.feature.entrada.recuperacao

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.codigo.ModoCodigo
import io.ktor.client.engine.mock.MockEngine
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Recuperar senha" responde sempre no mesmo tempo. Tempo simulado. */
@OptIn(ExperimentalCoroutinesApi::class)
class RespostaNoMesmoTempoTest {
    private val falha = IOException("sem rede")
    private val espera: suspend (Job) -> Unit = { delay(TEMPO_DA_RESPOSTA_MS) }

    @Test
    fun `a resposta sai em um segundo e meio, com pedido rapido, lento ou com falha`() = runTest {
        for (demora in listOf(0L, 100L, 1_400L, 9_000L)) {
            for (erro in listOf(null, falha)) {
                val inicio = currentTime
                var terminou = false
                val resposta = async {
                    CoroutineScope(backgroundScope.coroutineContext).falhaNoTempoDaResposta(espera) {
                        delay(demora)
                        terminou = true
                        erro?.let { throw it }
                    }
                }
                val vista = resposta.await()

                assertEquals("$demora $erro", TEMPO_DA_RESPOSTA_MS, currentTime - inicio)
                if (demora < TEMPO_DA_RESPOSTA_MS) assertSame("$demora", erro, vista) else assertNull("$demora", vista)
                // O pedido que ainda não terminou segue até o fim.
                advanceTimeBy(10_000)
                assertTrue("$demora $erro", terminou)
            }
        }
    }

    @Test
    fun `cancelar a tentativa cancela o pedido`() = runTest {
        var terminou = false
        val tentativa = async {
            CoroutineScope(backgroundScope.coroutineContext).falhaNoTempoDaResposta(espera) {
                delay(5_000)
                terminou = true
            }
        }
        runCurrent()
        tentativa.cancelAndJoin()
        advanceTimeBy(10_000)
        assertFalse(terminou)
    }

    /** O servidor que só responde (com falha) quando o teste manda. */
    private class ServidorCalado {
        val responder = CompletableDeferred<Unit>()
        val servico = ServicoAutenticacao(
            ClienteSupabase("https://frila.supabase.co", "chave", engine = MockEngine { responder.await(); throw IOException("sem rede") }),
        )
    }

    private fun TestScope.escopoDaTela() = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())

    private suspend fun ServidorCalado.responderTarde(escopo: CoroutineScope) {
        responder.complete(Unit)
        escopo.coroutineContext.job.children.toList().forEach { it.join() }
    }

    @Test
    fun `o pedido avanca em um segundo e meio, e o que chega depois nao muda a tela`() = runTest {
        val servidor = ServidorCalado()
        val escopo = escopoDaTela()
        val vm = RecuperacaoSenhaViewModel(servidor.servico, escopo = escopo, emailInicial = "pessoa@exemplo.test")
        vm.solicitarRecuperacao()
        advanceTimeBy(TEMPO_DA_RESPOSTA_MS - 1)
        runCurrent()
        assertTrue(vm.estado.value.carregando)
        assertFalse(vm.estado.value.avancarParaCodigo)

        advanceTimeBy(1)
        runCurrent()
        val respondida = vm.estado.value
        assertFalse(respondida.carregando)
        assertTrue(respondida.avancarParaCodigo)
        assertNull(respondida.erro)

        servidor.responderTarde(escopo)
        advanceUntilIdle()
        assertEquals(respondida, vm.estado.value)
    }

    @Test
    fun `o reenvio responde em um segundo e meio, e o que chega depois nao muda a tela`() = runTest {
        val servidor = ServidorCalado()
        val escopo = escopoDaTela()
        var relogio = Instant.parse("2026-11-24T12:00:00Z")
        val vm = CodigoViewModel(
            "pessoa@exemplo.test", servidor.servico, ArmazenamentoDeSessaoEmMemoria(),
            escopo = escopo, agora = { relogio }, modo = ModoCodigo.RECUPERACAO,
        )
        relogio = relogio.plusSeconds(61)
        vm.reenviarCodigo()
        advanceTimeBy(TEMPO_DA_RESPOSTA_MS - 1)
        runCurrent()
        assertNull(vm.estado.value.mensagemReenvio)

        advanceTimeBy(1)
        runCurrent()
        val respondida = vm.estado.value
        assertEquals("Se houver uma conta com este e-mail, enviamos um novo código.", respondida.mensagemReenvio)
        assertNull(respondida.erro)

        servidor.responderTarde(escopo)
        advanceUntilIdle()
        assertEquals(respondida, vm.estado.value)
    }
}
