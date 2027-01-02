package br.com.frila.app

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.turnos.AbaDeTurnos
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.EstadoMeusTurnos
import br.com.frila.feature.turnos.ItemTurno
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.StatusMeusTurnos
import br.com.frila.feature.vagas.candidaturas.MinhasCandidaturasViewModel
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.ControleSessaoNotificacao
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

class ActivityAceiteDepoisDeVoltarDeTeste : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configuracao = configuracaoAtual ?: error("Configure o cenário antes de subir a Activity")
        setContent {
            KoinApplication(application = { modules(configuracao.modulo) }) {
                val nav = rememberNavController()
                navAtual = nav
                AppNavegacao(
                    armazenamentoDeSessao = configuracao.sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    linkComAppAberto = configuracao.link,
                    aoConsumirLinkComAppAberto = { configuracao.link.value = null },
                    avisoDoToque = configuracao.aviso,
                    aoConsumirAvisoDoToque = { configuracao.aviso.value = null },
                )
            }
        }
    }

    internal data class Configuracao(
        val sessao: ArmazenamentoDeSessao,
        val modulo: org.koin.core.module.Module,
        val link: MutableStateFlow<Uri?>,
        val aviso: MutableStateFlow<AvisoDoToque?>,
    )

    internal companion object {
        var configuracaoAtual: Configuracao? = null
        var navAtual: NavHostController? = null
    }
}

class RegistraActivityAceiteDepoisDeVoltar : ExternalResource() {
    override fun before() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(
            ComponentName(app, ActivityAceiteDepoisDeVoltarDeTeste::class.java),
        )
    }
}

