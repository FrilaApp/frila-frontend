package br.com.frila.app

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.ControleSessaoNotificacao
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Regressão pela navegação real (`AppNavegacao`) para OiL8roRZ / #1714:
 * ao receber `409 vaga_encerrada` na candidatura e voltar ao feed pelo botão principal
 * ("Ver outras vagas perto de você"), pela seta Voltar do topo ou após outra recusa que volta ao feed,
 * a entrada de `Rotas.FEED` e seu `FeedVagasViewModel` são preservados — a vaga encerrada não volta
 * a aparecer na lista enquanto durar a janela de retirada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoRetirarVagaEncerradaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns true
        every { isBiometriaAtivada() } returns false
    }
    private val escoposDoTeste = mutableListOf<CoroutineScope>()

    @Before
    fun limparAntes() {
        ControleSessaoNotificacao.resetarParaTestes()
        runCatching { stopKoin() }
    }

    @After
    fun limparDepois() {
        escoposDoTeste.forEach { it.cancel() }
        escoposDoTeste.clear()
        shadowOf(Looper.getMainLooper()).idle()
        encerrarOsClientesDoTeste()
        runCatching { stopKoin() }
    }

    private fun criarServico(
        erroCandidatar: () -> Pair<HttpStatusCode, String>,
        antesDeResponderFeed: (suspend () -> Unit)? = null,
    ): ServicoVagas {
        val jsonLista = ClienteSupabase.jsonFrila.encodeToString(
            ListSerializer(VagaAbertaDto.serializer()),
            listOf(VAGA_ENCERRADA, VAGA_ABERTA),
        )
        val cliente = clienteSupabaseDeTeste(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/rpc/vagas_abertas") -> {
                        antesDeResponderFeed?.invoke()
                        respond(
                            content = jsonLista,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/rpc/candidatar") -> {
                        val (status, corpo) = erroCandidatar()
                        respond(
                            content = corpo,
                            status = status,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        return ServicoVagas(cliente)
    }

    private fun montarFeedReal(
        antesDeResponderFeed: (suspend () -> Unit)? = null,
        aguardarListaInicial: Boolean = true,
        erroCandidatar: () -> Pair<HttpStatusCode, String>,
    ): NavHostController {
        lateinit var nav: NavHostController
        val entrada = mockk<EntradaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntrada())
        }
        val servico = criarServico(erroCandidatar, antesDeResponderFeed = antesDeResponderFeed)
        // Dispatchers.Main.immediate (igual ao viewModelScope em produção): impede que a retomada do Ktor MockEngine
        // em thread de fundo (como ocorria com Dispatchers.Unconfined) mude o estado do feed no meio da medição da LazyColumn.
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { escoposDoTeste += it }
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            viewModel { entrada }
            // Instância real de FeedVagasViewModel ligada ao NavBackStackEntry de Rotas.FEED:
            // se a navegação destruir Rotas.FEED com popUpTo(inclusive = true), cria uma nova instância e perde `retiradas`.
            viewModel { FeedVagasViewModel(servicoVagas = servico, escopo = escopo) }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
            }
            bloqueioDeAlvoDeTeste()
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servico,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                )
            }
        }
        rule.setContent {
            KoinApplication(application = { modules(modulo) }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                )
            }
        }
        if (aguardarListaInicial) {
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        }
        return nav
    }

    private fun esperarRota(nav: NavHostController, rota: String) {
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            nav.currentDestination?.route == rota
        }
    }

    private fun candidatarNaVaga(nomeEstabelecimento: String) {
        // VAGA_ENCERRADA e VAGA_ABERTA estão em modo "urgencia", cujo botão principal é "Aceitar turno".
        rule.onNodeWithText(nomeEstabelecimento, substring = true).performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Aceitar turno").performClick()
    }

    @Test
    fun `voltar pelo botao principal de vaga encerrada mantem a vaga retirada do feed`() {
        val nav = montarFeedReal { HttpStatusCode.Conflict to ERRO_ENCERRADA }

        candidatarNaVaga(VAGA_ENCERRADA.estabelecimento.nome)
        esperarRota(nav, Rotas.VAGA_ENCERRADA)

        rule.onNodeWithTag("voltar-para-lista").performClick()
        esperarRota(nav, Rotas.FEED)
        rule.waitForIdle()

        assertEquals(Rotas.FEED, nav.currentDestination?.route)
        rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).assertCountEquals(0)
        rule.onNodeWithText(VAGA_ABERTA.estabelecimento.nome, substring = true).assertExists()
    }

    @Test
    fun `voltar pela seta do topo de vaga encerrada mantem a vaga retirada do feed`() {
        val nav = montarFeedReal { HttpStatusCode.Conflict to ERRO_ENCERRADA }

        candidatarNaVaga(VAGA_ENCERRADA.estabelecimento.nome)
        esperarRota(nav, Rotas.VAGA_ENCERRADA)

        rule.onNodeWithContentDescription("Voltar").performClick()
        esperarRota(nav, Rotas.FEED)
        rule.waitForIdle()

        assertEquals(Rotas.FEED, nav.currentDestination?.route)
        rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).assertCountEquals(0)
        rule.onNodeWithText(VAGA_ABERTA.estabelecimento.nome, substring = true).assertExists()
    }

    @Test
    fun `voltar de vaga preenchida preserva a vaga encerrada ja retirada do feed`() {
        var chamadas = 0
        val nav = montarFeedReal {
            chamadas += 1
            if (chamadas == 1) HttpStatusCode.Conflict to ERRO_ENCERRADA
            else HttpStatusCode.Conflict to ERRO_PREENCHIDA
        }

        // 1ª candidatura: vaga encerrada sai da lista
        candidatarNaVaga(VAGA_ENCERRADA.estabelecimento.nome)
        esperarRota(nav, Rotas.VAGA_ENCERRADA)
        rule.onNodeWithTag("voltar-para-lista").performClick()
        esperarRota(nav, Rotas.FEED)
        rule.waitForIdle()
        rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).assertCountEquals(0)

        // 2ª candidatura: outra vaga volta preenchida; clicar no botão principal não pode recriar o feed e trazer a 1ª de volta
        candidatarNaVaga(VAGA_ABERTA.estabelecimento.nome)
        esperarRota(nav, Rotas.VAGA_PREENCHIDA)
        rule.onNodeWithTag("voltar-para-lista").performClick()
        esperarRota(nav, Rotas.FEED)
        rule.waitForIdle()

        rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).assertCountEquals(0)
        rule.onNodeWithText(VAGA_ABERTA.estabelecimento.nome, substring = true).assertExists()
    }

    @Test
    fun `voltar ao feed sem feed na pilha por deep link nao deixa detalhe nem vaga encerrada embaixo`() {
        val nav = montarFeedReal { HttpStatusCode.Conflict to ERRO_ENCERRADA }

        // Simula abertura por deep link direto no detalhe, sem Rotas.FEED na pilha.
        rule.runOnIdle {
            nav.navigate(Rotas.detalhe(VAGA_ENCERRADA.id)) {
                popUpTo(nav.graph.id) { inclusive = true }
            }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Candidatar-se").performClick()
        esperarRota(nav, Rotas.VAGA_ENCERRADA)

        rule.onNodeWithTag("voltar-para-lista").performClick()
        esperarRota(nav, Rotas.FEED)
        rule.waitForIdle()

        rule.runOnIdle {
            val rotas = nav.currentBackStack.value.mapNotNull { it.destination.route }
            assertEquals(Rotas.FEED, nav.currentDestination?.route)
            assertTrue("VAGA_ENCERRADA não pode ficar embaixo do feed: $rotas", Rotas.VAGA_ENCERRADA !in rotas)
            assertTrue("DETALHE não pode ficar embaixo do feed: $rotas", Rotas.DETALHE !in rotas)
        }
    }

    @Test
    fun `transicao deterministica de carregamento para lista preenchida mede LazyColumn na thread principal sem corrida`() {
        val liberarFeed = CompletableDeferred<Unit>()
        val nav = montarFeedReal(
            erroCandidatar = { HttpStatusCode.Conflict to ERRO_ENCERRADA },
            antesDeResponderFeed = { liberarFeed.await() },
            aguardarListaInicial = false,
        )

        // Garante que a LazyColumn mediu o estado de carregamento antes da chegada da resposta do MockEngine.
        rule.waitForIdle()
        liberarFeed.complete(Unit)

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        assertEquals(Rotas.FEED, nav.currentDestination?.route)
        rule.onNodeWithText(VAGA_ENCERRADA.estabelecimento.nome, substring = true).assertExists()
        rule.onNodeWithText(VAGA_ABERTA.estabelecimento.nome, substring = true).assertExists()
    }

    private companion object {
        const val ERRO_ENCERRADA = """{"code":"vaga_encerrada","message":"encerrada","details":null}"""
        const val ERRO_PREENCHIDA = """{"code":"posicao_ja_preenchida","message":"preenchida","details":null}"""

        val VAGA_ENCERRADA = VagaAbertaDto(
            id = "vaga-encerrada-1",
            funcao = FuncaoDto(id = "f1", nome = "Garçom", categoria = "salao"),
            estabelecimento = PerfilPublicoDto("est-1", "estabelecimento", "Restaurante Panelinha", null, ReputacaoDto(30, 28, null, 28, 28)),
            inicioEm = "2026-12-28T21:00:00Z",
            fimEm = "2026-12-29T02:00:00Z",
            local = "CLN 402 Bloco B",
            regiaoAdministrativa = "Asa Norte",
            distanciaKm = 2.5,
            valorCentavos = 18000,
            posicoesAbertas = 1,
            inclusos = InclusosDto(incluiRefeicao = true, incluiTransporte = false, exigeMaterialProprio = false),
            modo = "urgencia",
        )

        val VAGA_ABERTA = VagaAbertaDto(
            id = "vaga-aberta-2",
            funcao = FuncaoDto(id = "f2", nome = "Bartender", categoria = "bar"),
            estabelecimento = PerfilPublicoDto("est-2", "estabelecimento", "Bar do Cerrado", null, ReputacaoDto(20, 19, null, 19, 19)),
            inicioEm = "2026-12-29T21:00:00Z",
            fimEm = "2026-12-30T02:00:00Z",
            local = "CLN 208 Bloco B",
            regiaoAdministrativa = "Asa Norte",
            distanciaKm = 1.2,
            valorCentavos = 22000,
            posicoesAbertas = 1,
            inclusos = InclusosDto(incluiRefeicao = false, incluiTransporte = true, exigeMaterialProprio = false),
            modo = "urgencia",
        )
    }
}
