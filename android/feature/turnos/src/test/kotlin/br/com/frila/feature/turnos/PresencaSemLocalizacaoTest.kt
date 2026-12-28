package br.com.frila.feature.turnos

import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PPauT5Ll: prova pela UI Compose (`TelaMeusTurnos` + `SecaoDeCheckout`) que, quando o GPS não responde:
 * - na chegada, exibe o motivo e oferece "Tentar de novo" ou "Continuar manual" sem registrar sozinho;
 * - na saída, exibe o motivo e oferece "Tentar de novo" ou "Registrar saída sem localização" sem enviar sozinho;
 * - se a nova tentativa obtiver resposta do GPS, registra com localização.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresencaSemLocalizacaoTest {

    @get:Rule
    val compose = createComposeRule()

    private val pontoDaVaga = Coordenada(latitude = -15.7942, longitude = -47.8822)
    private val pontoProximo = Coordenada(latitude = -15.7952, longitude = -47.8822)

    private fun turnoJson(comCheckin: Boolean): String = """
        [{
            "id": "t1",
            "posicao_id": "posicao-t1",
            "vaga": {
                "id": "vaga-t1",
                "funcao": "Garçom",
                "local": "CLS 405 Bloco C",
                "regiao_administrativa": "Plano Piloto",
                "inicio_em": "2026-11-01T21:00:00Z",
                "fim_em": "2026-11-02T03:00:00Z",
                "valor_centavos": 16000,
                "ponto": {"latitude": -15.7942, "longitude": -47.8822}
            },
            "contraparte": {
                "id": "e1",
                "tipo": "estabelecimento",
                "nome": "Bar do Cerrado",
                "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}
            },
            "contato_visivel_ate": "2026-11-09T03:00:00Z",
            "a_caminho_em": null,
            "checkin_em": ${if (comCheckin) "\"2026-11-01T20:55:00Z\"" else "null"},
            "checkin_tipo": ${if (comCheckin) "\"geolocalizado\"" else "null"},
            "checkin_distancia_m": ${if (comCheckin) "10" else "null"},
            "checkin_confirmado_em": null,
            "checkout_em": null,
            "checkout_distancia_m": null,
            "verificacao": ${if (comCheckin) "\"verificado\"" else "\"pendente\""},
            "valor_acordado_centavos": 16000,
            "pode_avaliar": false,
            "estado": "confirmada",
            "avaliacao": null,
            "cancelamento": null
        }]
    """.trimIndent()

    private fun criarMeusTurnos(comCheckin: Boolean): MeusTurnosViewModel {
        val engine = MockEngine {
            respond(
                content = turnoJson(comCheckin),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val vm = MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine)),
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        runBlocking { vm.carregar().join() }
        return vm
    }

    @Test
    fun `na chegada sem resposta do GPS exibe o motivo e permite tentar de novo com localizacao`() {
        val corpos = CopyOnWriteArrayList<JsonObject>()
        val servico = ServicoTurnos(
            ClienteSupabase(
                "https://frila.supabase.co",
                "chave-teste",
                engine = MockEngine { req ->
                    corpos += Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                    respond(
                        content = """{"turno_id":"t1","tipo":"geolocalizado","verificacao":"verificado","registrado_em":"2026-11-01T20:50:00Z"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )
        var tentativa = 0
        val provedor = object : ProvedorDeLocalizacao {
            override fun temPermissaoDeLocalizacao() = true
            override fun isGpsAtivado() = true
            override suspend fun obterCoordenadaAtual() = null
            override suspend fun lerParaCheckin(): LeituraDeLocalizacao? {
                tentativa++
                return if (tentativa == 1) null else LeituraDeLocalizacao(pontoProximo, precisaoMetros = 10f, simulada = false)
            }
        }
        val meusTurnos = criarMeusTurnos(comCheckin = false)
        val agora = Instant.parse("2026-11-01T20:50:00Z")

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(
                    viewModel = meusTurnos,
                    criarCheckinViewModel = { turno ->
                        remember(turno.turnoId) {
                            CheckinViewModel(
                                turnoId = turno.turnoId,
                                coordenadaDaVaga = pontoDaVaga,
                                servicoTurnos = servico,
                                provedorDeLocalizacao = provedor,
                                instanteAtual = { agora },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                    },
                    relogio = { agora },
                )
            }
        }

        compose.onNodeWithText(TextosCheckin.BOTAO_FAZER_CHECKIN).performScrollTo().performClick()
        compose.waitForIdle()

        assertTrue("não deve registrar check-in sozinho quando GPS não responde", corpos.isEmpty())
        compose.onNodeWithText("Localização não confirmada").assertIsDisplayed()
        compose.onNodeWithText("O GPS não respondeu em 10 segundos", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Tentar de novo").assertIsDisplayed()
        compose.onNodeWithText("Continuar manual").assertIsDisplayed()

        compose.onNodeWithText("Tentar de novo").performClick()
        // A chamada HTTP do Ktor MockEngine roda fora da Main Thread: esperar o estado final na UI evita
        // corrida com `waitForIdle()` em runners mais lentos, mantendo todos os asserts intactos.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(TextosCheckin.CHECKIN_VERIFICADO).fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(1, corpos.size)
        assertEquals("111", corpos.single()["distancia_m"]!!.jsonPrimitive.content)
        compose.onNodeWithText(TextosCheckin.CHECKIN_VERIFICADO).assertIsDisplayed()
    }

    @Test
    fun `na saida sem resposta do GPS exibe o motivo e permite confirmar saida sem localizacao`() {
        val corpos = CopyOnWriteArrayList<JsonObject>()
        val servico = ServicoTurnos(
            ClienteSupabase(
                "https://frila.supabase.co",
                "chave-teste",
                engine = MockEngine { req ->
                    corpos += Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                    respond(
                        content = """{"turno_id":"t1","tipo":"geolocalizado","verificacao":"verificado","registrado_em":"2026-11-02T03:05:00Z"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )
        val provedorSemSinal = object : ProvedorDeLocalizacao {
            override fun temPermissaoDeLocalizacao() = true
            override fun isGpsAtivado() = true
            override suspend fun obterCoordenadaAtual() = null
            override suspend fun lerParaCheckin(): LeituraDeLocalizacao? = null
        }
        val meusTurnos = criarMeusTurnos(comCheckin = true)
        val agora = Instant.parse("2026-11-02T03:05:00Z")

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(
                    viewModel = meusTurnos,
                    criarCheckinViewModel = { turno ->
                        remember(turno.turnoId) {
                            CheckinViewModel(
                                turnoId = turno.turnoId,
                                coordenadaDaVaga = pontoDaVaga,
                                servicoTurnos = servico,
                                provedorDeLocalizacao = provedorSemSinal,
                                instanteAtual = { agora },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                    },
                    relogio = { agora },
                )
            }
        }

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()
        compose.waitForIdle()

        assertTrue("não deve enviar saída sem localização antes de perguntar", corpos.isEmpty())
        compose.onNodeWithText(TextosCheckoutECodigo.CHECKOUT_SEM_GPS_TITULO).assertIsDisplayed()
        compose.onNodeWithText(TextosCheckoutECodigo.CHECKOUT_SEM_GPS_SEM_SINAL).assertIsDisplayed()
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT_TENTAR_GPS_DE_NOVO).assertIsDisplayed()
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT_SEM_LOCALIZACAO).assertIsDisplayed()

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT_SEM_LOCALIZACAO).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Check-out registrado às", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(1, corpos.size)
        assertTrue(corpos.single()["distancia_m"] is JsonNull)
        compose.onNodeWithText("Check-out registrado às", substring = true).assertIsDisplayed()
    }
}
