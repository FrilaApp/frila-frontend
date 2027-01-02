package br.com.frila.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.regra.AtualizacaoAutomatica
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.EstadoAvaliacao
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.RegistrosEmAndamento
import br.com.frila.feature.turnos.TextosACaminho
import br.com.frila.feature.turnos.TextosCheckin
import br.com.frila.feature.turnos.TextosTurnoNaoEncontrado
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.time.Instant
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reler não pode piorar o que a tela já sabe: sem rede, o que o servidor mandou fica, e a pessoa fica sabendo que não
 * atualizou; o turno que veio e não pôde ser lido não some calado. Cada teste chega por um caminho que o app tem.
 *
 * Pilha real (navegação, ViewModels, um repositório por tela criado como o app cria, cópia em arquivo, fila em arquivo,
 * serviço e cliente) contra um servidor de mentira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
class ReleituraDeTurnosTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 2)
    val pasta = TemporaryFolder()

    private lateinit var nav: NavHostController

    private val semConexao = "Sem conexão. Verifique sua internet e tente de novo."
    private val falhaGeral = "Não foi possível carregar seus turnos. Tente de novo em instantes."
    private val naoCarregados = "Não deu para carregar todos os turnos."
    private val tentar = "Tentar novamente"
    private val naoEncontrado = TextosTurnoNaoEncontrado.NAO_ENCONTRADO_TITULO
    private val semAgendado = "Nenhum turno confirmado"
    private val semHistorico = "Nenhum turno no histórico"
    private val avisoDeCache = "Modo offline: exibindo dados salvos anteriormente."
    private val guardadoNoAparelho = "está guardado neste aparelho"

    private fun turno(id: String, casa: String, estado: String = "confirmada", ano: Int = 2031, inicio: String? = null, fim: String? = null) = """
        {"id": "$id", "posicao_id": "p-$id",
         "vaga": {"id": "v-$id", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "${inicio ?: "$ano-11-01T21:00:00Z"}", "fim_em": "${fim ?: "$ano-11-02T03:00:00Z"}", "valor_centavos": 16000},
         "contraparte": {"id": "e-$id", "tipo": "estabelecimento", "nome": "$casa",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
         "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": null, "checkin_tipo": null,
         "checkin_distancia_m": null, "checkin_confirmado_em": null,
         "checkout_em": ${if (estado == "cumprida") "\"$ano-11-02T03:00:00Z\"" else "null"}, "checkout_distancia_m": null,
         "verificacao": "pendente", "valor_acordado_centavos": 16000, "pode_avaliar": false,
         "estado": "$estado", "avaliacao": null, "cancelamento": null}
    """

    /** Um turno que já começou, no relógio do aparelho: é quando o cartão mostra a chegada. */
    private val emAndamento = turno(
        "t1", "Bar do Zé",
        inicio = Instant.now().minusSeconds(600).toString(), fim = Instant.now().plusSeconds(18_000).toString(),
    )

    /** Um turno de 2020 já saiu da cópia do aparelho, que só guarda até 24 h depois do fim. */
    private val antigo = turno("h1", "Bar Antigo", estado = "cumprida", ano = 2020)
    private val agendado = turno("t1", "Bar do Zé")

    /** Linha que o servidor mandou e o app não consegue ler. */
    private fun ilegivel(id: String, estado: String = "confirmada") = turno(id, "Casa Ilegível", estado, inicio = "ontem")

    private fun lista(vararg turnos: String) = turnos.joinToString(",", "[", "]")

    private class Resposta(val status: HttpStatusCode, val corpo: String)

    private var resposta = Resposta(HttpStatusCode.OK, "[]")
    private val falhaDoServidor = Resposta(HttpStatusCode.InternalServerError, """{"code":"erro","message":"x"}""")

    private fun servidorResponde(vararg turnos: String) {
        resposta = Resposta(HttpStatusCode.OK, lista(*turnos))
    }

    private val rede = MonitorDeConectividadeFalso()
    private val pedidos = AtomicInteger()

    /** Cada leitura de uma tela que terminou, com resposta ou sem rede. */
    private val leituras = AtomicInteger()

    private class LeituraPresa {
        val chegou = CompletableDeferred<Unit>()
        val portao = CompletableDeferred<Unit>()
    }

    /** Quando não nulo, o próximo `meus_turnos` que chegar ao servidor fica no ar até o portão abrir. */
    private val aPrender = AtomicReference<LeituraPresa?>()
    private val cliente = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        monitorDeConectividade = rede,
        engine = MockEngine { pedido ->
            pedidos.incrementAndGet()
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (pedido.url.encodedPath.substringAfterLast('/')) {
                "cancelar_posicao" -> respond("""{"posicao_id":"p-t1","falta":false,"reaberta":true}""", HttpStatusCode.OK, json)
                "avisar_a_caminho" -> respond("""{"turno_id":"t1","a_caminho_em":"${Instant.now()}"}""", HttpStatusCode.OK, json)
                else -> {
                    // O que vai na resposta é o do momento do pedido, mesmo que ela só saia depois.
                    val noPedido = resposta
                    aPrender.getAndSet(null)?.let {
                        it.chegou.complete(Unit)
                        it.portao.await()
                    }
                    respond(noPedido.corpo, noPedido.status, json)
                }
            }
        },
    )
    /** Os registros de presença da sessão, alimentados por toda leitura dos turnos, como o app liga. */
    private val registros = RegistrosEmAndamento()
    private val servico = ServicoTurnos({ registros.leitura() }) { cliente }
    private val cache by lazy { CacheVagasDaSessao(pasta.root) }
    private val sessaoDaCopia by lazy {
        SessaoComCacheVagas(ArmazenamentoDeSessaoEmMemoria(), cache).apply { salvarSessao(sessaoDe("pessoa-sintetica-a")) }
    }

    private fun sessaoDe(pessoa: String) = Sessao(
        "cabecalho." + Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"$pessoa"}""".toByteArray()) +
            ".assinatura-sintetica",
        "ref", "bearer", 3600,
    )

    /** O repositório de uma tela, como o grafo do app o cria: um por modelo. */
    private fun repositorio() = cache.criarTurnos(sessaoDaCopia) {
        try {
            servico.listarMeusTurnos()
        } finally {
            leituras.incrementAndGet()
        }
    }
    private val fila by lazy { FilaDeAcoes(File(pasta.root, "fila.json")) }
    private var agora = Instant.parse("2031-10-01T12:00:00Z")
    private val atualizacao = AtualizacaoAutomatica(sessao = { "conta-1" }, relogio = { agora }, esperar = {})

    private fun semRede() = rede.definirStatus(StatusConectividade.SEM_CONEXAO)

    private fun redeDeVolta() = rede.definirStatus(StatusConectividade.CONECTADO)

    /** O que o app guardou na última vez que falou com o servidor, antes de ser fechado. */
    private fun guardarNoAparelho(vararg turnos: String) {
        servidorResponde(*turnos)
        val arquivo = arquivoCacheTurnos(pasta.root, sessaoDaCopia.obterSessao())!!
        runBlocking { RepositorioTurnos(arquivo, buscarNaRede = servico::listarMeusTurnos).listar() }
    }

    private fun montar() {
        val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
            every { estaAutenticado() } returns false
            every { isBiometriaAtivada() } returns false
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val avaliacao = mockk<AvaliacaoViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoAvaliacao()) }
        val localizacao = mockk<ProvedorDeLocalizacao>(relaxed = true)
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single { atualizacao }
                        viewModel { entrada }
                        viewModel { avaliacao }
                        viewModel {
                            MeusTurnosViewModel(
                                servico, repositorioTurnos = repositorio(), filaDeAcoes = fila, contaAtual = { "conta-1" },
                            )
                        }
                        viewModel { (turnoId: String, ponto: Coordenada?) ->
                            CheckinViewModel(
                                turnoId, ponto, servico, localizacao, filaDeAcoes = fila, contaAtual = { "conta-1" },
                                registros = registros,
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
                )
            }
        }
        rule.waitForIdle()
    }

    // ---- Caminhos ----

    private fun abrirMeusTurnos() {
        montar()
        rule.runOnIdle { nav.navigate(Rotas.MEUS_TURNOS) }
        rule.waitForIdle()
    }

    private fun abrirPeloLink(turnoId: String) {
        montar()
        rule.runOnIdle {
            nav.handleDeepLink(
                Intent(Intent.ACTION_VIEW, Uri.parse("frila://meus_turnos/$turnoId"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
        rule.waitForIdle()
    }

    /** O segundo aviso, com a tela de turno já aberta: o de outro turno entra numa tela nova, por cima, como no toque de verdade. */
    private fun tocarOutroAviso(turnoId: String) {
        rule.runOnIdle { nav.abrirRota(Rotas.turnoAviso(turnoId)) }
        rule.waitForIdle()
    }

    private fun voltar() {
        rule.runOnIdle { nav.popBackStack() }
        rule.waitForIdle()
    }

    private fun irAAvaliacaoEVoltar() {
        rule.runOnIdle { nav.navigate(Rotas.avaliacao("t1")) }
        rule.waitForIdle()
        rule.runOnIdle { nav.popBackStack() }
        rule.waitForIdle()
    }

    private fun lerDeNovo(caminho: () -> Unit) {
        val antes = leituras.get()
        caminho()
        // Conta a leitura que voltou do serviço. Sem rede e com a lista na sessão, o resto roda logo, na thread do teste; nos
        // outros casos, o teste ainda espera pelo que a tela passa a dizer.
        rule.waitUntil(5_000) { rule.runOnIdle { }; leituras.get() > antes }
        rule.waitForIdle()
    }

    /**
     * Dispara uma leitura por [caminho] e a deixa no ar, com a resposta que o servidor tem agora; devolve quem a solta.
     * Falha se nenhuma ficou presa.
     */
    private fun prenderLeitura(caminho: () -> Unit): () -> Unit {
        val presa = LeituraPresa()
        aPrender.set(presa)
        caminho()
        rule.waitUntil(5_000) { rule.runOnIdle { }; presa.chegou.isCompleted }
        val terminadas = leituras.get()
        return {
            assertEquals("a leitura tinha de estar no ar até aqui", terminadas, leituras.get())
            presa.portao.complete(Unit)
            rule.waitUntil(5_000) { rule.runOnIdle { }; leituras.get() > terminadas }
            rule.waitForIdle()
        }
    }

    /** O gesto começa na lista, como o dedo: nos filtros de cima não há o que arrastar. */
    private fun puxar() = lerDeNovo {
        rule.onNodeWithTag("lista-de-turnos").performTouchInput { swipeDown(endY = bottom + 1_000f) }
    }

    private fun sairEVoltarDoSegundoPlano() = lerDeNovo {
        agora = agora.plusSeconds(120)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun avisarPorPush() {
        agora = agora.plusSeconds(120)
        rule.runOnIdle { atualizacao.avisoChegou() }
    }

    private fun chegarPush() = lerDeNovo(::avisarPorPush)

    // ---- O que a tela diz ----

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun contarTrecho(texto: String) = rule.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().size

    private fun esperar(texto: String) {
        runCatching { rule.waitUntil(5_000) { contar(texto) > 0 } }.getOrElse {
            throw AssertionError(
                "não apareceu '$texto'; na tela: sem conexão=${contar(semConexao)}, cópia=${contar(avisoDeCache)}, " +
                    "não encontramos=${contar(naoEncontrado)}, nenhum confirmado=${contar(semAgendado)}, " +
                    "histórico vazio=${contar(semHistorico)}, Bar do Zé=${contar("Bar do Zé")}, Bar Antigo=${contar("Bar Antigo")}",
            )
        }
    }

    private fun aba(nome: String) {
        rule.onNodeWithText(nome).performClick()
        rule.waitForIdle()
    }

    private fun semAfirmar() {
        assertEquals(0, contar(naoEncontrado))
        assertEquals(0, contar(semAgendado))
        assertEquals(0, contar(semHistorico))
    }

    private fun conferirAgendadoEHistoricoNaTela() {
        aba("Agendados")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        aba("Histórico")
        rule.onNodeWithText("Bar Antigo").assertIsDisplayed()
        aba("Agendados")
    }

    private fun abrirComAgendadoEHistorico() {
        servidorResponde(agendado, antigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        semRede()
    }

    // ---- Sem rede, o que o servidor mandou fica ----

    @Test
    fun `puxar sem rede mantem a lista e o historico e diz que nao atualizou`() {
        abrirComAgendadoEHistorico()

        puxar()

        esperar(semConexao)
        assertEquals(0, contar(avisoDeCache))
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `voltar de outra tela sem rede mantem a lista e o historico`() {
        abrirComAgendadoEHistorico()

        irAAvaliacaoEVoltar()

        esperar(semConexao)
        assertEquals(0, contar(avisoDeCache))
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `voltar do segundo plano sem rede nao troca a lista pela copia`() {
        abrirComAgendadoEHistorico()

        sairEVoltarDoSegundoPlano()

        assertEquals(0, contar(avisoDeCache))
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `um push sem rede nao troca a lista pela copia`() {
        abrirComAgendadoEHistorico()

        chegarPush()

        assertEquals(0, contar(avisoDeCache))
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `puxar com o servidor falhando mantem a lista e diz a falha`() {
        servidorResponde(agendado, antigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        resposta = falhaDoServidor

        puxar()

        esperar(falhaGeral)
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `o aviso de que nao atualizou sai quando uma leitura volta a dar certo`() {
        abrirComAgendadoEHistorico()
        puxar()
        esperar(semConexao)

        redeDeVolta()
        chegarPush()

        rule.waitUntil(5_000) { contar(semConexao) == 0 }
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
    }

    @Test
    fun `quem so tinha o historico antigo e puxa sem rede continua vendo o historico`() {
        servidorResponde(antigo)
        abrirMeusTurnos()
        esperar(semAgendado)
        aba("Histórico")
        semRede()

        puxar()

        esperar(semConexao)
        rule.onNodeWithText("Bar Antigo").assertIsDisplayed()
    }

    @Test
    fun `puxar sem rede no turno aberto por aviso mantem o turno e diz que nao atualizou`() {
        servidorResponde(agendado, antigo)
        abrirPeloLink("t1")
        esperar("Bar do Zé")
        semRede()

        puxar()

        esperar(semConexao)
        assertEquals(0, contar(avisoDeCache))
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
    }

    @Test
    fun `segundo aviso sem rede - a tela nova e a de baixo mostram o que a sessao leu e dizem que nao atualizou`() {
        servidorResponde(agendado, turno("t2", "Cantina Nova"), antigo)
        abrirPeloLink("t1")
        esperar("Bar do Zé")
        semRede()

        tocarOutroAviso("t2")

        esperar(semConexao)
        rule.onNodeWithText("Cantina Nova").assertIsDisplayed()
        assertEquals(0, contar(avisoDeCache))
        assertEquals(0, contar(naoEncontrado))

        voltar()

        esperar(semConexao)
        assertEquals(0, contar(avisoDeCache))
        conferirAgendadoEHistoricoNaTela()
    }

    // ---- Uma lista só por sessão ----

    @Test
    fun `de volta sem rede, a tela de baixo mostra o que a de cima leu`() {
        servidorResponde()
        abrirMeusTurnos()
        esperar(semAgendado)
        servidorResponde(agendado, antigo)
        tocarOutroAviso("t1")
        esperar("Bar do Zé")
        semRede()

        voltar()

        esperar(semConexao)
        semAfirmar()
        conferirAgendadoEHistoricoNaTela()
    }

    @Test
    fun `de volta sem rede, o turno que a tela de cima leu como cancelado sai dos agendados`() {
        servidorResponde(agendado, antigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        servidorResponde(turno("t1", "Bar do Zé", estado = "cancelada"), turno("t2", "Cantina Nova"), antigo)
        tocarOutroAviso("t2")
        esperar("Cantina Nova")
        semRede()

        voltar()

        esperar(semConexao)
        rule.onNodeWithText("Cantina Nova").assertIsDisplayed()
        assertEquals(0, contar("Bar do Zé"))
        aba("Histórico")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText("Bar Antigo").assertIsDisplayed()
    }

    @Test
    fun `aba vazia que nao deu para conferir e falha com nova tentativa`() {
        servidorResponde(antigo)
        abrirMeusTurnos()
        esperar(semAgendado)
        semRede()

        irAAvaliacaoEVoltar()

        esperar(semConexao)
        esperar(tentar)
        semAfirmar()
        aba("Histórico")
        rule.onNodeWithText("Bar Antigo").assertIsDisplayed()
    }

    @Test
    fun `a lista pertence a sessao`() {
        servidorResponde(agendado)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        rule.runOnIdle { sessaoDaCopia.salvarSessao(sessaoDe("pessoa-sintetica-b")) }
        semRede()

        tocarOutroAviso("t1")

        esperar(semConexao)
        assertEquals(0, contar("Bar do Zé"))
        semAfirmar()
    }

    @Test
    fun `a chegada lida por outra tela continua na de baixo, sem rede`() {
        guardarChegada()
        servidorResponde(emAndamento)
        abrirMeusTurnos()
        rule.waitUntil(5_000) { contarTrecho(guardadoNoAparelho) == 1 }
        fila.remover(fila.pendentes().single().id)
        servidorResponde(
            emAndamento
                .replace("\"checkin_em\": null, \"checkin_tipo\": null",
                    "\"checkin_em\": \"${Instant.now().minusSeconds(200)}\", \"checkin_tipo\": \"geolocalizado\"")
                .replace("\"verificacao\": \"pendente\"", "\"verificacao\": \"verificado\""),
        )
        tocarOutroAviso("t1")
        rule.waitUntil(5_000) { contarTrecho("Check-in verificado") > 0 }
        semRede()

        voltar()

        esperar(semConexao)
        rule.waitUntil(5_000) { contarTrecho("Check-in verificado") > 0 }
        assertEquals(0, contar(TextosCheckin.BOTAO_FAZER_CHECKIN))
    }

    @Test
    fun `segundo aviso sem rede de um turno que nao esta na lista - nao diz que ele nao existe`() {
        servidorResponde(agendado)
        abrirPeloLink("t1")
        esperar("Bar do Zé")
        semRede()

        tocarOutroAviso("t9")

        esperar(semConexao)
        esperar(tentar)
        semAfirmar()
    }

    @Test
    fun `segundo aviso sem rede depois de o servidor ter dito que nao havia turno - nao diz que nao encontrou`() {
        servidorResponde()
        abrirPeloLink("t1")
        esperar(naoEncontrado)
        semRede()

        tocarOutroAviso("t2")

        esperar(semConexao)
        assertEquals(0, contar(naoEncontrado))
    }

    @Test
    fun `app aberto sem rede com a copia toda vencida - nao diz que nao ha turno`() {
        guardarNoAparelho(antigo)
        semRede()

        abrirMeusTurnos()

        esperar(semConexao)
        semAfirmar()
    }

    @Test
    fun `na troca de conta a tela que ainda esta aberta nao anuncia que nao ha turno`() {
        servidorResponde(agendado)
        abrirMeusTurnos()
        esperar("Bar do Zé")

        rule.runOnIdle { sessaoDaCopia.salvarSessao(sessaoDe("pessoa-sintetica-b")) }
        rule.waitForIdle()

        assertEquals(0, contar("Bar do Zé"))
        semAfirmar()
    }

    // ---- O que o servidor aceitou fica, mesmo sem nova leitura ----

    private val doisAgendadosEUmAntigo get() = arrayOf(agendado, turno("t2", "Cantina Nova"), antigo)

    private fun cancelarOPrimeiro() {
        rule.onNode(hasText("Cancelar turno") and hasAnyAncestor(hasTestTag("cartao-turno-t1"))).performScrollTo().performClick()
        esperar("Confirmar cancelamento")
        rule.onNodeWithText("Imprevisto pessoal").performScrollTo().performClick()
        rule.onNodeWithText("Confirmar cancelamento").performClick()
        rule.waitUntil(5_000) { rule.runOnIdle { }; contar("Confirmar cancelamento") == 0 && contar("Bar do Zé") == 0 }
    }

    private fun conferirCanceladoNasDuasAbas(turnosDePe: Int = 1) {
        aba("Agendados")
        rule.onNodeWithText("Cantina Nova").assertIsDisplayed()
        assertEquals(0, contar("Bar do Zé"))
        assertEquals("só quem segue de pé pode ser cancelado", turnosDePe, contar("Cancelar turno"))
        aba("Histórico")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        assertEquals(0, contar("Cancelar turno"))
        aba("Agendados")
    }

    @Test
    fun `cancelado com rede continua cancelado ao voltar ao app sem sinal e ao puxar`() {
        servidorResponde(*doisAgendadosEUmAntigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        cancelarOPrimeiro()
        semRede()

        sairEVoltarDoSegundoPlano()
        conferirCanceladoNasDuasAbas()

        puxar()
        conferirCanceladoNasDuasAbas()
    }

    @Test
    fun `cancelado numa tela continua cancelado na que se abre sem rede`() {
        servidorResponde(*doisAgendadosEUmAntigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        cancelarOPrimeiro()
        semRede()

        tocarOutroAviso("t2")

        esperar(semConexao)
        conferirCanceladoNasDuasAbas()
    }

    @Test
    fun `leitura no ar na hora do cancelamento entra inteira, com o turno novo, e o cancelado segue cancelado`() {
        servidorResponde(*doisAgendadosEUmAntigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        servidorResponde(*doisAgendadosEUmAntigo, turno("t3", "Casa Nova"))
        val soltar = prenderLeitura(::avisarPorPush)

        cancelarOPrimeiro()
        assertEquals(0, contar("Casa Nova"))
        soltar()

        esperar("Casa Nova")
        conferirCanceladoNasDuasAbas(turnosDePe = 2)
        semRede()
        puxar()
        conferirCanceladoNasDuasAbas(turnosDePe = 2)

        tocarOutroAviso("t3")

        esperar(semConexao)
        rule.onNodeWithText("Casa Nova").assertIsDisplayed()
        assertEquals(0, contar(naoEncontrado))
        assertEquals(0, contar("Bar do Zé"))
    }

    @Test
    fun `quem avisou que esta a caminho continua avisado sem sinal`() {
        val daquiAPouco = turno(
            "t1", "Bar do Zé",
            inicio = Instant.now().plusSeconds(3_600).toString(), fim = Instant.now().plusSeconds(25_200).toString(),
        )
        servidorResponde(daquiAPouco, antigo)
        abrirMeusTurnos()
        esperar(TextosACaminho.BOTAO)
        rule.onNodeWithText(TextosACaminho.BOTAO).performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.runOnIdle { }; contar(TextosACaminho.BOTAO) == 0 }
        semRede()

        sairEVoltarDoSegundoPlano()
        assertEquals(0, contar(TextosACaminho.BOTAO))

        puxar()
        assertEquals(0, contar(TextosACaminho.BOTAO))
    }

    @Test
    fun `cancelamento guardado e aceito no reenvio sai dos agendados na tela a vista, sem nova leitura`() {
        servidorResponde(*doisAgendadosEUmAntigo)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        semRede()
        rule.onNode(hasText("Cancelar turno") and hasAnyAncestor(hasTestTag("cartao-turno-t1"))).performScrollTo().performClick()
        esperar("Confirmar cancelamento")
        rule.onNodeWithText("Imprevisto pessoal").performScrollTo().performClick()
        rule.onNodeWithText("Confirmar cancelamento").performClick()
        rule.waitUntil(5_000) { rule.runOnIdle { }; fila.pendentes().size == 1 }
        val lidas = leituras.get()

        redeDeVolta()
        reenviarCancelamentos()

        rule.waitUntil(5_000) { rule.runOnIdle { }; contar("Bar do Zé") == 0 }
        conferirCanceladoNasDuasAbas()
        assertEquals(lidas, leituras.get())
    }

    /** O reenvio como o app o liga: o aceite entra na lista da sessão antes de a ação sair da fila. */
    private fun reenviarCancelamentos() {
        val copia = repositorio()
        val sincronizador = SincronizadorDeAcoes(
            fila, { "conta-1" },
            mapOf(
                TipoAcaoPendente.CANCELAMENTO_POSICAO to { acao ->
                    val daGeracao = copia.geracaoDaSessao()
                    servico.cancelarPosicao(checkNotNull(acao.alvoId), checkNotNull(acao.motivo))
                    copia.aceitar(daGeracao, checkNotNull(acao.turnoId)) { it.copy(estado = "cancelada") }
                },
            ),
        )
        runBlocking { sincronizador.sincronizar() }
    }

    // ---- A linha que não deu para ler ----

    @Test
    fun `um turno ilegivel nao esconde os outros e a tela diz que falta`() {
        servidorResponde(agendado, ilegivel("t2"))

        abrirMeusTurnos()

        esperar("Bar do Zé")
        esperar(naoCarregados)
        aba("Histórico")
        assertEquals(0, contar(naoCarregados))
        rule.onNodeWithText(semHistorico).assertIsDisplayed()
    }

    @Test
    fun `so o turno ilegivel - a aba nao diz que nao ha turno, e da como tentar de novo`() {
        servidorResponde(ilegivel("t2"))

        abrirMeusTurnos()

        esperar(falhaGeral)
        assertEquals(0, contar(semAgendado))
        servidorResponde(turno("t2", "Cantina Nova"))
        rule.onNodeWithText(tentar).performClick()
        esperar("Cantina Nova")
    }

    @Test
    fun `turno ilegivel no historico e dito no historico`() {
        servidorResponde(agendado, ilegivel("h2", "cumprida"))

        abrirMeusTurnos()

        esperar("Bar do Zé")
        assertEquals(0, contar(naoCarregados))
        aba("Histórico")
        esperar(falhaGeral)
        assertEquals(0, contar(semHistorico))
    }

    @Test
    fun `estado que o app nao conhece nao some calado`() {
        servidorResponde(agendado, turno("t3", "Casa Nova", estado = "remarcada"))

        abrirMeusTurnos()

        esperar("Bar do Zé")
        esperar(naoCarregados)
    }

    @Test
    fun `puxar e o servidor passa a mandar um turno ilegivel - a tela diz que falta`() {
        servidorResponde(agendado)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        servidorResponde(agendado, ilegivel("t2"))

        puxar()

        esperar(naoCarregados)
    }

    @Test
    fun `um push que traz um turno ilegivel tambem e dito`() {
        servidorResponde(agendado)
        abrirMeusTurnos()
        esperar("Bar do Zé")
        servidorResponde(agendado, ilegivel("t2"))

        chegarPush()

        esperar(naoCarregados)
    }

    @Test
    fun `aviso de um turno ilegivel - nao diz que nao encontrou, e tentar de novo abre quando da para ler`() {
        servidorResponde(agendado, ilegivel("t2"))
        abrirPeloLink("t2")

        esperar(falhaGeral)
        assertEquals(0, contar(naoEncontrado))

        servidorResponde(agendado, turno("t2", "Cantina Nova"))
        rule.onNodeWithText(tentar).performClick()
        esperar("Cantina Nova")
    }

    @Test
    fun `aviso de um turno ilegivel sem nenhum outro - tambem nao diz que nao encontrou`() {
        servidorResponde(ilegivel("t2"))

        abrirPeloLink("t2")

        esperar(falhaGeral)
        assertEquals(0, contar(naoEncontrado))
    }

    @Test
    fun `aviso de um turno que o servidor nao mandou continua dizendo que nao encontrou`() {
        servidorResponde(agendado, ilegivel("t2"))

        abrirPeloLink("t9")

        esperar(naoEncontrado)
    }

    @Test
    fun `linha ilegivel na copia do aparelho tambem e dita`() {
        guardarNoAparelho(agendado, ilegivel("t2"))
        semRede()

        abrirMeusTurnos()

        esperar("Bar do Zé")
        esperar(naoCarregados)
        rule.onNodeWithText(avisoDeCache).assertIsDisplayed()
    }

    // ---- A chegada guardada ----

    private fun guardarChegada() = fila.enfileirar(
        AcaoPendente(TipoAcaoPendente.CHECKIN, "conta-1", Instant.now().minusSeconds(300).toString(), turnoId = "t1"),
    )

    @Test
    fun `chegada guardada continua ao alcance depois de tentar de novo sem sinal`() {
        guardarNoAparelho(emAndamento)
        guardarChegada()
        semRede()
        abrirPeloLink("t9")
        esperar(semConexao)

        rule.onNodeWithText(tentar).performClick()
        esperar(semConexao)
        rule.runOnIdle { nav.navigate(Rotas.MEUS_TURNOS) }

        esperar("Bar do Zé")
        rule.waitUntil(5_000) { contarTrecho(guardadoNoAparelho) == 1 }
        aba("Histórico")
        rule.onNodeWithText(tentar).performClick()
        aba("Agendados")
        rule.waitUntil(5_000) { contarTrecho(guardadoNoAparelho) == 1 }
        assertEquals(listOf("t1"), fila.pendentes().map { it.turnoId })
    }

    @Test
    fun `chegada guardada continua no cartao depois de puxar sem rede`() {
        guardarChegada()
        servidorResponde(emAndamento)
        abrirMeusTurnos()
        rule.waitUntil(5_000) { contarTrecho(guardadoNoAparelho) == 1 }
        semRede()

        puxar()

        esperar(semConexao)
        rule.waitUntil(5_000) { contarTrecho(guardadoNoAparelho) == 1 }
        assertEquals(listOf("t1"), fila.pendentes().map { it.turnoId })
    }
}
