package br.com.frila.feature.turnos.contratante

import br.com.frila.core.dominio.modelo.ResultadoCancelamento
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.SessaoDaAcao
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cancelar a posição e reabrir por atraso terminam com a tela fechada, e quem volta ao turno vê o andamento, a falha ou o aceite. */
class AcoesDaCasaForaDaTelaTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val chegou = CompletableDeferred<Unit>()
    private val liberar = CompletableDeferred<Unit>()
    private val pedidos = AtomicInteger()
    private var semRede = false
    private var lido: ContextoDoTurnoContratante? = null
    private val chave = "posicao:p1"

    private val contexto = ContextoDoTurnoContratante(
        turnoId = "t1", funcao = "Garçom", local = "SQN 108",
        inicio = Instant.parse("2031-11-12T21:00:00Z"), fim = Instant.parse("2031-11-13T03:00:00Z"),
        profissional = null, aCaminhoEm = null, checkinEm = null, checkinTipo = null, verificacao = "pendente",
        emAtraso = true, posicaoId = "p1", estadoDaPosicao = "confirmada",
    )

    private val servidor: suspend () -> ResultadoCancelamento = {
        pedidos.incrementAndGet()
        chegou.complete(Unit)
        liberar.await()
        if (semRede) throw IOException("sem rede")
        ResultadoCancelamento(posicaoId = "p1", falta = true, reaberta = true)
    }

    private fun tela(
        escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
        doPainel: ContextoDoTurnoContratante = contexto,
    ) = AcompanhamentoContratanteViewModel(
        contexto = doPainel,
        confirmar = { Result.failure(IllegalStateException("não usado")) },
        escopo = escopo,
        reabrir = { servidor() },
        cancelar = { _, _ -> servidor() },
        relogio = { Instant.parse("2031-11-12T21:20:00Z") },
        sessaoDaAcao = sessaoDaAcao,
        reler = { lido },
        envios = registro,
    )

    private fun AcompanhamentoContratanteViewModel.cancelarPosicao(): Job? {
        pedirCancelamento()
        return confirmarCancelamento("motivo sintetico")
    }

    private fun AcompanhamentoContratanteViewModel.reabrirPosicao(): Job? {
        pedirReabertura()
        return confirmarReabertura()
    }

    private suspend fun mandarESair(mandar: AcompanhamentoContratanteViewModel.() -> Job?) {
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
    fun `sair com o cancelamento no ar nao o corta, e a proxima tela mostra o aceite`() = runBlocking<Unit> {
        mandarESair { cancelarPosicao() }
        responder()

        val volta = tela()

        assertNotNull(volta.estado.value.cancelamento)
        assertTrue(volta.estado.value.contexto.posicaoCancelada)
        assertNull(registro.de(chave))
    }

    @Test
    fun `com o cancelamento no ar, quem volta ve o andamento e nao manda outro`() = runBlocking<Unit> {
        mandarESair { cancelarPosicao() }
        val volta = tela()

        assertTrue(volta.estado.value.cancelando)
        assertNull(volta.cancelarPosicao())
        assertNull(volta.reabrirPosicao())
        assertEquals(1, pedidos.get())
        responder()
        withTimeout(5_000) { volta.estado.first { it.contexto.posicaoCancelada } }
    }

    @Test
    fun `a falha do cancelamento aparece para quem volta`() = runBlocking<Unit> {
        semRede = true
        mandarESair { cancelarPosicao() }
        responder()

        val volta = tela()

        assertNotNull(volta.estado.value.avisoDoCancelamento)
        assertNull(volta.estado.value.cancelamento)
    }

    @Test
    fun `o que o servidor diz depois vence a falha guardada`() = runBlocking<Unit> {
        semRede = true
        mandarESair { cancelarPosicao() }
        responder()
        lido = contexto.copy(estadoDaPosicao = "cancelada", emAtraso = false)

        val volta = tela()

        withTimeout(5_000) { volta.estado.first { it.contexto.posicaoCancelada && it.avisoDoCancelamento == null } }
        assertNull(registro.de(chave))
    }

    @Test
    fun `com a reabertura no ar, quem volta ve o andamento, nao repete, e recebe o aceite`() = runBlocking<Unit> {
        mandarESair { reabrirPosicao() }
        val volta = tela()

        assertTrue(volta.estado.value.reabrindo)
        assertNull(volta.reabrirPosicao())
        assertEquals(1, pedidos.get())
        responder()

        withTimeout(5_000) { volta.estado.first { it.avisoDaReabertura == AvisoDaReabertura.REABERTA } }
        assertNotNull(volta.estado.value.reabertura)
    }

    @Test
    fun `o pedido de outra tela que acaba sem desfecho solta o andamento`() = runBlocking<Unit> {
        val fim = CompletableDeferred<Unit>()
        registro.enviar(chave, Any(), EstadoTurnoDoContratante(contexto, cancelando = true)) {
            fim.await()
            null
        }
        val volta = tela()
        assertTrue(volta.estado.value.cancelando)

        fim.complete(Unit)

        withTimeout(5_000) { volta.estado.first { !it.cancelando } }
    }

    @Test
    fun `sem sessao conhecida a reabertura nao sai`() {
        val tela = tela(sessaoDaAcao = { null })

        assertNull(tela.reabrirPosicao())

        assertEquals(0, pedidos.get())
        assertEquals(AvisoDaReabertura.SESSAO_EXPIRADA, tela.estado.value.avisoDaReabertura)
    }

    private suspend fun falharComOTurnoJaCancelado(mandar: AcompanhamentoContratanteViewModel.() -> Job?) {
        semRede = true
        mandarESair(mandar)
        val volta = tela(doPainel = contexto.copy(estadoDaPosicao = "cancelada", emAtraso = false))

        liberar.complete(Unit)

        withTimeout(5_000) { volta.estado.first { !it.cancelando && !it.reabrindo } }
        assertNull(volta.estado.value.avisoDoCancelamento)
        assertNull(volta.estado.value.avisoDaReabertura)
    }

    @Test
    fun `turno ja cancelado no painel, a falha da reabertura nao deixa Reabrindo`() = runBlocking<Unit> {
        falharComOTurnoJaCancelado { reabrirPosicao() }
    }

    @Test
    fun `turno ja cancelado no painel, a falha do cancelamento nao deixa Cancelando`() = runBlocking<Unit> {
        falharComOTurnoJaCancelado { cancelarPosicao() }
    }
}
