package br.com.frila.feature.vagas.detalhe

import android.content.Intent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.componentes.TextosVerNoMapa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaDetalheVagaTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        ControleSessaoNotificacao.resetarParaTestes()
    }

    private fun criarVaga(
        modo: String = "urgencia",
        funcaoNome: String = "Garçom",
        estabelecimentoNome: String = "Bar do Zé",
        incluiRefeicao: Boolean = true,
        incluiTransporte: Boolean = false,
        exigeMaterial: Boolean = false,
        positivas: Int = 7,
        total: Int = 7,
    ) = VagaAbertaDto(
        id = "11111111-1111-1111-1111-111111111111",
        funcao = FuncaoDto(id = "f1", nome = funcaoNome, categoria = "Salão"),
        estabelecimento = PerfilPublicoDto(
            id = "e1",
            tipo = "estabelecimento",
            nome = estabelecimentoNome,
            reputacao = ReputacaoDto(positivas = positivas, total = total, taxaComparecimento = 1.0, turnosConsiderados = total, turnosRealizados = total),
        ),
        inicioEm = "2026-11-01T21:00:00Z",
        fimEm = "2026-11-02T03:00:00Z",
        local = "SQN 108",
        regiaoAdministrativa = "Asa Norte",
        distanciaKm = 4.2,
        valorCentavos = 16_000,
        posicoesAbertas = 2,
        inclusos = InclusosDto(
            incluiRefeicao = incluiRefeicao,
            incluiTransporte = incluiTransporte,
            exigeMaterialProprio = exigeMaterial,
        ),
        modo = modo,
    )

    private fun criarViewModel(
        vaga: VagaAbertaDto,
        respostaJson: String = "",
        status: HttpStatusCode = HttpStatusCode.OK,
    ): DetalheVagaViewModel {
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine {
                respond(
                    content = respostaJson,
                    status = status,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        return DetalheVagaViewModel(
            vaga = vaga,
            servicoVagas = ServicoVagas(cliente),
            // `Dispatchers.Main`, como no app: a resposta do Ktor muda a tela na thread principal, não na dele.
            escopo = CoroutineScope(Dispatchers.Main),
        )
    }

    /** Espera o trabalho terminar com a fila da thread principal andando (`join()` a prenderia). */
    private fun esperar(trabalho: Job) {
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.waitForIdle(); trabalho.isCompleted }
        compose.waitForIdle()
    }

    @Test
    fun `exibe detalhes da vaga com modo urgencia e inclusos`() {
        val vaga = criarVaga(modo = "urgencia")
        val viewModel = criarViewModel(vaga)

        compose.setContent {
            FrilaTheme {
                TelaDetalheVaga(viewModel = viewModel)
            }
        }

        compose.onNodeWithText("Garçom").assertIsDisplayed()
        compose.onNodeWithText("Bar do Zé").assertIsDisplayed()
        compose.onNodeWithText("Se aceitar, o turno é seu.").assertIsDisplayed()
        // Sem rótulo: o ícone basta na leitura (o local e a região na mesma linha, a distância logo abaixo).
        compose.onNode(hasText("SQN 108, Asa Norte", substring = true)).assertExists()
        compose.onNode(hasText("4,2 km", substring = true)).assertExists()
        compose.onNode(hasText("de distância", substring = true)).assertExists()
        compose.onNode(hasText("160,00", substring = true)).assertExists()

        // Benefícios e acessibilidade
        compose.onNodeWithText("O que está incluso").assertExists()
        compose.onNodeWithText("Refeição: Sim").assertExists()
        compose.onNodeWithText("Transporte: Não").assertExists()
        compose.onNodeWithText("Material: Não precisa levar").assertExists()

        // Botão de aceitação imediata na urgência (D24)
        compose.onNodeWithText("Aceitar turno").assertExists().assertIsEnabled().assertHasClickAction()
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `exibe modo selecao quando vaga for do tipo selecao`() {
        val vaga = criarVaga(modo = "selecao")
        val viewModel = criarViewModel(vaga)

        compose.setContent {
            FrilaTheme {
                TelaDetalheVaga(viewModel = viewModel)
            }
        }

        compose.onNodeWithText("O estabelecimento escolhe entre os interessados.").assertIsDisplayed()
        compose.onNodeWithText("Candidatar-se").assertExists().assertIsEnabled()
    }

    @Test
    fun `ao candidatar-se em modo urgencia com contato nulo confirma e nao mostra contato`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": null
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(viewModel = viewModel)
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            // Mensagem de sucesso com LiveRegionMode.Polite para TalkBack
            compose.onNodeWithText("Candidatura confirmada!")
                .assertExists()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

            // Sem lugar para contato na tela
            assertEquals(0, compose.onAllNodesWithText("Contato confirmado").fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodesWithText("Telefone", substring = true).fetchSemanticsNodes().size)

            // Botão atualiza texto e fica desabilitado
            compose.onNodeWithText("Candidatura confirmada").assertExists().assertIsNotEnabled()
        }
    }

    @Test
    fun `mesmo que o servidor antigo mande contato na resposta confirmada a tela nao mostra contato`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": {
                    "nome": "Zé da Silva",
                    "telefone": "61988887777"
                  }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(viewModel = viewModel)
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            compose.onNodeWithText("Candidatura confirmada!").assertExists()
            assertEquals(0, compose.onAllNodesWithText("Contato confirmado").fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodesWithText("Nome: Zé da Silva").fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodesWithText("Telefone: 61988887777").fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `ao candidatar-se em modo selecao exibe candidatura enviada`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "pendente",
                  "candidatura_id": "c2",
                  "posicao_id": null,
                  "turno_id": null,
                  "contato": null
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "selecao")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(viewModel = viewModel)
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            compose.onNodeWithText("Candidatura enviada. Aguarde a escolha do contratante.")
                .assertExists()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            compose.onNodeWithText("Candidatura enviada").assertExists().assertIsNotEnabled()
        }
    }

    @Test
    fun `quando api retorna erro de conflito exibe mensagem de erro apropriada`() {
        runBlocking {
            val erroJson = """
                {
                  "code": "posicao_ja_preenchida",
                  "message": "alguém chegou antes"
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = erroJson, status = HttpStatusCode.Conflict)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(viewModel = viewModel)
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            compose.onNodeWithText("Que pena, a vaga acabou de ser preenchida.")
                .assertExists()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
            compose.onNodeWithText("Aceitar turno").assertExists().assertIsEnabled()
        }
    }

    @Test
    fun `apos primeira confirmacao de vaga exibe dialogo contextual de permissao de notificacao quando nao concedida`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        verificarPermissaoNotificacao = { false },
                    )
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            // Diálogo contextual com explicação clara
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertIsDisplayed()
            compose.onNodeWithText("Ativar notificações de turnos").assertIsDisplayed()
            compose.onNodeWithText(
                "Receba avisos imediatos sobre confirmações de presença, lembretes de início de turno " +
                    "e chamados de vagas urgentes para você não perder nenhum compromisso.",
            ).assertIsDisplayed()
            compose.onNodeWithTag("botao-ativar-notificacoes").assertIsDisplayed()
            compose.onNodeWithTag("botao-agora-nao-notificacoes").assertIsDisplayed()
        }
    }

    private fun exercitarLauncherReal(concedida: Boolean) {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)
            var resultado: Boolean? = null
            var pedidos = 0
            val registro = object : androidx.activity.result.ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
                    input: I,
                    options: androidx.core.app.ActivityOptionsCompat?,
                ) {
                    assertTrue(contract is androidx.activity.result.contract.ActivityResultContracts.RequestPermission)
                    assertEquals(android.Manifest.permission.POST_NOTIFICATIONS, input)
                    pedidos++
                    dispatchResult(requestCode, concedida)
                }
            }
            val dono = object : androidx.activity.result.ActivityResultRegistryOwner {
                override val activityResultRegistry = registro
            }
            compose.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.activity.compose.LocalActivityResultRegistryOwner provides dono,
                ) {
                    FrilaTheme {
                        TelaDetalheVaga(
                            viewModel = viewModel,
                            verificarPermissaoNotificacao = { false },
                            aoResultadoPermissao = { resultado = it },
                        )
                    }
                }
            }
            esperar(viewModel.candidatar())
            compose.waitForIdle()
            compose.onNodeWithTag("botao-ativar-notificacoes").performClick()
            compose.waitForIdle()
            assertEquals(1, pedidos)
            assertEquals(concedida, resultado)
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.onNodeWithText("Candidatura confirmada!").assertExists()
        }
    }

    @Test
    fun `ao confirmar no dialogo de permissao aciona o launcher real de permissao do Android com concessao`() {
        exercitarLauncherReal(concedida = true)
    }

    @Test
    fun `ao receber negacao no launcher real de permissao do Android preserva confirmacao sem travar fluxo`() {
        exercitarLauncherReal(concedida = false)
    }

    @Test
    fun `ao dispensar no dialogo contextual fecha dialogo sem acionar launcher de permissao`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)
            var pedidosLauncher = 0
            var resultadoRecebido: Boolean? = null

            val registro = object : androidx.activity.result.ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
                    input: I,
                    options: androidx.core.app.ActivityOptionsCompat?,
                ) {
                    pedidosLauncher++
                }
            }
            val dono = object : androidx.activity.result.ActivityResultRegistryOwner {
                override val activityResultRegistry = registro
            }

            compose.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.activity.compose.LocalActivityResultRegistryOwner provides dono,
                ) {
                    FrilaTheme {
                        TelaDetalheVaga(
                            viewModel = viewModel,
                            verificarPermissaoNotificacao = { false },
                            aoResultadoPermissao = { resultadoRecebido = it },
                        )
                    }
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            compose.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            compose.waitForIdle()

            assertEquals(0, pedidosLauncher)
            assertEquals(false, resultadoRecebido)
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.onNodeWithText("Candidatura confirmada!").assertExists()
        }
    }

    @Test
    fun `nao repete dialogo contextual de permissao depois de dispensa em outra vaga na mesma sessao`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vm1 = criarViewModel(criarVaga(), respostaJson = respostaJson)
            val vm2 = criarViewModel(
                criarVaga().copy(id = "22222222-2222-2222-2222-222222222222"),
                respostaJson = respostaJson,
            )
            val tela = androidx.compose.runtime.mutableIntStateOf(0)
            compose.setContent {
                androidx.compose.runtime.key(tela.intValue) {
                    FrilaTheme {
                        TelaDetalheVaga(
                            viewModel = if (tela.intValue == 0) vm1 else vm2,
                            verificarPermissaoNotificacao = { false },
                        )
                    }
                }
            }
            esperar(vm1.candidatar())
            compose.waitForIdle()
            compose.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.runOnIdle { tela.intValue = 1 }
            esperar(vm2.candidatar())
            compose.waitForIdle()
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
        }
    }

    @Test
    @Config(sdk = [28])
    fun `api 28 nao pede permissao runtime de notificacao`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vm = criarViewModel(criarVaga(), respostaJson = respostaJson)
            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(viewModel = vm)
                }
            }
            esperar(vm.candidatar())
            compose.waitForIdle()
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.onNodeWithText("Candidatura confirmada!").assertExists()
        }
    }

    @Test
    fun `quando permissao ja estiver concedida nao exibe dialogo de permissao ao confirmar`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        verificarPermissaoNotificacao = { true },
                    )
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.onNodeWithText("Candidatura confirmada!").assertExists()
        }
    }

    @Test
    fun `quando candidatura falha por posicao_ja_preenchida aciona callback aoNavegarParaVagaPreenchida`() {
        runBlocking {
            val respostaJson = """{"code":"posicao_ja_preenchida","message":"preenchida"}"""
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson, status = HttpStatusCode.Conflict)
            var vagaPreenchidaNavegada: VagaAbertaDto? = null

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        aoNavegarParaVagaPreenchida = { vagaPreenchidaNavegada = it },
                    )
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            org.junit.Assert.assertEquals(vaga.id, vagaPreenchidaNavegada?.id)
        }
    }

    @Test
    fun `quando candidatura falha por vaga_encerrada aciona callback aoNavegarParaVagaEncerrada`() {
        runBlocking {
            val respostaJson = """{"code":"vaga_encerrada","message":"encerrada"}"""
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson, status = HttpStatusCode.Conflict)
            var vagaEncerradaNavegada: VagaAbertaDto? = null

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        aoNavegarParaVagaEncerrada = { vagaEncerradaNavegada = it },
                    )
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            org.junit.Assert.assertEquals(vaga.id, vagaEncerradaNavegada?.id)
        }
    }

    @Test
    fun `quando candidatura falha por conta_suspensa aciona callback aoNavegarParaContaSuspensa`() {
        runBlocking {
            val respostaJson = """{"code":"conta_suspensa","message":"suspensa"}"""
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson, status = HttpStatusCode.Forbidden)
            var contaSuspensaNavegada = false

            compose.setContent {
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        aoNavegarParaContaSuspensa = { contaSuspensaNavegada = true },
                    )
                }
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            org.junit.Assert.assertTrue("Deveria acionar navegação para conta suspensa", contaSuspensaNavegada)
        }
    }

    @Test
    fun `confirmada aciona navegacao e dialogo apenas uma vez mesmo apos recomposicao`() {
        runBlocking {
            val respostaJson = """
                {
                  "estado": "confirmada",
                  "candidatura_id": "c1",
                  "posicao_id": "p1",
                  "turno_id": "t1",
                  "contato": { "nome": "Zé da Silva", "telefone": "61988887777" }
                }
            """.trimIndent()
            val vaga = criarVaga(modo = "urgencia")
            val viewModel = criarViewModel(vaga, respostaJson = respostaJson)
            var navegacoesConfirmadas = 0
            val gatilhoRecomposicao = androidx.compose.runtime.mutableIntStateOf(0)

            compose.setContent {
                val passo = gatilhoRecomposicao.intValue
                FrilaTheme {
                    TelaDetalheVaga(
                        viewModel = viewModel,
                        verificarPermissaoNotificacao = { false },
                        aoNavegarParaConfirmada = { _ -> navegacoesConfirmadas++ },
                    )
                }
                if (passo < 0) Unit
            }

            esperar(viewModel.candidatar())
            compose.waitForIdle()

            assertEquals(1, navegacoesConfirmadas)
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertIsDisplayed()
            compose.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            compose.waitForIdle()

            // Força recomposição e reinicialização do efeito simulando reentrada da tela
            compose.runOnIdle { gatilhoRecomposicao.intValue = 1 }
            compose.waitForIdle()

            assertEquals(1, navegacoesConfirmadas)
            compose.onNodeWithTag("dialogo-permissao-notificacao").assertDoesNotExist()
            compose.onNodeWithText("Candidatura confirmada").assertExists().assertIsNotEnabled()
        }
    }

    // ---- zjiTWbAP: "Ver no mapa" no detalhe da vaga, com a casa e o endereço, como o iOS ----

    @Test
    fun `Ver no mapa abre a casa e o endereco da vaga no app de mapas`() {
        val viewModel = criarViewModel(criarVaga(estabelecimentoNome = "Bar do Zé"))
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModel) } }

        compose.onNodeWithTag(TextosVerNoMapa.TAG).performScrollTo().performClick()
        compose.waitForIdle()

        val aberto = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, aberto.action)
        assertEquals("geo:0,0?q=Bar%20do%20Z%C3%A9%2C%20SQN%20108", aberto.dataString)
    }

    @Test
    fun `endereco removido por exclusao de conta aparece em palavras e sem o mapa`() {
        val viewModel = criarViewModel(criarVaga().copy(local = "[removido por exclusão de conta]"))
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModel) } }

        compose.onNodeWithText("Endereço removido, por exclusão de conta · Asa Norte", substring = true).assertExists()
        compose.onNodeWithTag(TextosVerNoMapa.TAG).assertDoesNotExist()
    }

    // ── A reputação da casa (DLjTVc2e, item 149) ──────────────────────────────────────────────────────────────────────

    private fun textoDaReputacaoNaTela(positivas: Int, total: Int): String {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga(positivas = positivas, total = total))) } }
        return compose.onNodeWithTag("detalhe-reputacao").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
    }

    @Test
    fun `a reputacao da casa diz quantas avaliacoes indicam que trabalhariam la de novo`() {
        assertEquals("3 de 5 avaliações indicam que trabalhariam lá de novo", textoDaReputacaoNaTela(positivas = 3, total = 5))
    }

    @Test
    fun `uma casa sem avaliacoes diz Ainda sem avaliacoes`() {
        assertEquals("Ainda sem avaliações.", textoDaReputacaoNaTela(positivas = 0, total = 0))
    }

    @Test
    fun `uma casa com avaliacoes e nenhuma positiva ainda mostra a contagem`() {
        assertEquals("0 de 4 avaliações indicam que trabalhariam lá de novo", textoDaReputacaoNaTela(positivas = 0, total = 4))
    }

    // ── A leitura de detalhe_vaga ao abrir pelo feed (DLjTVc2e) ───────────────────────────────────────────────────────

    @Volatile private var leituraRespondida = false

    private fun viewModelQueLeODetalhe(resposta: String, status: HttpStatusCode = HttpStatusCode.OK): DetalheVagaViewModel {
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { leituraRespondida = true; respond(resposta, status, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        return DetalheVagaViewModel(vaga = criarVaga(), servicoVagas = ServicoVagas(cliente), escopo = CoroutineScope(Dispatchers.Main + leitura))
    }

    /** O trabalho do view model, em `Dispatchers.Main` como no app: a resposta do Ktor muda a tela na thread principal, não na dele. */
    private val leitura = SupervisorJob()

    /** Espera a leitura terminar, com ou sem erro, em vez de esperar um texto ou um tempo fixo. */
    private fun esperarALeitura() {
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.waitForIdle(); leitura.children.none() }
        assertTrue("a leitura do detalhe não chegou ao servidor", leituraRespondida)
        compose.waitForIdle()
    }

    @Test
    fun `aberta pelo feed, o bloco do detalhe aparece depois da leitura, sem trocar o que ja estava na tela`() {
        val json = ClienteSupabase.jsonFrila.encodeToString(br.com.frila.core.rede.VagaDto.serializer(), vagaDoServidor())
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe(json)) } }

        // Na hora: o que o feed trouxe.
        compose.onNodeWithText("Bar do Zé").assertIsDisplayed()
        // Depois da leitura: o que a lista não traz.
        esperarALeitura()
        compose.onNode(hasText("Quem recebe: Procure a gerente no balcão")).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Observações: Chegar 15 minutos antes")).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Traje: Camisa preta")).assertExists()
        compose.onNodeWithText("Bar do Zé").assertExists()
    }

    @Test
    fun `aberta pelo feed, se a leitura do detalhe falha a tela segue com o que veio do feed e sem erro`() {
        compose.setContent {
            // Falha de rede/servidor (um 404 agora diz que a vaga não está mais disponível: item 160).
            FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe("""{"code":"erro_interno","message":"x"}""", HttpStatusCode.InternalServerError)) }
        }
        esperarALeitura()

        compose.onNodeWithText("Bar do Zé").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Quem recebe", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Não foi possível", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("Aceitar turno").assertExists()
    }

    // ── O rateio dos 10% (DLjTVc2e, item 150) ─────────────────────────────────────────────────────────────────────────

    private fun montarComDetalhe(participaRateio: Boolean?) {
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(),
            servicoVagas = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("") })),
            detalhe = vagaDoServidor(participaRateio = participaRateio),
            escopo = CoroutineScope(Dispatchers.Main),
        )
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = vm) } }
    }

    @Test
    fun `a casa que participa do rateio mostra Rateio dos 10 por cento Sim`() {
        montarComDetalhe(participaRateio = true)
        compose.onNodeWithText("Rateio dos 10%: Sim").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a casa que nao participa mostra Nao`() {
        montarComDetalhe(participaRateio = false)
        compose.onNodeWithText("Rateio dos 10%: Não").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `quando a casa nao disse o rateio, a linha nao aparece`() {
        montarComDetalhe(participaRateio = null)
        compose.onNode(hasText("Quem recebe", substring = true)).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Rateio dos 10%", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `aberta pela lista, sem o detalhe do servidor, a tela nao inventa o rateio`() {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga())) } }
        assertEquals(0, compose.onAllNodesWithText("Rateio dos 10%", substring = true).fetchSemanticsNodes().size)
    }

    // ---- 3k9E6ojp: tocar no nome da casa abre o perfil público, uma vez só ----

    @Test
    fun `tocar no nome da casa abre o perfil dela uma vez, mesmo com dois toques`() {
        val abertos = mutableListOf<String>()
        val viewModel = criarViewModel(criarVaga())
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModel, aoAbrirPerfilDaCasa = { abertos += it }) } }

        compose.onNodeWithTag(TAG_ABRIR_PERFIL_DA_CASA)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(hasText("Bar do Zé"))
            .performClick()
        compose.onNodeWithTag(TAG_ABRIR_PERFIL_DA_CASA).performClick()
        compose.waitForIdle()

        assertEquals(listOf("e1"), abertos)
    }

    @Test
    fun `sem o caminho do perfil o nome da casa e so titulo, sem toque`() {
        val viewModel = criarViewModel(criarVaga())
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModel) } }

        compose.onNodeWithTag(TAG_ABRIR_PERFIL_DA_CASA)
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(hasText("Bar do Zé"))
    }

    // ── A vaga aberta pelo feed que já não está disponível (DLjTVc2e, item 160) ──────────────────────────────────────

    @Test
    fun `404 do detalhe mostra Esta vaga nao esta mais disponivel e esconde o botao Candidatar-se`() {
        compose.setContent {
            FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe("""{"code":"nao_encontrado","message":"x"}""", HttpStatusCode.NotFound)) }
        }
        esperarALeitura()

        compose.onNodeWithText("Esta vaga não está mais disponível.").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `200 com a vaga encerrada mostra o aviso e esconde o botao`() {
        val json = ClienteSupabase.jsonFrila.encodeToString(br.com.frila.core.rede.VagaDto.serializer(), vagaDoServidor(estado = "encerrada"))
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe(json)) } }
        esperarALeitura()

        compose.onNodeWithText("Esta vaga não está mais disponível.").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `falha de rede do detalhe nao mostra o aviso e o botao segue`() {
        compose.setContent {
            FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe("""{"code":"erro_interno","message":"x"}""", HttpStatusCode.InternalServerError)) }
        }
        esperarALeitura()

        assertEquals(0, compose.onAllNodesWithText("Esta vaga não está mais disponível.").fetchSemanticsNodes().size)
        compose.onNodeWithText("Aceitar turno").assertExists()
    }

    @Test
    fun `vaga disponivel (publicada com posicao aberta) nao mostra o aviso e o botao segue`() {
        val json = ClienteSupabase.jsonFrila.encodeToString(br.com.frila.core.rede.VagaDto.serializer(), vagaDoServidor())
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModelQueLeODetalhe(json)) } }
        esperarALeitura()

        assertTrue(compose.onAllNodesWithText("Quem recebe", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, compose.onAllNodesWithText("Esta vaga não está mais disponível.").fetchSemanticsNodes().size)
        compose.onNodeWithText("Aceitar turno").assertExists()
    }

    // ── O selo Aguardando resposta (DLjTVc2e, item 151) ───────────────────────────────────────────────────────────────

    private val respostaPendente = """{"estado": "pendente", "candidatura_id": "c1", "posicao_id": null, "turno_id": null, "contato": null}"""
    private val respostaConfirmada = """{"estado": "confirmada", "candidatura_id": "c1", "posicao_id": "p1", "turno_id": "t1", "contato": null}"""

    private fun candidatarEm(modo: String, resposta: String): DetalheVagaViewModel {
        val viewModel = criarViewModel(criarVaga(modo = modo), respostaJson = resposta)
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = viewModel) } }
        return viewModel
    }

    @Test
    fun `por selecao, antes de candidatar mostra Por selecao e a frase da casa`() {
        candidatarEm("selecao", respostaPendente)
        compose.onNodeWithText("Por seleção").assertIsDisplayed()
        compose.onNodeWithText("O estabelecimento escolhe entre os interessados.").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aguardando resposta").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Você se candidatou.").fetchSemanticsNodes().size)
    }

    @Test
    fun `por selecao, depois de candidatar com candidatura pendente o selo diz Aguardando resposta e a frase Voce se candidatou`() {
        val viewModel = candidatarEm("selecao", respostaPendente)
        esperar(viewModel.candidatar())
        compose.waitForIdle()

        compose.onNodeWithText("Aguardando resposta").assertIsDisplayed()
        compose.onNodeWithText("Você se candidatou.").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Por seleção").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("O estabelecimento escolhe entre os interessados.").fetchSemanticsNodes().size)
    }

    @Test
    fun `em urgencia o selo nunca vira Aguardando resposta`() {
        val viewModel = candidatarEm("urgencia", respostaConfirmada)
        esperar(viewModel.candidatar())
        compose.waitForIdle()

        compose.onNodeWithText("Urgência").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aguardando resposta").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Você se candidatou.").fetchSemanticsNodes().size)
    }

    @Test
    fun `em urgencia, mesmo com uma resposta pendente, o selo segue Urgencia (o Aguardando resposta e so do modo selecao)`() {
        val viewModel = candidatarEm("urgencia", respostaPendente)
        esperar(viewModel.candidatar())
        compose.waitForIdle()

        compose.onNodeWithText("Urgência").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aguardando resposta").fetchSemanticsNodes().size)
        compose.onNodeWithText("Se aceitar, o turno é seu.").assertIsDisplayed()
    }

    @Test
    fun `por selecao, uma candidatura recusada pelo servidor nao vira Aguardando resposta`() {
        val viewModel = candidatarEm("selecao", """{"code":"vaga_encerrada","message":"x"}""")
        esperar(viewModel.candidatar())
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("Aguardando resposta").fetchSemanticsNodes().size)
        compose.onNodeWithText("Por seleção").assertIsDisplayed()
    }

    // ── O que está incluso (DLjTVc2e, item 153) ───────────────────────────────────────────────────────────────────────

    @Test
    fun `o grupo O que esta incluso mostra refeicao, transporte e material como o iOS`() {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga(incluiRefeicao = true, incluiTransporte = false, exigeMaterial = true))) } }

        compose.onNodeWithText("O que está incluso").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Refeição: Sim").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Transporte: Não").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Material: Precisa levar").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `sem o detalhe do servidor o grupo nao inventa quem recebe nem o rateio`() {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga())) } }
        assertEquals(0, compose.onAllNodesWithText("Quem recebe", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Rateio dos 10%", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `os textos antigos Inclui e Material proprio exigido nao aparecem mais`() {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga())) } }
        assertEquals(0, compose.onAllNodesWithText("Inclui").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Material próprio exigido", substring = true).fetchSemanticsNodes().size)
    }

    // ── "por pessoa" e "valor integral" (DLjTVc2e, item 154) ──────────────────────────────────────────────────────────

    private fun conferirOValor(modo: String) {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga(modo = modo))) } }
        compose.onNodeWithTag("valor-por-pessoa").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("por pessoa").assertIsDisplayed()
        compose.onNodeWithText("O valor é integral: o Frila não desconta taxa do turno.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `em urgencia o valor vem com por pessoa e o aviso de valor integral`() = conferirOValor("urgencia")

    @Test
    fun `por selecao o valor vem com por pessoa e o aviso de valor integral`() = conferirOValor("selecao")

    // ── O texto do modo (DLjTVc2e, item 152) ──────────────────────────────────────────────────────────────────────────

    private fun notaDoModo(modo: String): String {
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga(modo = modo))) } }
        return compose.onNodeWithTag("nota-do-modo").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
    }

    @Test
    fun `em urgencia a frase e a nota sao as do iOS`() {
        assertEquals(
            "Se houver uma posição disponível e sua candidatura for válida, o turno é confirmado na hora, sem aprovação do contratante.",
            notaDoModo("urgencia"),
        )
        compose.onNodeWithText("Se aceitar, o turno é seu.").assertIsDisplayed()
    }

    @Test
    fun `por selecao a frase e a nota sao as do iOS`() {
        assertEquals("O estabelecimento escolhe entre os candidatos. Enviar a candidatura não confirma o turno.", notaDoModo("selecao"))
        compose.onNodeWithText("O estabelecimento escolhe entre os interessados.").assertIsDisplayed()
    }

    @Test
    fun `os textos antigos do modo nao aparecem mais`() {
        notaDoModo("selecao")
        assertEquals(0, compose.onAllNodesWithText("Modo seleção", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Modo urgência", substring = true).fetchSemanticsNodes().size)
    }

    // ── O endereço que só vem depois da confirmação (0.2.131) ─────────────────────────────────────────────────────────

    @Test
    fun `sem o endereco liberado nao ha mapa, e a distancia diz que vai ate o centro da regiao`() {
        val vaga = criarVaga().copy(local = "Endereço após a confirmação", distanciaKm = 5.0, enderecoLiberado = false)
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(vaga)) } }

        compose.onNode(hasText("Endereço após a confirmação · Asa Norte\naté 5 km do centro da região")).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Ver no mapa").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("de distância", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `com o endereco liberado, ou o campo ausente, o mapa e a distancia seguem como antes`() {
        val liberado = androidx.compose.runtime.mutableStateOf<Boolean?>(true)
        compose.setContent {
            androidx.compose.runtime.key(liberado.value) {
                FrilaTheme { TelaDetalheVaga(viewModel = criarViewModel(criarVaga().copy(enderecoLiberado = liberado.value))) }
            }
        }
        for (valor in listOf(true, null)) {
            compose.runOnIdle { liberado.value = valor }
            compose.waitForIdle()

            compose.onNodeWithText("Ver no mapa").assertExists()
            compose.onNode(hasText("SQN 108, Asa Norte\n4,2 km de distância")).assertExists()
        }
    }

    /** A lista [daLista] foi lida antes, e o detalhe [doServidor] depois: a tela só pode falar do endereço pela leitura mais nova. */
    private fun montarListaEDetalhe(daLista: VagaAbertaDto, doServidor: VagaDto) {
        val vm = DetalheVagaViewModel(
            vaga = daLista,
            servicoVagas = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("") })),
            detalhe = doServidor,
            escopo = CoroutineScope(Dispatchers.Main),
        )
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = vm) } }
    }

    private val fraseDoServidor = "Endereço após a confirmação"

    @Test
    fun `lista de antes da confirmacao e detalhe liberado mostram o endereco, a distancia e o mapa do detalhe`() {
        montarListaEDetalhe(
            daLista = criarVaga(estabelecimentoNome = "Bar do Zé").copy(local = fraseDoServidor, distanciaKm = 5.0, enderecoLiberado = false),
            doServidor = vagaDoServidor().copy(local = "SQN 210 Bloco C", regiaoAdministrativa = "Asa Norte", distanciaKm = 2.3, enderecoLiberado = true),
        )

        compose.onNode(hasText("SQN 210 Bloco C, Asa Norte\n2,3 km de distância")).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText(fraseDoServidor, substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithTag(TextosVerNoMapa.TAG).performScrollTo().performClick()
        compose.waitForIdle()
        val aberto = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals("geo:0,0?q=Bar%20do%20Z%C3%A9%2C%20SQN%20210%20Bloco%20C", aberto.dataString)
    }

    @Test
    fun `lista com o endereco e detalhe que ja nao o libera mostram a frase do servidor, sem mapa`() {
        montarListaEDetalhe(
            daLista = criarVaga(),
            doServidor = vagaDoServidor().copy(local = fraseDoServidor, regiaoAdministrativa = "Asa Norte", distanciaKm = 5.0, enderecoLiberado = false),
        )

        compose.onNode(hasText("$fraseDoServidor · Asa Norte\naté 5 km do centro da região")).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("SQN 108", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Ver no mapa").fetchSemanticsNodes().size)
    }

    @Test
    fun `o conflito de horario recebe a vaga com o endereco do detalhe, e nao com o da lista`() {
        val recusa = """{"code":"inelegivel","message":"inelegivel","details":"turno_sobreposto"}"""
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = ServicoVagas(
                ClienteSupabase(
                    "https://frila.supabase.co",
                    "chave-teste",
                    engine = MockEngine { respond(recusa, HttpStatusCode.UnprocessableEntity, headersOf(HttpHeaders.ContentType, "application/json")) },
                ),
            ),
            detalhe = vagaDoServidor().copy(local = fraseDoServidor, regiaoAdministrativa = "Asa Sul", enderecoLiberado = false),
            escopo = CoroutineScope(Dispatchers.Main),
        )
        var recebida: VagaAbertaDto? = null
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = vm, aoNavegarParaConflito = { recebida = it }) } }

        esperar(vm.candidatar())

        assertEquals(Triple(fraseDoServidor, "Asa Sul", false), recebida?.let { Triple(it.local, it.regiaoAdministrativa, it.enderecoLiberado) })
    }

    @Test
    fun `quem ja tem turno confirmado ve Voce esta confirmado e Ver meu turno sem botao de candidatar nem recado do modo`() {
        var chamadasTurno = 0
        var turnoAberto: String? = null
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = ServicoVagas(
                ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("{}", HttpStatusCode.OK) }),
            ),
            detalhe = vagaDoServidor(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = {
                chamadasTurno++
                "turno-77"
            },
        )
        compose.setContent {
            FrilaTheme {
                TelaDetalheVaga(
                    viewModel = vm,
                    aoVerMeuTurno = { turnoAberto = it },
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaFaixaDoModo.CONFIRMADO).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("selo-ja-confirmado").assertIsDisplayed()
        compose.onNodeWithText(TextosDaFaixaDoModo.CONFIRMADO).assertIsDisplayed()
        compose.onAllNodesWithText(TextosDaFaixaDoModo.SE_ACEITAR).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        assertEquals(0, compose.onAllNodesWithText(TextosDaFaixaDoModo.NOTA_URGENCIA).fetchSemanticsNodes().size)

        compose.onNodeWithText(TextosDaFaixaDoModo.VER_MEU_TURNO).assertIsDisplayed().performClick()
        assertEquals("turno-77", turnoAberto)
        assertEquals(1, chamadasTurno)
    }

    @Test
    fun `rotacao da tela mantem Voce esta confirmado e Ver meu turno sem reler meus_turnos`() {
        var chamadasTurno = 0
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "selecao"),
            servicoVagas = ServicoVagas(
                ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("{}", HttpStatusCode.OK) }),
            ),
            detalhe = vagaDoServidor(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = {
                chamadasTurno++
                "turno-rot"
            },
        )
        val restauracao = StateRestorationTester(compose)
        restauracao.setContent {
            FrilaTheme {
                TelaDetalheVaga(viewModel = vm)
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaFaixaDoModo.CONFIRMADO).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, chamadasTurno)

        restauracao.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithText(TextosDaFaixaDoModo.CONFIRMADO).assertIsDisplayed()
        compose.onNodeWithText(TextosDaFaixaDoModo.VER_MEU_TURNO).assertIsDisplayed()
        assertEquals("recomposicao e rotacao não repetem meus_turnos em estado terminal", 1, chamadasTurno)
    }

    private fun servicoFechado(portaoDetalhe: kotlinx.coroutines.CompletableDeferred<Unit>? = null) = ServicoVagas(
        ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine {
                portaoDetalhe?.await()
                val json = ClienteSupabase.jsonFrila.encodeToString(
                    VagaDto.serializer(),
                    vagaDoServidor().copy(estado = "preenchida", posicoesAbertas = 0),
                )
                respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ),
    )

    @Test
    fun `vaga fechada com turno CONFERINDO e depois NAO_SEI oculta aceitar e oferece Ver meus turnos`() {
        val portaoTurno = kotlinx.coroutines.CompletableDeferred<String?>()
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = servicoFechado(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { portaoTurno.await() },
        )
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = vm) } }
        compose.waitUntil(5_000) { vm.estado.value.detalheIndisponivel }
        compose.waitForIdle()

        // CONFERINDO com vaga fechada: sem botão de aceitar e ainda sem aviso de indisponível.
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText(TextosDaVagaIndisponivel.MENSAGEM).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText(TextosDaFaixaDoModo.SE_ACEITAR).fetchSemanticsNodes().size)

        // Resolve CONFERINDO -> NAO_SEI: texto neutro e botão Ver meus turnos.
        portaoTurno.completeExceptionally(java.io.IOException("sem rede"))
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(TextosDaVagaIndisponivel.FECHADA_TURNO_NAO_SEI).assertIsDisplayed()
        compose.onNodeWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText(TextosDaVagaIndisponivel.MENSAGEM).fetchSemanticsNodes().size)
    }

    @Test
    fun `vaga fechada depois de NAO_SEI mostra texto neutro e abre Meus turnos`() {
        var turnoDestino: String? = "nao-tocado"
        val portaoDet = kotlinx.coroutines.CompletableDeferred<Unit>()
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "selecao"),
            servicoVagas = servicoFechado(portaoDet),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { throw java.io.IOException("sem rede") },
        )
        compose.setContent { FrilaTheme { TelaDetalheVaga(viewModel = vm, aoVerMeuTurno = { turnoDestino = it }) } }
        compose.waitUntil(5_000) { vm.estado.value.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI }
        portaoDet.complete(Unit)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(TextosDaVagaIndisponivel.FECHADA_TURNO_NAO_SEI).assertIsDisplayed()
        compose.onNodeWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).performClick()
        assertEquals(null, turnoDestino)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `vaga fechada com SIM mostra confirmado e com NAO mostra indisponivel sem aceitar`() {
        val vmSim = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = servicoFechado(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { "turno-55" },
        )
        val vmNao = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = servicoFechado(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { null },
        )
        val mostrarNao = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            FrilaTheme {
                if (!mostrarNao.value) TelaDetalheVaga(viewModel = vmSim) else TelaDetalheVaga(viewModel = vmNao)
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaFaixaDoModo.CONFIRMADO).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(TextosDaFaixaDoModo.VER_MEU_TURNO).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)

        compose.runOnIdle { mostrarNao.value = true }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaVagaIndisponivel.MENSAGEM).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `409 com releitura de turno em NAO_SEI mostra texto neutro e Ver meus turnos sem anunciar erro`() {
        var fase = 0
        var navegouParaVagaPreenchida = 0
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "urgencia"),
            servicoVagas = ServicoVagas(
                ClienteSupabase(
                    "https://frila.supabase.co",
                    "chave-teste",
                    engine = MockEngine { req ->
                        if (req.url.encodedPath.endsWith("/candidatar")) {
                            respond("""{"code":"posicao_ja_preenchida","message":"x"}""", HttpStatusCode.Conflict, headersOf(HttpHeaders.ContentType, "application/json"))
                        } else {
                            respond(
                                ClienteSupabase.jsonFrila.encodeToString(VagaDto.serializer(), vagaDoServidor()),
                                HttpStatusCode.OK,
                                headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    },
                ),
            ),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = {
                fase++
                if (fase == 1) null else throw java.io.IOException("sem rede")
            },
        )
        compose.setContent {
            FrilaTheme {
                TelaDetalheVaga(
                    viewModel = vm,
                    aoNavegarParaVagaPreenchida = { navegouParaVagaPreenchida++ },
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty() }

        esperar(vm.candidatar())
        compose.waitUntil(5_000) { compose.onAllNodesWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(TextosDaVagaIndisponivel.FECHADA_TURNO_NAO_SEI).assertIsDisplayed()
        compose.onNodeWithText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS).assertIsDisplayed()
        assertEquals(0, navegouParaVagaPreenchida)
        assertEquals(0, compose.onAllNodesWithText("Que pena", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Candidatar-se").fetchSemanticsNodes().size)
    }

    @Test
    fun `reabrir vaga de selecao com candidatura pendente mostra Aguardando resposta e botao Candidatura enviada desabilitado (x74fh4Pv)`() {
        val vm = DetalheVagaViewModel(
            vaga = criarVaga(modo = "selecao"),
            servicoVagas = ServicoVagas(
                ClienteSupabase(
                    "https://frila.supabase.co",
                    "chave-teste",
                    engine = MockEngine { respond("{}", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json")) },
                ),
            ),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { null },
            buscarCandidaturaPendente = { "cand-pendente-ui" },
        )

        compose.setContent {
            FrilaTheme {
                TelaDetalheVaga(viewModel = vm)
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(TextosDaFaixaDoModo.AGUARDANDO_RESPOSTA).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithText(TextosDaFaixaDoModo.AGUARDANDO_RESPOSTA).assertIsDisplayed()
        compose.onNodeWithText(TextosDaFaixaDoModo.VOCE_SE_CANDIDATOU).assertIsDisplayed()
        compose.onNodeWithText("Candidatura enviada").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("retirar-candidatura-detalhe").assertIsDisplayed()
    }
}
