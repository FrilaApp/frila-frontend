package br.com.frila.app

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.app.ActivityOptionsCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.turnos.AbaDeTurnos
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.EstadoMeusTurnos
import br.com.frila.feature.turnos.ItemTurno
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.QuemRecebeDasVagas
import br.com.frila.feature.turnos.StatusMeusTurnos
import br.com.frila.feature.turnos.TextosTurnoNaoEncontrado
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.ControleSessaoNotificacao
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
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class ActivityVerMeuTurnoDeTeste : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configuracao = configuracaoAtual ?: error("Configure o cenário antes de subir a Activity")
        setContent {
            val conteudo: @androidx.compose.runtime.Composable () -> Unit = {
                KoinApplication(application = { modules(configuracao.modulo) }) {
                    val nav = rememberNavController()
                    navAtual = nav
                    AppNavegacao(
                        armazenamentoDeSessao = configuracao.sessao,
                        monitorDeConectividade = MonitorDeConectividadeFalso(),
                        navController = nav,
                        quemRecebeDasVagas = configuracao.quemRecebeDasVagas,
                        linkComAppAberto = configuracao.linkComAppAberto,
                        aoConsumirLinkComAppAberto = configuracao.aoConsumirLinkComAppAberto,
                    )
                }
            }
            val donoPermissao = configuracao.donoPermissao
            if (donoPermissao != null) {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides donoPermissao, content = conteudo)
            } else {
                conteudo()
            }
        }
    }

    internal data class Configuracao(
        val sessao: ArmazenamentoDeSessao,
        val modulo: org.koin.core.module.Module,
        val donoPermissao: ActivityResultRegistryOwner? = null,
        val quemRecebeDasVagas: QuemRecebeDasVagas? = null,
        val linkComAppAberto: StateFlow<Uri?>? = null,
        val aoConsumirLinkComAppAberto: () -> Unit = {},
    )

    internal companion object {
        var configuracaoAtual: Configuracao? = null
        var navAtual: NavHostController? = null
    }
}