/**
 * Quem aceita um turno vê "Turno confirmado!" mesmo que o app tenha sido fechado com o pedido de notificação na tela. A vaga
 * pode ter sido aberta por link, por aviso, pelas candidaturas ou pela lista. Cada caso fecha o app com o estado salvo e o sobe
 * de novo, com o Koin e os modelos novos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h800dp")
class AppNavegacaoAceiteDepoisDeVoltarTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val registraActivityDeTeste = RegistraActivityAceiteDepoisDeVoltar()

    @get:Rule(order = 2)
    val rule = createEmptyComposeRule()

    private enum class NoServidor { ANTES_DO_ACEITE, ACEITO_VAGA_PREENCHIDA, ACEITO_COM_POSICAO }

    private lateinit var link: MutableStateFlow<Uri?>
    private lateinit var aviso: MutableStateFlow<AvisoDoToque?>

    @Before
    fun limparAntes() {
        ControleSessaoNotificacao.resetarParaTestes()
        runCatching { stopKoin() }
    }

    @After
    fun limparDepois() {
        ControleSessaoNotificacao.resetarParaTestes()
        ActivityAceiteDepoisDeVoltarDeTeste.configuracaoAtual = null
        ActivityAceiteDepoisDeVoltarDeTeste.navAtual = null
        runCatching { stopKoin() }
    }

    private fun configurar(noServidor: NoServidor, vagaNaLista: Boolean = false) {
        val sessao = ArmazenamentoDeSessaoEmMemoria().apply { salvarSessao(Sessao("tok", "ref", "bearer", 3600)) }
        val estadoDaVaga = if (noServidor == NoServidor.ACEITO_VAGA_PREENCHIDA) "preenchida" else "publicada"
        val posicoesAbertas = if (noServidor == NoServidor.ACEITO_VAGA_PREENCHIDA) 0 else 1
        val turnoDaConta: suspend (String) -> String? = { vagaId ->
            TURNO_ID.takeIf { vagaId == VAGA_ID && noServidor != NoServidor.ANTES_DO_ACEITE }
        }
        val feed = mockk<FeedVagasViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            every { encontrarVagaPorId(any()) } answers {
                if (vagaNaLista) vagaDaLista(firstArg()).copy(modo = "urgencia") else null
            }
        }
        val turno = ItemTurno(
            turnoId = TURNO_ID,
            posicaoId = "pos-1",
            inicio = Instant.parse("2027-03-01T18:00:00Z"),
            fim = Instant.parse("2027-03-01T23:00:00Z"),
            funcaoNome = "Garçom",
            estabelecimentoNome = "Casa de Teste",
            contraparteId = "e1",
            local = "Asa Norte",
            dataHorarioFormatado = "Seg 01/03 · 15:00–20:00",
            valorFormatado = "R$ 180",
            vagaId = VAGA_ID,
            estado = "confirmada",
        )
        val turnosVm = mockk<MeusTurnosViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(
                EstadoMeusTurnos(
                    status = StatusMeusTurnos.SUCESSO,
                    abaSelecionada = AbaDeTurnos.AGENDADOS,
                    agendados = listOf(turno),
                ),
            )
        }
        val detalhe = """{"id":"$VAGA_ID","funcao":{"id":"f1","nome":"Garçom","categoria":"salao"},"estabelecimento":{"id":"e1","tipo":"estabelecimento","nome":"Casa de Teste","reputacao":{"positivas":1,"total":1,"notas":null,"turnos_considerados":1,"turnos_realizados":1}},"inicio_em":"2027-03-01T18:00:00Z","fim_em":"2027-03-01T23:00:00Z","local":"Asa Norte","regiao_administrativa":"Asa Norte","valor_centavos":18000,"posicoes_abertas":$posicoesAbertas,"inclusos":{"inclui_refeicao":true,"inclui_transporte":false,"exige_material_proprio":false},"modo":"urgencia","estado":"$estadoDaVaga","candidaturas_ativas":0,"observacoes":null}"""
        val aceite = """{"estado":"confirmada","candidatura_id":"c1","posicao_id":"pos-1","turno_id":"$TURNO_ID","contato":null}"""
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine { pedido ->
                val conteudo = when (pedido.url.encodedPath.substringAfterLast('/')) {
                    "candidatar" -> aceite
                    "detalhe_vaga" -> detalhe
                    else -> "[]"
                }
                respond(conteudo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        val servicoVagas = ServicoVagas(cliente)
        val servicoTurnos = ServicoTurnos(cliente)
        val escopo = CoroutineScope(Dispatchers.Unconfined)
        val modulo = module {
            single<ArmazenamentoDeSessao> { sessao }
            single {
                AvaliadorDeDestino(
                    descobrir = { DestinoDaConta.Profissional },
                    guardado = DestinoGuardadoEmMemoria(),
                    sessaoGuardada = { true },
                )
            }
            viewModel { feed }
            viewModel { turnosVm }
            viewModel { MinhasCandidaturasViewModel(buscar = { emptyList() }, escopo = escopo) }
            viewModel { (turnoId: String) ->
                CheckinViewModel(
                    turnoId = turnoId,
                    coordenadaDaVaga = null,
                    servicoTurnos = servicoTurnos,
                    provedorDeLocalizacao = mockk(relaxed = true),
                )
            }
            viewModel { (vagaId: String) ->
                val lida = vagaDoServidor(vagaId).copy(
                    modo = "urgencia",
                    estado = if (vagaId == VAGA_ID) estadoDaVaga else "publicada",
                    posicoesAbertas = if (vagaId == VAGA_ID) posicoesAbertas else 1,
                )
                AberturaDeVagaViewModel(
                    vagaId = vagaId,
                    buscarDetalhe = { lida },
                    buscarTurnoConfirmado = turnoDaConta,
                    escopo = escopo,
                )
            }
            viewModel { params ->
                DetalheVagaViewModel(
                    params.get(),
                    servicoVagas,
                    detalhe = params.getOrNull(),
                    escopo = escopo,
                    buscarTurnoConfirmado = turnoDaConta,
                )
            }
            bloqueioDeAlvoDeTeste()
        }
        link = MutableStateFlow(null)
        aviso = MutableStateFlow(null)
        ActivityAceiteDepoisDeVoltarDeTeste.configuracaoAtual =
            ActivityAceiteDepoisDeVoltarDeTeste.Configuracao(sessao, modulo, link, aviso)
    }

    private fun nav(): NavHostController =
        ActivityAceiteDepoisDeVoltarDeTeste.navAtual ?: error("NavHostController não inicializado")

    private fun rota(): String? = rule.runOnIdle { nav().currentDestination?.route }

    private fun argumento(nome: String): String? = rule.runOnIdle { nav().currentBackStackEntry?.arguments?.getString(nome) }

    private fun esperarRota(vararg aceitas: String) {
        rule.waitUntil(8_000) { rota() in aceitas }
        rule.waitForIdle()
    }

    private fun esperarPedidoDeNotificacao() {
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("dialogo-permissao-notificacao").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tocarAceitar() {
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Aceitar turno").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Aceitar turno").performClick()
        esperarPedidoDeNotificacao()
    }

    private fun peloLink(vagaId: String = VAGA_ID) {
        rule.runOnIdle { link.value = Uri.parse("frila://vagas/$vagaId") }
        esperarRota(Rotas.DETALHE)
    }

    private fun peloAviso() {
        rule.runOnIdle { aviso.value = AvisoDoToque("vaga", vagaId = VAGA_ID) }
        esperarRota(Rotas.DETALHE)
    }

    private fun pelasCandidaturas() {
        rule.runOnIdle { nav().navigate(Rotas.MINHAS_CANDIDATURAS) }
        rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
    }

    private fun pelaLista() {
        rule.runOnIdle { nav().navigate(Rotas.detalhe(VAGA_ID)) }
    }

    /**
     * O sistema guarda o estado salvo serializado: o processo novo recebe uma cópia, e não os objetos do anterior, que ainda
     * mudam quando a Activity dele é destruída.
     */
    private fun comoOSistemaGuarda(estado: Bundle): Bundle {
        val gravado = Parcel.obtain()
        val lido = Parcel.obtain()
        try {
            gravado.writeBundle(estado)
            val bytes = gravado.marshall()
            lido.unmarshall(bytes, 0, bytes.size)
            lido.setDataPosition(0)
            return checkNotNull(lido.readBundle(ComponentActivity::class.java.classLoader))
        } finally {
            gravado.recycle()
            lido.recycle()
        }
    }

    /** Aceita o turno, fecha o app com o pedido de notificação na tela e o sobe de novo com o estado salvo. */
    private fun aceitarFecharEVoltar(
        noServidorDepois: NoServidor = NoServidor.ACEITO_VAGA_PREENCHIDA,
        vagaNaListaAntes: Boolean = false,
        abrirAVaga: () -> Unit,
    ): ActivityController<ActivityAceiteDepoisDeVoltarDeTeste> {
        val estadoSalvo = Bundle()
        var guardado: Bundle? = null
        configurar(NoServidor.ANTES_DO_ACEITE, vagaNaListaAntes)
        val antes = Robolectric.buildActivity(ActivityAceiteDepoisDeVoltarDeTeste::class.java).setup()
        try {
            esperarRota(Rotas.FEED)
            abrirAVaga()
            tocarAceitar()
            assertEquals(Rotas.DETALHE, rota())
            antes.saveInstanceState(estadoSalvo)
            guardado = comoOSistemaGuarda(estadoSalvo)
        } finally {
            antes.pause().stop().destroy()
            ActivityAceiteDepoisDeVoltarDeTeste.navAtual = null
            runCatching { stopKoin() }
        }
        // Num processo novo, o que só vivia em memória começa do zero.
        ControleSessaoNotificacao.resetarParaTestes()
        configurar(noServidorDepois)
        return Robolectric.buildActivity(ActivityAceiteDepoisDeVoltarDeTeste::class.java)
            .create(guardado)
            .start()
            .resume()
            .visible()
    }

    private fun ActivityController<ActivityAceiteDepoisDeVoltarDeTeste>.encerrarAoFim(bloco: () -> Unit) {
        try {
            bloco()
        } finally {
            pause().stop().destroy()
        }
    }

    private fun esperarTurnoConfirmado() {
        esperarRota(Rotas.TURNO_CONFIRMADO, Rotas.TURNO_AVISO)
        assertEquals(Rotas.TURNO_CONFIRMADO, rota())
    }

    private fun abrirOTurnoPeloBotao() {
        rule.onNode(hasText("Ver meu turno") or hasText("Ver meus turnos")).performClick()
        esperarRota(Rotas.TURNO_AVISO, Rotas.MEUS_TURNOS)
        assertEquals(Rotas.TURNO_AVISO, rota())
        assertEquals(TURNO_ID, argumento("turnoId"))
    }

    private fun voltar(controller: ActivityController<ActivityAceiteDepoisDeVoltarDeTeste>) {
        rule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `pelo link, depois de voltar ao app aparece Turno confirmado e o botao abre aquele turno`() {
        aceitarFecharEVoltar { peloLink() }.encerrarAoFim {
            esperarTurnoConfirmado()
            abrirOTurnoPeloBotao()
        }
    }

    @Test
    fun `pelo aviso, depois de voltar ao app aparece Turno confirmado e o voltar vai para as vagas`() {
        val controller = aceitarFecharEVoltar { peloAviso() }
        controller.encerrarAoFim {
            esperarTurnoConfirmado()
            voltar(controller)
            esperarRota(Rotas.FEED)
        }
    }

    @Test
    fun `pelas candidaturas, depois de voltar ao app aparece Turno confirmado e o voltar vai para elas`() {
        val controller = aceitarFecharEVoltar { pelasCandidaturas() }
        controller.encerrarAoFim {
            esperarTurnoConfirmado()
            voltar(controller)
            esperarRota(Rotas.MINHAS_CANDIDATURAS)
        }
    }

    @Test
    fun `com posicao ainda aberta, o pedido de notificacao volta e o botao abre aquele turno`() {
        aceitarFecharEVoltar(noServidorDepois = NoServidor.ACEITO_COM_POSICAO) { peloLink() }.encerrarAoFim {
            esperarPedidoDeNotificacao()
            rule.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            esperarTurnoConfirmado()
            abrirOTurnoPeloBotao()
        }
    }

    @Test
    fun `pela lista, o pedido de notificacao volta e leva a Turno confirmado`() {
        aceitarFecharEVoltar(vagaNaListaAntes = true) { pelaLista() }.encerrarAoFim {
            esperarPedidoDeNotificacao()
            rule.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            esperarTurnoConfirmado()
        }
    }

    @Test
    fun `pela lista, depois de voltar ao app o botao abre aquele turno`() {
        aceitarFecharEVoltar(vagaNaListaAntes = true) { pelaLista() }.encerrarAoFim {
            esperarPedidoDeNotificacao()
            rule.onNodeWithTag("botao-agora-nao-notificacoes").performClick()
            esperarTurnoConfirmado()
            abrirOTurnoPeloBotao()
        }
    }

    @Test
    fun `depois de voltar ao app, o pedido de notificacao aparece no proximo aceite`() {
        aceitarFecharEVoltar { peloLink() }.encerrarAoFim {
            esperarRota(Rotas.TURNO_CONFIRMADO, Rotas.TURNO_AVISO)
            rule.runOnIdle { nav().popBackStack(Rotas.FEED, inclusive = false) }
            esperarRota(Rotas.FEED)
            peloLink(OUTRA_VAGA_ID)
            tocarAceitar()
        }
    }

    @Test
    fun `sem aceite nesta tela, o link de vaga com turno confirmado abre Meu turno`() {
        configurar(NoServidor.ACEITO_VAGA_PREENCHIDA)
        Robolectric.buildActivity(ActivityAceiteDepoisDeVoltarDeTeste::class.java).setup().encerrarAoFim {
            esperarRota(Rotas.FEED)
            rule.runOnIdle { link.value = Uri.parse("frila://vagas/$VAGA_ID") }
            esperarRota(Rotas.TURNO_AVISO)
            assertEquals(TURNO_ID, argumento("turnoId"))
        }
    }

    private companion object {
        const val VAGA_ID = "40000000-0000-4000-8000-00000000000a"
        const val OUTRA_VAGA_ID = "40000000-0000-4000-8000-00000000000b"
        const val TURNO_ID = "60000000-0000-4000-8000-00000000000a"
    }
}
