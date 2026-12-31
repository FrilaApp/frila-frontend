package br.com.frila.app

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.rede.AdministracaoTransferidaDto
import br.com.frila.core.rede.ConviteMembroDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDaContaDto
import br.com.frila.core.rede.MembroAdicionadoDto
import br.com.frila.core.rede.MembroDoEstabelecimentoDto
import br.com.frila.core.rede.MembroRemovidoDto
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.app.falhas.GerenciadorConsentimentoCrashlytics
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.conta.ContaSuspensaViewModel
import br.com.frila.feature.conta.EstadoContaSuspensa
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.cadastro.EstadoCadastro
import br.com.frila.feature.entrada.cadastro.PerfilDaConta
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.entrada.senha.DefinirSenhaViewModel
import br.com.frila.feature.entrada.senha.EstadoDefinirSenha
import br.com.frila.feature.estabelecimento.CadastroEstabelecimentoViewModel
import br.com.frila.feature.estabelecimento.EstadoCadastroEstabelecimento
import br.com.frila.feature.perfil.EstadoFuncoesEHorarios
import br.com.frila.feature.perfil.FuncoesEHorariosViewModel
import br.com.frila.feature.equipe.casa.EquipeDaCasaViewModel
import br.com.frila.feature.equipe.casa.TenhoUmConviteViewModel
import br.com.frila.feature.equipe.casa.TextosEquipeDaCasa
import br.com.frila.feature.equipe.casa.TrocarDeCasaViewModel
import br.com.frila.feature.perfil.EnderecosOficiais
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import io.mockk.coEvery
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Pedido 18-02: equipe da casa, "Tenho um convite" e trocar de casa no grafo. As linhas do Perfil só aparecem para quem
 * pode usá-las (a equipe é do administrador), o link do convite sai pela folha do sistema e aceitar um convite abre a casa.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppNavegacaoEquipeDaCasaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
    private val token = "ef".repeat(32)
    private val remocoes = mutableListOf<String>()
    private val aceitos = mutableListOf<String>()
    private val vagasAbertasDe = mutableListOf<String>()
    // Sem sessão guardada: o grafo abre na Entrada, como nos outros testes; o aviso de sessão encerrada vale por isso.
    private val autenticado = false
    private val encerramentos = MutableStateFlow(0)
    private val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
        every { estaAutenticado() } answers { autenticado }
        every { isBiometriaAtivada() } returns false
    }
    private var papelAoAceitar = "operador"

    private fun casa(id: String, papel: String = "administrador") = EstabelecimentoDaContaDto(id = id, nome = "Casa $id", papel = papel)

    private fun membrosDe(vararg casas: EstabelecimentoDaContaDto): ServicoMembros = mockk {
        coEvery { listarMeusEstabelecimentos() } returns casas.toList()
    }

    private fun montar(
        servicoMembros: ServicoMembros?,
        inicio: String,
        linkDeConvite: MutableStateFlow<String?>? = null,
        avaliadorDeDestino: AvaliadorDeDestino? = null,
        definirSenhaEstado: MutableStateFlow<EstadoDefinirSenha>? = null,
        cadastroEstado: MutableStateFlow<EstadoCadastro>? = null,
        gerenciadorConsentimento: GerenciadorConsentimentoCrashlytics? = null,
        aceitarConviteCustom: (suspend (String) -> MembroAdicionadoDto)? = null,
    ) {
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val perfil = mockk<PerfilViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO)) }
        val definirSenha = mockk<DefinirSenhaViewModel>(relaxed = true) {
            every { estado } returns (definirSenhaEstado ?: MutableStateFlow(EstadoDefinirSenha()))
        }
        val cadastro = mockk<CadastroViewModel>(relaxed = true) {
            every { estado } returns (cadastroEstado ?: MutableStateFlow(EstadoCadastro()))
        }
        val cadastroEstabelecimento = mockk<CadastroEstabelecimentoViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoCadastroEstabelecimento())
        }
        val funcoesEHorarios = mockk<FuncoesEHorariosViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFuncoesEHorarios())
        }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed())
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        gerenciadorConsentimento?.let { g -> single<GerenciadorConsentimentoCrashlytics> { g } }
                        viewModel { entrada }
                        viewModel { perfil }
                        viewModel { definirSenha }
                        viewModel { cadastro }
                        viewModel { cadastroEstabelecimento }
                        viewModel { funcoesEHorarios }
                        viewModel { feed }
                        viewModel { mockk<ContaSuspensaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoContaSuspensa()) } }
                        viewModel { (estabelecimentoId: String, papel: PapelMembro?) ->
                            EquipeDaCasaViewModel(
                                estabelecimentoId = estabelecimentoId,
                                papel = papel,
                                listar = {
                                    listOf(
                                        MembroDoEstabelecimentoDto("m-ana", "Ana Souza", "administrador", "2026-10-01T12:00:00Z", true),
                                        MembroDoEstabelecimentoDto("m-beto", "Beto Lima", "operador", "2026-11-02T09:30:00Z", false),
                                    )
                                },
                                convidar = { id, email, p -> ConviteMembroDto("c1", token, "2026-11-25T15:00:00Z", id, email, p) },
                                remover = { id, membro -> remocoes += membro; MembroRemovidoDto("membro_removido", true, id, membro) },
                                transferir = { id, novo -> AdministracaoTransferidaDto("administracao_transferida", id, novo, null, "administrador") },
                                montarLink = EnderecosOficiais.padrao::linkDoConvite,
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel {
                            TenhoUmConviteViewModel(
                                aceitar = {
                                    aceitos += it
                                    aceitarConviteCustom?.invoke(it)
                                        ?: MembroAdicionadoDto("membro_adicionado", "m1", "casa-nova", "u1", papelAoAceitar)
                                },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel {
                            TrocarDeCasaViewModel(
                                listar = { listOf(casa("casa-1"), casa("casa-2", "operador")) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { (estabelecimentoId: String, nome: String?, recemPublicadaId: String?) ->
                            vagasAbertasDe += estabelecimentoId
                            MinhasVagasViewModel(
                                estabelecimentoId = estabelecimentoId,
                                nomeEstabelecimento = nome,
                                vagaRecemPublicadaId = recemPublicadaId,
                                buscarPainel = { id, _, _ -> Result.success(PainelDto(id, emptyList(), emptyList())) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                    },
                )
            }) {
                backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    biometriaHabilitada = true,
                    servicoMembros = servicoMembros,
                    avaliadorDeDestino = avaliadorDeDestino,
                    encerramentosDaSessao = encerramentos,
                    linkDeConvite = linkDeConvite,
                    aoConsumirLinkDeConvite = { linkDeConvite?.value = null },
                )
            }
        }
        if (inicio != Rotas.ABERTURA) {
            rule.runOnIdle { nav.navigate(inicio) }
        }
    }

    private fun esperarTag(tag: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun esperarTexto(texto: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty() }
    }

    // ---- Linhas do Perfil ----

    @Test
    fun administradorDeUmaCasaVeEquipeEConviteMasNaoTrocarDeCasa() {
        montar(membrosDe(casa("casa-1")), Rotas.PERFIL)

        esperarTag(ENTRADA_EQUIPE_DA_CASA)
        rule.onNodeWithTag(ENTRADA_TENHO_UM_CONVITE).assertExists()
        rule.onAllNodesWithTag(ENTRADA_TROCAR_DE_CASA).assertCountEquals(0)
    }

    @Test
    fun operadorNaoVeAEquipeDaCasaMasVeOConvite() {
        montar(membrosDe(casa("casa-1", "operador")), Rotas.PERFIL)

        esperarTag(ENTRADA_TENHO_UM_CONVITE)
        rule.onAllNodesWithTag(ENTRADA_EQUIPE_DA_CASA).assertCountEquals(0)
    }

    @Test
    fun quemTemDuasCasasVeTrocarDeCasa() {
        montar(membrosDe(casa("casa-1"), casa("casa-2", "operador")), Rotas.PERFIL)

        esperarTag(ENTRADA_TROCAR_DE_CASA)
    }

    @Test
    fun contratanteSemCasaVeSoOConvite() {
        montar(membrosDe(), Rotas.PERFIL)

        esperarTag(ENTRADA_TENHO_UM_CONVITE)
        rule.onAllNodesWithTag(ENTRADA_EQUIPE_DA_CASA).assertCountEquals(0)
        rule.onAllNodesWithTag(ENTRADA_TROCAR_DE_CASA).assertCountEquals(0)
    }

    @Test
    fun profissionalNaoVeNenhumaDasTres() {
        val profissional = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } throws ErroDaApi(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel", null, "x")
        }
        montar(profissional, Rotas.PERFIL)
        rule.waitForIdle()

        rule.onAllNodesWithTag(ENTRADA_EQUIPE_DA_CASA).assertCountEquals(0)
        rule.onAllNodesWithTag(ENTRADA_TENHO_UM_CONVITE).assertCountEquals(0)
        rule.onAllNodesWithTag(ENTRADA_TROCAR_DE_CASA).assertCountEquals(0)
    }

    // ---- Equipe da casa ----

    @Test
    fun linhaDaEquipeAbreARotaDaCasaEMostraAListaParaOAdministrador() {
        montar(membrosDe(casa("casa-1")), Rotas.PERFIL)
        esperarTag(ENTRADA_EQUIPE_DA_CASA)

        rule.onNodeWithTag(ENTRADA_EQUIPE_DA_CASA).performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(Rotas.EQUIPE_DA_CASA, nav.currentDestination?.route)
            assertEquals("casa-1", nav.currentBackStackEntry?.arguments?.getString("estabelecimentoId"))
        }
        esperarTexto("Beto Lima")
        rule.onNodeWithText("Casa casa-1").assertExists()
    }

    @Test
    fun operadorQueChegaARotaDaEquipeVeSoOAvisoSemBotao() {
        montar(membrosDe(casa("casa-1", "operador")), Rotas.equipeDaCasa("casa-1"))

        esperarTexto(TextosEquipeDaCasa.SO_ADMINISTRADOR)
        rule.onAllNodesWithText(TextosEquipeDaCasa.GERAR_CONVITE).assertCountEquals(0)
        rule.onAllNodesWithText("Beto Lima").assertCountEquals(0)
    }

    @Test
    fun casaQueAContaNaoTemMostraOMotivoESemTentarNovamente() {
        montar(membrosDe(casa("casa-1")), Rotas.equipeDaCasa("casa-9"))

        esperarTexto(TextosEquipeDaCasa.ROTA_NAO_E_MEMBRO)
        rule.onAllNodesWithText("Tentar novamente").assertCountEquals(0)
    }

    @Test
    fun falhaDeCargaOferecaTentarNovamente() {
        var chamadas = 0
        val membros = mockk<ServicoMembros> {
            coEvery { listarMeusEstabelecimentos() } answers { if (++chamadas == 1) throw IllegalStateException("corpo não é JSON") else listOf(casa("casa-1")) }
        }
        montar(membros, Rotas.equipeDaCasa("casa-1"))

        esperarTexto(TextosEquipeDaCasa.ROTA_FALHA)
        rule.onAllNodesWithText("Tentar novamente")[0].performClick()

        esperarTexto("Beto Lima")
        assertEquals(2, chamadas)
    }

    @Test
    fun conviteGeradoSaiPelaFolhaDeCompartilharDoSistemaComOLinkDaWeb() {
        montar(membrosDe(casa("casa-1")), Rotas.equipeDaCasa("casa-1"))
        esperarTexto(TextosEquipeDaCasa.GERAR_CONVITE)

        rule.onNodeWithText(TextosEquipeDaCasa.EMAIL).performTextInput("novo@bar.com")
        rule.onNodeWithText(TextosEquipeDaCasa.GERAR_CONVITE).performScrollTo().performClick()
        rule.onNodeWithText(TextosEquipeDaCasa.COMPARTILHAR).performScrollTo().performClick()

        val aberta = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, aberta.action)
        @Suppress("DEPRECATION")
        val envio = aberta.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, envio.action)
        assertEquals("text/plain", envio.type)
        val link = "https://frilabr.com/app/convite#$token"
        val esperado =
            "Casa casa-1 convidou você para a equipe da casa no Frila, como operador. " +
                "Para aceitar, abra o link abaixo e entre no Frila com o e-mail novo@bar.com. " +
                "O convite vale uma vez, até 25/11 às 12:00. " +
                "O Frila guarda seu e-mail só para conferir este convite e o apaga em até 30 dias depois de ele vencer ou ser aceito. " +
                "Política de Privacidade: https://frilabr.com/privacidade\n" +
                link
        assertEquals(esperado, envio.getStringExtra(Intent.EXTRA_TEXT))
    }

    // ---- Tenho um convite ----

    @Test
    fun linhaDoConviteAbreATelaEAceitarLevaAOVagasDaNovaCasa() {
        montar(membrosDe(), Rotas.PERFIL)
        esperarTag(ENTRADA_TENHO_UM_CONVITE)
        rule.onNodeWithTag(ENTRADA_TENHO_UM_CONVITE).performScrollTo().performClick()

        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_CAMPO).performTextInput("https://frilabr.com/app/convite#$token")
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ABRIR_CASA)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ABRIR_CASA).performClick()

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        rule.runOnIdle {
            assertEquals(listOf(token), aceitos)
            assertEquals("casa-nova", nav.currentBackStackEntry?.arguments?.getString("estabelecimentoId"))
            assertEquals(listOf("casa-nova"), vagasAbertasDe)
            // A tela de convite e o perfil que a abriu saem da pilha: voltar não reabre o convite já aceito.
            assertTrue(nav.currentBackStack.value.none { it.destination.route == Rotas.TENHO_UM_CONVITE })
        }
    }

    @Test
    fun linkDeConviteInicialAbreTenhoUmConvitePrePreenchidoSemAutoAceitar() {
        every { sessao.estaAutenticado() } returns true
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(link).assertIsDisplayed()
        // Nunca aceita automaticamente ao abrir pelo link: exige clique explícito.
        assertEquals(emptyList<String>(), aceitos)
        assertEquals(null, fluxoConvite.value)

        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ABRIR_CASA)
        assertEquals(listOf(token), aceitos)
    }

    @Test
    fun linkDeConviteComAppAbertoAbreTenhoUmConviteEPreencheSemAutoAceitar() {
        every { sessao.estaAutenticado() } returns true
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(null)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        fluxoConvite.value = link

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(link).assertIsDisplayed()
        assertEquals(emptyList<String>(), aceitos)
        assertEquals(null, fluxoConvite.value)
    }

    @Test
    fun linkDeConviteAguardaAutenticacaoNoColdStartDeslogadoERetomaAposLoginDeContratante() {
        var autenticado = false
        every { sessao.estaAutenticado() } answers { autenticado }
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ENTRADA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitForIdle()
        // Deslogado na entrada: não fura autenticação e mantém o convite pendente em memória.
        assertEquals(Rotas.ENTRADA, nav.currentDestination?.route)
        assertEquals(link, fluxoConvite.value)
        assertEquals(emptyList<String>(), aceitos)

        // Após autenticar, a abertura habilita a sessão/perfil de contratante e retoma o convite sem auto-aceitar.
        autenticado = true
        rule.runOnIdle { nav.navigate(Rotas.ABERTURA) { popUpTo(0) { inclusive = true } } }

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(link).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(emptyList<String>(), aceitos)
    }

    @Test
    fun logoutLimpaConvitePendenteSemAtravessarTrocaDeConta() {
        var autenticado = true
        every { sessao.estaAutenticado() } answers { autenticado }
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(null)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        // Sessão encerrada limpa pendência antes de ir para Entrada; novo login não herda o convite anterior.
        fluxoConvite.value = link
        autenticado = false
        encerramentos.value += 1

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.ENTRADA }
        rule.runOnIdle {
            assertEquals(null, fluxoConvite.value)
            assertEquals(emptyList<String>(), aceitos)
        }
    }

    @Test
    fun linkDeConviteDescartadoQuandoContaSuspensa() {
        every { sessao.estaAutenticado() } returns true
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.ContaSuspensa,
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitUntil(5_000) { fluxoConvite.value == null }
        rule.runOnIdle {
            assertEquals(Rotas.CONTA_SUSPENSA, nav.currentDestination?.route)
            assertEquals(emptyList<String>(), aceitos)
        }
    }

    @Test
    fun linkDeConviteSobreviveDefinirSenhaEConsentimentoAutenticadosAntesDeAbertura() {
        var autenticado = false
        every { sessao.estaAutenticado() } answers { autenticado }
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val definirSenhaEstado = MutableStateFlow(EstadoDefinirSenha())
        val consentimento = object : GerenciadorConsentimentoCrashlytics {
            var precisa = true
            override val recursoHabilitado: Boolean = true
            override fun coletaAtiva(): Boolean = false
            override fun precisaPerguntar(): Boolean = precisa
            override fun definirConsentimento(concedido: Boolean) {
                precisa = false
            }
        }
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ENTRADA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            definirSenhaEstado = definirSenhaEstado,
            gerenciadorConsentimento = consentimento,
        )

        rule.waitForIdle()
        assertEquals(link, fluxoConvite.value)

        // Sessão já autenticada entrando em DEFINIR_SENHA: convite pendente sobrevive.
        autenticado = true
        rule.runOnIdle {
            nav.navigate(Rotas.definirSenha(origem = "pendente", manterDispositivoAtual = true)) {
                popUpTo(Rotas.ENTRADA) { inclusive = true }
            }
        }
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.DEFINIR_SENHA }
        assertEquals(link, fluxoConvite.value)

        // Conclusão real de DefinirSenha navega para CONSENTIMENTO_FALHAS (autenticado): convite sobrevive.
        definirSenhaEstado.value = EstadoDefinirSenha(concluido = true)
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.CONSENTIMENTO_FALHAS }
        assertEquals(link, fluxoConvite.value)

        // Consentimento real navega para ABERTURA -> MINHAS_VAGAS -> retoma TENHO_UM_CONVITE sem auto-aceitar.
        rule.onNodeWithTag("botao-permitir-envio").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(link).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(emptyList<String>(), aceitos)
    }

    @Test
    fun linkDeConviteDescartadoEmRotaTerminalContaExcluida() {
        every { sessao.estaAutenticado() } returns false
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)

        montar(
            servicoMembros = membrosDe(),
            inicio = Rotas.contaExcluida(0),
            linkDeConvite = fluxoConvite,
        )

        rule.waitUntil(5_000) { fluxoConvite.value == null }
        rule.runOnIdle {
            assertEquals(Rotas.CONTA_EXCLUIDA, nav.currentDestination?.route)
            assertEquals(emptyList<String>(), aceitos)
        }
    }

    @Test
    fun segundoLinkNaTelaAbertaPreservaAceiteEmVooEPreencheNovoConviteAposConclusao() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "ab".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        val liberacaoPrimeiro = kotlinx.coroutines.CompletableDeferred<MembroAdicionadoDto>()
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            aceitarConviteCustom = { t ->
                if (t == token) liberacaoPrimeiro.await()
                else MembroAdicionadoDto("membro_adicionado", "m2", "casa-2", "u1", papelAoAceitar)
            },
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITANDO)

        // Segundo link chega durante aceite em voo: preserva o primeiro aceite em andamento e retém link2 em memória até aplicar.
        fluxoConvite.value = link2
        rule.waitForIdle()
        assertEquals(link2, fluxoConvite.value)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITANDO).assertIsDisplayed()
        assertEquals(listOf(token), aceitos)

        // Quando o primeiro aceite conclui, o segundo link aparece explicitamente preenchido sem auto-aceitar e só então é consumido.
        liberacaoPrimeiro.complete(MembroAdicionadoDto("membro_adicionado", "m1", "casa-1", "u1", papelAoAceitar))
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(link2).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(listOf(token), aceitos)

        // Aceite explícito do segundo convite na mesma tela funciona.
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ABRIR_CASA)
        assertEquals(listOf(token, token2), aceitos)
    }

    @Test
    fun segundoLinkAposSucessoNaMesmaTelaAbreNovoFormularioSemAutoAceitar() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "cd".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ABRIR_CASA)
        assertEquals(listOf(token), aceitos)

        // Novo link chega com a tela mostrando sucesso do primeiro: preenche novo convite sem auto-aceitar.
        fluxoConvite.value = link2
        rule.waitUntil(5_000) { fluxoConvite.value == null }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(link2).assertIsDisplayed()
        assertEquals(listOf(token), aceitos)

        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ABRIR_CASA)
        assertEquals(listOf(token, token2), aceitos)
    }

    @Test
    fun linkDeConviteAguardaCadastroEAbreParaContratanteSemCasa() {
        every { sessao.estaAutenticado() } returns true
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val cadastroEstado = MutableStateFlow(EstadoCadastro())
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Cadastro,
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            cadastroEstado = cadastroEstado,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.CADASTRO }
        assertEquals(link, fluxoConvite.value)

        // Ao concluir CADASTRO como contratante sem casa, retoma o link em TENHO_UM_CONVITE sem auto-aceitar.
        cadastroEstado.value = EstadoCadastro(perfil = PerfilDaConta.CONTRATANTE, concluido = true)
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_EXPLICACAO)
        rule.onNodeWithText(link).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(emptyList<String>(), aceitos)
    }

    @Test
    fun linkDeConviteAguardaCadastroEDescartaParaProfissional() {
        every { sessao.estaAutenticado() } returns true
        val link = "https://frilabr.com/app/convite#$token"
        val fluxoConvite = MutableStateFlow<String?>(link)
        val cadastroEstado = MutableStateFlow(EstadoCadastro())
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Cadastro,
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            cadastroEstado = cadastroEstado,
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.CADASTRO }
        assertEquals(link, fluxoConvite.value)

        // Ao concluir CADASTRO como profissional, vai para CRIAR_PERFIL e descarta o convite pendente.
        cadastroEstado.value = EstadoCadastro(perfil = PerfilDaConta.PROFISSIONAL, concluido = true)
        rule.waitUntil(5_000) { fluxoConvite.value == null }
        rule.runOnIdle {
            assertEquals(Rotas.CRIAR_PERFIL, nav.currentDestination?.route)
            assertEquals(emptyList<String>(), aceitos)
        }
    }

    @Test
    fun segundoLinkNaoApagaResultadoIncertoDoPrimeiroAceiteEMantemPendenteAteAcaoExplicita() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "de".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        var tentativasPrimeiro = 0
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            aceitarConviteCustom = { t ->
                if (t == token && ++tentativasPrimeiro == 1) {
                    throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout")
                }
                MembroAdicionadoDto("membro_adicionado", "m1", "casa-1", "u1", papelAoAceitar)
            },
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_INCERTO)
        assertEquals(listOf(token), aceitos)

        // Novo link chega com resultado incerto visível: preserva a mensagem, retém link2 em memória e NÃO repete RPC automaticamente.
        fluxoConvite.value = link2
        rule.waitForIdle()
        assertEquals(link2, fluxoConvite.value)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_INCERTO).assertIsDisplayed()
        rule.onNodeWithText(link1).assertIsDisplayed()
        assertEquals(listOf(token), aceitos)

        // Ação explícita do usuário no fluxo existente (tentar novamente o 1º): ao concluir sem erro, o 2º link é preenchido e consumido sem auto-aceitar.
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(link2)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(listOf(token, token), aceitos)
    }

    @Test
    fun segundaPendenciaSobreviveRecriacaoDaComposicaoDuranteAceiteEmVooESoConsomeAoAplicar() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "fa".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        val liberacaoPrimeiro = kotlinx.coroutines.CompletableDeferred<MembroAdicionadoDto>()
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )
        // Simula o ViewModel retido pela Activity/NavBackStackEntry entre recriações por configuração.
        val vmConviteRetido = TenhoUmConviteViewModel(
            aceitar = { t ->
                aceitos += t
                if (t == token) liberacaoPrimeiro.await()
                else MembroAdicionadoDto("membro_adicionado", "m2", "casa-2", "u1", papelAoAceitar)
            },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val perfil = mockk<PerfilViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO)) }
        val geracao = MutableStateFlow(0)

        rule.setContent {
            val ciclo by geracao.collectAsState()
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        viewModel { entrada }
                        viewModel { perfil }
                        viewModel { vmConviteRetido }
                        viewModel { (estabelecimentoId: String, nome: String?, recemPublicadaId: String?) ->
                            MinhasVagasViewModel(
                                estabelecimentoId = estabelecimentoId,
                                nomeEstabelecimento = nome,
                                vagaRecemPublicadaId = recemPublicadaId,
                                buscarPainel = { id, _, _ -> Result.success(PainelDto(id, emptyList(), emptyList())) },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                    },
                )
            }) {
                androidx.compose.runtime.key(ciclo) {
                    nav = rememberNavController()
                    AppNavegacao(
                        armazenamentoDeSessao = sessao,
                        monitorDeConectividade = MonitorDeConectividadeFalso(),
                        navController = nav,
                        biometriaHabilitada = true,
                        servicoMembros = membrosDe(casa("casa-1")),
                        avaliadorDeDestino = avaliador,
                        encerramentosDaSessao = encerramentos,
                        linkDeConvite = fluxoConvite,
                        aoConsumirLinkDeConvite = { fluxoConvite.value = null },
                    )
                }
            }
        }

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        assertEquals(null, fluxoConvite.value)

        // Inicia aceite do 1º convite (em voo) e recebe 2º link.
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITANDO)
        fluxoConvite.value = link2
        rule.waitForIdle()
        assertEquals(link2, fluxoConvite.value)

        // Simula recriação da árvore de composição (como mudança de configuração mantendo o ViewModel da Activity):
        // o 2º link continua retido em fluxoConvite e volta a abrir TENHO_UM_CONVITE sem se perder.
        geracao.value = 1
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITANDO)
        assertEquals(link2, fluxoConvite.value)

        // Conclui o 1º aceite: o 2º link é aplicado sem auto-aceitar e só agora é consumido.
        liberacaoPrimeiro.complete(MembroAdicionadoDto("membro_adicionado", "m1", "casa-1", "u1", papelAoAceitar))
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(link2).assertIsDisplayed()
        assertEquals(null, fluxoConvite.value)
        assertEquals(listOf(token), aceitos)

        // Nova recriação após consumo não restaura o convite já consumido.
        geracao.value = 2
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        assertEquals(null, fluxoConvite.value)
    }

    @Test
    fun voltarDoSistemaComSegundoConvitePendentePorErroDescartaENaoReabreTenhoUmConvite() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "bc".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            aceitarConviteCustom = {
                throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout")
            },
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_INCERTO)

        // Segundo link fica pendente por erro visível.
        fluxoConvite.value = link2
        rule.waitForIdle()
        assertEquals(link2, fluxoConvite.value)

        // Voltar do sistema/gesto descarta a pendência e volta para MINHAS_VAGAS sem reabrir TENHO_UM_CONVITE.
        rule.runOnUiThread { backDispatcher!!.onBackPressed() }
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        rule.waitForIdle()
        assertEquals(null, fluxoConvite.value)
        assertEquals(Rotas.MINHAS_VAGAS, nav.currentDestination?.route)
        assertEquals(listOf(token), aceitos)
    }

    @Test
    fun voltarDoSistemaComSegundoConvitePendenteEmVooDescartaENaoReabreTenhoUmConvite() {
        every { sessao.estaAutenticado() } returns true
        val token2 = "cb".repeat(32)
        val link1 = "https://frilabr.com/app/convite#$token"
        val link2 = "https://frilabr.com/app/convite#$token2"
        val fluxoConvite = MutableStateFlow<String?>(link1)
        val liberacao = kotlinx.coroutines.CompletableDeferred<MembroAdicionadoDto>()
        val avaliador = mockk<AvaliadorDeDestino>()
        coEvery { avaliador.avaliar() } returns ResultadoDaAbertura.Destino(
            DestinoDaConta.Contratante(casa = CasaDoContratante("casa-1", "Casa casa-1")),
            doServidor = true,
        )

        montar(
            servicoMembros = membrosDe(casa("casa-1")),
            inicio = Rotas.ABERTURA,
            linkDeConvite = fluxoConvite,
            avaliadorDeDestino = avaliador,
            aceitarConviteCustom = { liberacao.await() },
        )

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.TENHO_UM_CONVITE }
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITAR)
        rule.onNodeWithText(TextosEquipeDaCasa.CONVITE_ACEITAR).performClick()
        esperarTexto(TextosEquipeDaCasa.CONVITE_ACEITANDO)

        // Segundo link fica pendente durante aceite em voo.
        fluxoConvite.value = link2
        rule.waitForIdle()
        assertEquals(link2, fluxoConvite.value)

        // Voltar do sistema/gesto descarta a pendência e volta para MINHAS_VAGAS sem reabrir TENHO_UM_CONVITE.
        rule.runOnUiThread { backDispatcher!!.onBackPressed() }
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        rule.waitForIdle()
        assertEquals(null, fluxoConvite.value)
        assertEquals(Rotas.MINHAS_VAGAS, nav.currentDestination?.route)
        liberacao.cancel()
    }

    // ---- Trocar de casa ----

    @Test
    fun escolherOutraCasaAbreAsVagasDelaETrocaAEquipeDoPerfil() {
        montar(membrosDe(casa("casa-1"), casa("casa-2", "operador")), Rotas.PERFIL)
        esperarTag(ENTRADA_TROCAR_DE_CASA)
        rule.onNodeWithTag(ENTRADA_TROCAR_DE_CASA).performScrollTo().performClick()

        esperarTexto("Casa casa-2")
        rule.onNodeWithText("Casa casa-2").performClick()

        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        rule.runOnIdle { assertEquals("casa-2", nav.currentBackStackEntry?.arguments?.getString("estabelecimentoId")) }
    }

    @Test
    fun comBiometriaAtivadaAsNovasRotasRedirecionamParaODesbloqueio() {
        every { sessao.isBiometriaAtivada() } returns true
        montar(membrosDe(casa("casa-1")), Rotas.equipeDaCasa("casa-1"))
        rule.waitForIdle()

        rule.runOnIdle { assertEquals(Rotas.DESBLOQUEIO, nav.currentDestination?.route) }
    }

    // ---- A casa escolhida não sobrevive à saída da conta (parecer do Lince Opus no #998) ----

    private fun trocarParaCasa2NoPerfil() {
        esperarTag(ENTRADA_TROCAR_DE_CASA)
        rule.onNodeWithTag(ENTRADA_TROCAR_DE_CASA).performScrollTo().performClick()
        esperarTexto("Casa casa-2")
        rule.onNodeWithText("Casa casa-2").performClick()
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.MINHAS_VAGAS }
        rule.runOnIdle { nav.navigate(Rotas.PERFIL) }
        esperarTag(ENTRADA_PUBLICAR_ESCALA)
    }

    /** A linha "Publicar escala do evento" do Perfil aponta para a casa em uso; abre a rota e devolve o id que ela recebeu. */
    private fun casaDaEscalaNoPerfil(): String? {
        esperarTag(ENTRADA_PUBLICAR_ESCALA)
        rule.onNodeWithTag(ENTRADA_PUBLICAR_ESCALA).performScrollTo().performClick()
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.PUBLICAR_ESCALA }
        var id: String? = null
        rule.runOnIdle { id = nav.currentBackStackEntry?.arguments?.getString("estabelecimentoId") }
        return id
    }

    @Test
    fun sairDaContaEEntrarDeNovoVoltaParaACasaPadraoDoServidor() {
        montar(membrosDe(casa("casa-1"), casa("casa-2", "operador")), Rotas.PERFIL)
        trocarParaCasa2NoPerfil()
        assertEquals("casa-2", casaDaEscalaNoPerfil())
        rule.runOnIdle { nav.popBackStack() }

        rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.ENTRADA }
        // Entra de novo (a abertura decide a casa pelo servidor) e cai no Perfil.
        rule.runOnIdle { nav.navigate(Rotas.PERFIL) }

        assertEquals("casa-1", casaDaEscalaNoPerfil())
    }

    @Test
    fun sessaoQueVenceVoltaParaACasaPadraoDoServidor() {
        montar(membrosDe(casa("casa-1"), casa("casa-2", "operador")), Rotas.PERFIL)
        trocarParaCasa2NoPerfil()
        assertEquals("casa-2", casaDaEscalaNoPerfil())
        rule.runOnIdle { nav.popBackStack() }

        rule.runOnIdle { encerramentos.value += 1 }
        rule.waitUntil(5_000) { nav.currentDestination?.route == Rotas.ENTRADA }
        rule.runOnIdle { nav.navigate(Rotas.PERFIL) }

        assertEquals("casa-1", casaDaEscalaNoPerfil())
    }
}
