package br.com.frila.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.*
import br.com.frila.core.seguranca.*
import io.mockk.coEvery
import io.mockk.mockk
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CompletableDeferred
import java.util.Base64
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DocumentoGuardaNavegacaoTest {
    @get:Rule(order = 0) val activity = RegistraActivityDeTeste()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private val fila = FilaDeAcoes(null)
    private val sessao = ArmazenamentoDeSessaoEmMemoria().apply {
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u1"}""".toByteArray())
        salvarSessao(Sessao("sintetico.$payload.assinatura", "refresh-sintetico", "bearer", 3600))
    }
    private fun montar(guarda: GuardaDocumento, ligado: Boolean = true, turnos: ServicoTurnos? = null, inicio: String = Rotas.MEUS_TURNOS) {
        rule.setContent {
            KoinApplication(application = { modules(module { single { fila }; if (turnos != null) single { turnos } }) }) {
                nav = rememberNavController()
                val liberado = conferirDocumentoDaRota(ligado, guarda, nav, sessao, StatusConectividade.CONECTADO)
                CompositionLocalProvider(LocalDocumentoLiberado provides liberado) {
                    NavHost(nav, startDestination = inicio) {
                        composable(Rotas.MEUS_TURNOS) { RotaProtegida(GuardaBiometrico(true)) { Text("Presença liberada") } }
                        composable(Rotas.DOCUMENTO) { Text("Documento obrigatório") }
                    }
                }
            }
        }
    }

    private fun guardaSimulada(liberada: Boolean = false) =
        mockk<GuardaDocumento> { io.mockk.every { liberaDeImediato(any()) } returns liberada }

    @Test
    fun semPendenciaConhecidaMostraODestinoEnquantoReconfere() {
        val resposta = CompletableDeferred<DecisaoDocumento>()
        val guarda = guardaSimulada(liberada = true)
        coEvery { guarda.avaliar(any(), any()) } coAnswers { resposta.await() }
        montar(guarda)
        rule.onNodeWithText("Presença liberada").assertExists()
        resposta.complete(DecisaoDocumento(Rotas.DOCUMENTO))
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DOCUMENTO }
    }

    @Test
    fun naoCompoeDestinoEnquantoConfereENavegaAoDocumento() {
        val resposta = CompletableDeferred<DecisaoDocumento>()
        val guarda = guardaSimulada()
        coEvery { guarda.avaliar(any(), any()) } coAnswers { resposta.await() }
        montar(guarda)
        rule.onNodeWithText("Presença liberada").assertDoesNotExist()
        resposta.complete(DecisaoDocumento(Rotas.DOCUMENTO))
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DOCUMENTO }
    }

    @Test
    fun esvaziarFilaReavaliaSemNavegarENaoApagaOutraConta() {
        val acao = AcaoPendente(TipoAcaoPendente.CHECKOUT, "u1", "2026-12-16T12:00:00Z", turnoId = "t1")
        val outra = acao.copy(id = "outra", contaId = "u2")
        fila.enfileirar(acao); fila.enfileirar(outra)
        val conta = UsuarioDto("u1", "profissional", "Pessoa", email = "p@example.test", nascimento = "1990-01-01", estado = "ativa", faltaDocumento = true)
        montar(GuardaDocumento({ conta }, { emptyList() }, fila::pendentes, { "u1" }))
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Presença liberada")).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { fila.remover(acao.id) }
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DOCUMENTO }
        assertEquals(listOf(outra), fila.pendentes())
    }

    @Test
    fun expirarJanelaReavaliaSemTrocarRota() {
        val guarda = guardaSimulada()
        coEvery { guarda.avaliar(any(), any()) } returnsMany listOf(DecisaoDocumento(reavaliarEmMs = 10), DecisaoDocumento(Rotas.DOCUMENTO))
        montar(guarda)
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DOCUMENTO }
    }
    @Test
    fun checkoutOnlineReavaliaPeloServico() {
        var terminou = false
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = io.ktor.client.engine.mock.MockEngine {
            terminou = true
            respond("""{"turno_id":"t1","tipo":"checkout","verificacao":"pendente","registrado_em":"2026-12-16T12:00:00Z"}""",
                io.ktor.http.HttpStatusCode.OK, io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"))
        })
        val guarda = guardaSimulada()
        coEvery { guarda.avaliar(any(), any()) } answers { if (terminou) DecisaoDocumento(Rotas.DOCUMENTO) else DecisaoDocumento() }
        val turnos = ServicoTurnos(cliente)
        try {
            montar(guarda, turnos = turnos)
            rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Presença liberada")).fetchSemanticsNodes().isNotEmpty() }
            kotlinx.coroutines.runBlocking { turnos.fazerCheckout("t1", null, "2026-12-16T12:00:00Z") }
            rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DOCUMENTO }
        } finally { cliente.close() }
    }

    @Test
    fun irDoDocumentoAMeusTurnosConfereUmaVezSo() {
        var contas = 0
        var leituras = 0
        val agora = java.time.Instant.parse("2026-12-16T12:00:00Z")
        val conta = UsuarioDto("u1", "profissional", "Pessoa", email = "p@example.test", nascimento = "1990-01-01", estado = "ativa", faltaDocumento = true)
        val turno = TurnoDto("t1", "p1", VagaResumoDto("v1", "Função", "Local", "Região",
            agora.toString(), agora.plusSeconds(3600).toString(), 10000), mockk(relaxed = true),
            verificacao = "pendente", valorAcordadoCentavos = 10000, podeAvaliar = false, estado = "confirmada")
        val guarda = GuardaDocumento(
            { contas++; kotlinx.coroutines.delay(7_900); conta },
            { leituras++; kotlinx.coroutines.delay(7_900); listOf(turno) },
            { emptyList() }, { "u1" }, { agora })
        rule.mainClock.autoAdvance = false
        montar(guarda, inicio = Rotas.DOCUMENTO)
        rule.mainClock.advanceTimeBy(17_000) // uma conferência (15,8 s) e a navegação; duas pediriam 31,6 s
        rule.onNodeWithText("Presença liberada").assertExists()
        assertEquals(Rotas.MEUS_TURNOS, nav.currentDestination?.route)
        assertEquals(1, contas)
        assertEquals(1, leituras)
    }

    @Test
    fun flagOffNaoConsultaGuarda() {
        val guarda = guardaSimulada()
        montar(guarda, ligado = false)
        rule.onNodeWithText("Presença liberada").assertExists()
        io.mockk.coVerify(exactly = 0) { guarda.avaliar(any(), any()) }
    }

}
