package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.AlvoBloqueado
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.MembroDaEquipeDto
import br.com.frila.core.rede.MeuEstabelecimentoDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.chamadas.casa.ChamadaDiretaViewModel
import br.com.frila.feature.chamadas.casa.TextosChamadaCasa
import br.com.frila.feature.chamadas.casa.VagaAnteriorChamada
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.equipe.IncluirNaEquipeViewModel
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.LidoDoTurnoDaCasa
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
 * Cartão rZB0pa5a (F6): no fim do turno com presença verificada e chave `chamada_direta` ligada, a casa vê
 * "Chamar de novo" e abre a folha pré-preenchida com a vaga anterior (paridade com o iOS).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class AppNavegacaoChamarDeNovoNoTurnoTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val agora = Instant.parse("2026-11-16T15:00:00Z")
    private val vagasRecebidas = mutableListOf<VagaAnteriorChamada?>()
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private fun painel(
        verificacao: String = "verificado",
        inicioEm: String = "2026-11-09T21:00:00Z",
        fimEm: String = "2026-11-10T02:00:00Z",
        valorCentavos: Long = 18_500L,
    ) = PainelDto(
        estabelecimentoId = "est-1",
        checkinsPendentes = emptyList(),
        vagas = listOf(
            VagaNoPainelDto(
                vaga = VagaResumoDto("v1", "Barman", "SQN 108", "Asa Norte", inicioEm, fimEm, valorCentavos),
                modo = "urgencia",
                estado = "publicada",
                oculta = false,
                alertaVagaVazia = false,
                candidatosPendentes = 0,
                posicoes = listOf(
                    PosicaoNoPainelDto(
                        id = "p1",
                        estado = "confirmada",
                        turnoId = "t1",
                        verificacao = verificacao,
                        emAtraso = false,
                        checkinEm = inicioEm,
                        checkinTipo = "geolocalizado",
                        profissional = PerfilPublicoDto("pr1", "profissional", "Ana", reputacao = ReputacaoDto(1, 1, null, 1, 1)),
                    ),
                ),
            ),
        ),
    )

    private fun montar(
        painel: PainelDto,
        chamadaDiretaHabilitada: Boolean = true,
        avaliacaoJaDada: Boolean? = null,
        profissionalBloqueado: Boolean = false,
    ) {
        val servicoVagas = mockk<ServicoVagas> {
            coEvery { painelEstabelecimento(any(), any(), any()) } returns Result.success(painel)
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val bloqueios = BloqueiosDaSessao()
        if (profissionalBloqueado) {
            bloqueios.registrar(AlvoBloqueado(TipoDeAlvo.PROFISSIONAL, "pr1"))
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single { bloqueios }
                        viewModel { entrada }
                        viewModel { (contexto: ContextoDoTurnoContratante) ->
                            AcompanhamentoContratanteViewModel(
                                contexto = contexto,
                                confirmar = { id ->
                                    Result.success(ResultadoRegistroDto(id, "manual", "verificado", "2026-11-09T21:05:00Z"))
                                },
                                relogio = { agora },
                                lerTurnoDaCasa = { _, _ -> LidoDoTurnoDaCasa(avaliacao = avaliacaoJaDada, saiu = true) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { (estabelecimentoId: String, profissionalId: String) ->
                            IncluirNaEquipeViewModel(
                                estabelecimentoId = estabelecimentoId,
                                profissionalId = profissionalId,
                                listar = { emptyList() },
                                incluirMembro = { e, p -> MembroDaEquipeDto(e, p) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { parametros ->
                            val profissionalId: String = parametros[0]
                            val estabelecimentoId: String = parametros[1]
                            val regiaoId = parametros.values.getOrNull(2) as? Int
                            val vagaAnterior = parametros.values.getOrNull(3) as? VagaAnteriorChamada
                            vagasRecebidas += vagaAnterior
                            ChamadaDiretaViewModel(
                                profissionalId = profissionalId,
                                estabelecimentoId = estabelecimentoId,
                                recursoHabilitado = { true },
                                buscarCasa = {
                                    MeuEstabelecimentoDto(
                                        id = estabelecimentoId,
                                        nome = "Bistrô Ipê",
                                        tipo = "pj",
                                        endereco = "SQN 108",
                                        regiaoAdministrativa = "Asa Norte",
                                        ponto = CoordenadaDto(-15.79, -47.88),
                                        papel = "administrador",
                                    )
                                },
                                buscarFuncoes = {
                                    listOf(
                                        FuncaoDto("f1", "Garçom", "salao"),
                                        FuncaoDto("f2", "Barman", "bar"),
                                    )
                                },
                                chamar = { error("o teste não envia a chamada") },
                                regiaoId = regiaoId,
                                vagaAnterior = vagaAnterior,
                                relogio = { agora },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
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
                    biometriaHabilitada = true,
                    servicoMembros = null,
                    servicoVagas = servicoVagas,
                    chamadaDiretaHabilitada = chamadaDiretaHabilitada,
                )
            }
        }
        rule.runOnIdle { nav.navigate(Rotas.turnoDoContratante("est-1", "v1", "p1")) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Barman").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun noFimDoTurnoVerificadoComChaveLigadaMostraChamarDeNovoEAbreFolhaPreenchida() {
        montar(painel = painel(), chamadaDiretaHabilitada = true, avaliacaoJaDada = true)

        rule.waitUntil(5_000) { rule.onAllNodesWithTag("chamar-de-novo-pr1").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("chamar-de-novo-pr1").performScrollTo().assertIsDisplayed().performClick()
        rule.waitUntil(5_000) {
            nav.currentDestination?.route == RotasChamadaCasa.CHAMAR &&
                rule.onAllNodesWithText(TextosChamadaCasa.PREENCHIDO_COM_ULTIMA_VAGA).fetchSemanticsNodes().isNotEmpty()
        }

        val anterior = vagasRecebidas.single()
        assertNotNull(anterior)
        assertEquals("Barman", anterior?.funcao)
        assertEquals(18_500L, anterior?.valorCentavos)
        assertEquals(Instant.parse("2026-11-09T21:00:00Z"), anterior?.inicio)
        assertEquals(Instant.parse("2026-11-10T02:00:00Z"), anterior?.fim)
        rule.onNodeWithText(TextosChamadaCasa.PREENCHIDO_COM_ULTIMA_VAGA).assertIsDisplayed()
        rule.onNodeWithText("Barman").assertIsDisplayed()
    }

    @Test
    fun comChaveDesligadaNaoMostraChamarDeNovo() {
        montar(painel = painel(), chamadaDiretaHabilitada = false)

        rule.onNodeWithTag("chamar-de-novo-pr1").assertDoesNotExist()
    }

    @Test
    fun antesDoFimDoTurnoNaoMostraChamarDeNovo() {
        montar(
            painel = painel(inicioEm = "2026-11-16T12:00:00Z", fimEm = "2026-11-16T18:00:00Z"),
            chamadaDiretaHabilitada = true,
        )

        rule.onNodeWithTag("chamar-de-novo-pr1").assertDoesNotExist()
    }

    @Test
    fun semFimConhecidoNaoMostraChamarDeNovo() {
        montar(
            painel = painel(fimEm = ""),
            chamadaDiretaHabilitada = true,
        )

        rule.onNodeWithTag("chamar-de-novo-pr1").assertDoesNotExist()
    }

    @Test
    fun semPresencaVerificadaNaoMostraChamarDeNovo() {
        montar(painel = painel(verificacao = "pendente"), chamadaDiretaHabilitada = true)

        rule.onNodeWithTag("chamar-de-novo-pr1").assertDoesNotExist()
    }

    @Test
    fun comProfissionalBloqueadoNaoMostraChamarDeNovo() {
        montar(painel = painel(), chamadaDiretaHabilitada = true, profissionalBloqueado = true)

        rule.onNodeWithTag("chamar-de-novo-pr1").assertDoesNotExist()
    }
}
