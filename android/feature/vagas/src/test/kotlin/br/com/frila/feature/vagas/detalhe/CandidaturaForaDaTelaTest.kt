package br.com.frila.feature.vagas.detalhe

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/** A candidatura termina mesmo com a tela fechada, e quem volta à vaga vê o andamento, a falha ou o aceite. */
class CandidaturaForaDaTelaTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val chegou = CompletableDeferred<Unit>()
    private val liberar = CompletableDeferred<Unit>()
    private val pedidos = CopyOnWriteArrayList<String>()
    private var recusar = false

    private val vaga = VagaAbertaDto(
        id = "11111111-1111-1111-1111-111111111111",
        funcao = FuncaoDto(id = "f1", nome = "garçom", categoria = "Salão"),
        estabelecimento = PerfilPublicoDto(
            id = "e1",
            tipo = "estabelecimento",
            nome = "Bar do Zé",
            reputacao = ReputacaoDto(positivas = 7, total = 7, taxaComparecimento = 1.0, turnosConsiderados = 7, turnosRealizados = 7),
        ),
        inicioEm = "2031-11-01T21:00:00Z",
        fimEm = "2031-11-02T03:00:00Z",
        local = "SQN 108",
        regiaoAdministrativa = "Asa Norte",
        distanciaKm = 4.2,
        valorCentavos = 16_000,
        posicoesAbertas = 2,
        inclusos = InclusosDto(incluiRefeicao = true, incluiTransporte = false, exigeMaterialProprio = false),
        modo = "selecao",
    )

    private val chave = "candidatar:${vaga.id}"

    private val servico = ServicoVagas(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            // O detalhe da vaga não interessa aqui: a leitura fica sem resposta.
            if (!pedido.url.encodedPath.endsWith("candidatar")) awaitCancellation()
            pedidos += "candidatar"
            chegou.complete(Unit)
            liberar.await()
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (recusar) {
                respond("""{"code":"inelegivel","message":"x","details":"turno_sobreposto"}""", HttpStatusCode.UnprocessableEntity, json)
            } else {
                respond("""{"estado":"pendente","candidatura_id":"c1","posicao_id":null,"turno_id":null,"contato":null}""", HttpStatusCode.OK, json)
            }
        }),
    )

    private fun tela(escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) =
        DetalheVagaViewModel(vaga, servico, escopo = escopo, envios = registro)

    private suspend fun candidatarESair() {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        tela(escopoDaTela).candidatar()
        withTimeout(5_000) { chegou.await() }
        escopoDaTela.cancel()
    }

    private suspend fun responder() {
        liberar.complete(Unit)
        withTimeout(5_000) { registro.envios.first { it[chave]?.situacao != Envio.Situacao.EM_ANDAMENTO } }
    }

    @Test
    fun `sair com a candidatura no ar nao a corta, e a proxima tela mostra o aceite`() = runBlocking<Unit> {
        candidatarESair()

        responder()
        val volta = tela()

        assertEquals(StatusCandidatura.PENDENTE, volta.estado.value.statusCandidatura)
        assertEquals("c1", volta.estado.value.candidaturaPendenteId)
    }

    @Test
    fun `a falha aparece para quem volta a vaga`() = runBlocking<Unit> {
        recusar = true
        candidatarESair()

        responder()
        val volta = tela()

        assertEquals(StatusCandidatura.ERRO, volta.estado.value.statusCandidatura)
        assertNotNull(volta.estado.value.mensagem)
        assertEquals(true, volta.estado.value.ehConflitoHorario)
    }

    @Test
    fun `com a candidatura no ar, quem volta ve o andamento e nao manda outra`() = runBlocking<Unit> {
        candidatarESair()
        val volta = tela()

        assertEquals(StatusCandidatura.ENVIANDO, volta.estado.value.statusCandidatura)
        withTimeout(5_000) { volta.candidatar().join() }

        assertEquals(listOf("candidatar"), pedidos.toList())
        responder()
        withTimeout(5_000) { volta.estado.first { it.statusCandidatura == StatusCandidatura.PENDENTE } }
    }
}
