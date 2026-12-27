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
import br.com.frila.feature.turnos.EstadoMeusTurnos
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.StatusMeusTurnos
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
    @Volatile private var naLista = true
    private var aberturasPorId = 0
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun abrirPelaLista(
        detalhe: VagaDto,
        buscarTurnoConfirmado: (suspend (String) -> String?)? = null,
        rotaInicial: String = Rotas.detalhe(VAGA_ID),
    ) {
        aberturasPorId = 0
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns estadoDoFeed
            every { encontrarVagaPorId(any()) } answers { if (naLista) vagaDaLista(firstArg()) else null }
        }
        val turnos = mockk<MeusTurnosViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.VAZIO))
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
                        viewModel { turnos }
                        viewModel { (vagaId: String) ->
                            aberturasPorId++
                            AberturaDeVagaViewModel(
                                vagaId,
                                buscarDetalhe = { detalhe },
                                buscarTurnoConfirmado = buscarTurnoConfirmado,
                                escopo = escopo,
                            )
                        }
                        viewModel { params ->
                            DetalheVagaViewModel(
                                params.get(),
                                servico,
                                detalhe = params.getOrNull(),
                                escopo = escopo,
                                buscarTurnoConfirmado = buscarTurnoConfirmado,
                            )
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
        rule.runOnIdle { nav.navigate(rotaInicial) }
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

    @Test
    fun `quem ja foi confirmado na vaga da lista antiga ve Voce esta confirmado e voltar nao troca nem rele`() {
        var chamadasTurno = 0
        abrirPelaLista(
            detalhe = vagaDoServidor(VAGA_ID, estado = "preenchida", posicoesAbertas = 0),
            buscarTurnoConfirmado = {
                chamadasTurno++
                "turno-1"
            },
        )
        rule.waitUntil(5_000) { aparece("Você está confirmado") && aparece("Ver meu turno") && aparece("CLS 405 Bloco C") }
        assertEquals(false, aparece("não está mais disponível"))
        assertEquals(1, chamadasTurno)

        // Navega para Meus turnos e atualiza a lista tirando a vaga do feed; voltar mantém o detalhe confirmado sem reler.
        rule.runOnIdle {
            nav.navigate(Rotas.turnoAviso("turno-1"))
            naLista = false
            estadoDoFeed.value = EstadoFeed(status = StatusFeed.SUCESSO, emCache = true)
        }
        rule.waitUntil(5_000) { nav.currentBackStackEntry?.destination?.route == Rotas.TURNO_AVISO }

        rule.runOnIdle { nav.popBackStack() }
        rule.waitUntil(5_000) { nav.currentBackStackEntry?.destination?.route == Rotas.DETALHE && aparece("Você está confirmado") }
        assertEquals(false, aparece("não está mais disponível"))
        assertEquals(1, chamadasTurno)
    }

    @Test
    fun `aberta pelo id com vaga publicada tambem confere meus_turnos uma vez pelo DetalheVagaViewModel`() {
        naLista = false
        var chamadasTurno = 0
        abrirPelaLista(
            detalhe = vagaDoServidor(VAGA_ID, estado = "publicada", posicoesAbertas = 1).copy(modo = "urgencia"),
            buscarTurnoConfirmado = {
                chamadasTurno++
                "turno-id"
            },
        )
        rule.waitUntil(5_000) { aparece("Você está confirmado") && aparece("Ver meu turno") }
        assertEquals(false, aparece("Se aceitar, o turno é seu."))
        assertEquals(1, chamadasTurno)
    }

    @Test
    fun `oOHEhZjh - escolhida aberta pelo link vai ao turno e voltar sai para o feed sem loop`() {
        validarAberturaConfirmadaEVoltarSemLoop(
            vagaId = VAGA_ID,
            rota = Rotas.detalhe(VAGA_ID),
        )
    }

    @Test
    fun `oOHEhZjh - aviso vaga leva ao turno confirmado e voltar sai para o feed sem loop`() {
        val rota = requireNotNull(
            rotaDoAviso(AvisoDoToque(tipo = "vaga", vagaId = VAGA_UUID), PapelDaRaiz.Profissional),
        )
        validarAberturaConfirmadaEVoltarSemLoop(vagaId = VAGA_UUID, rota = rota)
    }

    @Test
    fun `oOHEhZjh - aviso selecao_encerrada leva ao turno confirmado e voltar sai para o feed sem loop`() {
        val rota = requireNotNull(
            rotaDoAviso(AvisoDoToque(tipo = "selecao_encerrada", vagaId = VAGA_UUID), PapelDaRaiz.Profissional),
        )
        validarAberturaConfirmadaEVoltarSemLoop(vagaId = VAGA_UUID, rota = rota)
    }

    private fun validarAberturaConfirmadaEVoltarSemLoop(vagaId: String, rota: String) {
        naLista = false
        var chamadasTurno = 0
        abrirPelaLista(
            detalhe = vagaDoServidor(vagaId, estado = "preenchida", posicoesAbertas = 0),
            buscarTurnoConfirmado = { id ->
                assertEquals(vagaId, id)
                chamadasTurno++
                "turno-confirmado"
            },
            rotaInicial = rota,
        )
        rule.waitUntil(5_000) {
            rule.waitForIdle()
            nav.currentBackStackEntry?.destination?.route == Rotas.TURNO_AVISO
        }
        assertEquals(1, chamadasTurno)

        rule.runOnIdle { nav.popBackStack() }
        rule.waitForIdle()
        assertEquals(Rotas.FEED, nav.currentBackStackEntry?.destination?.route)
        assertEquals(
            false,
            nav.currentBackStack.value.any { it.destination.route == Rotas.DETALHE },
        )
    }

    @Test
    fun `com consulta de turno em NAO_SEI por falta de rede, reler ao voltar a internet confirma`() {
        var falharTurno = true
        var chamadasTurno = 0
        monitor.definirStatus(StatusConectividade.SEM_CONEXAO)
        abrirPelaLista(
            detalhe = vagaDoServidor(VAGA_ID, estado = "publicada", posicoesAbertas = 1),
            buscarTurnoConfirmado = {
                chamadasTurno++
                if (falharTurno) throw IOException("sem rede") else "turno-voltou"
            },
        )
        rule.waitUntil(5_000) { aparece("Candidatar-se") && chamadasTurno == 1 }

        falharTurno = false
        rule.runOnIdle { monitor.definirStatus(StatusConectividade.CONECTADO) }
        rule.waitUntil(5_000) { aparece("Você está confirmado") && aparece("Ver meu turno") }
        assertEquals(2, chamadasTurno)
    }

    @Test
    fun `remover a vaga do feed com o detalhe aberto nao cai na abertura por id`() {
        abrirPelaLista(
            detalhe = vagaDoServidor(VAGA_ID, estado = "publicada", posicoesAbertas = 1),
            buscarTurnoConfirmado = { null },
        )
        rule.waitUntil(5_000) { aparece("CLS 405 Bloco C") && aparece("Candidatar-se") }
        assertEquals(0, aberturasPorId)

        // Feed remove a vaga com o detalhe ainda em tela (recomposicao na mesma entrada): segue no DetalheVagaViewModel.
        rule.runOnIdle {
            naLista = false
            estadoDoFeed.value = EstadoFeed(status = StatusFeed.SUCESSO, emCache = true)
        }
        rule.waitForIdle()

        assertEquals(0, aberturasPorId)
        assertEquals(true, aparece("CLS 405 Bloco C"))
    }

    private companion object {
        const val VAGA_ID = "vaga-9"
        const val VAGA_UUID = "11111111-2222-3333-4444-555555555555"
    }
}
