package br.com.frila.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.TextosSuporte
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Activity dedicada para simular morte do processo na tela de denúncia aberta pela vaga. */
class ActivityDenunciaVagaIdDeTeste : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configuracao = configuracaoAtual ?: error("Configure o cenário antes de subir a Activity")
        setContent {
            KoinApplication(application = { modules(configuracao.modulo) }) {
                val nav = rememberNavController()
                navAtual = nav
                AppNavegacao(
                    armazenamentoDeSessao = configuracao.sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                )
            }
        }
    }

    internal data class Configuracao(
        val sessao: ArmazenamentoDeSessao,
        val modulo: org.koin.core.module.Module,
    )

    internal companion object {
        var configuracaoAtual: Configuracao? = null
        var navAtual: NavHostController? = null
    }
}

class RegistraActivityDenunciaVagaIdDeTeste : ExternalResource() {
    override fun before() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(
            ComponentName(app, ActivityDenunciaVagaIdDeTeste::class.java),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoDenunciaVagaIdMorteProcessoTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val registraActivityDeTeste = RegistraActivityDenunciaVagaIdDeTeste()

    @get:Rule(order = 2)
    val rule = createEmptyComposeRule()

    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private val corposEnviados = mutableListOf<String>()

    @Before
    fun limparAntes() {
        corposEnviados.clear()
        runCatching { stopKoin() }
    }

    @After
    fun limparDepois() {
        ActivityDenunciaVagaIdDeTeste.configuracaoAtual = null
        ActivityDenunciaVagaIdDeTeste.navAtual = null
        runCatching { stopKoin() }
    }

    private fun prepararCenario(enviarVagaId: Boolean) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntrada())
        }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(VAGA_ID) } returns vagaDaLista(VAGA_ID)
        }
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/rpc/denunciar")) {
                corposEnviados += (request.body as TextContent).text
                respond(
                    content = """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val cliente = ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine)
        val servicoVagas = ServicoVagas(cliente)
        val servicoConfianca = ServicoConfianca(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            viewModel { entrada }
            viewModel { feed }
            viewModel { (vagaId: String) ->
                AberturaDeVagaViewModel(vagaId, buscarDetalhe = { vagaDoServidor(vagaId) }, escopo = escopo)
            }
            viewModel { params ->
                DetalheVagaViewModel(params.get(), servicoVagas, detalhe = params.getOrNull(), escopo = escopo)
            }
            bloqueioDeAlvoDeTeste()
            viewModel { params ->
                DenunciaViewModel(
                    alvoTipo = params.values.getOrNull(0) as TipoDeAlvo,
                    alvoId = params.values.getOrNull(1) as String,
                    denunciar = servicoConfianca::denunciar,
                    bloquear = { _, _ -> error("nenhum bloqueio neste teste") },
                    turnoId = params.values.getOrNull(2) as? String,
                    chamadaId = params.values.getOrNull(3) as? String,
                    fotoId = params.values.getOrNull(4) as? String,
                    vagaId = params.values.getOrNull(5) as? String,
                    enviarVagaId = enviarVagaId,
                    escopo = escopo,
                )
            }
        }
        ActivityDenunciaVagaIdDeTeste.configuracaoAtual = ActivityDenunciaVagaIdDeTeste.Configuracao(sessao, modulo)
    }

    private fun nav(): NavHostController =
        ActivityDenunciaVagaIdDeTeste.navAtual ?: error("NavHostController não inicializado")

    private fun exercitarMorteDoProcessoNaDenuncia(aPartirDoFeed: Boolean, enviarVagaId: Boolean): String {
        prepararCenario(enviarVagaId)
        val estadoSalvo = Bundle()
        val controller1 = Robolectric.buildActivity(ActivityDenunciaVagaIdDeTeste::class.java).setup()
        try {
            rule.waitForIdle()
            if (aPartirDoFeed) {
                rule.runOnIdle { nav().navigate(Rotas.FEED) }
            }
            rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("casa-denunciar").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("casa-denunciar").performScrollTo().performClick()
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DENUNCIA }
            rule.runOnIdle {
                assertEquals(VAGA_ID, nav().currentBackStackEntry?.savedStateHandle?.get<String>("vagaId"))
            }
            controller1.saveInstanceState(estadoSalvo)
        } finally {
            controller1.pause().stop().destroy()
            ActivityDenunciaVagaIdDeTeste.navAtual = null
            runCatching { stopKoin() }
        }

        val controller2 = Robolectric.buildActivity(ActivityDenunciaVagaIdDeTeste::class.java)
            .create(estadoSalvo)
            .start()
            .resume()
            .visible()
        try {
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DENUNCIA }
            rule.waitForIdle()
            rule.runOnIdle {
                assertEquals(VAGA_ID, nav().currentBackStackEntry?.savedStateHandle?.get<String>("vagaId"))
            }

            rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
            rule.onNodeWithText(TextosSuporte.SECAO_RELATO).performScrollTo().performTextInput("Relato com mais de dez caracteres.")
            rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

            rule.waitUntil(5_000) { corposEnviados.isNotEmpty() }
            return corposEnviados.single()
        } finally {
            controller2.pause().stop().destroy()
        }
    }

    @Test
    fun `apos morte do processo na tela de denuncia aberta pelo feed, vaga_id segue para o servidor de teste`() {
        val corpo = ClienteSupabase.jsonFrila.parseToJsonElement(
            exercitarMorteDoProcessoNaDenuncia(aPartirDoFeed = true, enviarVagaId = true),
        ).jsonObject

        assertEquals(VAGA_ID, corpo["vaga_id"]?.jsonPrimitive?.content)
        assertFalse(corpo.containsKey("conteudo"))
        assertFalse(corpo.containsKey("papel"))
        assertFalse(corpo.containsKey("representacao"))
    }

    @Test
    fun `apos morte do processo na tela de denuncia aberta pelo id, vaga_id segue para o servidor de teste`() {
        val corpo = ClienteSupabase.jsonFrila.parseToJsonElement(
            exercitarMorteDoProcessoNaDenuncia(aPartirDoFeed = false, enviarVagaId = true),
        ).jsonObject

        assertEquals(VAGA_ID, corpo["vaga_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun `apos morte do processo com a chave desligada, corpo nao leva vaga_id`() {
        val corpo = ClienteSupabase.jsonFrila.parseToJsonElement(
            exercitarMorteDoProcessoNaDenuncia(aPartirDoFeed = true, enviarVagaId = false),
        ).jsonObject

        assertFalse(corpo.containsKey("vaga_id"))
    }

    private companion object {
        const val VAGA_ID = "vaga-9"
    }
}
