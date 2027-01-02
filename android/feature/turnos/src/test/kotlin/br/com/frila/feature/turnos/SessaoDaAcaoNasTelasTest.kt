package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.MotivoCancelamento
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** O envio de cada tela confere a sessão; quando não confere, a tela diz e aceita novo toque. */
class SessaoDaAcaoNasTelasTest {

    private val doToque = SessaoDaAcao("conta-a", "s1")
    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()

    /** A sessão guardada no aparelho, que o cliente confere com a do toque em cada envio. */
    private fun guardar(sessao: String) {
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"$sessao"}""".toByteArray())
        armazenamento.salvarSessao(Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-$sessao", "bearer", 3600))
    }

    private val enviados = CopyOnWriteArrayList<String>()
    private val turnoJson = """
        {"id": "t1", "posicao_id": "p1",
         "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
         "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar do Zé",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
         "valor_acordado_centavos": 16000, "estado": "confirmada", "verificacao": "pendente", "pode_avaliar": false}
    """
    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine { pedido ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            val operacao = pedido.url.encodedPath.substringAfterLast('/')
            if (operacao == "meus_turnos") return@MockEngine respond("[$turnoJson]", HttpStatusCode.OK, json)
            enviados += operacao
            if (operacao == "cancelar_posicao") {
                respond("""{"posicao_id":"p1","falta":false,"reaberta":true}""", HttpStatusCode.OK, json)
            } else {
                respond("""{"code":"erro","message":"x"}""", HttpStatusCode.InternalServerError, json)
            }
        }),
    )

    @Test
    fun `a avaliacao confere a sessao e aceita novo toque`() = runBlocking<Unit> {
        guardar("s2")
        val tela = AvaliacaoViewModel(servico, escopo = CoroutineScope(Dispatchers.Unconfined), sessaoDaAcao = { doToque })

        withTimeout(5_000) { tela.avaliar("t1", true).join() }

        assertEquals(StatusAvaliacao.ERRO, tela.estado.value.status)
        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagemErro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        withTimeout(5_000) { tela.avaliar("t1", true).join() }
        assertEquals(listOf("avaliar"), enviados.toList())
    }

    @Test
    fun `o cancelamento em Meus turnos confere a sessao e aceita novo toque`() = runBlocking<Unit> {
        guardar("s2")
        val tela = MeusTurnosViewModel(servico, escopo = CoroutineScope(Dispatchers.Unconfined), sessaoDaAcao = { doToque })
        withTimeout(5_000) { tela.carregar().join() }
        tela.abrirCancelamento(tela.estado.value.agendados.first())
        tela.selecionarMotivo(MotivoCancelamento.OUTRO)
        tela.atualizarDetalhes("motivo sintetico")

        withTimeout(5_000) { tela.confirmarCancelamento()!!.join() }

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.cancelamento?.mensagemErro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        withTimeout(5_000) { tela.confirmarCancelamento()!!.join() }
        assertEquals(listOf("cancelar_posicao"), enviados.toList())
        assertNull(tela.estado.value.cancelamento)
    }

    @Test
    fun `o cancelamento da posicao pela casa confere a sessao e aceita novo toque`() = runBlocking<Unit> {
        var chamadas = 0
        val tela = AcompanhamentoContratanteViewModel(
            contexto = ContextoDoTurnoContratante(
                turnoId = "t1", funcao = "Garçom", local = "SQN 108",
                inicio = Instant.parse("2031-11-12T21:00:00Z"), fim = Instant.parse("2031-11-13T03:00:00Z"),
                profissional = null, aCaminhoEm = null, checkinEm = null, checkinTipo = null, verificacao = null,
                emAtraso = false, posicaoId = "p1", estadoDaPosicao = "confirmada",
            ),
            confirmar = { Result.failure(IllegalStateException("fora deste teste")) },
            cancelar = { _, _ -> chamadas++; throw SessaoMudou() },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            sessaoDaAcao = { doToque },
        )

        repeat(2) {
            tela.pedirCancelamento()
            withTimeout(5_000) { tela.confirmarCancelamento("motivo sintetico")!!.join() }
            assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.avisoDoCancelamento)
            assertEquals(false, tela.estado.value.cancelando)
        }

        assertEquals(2, chamadas)
    }
}
