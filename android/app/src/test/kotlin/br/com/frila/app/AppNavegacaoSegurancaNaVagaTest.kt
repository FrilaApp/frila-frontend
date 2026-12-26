package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.chamadas.casa.PerfilPublicoViewModel
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.suporte.BloqueioDeAlvoViewModel
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.TextosSuporte
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.detalhe.TextosVagaIndisponivel
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.core.module.Module
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O bloqueio avulso num grafo montado à mão: o detalhe da vaga e o perfil da casa oferecem "Bloquear" (D06). */
internal fun Module.bloqueioDeAlvoDeTeste(
    bloqueios: BloqueiosDaSessao = BloqueiosDaSessao(),
    aoBloquear: (tipo: String, id: String) -> Unit = { _, _ -> },
) {
    viewModel { (alvoTipo: TipoDeAlvo, alvoId: String) ->
        BloqueioDeAlvoViewModel(
            alvoTipo = alvoTipo,
            alvoId = alvoId,
            bloquear = { tipo, id ->
                bloqueios.registrandoAposSucesso(tipo, id) {
                    aoBloquear(tipo, id)
                    BloqueioDto(tipo, id, "2026-11-10T12:00:00Z")
                }
            },
            bloqueios = bloqueios,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
    }
}

/**
 * D06: a pessoa denuncia ou bloqueia a casa antes de ter turno com ela, no detalhe da vaga (vindo da lista e aberto pelo id) e no
 * perfil que o nome da casa abre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoSegurancaNaVagaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val bloqueiosDaSessao = BloqueiosDaSessao()
    private val pedidos = mutableListOf<Pair<String, String>>()
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun montar(rotas: List<String>) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaDaLista(VAGA_ID)
        }
        val servico = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("{}") }))
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single { bloqueiosDaSessao }
                        viewModel { entrada }
                        viewModel { feed }
                        viewModel { (vagaId: String) ->
                            AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
                        }
                        viewModel { params -> DetalheVagaViewModel(params.get(), servico, detalhe = params.getOrNull(), escopo = escopo) }
                        viewModel { (id: String) -> PerfilPublicoViewModel(id = id, buscar = { casaDeTeste(it) }, escopo = escopo) }
                        viewModel { (alvoTipo: TipoDeAlvo, alvoId: String, turnoId: String?, chamadaId: String?, fotoId: String?) ->
                            DenunciaViewModel(
                                alvoTipo = alvoTipo, alvoId = alvoId, denunciar = { error("nenhuma denúncia neste teste") },
                                bloquear = { _, _ -> error("nenhum bloqueio pela denúncia neste teste") },
                                turnoId = turnoId, chamadaId = chamadaId, fotoId = fotoId, escopo = escopo,
                            )
                        }
                        bloqueioDeAlvoDeTeste(bloqueiosDaSessao) { tipo, id -> pedidos += tipo to id }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(armazenamentoDeSessao = sessao, monitorDeConectividade = MonitorDeConectividadeFalso(), navController = nav)
            }
        }
        rotas.forEach { rota -> rule.runOnIdle { nav.navigate(rota) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("casa-denunciar").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun verificarDenuncia() {
        rule.onNodeWithTag("casa-bloquear").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("casa-denunciar").performScrollTo().performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            val entrada = nav.currentBackStackEntry!!
            assertEquals(Rotas.DENUNCIA, entrada.destination.route)
            assertEquals("estabelecimento", entrada.arguments?.getString("alvoTipo"))
            assertEquals("e1", entrada.arguments?.getString("alvoId"))
            assertNull(entrada.arguments?.getString("turnoId"))
            assertEquals(VAGA_ID, entrada.arguments?.getString("vagaId"))
            assertEquals(VAGA_ID, entrada.savedStateHandle.get<String>("vagaId"))
        }
    }

    private fun bloquear() {
        rule.onNodeWithTag("casa-bloquear").performScrollTo().performClick()
        assertEquals("o toque sozinho não bloqueia", emptyList<Pair<String, String>>(), pedidos)
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_CONFIRMAR).performClick()
        rule.waitForIdle()
        assertEquals(listOf("estabelecimento" to "e1"), pedidos)
    }

    private fun verificarQueAVagaSaiu() {
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(TextosVagaIndisponivel.CASA_BLOQUEADA_MENSAGEM).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, rule.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `vaga vinda da lista deixa denunciar a casa`() {
        montar(listOf(Rotas.FEED, Rotas.detalhe(VAGA_ID)))
        verificarDenuncia()
    }

    @Test
    fun `vaga aberta pelo id deixa denunciar a casa`() {
        montar(listOf(Rotas.detalhe(VAGA_ID)))
        verificarDenuncia()
    }

    @Test
    fun `perfil da casa deixa denunciar sem vagaId e bloquear`() {
        montar(listOf(Rotas.perfilDaCasa("e1")))
        rule.onNodeWithTag("casa-denunciar").performScrollTo().performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            val entrada = nav.currentBackStackEntry!!
            assertEquals(Rotas.DENUNCIA, entrada.destination.route)
            assertNull(entrada.arguments?.getString("vagaId"))
            assertNull(entrada.savedStateHandle.get<String>("vagaId"))
        }
    }

    @Test
    fun `perfil da casa deixa denunciar e bloquear`() {
        montar(listOf(Rotas.perfilDaCasa("e1")))
        bloquear()
        rule.onNodeWithTag("casa-bloqueado").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("casa-denunciar").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `bloquear na vaga vinda da lista tira a vaga da tela`() {
        montar(listOf(Rotas.FEED, Rotas.detalhe(VAGA_ID)))
        bloquear()
        verificarQueAVagaSaiu()
    }

    @Test
    fun `bloquear na vaga aberta pelo id tira a vaga da tela`() {
        montar(listOf(Rotas.detalhe(VAGA_ID)))
        bloquear()
        verificarQueAVagaSaiu()
    }

    private companion object {
        const val VAGA_ID = "vaga-9"
    }
}
