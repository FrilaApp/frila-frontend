package br.com.frila.feature.turnos

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ListaDeTurnosDaSessao
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.StatusConectividade
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A avaliação que o servidor aceitou, ou já tinha, vale na lista de turnos do aparelho sem esperar a próxima leitura. */
class AvaliacaoCorrigeAListaTest {

    private var gravada: String? = null
    private var conflito = false
    private var semLeitura = false
    private var liberar: CompletableDeferred<Unit>? = null
    private val conexao = MonitorDeConectividadeFalso()

    private fun turno(avaliacao: String?) = """
        {"id": "t1", "posicao_id": "p1",
         "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
         "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Casa sintética",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
         "valor_acordado_centavos": 16000, "estado": "cumprida", "verificacao": "verificado",
         "pode_avaliar": ${avaliacao == null}, "avaliacao": ${avaliacao?.let { avaliacaoJson(it) }}}
    """

    private fun avaliacaoJson(resposta: String) = """{"turno_id": "t1", "resposta": $resposta, "criada_em": "2031-11-03T00:00:00Z"}"""

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", monitorDeConectividade = conexao, engine = MockEngine { pedido ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (pedido.url.encodedPath.endsWith("meus_turnos")) {
                return@MockEngine respond("[${turno(gravada)}]", HttpStatusCode.OK, json)
            }
            liberar?.await()
            // A conexão cai depois de o pedido sair: a releitura falha na hora, sem repetição.
            if (semLeitura) conexao.definirStatus(StatusConectividade.SEM_CONEXAO)
            if (!conflito) return@MockEngine respond(avaliacaoJson("true"), HttpStatusCode.OK, json)
            // Outro membro votou antes, com outra resposta.
            gravada = "false"
            respond("""{"code":"avaliacao_ja_registrada","message":"x"}""", HttpStatusCode.Conflict, json)
        }),
    )
    private val sessao = ListaDeTurnosDaSessao()
    private val repositorio = RepositorioTurnos(null, sessao = sessao, buscarNaRede = servico::listarMeusTurnos)

    private fun tela() = AvaliacaoViewModel(servico, escopo = CoroutineScope(Dispatchers.Unconfined), repositorioTurnos = repositorio)

    private suspend fun avaliar() = withTimeout(5_000) { tela().avaliar("t1", true).join() }

    private suspend fun naLista() = repositorio.jaSabidos()!!.single()

    @Test
    fun `aceita, a lista passa a dizer avaliado sem reler`() = runBlocking<Unit> {
        repositorio.listar()

        avaliar()

        assertFalse(naLista().podeAvaliar)
        assertEquals(true, naLista().avaliacao?.resposta)
    }

    @Test
    fun `ja avaliado, a lista recebe a avaliacao que o servidor tem`() = runBlocking<Unit> {
        conflito = true
        repositorio.listar()

        avaliar()

        assertFalse(naLista().podeAvaliar)
        assertEquals(false, naLista().avaliacao?.resposta)
    }

    @Test
    fun `ja avaliado sem conseguir reler, a lista so deixa de oferecer`() = runBlocking<Unit> {
        conflito = true
        repositorio.listar()
        val tela = tela()
        tela.observar("t1")
        semLeitura = true

        withTimeout(5_000) { tela.avaliar("t1", true).join() }

        assertFalse(naLista().podeAvaliar)
        assertNull(naLista().avaliacao)
    }

    @Test
    fun `a resposta de uma conta que saiu nao muda a lista da seguinte`() = runBlocking<Unit> {
        repositorio.listar()
        liberar = CompletableDeferred()
        val envio = tela().avaliar("t1", true)

        sessao.limpar()
        repositorio.listar()
        liberar!!.complete(Unit)
        withTimeout(5_000) { envio.join() }

        assertTrue(naLista().podeAvaliar)
    }
}
