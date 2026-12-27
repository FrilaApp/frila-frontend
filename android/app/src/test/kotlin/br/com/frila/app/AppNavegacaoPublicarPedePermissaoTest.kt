package br.com.frila.app

import br.com.frila.core.rede.ValorParaCompararDto
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import android.content.Intent
import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.MeuEstabelecimentoDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import br.com.frila.feature.vagas.publicacao.TextosPublicarVaga
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Item 249: publicar a vaga de verdade, pela rota do app, leva a casa à explicação das notificações (iOS `FluxoDoContratante.swift:370-376`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppNavegacaoPublicarPedePermissaoTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private var publicacaoViewModel: PublicarVagaViewModel? = null
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    @Before
    fun zerar() {
        SessaoDoPedidoDaCasa.resetarParaTestes()
    }

    @After
    fun limpar() {
        SessaoDoPedidoDaCasa.resetarParaTestes()
    }

    private fun montar() {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val perfil = mockk<PerfilViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO))
        }
        val membros = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } returns listOf(EstabelecimentoDaContaDto("casa-1", "Casa 1", "administrador"))
            coEvery { meuEstabelecimento(any()) } returns MeuEstabelecimentoDto(
                id = "casa-1", nome = "Bar da Lia", tipo = "food_service", endereco = "CLS 408, Bloco B, Loja 12",
                regiaoAdministrativa = "Plano Piloto", ponto = CoordenadaDto(-15.7942, -47.8822), papel = "operador",
            )
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        viewModel { entrada }
                        viewModel { perfil }
                        viewModel { (estabelecimento: EstabelecimentoDaVaga) ->
                            PublicarVagaViewModel(
                                estabelecimento = estabelecimento,
                                buscarFuncoes = { listOf(FuncaoDto("f1", "Garçom", "Salão")) },
                                enviarVaga = { VagaPublicadaDto("v1", listOf("p1")) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                                lerValoresParaComparar = {
                                    listOf(ValorParaCompararDto("f1", "Para comparar: garçom em serviço de bufê no DF", 17_800, 25_200, 7, FONTE, "2099-04-30"))
                                },
                            ).also { publicacaoViewModel = it }
                        }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    servicoMembros = membros,
                )
            }
        }
        rule.runOnIdle { nav.navigate(Rotas.publicarVaga("casa-1")) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(TextosPublicarVaga.TITULO).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun dialogos() = rule.onAllNodesWithTag(TextosPermissaoDaCasa.TAG_DIALOGO).fetchSemanticsNodes().size

    @Test
    fun `publicar a vaga mostra a explicacao das notificacoes e antes de publicar nao mostra`() {
        montar()
        assertEquals(0, dialogos())

        val vm = publicacaoViewModel!!
        runBlocking {
            vm.carregarFuncoes().join()
            vm.escolherFuncao("f1")
            vm.editarValor("140")
            vm.editarPosicoes("2")
            vm.editarResponsavel("Lia")
            vm.publicar().join()
        }
        rule.waitForIdle()

        assertEquals("v1", vm.estado.value.publicada?.vagaId)
        rule.waitUntil(5_000) { dialogos() == 1 }
    }

    @Test
    fun `Ver a fonte abre a convencao no navegador e o formulario fica como estava`() {
        montar()
        val vm = publicacaoViewModel!!
        rule.runOnIdle { vm.escolherFuncao("f1"); vm.editarValor("150") }

        rule.onNodeWithText("Ver a fonte").performScrollTo().performClick()
        rule.waitForIdle()

        val aberta = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, aberta.action)
        assertEquals(FONTE, aberta.dataString)
        assertEquals("150", vm.estado.value.valor)
    }

    private companion object {
        const val FONTE = "https://exemplo.invalid/convencao.pdf"
    }
}
