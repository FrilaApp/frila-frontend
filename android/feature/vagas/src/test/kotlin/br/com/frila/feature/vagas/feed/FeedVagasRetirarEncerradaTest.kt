package br.com.frila.feature.vagas.feed

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoVagas
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Cartão OiL8roRZ (paridade com `FeedVagasViewModel.retirarEncerrada` do iOS):
 * vaga recusada como `409 vaga_encerrada` sai da lista imediatamente e continua fora durante o prazo
 * de 2 minutos (enquanto o agendador ainda não a fechou em `vagas_abertas`). Depois do prazo, volta
 * a valer o que o servidor devolver.
 */
class FeedVagasRetirarEncerradaTest {

    private fun vagaJson(id: String, funcao: String = "garçom") = """
        {
          "id": "$id",
          "funcao": {"id": "22222222-2222-2222-2222-222222222222", "nome": "$funcao", "categoria": "Salão"},
          "estabelecimento": {
            "id": "33333333-3333-3333-3333-333333333333",
            "tipo": "estabelecimento",
            "nome": "Bar do Cerrado",
            "reputacao": {"positivas": 7, "total": 7, "taxa_comparecimento": 1.0, "turnos_considerados": 7, "turnos_realizados": 7}
          },
          "inicio_em": "2026-11-01T21:00:00Z",
          "fim_em": "2026-11-02T03:00:00Z",
          "local": "SQN 108",
          "regiao_administrativa": "Asa Norte",
          "distancia_km": 4.2,
          "valor_centavos": 16000,
          "posicoes_abertas": 1,
          "inclusos": {"inclui_refeicao": true, "inclui_transporte": false, "exige_material_proprio": false},
          "modo": "urgencia"
        }
    """.trimIndent()

    private fun criarFeed(vagasJson: String, agora: () -> Instant): FeedVagasViewModel {
        val engine = MockEngine {
            respond(
                content = vagasJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        return FeedVagasViewModel(
            servicoVagas = ServicoVagas(cliente),
            armazenamentoPreferencias = ArmazenamentoPreferenciasFiltroEmMemoria(),
            escopo = CoroutineScope(Dispatchers.Default),
            agora = agora,
        )
    }

    @Test
    fun `vaga retirada como encerrada sai da lista na hora e nao volta durante 2 minutos mesmo se o servidor a devolver`() = runBlocking {
        var relogio = Instant.parse("2026-12-25T15:00:00Z")
        val idEncerrada = "11111111-1111-1111-1111-111111111111"
        val idAberta = "11111111-1111-1111-1111-111111111112"
        val feed = criarFeed("[${vagaJson(idEncerrada)}, ${vagaJson(idAberta)}]") { relogio }

        feed.carregar().join()
        assertEquals(listOf(idEncerrada, idAberta), feed.estado.value.vagas.map { it.id })

        // Recusada como 409 vaga_encerrada: sai imediatamente e não aparece em encontrarVagaPorId.
        feed.retirarEncerrada(idEncerrada)
        assertEquals(listOf(idAberta), feed.estado.value.vagas.map { it.id })
        assertNull(feed.encontrarVagaPorId(idEncerrada))

        // 1 minuto depois, mesmo que vagas_abertas ainda devolva a vaga, ela segue fora.
        relogio = relogio.plus(Duration.ofSeconds(60))
        feed.atualizar().join()
        assertEquals(listOf(idAberta), feed.estado.value.vagas.map { it.id })

        // Passados 2 minutos, volta a valer o que o servidor responder (posição pode reabrir em urgência).
        relogio = relogio.plus(Duration.ofSeconds(61))
        feed.atualizar().join()
        assertEquals(listOf(idEncerrada, idAberta), feed.estado.value.vagas.map { it.id })
    }

    @Test
    fun `retirar a unica vaga da lista muda o estado para VAZIO`() = runBlocking {
        val relogio = Instant.parse("2026-12-25T15:00:00Z")
        val idUnica = "11111111-1111-1111-1111-111111111111"
        val feed = criarFeed("[${vagaJson(idUnica)}]") { relogio }

        feed.carregar().join()
        assertEquals(StatusFeed.SUCESSO, feed.estado.value.status)

        feed.retirarEncerrada(idUnica)
        assertEquals(StatusFeed.VAZIO, feed.estado.value.status)
        assertTrue(feed.estado.value.vagas.isEmpty())
    }
}
