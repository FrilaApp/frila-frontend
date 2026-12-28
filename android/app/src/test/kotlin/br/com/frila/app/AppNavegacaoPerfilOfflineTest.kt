package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.rede.UsuarioDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.perfil.TextosPontoBase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * QA de 17/12: contratante (sem ou com casa) que entra na Conta sem rede, volta a rede e toca "Tentar novamente" ficava
 * sem os atalhos, porque o perfil e as casas são consultas separadas e só o perfil era refeito. Aqui a consulta das
 * casas falha na primeira vez (sem rede) e dá certo na segunda; o perfil também.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppNavegacaoPerfilOfflineTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun conta(perfil: String) = UsuarioDto("u1", perfil, "Conta de Teste", null, "conta@example.test", "1990-01-01", "ativa")
    private val erroDeRede = EstadoPerfil(status = StatusPerfil.ERRO, mensagemErro = "Sem conexão. Verifique sua internet e tente de novo.")
    private fun carregado(perfil: String) = EstadoPerfil(status = StatusPerfil.SUCESSO, conta = conta(perfil))

    /** Primeira consulta de casas falha sem rede; as seguintes seguem [depois]. */
    private fun casasQueVoltam(depois: () -> List<EstabelecimentoDaContaDto>): Pair<ServicoMembros, () -> Int> {
        var chamadas = 0
        val servico = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } answers {
                if (++chamadas == 1) throw IOException("sem rede") else depois()
            }
        }
        return servico to { chamadas }
    }

    private var carregamentosDoPerfil = 0

    private fun montar(
        servico: ServicoMembros,
        primeira: EstadoPerfil,
        monitor: MonitorDeConectividadeFalso = MonitorDeConectividadeFalso(),
        depois: EstadoPerfil,
    ) {
        // Como o app: a tela nasce carregando; a 1ª leitura dá [primeira] (sem rede) e as seguintes dão [depois].
        val estadoDoPerfil = MutableStateFlow(EstadoPerfil())
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val perfil = mockk<PerfilViewModel>(relaxed = true) {
            every { estado } returns estadoDoPerfil
            every { carregar() } answers {
                estadoDoPerfil.value = if (++carregamentosDoPerfil == 1) primeira else depois
                mockk<Job>(relaxed = true)
            }
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        viewModel { entrada }
                        viewModel { perfil }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = monitor,
                    navController = nav,
                    biometriaHabilitada = true,
                    servicoMembros = servico,
                )
            }
        }
        rule.runOnIdle { nav.navigate(Rotas.PERFIL) }
        rule.waitForIdle()
    }

    private fun existe(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun esperarTag(tag: String) = rule.waitUntil(5_000) { existe(tag) }
    private fun tocarEmTentarNovamente() = rule.onAllNodesWithText("Tentar novamente")[0].performClick()

    @Test
    fun contratanteNovoRecuperaOsAtalhosAoTentarNovamente() {
        val (casas, chamadas) = casasQueVoltam { emptyList() }
        montar(casas, erroDeRede, depois = carregado("contratante"))

        // Sem rede: nenhum atalho de casa nem de profissional.
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
        assertTrue(!existe(ENTRADA_TENHO_UM_CONVITE))
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))

        tocarEmTentarNovamente()

        esperarTag("perfil-cadastrar-estabelecimento")
        assertTrue(existe(ENTRADA_TENHO_UM_CONVITE))
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))
        assertEquals(2, chamadas())
    }

    @Test
    fun contratanteComCasaRecuperaOsAtalhosAoTentarNovamente() {
        val (casas, _) = casasQueVoltam { listOf(EstabelecimentoDaContaDto(id = "casa-1", nome = "Casa 1", papel = "administrador")) }
        montar(casas, erroDeRede, depois = carregado("contratante"))

        assertTrue(!existe(ENTRADA_PUBLICAR_ESCALA))
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))

        tocarEmTentarNovamente()

        esperarTag(ENTRADA_PUBLICAR_ESCALA)
        assertTrue(existe(ENTRADA_EQUIPE_DA_CASA))
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))
    }

    @Test
    fun profissionalRecuperaOsAtalhosAoTentarNovamenteSemAtalhosDeCasa() {
        var chamadas = 0
        val casas = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } answers {
                if (++chamadas == 1) throw IOException("sem rede")
                throw ErroDaApi(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel", null, "x")
            }
        }
        montar(casas, erroDeRede, depois = carregado("profissional"))

        // Sem rede ainda não se sabe o papel: nem "Algo não bate?" (do profissional) nem atalhos de casa.
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))

        tocarEmTentarNovamente()

        esperarTag(ENTRADA_CONTESTAR_DESPACHO)
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
        assertTrue(!existe(ENTRADA_TENHO_UM_CONVITE))
        assertEquals(2, chamadas)
    }

    @Test
    fun voltaDaRedeRefazPerfilECasasSemTocarEmNada() {
        val monitor = MonitorDeConectividadeFalso(StatusConectividade.SEM_CONEXAO)
        val (casas, _) = casasQueVoltam { listOf(EstabelecimentoDaContaDto(id = "casa-1", nome = "Casa 1", papel = "administrador")) }
        montar(casas, erroDeRede, monitor, carregado("contratante"))
        assertTrue(!existe(ENTRADA_PUBLICAR_ESCALA))
        val antes = carregamentosDoPerfil

        monitor.definirStatus(StatusConectividade.CONECTADO)

        esperarTag(ENTRADA_PUBLICAR_ESCALA)
        assertEquals(antes + 1, carregamentosDoPerfil)
    }

    @Test
    fun comOPerfilCarregadoMasSemAsCasasAvisaESoRecuperaPeloTentarNovamente() {
        val (casas, _) = casasQueVoltam { emptyList() }
        montar(casas, carregado("contratante"), depois = carregado("contratante"))

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Não conseguimos carregar os atalhos da sua conta agora.").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))

        tocarEmTentarNovamente()

        esperarTag("perfil-cadastrar-estabelecimento")
        rule.onAllNodesWithText("Não conseguimos carregar os atalhos da sua conta agora.").assertCountEquals(0)
    }

    private val avisoDeAtalhos = "Não conseguimos carregar os atalhos da sua conta agora."
    private fun casasSempreFora() = mockk<ServicoMembros> { coEvery { listarMeusEstabelecimentos() } throws IOException("503") }

    // Acompanhamento B: casas indisponíveis, mas a conta já disse que é profissional.

    @Test
    fun profissionalSemPerfilComCasasForaTemOBotaoDeDefinirOPontoBase() {
        val semPerfil = erroDeRede.copy(conta = conta("profissional"), perfilNaoEncontrado = true)
        montar(casasSempreFora(), semPerfil, depois = semPerfil)

        rule.waitUntil(5_000) { rule.onAllNodesWithText(TextosPontoBase.DEFINIR).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText(avisoDeAtalhos).assertCountEquals(0)
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
    }

    @Test
    fun profissionalComPerfilComCasasForaMantemOsAtalhosDeProfissionalSemAviso() {
        montar(casasSempreFora(), carregado("profissional"), depois = carregado("profissional"))

        esperarTag(ENTRADA_CONTESTAR_DESPACHO)
        rule.onAllNodesWithText(avisoDeAtalhos).assertCountEquals(0)
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
        assertTrue(!existe(ENTRADA_TENHO_UM_CONVITE))
    }

    @Test
    fun contratanteComCasasForaContinuaSemAtalhosEComAviso() {
        montar(casasSempreFora(), carregado("contratante"), depois = carregado("contratante"))

        rule.waitUntil(5_000) { rule.onAllNodesWithText(avisoDeAtalhos).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))
        assertTrue(!existe("perfil-cadastrar-estabelecimento"))
    }

    @Test
    fun papelDesconhecidoComCasasForaSegueIndisponivel_contaFalhouEPapelEstranho() {
        // minhaConta também falhou: sem conta no estado, sem atalho de nenhum papel e sem o botão do ponto base.
        montar(casasSempreFora(), erroDeRede, depois = erroDeRede)
        rule.waitForIdle()
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))
        assertTrue(rule.onAllNodesWithText(TextosPontoBase.DEFINIR).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun papelDesconhecidoComPerfilCarregadoMostraOAvisoSemAtalhos() {
        montar(casasSempreFora(), carregado("papel_novo"), depois = carregado("papel_novo"))

        rule.waitUntil(5_000) { rule.onAllNodesWithText(avisoDeAtalhos).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!existe(ENTRADA_CONTESTAR_DESPACHO))
    }

    @Test
    fun profissionalComCasasForaRecuperaNaVoltaDaRedeERefazAsCasas() {
        val monitor = MonitorDeConectividadeFalso(StatusConectividade.SEM_CONEXAO)
        val semPerfil = erroDeRede.copy(conta = conta("profissional"), perfilNaoEncontrado = true)
        val (casas, chamadas) = casasQueVoltam { throw ErroDaApi(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel", null, "x") }
        montar(casas, semPerfil, monitor, carregado("profissional"))
        rule.waitUntil(5_000) { rule.onAllNodesWithText(TextosPontoBase.DEFINIR).fetchSemanticsNodes().isNotEmpty() }

        monitor.definirStatus(StatusConectividade.CONECTADO)

        esperarTag(ENTRADA_CONTESTAR_DESPACHO)
        assertEquals(2, chamadas())
    }

    @Test
    fun online_aClassificacaoDasFalhasDaListaDeCasas() = runBlocking {
        fun falhando(erro: Exception) = mockk<ServicoMembros> { coEvery { listarMeusEstabelecimentos() } throws erro }
        assertEquals(CasasDaConta.Desconhecidas, buscarCasasDaConta(null))
        assertEquals(
            CasasDaConta.Desconhecidas,
            buscarCasasDaConta(falhando(ErroDaApi(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel", null, "x"))),
        )
        assertEquals(CasasDaConta.Indisponivel, buscarCasasDaConta(falhando(ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x"))))
        assertEquals(CasasDaConta.Indisponivel, buscarCasasDaConta(falhando(IOException("sem rede"))))
        assertEquals(CasasDaConta.Indisponivel, buscarCasasDaConta(falhando(IllegalStateException("corpo não é JSON"))))
        assertEquals(CasasDaConta.Indisponivel, buscarCasasDaConta(falhando(ErroDaApi(CodigoErroAPI.DESCONHECIDO, "desconhecido", null, "x"))))
    }

    @Test
    fun online_buscarCasasDaContaPreservaTipoEReputacaoEAceitaNulos() = runBlocking {
        val reputacao = br.com.frila.core.rede.ReputacaoDto(positivas = 4, total = 5, turnosConsiderados = 5, turnosRealizados = 6)
        val servicoCompleto = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } returns listOf(
                br.com.frila.core.rede.EstabelecimentoDaContaDto(
                    id = "c1",
                    nome = "Bar da Lia",
                    papel = "administrador",
                    tipo = "food_service",
                    reputacao = reputacao,
                ),
            )
        }
        val completa = buscarCasasDaConta(servicoCompleto) as CasasDaConta.Primeira
        assertEquals("food_service", completa.tipo)
        assertEquals(br.com.frila.core.dominio.modelo.PapelMembro.ADMINISTRADOR, completa.papel)
        assertEquals(reputacao, completa.reputacao)

        val servicoMinimo = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } returns listOf(
                br.com.frila.core.rede.EstabelecimentoDaContaDto(
                    id = "c2",
                    nome = "Casa Nova",
                    papel = "desconhecido",
                    tipo = null,
                    reputacao = null,
                ),
            )
        }
        val minima = buscarCasasDaConta(servicoMinimo) as CasasDaConta.Primeira
        assertEquals(null, minima.tipo)
        assertEquals(null, minima.papel)
        assertEquals(null, minima.reputacao)
    }
}
