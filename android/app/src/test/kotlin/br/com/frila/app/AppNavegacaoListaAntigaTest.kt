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

/** A vaga aberta por uma lista que já não vale: o turno saiu para a pessoa nesse meio-tempo (D63), ou ela abriu sem internet (D65). */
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
    @Volatile private var naLista = true
    @Volatile private var enderecoPublicoNaLista = false
    @Volatile private var posicoesNaLista = 1
    @Volatile private var semRede = false
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun abrirPelaLista(detalhe: VagaDto, temTurno: Boolean) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns estadoDoFeed
            every { encontrarVagaPorId(VAGA_ID) } answers {
                vagaDaLista(VAGA_ID)
                    .copy(posicoesAbertas = posicoesNaLista, enderecoLiberado = enderecoPublicoNaLista.takeIf { it })
                    .takeIf { naLista }
            }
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
                            AberturaDeVagaViewModel(vagaId, buscarDetalhe = { detalhe }, escopo = escopo, temTurnoNaVaga = { temTurno })
                        }
                        viewModel { params ->
                            DetalheVagaViewModel(params.get(), servico, detalhe = params.getOrNull(), escopo = escopo, temTurnoNaVaga = { temTurno })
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
    fun `quem ja foi confirmado cai no turno confirmado, e voltar nao diz que a vaga foi de outra pessoa`() {
        abrirPelaLista(vagaDoServidor(VAGA_ID, estado = "preenchida", posicoesAbertas = 0), temTurno = true)
        rule.waitUntil(5_000) { aparece("Turno confirmado!") && nav.currentBackStackEntry?.destination?.route == Rotas.TURNO_CONFIRMADO }
        assertEquals("o endereço do detalhe, e não o da lista", true, aparece("CLS 405 Bloco C"))

        // A lista se atualiza sozinha e a vaga cheia sai dela, com a pessoa ainda no turno confirmado.
        naLista = false
        rule.runOnIdle { estadoDoFeed.value = EstadoFeed(status = StatusFeed.SUCESSO, emCache = true) }
        rule.runOnIdle { nav.popBackStack() }
        rule.waitUntil(5_000) { aparece("Turno confirmado!") && nav.currentBackStackEntry?.destination?.route == Rotas.DETALHE }

        assertEquals(false, aparece("não está mais disponível"))
        assertEquals(false, aparece("Vaga preenchida"))
    }

    @Test
    fun `vaga imediata de duas posicoes com endereco publico e um turno ja confirmado cai no turno confirmado`() {
        enderecoPublicoNaLista = true
        posicoesNaLista = 2
        abrirPelaLista(
            vagaDoServidor(VAGA_ID, estado = "publicada", posicoesAbertas = 1).copy(modo = "urgencia", enderecoLiberado = true),
            temTurno = true,
        )
        rule.waitUntil(5_000) { aparece("Turno confirmado!") && nav.currentBackStackEntry?.destination?.route == Rotas.TURNO_CONFIRMADO }
        assertEquals(false, aparece("Se aceitar, o turno é seu."))
    }

    @Test
    fun `sem turno, a vaga preenchida segue dizendo que nao esta mais disponivel`() {
        abrirPelaLista(vagaDoServidor(VAGA_ID, estado = "preenchida", posicoesAbertas = 0), temTurno = false)
        rule.waitUntil(5_000) { aparece("Esta vaga não está mais disponível.") }
        assertEquals(Rotas.DETALHE, nav.currentBackStackEntry?.destination?.route)
    }

    @Test
    fun `aberta sem internet, a vaga e relida quando a internet volta`() {
        semRede = true
        monitor.definirStatus(StatusConectividade.SEM_CONEXAO)
        abrirPelaLista(vagaDoServidor(VAGA_ID), temTurno = false)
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
