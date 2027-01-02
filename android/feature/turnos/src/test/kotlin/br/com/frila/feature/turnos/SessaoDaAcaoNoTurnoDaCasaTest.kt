package br.com.frila.feature.turnos

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.AvisoDaConfirmacao
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNoTurnoDaCasaTest {

    private val doToque = SessaoDaAcao("conta-a", "s1")
    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()

    private fun guardar(sessao: String) {
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"$sessao"}""".toByteArray())
        armazenamento.salvarSessao(Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-$sessao", "bearer", 3600))
    }

    private val enviados = CopyOnWriteArrayList<String>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val escopo = CoroutineScope(Dispatchers.Unconfined)
    private val inicio: Instant = Instant.parse("2026-11-01T21:00:00Z")

    private suspend fun esperar(envio: Job) = withTimeout(5_000) { envio.join() }

    private val turnos = ServicoTurnos(
        ClienteSupabase(
            "https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento,
            engine = MockEngine { pedido ->
                val operacao = pedido.url.encodedPath.substringAfterLast('/')
                enviados += operacao
                val corpo = if (operacao == "avisar_a_caminho") {
                    """{"turno_id":"t1","a_caminho_em":"2026-11-01T20:30:00Z"}"""
                } else {
                    """{"turno_id":"t1","tipo":"manual","verificacao":"verificado","registrado_em":"2026-11-01T21:05:00Z"}"""
                }
                respond(corpo, HttpStatusCode.OK, json)
            },
        ),
    )

    private fun turnoDaCasa(sessao: () -> SessaoDaAcao?) = AcompanhamentoContratanteViewModel(
        contexto = ContextoDoTurnoContratante(
            turnoId = "t1", funcao = "Garçom", local = "SQN 108",
            inicio = inicio, fim = inicio.plusSeconds(6 * 3600),
            profissional = null, aCaminhoEm = null, checkinEm = inicio, checkinTipo = "manual", verificacao = "pendente",
            emAtraso = false, posicaoId = "p1", estadoDaPosicao = "confirmada",
        ),
        confirmar = turnos::confirmarCheckinManual,
        escopo = escopo,
        sessaoDaAcao = sessao,
    )

    @Test
    fun `confirmar a presenca no turno usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = turnoDaCasa { doToque }

        esperar(tela.confirmarPresenca())

        assertEquals(AvisoDaConfirmacao.SEM_SESSAO, tela.estado.value.aviso)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.confirmarPresenca())
        assertEquals(listOf("confirmar_checkin_manual"), enviados.toList())
    }

    @Test
    fun `a presenca confirmada no turno sai`() = runBlocking<Unit> {
        guardar("s1")
        val tela = turnoDaCasa { null }

        esperar(tela.confirmarPresenca())

        assertEquals(listOf("confirmar_checkin_manual"), enviados.toList())
        assertEquals(AvisoDaConfirmacao.CONFIRMADA_AGORA, tela.estado.value.aviso)
    }

    @Test
    fun `estou a caminho usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = MeusTurnosViewModel(
            turnos, Clock.fixed(inicio.minusSeconds(3600), ZoneOffset.UTC), escopo,
            sessaoDaAcao = { doToque },
        )
        val turno = ItemTurno(
            turnoId = "t1", posicaoId = "p1", inicio = inicio, funcaoNome = "garçom", estabelecimentoNome = "Casa sintética",
            dataHorarioFormatado = "01/11 18:00", valorFormatado = "R$ 160,00", estado = "confirmada",
        )

        esperar(tela.avisarACaminho(turno)!!)

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroACaminho?.mensagem)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.avisarACaminho(turno)!!)
        assertEquals(listOf("avisar_a_caminho"), enviados.toList())
    }
}
