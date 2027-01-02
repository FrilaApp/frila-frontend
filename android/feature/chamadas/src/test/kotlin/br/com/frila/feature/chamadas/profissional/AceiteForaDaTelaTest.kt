package br.com.frila.feature.chamadas.profissional

import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** O aceite da chamada termina mesmo com a tela fechada, e quem volta à chamada vê o andamento, a falha ou o aceite. */
class AceiteForaDaTelaTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val chegou = CompletableDeferred<Unit>()
    private val liberar = CompletableDeferred<Unit>()
    private val chave = "responder-chamada:${Fixtures.CHAMADA}"

    private fun rede(resposta: Pair<HttpStatusCode, String>) = RedeDeTeste().apply {
        ok("/rpc/detalhe_chamada", Fixtures.detalheChamadaJson())
        resposta("/rpc/responder_chamada") {
            chegou.complete(Unit)
            liberar.await()
            respond(resposta.second, resposta.first, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    }

    private fun tela(rede: RedeDeTeste, escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) = ChamadaRecebidaViewModel(
        chamadaId = Fixtures.CHAMADA,
        detalhar = rede.servico::detalheChamada,
        responder = rede.servico::responderChamada,
        agora = { Instant.parse("2026-11-16T22:00:00Z") },
        escopo = escopo,
        envios = registro,
    )

    private suspend fun aceitarESair(rede: RedeDeTeste) {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        val tela = tela(rede, escopoDaTela)
        withTimeout(5_000) { tela.carregar().join() }
        tela.aceitar()
        withTimeout(5_000) { chegou.await() }
        escopoDaTela.cancel()
    }

    private suspend fun responder() {
        liberar.complete(Unit)
        withTimeout(5_000) { registro.envios.first { it[chave]?.situacao != Envio.Situacao.EM_ANDAMENTO } }
    }

    @Test
    fun `sair com o aceite no ar nao o corta, e a proxima tela mostra o turno`() = runBlocking<Unit> {
        val rede = rede(HttpStatusCode.OK to Fixtures.resultadoJson("aceita"))
        aceitarESair(rede)

        responder()
        val volta = tela(rede)

        assertEquals(Fixtures.TURNO, volta.estado.value.resultado?.turnoId)
        assertTrue(volta.estado.value.chamadaAceita)
    }

    @Test
    fun `a falha aparece para quem volta, mesmo depois de a tela reler`() = runBlocking<Unit> {
        val rede = rede(HttpStatusCode.UnprocessableEntity to Fixtures.erro("inelegivel", "turno_sobreposto"))
        aceitarESair(rede)

        responder()
        val volta = tela(rede)
        withTimeout(5_000) { volta.carregar().join() }

        assertEquals(TextosChamadaProfissional.INELEGIVEL_TURNO_SOBREPOSTO, volta.estado.value.erro)
    }

    @Test
    fun `com o aceite no ar, quem volta ve o andamento e nao manda outro`() = runBlocking<Unit> {
        val rede = rede(HttpStatusCode.OK to Fixtures.resultadoJson("aceita"))
        aceitarESair(rede)
        val volta = tela(rede)
        withTimeout(5_000) { volta.carregar().join() }

        assertTrue(volta.estado.value.respondendo)
        volta.aceitar()

        assertEquals(1, rede.doCaminho("/rpc/responder_chamada").size)
        responder()
        withTimeout(5_000) { volta.estado.first { it.resultado?.turnoId == Fixtures.TURNO } }
    }

    @Test
    fun `o detalhe que chega depois da falha nao a apaga`() = runBlocking<Unit> {
        val soltarDetalhe = CompletableDeferred<Unit>()
        var leituras = 0
        val rede = rede(HttpStatusCode.UnprocessableEntity to Fixtures.erro("inelegivel", "turno_sobreposto")).apply {
            resposta("/rpc/detalhe_chamada") {
                if (++leituras > 1) soltarDetalhe.await()
                respond(Fixtures.detalheChamadaJson(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        aceitarESair(rede)
        val volta = tela(rede)
        val leitura = volta.carregar()

        responder()
        withTimeout(5_000) { volta.estado.first { it.erro != null } }
        soltarDetalhe.complete(Unit)
        withTimeout(5_000) { leitura.join() }

        assertEquals(TextosChamadaProfissional.INELEGIVEL_TURNO_SOBREPOSTO, volta.estado.value.erro)
    }
}
