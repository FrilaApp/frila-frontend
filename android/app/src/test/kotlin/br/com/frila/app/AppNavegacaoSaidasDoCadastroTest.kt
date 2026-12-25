package br.com.frila.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ExclusaoDeContaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.conta.ContaSuspensaViewModel
import br.com.frila.feature.conta.EstadoContaSuspensa
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.TextosExclusaoDeConta
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.perfil.FuncoesEHorariosViewModel
import br.com.frila.feature.perfil.OpcaoDePontoBase
import br.com.frila.feature.perfil.TextosPontoBase
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * As saídas de quem parou no meio do cadastro ou está suspenso, na navegação real (iOS #1479): "Excluir conta" abre a
 * exclusão, desistir devolve a pessoa ao que ela tinha preenchido, e excluir ou sair leva à entrada sem nada na pilha.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1400dp")
class AppNavegacaoSaidasDoCadastroTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val sessao = ArmazenamentoDeSessaoEmMemoria().also { it.salvarSessao(Sessao("tok", "ref", "bearer", 3600)) }
    private val cadastro = CadastroViewModel()
    private var pedidos = 0
    private var semRede = false
    private var outraConta = false
    private var criacoes = 0
    private var leiturasDoPerfil = 0
    private val destinos = mutableListOf<DestinoDaConta>()

    private val funcoes = FuncoesEHorariosViewModel(
        carregarPerfil = {
            leiturasDoPerfil++
            throw ErroDaApi(CodigoErroAPI.NAO_ENCONTRADO, "nao_encontrado", null, "x")
        },
        carregarFuncoes = { listOf(FuncaoDto("f-garcom", "Garçom", "Salão")) },
        criarPerfil = {
            criacoes++
            PerfilProfissionalDto(id = "p", usuarioId = "u", funcoes = emptyList(), reputacao = ReputacaoDto(0, 0, null, 0, 0))
        },
        atualizarPerfil = { error("a criação não atualiza") },
        opcoesDePontoBase = listOf(OpcaoDePontoBase("Guará", Coordenada(-15.8267, -47.9218))),
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun abrirEm(rota: String) {
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single<DestinoGuardado> {
                            object : DestinoGuardado {
                                override fun obter() = destinos.lastOrNull()
                                override fun salvar(destino: DestinoDaConta) { destinos += destino }
                                override fun limpar() = destinos.clear()
                            }
                        }
                        viewModel { mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) } }
                        viewModel { mockk<FeedVagasViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.ERRO)) } }
                        viewModel { mockk<ContaSuspensaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoContaSuspensa()) } }
                        viewModel { cadastro }
                        viewModel { funcoes }
                        viewModel {
                            ExclusaoDeContaViewModel(
                                excluir = {
                                    pedidos++
                                    if (semRede) throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x")
                                    ExclusaoDeContaDto("2026-12-24T12:00:00Z", "2027-01-08", 0)
                                },
                                aoConcluir = { if (!outraConta) sessao.limparSessao() },
                                outraContaNoAparelho = { outraConta },
                            )
                        }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    servicoMembros = null,
                )
            }
        }
        rule.runOnIdle { nav.navigate(rota) { popUpTo(0) { inclusive = true } } }
        rule.waitForIdle()
    }

    private fun rota(): String? = rule.runOnIdle { nav.currentDestination?.route }

    private fun confirmarAExclusao() {
        rule.onNodeWithText(TextosExclusaoDeConta.CONFIRMACAO_CHECK).performScrollTo().performClick()
        rule.onNodeWithText(TextosExclusaoDeConta.BOTAO_EXCLUIR).performScrollTo().performClick()
        rule.onNodeWithText(TextosExclusaoDeConta.DIALOGO_CONFIRMAR).performClick()
        rule.waitForIdle()
    }

    /** A exclusão termina em "Conta excluída", e é a pessoa quem volta para a entrada. */
    private fun voltarDaContaExcluida() {
        rule.waitUntil(5_000) { rota() == Rotas.CONTA_EXCLUIDA }
        rule.onNodeWithText(TextosExclusaoDeConta.CONCLUIDA_VOLTAR).performClick()
        rule.waitForIdle()
    }

    private fun conferirNaEntradaSemPilha() {
        rule.waitUntil(5_000) { rota() == Rotas.ENTRADA }
        assertFalse(sessao.estaAutenticado())
        assertEquals(null, rule.runOnIdle { nav.previousBackStackEntry })
    }

    @Test
    fun `excluir no meio do cadastro volta a entrada`() {
        abrirEm(Rotas.CADASTRO)

        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performScrollTo().performClick()
        assertEquals(Rotas.EXCLUSAO_DE_CONTA, rota())
        confirmarAExclusao()
        voltarDaContaExcluida()

        conferirNaEntradaSemPilha()
        assertEquals(1, pedidos)
    }

    @Test
    fun `desistir da exclusao volta ao cadastro com o que foi digitado`() {
        abrirEm(Rotas.CADASTRO)
        rule.runOnIdle { cadastro.aoMudarNome("Pessoa Sintética") }

        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performScrollTo().performClick()
        rule.onNodeWithContentDescription(TextosExclusaoDeConta.ROTULO_VOLTAR).performClick()

        assertEquals(Rotas.CADASTRO, rota())
        rule.onNodeWithText("Pessoa Sintética").performScrollTo().assertIsDisplayed()
        assertEquals(0, pedidos)
        assertTrue(sessao.estaAutenticado())
    }

    @Test
    fun `sair no meio do cadastro volta a entrada sem excluir`() {
        abrirEm(Rotas.CADASTRO)

        rule.onNodeWithTag("cadastro-sair").performScrollTo().performClick()
        assertTrue("sair espera a confirmação", sessao.estaAutenticado())
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()

        conferirNaEntradaSemPilha()
        assertEquals(0, pedidos)
    }

    @Test
    fun `sem internet a exclusao diz que falta conexao e a conta continua`() {
        semRede = true
        abrirEm(Rotas.CADASTRO)
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performScrollTo().performClick()

        confirmarAExclusao()

        rule.onNodeWithText(TextosExclusaoDeConta.ERRO_SEM_REDE).performScrollTo().assertIsDisplayed()
        assertEquals(Rotas.EXCLUSAO_DE_CONTA, rota())
        assertTrue(sessao.estaAutenticado())
    }

    @Test
    fun `excluir na criacao do perfil volta a entrada`() {
        abrirEm(Rotas.CRIAR_PERFIL)

        rule.onNodeWithTag("criacao-perfil-sair").performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performClick()
        rule.waitForIdle()
        confirmarAExclusao()
        voltarDaContaExcluida()

        conferirNaEntradaSemPilha()
    }

    @Test
    fun `desistir da exclusao na criacao do perfil mantem as escolhas e nao recarrega`() {
        abrirEm(Rotas.CRIAR_PERFIL)
        rule.runOnIdle { funcoes.alternarFuncao("f-garcom") }

        rule.onNodeWithTag("criacao-perfil-sair").performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(TextosExclusaoDeConta.ROTULO_VOLTAR).performClick()

        assertEquals(Rotas.CRIAR_PERFIL, rota())
        assertEquals(setOf("f-garcom"), funcoes.estado.value.funcoesSelecionadas)
        assertEquals(1, leiturasDoPerfil)
    }

    @Test
    fun `criado o perfil, abre a lista de vagas como raiz`() {
        abrirEm(Rotas.CRIAR_PERFIL)

        rule.onNodeWithTag("chip-funcao-f-garcom").performClick()
        rule.onNodeWithText(TextosPontoBase.BUSCAR_REGIAO).performScrollTo().performTextInput("guara")
        rule.onNodeWithText("Guará").performClick()
        rule.onNodeWithTag("botao-salvar-funcoes-horarios").performClick()

        rule.waitUntil(5_000) { rota() == Rotas.FEED }
        assertEquals(1, criacoes)
        assertEquals(listOf<DestinoDaConta>(DestinoDaConta.Profissional), destinos)
        assertEquals(null, rule.runOnIdle { nav.previousBackStackEntry })
    }

    @Test
    fun `conta suspensa consegue excluir a conta`() {
        abrirEm(Rotas.contaSuspensa())

        rule.onNodeWithTag("conta-suspensa-excluir-conta").performScrollTo().performClick()
        assertEquals(Rotas.EXCLUSAO_DE_CONTA, rota())
        confirmarAExclusao()
        voltarDaContaExcluida()

        conferirNaEntradaSemPilha()
    }

    @Test
    fun `com outra conta ja no aparelho, a exclusao da anterior nao a tira da sessao`() {
        outraConta = true
        abrirEm(Rotas.EXCLUSAO_DE_CONTA)

        confirmarAExclusao()

        rule.onNodeWithText(TextosExclusaoDeConta.EXCLUIDA_COM_OUTRA_CONTA).assertIsDisplayed()
        assertEquals(Rotas.EXCLUSAO_DE_CONTA, rota())
        assertTrue(sessao.estaAutenticado())
    }
}
