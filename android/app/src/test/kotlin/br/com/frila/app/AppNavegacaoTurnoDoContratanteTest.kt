package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.turnos.OcorrenciaTurnoViewModel
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.TextosTurnoDoContratante
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
 * Cartão zqub2hps: a rota do turno pela casa existe no grafo, lê o turno do painel, fica atrás da guarda
 * biométrica, abre a partir de Minhas vagas e leva o contexto até o ViewModel; falhas de leitura e turno
 * inexistente têm tela própria.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1600dp")
class AppNavegacaoTurnoDoContratanteTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val contextos = mutableListOf<ContextoDoTurnoContratante>()
    private val confirmados = mutableListOf<String>()
    private var biometria = false
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } answers { biometria }
    }

    private fun painel(
        estabelecimentoId: String = "est-1",
        turnoId: String? = "t1",
        vagaId: String = "v1",
        posicaoId: String = "p1",
    ) = PainelDto(
        estabelecimentoId = estabelecimentoId,
        checkinsPendentes = emptyList(),
        vagas = listOf(
            VagaNoPainelDto(
                vaga = VagaResumoDto(vagaId, "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000),
                modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
                posicoes = listOf(
                    PosicaoNoPainelDto(
                        id = posicaoId, estado = "confirmada", turnoId = turnoId, verificacao = "pendente", emAtraso = false,
                        checkinEm = "2026-11-12T21:02:00Z", checkinTipo = "manual",
                        profissional = PerfilPublicoDto("pr1", "profissional", "Ana", reputacao = ReputacaoDto(1, 1, null, 1, 1)),
                    ),
                ),
            ),
        ),
    )

    /** Parâmetros de cada `DenunciaViewModel` criado pela rota: tipo do alvo, id do alvo, turno e chamada. */
    private val denuncias = mutableListOf<List<String?>>()

    /** `turnoId` de cada `OcorrenciaTurnoViewModel` criado pela rota de suporte. */
    private val ocorrencias = mutableListOf<String>()

    private val pedidos = mutableListOf<String>()
    private val janelas = mutableListOf<Pair<java.time.Instant, java.time.Instant>>()

    /** O painel de cada casa, pelo id. */
    private fun servicoPorCasa(resposta: (String) -> Result<PainelDto>): ServicoVagas = mockk {
        coEvery { painelEstabelecimento(any(), any(), any()) } answers {
            pedidos += firstArg<String>()
            resposta(firstArg())
        }
    }

    private fun membrosDe(vararg casas: Pair<String, String>): ServicoMembros = mockk {
        coEvery { listarMeusEstabelecimentos() } returns casas.map { (id, nome) -> EstabelecimentoDaContaDto(id, nome, "administrador") }
    }

    private fun servicoCom(resposta: () -> Result<PainelDto>): ServicoVagas = mockk {
        coEvery { painelEstabelecimento(any(), any(), any()) } answers {
            pedidos += firstArg<String>()
            janelas += secondArg<java.time.Instant>() to thirdArg<java.time.Instant>()
            resposta()
        }
    }

    private fun montar(servicoVagas: ServicoVagas?, inicio: String? = null, servicoMembros: ServicoMembros? = null) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        viewModel { entrada }
                        viewModel { (contexto: ContextoDoTurnoContratante) ->
                            contextos += contexto
                            AcompanhamentoContratanteViewModel(
                                contexto = contexto,
                                confirmar = { id ->
                                    confirmados += id
                                    Result.success(ResultadoRegistroDto(id, "manual", "verificado", "2026-11-12T21:05:00Z"))
                                },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { (alvoTipo: TipoDeAlvo, alvoId: String, turnoId: String?, chamadaId: String?) ->
                            denuncias += listOf(alvoTipo.chave, alvoId, turnoId, chamadaId)
                            DenunciaViewModel(
                                alvoTipo = alvoTipo,
                                alvoId = alvoId,
                                denunciar = { error("o teste de navegação não envia a denúncia") },
                                bloquear = { _, _ -> error("o teste de navegação não bloqueia") },
                                turnoId = turnoId,
                                chamadaId = chamadaId,
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { (turnoId: String) ->
                            ocorrencias += turnoId
                            OcorrenciaTurnoViewModel(turnoId = turnoId, servicoTurnos = mockk(relaxed = true), escopo = CoroutineScope(Dispatchers.Unconfined))
                        }
                        viewModel { (estabelecimentoId: String, nome: String?, recem: String?) ->
                            MinhasVagasViewModel(
                                estabelecimentoId = estabelecimentoId,
                                nomeEstabelecimento = nome,
                                vagaRecemPublicadaId = recem,
                                buscarPainel = { _, _, _ -> Result.success(painel(estabelecimentoId)) },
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
                    biometriaHabilitada = true, // C0-11: a trava desligada é o padrão; aqui se testa o código dormente
                    servicoMembros = servicoMembros,
                    servicoVagas = servicoVagas,
                )
            }
        }
        inicio?.let { rule.runOnIdle { nav.navigate(it) } }
    }

    private fun rotaAtual() = nav.currentDestination?.route

    private fun esperar(texto: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `a rota le o turno do painel da casa e abre a tela com o contexto`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))

        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle {
            assertEquals(Rotas.TURNO_DO_CONTRATANTE, rotaAtual())
            assertEquals(listOf("est-1"), pedidos)
            // A mesma janela de Minhas vagas: 365 dias para cada lado.
            val (de, ate) = janelas.single()
            assertEquals(730L, java.time.Duration.between(de, ate).toDays())
            assertTrue(de.isBefore(java.time.Instant.now()) && ate.isAfter(java.time.Instant.now()))
            val contexto = contextos.single()
            assertEquals("t1", contexto.turnoId)
            assertEquals("Ana", contexto.profissional?.nome)
            assertEquals("manual", contexto.checkinTipo)
        }
        rule.onNodeWithText("Garçom").assertExists()
    }

    @Test
    fun `C0-9 - do turno da casa chega-se a denuncia da profissional, com o turno`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.onNodeWithContentDescription("Denunciar Ana").performScrollTo().performClick()
        rule.waitUntil(5_000) { denuncias.isNotEmpty() }

        rule.runOnIdle {
            assertEquals(Rotas.DENUNCIA, rotaAtual())
            // Alvo é o perfil público da profissional (`PerfilPublicoDto.id`), como o iOS.
            assertEquals(listOf(listOf("profissional", "pr1", "t1", null)), denuncias)
        }
    }

    @Test
    fun `do turno da casa chega-se ao relato de ocorrencia, com o turno`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.onNodeWithText(TextosTurnoDoContratante.PEDIR_AJUDA).performScrollTo().performClick()
        rule.waitUntil(5_000) { ocorrencias.isNotEmpty() }

        rule.runOnIdle {
            assertEquals(Rotas.OCORRENCIA, rotaAtual())
            assertEquals(listOf("t1"), ocorrencias)
        }
    }

    @Test
    fun `confirmar presenca chama o servico com o turno e mostra a presenca verificada`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.onNodeWithText(TextosTurnoDoContratante.CONFIRMAR_PRESENCA).performClick()

        rule.runOnIdle { assertEquals(listOf("t1"), confirmados) }
        rule.onNodeWithText(TextosTurnoDoContratante.VERIFICADA).assertExists()
    }

    @Test
    fun `ids com caracteres especiais chegam inteiros ao painel e ao contexto`() {
        montar(
            servicoCom { Result.success(painel("est/1", "t#1", "vaga com espaco", "pos&1")) },
            Rotas.turnoDoContratante("est/1", "vaga com espaco", "pos&1"),
        )

        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle {
            assertEquals(listOf("est/1"), pedidos)
            assertEquals("t#1", contextos.single().turnoId)
        }
    }

    private fun naoEncontradoCom(resposta: PainelDto) {
        montar(servicoCom { Result.success(resposta) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))

        esperar(TextosTurnoDoContratanteDaRota.NAO_ENCONTRADO)

        rule.runOnIdle { assertTrue(contextos.isEmpty()) }
        assertEquals(0, rule.onAllNodesWithText("Tentar novamente").fetchSemanticsNodes().size)
    }

    @Test
    fun `posicao que sumiu do painel mostra nao encontrado sem criar o ViewModel`() = naoEncontradoCom(painel(posicaoId = "outra"))

    @Test
    fun `vaga que sumiu do painel mostra nao encontrado sem criar o ViewModel`() = naoEncontradoCom(painel(vagaId = "outra"))

    @Test
    fun `posicao sem turno mostra nao encontrado sem criar o ViewModel`() = naoEncontradoCom(painel(turnoId = null))

    @Test
    fun `painel de outra casa mostra nao encontrado sem criar o ViewModel`() = naoEncontradoCom(painel(estabelecimentoId = "outra-casa"))

    @Test
    fun `falha de leitura oferece tentar novamente e abre o turno na segunda tentativa`() {
        var chamadas = 0
        montar(
            servicoCom { if (++chamadas == 1) Result.failure(IllegalStateException("corpo não é JSON")) else Result.success(painel()) },
            Rotas.turnoDoContratante("est-1", "v1", "p1"),
        )
        esperar(TextosTurnoDoContratanteDaRota.FALHA)
        rule.runOnIdle { assertTrue(contextos.isEmpty()) }

        rule.onNodeWithText("Tentar novamente").performClick()
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle { assertEquals(2, chamadas) }
    }

    @Test
    fun `lancamento escapando do servico tambem mostra a falha com nova tentativa`() {
        val servico = mockk<ServicoVagas> {
            coEvery { painelEstabelecimento(any(), any(), any()) } throws IllegalStateException("explodiu")
        }
        montar(servico, Rotas.turnoDoContratante("est-1", "v1", "p1"))

        esperar(TextosTurnoDoContratanteDaRota.FALHA)

        rule.onNodeWithText("Tentar novamente").assertExists()
        rule.runOnIdle { assertTrue(contextos.isEmpty()) }
    }

    @Test
    fun `sem permissao mostra o motivo e nao oferece tentar novamente`() {
        val erro = ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", null, "x")
        montar(servicoCom { Result.failure(erro) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))

        esperar(TextosTurnoDoContratanteDaRota.SEM_PERMISSAO)

        assertEquals(0, rule.onAllNodesWithText("Tentar novamente").fetchSemanticsNodes().size)
    }

    @Test
    fun `sem o servico no grafo a rota mostra a falha em vez de travar no carregando`() {
        montar(null, Rotas.turnoDoContratante("est-1", "v1", "p1"))

        esperar(TextosTurnoDoContratanteDaRota.FALHA)
        assertEquals(0, rule.onAllNodesWithText("Tentar novamente").fetchSemanticsNodes().size)
    }

    @Test
    fun `voltar devolve a tela anterior`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.onNodeWithContentDescription(TextosTurnoDoContratante.ROTULO_VOLTAR).performClick()

        rule.runOnIdle { assertEquals(Rotas.ENTRADA, rotaAtual()) }
    }

    @Test
    fun `de Minhas vagas, acompanhar turno abre a rota com casa, vaga e posicao`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.minhasVagas("est-1", "Bar da Lia"))
        esperar("Acompanhar turno de Ana")

        rule.onNodeWithText("Acompanhar turno de Ana").performScrollTo().performClick()
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle {
            assertEquals(Rotas.TURNO_DO_CONTRATANTE, rotaAtual())
            val argumentos = nav.currentBackStackEntry?.arguments
            assertEquals("est-1", argumentos?.getString("estabelecimentoId"))
            assertEquals("v1", argumentos?.getString("vagaId"))
            assertEquals("p1", argumentos?.getString("posicaoId"))
            assertEquals("t1", contextos.single().turnoId)
        }
    }

    @Test
    fun `com biometria ativada a rota redireciona para o desbloqueio sem ler o painel nem criar o ViewModel`() {
        biometria = true
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratante("est-1", "v1", "p1"))
        rule.waitForIdle()

        rule.runOnIdle {
            assertEquals(Rotas.DESBLOQUEIO, rotaAtual())
            assertTrue(pedidos.isEmpty())
            assertTrue(contextos.isEmpty())
        }
    }

    @Test
    fun `2AumESuF - a rota do aviso acha o turno pelo turno_id no painel da casa e abre a tela`() {
        montar(servicoCom { Result.success(painel()) }, Rotas.turnoDoContratanteAviso("est-1", "t1"))

        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle {
            assertEquals(Rotas.TURNO_DO_CONTRATANTE_AVISO, rotaAtual())
            assertEquals(listOf("est-1"), pedidos)
            assertEquals("t1", contextos.single().turnoId)
        }
    }

    private fun turnoDeOutraCasaCaiEmMinhasVagas(resposta: PainelDto) {
        montar(servicoCom { Result.success(resposta) }, Rotas.turnoDoContratanteAviso("est-1", "t1"))

        rule.waitUntil(5_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        rule.runOnIdle {
            assertTrue("a casa ficou no turno da rota do aviso", nav.currentBackStack.value.none { it.destination.route == Rotas.TURNO_DO_CONTRATANTE_AVISO })
            assertTrue(contextos.isEmpty())
        }
        assertEquals(0, rule.onAllNodesWithText(TextosTurnoDoContratanteDaRota.NAO_ENCONTRADO).fetchSemanticsNodes().size)
    }

    @Test
    fun `2AumESuF - turno que nao esta no painel da casa em uso cai em Minhas vagas, nunca em nao encontrado`() =
        turnoDeOutraCasaCaiEmMinhasVagas(painel(turnoId = "t-de-outra-casa"))

    @Test
    fun `2AumESuF - painel de outra casa tambem cai em Minhas vagas`() =
        turnoDeOutraCasaCaiEmMinhasVagas(painel(estabelecimentoId = "outra-casa"))

    @Test
    fun `2AumESuF - falha de leitura na rota do aviso mostra a falha com nova tentativa, nao Minhas vagas`() {
        montar(servicoCom { Result.failure(RuntimeException("rede")) }, Rotas.turnoDoContratanteAviso("est-1", "t1"))

        esperar(TextosTurnoDoContratanteDaRota.FALHA)

        rule.runOnIdle { assertEquals(Rotas.TURNO_DO_CONTRATANTE_AVISO, rotaAtual()) }
    }

    @Test
    fun `D50 - o aviso de outra casa da conta abre o turno dela e diz de que casa e`() {
        montar(
            servicoPorCasa { casa -> Result.success(painel(casa, turnoId = if (casa == "est-3") "t1" else "outro-de-$casa")) },
            Rotas.turnoDoContratanteAviso("est-1", "t1"),
            membrosDe("est-1" to "Bar da Lia", "est-2" to "Café do Norte", "est-3" to "Empório Sul"),
        )

        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.onNodeWithText("Este turno é de Empório Sul, outra casa da sua conta.").assertExists()
        rule.runOnIdle {
            assertEquals(Rotas.TURNO_DO_CONTRATANTE_AVISO, rotaAtual())
            val contexto = contextos.single()
            assertEquals("t1", contexto.turnoId)
            assertEquals("est-3", contexto.estabelecimentoId)
            assertEquals(listOf("est-1", "est-2", "est-3", "est-3"), pedidos)
        }
    }

    @Test
    fun `D50 - turno da casa em uso nao procura nas outras nem fala de outra casa`() {
        val membros = membrosDe("est-1" to "Bar da Lia", "est-2" to "Café do Norte")
        montar(servicoPorCasa { Result.success(painel(it)) }, Rotas.turnoDoContratanteAviso("est-1", "t1"), membros)

        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle { assertEquals(listOf("est-1"), pedidos) }
        assertEquals(0, rule.onAllNodesWithText("outra casa da sua conta", substring = true).fetchSemanticsNodes().size)
        coVerify(exactly = 0) { membros.listarMeusEstabelecimentos() }
    }

    @Test
    fun `D50 - turno que nenhuma casa tem segue indo a Minhas vagas`() {
        montar(
            servicoPorCasa { Result.success(painel(it, turnoId = "outro")) },
            Rotas.turnoDoContratanteAviso("est-1", "t1"),
            membrosDe("est-1" to "Bar da Lia", "est-2" to "Café do Norte"),
        )

        rule.waitUntil(5_000) { rotaAtual() == Rotas.MINHAS_VAGAS }
        rule.runOnIdle { assertTrue(contextos.isEmpty()) }
    }

    @Test
    fun `D50 - falha ao ler a outra casa mostra a falha, e tentar de novo abre o turno`() {
        var semRede = true
        montar(
            servicoPorCasa { casa ->
                if (casa == "est-2" && semRede) Result.failure(RuntimeException("rede"))
                else Result.success(painel(casa, turnoId = if (casa == "est-2") "t1" else "outro"))
            },
            Rotas.turnoDoContratanteAviso("est-1", "t1"),
            membrosDe("est-1" to "Bar da Lia", "est-2" to "Café do Norte"),
        )
        esperar(TextosTurnoDoContratanteDaRota.FALHA)
        rule.runOnIdle { assertEquals(Rotas.TURNO_DO_CONTRATANTE_AVISO, rotaAtual()) }

        semRede = false
        rule.onNodeWithText("Tentar novamente").performClick()
        esperar(TextosTurnoDoContratante.CONFIRMAR_PRESENCA)

        rule.runOnIdle { assertEquals("est-2", contextos.single().estabelecimentoId) }
    }

    @Test
    fun `construtor de rota monta e codifica o caminho`() {
        assertEquals("turno_do_contratante/est-1/v1/p1", Rotas.turnoDoContratante("est-1", "v1", "p1"))
        assertEquals("turno_do_contratante/a%2Fb/c%20d/e%26f", Rotas.turnoDoContratante("a/b", "c d", "e&f"))
        assertEquals("turno_do_contratante/{estabelecimentoId}/{vagaId}/{posicaoId}", Rotas.TURNO_DO_CONTRATANTE)
        assertEquals("turno_do_contratante_aviso/a%2Fb/t%201", Rotas.turnoDoContratanteAviso("a/b", "t 1"))
    }
}
