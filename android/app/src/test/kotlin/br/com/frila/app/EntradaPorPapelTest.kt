package br.com.frila.app

import android.app.Application
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.vagas.candidaturas.TextosCandidaturas
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.test.performScrollTo
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
 * Issues #782 e #783 (QA Android no dev, 16/11/2026): o app Android não olha o servidor para saber
 * quem é a conta, então (#782) conta que já existe cai em "Complete seu cadastro" depois do código e
 * (#783) a casa (contratante) abre o feed do profissional (`/rpc/vagas_abertas`), que o contrato
 * recusa com `422 perfil_incompativel`.
 *
 * O servidor aqui é um [MockEngine] que responde como o contrato (`iOS/Contrato/openapi.yaml`):
 * `minha_conta` 200 (ou 404 sem conta), `vagas_abertas` e `meu_perfil_profissional` com
 * `422 perfil_incompativel` para contratante, `meus_estabelecimentos` com `422 perfil_incompativel`
 * para profissional. As rotas vêm do grafo real ([AppNavegacao]); só os ViewModels de tela são
 * montados à mão. O destino da conta é decidido pelo servidor, como no iOS (`DestinoDaConta.avaliar`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EntradaPorPapelTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private enum class Papel { PROFISSIONAL, CONTRATANTE, CONTRATANTE_SEM_CASA, SEM_CONTA, SESSAO_VENCIDA }

    private val sessao = ArmazenamentoDeSessaoEmMemoria()

    /** Quando não nulo, a abertura decide este destino em vez de perguntar ao servidor (a conta mudou do outro lado). */
    @Volatile private var destinoForcado: DestinoDaConta? = null

    /** Com `semRedeComGuardado`: a rede voltou depois de o app abrir. */
    @Volatile private var redeDeVolta = false

    /** Quando não nulo, o servidor só responde depois de liberado: o teste age durante a espera, sem depender do relógio. */
    @Volatile private var servidorPreso: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    private val perguntas = java.util.concurrent.atomic.AtomicInteger()

    /** As vagas com que a tela de acompanhar chamadas foi aberta. */
    private val vagasDasChamadas = CopyOnWriteArrayList<String>()

    /** As vagas com que a tela de candidatos foi aberta. */
    private val vagasDosCandidatos = CopyOnWriteArrayList<String>()

    /** O toque num push, como a `MainActivity` o entrega. */
    private val avisoDoToque = MutableStateFlow<AvisoDoToque?>(null)

    /** Caminhos pedidos ao "servidor", na ordem. */
    private val chamadas = CopyOnWriteArrayList<String>()

    private val usuario = """{"id":"11111111-1111-4111-8111-111111111111","perfil":"%s","nome":"Conta Teste","telefone":"61999990000","email":"conta@exemplo.com","nascimento":"1990-01-01","estado":"ativa"}"""
    private val perfilProfissional = """{"id":"22222222-2222-4222-8222-222222222222","usuario_id":"11111111-1111-4111-8111-111111111111","funcoes":[],"disponibilidades":[],"reputacao":{"positivas":0,"total":0,"turnos_considerados":0,"turnos_realizados":0}}"""
    private val casa = """[{"id":"33333333-3333-4333-8333-333333333333","nome":"Bar Teste","papel":"administrador"}]"""

    private fun erro(codigo: String, status: HttpStatusCode) =
        """{"code":"$codigo","message":"$codigo","details":null}""" to status

    private fun servidor(papel: Papel) = MockEngine { requisicao ->
        val caminho = requisicao.url.encodedPath
        chamadas += caminho
        val (corpo, status) = when {
            caminho == "/auth/v1/verify" ->
                """{"access_token":"tok","refresh_token":"ref","token_type":"bearer","expires_in":3600}""" to HttpStatusCode.OK
            caminho == "/functions/v1/confirmar-dispositivo-otp" ->
                """{"sessao":{"access_token":"tok","refresh_token":"ref","token_type":"bearer","expires_in":3600},"precisa_definir_senha":false}""" to HttpStatusCode.OK
            caminho.endsWith("/rpc/minha_conta") -> when (papel) {
                Papel.SEM_CONTA -> erro("nao_encontrado", HttpStatusCode.NotFound)
                Papel.SESSAO_VENCIDA -> erro("nao_autenticado", HttpStatusCode.Unauthorized)
                Papel.PROFISSIONAL -> usuario.format("profissional") to HttpStatusCode.OK
                Papel.CONTRATANTE, Papel.CONTRATANTE_SEM_CASA -> usuario.format("contratante") to HttpStatusCode.OK
            }
            caminho.endsWith("/rpc/situacao_da_conta") -> """{"estado":"ativa"}""" to HttpStatusCode.OK
            caminho.endsWith("/rpc/meu_perfil_profissional") -> when (papel) {
                Papel.PROFISSIONAL -> perfilProfissional to HttpStatusCode.OK
                Papel.CONTRATANTE, Papel.CONTRATANTE_SEM_CASA -> erro("perfil_incompativel", HttpStatusCode.UnprocessableEntity)
                else -> erro("nao_encontrado", HttpStatusCode.NotFound)
            }
            caminho.endsWith("/rpc/meus_estabelecimentos") -> when (papel) {
                Papel.CONTRATANTE -> casa to HttpStatusCode.OK
                Papel.CONTRATANTE_SEM_CASA -> "[]" to HttpStatusCode.OK
                else -> erro("perfil_incompativel", HttpStatusCode.UnprocessableEntity)
            }
            caminho.endsWith("/rpc/vagas_abertas") -> when (papel) {
                Papel.PROFISSIONAL -> "[]" to HttpStatusCode.OK
                // Contrato (`/rpc/vagas_abertas`): "conta de contratante recebe `422 perfil_incompativel`".
                else -> erro("perfil_incompativel", HttpStatusCode.UnprocessableEntity)
            }
            else -> erro("nao_encontrado", HttpStatusCode.NotFound)
        }
        respond(corpo, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    /** [semRedeComGuardado]: o servidor não responde e a abertura usa este destino guardado. */
    private fun montar(papel: Papel, comSessaoGuardada: Boolean, aviso: AvisoDoToque? = null, semRedeComGuardado: DestinoDaConta? = null) {
        avisoDoToque.value = aviso
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = servidor(papel))
        if (comSessaoGuardada) sessao.salvarSessao(Sessao("tok", "ref", "bearer", 3600))
        val servicoMembros = ServicoMembros(cliente)
        val perfil = mockk<PerfilViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO))
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<br.com.frila.core.seguranca.ArmazenamentoDeSessao> { sessao }
                        single { ServicoVagas(cliente) }
                        single { ServicoPerfil(cliente) }
                        single { servicoMembros }
                        single {
                            val conta = ServicoConta(cliente)
                            val perfil = ServicoPerfil(cliente)
                            AvaliadorDeDestino(
                                descobrir = {
                                    if (semRedeComGuardado != null && !redeDeVolta) {
                                        throw br.com.frila.core.rede.ErroDaApi(br.com.frila.core.dominio.modelo.CodigoErroAPI.SEM_REDE, "sem_rede", null, "sem rede")
                                    }
                                    perguntas.incrementAndGet()
                                    servidorPreso?.await()
                                    val doServidor = avaliarDestinoDaConta(conta::minhaConta, perfil::obterMeuPerfilProfissional, servicoMembros::listarMeusEstabelecimentos)
                                    destinoForcado ?: doServidor
                                },
                                guardado = DestinoGuardadoEmMemoria().apply { semRedeComGuardado?.let(::salvar) },
                                // Este cliente não renova o token: o 401 do servidor já é a recusa (o caso da sessão vencida).
                                sessaoGuardada = { false },
                            )
                        }
                        viewModel { EntradaViewModel(ServicoAutenticacao(cliente), CoroutineScope(Dispatchers.Default)) }
                        viewModel { (email: String) ->
                            CodigoViewModel(email, ServicoAutenticacao(cliente), sessao, CoroutineScope(Dispatchers.Default))
                        }
                        viewModel { CadastroViewModel() }
                        viewModel { (vagaId: String) ->
                            vagasDasChamadas += vagaId
                            br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel(
                                vagaId = vagaId,
                                listar = { _, _, _ -> br.com.frila.core.rede.PaginaDeChamadasDto(itens = emptyList(), proximoCursor = null) },
                                cancelarChamada = { error("o teste de navegação não cancela") },
                                publicarAPartirDaChamada = { _, _, _ -> error("o teste de navegação não publica") },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel {
                            mockk<br.com.frila.feature.turnos.AvaliacaoViewModel>(relaxed = true) {
                                every { estado } returns MutableStateFlow(br.com.frila.feature.turnos.EstadoAvaliacao())
                            }
                        }
                        viewModel {
                            mockk<br.com.frila.feature.conta.ContaSuspensaViewModel>(relaxed = true) {
                                every { estado } returns MutableStateFlow(br.com.frila.feature.conta.EstadoContaSuspensa())
                            }
                        }
                        viewModel { (vagaId: String, posicoesAbertas: Int?, inicioDaVaga: java.time.Instant?) ->
                            vagasDosCandidatos += vagaId
                            br.com.frila.feature.vagas.candidatos.CandidatosDaVagaViewModel(
                                vagaId = vagaId,
                                buscar = { emptyList() },
                                escolher = { error("o teste de navegação não escolhe") },
                                posicoesAbertas = posicoesAbertas,
                                inicioDaVaga = inicioDaVaga,
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { perfil }
                        viewModel {
                            br.com.frila.feature.estabelecimento.CadastroEstabelecimentoViewModel(
                                cadastrar = { error("o teste de navegação não cadastra") },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { FeedVagasViewModel(ServicoVagas(cliente)) }
                        viewModel { (vagaId: String) ->
                            br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel(
                                vagaId,
                                buscarDetalhe = { error("o teste de navegação não lê a vaga") },
                                escopo = CoroutineScope(Dispatchers.Unconfined),
                            )
                        }
                        viewModel { br.com.frila.feature.turnos.MeusTurnosViewModel(br.com.frila.core.rede.ServicoTurnos { cliente }) }
                        viewModel { (id: String, nome: String?, recente: String?) ->
                            MinhasVagasViewModel(
                                estabelecimentoId = id,
                                nomeEstabelecimento = nome,
                                vagaRecemPublicadaId = recente,
                                buscarPainel = { estabelecimentoId, _, _ -> Result.success(PainelDto(estabelecimentoId, emptyList(), emptyList())) },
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
                    servicoMembros = servicoMembros,
                    avisoDoToque = avisoDoToque,
                    aoConsumirAvisoDoToque = { avisoDoToque.value = null },
                )
            }
        }
    }

    private fun rotaAtual(): String? {
        var rota: String? = null
        rule.runOnIdle { rota = nav.currentDestination?.route }
        return rota
    }

    /** Espera até [prazoMs] pela condição; devolve se ela ficou verdadeira (sem lançar). */
    private fun aguardar(prazoMs: Long = 4_000, condicao: () -> Boolean): Boolean =
        try {
            // runOnIdle roda a fila da thread principal: sem isso o ViewModel do feed só dispara quando outra coisa a esvazia.
            rule.waitUntil(prazoMs) { rule.runOnIdle { }; condicao() }
            true
        } catch (_: ComposeTimeoutException) {
            false
        }

    /** Entra pela tela de código, como a pessoa faz, e espera o app sair dela. */
    private fun entrarComCodigo(): String? {
        rule.runOnIdle { nav.navigate(Rotas.codigo("conta@exemplo.com")) }
        // Envio manual: após os 6 dígitos a pessoa confirma no botão "Confirmar código".
        rule.onNodeWithContentDescription("Código de 6 dígitos").performTextInput("123456")
        rule.waitForIdle()
        rule.onNodeWithText("Confirmar código").performClick()
        aguardar { rotaAtual() != Rotas.CODIGO && rotaAtual() != Rotas.ABERTURA }
        // Dá tempo de uma decisão que dependa do servidor terminar de rotear.
        aguardar(1_500) { rotaAtual() !in listOf(Rotas.CADASTRO, Rotas.CODIGO, Rotas.ABERTURA) }
        return rotaAtual()
    }

    // ───────────────────────── #782: depois do código ─────────────────────────

    @Test
    fun `controle - conta sem cadastro no servidor continua indo para o cadastro`() {
        montar(Papel.SEM_CONTA, comSessaoGuardada = false)

        val rota = entrarComCodigo()

        assertEquals(Rotas.CADASTRO, rota)
    }

    @Test
    fun `782 - profissional que ja tem conta nao cai em Complete seu cadastro depois do codigo`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = false)

        val rota = entrarComCodigo()

        assertTrue(
            "o app nunca perguntou ao servidor se a conta existe (chamadas: $chamadas)",
            chamadas.any { it.endsWith("/rpc/minha_conta") },
        )
        assertNotEquals("conta existente caiu no cadastro local", Rotas.CADASTRO, rota)
        assertEquals(Rotas.FEED, rota)
    }

    @Test
    fun `782 - casa que ja tem conta nao cai em Complete seu cadastro depois do codigo`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = false)

        val rota = entrarComCodigo()

        assertNotEquals("conta existente caiu no cadastro local", Rotas.CADASTRO, rota)
        assertEquals("a casa abre Minhas vagas", Rotas.MINHAS_VAGAS, rota)
        assertFalse(
            "a casa nunca pede o feed do profissional (chamadas: $chamadas)",
            chamadas.any { it.endsWith("/rpc/vagas_abertas") },
        )
    }

    // ──────────── 9E0Pgqmw: o toque num push escolhe a tela pelo tipo e pelo papel ────────────

    private val vagaDoAviso = "40000000-0000-0000-0000-000000000001"
    private val turnoDoAviso = "60000000-0000-0000-0000-000000000001"
    private val confirmacao = AvisoDoToque("confirmacao", vagaId = vagaDoAviso, turnoId = turnoDoAviso)

    /** Um aviso da casa que fica em Minhas vagas (a lista de candidatos diria "ninguém se candidatou"). */
    private val selecaoEncerrada = AvisoDoToque("selecao_encerrada", vagaId = vagaDoAviso)

    @Test
    fun `9E0Pgqmw - profissional que abre o app pelo aviso de confirmacao cai no turno, com o feed embaixo`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, aviso = confirmacao)

        val chegou = aguardar(8_000) { rotaAtual() == Rotas.TURNO_AVISO }

        assertTrue("a confirmação não abriu o turno (rota: ${rotaAtual()})", chegou)
        assertEquals(Rotas.FEED, rotaAbaixo())
        assertNull("o aviso atendido sai da fila", avisoDoToque.value)
    }

    @Test
    fun `9E0Pgqmw - casa que abre o app por um aviso fica em Minhas vagas e nunca numa tela do profissional`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, aviso = selecaoEncerrada)

        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS && avisoDoToque.value == null }
        aguardar(1_500) { rotaAtual() != Rotas.MINHAS_VAGAS }

        assertNull("o aviso não foi atendido (rota: ${rotaAtual()})", avisoDoToque.value)
        assertEquals(Rotas.MINHAS_VAGAS, rotaAtual())
        assertNull("Minhas vagas é a raiz: nada da abertura nem do profissional embaixo", rotaAbaixo())
    }

    @Test
    fun `9E0Pgqmw - com o formulario de vaga aberto, o aviso da casa abre Minhas vagas por cima e voltar devolve o formulario`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }
        rule.runOnIdle { nav.navigate(Rotas.publicarVaga("33333333-3333-4333-8333-333333333333")) }
        aguardar { rotaAtual() == Rotas.PUBLICAR_VAGA }

        avisoDoToque.value = selecaoEncerrada

        assertTrue("o aviso não abriu Minhas vagas (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.MINHAS_VAGAS })
        assertEquals("o formulário ficou embaixo", Rotas.PUBLICAR_VAGA, rotaAbaixo())
        rule.runOnIdle { nav.popBackStack() }
        assertTrue("voltar não devolveu o formulário (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.PUBLICAR_VAGA })
    }

    @Test
    fun `2AumESuF - casa que abre o app pela confirmacao cai no turno da casa em uso, com Minhas vagas embaixo`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, aviso = confirmacao)

        val chegou = aguardar(8_000) { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO }

        assertTrue("a confirmação não abriu o turno da casa (rota: ${rotaAtual()})", chegou)
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
        var argumentos: List<String?> = emptyList()
        rule.runOnIdle { argumentos = nav.currentBackStackEntry?.arguments.let { listOf(it?.getString("estabelecimentoId"), it?.getString("turnoId")) } }
        assertEquals(listOf("33333333-3333-4333-8333-333333333333", turnoDoAviso), argumentos)
    }

    @Test
    fun `2AumESuF - com o app aberto, o check-in manual pendente abre o turno da casa por cima`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        avisoDoToque.value = AvisoDoToque("checkin_manual_pendente", vagaId = vagaDoAviso, turnoId = turnoDoAviso)

        assertTrue("o check-in pendente não abriu o turno da casa (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
    }

    @Test
    fun `jq8xVAve - com o app aberto, a avaliacao disponivel abre a avaliacao do turno, para o profissional e para a casa`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }

        avisoDoToque.value = AvisoDoToque("avaliacao_disponivel", turnoId = turnoDoAviso)

        assertTrue("a avaliação do profissional não abriu (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.AVALIACAO })
        assertEquals(Rotas.FEED, rotaAbaixo())
        var turno: String? = null
        rule.runOnIdle { turno = nav.currentBackStackEntry?.arguments?.getString("turnoId") }
        assertEquals(turnoDoAviso, turno)
    }

    @Test
    fun `jq8xVAve - a casa que abre o app pela avaliacao disponivel cai no turno da casa, como no iOS`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, aviso = AvisoDoToque("avaliacao_disponivel", turnoId = turnoDoAviso))

        assertTrue("a avaliação disponível não abriu o turno da casa (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
    }

    @Test
    fun `jq8xVAve - com o app aberto, o turno nao verificado leva a casa ao turno`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        avisoDoToque.value = AvisoDoToque("turno_nao_verificado", turnoId = turnoDoAviso)

        assertTrue("o turno não verificado não abriu o turno da casa (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO })
        var turno: String? = null
        rule.runOnIdle { turno = nav.currentBackStackEntry?.arguments?.getString("turnoId") }
        assertEquals(turnoDoAviso, turno)
    }

    @Test
    fun `jq8xVAve - vagas agrupadas abre o feed por cima de Meus turnos`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }
        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).performClick()
        aguardar { rotaAtual() == Rotas.MEUS_TURNOS }

        avisoDoToque.value = AvisoDoToque("vagas_agrupadas")

        assertTrue("vagas agrupadas não abriu o feed (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.FEED })
        assertEquals(Rotas.MEUS_TURNOS, rotaAbaixo())
    }

    @Test
    fun `jq8xVAve - o aviso de suspensao rele a conta e leva a tela da suspensao, sem a pilha de antes`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }
        destinoForcado = DestinoDaConta.ContaSuspensa

        avisoDoToque.value = AvisoDoToque("suspensao")

        assertTrue("a suspensão não levou à tela da conta suspensa (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.CONTA_SUSPENSA })
        assertNull("a pilha da conta como estava não fica embaixo", rotaAbaixo())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `jq8xVAve - o aviso de reativacao rele a conta e leva a casa de volta a Minhas vagas`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }
        rule.runOnIdle { nav.navigate(Rotas.publicarVaga("33333333-3333-4333-8333-333333333333")) }
        aguardar { rotaAtual() == Rotas.PUBLICAR_VAGA }
        val leiturasAntes = chamadas.count { it.endsWith("/rpc/minha_conta") }

        avisoDoToque.value = AvisoDoToque("reativacao")

        assertTrue("a reativação não releu a conta", aguardar(8_000) { chamadas.count { it.endsWith("/rpc/minha_conta") } > leiturasAntes })
        assertTrue("a reativação não voltou a Minhas vagas (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS })
        assertNull(rotaAbaixo())
    }

    @Test
    fun `XViq5sFe - com o app aberto, a chamada recusada leva a casa as chamadas da vaga`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        avisoDoToque.value = AvisoDoToque("chamada_recusada", vagaId = vagaDoAviso)

        assertTrue("a chamada recusada não abriu as chamadas da vaga (rota: ${rotaAtual()})", aguardar { rotaAtual() == RotasChamadaCasa.ACOMPANHAR })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
        assertEquals(listOf(vagaDoAviso), vagasDasChamadas.toList())
    }

    @Test
    fun `XViq5sFe - a casa que abre o app pela chamada aceita com turno cai no turno da casa`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, aviso = AvisoDoToque("chamada_aceita", vagaId = vagaDoAviso, turnoId = turnoDoAviso))

        assertTrue("a chamada aceita não abriu o turno da casa (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
        assertTrue("sem o turno é que se abrem as chamadas", vagasDasChamadas.isEmpty())
    }

    @Test
    fun `vJLRFebB - casa que abre o app pelo aviso de vaga vazia cai nos candidatos da vaga, com Minhas vagas embaixo`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, aviso = AvisoDoToque("vaga_vazia", vagaId = vagaDoAviso, posicaoId = "50000000-0000-0000-0000-000000000001"))

        val chegou = aguardar(8_000) { rotaAtual() == Rotas.CANDIDATOS_DA_VAGA }

        assertTrue("o aviso de vaga vazia não abriu os candidatos (rota: ${rotaAtual()})", chegou)
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
        assertEquals(listOf(vagaDoAviso), vagasDosCandidatos.toList())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `vJLRFebB - com o app aberto, o lembrete da selecao abre os candidatos e a selecao encerrada fica em Minhas vagas`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        avisoDoToque.value = AvisoDoToque("selecao_encerrada", vagaId = vagaDoAviso)
        aguardar { avisoDoToque.value == null }
        assertEquals("a seleção encerrada não sai de Minhas vagas", Rotas.MINHAS_VAGAS, rotaAtual())

        avisoDoToque.value = AvisoDoToque("selecao_lembrete", vagaId = vagaDoAviso)

        assertTrue("o lembrete da seleção não abriu os candidatos (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.CANDIDATOS_DA_VAGA })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())
    }

    @Test
    fun `9E0Pgqmw - sem rede, com o papel so do destino guardado, o aviso nao escolhe tela`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, aviso = confirmacao, semRedeComGuardado = DestinoDaConta.Profissional)

        aguardar(8_000) { rotaAtual() == Rotas.FEED && avisoDoToque.value == null }
        aguardar(1_500) { rotaAtual() != Rotas.FEED }

        assertNull("o aviso ficou pendurado (rota: ${rotaAtual()})", avisoDoToque.value)
        assertEquals(Rotas.FEED, rotaAtual())
    }

    @Test
    fun `D38 - aberto sem internet, com a rede de volta o aviso tocado abre o turno`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, semRedeComGuardado = DestinoDaConta.Profissional)
        assertTrue(aguardar(8_000) { rotaAtual() == Rotas.FEED })
        redeDeVolta = true

        avisoDoToque.value = confirmacao

        assertTrue("o aviso não abriu o turno (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_AVISO })
        assertEquals(Rotas.FEED, rotaAbaixo())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `D38 - a casa aberta sem internet, com a rede de volta, abre os candidatos pelo aviso`() {
        val casaGuardada = DestinoDaConta.Contratante(CasaDoContratante("33333333-3333-4333-8333-333333333333", "Bar Teste"))
        montar(Papel.CONTRATANTE, comSessaoGuardada = true, semRedeComGuardado = casaGuardada)
        assertTrue(aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS })
        redeDeVolta = true

        avisoDoToque.value = AvisoDoToque("selecao_lembrete", vagaId = vagaDoAviso)

        assertTrue("o aviso não abriu os candidatos (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.CANDIDATOS_DA_VAGA })
        assertNull(avisoDoToque.value)
    }

    private fun abertoSemInternetComServidorPreso(): kotlinx.coroutines.CompletableDeferred<Unit> {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, semRedeComGuardado = DestinoDaConta.Profissional)
        assertTrue(aguardar(8_000) { rotaAtual() == Rotas.FEED })
        redeDeVolta = true
        return kotlinx.coroutines.CompletableDeferred<Unit>().also { servidorPreso = it }
    }

    /** O link frila:// de uma vaga abre o detalhe direto, sem passar pela abertura: ninguém disse o papel da conta. */
    private fun abertoPorLinkDeVaga(papel: Papel) {
        val abertura = kotlinx.coroutines.CompletableDeferred<Unit>().also { servidorPreso = it }
        montar(papel, comSessaoGuardada = true)
        rule.runOnIdle {
            val link = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("frila://vagas/$vagaDoAviso"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
            assertTrue(nav.handleDeepLink(link))
        }
        assertTrue("o link não abriu a vaga (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.DETALHE })
        // O Navigation põe a tela inicial embaixo da do link, mas ela não chega a compor: ninguém perguntou o papel até o fim.
        assertEquals(Rotas.ABERTURA, rotaAbaixo())
        servidorPreso = null
        abertura.complete(Unit)
    }

    @Test
    fun `D38 - aberto por link de vaga, o aviso abre o turno`() {
        abertoPorLinkDeVaga(Papel.PROFISSIONAL)

        avisoDoToque.value = confirmacao

        assertTrue("o aviso não abriu o turno (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_AVISO })
        assertEquals("voltar leva à vaga do link", Rotas.DETALHE, rotaAbaixo())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `D38 - a casa aberta por link de vaga abre os candidatos pelo aviso`() {
        abertoPorLinkDeVaga(Papel.CONTRATANTE)

        avisoDoToque.value = AvisoDoToque("selecao_lembrete", vagaId = vagaDoAviso)

        assertTrue("o aviso não abriu os candidatos (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.CANDIDATOS_DA_VAGA })
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `D38 - durante a espera ha um sinal, e quem muda de tela nao e levado ao aviso`() {
        val servidor = abertoSemInternetComServidorPreso()
        avisoDoToque.value = confirmacao
        assertTrue("sem sinal de carregando", aguardar { rule.onAllNodesWithText(TEXTO_ABRINDO_PELO_AVISO).fetchSemanticsNodes().isNotEmpty() })

        rule.runOnIdle { nav.navigate(Rotas.MEUS_TURNOS) }
        assertTrue(aguardar { rotaAtual() == Rotas.MEUS_TURNOS })
        servidor.complete(Unit)

        assertTrue("o aviso ficou pendurado", aguardar { avisoDoToque.value == null })
        assertTrue(aguardar { rule.onAllNodesWithText(TEXTO_ABRINDO_PELO_AVISO).fetchSemanticsNodes().isEmpty() })
        assertEquals(Rotas.MEUS_TURNOS, rotaAtual())
        assertEquals("trocar de tela não pergunta de novo", 1, perguntas.get())
    }

    @Test
    fun `D38 - dois avisos tocados na espera, vale o ultimo`() {
        val servidor = abertoSemInternetComServidorPreso()
        avisoDoToque.value = confirmacao
        assertTrue(aguardar { perguntas.get() == 1 })
        avisoDoToque.value = AvisoDoToque("cancelamento", vagaId = vagaDoAviso, posicaoId = "50000000-0000-0000-0000-000000000001")
        assertTrue(aguardar { perguntas.get() == 2 })
        rule.onNodeWithText(TEXTO_ABRINDO_PELO_AVISO).assertExists("o sinal sumiu com o segundo aviso ainda à espera")
        servidor.complete(Unit)

        assertTrue("não abriu o último (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.MEUS_TURNOS })
        assertEquals("só uma tela por cima do feed", Rotas.FEED, rotaAbaixo())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `D38 - sem resposta do servidor, o app diz que nao deu para abrir`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, semRedeComGuardado = DestinoDaConta.Profissional)
        assertTrue(aguardar(8_000) { rotaAtual() == Rotas.FEED })

        avisoDoToque.value = confirmacao

        assertTrue(aguardar { rule.onAllNodesWithText("Não deu para abrir agora. Tente de novo pela lista.").fetchSemanticsNodes().isNotEmpty() })
        assertEquals(Rotas.FEED, rotaAtual())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `D38 - quem acabou de entrar na conta abre o turno pelo aviso`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = false)
        assertEquals(Rotas.FEED, entrarComCodigo())

        avisoDoToque.value = confirmacao

        assertTrue("o aviso não abriu o turno (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_AVISO })
    }

    @Test
    fun `D38 - a casa que acabou de entrar abre o turno pelo aviso`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = false)
        assertEquals(Rotas.MINHAS_VAGAS, entrarComCodigo())

        avisoDoToque.value = confirmacao

        assertTrue("o aviso não abriu o turno (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.TURNO_DO_CONTRATANTE_AVISO })
    }

    @Test
    fun `D38 - se a conta foi suspensa enquanto o app estava sem internet, o aviso leva a tela da suspensao`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true, semRedeComGuardado = DestinoDaConta.Profissional)
        assertTrue(aguardar(8_000) { rotaAtual() == Rotas.FEED })
        redeDeVolta = true
        destinoForcado = DestinoDaConta.ContaSuspensa

        avisoDoToque.value = confirmacao

        assertTrue("não foi à conta suspensa (rota: ${rotaAtual()})", aguardar(8_000) { rotaAtual() == Rotas.CONTA_SUSPENSA })
        assertNull(rotaAbaixo())
        assertNull(avisoDoToque.value)
    }

    @Test
    fun `9E0Pgqmw - com o app aberto, o aviso de cancelamento de quem tinha a posicao abre Meus turnos`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }

        avisoDoToque.value = AvisoDoToque("cancelamento", vagaId = vagaDoAviso, posicaoId = "50000000-0000-0000-0000-000000000001")

        assertTrue("o cancelamento não abriu Meus turnos (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.MEUS_TURNOS })
        assertNull(avisoDoToque.value)
    }

    // ───────────────────── #783: tela inicial por papel ─────────────────────

    @Test
    fun `783 - casa com sessao guardada abre a tela da casa e nao o feed do profissional`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)

        // rotaInicial(): sessão válida sem biometria abre FEED para qualquer papel.
        aguardar(8_000) { chamadas.any { it.endsWith("/rpc/vagas_abertas") } || rotaAtual() == Rotas.MINHAS_VAGAS }

        assertFalse(
            "a casa pediu /rpc/vagas_abertas e recebeu 422 perfil_incompativel (chamadas: $chamadas)",
            chamadas.any { it.endsWith("/rpc/vagas_abertas") },
        )
        assertEquals(Rotas.MINHAS_VAGAS, rotaAtual())
    }

    @Test
    fun `controle - profissional com sessao guardada abre o feed e le as vagas`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)

        val leu = aguardar(8_000) { chamadas.any { it.endsWith("/rpc/vagas_abertas") } }

        assertTrue("o feed do profissional deveria ler as vagas (rota: ${rotaAtual()}, chamadas: $chamadas)", leu)
        assertEquals(Rotas.FEED, rotaAtual())
    }

    @Test
    fun `C0-9 - do feed da profissional chega-se a Meus turnos pela aba`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED && chamadas.any { it.endsWith("/rpc/vagas_abertas") } }

        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).performClick()

        assertTrue("a aba não levou a Meus turnos (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.MEUS_TURNOS })
        assertEquals("a primeira aba (Vagas) é o chão da pilha: voltar em Meus turnos leva ao feed", Rotas.FEED, rotaAbaixo())
    }

    @Test
    fun `RN - no codigo, Trocar e-mail volta para a entrada`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = false)
        rule.runOnIdle { nav.navigate(Rotas.codigo("conta@exemplo.com")) }
        aguardar { rotaAtual() == Rotas.CODIGO }

        rule.onNodeWithText("Trocar e-mail").performClick()

        assertTrue("o link não voltou para a entrada (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.ENTRADA })
        assertNull("a entrada volta a ser o chão da pilha", rotaAbaixo())
    }

    // ───────────────── RN: abas das telas raiz do profissional ─────────────────

    @Test
    fun `RN - a profissional ve as quatro abas no feed e a aba Conta leva ao Perfil, ainda com a barra`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }

        listOf(TextosDasAbas.VAGAS, TextosDasAbas.MEUS_TURNOS, TextosCandidaturas.TITULO, TextosDasAbas.CONTA).forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText(TextosDasAbas.CONTA).performClick()

        assertTrue("a aba Conta não levou ao Perfil (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.PERFIL })
        rule.onNodeWithText(TextosDasAbas.VAGAS).assertIsDisplayed()
        assertEquals("o feed fica embaixo: voltar na Conta leva às vagas", Rotas.FEED, rotaAbaixo())
    }

    @Test
    fun `RN - trocar de aba nao empilha - a pilha fica na primeira aba e na escolhida, e voltar leva as vagas`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }

        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).performClick()
        aguardar { rotaAtual() == Rotas.MEUS_TURNOS }
        rule.onNodeWithText(TextosDasAbas.CONTA).performClick()
        assertTrue(aguardar { rotaAtual() == Rotas.PERFIL })
        assertEquals("Meus turnos saiu da pilha ao trocar de aba", Rotas.FEED, rotaAbaixo())

        voltarDoSistema()

        assertEquals(Rotas.FEED, rotaAtual())
        assertNull("a primeira aba é o chão: voltar nela sai do app", rotaAbaixo())
    }

    @Test
    fun `RN - a aba que sai nao fica guardada - voltar a ela abre de novo, sem o estado de antes nem de outra conta`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }
        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).performClick()
        aguardar { rotaAtual() == Rotas.MEUS_TURNOS }
        var entradaDeAntes: String? = null
        rule.runOnIdle {
            entradaDeAntes = nav.currentBackStackEntry!!.id
            nav.currentBackStackEntry!!.savedStateHandle["marca"] = "de antes"
        }

        rule.onNodeWithText(TextosDasAbas.CONTA).performClick()
        aguardar { rotaAtual() == Rotas.PERFIL }
        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).performClick()
        aguardar { rotaAtual() == Rotas.MEUS_TURNOS }

        rule.runOnIdle {
            // Estado de aba guardado sobreviveria à saída da conta e reapareceria na conta seguinte.
            assertNull("a aba voltou com o estado de antes", nav.currentBackStackEntry!!.savedStateHandle.get<String>("marca"))
            assertNotEquals("a aba voltou com a mesma entrada da pilha", entradaDeAntes, nav.currentBackStackEntry!!.id)
        }
    }

    @Test
    fun `RN - tela aberta por cima de uma raiz nao tem barra de abas`() {
        montar(Papel.PROFISSIONAL, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.FEED }
        rule.onNodeWithText(TextosDasAbas.CONTA).assertIsDisplayed()

        rule.runOnUiThread { nav.navigate(Rotas.AJUDA) }
        aguardar { rotaAtual() == Rotas.AJUDA }

        rule.onNodeWithText(TextosDasAbas.CONTA).assertDoesNotExist()
        rule.onNodeWithText(TextosDasAbas.MEUS_TURNOS).assertDoesNotExist()
    }

    // ───────────────── Revisão do #785: a casa nunca fica presa na tela inicial ─────────────────

    /** Rota imediatamente abaixo da atual na pilha (nulo se a atual é a raiz). */
    private fun rotaAbaixo(): String? {
        var rota: String? = null
        rule.runOnIdle { rota = nav.previousBackStackEntry?.destination?.route }
        return rota
    }

    private fun voltarDoSistema() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `casa com sessao guardada alcanca a Conta e o Sair pela aba, a partir de Minhas vagas`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }

        assertEquals(Rotas.MINHAS_VAGAS, rotaAtual())
        assertNull("Minhas vagas é a primeira aba da casa: o chão da pilha", rotaAbaixo())

        // A aba Conta leva ao Perfil (Sair, Equipe): a casa nunca fica presa na tela inicial.
        rule.onNodeWithText(TextosDasAbas.CONTA).performClick()
        assertTrue("a aba Conta não levou ao Perfil (rota: ${rotaAtual()})", aguardar { rotaAtual() == Rotas.PERFIL })
        assertEquals(Rotas.MINHAS_VAGAS, rotaAbaixo())

        rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
        rule.waitForIdle()
        assertEquals(Rotas.ENTRADA, rotaAtual())
        rule.onNodeWithText(TextosDasAbas.CONTA).assertDoesNotExist()
    }

    @Test
    fun `casa com sessao guardada Voltar na raiz sai do app em vez de deixar tela em branco`() {
        montar(Papel.CONTRATANTE, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.MINHAS_VAGAS }
        rule.onNodeWithText(TextosDasAbas.CONTA).performClick()
        aguardar { rotaAtual() == Rotas.PERFIL }

        voltarDoSistema() // Conta -> Minhas vagas
        assertEquals(Rotas.MINHAS_VAGAS, rotaAtual())
        assertFalse("ainda há tela para voltar", rule.activity.isFinishing)

        voltarDoSistema() // Minhas vagas é a raiz: sai do app
        assertTrue("Voltar na raiz deve sair do app", rule.activity.isFinishing)
        assertEquals("a pilha nunca fica vazia", Rotas.MINHAS_VAGAS, rotaAtual())
    }

    @Test
    fun `casa sem estabelecimento abre o cadastro com o Perfil embaixo e Voltar nao esvazia a pilha`() {
        montar(Papel.CONTRATANTE_SEM_CASA, comSessaoGuardada = true)
        aguardar(8_000) { rotaAtual() == Rotas.CADASTRO_ESTABELECIMENTO }

        assertEquals(Rotas.CADASTRO_ESTABELECIMENTO, rotaAtual())
        assertEquals(Rotas.PERFIL, rotaAbaixo())

        voltarDoSistema()
        assertEquals(Rotas.PERFIL, rotaAtual())
        rule.onNodeWithText("Sair da conta").performScrollTo().assertExists()
    }

    // ───────────────── Revisão do #785: sessão vencida na abertura ─────────────────

    @Test
    fun `401 na abertura limpa a sessao e leva a Entrada em vez de ficar em Tentar novamente`() {
        montar(Papel.SESSAO_VENCIDA, comSessaoGuardada = true)

        val foiParaEntrada = aguardar(8_000) { rotaAtual() == Rotas.ENTRADA }

        assertTrue("sessão vencida prendeu a pessoa na abertura (rota: ${rotaAtual()})", foiParaEntrada)
        assertFalse("a sessão vencida deve ser limpa como no logout", sessao.estaAutenticado())
        rule.onNodeWithText("Bem-vindo ao Frila").assertExists()
    }
}

/** Destino guardado só em memória, para o teste não depender de arquivo nem de JWT. */
internal class DestinoGuardadoEmMemoria : DestinoGuardado {
    private var atual: DestinoDaConta? = null
    override fun obter() = atual
    override fun salvar(destino: DestinoDaConta) { atual = destino }
    override fun limpar() { atual = null }
}
