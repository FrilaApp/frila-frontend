package br.com.frila.feature.turnos

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TipoAcaoPendente
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O cancelamento guardado sem internet e recusado depois aparece no cartão do turno, com a folha de cancelar já fechada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class RecusaDeCancelarNoCartaoTest {

    @get:Rule
    val rule = createComposeRule()

    private val agora = Instant.parse("2026-10-31T12:00:00Z")
    private val escopo = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val fila = FilaDeAcoes(null)
    private var conta: String? = "conta"
    private val acao = AcaoPendente(
        TipoAcaoPendente.CANCELAMENTO_POSICAO, "conta", agora.toString(), turnoId = "t1", alvoId = "posicao-t1", motivo = "Imprevisto",
    )

    private val turnos = """
        [{"id":"t1","posicao_id":"posicao-t1",
         "vaga":{"id":"v1","funcao":"garçom","local":"CLS 405 Bloco C","regiao_administrativa":"Plano Piloto",
                 "inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z","valor_centavos":16000},
         "contraparte":{"id":"e1","tipo":"estabelecimento","nome":"Casa sintética",
                        "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
         "contato_visivel_ate":"2026-11-09T03:00:00Z","a_caminho_em":null,"checkin_em":null,"checkin_tipo":null,
         "checkin_distancia_m":null,"checkin_confirmado_em":null,"checkout_em":null,"checkout_distancia_m":null,
         "verificacao":"pendente","valor_acordado_centavos":16000,"pode_avaliar":false,"estado":"confirmada",
         "avaliacao":null,"cancelamento":null}]
    """.trimIndent()

    @After
    fun encerrar() = escopo.cancel()

    private fun viewModel(): MeusTurnosViewModel {
        val engine = MockEngine { respond(turnos, headers = headersOf(HttpHeaders.ContentType, "application/json")) }
        return MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(ClienteSupabase("https://sintetico.supabase.invalid", "chave-sintetica", engine = engine)),
            relogio = Clock.fixed(agora, ZoneOffset.UTC),
            escopo = escopo,
            filaDeAcoes = fila,
            contaAtual = { conta },
        )
    }

    private fun abrir(): MeusTurnosViewModel {
        val vm = viewModel()
        runBlocking { vm.carregar().join() }
        rule.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { error("a janela não abriu") }, relogio = { agora }, aoPedirSuporte = {})
            }
        }
        rule.waitForIdle()
        return vm
    }

    @Test
    fun `a recusa que chega com a folha fechada aparece no cartao com o texto inteiro`() {
        val vm = abrir()
        rule.onNodeWithText("Cancelar turno").assertExists()
        fila.enfileirar(acao)
        rule.waitForIdle()
        rule.onAllNodesWithTag("recusa-de-cancelar-t1").assertCountEquals(0)

        fila.recusar(acao, CodigoErroAPI.POSICAO_NAO_CANCELAVEL, presencaConfirmada = true)
        rule.waitForIdle()

        assertNull("a folha segue fechada", vm.estado.value.cancelamento)
        rule.onNodeWithTag("recusa-de-cancelar-t1").assertIsDisplayed()
        rule.onNodeWithText(CANCELAMENTO_PRESENCA_CONFIRMADA, useUnmergedTree = true).assertIsDisplayed()
        // O texto manda tocar neste botão, e o de cancelar não volta a ser oferecido.
        rule.onNodeWithText("Pedir ajuda com o turno").assertExists()
        rule.onAllNodesWithText("Cancelar turno").assertCountEquals(0)
    }

    @Test
    fun `fechar o aviso tira a recusa do cartao e a acao nao volta aos reenvios`() {
        abrir()
        fila.enfileirar(acao)
        fila.recusar(acao, CodigoErroAPI.SEM_PERMISSAO)
        rule.waitForIdle()
        rule.onNodeWithText(CANCELAMENTO_RECUSADO, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Cancelar turno").assertExists()

        rule.onNodeWithContentDescription("Fechar aviso").performClick()
        rule.waitForIdle()

        rule.onAllNodesWithTag("recusa-de-cancelar-t1").assertCountEquals(0)
        assertTrue(fila.pendentes().isEmpty())
        assertEquals(1, fila.recusadas(incluirReconhecidas = true).size)
    }

    @Test
    fun `a recusa de outra conta nao aparece`() {
        conta = "outra"
        fila.enfileirar(acao)
        fila.recusar(acao, CodigoErroAPI.SEM_PERMISSAO)

        assertTrue(viewModel().estado.value.recusasDeCancelar.isEmpty())
    }
}