class RegistraActivityVerMeuTurnoDeTeste : ExternalResource() {
    override fun before() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(
            ComponentName(app, ActivityVerMeuTurnoDeTeste::class.java),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h800dp")
class AppNavegacaoVerMeuTurnoTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val registraActivityDeTeste = RegistraActivityVerMeuTurnoDeTeste()

    @get:Rule(order = 2)
    val rule = createEmptyComposeRule()

    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun turnoDeTeste(id: String, indice: Int) = ItemTurno(
        turnoId = id,
        posicaoId = "pos-$id",
        inicio = Instant.parse("2026-12-28T21:00:00Z").plusSeconds(indice * 86_400L),
        fim = Instant.parse("2026-12-29T02:00:00Z").plusSeconds(indice * 86_400L),
        funcaoNome = "Garçom $indice",
        estabelecimentoNome = "Casa $id",
        dataHorarioFormatado = "Seg 28/12 · 18:00–23:00",
        valorFormatado = "R$ 180",
        estado = "confirmada",
    )

    @Before
    fun limparAntes() {
        ControleSessaoNotificacao.resetarParaTestes()
        runCatching { stopKoin() }
    }

    @After
    fun limparDepois() {
        ControleSessaoNotificacao.resetarParaTestes()
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = null
        ActivityVerMeuTurnoDeTeste.navAtual = null
        runCatching { stopKoin() }
    }

    @Test
    fun `tocar Ver meu turno na vaga confirmada abre o turno certo com foco e volta do sistema retorna a vaga`() {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaDaLista(VAGA_ID)
        }
        val fluxoTurnos = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = (1..10).map { turnoDeTeste("turno-$it", it) },
            ),
        )
        val turnosVm = mockk<MeusTurnosViewModel>(relaxed = true) {
            every { estado } returns fluxoTurnos
            every { aoSelecionarAba(any()) } answers {
                fluxoTurnos.value = fluxoTurnos.value.copy(abaSelecionada = firstArg())
                Unit
            }
        }
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine { respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        val servicoVagas = ServicoVagas(cliente)
        val servicoTurnos = ServicoTurnos(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single { BloqueiosDaSessao() }
            viewModel { entrada }
            viewModel { feed }
            viewModel { turnosVm }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
            }
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servicoVagas,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                    buscarTurnoConfirmado = { "turno-10" },
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = ActivityVerMeuTurnoDeTeste.Configuracao(sessao, modulo)

        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.FEED) }
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Ver meu turno").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText("Ver meu turno").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_AVISO }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-turno-10").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsDisplayed()
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsFocused()

            rule.runOnUiThread {
                controller.get().onBackPressedDispatcher.onBackPressed()
            }
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DETALHE }
            rule.waitForIdle()
            assertEquals(Rotas.DETALHE, nav().currentDestination?.route)
            rule.onNodeWithText("Ver meu turno").assertIsDisplayed()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `voltar da avaliacao com carregamento no meio nao volta a focar nem puxar o turno`() {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaDaLista(VAGA_ID)
        }
        val fluxoTurnos = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = (1..10).map { turnoDeTeste("turno-$it", it) },
            ),
        )
        var carregamentos = 0
        val turnosVm = mockk<MeusTurnosViewModel>(relaxed = true) {
            every { estado } returns fluxoTurnos
            every { carregar() } answers {
                carregamentos++
                if (carregamentos > 1) {
                    fluxoTurnos.value = fluxoTurnos.value.copy(status = StatusMeusTurnos.CARREGANDO)
                }
                kotlinx.coroutines.Job()
            }
            every { aoSelecionarAba(any()) } answers {
                fluxoTurnos.value = fluxoTurnos.value.copy(abaSelecionada = firstArg())
                Unit
            }
        }
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine { respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        val servicoVagas = ServicoVagas(cliente)
        val servicoTurnos = ServicoTurnos(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single { BloqueiosDaSessao() }
            viewModel { entrada }
            viewModel { feed }
            viewModel { turnosVm }
            viewModel { AvaliacaoViewModel(servicoTurnos = servicoTurnos, escopo = escopo) }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
            }
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servicoVagas,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                    buscarTurnoConfirmado = { "turno-10" },
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = ActivityVerMeuTurnoDeTeste.Configuracao(sessao, modulo)

        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Ver meu turno").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Ver meu turno").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-turno-10").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsFocused()

            // Pessoa rola para o topo antes de abrir a avaliação.
            rule.onNodeWithTag("lista-de-turnos").performScrollToIndex(0)
            rule.waitForIdle()
            rule.onNodeWithTag("cartao-turno-turno-1").assertIsDisplayed()

            // Abre a avaliação e volta com a lista passando por CARREGANDO no meio.
            rule.runOnIdle { nav().navigate(Rotas.avaliacao("turno-10")) }
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.AVALIACAO }
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            rule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_AVISO }
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Carregando...").fetchSemanticsNodes().isNotEmpty()
            }

            // Rede lenta responde: não pode puxar de volta nem refocar turno-10.
            fluxoTurnos.value = fluxoTurnos.value.copy(status = StatusMeusTurnos.SUCESSO)
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("lista-de-turnos").fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()
            rule.onNodeWithTag("cartao-turno-turno-1").assertIsDisplayed()
            rule.onAllNodesWithTag("cartao-turno-turno-10").fetchSemanticsNodes().firstOrNull()?.let {
                rule.onNodeWithTag("cartao-turno-turno-10").assert(semFoco())
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `turno ausente pela rota real mostra Turno nao encontrado`() {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaDaLista(VAGA_ID)
        }
        val fluxoTurnos = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = listOf(turnoDeTeste("turno-1", 1)),
            ),
        )
        val turnosVm = mockk<MeusTurnosViewModel>(relaxed = true) { every { estado } returns fluxoTurnos }
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine { respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        val servicoVagas = ServicoVagas(cliente)
        val servicoTurnos = ServicoTurnos(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single { BloqueiosDaSessao() }
            viewModel { entrada }
            viewModel { feed }
            viewModel { turnosVm }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
            }
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servicoVagas,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                    buscarTurnoConfirmado = { "turno-ausente" },
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = ActivityVerMeuTurnoDeTeste.Configuracao(sessao, modulo)

        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Ver meu turno").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Ver meu turno").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(TextosTurnoNaoEncontrado.NAO_ENCONTRADO_TITULO).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(TextosTurnoNaoEncontrado.NAO_ENCONTRADO_TITULO).assertIsDisplayed()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun prepararAceiteUrgencia(
        turnoIdNaResposta: String?,
        donoPermissao: ActivityResultRegistryOwner? = null,
    ) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val vagaUrgencia = vagaDaLista(VAGA_ID).copy(modo = "urgencia")
        val detalheUrgenciaJson = ClienteSupabase.jsonFrila.encodeToString(
            VagaDto.serializer(),
            vagaDoServidor(VAGA_ID).copy(modo = "urgencia"),
        )
        val respostaCandidatarJson = if (turnoIdNaResposta != null) {
            """{"estado":"confirmada","candidatura_id":"c1","posicao_id":"p1","turno_id":"$turnoIdNaResposta","contato":null}"""
        } else {
            """{"estado":"confirmada","candidatura_id":"c1","posicao_id":"p1","turno_id":null,"contato":null}"""
        }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaUrgencia
        }
        val fluxoTurnos = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = (1..10).map { turnoDeTeste("turno-$it", it) },
            ),
        )
        val turnosVm = mockk<MeusTurnosViewModel>(relaxed = true) {
            every { estado } returns fluxoTurnos
            every { aoSelecionarAba(any()) } answers {
                fluxoTurnos.value = fluxoTurnos.value.copy(abaSelecionada = firstArg())
                Unit
            }
        }
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine { req ->
                val conteudo = if (req.url.encodedPath.endsWith("/candidatar")) respostaCandidatarJson else detalheUrgenciaJson
                respond(conteudo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        val servicoVagas = ServicoVagas(cliente)
        val servicoTurnos = ServicoTurnos(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single { BloqueiosDaSessao() }
            viewModel { entrada }
            viewModel { feed }
            viewModel { turnosVm }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId).copy(modo = "urgencia") }, escopo = escopo)
            }
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servicoVagas,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                    buscarTurnoConfirmado = { null },
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = ActivityVerMeuTurnoDeTeste.Configuracao(sessao, modulo, donoPermissao)
    }

    @Test
    fun `aceitar vaga de urgencia leva a Turno confirmado com botao Ver meu turno que abre o turno recem-aceito com foco`() {
        prepararAceiteUrgencia(turnoIdNaResposta = "turno-10")
        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.FEED) }
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText("Aceitar turno").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("botao-agora-nao-notificacoes").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("botao-agora-nao-notificacoes").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_CONFIRMADO }
            rule.onNodeWithText("Turno confirmado!").assertIsDisplayed()
            rule.onNodeWithText("Ver meu turno").assertIsDisplayed()
            assertEquals(0, rule.onAllNodesWithText("Ver meus turnos").fetchSemanticsNodes().size)

            rule.onNodeWithText("Ver meu turno").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_AVISO }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-turno-10").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsDisplayed()
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsFocused()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `volta do pedido de notificacao ativado apos aceitar urgencia abre Turno confirmado e Ver meu turno abre o turno`() {
        var pedidosPermissao = 0
        val donoPermissao = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    assertEquals(Manifest.permission.POST_NOTIFICATIONS, input)
                    pedidosPermissao++
                    dispatchResult(requestCode, true)
                }
            }
        }
        prepararAceiteUrgencia(turnoIdNaResposta = "turno-10", donoPermissao = donoPermissao)
        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.FEED) }
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText("Aceitar turno").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("botao-ativar-notificacoes").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("botao-ativar-notificacoes").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_CONFIRMADO }
            assertEquals(1, pedidosPermissao)
            rule.onNodeWithText("Ver meu turno").assertIsDisplayed().performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_AVISO }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-turno-10").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsDisplayed()
            rule.onNodeWithTag("cartao-turno-turno-10").assertIsFocused()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `aceitar vaga de urgencia sem turno_id na resposta mantem Ver meus turnos e abre a lista`() {
        prepararAceiteUrgencia(turnoIdNaResposta = null)
        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.FEED) }
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText("Aceitar turno").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("botao-agora-nao-notificacoes").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("botao-agora-nao-notificacoes").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.TURNO_CONFIRMADO }
            rule.onNodeWithText("Ver meus turnos").assertIsDisplayed()
            assertEquals(0, rule.onAllNodesWithText("Ver meu turno").fetchSemanticsNodes().size)

            rule.onNodeWithText("Ver meus turnos").performClick()

            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.MEUS_TURNOS }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-turno-1").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("cartao-turno-turno-1").assertIsDisplayed()
            rule.onNodeWithTag("cartao-turno-turno-1").assert(semFoco())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `link direto para turno cancelado antigo na terceira pagina do historico abre e rola ate ele na navegacao real`() {
        exercitarLinkParaHistoricoAntigo(abrirOutroAntes = false)
    }

    @Test
    fun `link para turno cancelado antigo apos outro turno aberto na mesma rota abre e rola ate ele`() {
        exercitarLinkParaHistoricoAntigo(abrirOutroAntes = true)
    }

    private fun exercitarLinkParaHistoricoAntigo(abrirOutroAntes: Boolean) {
        fun dto(id: String, estado: String, inicio: String, fim: String) = """
            {
              "id": "$id",
              "posicao_id": "pos-$id",
              "vaga": {
                "id": "vaga-$id",
                "funcao": "garçom",
                "local": "SCS Quadra 2, Bloco B",
                "regiao_administrativa": "Plano Piloto",
                "inicio_em": "$inicio",
                "fim_em": "$fim",
                "valor_centavos": 18000
              },
              "contraparte": {
                "id": "e1",
                "tipo": "estabelecimento",
                "nome": "Bar Ciclo Quatorze",
                "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}
              },
              "contato_visivel_ate": null,
              "a_caminho_em": null,
              "checkin_em": null,
              "checkin_tipo": null,
              "checkin_distancia_m": null,
              "checkin_confirmado_em": null,
              "checkout_em": null,
              "checkout_distancia_m": null,
              "verificacao": "pendente",
              "valor_acordado_centavos": 18000,
              "pode_avaliar": false,
              "estado": "$estado",
              "avaliacao": null,
              "cancelamento": ${if (estado == "cancelada") """{"causa":"contratante_cancelou","falta":false,"cancelada_em":"2026-12-28T12:00:00Z"}""" else "null"}
            }
        """.trimIndent()

        val lista = buildList {
            add(dto("ag-1", "confirmada", "2027-01-27T21:00:00Z", "2027-01-28T01:00:00Z"))
            (1..24).forEach { i ->
                add(dto("h-$i", "cancelada", "2026-12-29T13:00:00Z", "2026-12-29T15:00:00Z"))
            }
            add(dto("h-antigo-cancelado", "cancelada", "2027-01-07T13:00:00Z", "2027-01-07T15:00:00Z"))
        }
        val turnosJson = lista.joinToString(prefix = "[", postfix = "]")
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine {
                respond(turnosJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        val servicoTurnos = ServicoTurnos(cliente)
        val quemRecebe = QuemRecebeDasVagas {
            delay(50)
            QuemRecebeDasVagas.DetalheDoLocal("Responsavel teste", "PROVA DO TIME", null)
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
        }
        val linkFlow = MutableStateFlow<Uri?>(null)
        val escopo = CoroutineScope(Dispatchers.Main)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single { BloqueiosDaSessao() }
            viewModel { entrada }
            viewModel { feed }
            viewModel { MeusTurnosViewModel(servicoTurnos = servicoTurnos, quemRecebeDasVagas = quemRecebe, escopo = escopo) }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        ActivityVerMeuTurnoDeTeste.configuracaoAtual = ActivityVerMeuTurnoDeTeste.Configuracao(
            sessao = sessao,
            modulo = modulo,
            quemRecebeDasVagas = quemRecebe,
            linkComAppAberto = linkFlow,
            aoConsumirLinkComAppAberto = { linkFlow.value = null },
        )

        val controller = Robolectric.buildActivity(ActivityVerMeuTurnoDeTeste::class.java).setup()
        try {
            val nav = { ActivityVerMeuTurnoDeTeste.navAtual!! }
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.FEED) }
            rule.waitForIdle()

            if (abrirOutroAntes) {
                rule.runOnIdle { linkFlow.value = Uri.parse("frila://meus_turnos/ag-1") }
                rule.waitUntil(5_000) {
                    rule.onAllNodesWithTag("cartao-turno-ag-1").fetchSemanticsNodes().isNotEmpty()
                }
                rule.onNodeWithText("Histórico").performClick()
                rule.waitForIdle()
            }

            rule.runOnIdle { linkFlow.value = Uri.parse("frila://meus_turnos/h-antigo-cancelado") }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("cartao-turno-h-antigo-cancelado").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Histórico").assertIsSelected()
            rule.onNodeWithTag("cartao-turno-h-antigo-cancelado").assertIsDisplayed()
            rule.onNodeWithTag("cartao-turno-h-antigo-cancelado").assertIsFocused()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun semFoco(): SemanticsMatcher = SemanticsMatcher("sem foco") { node ->
        node.config.getOrElseNullable(SemanticsProperties.Focused) { false } == false
    }

    private companion object {
        const val VAGA_ID = "vaga-confirmada-1"
    }
}
