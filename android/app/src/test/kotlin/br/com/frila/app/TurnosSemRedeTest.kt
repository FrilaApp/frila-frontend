package br.com.frila.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.TextosTurnoNaoEncontrado
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 * O que não foi lido não se afirma: sem resposta do servidor, o app não diz que o turno não existe nem que não há turno.
 * Pilha real (navegação, ViewModel, repositório com cache em arquivo, serviço e cliente) contra um servidor de mentira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2000dp")
class TurnosSemRedeTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 2)
    val pasta = TemporaryFolder()

    private lateinit var nav: NavHostController

    private val semConexao = "Sem conexão. Verifique sua internet e tente de novo."
    private val falhaGeral = "Não foi possível carregar seus turnos. Tente de novo em instantes."
    private val tentar = "Tentar novamente"
    private val naoEncontrado = TextosTurnoNaoEncontrado.NAO_ENCONTRADO_TITULO
    private val semAgendado = "Nenhum turno confirmado"
    private val semHistorico = "Nenhum turno no histórico"
    private val avisoDeCache = "Modo offline: exibindo dados salvos anteriormente."

    private fun turno(id: String, casa: String, estado: String = "confirmada") = """
        {"id": "$id", "posicao_id": "p-$id",
         "vaga": {"id": "v-$id", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
         "contraparte": {"id": "e-$id", "tipo": "estabelecimento", "nome": "$casa",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
         "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": null, "checkin_tipo": null,
         "checkin_distancia_m": null, "checkin_confirmado_em": null,
         "checkout_em": ${if (estado == "cumprida") "\"2031-11-02T03:00:00Z\"" else "null"}, "checkout_distancia_m": null,
         "verificacao": "pendente", "valor_acordado_centavos": 16000, "pode_avaliar": false,
         "estado": "$estado", "avaliacao": null, "cancelamento": null}
    """

    private fun lista(vararg turnos: String) = turnos.joinToString(",", "[", "]")

    private class Resposta(val status: HttpStatusCode, val corpo: String, val tipo: String = "application/json")

    private var resposta = Resposta(HttpStatusCode.OK, "[]")
    private val falhaDoServidor = Resposta(HttpStatusCode.InternalServerError, """{"code":"erro","message":"x"}""")
    private val paginaDoRoteador = Resposta(HttpStatusCode.OK, "<html>Entre na rede</html>", "text/html")

    private fun servidorResponde(corpo: String) {
        resposta = Resposta(HttpStatusCode.OK, corpo)
    }

    private val rede = MonitorDeConectividadeFalso()
    private val cliente = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        monitorDeConectividade = rede,
        engine = MockEngine { respond(resposta.corpo, resposta.status, headersOf(HttpHeaders.ContentType, resposta.tipo)) },
    )
    private val servico = ServicoTurnos { cliente }
    private val arquivoDoCache: File by lazy { File(pasta.root, "turnos.json") }
    private fun repositorio() = RepositorioTurnos(arquivoDoCache, buscarNaRede = servico::listarMeusTurnos)

    /** O que o app guardou na última vez que falou com o servidor. */
    private fun guardarNoAparelho(corpo: String) {
        servidorResponde(corpo)
        runBlocking { repositorio().listar() }
    }

    private fun semRede() = rede.definirStatus(StatusConectividade.SEM_CONEXAO)

    private fun redeDeVolta() = rede.definirStatus(StatusConectividade.CONECTADO)

    private fun montar() {
        val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
            every { estaAutenticado() } returns false
            every { isBiometriaAtivada() } returns false
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        // Um repositório novo, como num app que acabou de abrir: só o arquivo atravessa.
        val doApp = repositorio()
        rule.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        viewModel { entrada }
                        viewModel { MeusTurnosViewModel(servico, repositorioTurnos = doApp, escopo = CoroutineScope(Dispatchers.Default)) }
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

    /** O app fechado aberto pelo link do aviso, sem passar por nenhuma tela antes. */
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

    private fun abrirMeusTurnos() {
        montar()
        rule.runOnIdle { nav.navigate(Rotas.MEUS_TURNOS) }
        rule.waitForIdle()
    }

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    /** Na falha, diz o que a tela está afirmando: é a diferença entre "demorou" e "afirmou o que não leu". */
    private fun esperar(texto: String) {
        runCatching { rule.waitUntil(5_000) { contar(texto) > 0 } }.getOrElse {
            throw AssertionError(
                "não apareceu '$texto'; na tela: não encontramos=${contar(naoEncontrado)}, " +
                    "nenhum turno confirmado=${contar(semAgendado)}, histórico vazio=${contar(semHistorico)}",
            )
        }
    }

    private fun semAfirmar() {
        assertEquals(0, contar(naoEncontrado))
        assertEquals(0, contar(semAgendado))
        assertEquals(0, contar(semHistorico))
    }

    private fun falhaComSaida(frase: String = semConexao) {
        esperar(frase)
        rule.onNodeWithText(frase).assertIsDisplayed()
        rule.onNodeWithText(tentar).assertIsDisplayed()
        semAfirmar()
    }

    private fun aba(nome: String) {
        rule.onNodeWithText(nome).performClick()
        rule.waitForIdle()
    }

    // ---- Turno aberto pelo aviso ----

    @Test
    fun `aviso sem rede e sem cache - diz que esta sem conexao`() {
        semRede()
        abrirPeloLink("t1")

        falhaComSaida()
    }

    @Test
    fun `aviso sem rede com cache que tem o turno - mostra o turno, marcado como copia`() {
        guardarNoAparelho(lista(turno("t1", "Bar do Zé")))
        semRede()
        abrirPeloLink("t1")

        esperar("Bar do Zé")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText(avisoDeCache).assertIsDisplayed()
        semAfirmar()
    }

    @Test
    fun `aviso sem rede com cache que nao tem o turno - nao diz que ele nao existe`() {
        guardarNoAparelho(lista(turno("t1", "Bar do Zé")))
        semRede()
        abrirPeloLink("t2")

        falhaComSaida()
    }

    @Test
    fun `aviso sem rede com cache vazio - nao diz que o turno nao existe`() {
        guardarNoAparelho("[]")
        semRede()
        abrirPeloLink("t1")

        falhaComSaida()
    }

    @Test
    fun `aviso com erro do servidor - diz a falha`() {
        resposta = falhaDoServidor
        abrirPeloLink("t1")

        falhaComSaida(falhaGeral)
    }

    @Test
    fun `aviso com resposta que o app nao entende - diz a falha`() {
        resposta = paginaDoRoteador
        abrirPeloLink("t1")

        falhaComSaida(falhaGeral)
    }

    @Test
    fun `aviso com o servidor respondendo que nao ha turno - ai sim, nao encontramos`() {
        servidorResponde("[]")
        abrirPeloLink("t1")

        esperar(naoEncontrado)
        rule.onNodeWithText(naoEncontrado).assertIsDisplayed()
    }

    @Test
    fun `aviso com o servidor respondendo outros turnos - nao encontramos este`() {
        servidorResponde(lista(turno("t1", "Bar do Zé")))
        abrirPeloLink("t2")

        esperar(naoEncontrado)
        rule.onNodeWithText(naoEncontrado).assertIsDisplayed()
    }

    @Test
    fun `aviso - tentar de novo com a rede de volta abre o turno que faltava na copia`() {
        guardarNoAparelho(lista(turno("t1", "Bar do Zé")))
        semRede()
        abrirPeloLink("t2")
        esperar(tentar)

        servidorResponde(lista(turno("t1", "Bar do Zé"), turno("t2", "Cantina Nova")))
        redeDeVolta()
        rule.onNodeWithText(tentar).performClick()

        esperar("Cantina Nova")
        rule.onNodeWithText("Cantina Nova").assertIsDisplayed()
        assertEquals(0, contar(semConexao))
        assertEquals(0, contar(avisoDeCache))
    }

    @Test
    fun `aviso - tentar de novo com a rede de volta e o turno ausente no servidor diz que nao encontramos`() {
        guardarNoAparelho(lista(turno("t1", "Bar do Zé")))
        semRede()
        abrirPeloLink("t2")
        esperar(tentar)

        redeDeVolta()
        rule.onNodeWithText(tentar).performClick()

        esperar(naoEncontrado)
        rule.onNodeWithText(naoEncontrado).assertIsDisplayed()
    }

    // ---- Meus turnos ----

    @Test
    fun `meus turnos sem rede e sem cache - sem conexao, com saida`() {
        semRede()
        abrirMeusTurnos()

        falhaComSaida()
    }

    @Test
    fun `meus turnos sem rede com cache vazio - nao diz que nao ha turno`() {
        guardarNoAparelho("[]")
        semRede()
        abrirMeusTurnos()

        falhaComSaida()
        aba("Histórico")
        falhaComSaida()
    }

    @Test
    fun `meus turnos sem rede com so historico no cache - a aba agendados nao afirma, o historico aparece`() {
        guardarNoAparelho(lista(turno("h1", "Bar Antigo", estado = "cumprida")))
        semRede()
        abrirMeusTurnos()

        falhaComSaida()
        aba("Histórico")
        rule.onNodeWithText("Bar Antigo").assertIsDisplayed()
        rule.onNodeWithText(avisoDeCache).assertIsDisplayed()
        assertEquals(0, contar(semConexao))
    }

    @Test
    fun `meus turnos sem rede com so agendado no cache - o turno aparece, e o historico nao afirma que esta vazio`() {
        guardarNoAparelho(lista(turno("t1", "Bar do Zé")))
        semRede()
        abrirMeusTurnos()

        esperar("Bar do Zé")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText(avisoDeCache).assertIsDisplayed()
        aba("Histórico")
        falhaComSaida()
    }

    @Test
    fun `meus turnos - tentar de novo com a rede de volta traz o turno`() {
        guardarNoAparelho("[]")
        semRede()
        abrirMeusTurnos()
        esperar(tentar)

        servidorResponde(lista(turno("t1", "Bar do Zé")))
        redeDeVolta()
        rule.onNodeWithText(tentar).performClick()

        esperar("Bar do Zé")
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        assertEquals(0, contar(semConexao))
    }

    @Test
    fun `meus turnos com o servidor respondendo vazio - ai sim, nenhum turno`() {
        servidorResponde("[]")
        abrirMeusTurnos()

        esperar(semAgendado)
        aba("Histórico")
        rule.onNodeWithText(semHistorico).assertIsDisplayed()
        assertEquals(0, contar(tentar))
    }

    @Test
    fun `meus turnos com o servidor respondendo so historico - a aba agendados pode dizer que nao ha`() {
        servidorResponde(lista(turno("h1", "Bar Antigo", estado = "cumprida")))
        abrirMeusTurnos()

        esperar(semAgendado)
        assertEquals(0, contar(tentar))
    }
}
