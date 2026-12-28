package br.com.frila.app

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.DenunciarDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.ExclusaoDeContaDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ProtocoloDto
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.TextosContaSuspensa
import br.com.frila.feature.conta.TextosExclusaoDeConta
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.equipe.EquipeDeConfiancaViewModel
import br.com.frila.feature.equipe.TextosEquipe
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.TextosSuporte
import br.com.frila.feature.turnos.OcorrenciaTurnoViewModel
import br.com.frila.feature.turnos.TextosOcorrencia
import br.com.frila.core.dominio.modelo.MotivoOcorrencia
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import br.com.frila.core.rede.SituacaoDaContaDto
import br.com.frila.core.rede.SuspensaoDaContaDto
import br.com.frila.feature.conta.ContaSuspensaViewModel
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cartão i25gMr5D: as rotas de Conta, Suporte e Equipe existem no grafo de navegação e levam o que
 * a tela de origem sabe (estabelecimento, alvo, turno, chamada) até o ViewModel certo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppNavegacaoContaSuporteEquipeTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val intents = mutableListOf<Intent>()
    private val denuncias = mutableListOf<DenunciarDto>()
    private val equipesPedidas = mutableListOf<String>()
    private val ocorrenciasAbertas = mutableListOf<Pair<String, String>>()
    private var semAppDeEmail = false
    private var semDiscador = false
    private var exclusoes = 0
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } returns false
        every { isBiometriaAtivada() } returns false
    }

    private val protocolo = ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-17")

    private fun membros(vararg ids: String): ServicoMembros = mockk {
        coEvery { listarMeusEstabelecimentos() } returns ids.map { EstabelecimentoDaContaDto(id = it, nome = "Casa $it", papel = "administrador") }
    }

    private fun profissional(): ServicoMembros = mockk {
        coEvery { listarMeusEstabelecimentos() } throws ErroDaApi(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel", null, "x")
    }

    private val servicoConta = mockk<ServicoConta>()
    private var situacaoDaConta = SituacaoDaContaDto(estado = "suspensa")

    private fun montar(servicoMembros: ServicoMembros? = null, inicio: String? = null) {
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
                    if (semAppDeEmail && intent.action == Intent.ACTION_SENDTO) throw android.content.ActivityNotFoundException("sem app de e-mail")
                    if (semDiscador && intent.action == Intent.ACTION_DIAL) throw android.content.ActivityNotFoundException("sem discador")
                    intents += intent
                }
            }
            KoinApplication(application = {
                modules(
                    module {
                        single { servicoConta }
                        viewModel { entrada }
                        viewModel { perfil }
                        // L2-5: a tela da suspensão lê o motivo e a data do servidor (antes vinham da rota).
                        viewModel { (aoReativar: () -> Unit) ->
                            ContaSuspensaViewModel(
                                buscarSituacao = { situacaoDaConta },
                                contestar = { error("o teste não contesta") },
                                aoReativar = aoReativar,
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel {
                            ExclusaoDeContaViewModel(
                                excluir = { exclusoes++; ExclusaoDeContaDto("2026-11-10T12:00:00Z", "2026-11-25", 0) },
                                aoConcluir = { sessao.limparSessao() },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { (alvoTipo: TipoDeAlvo, alvoId: String, turnoId: String?, chamadaId: String?, fotoId: String?) ->
                            DenunciaViewModel(
                                alvoTipo = alvoTipo,
                                alvoId = alvoId,
                                denunciar = { corpo -> denuncias += corpo; protocolo },
                                bloquear = { tipo, id -> BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
                                turnoId = turnoId,
                                chamadaId = chamadaId,
                                fotoId = fotoId,
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { meusTurnos }
                        viewModel { (turnoId: String) ->
                            val servicoTurnos = mockk<ServicoTurnos> {
                                coEvery { abrirSuporte(any(), any(), any()) } answers {
                                    ocorrenciasAbertas += firstArg<String>() to secondArg<String>()
                                    protocolo
                                }
                            }
                            OcorrenciaTurnoViewModel(turnoId = turnoId, servicoTurnos = servicoTurnos, escopo = CoroutineScope(Dispatchers.Unconfined))
                        }
                        viewModel { (estabelecimentoId: String) ->
                            EquipeDeConfiancaViewModel(
                                estabelecimentoId = estabelecimentoId,
                                listar = { id -> equipesPedidas += id; emptyList() },
                                removerMembro = { _, _ -> error("não deveria remover") },
                                sair = { },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                    },
                )
            }) {
                CompositionLocalProvider(LocalContext provides contexto) {
                    nav = rememberNavController()
                    AppNavegacao(
                        armazenamentoDeSessao = sessao,
                        monitorDeConectividade = MonitorDeConectividadeFalso(),
                        navController = nav,
                        servicoMembros = servicoMembros,
                    )
                }
            }
        }
        inicio?.let { rule.runOnIdle { nav.navigate(it) } }
    }

    private fun rotaAtual() = nav.currentDestination?.route

    /** Um turno já concluído da profissional na casa "e1" (sem check-in a fazer). */
    private val meusTurnos = mockk<br.com.frila.feature.turnos.MeusTurnosViewModel>(relaxed = true) {
        every { estado } returns MutableStateFlow(
            br.com.frila.feature.turnos.EstadoMeusTurnos(
                status = br.com.frila.feature.turnos.StatusMeusTurnos.SUCESSO,
                agendados = listOf(
                    br.com.frila.feature.turnos.ItemTurno(
                        turnoId = "turno-7", posicaoId = "posicao-7", inicio = java.time.Instant.parse("2026-11-01T21:00:00Z"),
                        funcaoNome = "Garçom", estabelecimentoNome = "Bar do Zé", dataHorarioFormatado = "01/11 18:00",
                        valorFormatado = "R$ 160,00", estado = "concluida", contraparteId = "e1",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `C0-9 - de Meus turnos a profissional chega a denuncia da casa, com o turno`() {
        montar(inicio = Rotas.MEUS_TURNOS)

        rule.onNodeWithContentDescription("Denunciar Bar do Zé").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(Rotas.DENUNCIA, rotaAtual())
            val argumentos = nav.currentBackStackEntry?.arguments
            assertEquals("estabelecimento", argumentos?.getString("alvoTipo"))
            assertEquals("e1", argumentos?.getString("alvoId"))
            assertEquals("turno-7", argumentos?.getString("turnoId"))
        }
    }

    private val relatoDeTeste = "O portão estava fechado e ninguém atendeu."

    /** Da rota de Meus turnos até a confirmação do chamado, com motivo e relato escritos. */
    private fun abrirOcorrenciaEEnviar() {
        montar(inicio = Rotas.MEUS_TURNOS)
        rule.onNodeWithContentDescription("Pedir ajuda com o turno em Bar do Zé").performScrollTo().performClick()
        rule.onNodeWithText(MotivoOcorrencia.ATRASO_OU_IMPREVISTO.descricao).performClick()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput(relatoDeTeste)
        rule.onNodeWithText("Enviar").performClick()
    }

    @Test
    fun `de Meus turnos a profissional chega ao relato de ocorrencia e envia o chamado do turno`() {
        montar(inicio = Rotas.MEUS_TURNOS)

        rule.onNodeWithContentDescription("Pedir ajuda com o turno em Bar do Zé").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(Rotas.OCORRENCIA, rotaAtual())
            assertEquals("turno-7", nav.currentBackStackEntry?.arguments?.getString("turnoId"))
        }
        rule.onNodeWithText(MotivoOcorrencia.ATRASO_OU_IMPREVISTO.descricao).performClick()
        rule.onNodeWithText("Enviar").performClick()
        rule.runOnIdle { assertEquals(listOf("turno-7" to "atraso"), ocorrenciasAbertas) }
    }

    @Test
    fun `o e-mail de suporte sai com o relato, o motivo, o turno e o protocolo no corpo`() {
        abrirOcorrenciaEEnviar()

        rule.onNodeWithText(TextosOcorrencia.ABRIR_EMAIL).performClick()

        rule.runOnIdle {
            val email = intents.single { it.action == Intent.ACTION_SENDTO }
            assertEquals("mailto:", email.data.toString().substringBefore(":") + ":")
            assertEquals(listOf("suporte@frilabr.com"), email.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
            assertTrue(email.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().contains("6F1C2A4E"))
            val corpo = email.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            assertTrue("o relato precisa estar no corpo: $corpo", corpo.contains(relatoDeTeste))
            assertTrue(corpo.contains(MotivoOcorrencia.ATRASO_OU_IMPREVISTO.descricao))
            assertTrue(corpo.contains("turno-7"))
            assertTrue(corpo.contains("6F1C2A4E"))
            assertNull("a tela não promete mais anexo: não vai EXTRA_STREAM", email.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
        }
    }

    @Test
    fun `sem app de e-mail a tela avisa, mostra o relato para copiar e deixa tentar de novo`() {
        abrirOcorrenciaEEnviar()
        semAppDeEmail = true

        rule.onNodeWithText(TextosOcorrencia.ABRIR_EMAIL).performClick()

        rule.onNodeWithText(TextosOcorrencia.FALHA_AO_ABRIR_EMAIL.format("suporte@frilabr.com", "6F1C2A4E")).assertExists()
        rule.onNodeWithText(relatoDeTeste).assertExists()
        rule.runOnIdle { assertTrue(intents.none { it.action == Intent.ACTION_SENDTO }) }

        semAppDeEmail = false
        rule.onNodeWithText(TextosOcorrencia.ABRIR_EMAIL).performClick()
        rule.runOnIdle { assertEquals(1, intents.count { it.action == Intent.ACTION_SENDTO }) }
    }

    @Test
    fun `a tela de ocorrencia nao promete anexar foto`() {
        montar(inicio = Rotas.ocorrencia("turno-7"))

        rule.onNodeWithText("Anexar foto").assertDoesNotExist()
        rule.onNodeWithText("Foto anexada").assertDoesNotExist()
    }

    @Test
    fun excluirContaNoPerfilAbreATelaDedicadaEmVezDoDialogo() {
        montar(inicio = Rotas.PERFIL)

        rule.onNodeWithText("Excluir conta").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(Rotas.EXCLUSAO_DE_CONTA, rotaAtual()) }
        rule.onNodeWithText(TextosExclusaoDeConta.AVISO).assertExists()
    }

    @Test
    fun exclusaoConfirmadaLimpaASessaoEVaiParaAEntradaSemVoltar() {
        montar(inicio = Rotas.EXCLUSAO_DE_CONTA)

        rule.onNodeWithText(TextosExclusaoDeConta.CONFIRMACAO_CHECK).performClick()
        rule.onNodeWithText(TextosExclusaoDeConta.BOTAO_EXCLUIR).performScrollTo().performClick()
        rule.onNodeWithText(TextosExclusaoDeConta.DIALOGO_CONFIRMAR).performClick()

        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(1, exclusoes)
            verify(exactly = 1) { sessao.limparSessao() }
            assertEquals(Rotas.CONTA_EXCLUIDA, rotaAtual())
            assertNull("a exclusão não deixa tela autenticada para voltar", nav.previousBackStackEntry)
        }
        rule.onNodeWithText(TextosExclusaoDeConta.concluidaResumo(0)).assertExists()
        rule.onNodeWithText(TextosExclusaoDeConta.CONCLUIDA_VOLTAR).performClick()
        rule.runOnIdle {
            assertEquals(Rotas.ENTRADA, rotaAtual())
            assertNull(nav.previousBackStackEntry)
        }
    }

    @Test
    fun perfilDeQuemAdministraUmaCasaMostraAEquipeEAbreComOIdDaCasa() {
        montar(servicoMembros = membros("casa-1", "casa-2"), inicio = Rotas.PERFIL)

        rule.waitUntil(5_000) { rule.onAllNodesWithTag("perfil-equipe").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("perfil-equipe").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(Rotas.EQUIPE, rotaAtual())
            assertEquals("casa-1", nav.currentBackStackEntry?.arguments?.getString("estabelecimentoId"))
        }
        rule.waitUntil(5_000) { equipesPedidas.isNotEmpty() }
        assertEquals(listOf("casa-1"), equipesPedidas)
        rule.onNodeWithText(TextosEquipe.VAZIO_TITULO).assertExists()
    }

    @Test
    fun perfilDeProfissionalOuSemServicoNaoMostraAEquipe() {
        montar(servicoMembros = profissional(), inicio = Rotas.PERFIL)
        rule.waitForIdle()
        rule.onAllNodesWithTag("perfil-equipe").assertCountEquals(0)
    }

    @Test
    fun perfilSemServicoDeMembrosNaoMostraAEquipe() {
        montar(servicoMembros = null, inicio = Rotas.PERFIL)
        rule.waitForIdle()
        rule.onAllNodesWithTag("perfil-equipe").assertCountEquals(0)
    }

    @Test
    fun rotaDeDenunciaLevaAlvoTurnoEChamadaAoViewModelEEnviaOCorpoCerto() {
        montar(inicio = Rotas.denuncia(TipoDeAlvo.ESTABELECIMENTO, "est-9", turnoId = "turno-3", chamadaId = "chamada-4"))

        rule.onNodeWithText(TextosSuporte.ASSOCIADA_AO_TURNO).performScrollTo().assertExists()
        rule.onNodeWithText(TextosSuporte.ASSOCIADA_A_CHAMADA).performScrollTo().assertExists()
        rule.onNodeWithText(TextosSuporte.nome(br.com.frila.core.dominio.modelo.MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Relato com mais de dez caracteres.")
        rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

        rule.runOnIdle {
            val corpo = denuncias.single()
            assertEquals("estabelecimento", corpo.alvoTipo)
            assertEquals("est-9", corpo.alvoId)
            assertEquals("turno-3", corpo.turnoId)
            assertEquals("chamada-4", corpo.chamadaId)
        }
        rule.onNodeWithText(TextosSuporte.ENVIADA).assertExists()
    }

    @Test
    fun denunciaSemAssociacaoNaoMostraAvisoENaoManda() {
        montar(inicio = Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "prof-1"))

        rule.onNodeWithText(TextosSuporte.ASSOCIADA_AO_TURNO).assertDoesNotExist()
        rule.onNodeWithText(TextosSuporte.ASSOCIADA_A_CHAMADA).assertDoesNotExist()
        rule.onNodeWithText(TextosSuporte.nome(br.com.frila.core.dominio.modelo.MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Relato com mais de dez caracteres.")
        rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

        rule.runOnIdle {
            assertEquals("profissional", denuncias.single().alvoTipo)
            assertNull(denuncias.single().turnoId)
            assertNull(denuncias.single().chamadaId)
        }
    }

    @Test
    fun rotaDeDenunciaComFotoOfereceAFotoEMandaOMidiaIdQuandoLigada() {
        montar(inicio = Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "prof-1", fotoId = "foto-7"))

        rule.onNodeWithTag("denuncia-sobre-a-foto").performScrollTo().performClick()
        rule.onNodeWithText(TextosSuporte.nome(br.com.frila.core.dominio.modelo.MotivoDenuncia.ASSEDIO)).performScrollTo().performClick()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Relato com mais de dez caracteres.")
        rule.onNodeWithText(TextosSuporte.ENVIAR).performClick()

        rule.runOnIdle { assertEquals("foto-7", denuncias.single().midiaId) }
    }

    @Test
    fun rotaDeDenunciaSemFotoNaoOfereceAFoto() {
        montar(inicio = Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "prof-1"))

        rule.onNodeWithText(TextosSuporte.ENVIAR).assertExists()
        rule.onNodeWithTag("denuncia-sobre-a-foto").assertDoesNotExist()
    }

    @Test
    fun denunciaComTipoDeAlvoForaDoContratoVoltaSemMontarATela() {
        montar(inicio = "denuncia/invalido/abc")

        rule.waitForIdle()
        rule.runOnIdle { assertEquals(Rotas.ENTRADA, rotaAtual()) }
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertDoesNotExist()
    }

    @Test
    fun ligarParaEmergenciaDaDenunciaAbreODiscadorComONumero() {
        montar(inicio = Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "prof-1"))

        rule.onNodeWithText(TextosSuporte.LIGAR_190).performClick()

        rule.runOnIdle {
            val discagem = intents.single { it.action == Intent.ACTION_DIAL }
            assertEquals("tel:190", discagem.data.toString())
        }
    }

    @Test
    fun contaSuspensaPermiteExportarMeusDadosSemSairDaTela() {
        coEvery { servicoConta.exportarMeusDados() } throws ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x")
        montar(inicio = Rotas.contaSuspensa())

        val exportar = rule.onNodeWithText("Exportar meus dados").performScrollTo()
        exportar.assertIsEnabled()
        coVerify(exactly = 0) { servicoConta.exportarMeusDados() }
        exportar.performClick()

        rule.onNodeWithText("Sem conexão. Verifique sua internet e tente novamente.").assertExists()
        coVerify(exactly = 1) { servicoConta.exportarMeusDados() }
        rule.onNodeWithText(TextosContaSuspensa.TITULO).assertExists()
    }

    @Test
    fun contaSuspensaMostraMotivoEDataLidosDoServidorEOSuporteAbreOEmail() {
        situacaoDaConta = SituacaoDaContaDto(estado = "suspensa", suspensao = SuspensaoDaContaDto(motivo = "Assédio confirmado", desde = "2026-11-09T15:00:00Z"))
        montar(inicio = Rotas.contaSuspensa())

        rule.onNodeWithText(TextosContaSuspensa.TITULO).assertExists()
        rule.onNodeWithText("Assédio confirmado").assertExists()
        rule.onNodeWithText("09/11/2026").assertExists()
        rule.onNodeWithText(TextosContaSuspensa.BOTAO_SUPORTE).performScrollTo().performClick()

        rule.runOnIdle {
            val email = intents.single { it.action == Intent.ACTION_SENDTO }
            assertEquals("mailto:suporte@frilabr.com", email.data.toString())
        }
    }

    @Test
    fun ligarDaDenunciaSemDiscadorAvisaComONumeroParaCopiar() {
        semDiscador = true
        montar(inicio = Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "prof-1"))

        rule.onNodeWithText(TextosSuporte.LIGAR_190).performClick()

        rule.onNodeWithText(AvisoDeAberturaExterna.semTelefone("190").mensagem).assertExists()
        rule.onNodeWithTag("aviso-abertura-externa-endereco").assertTextEquals("190")
        rule.runOnIdle { assertTrue(intents.none { it.action == Intent.ACTION_DIAL }) }
    }

    @Test
    fun contaSuspensaSemAppDeEmailAvisaComOEnderecoDoSuporte() {
        semAppDeEmail = true
        montar(inicio = Rotas.contaSuspensa())

        rule.onNodeWithText(TextosContaSuspensa.BOTAO_SUPORTE).performScrollTo().performClick()

        rule.onNodeWithText(AvisoDeAberturaExterna.semEmail("suporte@frilabr.com").mensagem).assertExists()
        rule.onNodeWithTag("aviso-abertura-externa-endereco").assertTextEquals("suporte@frilabr.com")
    }

    @Test
    fun contaSuspensaSemSuspensaoNaSituacaoAbreSemSecaoDeMotivo() {
        situacaoDaConta = SituacaoDaContaDto(estado = "suspensa")
        montar(inicio = Rotas.contaSuspensa())

        rule.onNodeWithText(TextosContaSuspensa.TITULO).assertExists()
        rule.onNodeWithText(TextosContaSuspensa.SECAO_MOTIVO).assertDoesNotExist()
    }

    @Test
    fun sairDaContaSuspensaLimpaASessaoEVaiParaAEntrada() {
        montar(inicio = Rotas.contaSuspensa())

        rule.onNodeWithText(TextosContaSuspensa.BOTAO_SAIR).performScrollTo().performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()

        rule.runOnIdle {
            verify(exactly = 1) { sessao.limparSessao() }
            assertEquals(Rotas.ENTRADA, rotaAtual())
        }
    }

    @Test
    fun construtoresDeRotaCodificamOsParametros() {
        assertEquals("conta_suspensa", Rotas.contaSuspensa())
        assertEquals("conta_suspensa?motivo=Ass%C3%A9dio%20e%20mais&desde=09%2F11%2F2026", Rotas.contaSuspensa("Assédio e mais", "09/11/2026"))
        assertEquals("denuncia/profissional/p1", Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "p1"))
        assertEquals("denuncia/estabelecimento/e1?turnoId=t1&chamadaId=c1", Rotas.denuncia(TipoDeAlvo.ESTABELECIMENTO, "e1", "t1", "c1"))
        assertEquals("denuncia/profissional/p1?chamadaId=c1", Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "p1", chamadaId = "c1"))
        assertEquals("denuncia/profissional/p1?fotoId=f%2F1", Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, "p1", fotoId = "f/1"))
        assertEquals("denuncia/estabelecimento/e1?vagaId=v%2F1", Rotas.denuncia(TipoDeAlvo.ESTABELECIMENTO, "e1", vagaId = "v/1"))
        assertEquals("equipe/casa-1", Rotas.equipe("casa-1"))
        assertTrue(Rotas.EXCLUSAO_DE_CONTA.isNotEmpty())
    }
}
