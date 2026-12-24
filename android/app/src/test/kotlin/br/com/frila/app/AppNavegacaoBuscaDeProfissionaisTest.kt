package br.com.frila.app

import org.junit.Assert.assertTrue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.MeuEstabelecimentoDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.feature.chamadas.casa.HorarioDaBusca
import br.com.frila.feature.chamadas.casa.RascunhoDeVagaDaBusca
import br.com.frila.feature.chamadas.casa.TextosChamadaCasa
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.perfil.EnderecosOficiais
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Busca de profissionais (tela PROVISÓRIA, F-036.6): o atalho do Perfil e as rotas só existem com a chave
 * `busca_profissionais`; a busca vazia leva ao "Publicar para todos" já com o serviço e o horário buscados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppNavegacaoBuscaDeProfissionaisTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }
    private val garcom = FuncaoDto("f-garcom", "Garçom", "salao")
    private val buscasCriadas = mutableListOf<String>()
    private var publicacao: PublicarVagaViewModel? = null
    private var busca: BuscaDeProfissionaisViewModel? = null
    private val intents = mutableListOf<Intent>()

    private fun membros(): ServicoMembros = mockk {
        coEvery { listarMeusEstabelecimentos() } returns listOf(EstabelecimentoDaContaDto(id = "casa-1", nome = "Casa 1", papel = "administrador"))
        coEvery { meuEstabelecimento("casa-1") } returns MeuEstabelecimentoDto(
            id = "casa-1", nome = "Casa 1", tipo = "restaurante", endereco = "SCS Quadra 2",
            regiaoAdministrativa = "Plano Piloto", ponto = CoordenadaDto(-15.79, -47.88), papel = "administrador",
        )
    }

    private fun montar(
        busca: Boolean,
        servicoMembros: ServicoMembros? = membros(),
        inicio: String? = null,
        termosPendentes: Boolean = false,
        semNavegador: Boolean = false,
    ) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntrada())
        }
        val perfil = mockk<PerfilViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO))
        }
        rule.setContent {
            val origem = LocalContext.current
            val contexto = object : ContextWrapper(origem) {
                override fun startActivity(intent: Intent) {
                    if (semNavegador && intent.action == Intent.ACTION_VIEW) throw ActivityNotFoundException("sem navegador")
                    intents += intent
                }
            }
            CompositionLocalProvider(LocalContext provides contexto) {
            KoinApplication(application = {
                modules(
                    module {
                        viewModel { entrada }
                        viewModel { perfil }
                        viewModel { (estabelecimentoId: String) ->
                            buscasCriadas += estabelecimentoId
                            BuscaDeProfissionaisViewModel(
                                estabelecimentoId = estabelecimentoId,
                                recursoHabilitado = { true },
                                buscarProfissionais = {
                                    if (!termosPendentes) error("não deveria buscar")
                                    throw ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "termos_pendentes", "x")
                                },
                                chamarProfissional = { error("não deveria chamar") },
                                minhasChamadas = { _, _ -> error("não deveria ler") },
                                detalheChamada = { error("não deveria ler") },
                                listarFuncoes = { listOf(garcom) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            ).also { this@AppNavegacaoBuscaDeProfissionaisTest.busca = it }
                        }
                        viewModel { (estabelecimento: EstabelecimentoDaVaga) ->
                            PublicarVagaViewModel(
                                estabelecimento = estabelecimento,
                                buscarFuncoes = { listOf(garcom) },
                                enviarVaga = { error("não deveria publicar") },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            ).also { publicacao = it }
                        }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    buscaProfissionaisHabilitada = busca || chaveChegouDepois,
                    servicoMembros = servicoMembros,
                )
            }
            }
        }
        inicio?.let { rule.runOnIdle { nav.navigate(it) } }
    }

    private fun rotaAtual() = nav.currentDestination?.route

    /** A resposta de `configuracao_do_app` que chega com o app em uso. */
    private var chaveChegouDepois by mutableStateOf(false)

    @Test
    fun aChaveQueChegaComOAppEmUsoNaoTiraAPessoaDaTelaEmQueEsta() {
        montar(busca = false, inicio = Rotas.PERFIL)
        rule.runOnIdle { nav.navigate(Rotas.publicarVaga("casa-1")) }
        rule.waitUntil(5_000) { publicacao != null }
        rule.runOnIdle { publicacao!!.editarValor("150") }
        val aberta = publicacao

        rule.runOnIdle { chaveChegouDepois = true }
        rule.waitForIdle()

        rule.runOnIdle {
            assertEquals(Rotas.PUBLICAR_VAGA, rotaAtual())
            assertEquals(Rotas.PERFIL, nav.previousBackStackEntry?.destination?.route)
            assertTrue("a tela é a mesma, com o que a pessoa digitou", aberta === publicacao && publicacao!!.estado.value.valor == "150")
        }
        rule.runOnIdle { nav.popBackStack() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("perfil-encontrar-profissional").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun comAChaveLigadaOPerfilDaCasaMostraEncontrarProfissionalEAbreABuscaDaCasa() {
        montar(busca = true, inicio = Rotas.PERFIL)

        rule.waitUntil(5_000) { rule.onAllNodesWithTag("perfil-encontrar-profissional").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("perfil-encontrar-profissional").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(RotasChamadaCasa.BUSCA, rotaAtual())
            assertEquals(listOf("casa-1"), buscasCriadas)
        }
        rule.onNodeWithTag("busca-buscar").assertExists()
        rule.onNodeWithText(TextosChamadaCasa.BUSCA_TITULO).assertExists()
    }

    /** A busca barrada por `termos_pendentes` mostra os links dos Termos e da Política. */
    private fun abrirTermosPendentes(semNavegador: Boolean) {
        montar(busca = true, inicio = RotasChamadaCasa.buscar("casa-1"), termosPendentes = true, semNavegador = semNavegador)
        rule.waitUntil(5_000) { busca?.estado?.value?.funcoes?.isNotEmpty() == true }
        rule.runOnIdle {
            busca!!.definirFuncao(garcom.id)
            busca!!.buscar()
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("busca-termos-pendentes").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun termosDaBuscaSemNavegadorAvisamComOEnderecoParaCopiar() {
        abrirTermosPendentes(semNavegador = true)

        rule.onNodeWithTag("busca-termos-ler").performScrollTo().performClick()
        rule.onNodeWithTag("aviso-abertura-externa-endereco").assertTextEquals(EnderecosOficiais.padrao.termosDeUso)
        rule.onNodeWithText(TextosAberturaExterna.FECHAR).performClick()

        rule.onNodeWithTag("busca-termos-politica").performScrollTo().performClick()
        rule.onNodeWithTag("aviso-abertura-externa-endereco").assertTextEquals(EnderecosOficiais.padrao.politicaDePrivacidade)
    }

    @Test
    fun termosDaBuscaComNavegadorAbremOEnderecoSemAviso() {
        abrirTermosPendentes(semNavegador = false)

        rule.onNodeWithTag("busca-termos-ler").performScrollTo().performClick()

        rule.onAllNodesWithTag("aviso-abertura-externa").assertCountEquals(0)
        rule.runOnIdle { assertEquals(EnderecosOficiais.padrao.termosDeUso, intents.single().data.toString()) }
    }

    @Test
    fun comAChaveDesligadaNaoHaAtalhoEARotaVolta() {
        montar(busca = false, inicio = Rotas.PERFIL)
        rule.waitForIdle()

        rule.onAllNodesWithTag("perfil-encontrar-profissional").assertCountEquals(0)
        for (rota in listOf(RotasChamadaCasa.buscar("casa-1"), RotasChamadaCasa.publicarDaBusca(RascunhoDeVagaDaBusca("casa-1", garcom.id)))) {
            rule.runOnIdle { nav.navigate(rota) }
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("quem chega à rota desligada volta", Rotas.PERFIL, rotaAtual()) }
        }
        assertEquals("a busca nem é criada", emptyList<String>(), buscasCriadas)
        assertEquals(null, publicacao)
    }

    @Test
    fun quemNaoTemCasaNaoVeOAtalhoMesmoComAChaveLigada() {
        montar(busca = true, servicoMembros = null, inicio = Rotas.PERFIL)
        rule.waitForIdle()

        rule.onAllNodesWithTag("perfil-encontrar-profissional").assertCountEquals(0)
    }

    @Test
    fun publicarParaTodosAbreAPublicacaoJaComOServicoEOHorarioDaBusca() {
        val horario = HorarioDaBusca(Instant.parse("2030-01-02T12:00:00Z"), Instant.parse("2030-01-02T16:00:00Z"))
        montar(busca = true, inicio = RotasChamadaCasa.publicarDaBusca(RascunhoDeVagaDaBusca("casa-1", garcom.id, horario = horario)))

        rule.waitUntil(5_000) { publicacao != null }
        rule.waitUntil(5_000) { publicacao?.estado?.value?.funcaoId != null }
        rule.runOnIdle {
            val estado = publicacao!!.estado.value
            assertEquals(garcom.id, estado.funcaoId)
            assertEquals(horario.inicio, estado.inicio)
            assertEquals(horario.fim, estado.fim)
            assertNotNull(rotaAtual())
            assertEquals(RotasChamadaCasa.PUBLICAR_DA_BUSCA, rotaAtual())
        }
    }

    @Test
    fun publicarParaTodosSemHorarioMantemOHorarioPadraoDaPublicacao() {
        montar(busca = true, inicio = RotasChamadaCasa.publicarDaBusca(RascunhoDeVagaDaBusca("casa-1", garcom.id)))

        rule.waitUntil(5_000) { publicacao?.estado?.value?.funcaoId != null }
        rule.runOnIdle {
            val estado = publicacao!!.estado.value
            assertEquals(garcom.id, estado.funcaoId)
            assertEquals(true, estado.fim.isAfter(estado.inicio))
        }
    }
}
