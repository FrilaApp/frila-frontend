package br.com.frila.feature.perfil

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaPerfilTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun exportarDadosDisponivelParaProfissional() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            rule.setContent { FrilaTheme { TelaPerfil(vm, aoAbrirExclusaoDeConta = {}) } }
            rule.onNodeWithTag("perfil-exportar-dados").performScrollTo().assertIsDisplayed().assertIsEnabled()
        }
    }

    @Test
    fun exportarDadosDisponivelParaContratante() {
        runBlocking {
            val vm = criarViewModel(respostaContaJson = contaJson("contratante"))
            vm.carregar().join()
            rule.setContent { FrilaTheme { TelaPerfil(vm, aoAbrirExclusaoDeConta = {}) } }
            rule.onNodeWithTag("perfil-exportar-dados").performScrollTo().assertIsDisplayed().assertIsEnabled()
        }
    }

    private val perfilJson = """
        {
          "id": "11111111-1111-1111-1111-111111111111",
          "usuario_id": "22222222-2222-2222-2222-222222222222",
          "funcoes": [{"id": "f1", "nome": "Garçom", "categoria": "Salão"}],
          "ponto_base": {"latitude": -15.7942, "longitude": -47.8822},
          "disponibilidades": [],
          "reputacao": {
            "positivas": 7, "total": 7, "taxa_comparecimento": 0.95,
            "turnos_considerados": 8, "turnos_realizados": 8
          }
        }
    """.trimIndent()

    private fun criarViewModel(
        respostaJson: String = perfilJson,
        statusHttp: HttpStatusCode = HttpStatusCode.OK,
        armazenamento: ArmazenamentoDeSessao = mockk(relaxed = true),
        respostaTurnosJson: String = "[]",
        comprimirFoto: (android.content.Context, android.net.Uri) -> java.io.File = { _, _ ->
            throw IllegalStateException("comprimirFoto não configurado neste teste")
        },
        obterAvatarSalvo: (android.content.Context) -> java.io.File? = { null },
        removerAvatarSalvo: (android.content.Context) -> Boolean = { true },
        preferenciasNotificacao: br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacao =
            br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacaoEmMemoria(),
        /** Corpo de `minha_conta`; nulo deixa o perfil sem o serviço da conta (o profissional de sempre). */
        respostaContaJson: String? = null,
        revogarDispositivos: (suspend () -> Int)? = null,
    ): PerfilViewModel {
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine {
                respond(
                    content = respostaJson,
                    status = statusHttp,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val clienteTurnos = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine {
                respond(
                    content = respostaTurnosJson,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        return PerfilViewModel(
            servicoPerfil = ServicoPerfil(cliente),
            servicoTurnos = ServicoTurnos(clienteTurnos),
            armazenamentoDeSessao = armazenamento,
            escopo = CoroutineScope(Dispatchers.Default),
            comprimirFoto = comprimirFoto,
            obterAvatarSalvo = obterAvatarSalvo,
            removerAvatarSalvo = removerAvatarSalvo,
            preferenciasNotificacao = preferenciasNotificacao,
            revogarDispositivos = revogarDispositivos,
            servicoConta = respostaContaJson?.let { corpo ->
                ServicoConta(
                    ClienteSupabase(
                        baseUrl = "https://frila.supabase.co",
                        apiKey = "chave-teste",
                        engine = MockEngine {
                            respond(
                                content = corpo,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        },
                    ),
                )
            },
        )
    }

    /** `minha_conta` com dado sintético (mesmo formato de ServicoContaTest). */
    private fun contaJson(perfil: String) =
        """{"id":"u1","perfil":"$perfil","nome":"Casa Teste","telefone":"61999990000","email":"c@exemplo.com","nascimento":"1990-01-01","estado":"ativa"}"""

    private fun turnoJson(id: String, estado: String, valorAcordadoCentavos: Long) = """
        {
          "id": "$id",
          "posicao_id": "posicao-$id",
          "vaga": {
            "id": "vaga-$id",
            "funcao": "garçom",
            "local": "SQN 108",
            "regiao_administrativa": "Asa Norte",
            "inicio_em": "2026-11-01T21:00:00Z",
            "fim_em": "2026-11-02T03:00:00Z",
            "valor_centavos": $valorAcordadoCentavos
          },
          "contraparte": {
            "id": "e1",
            "tipo": "estabelecimento",
            "nome": "Bar do Zé",
            "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}
          },
          "contato_visivel_ate": "2026-11-09T03:00:00Z",
          "a_caminho_em": null,
          "checkin_em": null,
          "checkin_tipo": null,
          "checkin_distancia_m": null,
          "checkin_confirmado_em": null,
          "checkout_em": null,
          "checkout_distancia_m": null,
          "verificacao": "pendente",
          "valor_acordado_centavos": $valorAcordadoCentavos,
          "pode_avaliar": false,
          "estado": "$estado",
          "avaliacao": null,
          "cancelamento": null
        }
    """.trimIndent()

    @Test
    fun titulosPossuemSemanticaDeCabecalho() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Meu Perfil").assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

            rule.onNodeWithText("Reputação").assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

            rule.onNodeWithText("Funções cadastradas").performScrollTo().assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        }
    }

    /**
     * T48: marcar uma especialidade ou salvar a biografia na Conta não gravava nada. As especialidades ficam em Editar serviços, e o
     * texto da pessoa é o "Sobre mim", em Apresentação e regiões.
     */
    @Test
    fun aContaNaoOfereceEspecialidadesNemBiografiaQueNaoSaoGravadas() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }

            rule.onNodeWithText("Funções cadastradas").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Especialidades").assertDoesNotExist()
            rule.onNodeWithText("Biografia profissional").assertDoesNotExist()
        }
    }

    @Test
    fun erroDeCarregamentoExibeMensagemComLiveRegionAssertive() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao existe"}""",
                statusHttp = HttpStatusCode.NotFound,
            )
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive),
                useUnmergedTree = true,
            ).assertIsDisplayed()

            rule.onNodeWithText("Tentar novamente")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
        }
    }

    /**
     * Conta de casa não tem perfil profissional (404): a tela cai em erro e ficava sem "Sair da conta" e sem
     * "Excluir conta" (visto no emulador em 16/11). Os dois têm de aparecer e seguir o mesmo caminho do perfil carregado.
     */
    @Test
    fun erroMostraSairEExcluirContaEChamaOsMesmosCaminhos() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)
            var saiu = false
            var abriuExclusao = false

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = { saiu = true },
                        aoAbrirExclusaoDeConta = { abriuExclusao = true },
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = true,
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Encerra a conta de forma permanente e não dá para desfazer. Antes de confirmar, você vê o que acontece com seus dados e turnos.").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
            rule.onNodeWithText("Excluir conta").performScrollTo().performClick()
            rule.waitForIdle()

            assertTrue(saiu)
            assertTrue(abriuExclusao)
        }
    }

    /**
     * C0-4b (revisão do #817): a conta de casa abre o Perfil sem "Não encontramos seu perfil." e sem o "Tentar
     * novamente" que sempre falhava. O perfil profissional responde o 404 real; a casa sai de `minha_conta`.
     */
    @Test
    fun contaDeCasaAbrePerfilSemErroNemTentarNovamente() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
                respostaContaJson = contaJson("contratante"),
            )
            viewModel.carregar().join()
            var saiu = false
            var abriuExclusao = false

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = { saiu = true },
                        aoAbrirExclusaoDeConta = { abriuExclusao = true },
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        // Antes da lista de casas chegar, o app ainda passa o atalho do profissional: a casa não o vê.
                        aoAbrirChamadasDiretas = {},
                        manterAtalhosDeContratanteNoErro = true,
                    )
                }
            }
            rule.waitForIdle()

            rule.onAllNodesWithText("Tentar novamente").assertCountEquals(0)
            rule.onAllNodesWithText("Não encontramos seu perfil.").assertCountEquals(0)
            rule.onNodeWithText("Casa Teste").assertIsDisplayed()
            rule.onNodeWithText("Equipe de confiança").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Minhas vagas").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Publicar vaga").performScrollTo().assertIsDisplayed()
            rule.onAllNodesWithText("Preferências de chamadas").assertCountEquals(0)
            // Nada do perfil profissional na casa.
            rule.onAllNodesWithText("Reputação").assertCountEquals(0)
            rule.onAllNodesWithText("Valores combinados").assertCountEquals(0)

            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
            rule.onNodeWithText("Excluir conta").performScrollTo().performClick()
            rule.waitForIdle()

            assertTrue(saiu)
            assertTrue(abriuExclusao)
        }
    }

    @Test
    fun contaDeProfissionalLidaPelaMinhaContaContinuaComoHoje() {
        runBlocking {
            val viewModel = criarViewModel(respostaContaJson = contaJson("profissional"))
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, recursoRemuneracoesHabilitado = true, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Reputação").assertIsDisplayed()
            rule.onNodeWithText("Valores combinados").performScrollTo().assertIsDisplayed()
            rule.onAllNodesWithText("Tentar novamente").assertCountEquals(0)
        }
    }

    @Test
    fun erroMantemOsAtalhosQueVemDeOutrosModulos() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"perfil_incompativel","message":"perfil_incompativel"}""",
                statusHttp = HttpStatusCode.UnprocessableEntity,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)
            var abriu = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        atalhosExtras = listOf(AtalhoDaConta("Pessoas e locais bloqueados", "entrada-bloqueios") { abriu++ }),
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            // Bloqueados e contestar não dependem do perfil ter carregado: com o perfil em erro continuam ao alcance.
            rule.onNodeWithText(viewModel.estado.value.mensagemErro!!).assertIsDisplayed()
            rule.onNodeWithTag("entrada-bloqueios").performScrollTo().assertIsDisplayed().performClick()
            assertEquals(1, abriu)
        }
    }

    @Test
    fun erroMantemAtalhosDeContratanteQuandoPermitido() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"perfil_incompativel","message":"perfil_incompativel"}""",
                statusHttp = HttpStatusCode.UnprocessableEntity,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = true,
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(viewModel.estado.value.mensagemErro!!).assertIsDisplayed()
            rule.onNodeWithText("Tentar novamente").assertIsDisplayed()
            rule.onNodeWithText("Equipe de confiança").assertIsDisplayed()
            rule.onNodeWithText("Minhas vagas").assertIsDisplayed()
            rule.onNodeWithText("Publicar vaga").assertIsDisplayed()
        }
    }

    @Test
    fun erroDaCasaMostraEncontrarProfissionalQuandoACasaPodeEOCallbackExiste() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"perfil_incompativel","message":"perfil_incompativel"}""",
                statusHttp = HttpStatusCode.UnprocessableEntity,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)
            var aberta = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoEncontrarProfissional = { aberta++ },
                        aoAbrirChamadasDiretas = {},
                        manterAtalhosDeContratanteNoErro = true,
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-encontrar-profissional")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, aberta)
            // O atalho de preferências é do profissional: continua fora do estado de erro.
            rule.onAllNodesWithText("Preferências de chamadas").assertCountEquals(0)
        }
    }

    @Test
    fun erroSemPermissaoDeContratanteEscondeEncontrarProfissional() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"perfil_incompativel","message":"perfil_incompativel"}""",
                statusHttp = HttpStatusCode.UnprocessableEntity,
            )
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoEncontrarProfissional = {},
                        manterAtalhosDeContratanteNoErro = false,
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-encontrar-profissional").assertCountEquals(0)
        }
    }

    @Test
    fun erroEscondeAtalhosDeContratanteQuandoNaoPermitido() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"perfil_incompativel","message":"perfil_incompativel"}""",
                statusHttp = HttpStatusCode.UnprocessableEntity,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = false,
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(viewModel.estado.value.mensagemErro!!).assertIsDisplayed()
            rule.onNodeWithText("Tentar novamente").assertIsDisplayed()
            rule.onAllNodesWithText("Equipe de confiança").assertCountEquals(0)
            rule.onAllNodesWithText("Minhas vagas").assertCountEquals(0)
            rule.onAllNodesWithText("Publicar vaga").assertCountEquals(0)
        }
    }

    @Test
    fun erroPerfilNaoEncontradoComPontoBaseExibeAtalhoDefinirPontoBase() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"Perfil não encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)

            var abriuPontoBase = false
            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirPontoBase = { abriuPontoBase = true },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Seu perfil profissional está incompleto. Defina seu ponto base para continuar.").assertIsDisplayed()
            rule.onAllNodesWithText("Não encontramos seu perfil.").assertCountEquals(0)
            rule.onNodeWithTag("perfil-ponto-base").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Definir ponto base").assertIsDisplayed()
            rule.onNodeWithTag("perfil-ponto-base").performClick()
            assertTrue(abriuPontoBase)
        }
    }

    @Test
    fun erroDeRedeNaoExibeAtalhoDefinirPontoBase() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"erro_interno","message":"Falha interna"}""",
                statusHttp = HttpStatusCode.InternalServerError,
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirPontoBase = {},
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-ponto-base").assertCountEquals(0)
            rule.onAllNodesWithText("Seu perfil profissional está incompleto. Defina seu ponto base para continuar.").assertCountEquals(0)
            rule.onNodeWithText("Não foi possível carregar seu perfil. Tente de novo em instantes.").assertIsDisplayed()
        }
    }

    @Test
    fun blocoDeRemuneracoesExibeValoresFormatadosComSemanticaDeCabecalho() {
        runBlocking {
            val turnosJson = "[" + listOf(
                turnoJson(id = "a", estado = "cumprida", valorAcordadoCentavos = 128_000L),
                turnoJson(id = "b", estado = "confirmada", valorAcordadoCentavos = 32_000L),
                turnoJson(id = "c", estado = "cancelada", valorAcordadoCentavos = 999_999L),
            ).joinToString(",") + "]"
            val viewModel = criarViewModel(respostaTurnosJson = turnosJson)
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, recursoRemuneracoesHabilitado = true, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Valores combinados").performScrollTo().assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            rule.onNodeWithText("Combinados e pagos direto entre você e a casa.")
                .performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Turnos cumpridos: ${Dinheiro(128_000L).formatado()} (1 turno)")
                .performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Turnos agendados: ${Dinheiro(32_000L).formatado()} (1 turno)")
                .performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Soma dos valores combinados: ${Dinheiro(160_000L).formatado()}")
                .performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun blocoDeRemuneracoesSemHistoricoExibeTextoNeutroSemZerosArtificiais() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, recursoRemuneracoesHabilitado = true, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Valores combinados").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Nenhum turno realizado ou agendado ainda").performScrollTo().assertIsDisplayed()
            assertTrue(rule.onAllNodesWithText("Exportar o relatório dos turnos").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun botaoExportarExtratoApareceComAlvoMinimoQuandoHaHistorico() {
        runBlocking {
            val turnosJson = "[${turnoJson(id = "a", estado = "cumprida", valorAcordadoCentavos = 16_000L)}]"
            val viewModel = criarViewModel(respostaTurnosJson = turnosJson)
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, recursoRemuneracoesHabilitado = true, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Exportar o relatório dos turnos")
                .performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
        }
    }

    /**
     * C0-11 (decisão de 16/11/2026: o Android fica só com o que o iOS tem). Sem ligar as travas, que nada no app
     * liga, o perfil da profissional não mostra o interruptor de biometria nem as remunerações com extrato em PDF,
     * mesmo com histórico de turnos e com biometria disponível no aparelho.
     */
    @Test
    fun c011PerfilDaProfissionalNaoMostraBiometriaNemRemuneracoes() {
        runBlocking {
            val turnosJson = "[${turnoJson(id = "a", estado = "cumprida", valorAcordadoCentavos = 16_000L)}]"
            val viewModel = criarViewModel(respostaTurnosJson = turnosJson)
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.DISPONIVEL },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Sair da conta").performScrollTo().assertIsDisplayed()
            rule.onAllNodesWithTag("toggle-biometria").assertCountEquals(0)
            rule.onAllNodesWithText("Desbloqueio rápido por biometria").assertCountEquals(0)
            rule.onAllNodesWithText("Valores combinados").assertCountEquals(0)
            rule.onAllNodesWithText("Exportar o relatório dos turnos").assertCountEquals(0)
        }
    }

    /**
     * O app não declara a permissão de biometria (o recurso está desligado), e consultar o hardware sem ela lança em aparelho
     * real. Com o recurso desligado, abrir o perfil não pode nem perguntar se há biometria.
     */
    @Test
    fun perfilComABiometriaDesligadaNaoConsultaOHardware() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()
            var consultas = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        verificarDisponibilidadeBiometrica = { consultas++; DisponibilidadeBiometrica.DISPONIVEL },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Sair da conta").performScrollTo().assertIsDisplayed()
            assertEquals("o perfil consultou o hardware de biometria com o recurso desligado", 0, consultas)
        }
    }

    @Test
    fun c011PerfilDaCasaNaoMostraBiometria() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
                respostaContaJson = contaJson("contratante"),
            )
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.DISPONIVEL },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Sair da conta").performScrollTo().assertIsDisplayed()
            rule.onAllNodesWithTag("toggle-biometria").assertCountEquals(0)
        }
    }

    @Test
    fun avatarSemFotoMostraPlaceholderEBotaoComAlvoMinimo() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            rule.onNodeWithContentDescription("Sem foto de perfil cadastrada").assertIsDisplayed()

            rule.onNodeWithText("Alterar foto de perfil")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
        }
    }

    @Test
    fun selecionarFotoComSucessoTrocaPlaceholderPelaImagemDoAvatar() {
        runBlocking {
            val arquivoAvatar = kotlin.io.path.createTempFile(prefix = "avatar", suffix = ".jpg").toFile()
            android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, arquivoAvatar.outputStream())

            val viewModel = criarViewModel(comprimirFoto = { _, _ -> arquivoAvatar })
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            viewModel.selecionarFoto(mockk(relaxed = true), mockk(relaxed = true)).join()
            rule.waitForIdle()

            rule.onNodeWithContentDescription("Foto de perfil do profissional").assertIsDisplayed()
            assertTrue(rule.onAllNodesWithContentDescription("Sem foto de perfil cadastrada").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun falhaAoSelecionarFotoMostraMensagemDeErroEMantemPlaceholder() {
        runBlocking {
            val viewModel = criarViewModel(
                comprimirFoto = { _, _ -> throw IllegalStateException("Não foi possível decodificar a imagem selecionada.") },
            )
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            viewModel.selecionarFoto(mockk(relaxed = true), mockk(relaxed = true)).join()
            rule.waitForIdle()

            rule.onNodeWithText("Não foi possível processar a foto. Tente outra imagem.").assertIsDisplayed()
            rule.onNodeWithContentDescription("Sem foto de perfil cadastrada").assertIsDisplayed()
        }
    }

    @Test
    fun avatarSalvoEmDiscoApareceAoAbrirATelaSemPrecisarSelecionarDeNovo() {
        runBlocking {
            val arquivoAvatar = kotlin.io.path.createTempFile(prefix = "avatar", suffix = ".jpg").toFile()
            android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, arquivoAvatar.outputStream())

            // MEDIDO (Shisui, PR #590): o bug era o avatar desaparecer ao reabrir a tela porque
            // nada lia o filesDir na montagem. Aqui obterAvatarSalvo simula um avatar já
            // persistido de uma sessão anterior — selecionarFoto nunca é chamado.
            val viewModel = criarViewModel(obterAvatarSalvo = { arquivoAvatar })
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            // oCBz5Xxn: o avatar salvo entra no estado depois de uma leitura em Dispatchers.IO (carregarAvatarSalvo, ao montar a
            // tela), que o waitForIdle() não espera. MEDIDO: 1 rodada vermelha em 200 só com o waitForIdle().
            rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Foto de perfil do profissional").fetchSemanticsNodes().isNotEmpty() }

            rule.onNodeWithContentDescription("Foto de perfil do profissional").assertIsDisplayed()
            assertTrue(rule.onAllNodesWithContentDescription("Sem foto de perfil cadastrada").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun removerFotoApagaFotoLocalRecemEscolhidaERestauraPlaceholderQuandoChaveLigada() {
        runBlocking {
            val arquivoAvatar = kotlin.io.path.createTempFile(prefix = "avatar_perfil_local_", suffix = ".jpg").toFile()
            android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, arquivoAvatar.outputStream())
            var avatarAtual: java.io.File? = null
            var apagou = 0

            val viewModel = criarViewModel(
                comprimirFoto = { _, _ ->
                    avatarAtual = arquivoAvatar
                    arquivoAvatar
                },
                obterAvatarSalvo = { avatarAtual },
                removerAvatarSalvo = {
                    apagou++
                    arquivoAvatar.delete()
                    avatarAtual = null
                    true
                },
            )
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        aoAbrirExclusaoDeConta = {},
                        fotoDePerfilHabilitada = true,
                    )
                }
            }
            rule.waitForIdle()

            viewModel.selecionarFoto(mockk(relaxed = true), mockk(relaxed = true)).join()
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("remover-foto-local-perfil").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithContentDescription("Foto de perfil do profissional").assertIsDisplayed()
            rule.onNodeWithTag("remover-foto-local-perfil").assertIsDisplayed().performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithContentDescription("Sem foto de perfil cadastrada").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, apagou)
            assertFalse(arquivoAvatar.exists())
            assertTrue(rule.onAllNodesWithTag("remover-foto-local-perfil").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun comChaveDeFotoDesligadaLinkRemoverFotoNaoApareceMesmoComFotoLocal() {
        runBlocking {
            val arquivoAvatar = kotlin.io.path.createTempFile(prefix = "avatar_perfil_off_", suffix = ".jpg").toFile()
            android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, arquivoAvatar.outputStream())
            try {
                val viewModel = criarViewModel(obterAvatarSalvo = { arquivoAvatar })
                viewModel.carregar().join()

                rule.setContent {
                    FrilaTheme {
                        TelaPerfil(
                            viewModel = viewModel,
                            aoDeslogar = {},
                            aoAbrirExclusaoDeConta = {},
                            fotoDePerfilHabilitada = false,
                        )
                    }
                }
                rule.waitUntil(5_000) {
                    rule.onAllNodesWithContentDescription("Foto de perfil do profissional").fetchSemanticsNodes().isNotEmpty()
                }

                assertTrue(rule.onAllNodesWithTag("remover-foto-local-perfil").fetchSemanticsNodes().isEmpty())
                assertTrue(rule.onAllNodesWithText(TextosDaFotoDePerfil.REMOVER_FOTO).fetchSemanticsNodes().isEmpty())
            } finally {
                arquivoAvatar.delete()
            }
        }
    }

    @Test
    fun toggleDeBiometriaDesabilitadoQuandoAparelhoNaoTemBiometriaDisponivel() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        recursoBiometriaHabilitado = true,
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.SEM_HARDWARE },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").performScrollTo()
                .assertIsDisplayed()
                .assertIsOff()
            rule.onNodeWithText("Este aparelho não tem biometria disponível.").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun ativarBiometriaDisponivelExigeAutenticacaoAntesDeMarcarOToggle() {
        runBlocking {
            val armazenamento: ArmazenamentoDeSessao = mockk(relaxed = true)
            val viewModel = criarViewModel(armazenamento = armazenamento)
            viewModel.carregar().join()
            var sucessoChamado: (() -> Unit)? = null

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        recursoBiometriaHabilitado = true,
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.DISPONIVEL },
                        autenticarBiometria = { _, aoSucesso, _ -> sucessoChamado = aoSucesso },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").performScrollTo().assertIsOff()
            rule.onNodeWithTag("toggle-biometria").performClick()
            rule.waitForIdle()

            // Confirmação biométrica ainda não respondeu — o toggle não liga por conta própria.
            rule.onNodeWithTag("toggle-biometria").assertIsOff()

            sucessoChamado?.invoke()
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").assertIsOn()
        }
    }

    @Test
    fun falhaNaAutenticacaoBiometricaMostraErroEMantemToggleDesligado() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        recursoBiometriaHabilitado = true,
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.DISPONIVEL },
                        autenticarBiometria = { _, _, aoErro -> aoErro("Autenticação cancelada") },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").performScrollTo().performClick()
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").assertIsOff()
            rule.onNodeWithText("Autenticação cancelada").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun desativarBiometriaNaoExigeAutenticacao() {
        runBlocking {
            val armazenamento: ArmazenamentoDeSessao = mockk(relaxed = true)
            every { armazenamento.isBiometriaAtivada() } returns true
            val viewModel = criarViewModel(armazenamento = armazenamento)
            viewModel.carregar().join()
            var autenticarFoiChamado = false

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        recursoBiometriaHabilitado = true,
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.DISPONIVEL },
                        autenticarBiometria = { _, _, _ -> autenticarFoiChamado = true },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").performScrollTo().assertIsOn()
            rule.onNodeWithTag("toggle-biometria").performClick()
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").assertIsOff()
            assertFalse(autenticarFoiChamado)
            verify(exactly = 1) { armazenamento.definirBiometriaAtivada(false) }
        }
    }

    @Test
    fun toggleAtivadoComHardwareIndisponivelPodeSerDesligado() {
        runBlocking {
            // MEDIDO (Shisui, PR #591): se o usuário ativou a biometria e depois o sensor ficou
            // indisponível (ou removeu o PIN), o switch não pode ficar ON e travado — ele tem que
            // poder desligar sempre, mesmo sem hardware disponível.
            val armazenamento: ArmazenamentoDeSessao = mockk(relaxed = true)
            every { armazenamento.isBiometriaAtivada() } returns true
            val viewModel = criarViewModel(armazenamento = armazenamento)
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        recursoBiometriaHabilitado = true,
                        verificarDisponibilidadeBiometrica = { DisponibilidadeBiometrica.HARDWARE_INDISPONIVEL },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").performScrollTo().assertIsEnabled().assertIsOn()
            rule.onNodeWithTag("toggle-biometria").performClick()
            rule.waitForIdle()

            rule.onNodeWithTag("toggle-biometria").assertIsOff()
            verify(exactly = 1) { armazenamento.definirBiometriaAtivada(false) }
        }
    }

    @Test
    fun switchesDeNotificacaoRenderizamEAtualizamAPreferencia() {
        runBlocking {
            val preferencias = br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacaoEmMemoria()
            val viewModel = criarViewModel(preferenciasNotificacao = preferencias)
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = viewModel, aoDeslogar = {}, aoAbrirExclusaoDeConta = {})
                }
            }
            rule.waitForIdle()

            val linhaUrgencia = rule.onNodeWithTag("toggle-notificacao-canal_urgencia").performScrollTo()
            linhaUrgencia.assert(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                    "ativado",
                ),
            )

            linhaUrgencia.performClick()
            rule.waitForIdle()

            assertFalse(
                preferencias.estaAtivado(br.com.frila.core.notificacoes.GerenciadorDeCanais.CANAL_URGENCIA),
            )
            linhaUrgencia.assert(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                    "desativado",
                ),
            )
        }
    }

    @Test
    fun blocoDeNotificacoesMostraStatusAtivadoQuandoPermissaoDoSistemaConcedida() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        verificarNotificacoesDoSistema = { true },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            val statusNode = rule.onNodeWithTag("status-notificacoes-sistema").performScrollTo()
            statusNode.assertIsDisplayed()
            rule.onNodeWithText("Ativadas").assertIsDisplayed()
            rule.onNodeWithTag("aviso-notificacoes-desativadas-sistema").assertDoesNotExist()
        }
    }

    @Test
    fun blocoDeNotificacoesMostraStatusDesativadoEAvisoQuandoPermissaoDoSistemaNegada() {
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        verificarNotificacoesDoSistema = { false },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            val statusNode = rule.onNodeWithTag("status-notificacoes-sistema").performScrollTo()
            statusNode.assertIsDisplayed()
            rule.onNodeWithText("Desativadas").assertIsDisplayed()
            rule.onNodeWithTag("aviso-notificacoes-desativadas-sistema").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Configurações de notificação do sistema").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun lincePerfilAtualizaPermissaoQuandoRetornaDasConfiguracoes() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            val manager = app.getSystemService(android.app.NotificationManager::class.java)
            val sombra = org.robolectric.Shadows.shadowOf(manager)
            sombra.setNotificationsEnabled(false)
            val dono = object : androidx.lifecycle.LifecycleOwner {
                val registro = androidx.lifecycle.LifecycleRegistry(this)
                override val lifecycle: androidx.lifecycle.Lifecycle get() = registro
            }
            rule.runOnIdle { dono.registro.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
            rule.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.lifecycle.compose.LocalLifecycleOwner provides dono,
                ) { FrilaTheme { TelaPerfil(viewModel = vm, aoDeslogar = {}, aoAbrirExclusaoDeConta = {}) } }
            }
            rule.waitForIdle()
            rule.onNodeWithText("Desativadas").performScrollTo().assertIsDisplayed()
            rule.runOnIdle {
                dono.registro.currentState = androidx.lifecycle.Lifecycle.State.CREATED
                sombra.setNotificationsEnabled(true)
                dono.registro.currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            rule.waitForIdle()
            assertTrue(androidx.core.app.NotificationManagerCompat.from(app).areNotificationsEnabled())
            rule.onNodeWithText("Ativadas").assertExists()
            rule.onNodeWithTag("aviso-notificacoes-desativadas-sistema").assertDoesNotExist()
        }
    }

    @Test
    fun perfilCarregadoMostraALegendaDeExcluirContaDoIosSemLegendaEmSairDeTodos() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onNodeWithText("Encerra a conta de forma permanente e não dá para desfazer. Antes de confirmar, você vê o que acontece com seus dados e turnos.").performScrollTo().assertIsDisplayed()
            rule.onAllNodesWithText("Encerra todas as sessões", substring = true).assertCountEquals(0)

            // Ordem na tela: Sair de todos, depois Excluir conta, e a legenda colada abaixo do Excluir (nunca do Sair de todos).
            // Um só scroll, na legenda (o último do bloco); os três bounds saem do mesmo offset, sem novo scroll.
            val legenda = rule.onNodeWithTag("perfil-excluir-conta-legenda").performScrollTo().getUnclippedBoundsInRoot()
            val excluir = rule.onNodeWithText("Excluir conta").getUnclippedBoundsInRoot()
            val sairTodos = rule.onNodeWithTag("perfil-sair-todos-dispositivos").getUnclippedBoundsInRoot()
            assertTrue(excluir.top >= sairTodos.bottom)
            assertTrue(legenda.top >= excluir.bottom)
            assertEquals("a legenda começa onde o botão começa (T53)", excluir.left, legenda.left)
        }
    }

    @Test
    fun excluirContaNavegaParaARotaDedicadaSemAbrirDialogoNoPerfil() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var navegou = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = { navegou++ })
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Excluir conta").performScrollTo().performClick()
            rule.waitForIdle()

            assertEquals(1, navegou)
            rule.onAllNodesWithText("Excluir conta definitivamente?").assertCountEquals(0)
        }
    }

    @Test
    fun atalhoDaEquipeDeConfiancaSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var aberta = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirEquipe = { aberta++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-equipe").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, aberta)
        }
    }

    @Test
    fun semCallbackDaEquipeOAtalhoNaoExiste() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-equipe").assertCountEquals(0)
        }
    }

    @Test
    fun atalhosDoPerfilRicoEDaFotoSoAparecemQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var apresentacao = 0
            var foto = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirApresentacao = { apresentacao++ }, aoAbrirFotoDePerfil = { foto++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-apresentacao").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.onNodeWithTag("perfil-foto").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()

            assertEquals(1, apresentacao)
            assertEquals(1, foto)
        }
    }

    @Test
    fun semOsCallbacksOsAtalhosDoPerfilRicoENaoAparecem() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-apresentacao").assertCountEquals(0)
            rule.onAllNodesWithTag("perfil-foto").assertCountEquals(0)
        }
    }

    @Test
    fun atalhoDasChamadasRecebidasSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var aberta = 0
            var abrir by mutableStateOf<(() -> Unit)?>(null)

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirChamadasRecebidas = abrir, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()
            rule.onAllNodesWithText("Chamadas recebidas").assertCountEquals(0)

            abrir = { aberta++ }
            rule.waitForIdle()
            rule.onNodeWithText("Chamadas recebidas").performScrollTo().performClick()
            rule.waitForIdle()
            assertEquals(1, aberta)
        }
    }

    @Test
    fun atalhoDasChamadasDiretasSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var aberta = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirChamadasDiretas = { aberta++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-chamadas-diretas").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, aberta)
        }
    }

    @Test
    fun atalhoEncontrarProfissionalSoApareceComOCallbackEChamaEle() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var aberta = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoEncontrarProfissional = { aberta++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-encontrar-profissional").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, aberta)
        }
    }

    @Test
    fun semCallbackDaBuscaOAtalhoEncontrarProfissionalNaoExiste() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-encontrar-profissional").assertCountEquals(0)
        }
    }

    @Test
    fun semCallbackDasChamadasDiretasOAtalhoNaoExiste() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-chamadas-diretas").assertCountEquals(0)
        }
    }

    @Test
    fun atalhoDePublicarVagaSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var abertas = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoPublicarVaga = { abertas++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-publicar-vaga").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, abertas)
            rule.onAllNodesWithTag("perfil-cadastrar-estabelecimento").assertCountEquals(0)
        }
    }

    @Test
    fun atalhoDeMinhasVagasSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var abertas = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoMinhasVagas = { abertas++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-minhas-vagas").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, abertas)
            rule.onAllNodesWithTag("perfil-publicar-vaga").assertCountEquals(0)
            rule.onAllNodesWithTag("perfil-cadastrar-estabelecimento").assertCountEquals(0)
        }
    }

    @Test
    fun minhasVagasFicaAcimaDePublicarVaga() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoMinhasVagas = {}, aoPublicarVaga = {}, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            // Rola até o de baixo: os dois ficam medidos na mesma posição de rolagem.
            val topoPublicar = rule.onNodeWithTag("perfil-publicar-vaga").performScrollTo().getUnclippedBoundsInRoot().top
            val topoMinhasVagas = rule.onNodeWithTag("perfil-minhas-vagas").getUnclippedBoundsInRoot().top
            assertTrue("Minhas vagas vem antes de Publicar vaga", topoMinhasVagas < topoPublicar)
        }
    }

    @Test
    fun atalhoDeCadastrarEstabelecimentoSoApareceQuandoOChamadorInformaOCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var abertos = 0

            rule.setContent {
                FrilaTheme { TelaPerfil(viewModel = vm, aoCadastrarEstabelecimento = { abertos++ }, aoAbrirExclusaoDeConta = {}) }
            }
            rule.waitForIdle()

            rule.onNodeWithTag("perfil-cadastrar-estabelecimento").performScrollTo()
                .assertIsDisplayed()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .performClick()
            rule.waitForIdle()

            assertEquals(1, abertos)
            rule.onAllNodesWithTag("perfil-publicar-vaga").assertCountEquals(0)
        }
    }

    @Test
    fun semCallbacksDeContratanteNenhumAtalhoExiste() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()

            rule.setContent { FrilaTheme { TelaPerfil(viewModel = vm, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            rule.onAllNodesWithTag("perfil-publicar-vaga").assertCountEquals(0)
            rule.onAllNodesWithTag("perfil-minhas-vagas").assertCountEquals(0)
            rule.onAllNodesWithTag("perfil-cadastrar-estabelecimento").assertCountEquals(0)
        }
    }

    @Test
    fun botaoAjudaEmBlocoDeContaAcionaCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var ajudaClicada = false

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = vm,
                        aoDeslogar = {},
                        aoAbrirAjuda = { ajudaClicada = true },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            val botaoAjuda = rule.onNodeWithTag("perfil-ajuda").performScrollTo()
            botaoAjuda.assertIsDisplayed()
            botaoAjuda.performClick()
            rule.waitForIdle()

            assertTrue(ajudaClicada)
        }
    }

    @Test
    fun iconeAjudaNaBarraSuperiorAcionaCallback() {
        runBlocking {
            val vm = criarViewModel()
            vm.carregar().join()
            var ajudaClicada = false

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = vm,
                        aoDeslogar = {},
                        aoAbrirAjuda = { ajudaClicada = true },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            val iconeAjuda = rule.onNodeWithTag("botao-ajuda-barra")
            iconeAjuda.assertIsDisplayed()
            iconeAjuda.performClick()
            rule.waitForIdle()

            assertTrue(ajudaClicada)
        }
    }

    @Test
    fun switchDeRelatoriosDeFalhasExibeEstadoEChamaCallbackAoAlternar() {
        var alternouPara: Boolean? = null
        runBlocking {
            val viewModel = criarViewModel()
            viewModel.carregar().join()
            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = {},
                        relatoriosDeFalhasAtivados = false,
                        aoAlternarRelatoriosDeFalhas = { alternouPara = it },
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()
        }

        val toggle = rule.onNodeWithTag("toggle-relatorios-falhas")
        toggle.performScrollTo()
        toggle.assertIsDisplayed()
        toggle.assertIsOff()
        toggle.performClick()
        assertEquals(true, alternouPara)
    }

    // ---- "Sair de todos os dispositivos": trava em voo e erro visível com o perfil carregado (cartão 64qZLlpd) ----

    private val textoSemRede = "Sem conexão. Tente novamente quando a internet voltar."

    private fun pedirSairDeTodos() {
        rule.onNodeWithTag("perfil-sair-todos-dispositivos").performScrollTo().performClick()
        rule.onNodeWithText("Sair de todos").performClick()
    }

    private fun esperarErroDeSairDeTodos() {
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("perfil-sair-todos-erro").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun sairDeTodosComErroVisivelEAcaoLivre(respostaContaJson: String?) {
        runBlocking {
            val liberar = kotlinx.coroutines.CompletableDeferred<Unit>()
            val viewModel = criarViewModel(
                respostaContaJson = respostaContaJson,
                revogarDispositivos = {
                    liberar.await()
                    throw br.com.frila.core.rede.ErroDaApi(br.com.frila.core.dominio.modelo.CodigoErroAPI.SEM_REDE, "sem_rede", null, "x")
                },
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.SUCESSO, viewModel.estado.value.status)
            rule.setContent { FrilaTheme { TelaPerfil(viewModel = viewModel, aoAbrirEquipe = {}, aoMinhasVagas = {}, aoPublicarVaga = {}, aoAbrirExclusaoDeConta = {}) } }
            rule.waitForIdle()

            pedirSairDeTodos()
            rule.waitUntil(5_000) { viewModel.estado.value.revogandoDispositivos }
            rule.onNodeWithTag("perfil-sair-todos-dispositivos").performScrollTo().assertIsNotEnabled() // o pedido em voo trava a ação

            liberar.complete(Unit)
            esperarErroDeSairDeTodos()
            rule.onNodeWithTag("perfil-sair-todos-erro").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(textoSemRede).assertIsDisplayed()
            rule.onNodeWithTag("perfil-sair-todos-dispositivos").performScrollTo().assertIsEnabled() // e a falha a devolve
        }
    }

    @Test
    fun sairDeTodosQueFalhaMostraOErroNoPerfilDoProfissionalETravaEnquantoEmVoo() = sairDeTodosComErroVisivelEAcaoLivre(null)

    @Test
    fun sairDeTodosQueFalhaMostraOErroNoPerfilDaCasaETravaEnquantoEmVoo() =
        sairDeTodosComErroVisivelEAcaoLivre(contaJson("contratante"))

    @Test
    fun sairDeTodosQueFalhaNoEstadoDeErroMostraOErroJuntoDaAcaoSemTrocarOTextoDoCarregamento() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
                revogarDispositivos = { throw br.com.frila.core.rede.ErroDaApi(br.com.frila.core.dominio.modelo.CodigoErroAPI.SEM_REDE, "sem_rede", null, "x") },
            )
            viewModel.carregar().join()
            assertEquals(StatusPerfil.ERRO, viewModel.estado.value.status)
            val erroDoCarregamento = viewModel.estado.value.mensagemErro
            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = true,
                        aoAbrirExclusaoDeConta = {},
                    )
                }
            }
            rule.waitForIdle()

            pedirSairDeTodos()
            esperarErroDeSairDeTodos()

            rule.onNodeWithTag("perfil-sair-todos-erro").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(textoSemRede).assertIsDisplayed()
            assertEquals(erroDoCarregamento, viewModel.estado.value.mensagemErro)
            rule.onNodeWithTag("perfil-sair-todos-dispositivos").performScrollTo().assertIsEnabled()
        }
    }

    // ---- aEKuQB6w: "Sair da conta" pede confirmação, como o "Sair de todos" e como o iOS ----

    @Test
    fun sairDaContaSoSaiDepoisDeConfirmar() {
        runBlocking {
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
            )
            viewModel.carregar().join()
            var saidas = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = { saidas++ },
                        aoAbrirExclusaoDeConta = {},
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = true,
                    )
                }
            }
            rule.waitForIdle()

            // Tocar só abre a confirmação, com os textos do iOS.
            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.waitForIdle()
            assertEquals(0, saidas)
            rule.onNodeWithText(TextosConfirmarSaida.TITULO).assertIsDisplayed()
            rule.onNodeWithText(TextosConfirmarSaida.EXPLICACAO).assertIsDisplayed()

            // Cancelar fecha sem sair.
            rule.onNodeWithTag(TextosConfirmarSaida.TAG_CANCELAR).performClick()
            rule.waitForIdle()
            assertEquals(0, saidas)
            rule.onAllNodesWithText(TextosConfirmarSaida.TITULO).assertCountEquals(0)

            // Sair sai uma vez e fecha a confirmação.
            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
            rule.waitForIdle()
            assertEquals(1, saidas)
            rule.onAllNodesWithText(TextosConfirmarSaida.TITULO).assertCountEquals(0)
        }
    }

    // ---- 3DRgNM6W: "Sair da conta" sai só desta conta; revogar todos os aparelhos é a outra ação ----

    @Test
    fun sairDaContaNaoPedeAoServicoParaRevogarTodosOsDispositivos() {
        runBlocking {
            val revogacoes = java.util.concurrent.atomic.AtomicInteger(0)
            val viewModel = criarViewModel(
                respostaJson = """{"code":"nao_encontrado","message":"perfil nao encontrado"}""",
                statusHttp = HttpStatusCode.NotFound,
                revogarDispositivos = { revogacoes.incrementAndGet(); 2 },
            )
            viewModel.carregar().join()
            var saidas = 0

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoDeslogar = { saidas++ },
                        aoAbrirExclusaoDeConta = {},
                        aoAbrirEquipe = {},
                        aoMinhasVagas = {},
                        aoPublicarVaga = {},
                        manterAtalhosDeContratanteNoErro = true,
                    )
                }
            }
            rule.waitForIdle()
            // A ação irmã existe na tela: o serviço de revogar está ligado, e é ele que "Sair da conta" não pode usar.
            rule.onNodeWithTag("perfil-sair-todos-dispositivos").performScrollTo().assertIsDisplayed()

            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
            rule.waitUntil(5_000) { saidas == 1 }
            rule.waitForIdle()

            assertEquals(1, saidas)
            assertEquals(0, revogacoes.get())
            assertFalse(viewModel.estado.value.revogandoDispositivos)
        }
    }

    @Test
    fun `conta da casa exibe tipo, acesso e reputacao quando informados`() {
        runBlocking {
            val viewModel = criarViewModel(respostaContaJson = contaJson("contratante"))
            viewModel.carregar().join()
            val resumo = ResumoDaCasa(
                nome = "Bar da Lia",
                tipoRotulo = "Alimentação",
                acessoRotulo = "Administrador",
                reputacao = br.com.frila.core.rede.ReputacaoDto(positivas = 9, total = 10, turnosConsiderados = 10, turnosRealizados = 12, taxaComparecimento = 0.9),
            )

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirExclusaoDeConta = {},
                        resumoDaCasa = resumo,
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Bar da Lia").assertIsDisplayed()
            rule.onNodeWithTag("conta-casa-tipo").assertIsDisplayed()
            rule.onNodeWithText("Tipo: Alimentação").assertIsDisplayed()
            rule.onNodeWithTag("conta-casa-acesso").assertIsDisplayed()
            rule.onNodeWithText("Seu acesso: Administrador").assertIsDisplayed()
            rule.onNodeWithText("9 de 10 recomendariam de novo").assertIsDisplayed()
            rule.onNodeWithText("Taxa de comparecimento: 90%").assertIsDisplayed()
            rule.onNodeWithText("12 turnos realizados").assertIsDisplayed()
        }
    }

    @Test
    fun `conta da casa omite tipo e acesso nulos e mostra sem historico sem reputacao`() {
        runBlocking {
            val viewModel = criarViewModel(respostaContaJson = contaJson("contratante"))
            viewModel.carregar().join()
            val resumo = ResumoDaCasa(nome = "Casa Nova", tipoRotulo = null, acessoRotulo = null, reputacao = null)

            rule.setContent {
                FrilaTheme {
                    TelaPerfil(
                        viewModel = viewModel,
                        aoAbrirExclusaoDeConta = {},
                        resumoDaCasa = resumo,
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Casa Nova").assertIsDisplayed()
            rule.onAllNodesWithTag("conta-casa-tipo").fetchSemanticsNodes().let { assertEquals(0, it.size) }
            rule.onAllNodesWithTag("conta-casa-acesso").fetchSemanticsNodes().let { assertEquals(0, it.size) }
            rule.onNodeWithText("Sem histórico de avaliações").assertIsDisplayed()
        }
    }
}
