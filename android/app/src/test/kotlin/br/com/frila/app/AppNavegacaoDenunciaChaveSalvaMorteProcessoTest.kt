package br.com.frila.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.suporte.TextosSuporte
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Activity de teste que usa `moduloFeatures` real para exercitar `AppNavegacao` + `ModulosKoin` + `SavedStateHandle`. */
class ActivityDenunciaChaveSalvaDeTeste : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configuracao = configuracaoAtual ?: error("Configure o cenário antes de subir a Activity")
        setContent {
            KoinApplication(application = { modules(configuracao.modulos) }) {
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
        val modulos: List<Module>,
    )

    internal companion object {
        var configuracaoAtual: Configuracao? = null
        var navAtual: NavHostController? = null
    }
}

class RegistraActivityDenunciaChaveSalvaDeTeste : ExternalResource() {
    override fun before() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(
            ComponentName(app, ActivityDenunciaChaveSalvaDeTeste::class.java),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoDenunciaChaveSalvaMorteProcessoTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val registraActivityDeTeste = RegistraActivityDenunciaChaveSalvaDeTeste()

    @get:Rule(order = 2)
    val rule = createEmptyComposeRule()

    private val sessao = ArmazenamentoDeSessaoEmMemoria()
    private val corposEnviados = mutableListOf<String>()
    private var falharComDuvida = true

    @Before
    fun limparAntes() {
        corposEnviados.clear()
        falharComDuvida = true
        runCatching { stopKoin() }
        prepararCenario()
    }

    @After
    fun limparDepois() {
        ActivityDenunciaChaveSalvaDeTeste.configuracaoAtual = null
        ActivityDenunciaChaveSalvaDeTeste.navAtual = null
        encerrarOsClientesDoTeste()
        runCatching { stopKoin() }
    }

    private fun prepararCenario() {
        val entrada = mockk<EntradaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntrada())
        }
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/rpc/denunciar")) {
                corposEnviados += (request.body as TextContent).text
                if (falharComDuvida) {
                    respond("<html>502 Bad Gateway</html>", HttpStatusCode.BadGateway, headersOf(HttpHeaders.ContentType, "text/html"))
                } else {
                    respond(
                        content = """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            } else {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val cliente = clienteSupabaseDeTeste(
            provedorDeToken = { null },
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = engine,
        )
        val modulos = listOf(
            moduloSeguranca,
            moduloRede,
            moduloNotificacoes,
            module { single<ProvedorDeLocalizacao> { mockk(relaxed = true) } },
            moduloFeatures,
            module {
                single<ArmazenamentoDeSessao> { sessao }
                viewModel { entrada }
                single { ServicoConfianca(cliente) }
            },
        )
        ActivityDenunciaChaveSalvaDeTeste.configuracaoAtual = ActivityDenunciaChaveSalvaDeTeste.Configuracao(sessao, modulos)
    }

    private fun nav(): NavHostController =
        ActivityDenunciaChaveSalvaDeTeste.navAtual ?: error("NavHostController não inicializado")

    private fun parcelarERestaurarBundle(origem: Bundle, relatoProibido: String): Bundle {
        val parcelEscrita = Parcel.obtain()
        try {
            parcelEscrita.writeBundle(origem)
            val bytes = parcelEscrita.marshall()
            assertFalse(
                "o relato em texto claro não pode ser gravado no Bundle",
                bytes.toString(Charsets.UTF_8).contains(relatoProibido),
            )
            assertFalse(
                "o relato em UTF-16 não pode ser gravado no Bundle",
                bytes.toString(Charsets.UTF_16LE).contains(relatoProibido),
            )
            val parcelLeitura = Parcel.obtain()
            try {
                parcelLeitura.unmarshall(bytes, 0, bytes.size)
                parcelLeitura.setDataPosition(0)
                return parcelLeitura.readBundle(ComponentActivity::class.java.classLoader)!!
            } finally {
                parcelLeitura.recycle()
            }
        } finally {
            parcelEscrita.recycle()
        }
    }

    private fun enviarEDepoisRecriarProcesso(relatoOriginal: String): Bundle {
        val estadoSalvo = Bundle()
        val controller1 = Robolectric.buildActivity(ActivityDenunciaChaveSalvaDeTeste::class.java).setup()
        try {
            rule.waitForIdle()
            rule.runOnIdle { nav().navigate(Rotas.denuncia(TipoDeAlvo.ESTABELECIMENTO, "estab-1", vagaId = "vaga-1")) }
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DENUNCIA }

            rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
            rule.onNodeWithText(TextosSuporte.SECAO_RELATO).performScrollTo().performTextInput(relatoOriginal)
            rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

            rule.waitUntil(5_000) { corposEnviados.size == 1 }
            rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA).assertIsDisplayed()

            controller1.saveInstanceState(estadoSalvo)
            return parcelarERestaurarBundle(estadoSalvo, relatoOriginal)
        } finally {
            controller1.pause().stop().destroy()
            ActivityDenunciaChaveSalvaDeTeste.navAtual = null
            runCatching { stopKoin() }
        }
    }

    @Test
    fun `apos morte do processo e reenvio igual usa a mesma chave sem gravar o relato no estado salvo`() {
        val relatoOriginal = "SegredoOperacionalIdentificadorTextoIgual"
        val bundleRestaurado = enviarEDepoisRecriarProcesso(relatoOriginal)

        falharComDuvida = false
        val controller2 = Robolectric.buildActivity(ActivityDenunciaChaveSalvaDeTeste::class.java)
            .create(bundleRestaurado)
            .start()
            .resume()
            .visible()
        try {
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DENUNCIA }
            rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA_MUDOU).assertIsDisplayed()

            rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
            rule.onNodeWithText(TextosSuporte.SECAO_RELATO).performScrollTo().performTextInput(relatoOriginal)
            rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA).assertIsDisplayed()
            rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

            rule.waitUntil(5_000) { corposEnviados.size == 2 }
            val primeiro = ClienteSupabase.jsonFrila.parseToJsonElement(corposEnviados[0]).jsonObject
            val segundo = ClienteSupabase.jsonFrila.parseToJsonElement(corposEnviados[1]).jsonObject
            assertEquals(primeiro["chave"]?.jsonPrimitive?.content, segundo["chave"]?.jsonPrimitive?.content)
        } finally {
            controller2.pause().stop().destroy()
        }
    }

    @Test
    fun `apos morte do processo e mudanca de relato gera outra chave e avisa na tela`() {
        val relatoOriginal = "SegredoOperacionalTextoAntesDaMorte"
        val bundleRestaurado = enviarEDepoisRecriarProcesso(relatoOriginal)

        falharComDuvida = false
        val controller2 = Robolectric.buildActivity(ActivityDenunciaChaveSalvaDeTeste::class.java)
            .create(bundleRestaurado)
            .start()
            .resume()
            .visible()
        try {
            rule.waitUntil(5_000) { nav().currentDestination?.route == Rotas.DENUNCIA }

            rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
            rule.onNodeWithText(TextosSuporte.SECAO_RELATO).performScrollTo().performTextInput("Texto alterado depois da recriacao.")
            rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA_MUDOU).assertIsDisplayed()
            rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

            rule.waitUntil(5_000) { corposEnviados.size == 2 }
            val primeiro = ClienteSupabase.jsonFrila.parseToJsonElement(corposEnviados[0]).jsonObject
            val segundo = ClienteSupabase.jsonFrila.parseToJsonElement(corposEnviados[1]).jsonObject
            assertNotEquals(primeiro["chave"]?.jsonPrimitive?.content, segundo["chave"]?.jsonPrimitive?.content)
        } finally {
            controller2.pause().stop().destroy()
        }
    }
}
