package br.com.frila.feature.turnos.pagamento

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDoProfissional
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.TelaMeusTurnos
import br.com.frila.feature.turnos.contratante.AcoesTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ConteudoTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.EstadoTurnoDoContratante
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

/** A linha do pagamento nas telas de turno que já existem: cada uma abre o lado certo, e a chave desligada não muda nada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class PagamentoNasTelasDoTurnoTest {

    @get:Rule
    val rule = createComposeRule()

    private val fonte = FonteDeTeste(
        casa = { casa("pago") },
        profissional = { RespostaDoPagamentoDoProfissional("recebido", 20_000, INICIO) },
    )

    private fun montar(fonte: FonteDoPagamento?, tela: @Composable () -> Unit) {
        rule.setContent { FrilaTheme { CompositionLocalProvider(LocalFonteDoPagamento provides fonte) { tela() } } }
        rule.waitForIdle()
    }

    private val telaDaCasa: @Composable () -> Unit = {
        ConteudoTurnoDoContratante(
            estado = EstadoTurnoDoContratante(
                contexto = ContextoDoTurnoContratante(
                    turnoId = "t1", funcao = "Garçom", local = "SQN 108", inicio = Instant.parse("2026-11-12T21:00:00Z"),
                    fim = Instant.parse("2026-11-13T03:00:00Z"), profissional = null, aCaminhoEm = null, checkinEm = null,
                    checkinTipo = null, verificacao = "verificado", emAtraso = false,
                ),
            ),
            acoes = AcoesTurnoDoContratante(),
        )
    }

    private fun telaDoProfissional(): @Composable () -> Unit {
        val turno = """
            [{"id":"t1","posicao_id":"p1",
             "vaga":{"id":"v1","funcao":"garçom","local":"CLS 405 Bloco C","regiao_administrativa":"Plano Piloto",
                     "inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z","valor_centavos":16000},
             "contraparte":{"id":"e1","tipo":"estabelecimento","nome":"Bar do Zé",
                            "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
             "contato_visivel_ate":"2026-11-09T03:00:00Z","a_caminho_em":null,"checkin_em":null,"checkin_tipo":null,
             "checkin_distancia_m":null,"checkin_confirmado_em":null,"checkout_em":null,"checkout_distancia_m":null,
             "verificacao":"verificado","valor_acordado_centavos":16000,"pode_avaliar":false,"estado":"cumprida",
             "avaliacao":null,"cancelamento":null}]
        """.trimIndent()
        val engine = MockEngine { respond(turno, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
        val cliente = ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine)
        val viewModel = MeusTurnosViewModel(ServicoTurnos(cliente), escopo = CoroutineScope(Dispatchers.Default))
        runBlocking { viewModel.carregar().join() }
        return { TelaMeusTurnos(viewModel = viewModel, criarCheckinViewModel = { error("turno cumprido não faz check-in") }) }
    }

    private fun abrirPagamento() {
        rule.onNodeWithTag("abrir-pagamento").performScrollTo().assertIsDisplayed().performClick()
        rule.waitForIdle()
    }

    @Test
    fun `o turno da casa abre o pagamento da casa`() {
        montar(fonte, telaDaCasa)
        abrirPagamento()
        rule.onNodeWithText("Pagamento confirmado").assertExists()
    }

    @Test
    fun `o historico do profissional abre o pagamento dele`() {
        montar(fonte, telaDoProfissional())
        rule.onNodeWithText("Histórico").performClick()
        rule.waitForIdle()
        abrirPagamento()
        rule.onNodeWithText("Pagamento recebido").assertExists()
    }

    @Test
    fun `com a chave desligada o turno da casa fica sem a linha`() {
        montar(null, telaDaCasa)
        assertEquals(0, rule.onAllNodesWithTag("abrir-pagamento").fetchSemanticsNodes().size)
    }

    @Test
    fun `com a chave desligada o historico do profissional fica sem a linha`() {
        montar(null, telaDoProfissional())
        rule.onNodeWithText("Histórico").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Bar do Zé", substring = true).assertExists()
        assertEquals(0, rule.onAllNodesWithTag("abrir-pagamento").fetchSemanticsNodes().size)
    }
}
