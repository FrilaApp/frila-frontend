package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.rede.VagaDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A vaga aberta sem internet é relida quando a internet volta (D65). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoListaAntigaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val monitor = MonitorDeConectividadeFalso()
    private val estadoDoFeed = MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
    @Volatile private var semRede = false
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun abrirPelaLista(detalhe: VagaDto) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns estadoDoFeed
            every { encontrarVagaPorId(VAGA_ID) } answers { vagaDaLista(VAGA_ID) }
        }
        val json = ClienteSupabase.jsonFrila.encodeToString(VagaDto.serializer(), detalhe)
        val servico = ServicoVagas(
            ClienteSupabase(
                "https://frila.supabase.co", "chave-teste",
                engine = MockEngine {
                    if (semRede) throw IOException("sem rede")
                    respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            ),
        )
        val escopo = CoroutineScope(Dispatchers.Main)
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single { BloqueiosDaSessao() }
                        viewModel { entrada }
                        viewModel { feed }
                        viewModel { (vagaId: String) ->
                            AberturaDeVagaViewModel(vagaId, buscarDetalhe = { detalhe }, escopo = escopo)
                        }
                        viewModel { params ->
                            DetalheVagaViewModel(params.get(), servico, detalhe = params.getOrNull(), escopo = escopo)
                        }
                        bloqueioDeAlvoDeTeste()
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(armazenamentoDeSessao = sessao, monitorDeConectividade = monitor, navController = nav)
            }
        }
        rule.runOnIdle { nav.navigate(Rotas.FEED) }
        rule.runOnIdle { nav.navigate(Rotas.detalhe(VAGA_ID)) }
    }

    private fun aparece(texto: String) = rule.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `aberta sem internet, a vaga e relida quando a internet volta`() {
        semRede = true
        monitor.definirStatus(StatusConectividade.SEM_CONEXAO)
        abrirPelaLista(vagaDoServidor(VAGA_ID))
        rule.waitUntil(5_000) { aparece("SQN 108") }
        assertEquals(false, aparece("Procure a gerente no balcão"))

        semRede = false
        rule.runOnIdle { monitor.definirStatus(StatusConectividade.CONECTADO) }
        rule.waitUntil(5_000) { aparece("Procure a gerente no balcão") && aparece("CLS 405 Bloco C") }
    }

    private companion object {
        const val VAGA_ID = "vaga-9"
    }
}
