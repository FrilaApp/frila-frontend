package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.MotivoCancelamento
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** O cancelamento do turno termina mesmo com a tela fechada, e quem volta ao turno vê o andamento, a falha ou o aceite. */
class CancelamentoForaDaTelaTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val chegou = CompletableDeferred<Unit>()
    private val liberar = CompletableDeferred<Unit>()
    private val pedidos = CopyOnWriteArrayList<String>()
    private var recusar = false
    private var respostaPerdida = false
    private var canceladoNoServidor = false

    private val turnoJson = """
        {"id": "t1", "posicao_id": "p1",
         "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
         "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar do Zé",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
         "valor_acordado_centavos": 16000, "estado": "confirmada", "verificacao": "pendente", "pode_avaliar": false}
    """

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (pedido.url.encodedPath.endsWith("meus_turnos")) {
                val lido = if (canceladoNoServidor) turnoJson.replace("\"confirmada\"", "\"cancelada\"") else turnoJson
                return@MockEngine respond("[$lido]", HttpStatusCode.OK, json)
            }
            pedidos += pedido.url.encodedPath.substringAfterLast('/')
            chegou.complete(Unit)
            liberar.await()
            if (respostaPerdida) throw java.io.IOException("a resposta se perdeu")
            if (recusar) {
                respond("""{"code":"campo_invalido","message":"x","details":"motivo"}""", HttpStatusCode.UnprocessableEntity, json)
            } else {
                respond("""{"posicao_id":"p1","falta":false,"reaberta":true}""", HttpStatusCode.OK, json)
            }
        }),
    )

    private fun tela(escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) =
        MeusTurnosViewModel(servico, escopo = escopo, envios = registro)

    /** Abre a folha, manda o cancelamento e sai da tela com o pedido no ar. */
    private suspend fun mandarESair() {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        val tela = tela(escopoDaTela)
        withTimeout(5_000) { tela.carregar().join() }
        tela.abrirCancelamento(tela.estado.value.agendados.first())
        tela.selecionarMotivo(MotivoCancelamento.OUTRO)
        tela.atualizarDetalhes("motivo sintetico")
        tela.confirmarCancelamento()
        withTimeout(5_000) { chegou.await() }
        escopoDaTela.cancel()
    }

    private suspend fun responder() {
        liberar.complete(Unit)
        withTimeout(5_000) { registro.envios.first { it["cancelar-turno:t1"]?.situacao != Envio.Situacao.EM_ANDAMENTO } }
    }

    @Test
    fun `sair com o pedido no ar nao o corta, e a proxima tela mostra o aceite`() = runBlocking<Unit> {
        mandarESair()

        responder()
        val volta = tela()

        assertEquals("Turno cancelado sem penalidade de reputação.", volta.estado.value.mensagemFeedback)
        assertNull(registro.de("cancelar-turno:t1"), "mostrado o aceite, vale o que for lido")
    }

    @Test
    fun `a falha vai ao cartao e a folha de quem volta`() = runBlocking<Unit> {
        recusar = true
        mandarESair()

        responder()
        val volta = tela()
        withTimeout(5_000) { volta.carregar().join() }

        val aviso = "O motivo não foi aceito. Revise o texto e tente novamente."
        assertEquals(aviso, volta.estado.value.recusasDeCancelar["t1"]?.mensagem)
        volta.abrirCancelamento(volta.estado.value.agendados.first())
        assertEquals(aviso, volta.estado.value.cancelamento?.mensagemErro)
        assertEquals(MotivoCancelamento.OUTRO, volta.estado.value.cancelamento?.motivoSelecionado)

        volta.fecharCancelamento()

        assertTrue(volta.estado.value.recusasDeCancelar.isEmpty())
        assertNull(registro.de("cancelar-turno:t1"))
    }

    @Test
    fun `com o pedido no ar, quem volta ve o andamento e nao manda outro`() = runBlocking<Unit> {
        mandarESair()
        val volta = tela()
        withTimeout(5_000) { volta.carregar().join() }

        volta.abrirCancelamento(volta.estado.value.agendados.first())

        assertEquals(true, volta.estado.value.cancelamento?.enviando)
        assertNull(volta.confirmarCancelamento())
        assertEquals(listOf("cancelar_posicao"), pedidos.toList())
        responder()
        withTimeout(5_000) { volta.estado.first { it.cancelamento == null } }
        assertNotNull(volta.estado.value.historicoCompleto.firstOrNull { it.turnoId == "t1" })
    }

    @Test
    fun `depois de sair da conta a resposta nao aparece`() = runBlocking<Unit> {
        mandarESair()

        registro.limpar()
        liberar.complete(Unit)
        delay(300)
        val volta = tela()

        assertNull(volta.estado.value.mensagemFeedback)
        assertNull(registro.de("cancelar-turno:t1"))
    }

    @Test
    fun `o pedido de outra tela que acaba sem desfecho solta a folha`() = runBlocking<Unit> {
        val tela = tela()
        withTimeout(5_000) { tela.carregar().join() }
        val turno = tela.estado.value.agendados.first()
        val fim = CompletableDeferred<Unit>()
        registro.enviar("cancelar-turno:t1", Any(), EstadoCancelamentoTurno(turno, contaComoFalta = false, enviando = true)) {
            fim.await()
            null
        }
        tela.abrirCancelamento(turno)
        assertEquals(true, tela.estado.value.cancelamento?.enviando)

        fim.complete(Unit)

        withTimeout(5_000) { tela.estado.first { it.cancelamento?.enviando == false } }
    }

    @Test
    fun `turno que ja consta cancelado nao guarda o aviso de que nao cancelou`() = runBlocking<Unit> {
        respostaPerdida = true
        mandarESair()
        canceladoNoServidor = true
        responder()

        val volta = tela()
        withTimeout(5_000) { volta.carregar().join() }

        assertTrue(volta.estado.value.recusasDeCancelar.isEmpty())
        assertNull(registro.de("cancelar-turno:t1"))
    }

    @Test
    fun `quem ja voltou a lista rele quando o pedido de outra tela falha`() = runBlocking<Unit> {
        respostaPerdida = true
        mandarESair()
        val volta = tela()
        withTimeout(5_000) { volta.carregar().join() }

        canceladoNoServidor = true
        liberar.complete(Unit)

        withTimeout(5_000) { volta.estado.first { it.agendados.isEmpty() && it.recusasDeCancelar.isEmpty() } }
    }
}
