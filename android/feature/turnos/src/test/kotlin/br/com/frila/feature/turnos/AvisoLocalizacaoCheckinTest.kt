package br.com.frila.feature.turnos

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisoLocalizacaoCheckinTest {

    @get:Rule
    val compose = createComposeRule()

    private val agoraDaJanela = Instant.parse("2026-11-01T20:45:00Z")
    private val fraseEsperada =
        "Usamos sua localização só neste momento, para medir a distância até o endereço da vaga. Só a distância é enviada."

    private fun turnoConfirmadoJson(): String = """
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
                "valor_centavos": 16000
            },
            "contraparte": {
                "id": "e1",
                "tipo": "estabelecimento",
                "nome": "Bar do Cerrado",
                "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}
            },
            "contato_visivel_ate": "2026-11-09T03:00:00Z",
            "a_caminho_em": null,
            "checkin_em": null,
            "checkin_tipo": null,
            "checkin_distancia_m": null,
            "checkin_confirmado_em": null,
            "checkout_em": null,
            "checkout_distancia_m": null,
            "verificacao": "pendente",
            "valor_acordado_centavos": 16000,
            "pode_avaliar": false,
            "estado": "confirmada",
            "avaliacao": null,
            "cancelamento": null
        }]
    """.trimIndent()

    private fun resultadoCheckinJson(tipo: String, verificacao: String): String = """
        {
            "turno_id": "t1",
            "tipo": "$tipo",
            "verificacao": "$verificacao",
            "registrado_em": "2026-11-01T20:45:00Z"
        }
    """.trimIndent()

    private fun criarMeusTurnos(): MeusTurnosViewModel {
        val engine = MockEngine {
            respond(
                content = turnoConfirmadoJson(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine))
        return MeusTurnosViewModel(servicoTurnos = servico, escopo = CoroutineScope(Dispatchers.Default))
    }

    private fun criarCheckin(provedor: ProvedorDeLocalizacao, engine: MockEngine): CheckinViewModel {
        val servico = ServicoTurnos(ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine))
        return CheckinViewModel(
            turnoId = "t1",
            coordenadaDaVaga = Coordenada(-15.7620, -47.8869),
            servicoTurnos = servico,
            provedorDeLocalizacao = provedor,
            instanteAtual = { agoraDaJanela },
        )
    }

    @Test
    fun `sem permissao, exibe explicacao antes do pedido do sistema e recusar segue para check-in manual`() {
        runBlocking {
            val meusTurnos = criarMeusTurnos()
            meusTurnos.carregar().join()
            val provedor = object : ProvedorDeLocalizacao {
                override suspend fun obterCoordenadaAtual(): Coordenada? = null
                override fun temPermissaoDeLocalizacao(): Boolean = false
                override fun isGpsAtivado(): Boolean = true
            }
            val engine = MockEngine {
                respond(
                    content = resultadoCheckinJson(tipo = "manual", verificacao = "pendente"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val checkin = criarCheckin(provedor, engine)
            var pedidosAoSistema = 0
            val pedido: (aoResponder: (Boolean) -> Unit) -> Unit = { responder ->
                pedidosAoSistema++
                responder(false)
            }

            compose.setContent {
                CompositionLocalProvider(LocalPedidoDePermissaoDeLocalizacao provides pedido) {
                    FrilaTheme {
                        TelaMeusTurnos(
                            viewModel = meusTurnos,
                            criarCheckinViewModel = { checkin },
                            relogio = { agoraDaJanela },
                        )
                    }
                }
            }
            compose.waitForIdle()

            // 1º toque: mostra a explicação ANTES de acionar o pedido do sistema.
            compose.onNodeWithText("Fazer check-in").performScrollTo().performClick()
            compose.waitForIdle()

            assertEquals(0, pedidosAoSistema)
            compose.onNodeWithText(fraseEsperada).assertIsDisplayed()
            compose.onNodeWithText("Continuar").assertIsDisplayed().assertHasClickAction()

            // Ao confirmar a explicação, abre o pedido do sistema; recusado, segue o caminho manual atual.
            compose.onNodeWithText("Continuar").performClick()
            compose.waitForIdle()

            assertEquals(1, pedidosAoSistema)
            compose.onNodeWithText("Permissão de localização").assertIsDisplayed()
            compose.onNodeWithText("Continuar manual").performClick()
            compose.waitUntil(5_000) { compose.waitForIdle(); checkin.estado.value.status == StatusCheckin.MANUAL_PENDENTE }
            compose.waitForIdle()

            compose.onNodeWithText("Check-in manual, aguardando confirmação do contratante").assertIsDisplayed()
        }
    }

    @Test
    fun `com permissao ja concedida, nao exibe explicacao previa`() {
        runBlocking {
            val meusTurnos = criarMeusTurnos()
            meusTurnos.carregar().join()
            val provedor = object : ProvedorDeLocalizacao {
                override suspend fun obterCoordenadaAtual(): Coordenada = Coordenada(-15.7620, -47.8869)
                override suspend fun lerParaCheckin(): LeituraDeLocalizacao =
                    LeituraDeLocalizacao(Coordenada(-15.7620, -47.8869), precisaoMetros = 10f, simulada = false)
                override fun temPermissaoDeLocalizacao(): Boolean = true
                override fun isGpsAtivado(): Boolean = true
            }
            val engine = MockEngine {
                respond(
                    content = resultadoCheckinJson(tipo = "geolocalizado", verificacao = "verificado"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val checkin = criarCheckin(provedor, engine)

            compose.setContent {
                FrilaTheme {
                    TelaMeusTurnos(
                        viewModel = meusTurnos,
                        criarCheckinViewModel = { remember { checkin } },
                        relogio = { agoraDaJanela },
                    )
                }
            }
            compose.waitForIdle()

            compose.onNodeWithText("Fazer check-in").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.waitForIdle(); checkin.estado.value.status == StatusCheckin.VERIFICADO }
            compose.waitForIdle()

            compose.onNodeWithText(fraseEsperada).assertDoesNotExist()
            compose.onNodeWithText("Check-in verificado").assertIsDisplayed()
        }
    }
}
