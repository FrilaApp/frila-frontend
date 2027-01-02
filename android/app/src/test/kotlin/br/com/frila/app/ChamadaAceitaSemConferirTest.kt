package br.com.frila.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoChamadaDireta
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import br.com.frila.feature.entrada.senha.EstadoEntradaComSenha
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.content.TextContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "Aceita" diz que a chamada foi aceita, não que a pessoa continua no turno: quem responde isso é o painel. Sem a
 * leitura dele, a tela não afirma a confirmação, diz que não conferiu e oferece tentar de novo.
 *
 * Pilha real (navegação, ligação do Koin, ViewModel, serviços e cliente) contra um servidor de mentira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChamadaAceitaSemConferirTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController

    private val naoConferido = "Não deu para conferir se quem aceitou continua no turno."
    private val tentar = "Tentar novamente"
    private val saiu = "Quem aceitou a chamada saiu do turno"
    private val publicar = "Publicar para todos"
    private val chamarOutra = "Chamar outra pessoa"
    private val aceita = "Aceita"
    private val vagaNaoConferida = "Não deu para conferir esta vaga."
    private val nenhumaChamada = "Nenhuma chamada encontrada para esta vaga."

    private val vaga = "40000000-0000-0000-0000-000000000001"

    /** A casa em uso no app. A da vaga pode ser outra, na conta com várias. */
    private val casaEmUso = "casa-1"
    @Volatile private var casaDaVaga = casaEmUso

    private class Resposta(val status: HttpStatusCode, val corpo: String)

    private val falhaDoServidor = Resposta(HttpStatusCode.InternalServerError, """{"code":"erro","message":"x"}""")
    private fun ok(corpo: String) = Resposta(HttpStatusCode.OK, corpo)

    private fun chamada(
        id: String,
        estado: String,
        respondidaEm: String = "2031-01-01T10:00:00Z",
        vagaId: String = vaga,
        casa: String = casaDaVaga,
    ) = """
        {"id": "$id", "vaga_id": "$vagaId", "profissional_id": "prof-$id", "estabelecimento_id": "$casa",
         "estado": "$estado", "expira_em": "2099-11-12T18:00:00Z", "respondida_em": "$respondidaEm",
         "criada_em": "2031-01-01T09:00:00Z", "funcao": {"id": "f1", "nome": "Garçom", "categoria": "salao"},
         "inicio_em": "2099-11-12T21:00:00Z", "fim_em": "2099-11-13T03:00:00Z", "valor_centavos": 16000,
         "outra_parte": {"id": "prof-$id", "tipo": "profissional", "nome": "Pessoa de Teste $id",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}}}
    """

    private fun chamadas(vararg itens: String) = ok("""{"itens": [${itens.joinToString(",")}], "proximo_cursor": null}""")

    private fun posicao(id: String, estado: String, causaDaSaida: String? = null, profissional: String? = null) = """
        {"id": "$id", "estado": "$estado", "em_atraso": false, "profissional": ${profissional?.let(::pessoaNoPainel) ?: "null"},
         "cancelamento": ${causaDaSaida?.let { """{"causa": "$it", "falta": false, "cancelada_em": "2031-01-02T10:00:00Z"}""" } ?: "null"}}
    """

    /** O nome é o mesmo para todos: quem distingue uma pessoa da outra é o identificador. */
    private fun pessoaNoPainel(id: String) = """
        {"id": "$id", "tipo": "profissional", "nome": "Pessoa de Teste c1",
         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}}
    """

    private fun painel(estadoDaVaga: String, vararg posicoes: String, vagaId: String = vaga, casa: String = casaDaVaga) = ok(
        """
        {"estabelecimento_id": "$casa", "checkins_pendentes": [], "vagas": [
          {"vaga": {"id": "$vagaId", "funcao": "Garçom", "local": "SQN 108", "regiao_administrativa": "Asa Norte",
                    "inicio_em": "2099-11-12T21:00:00Z", "fim_em": "2099-11-13T03:00:00Z", "valor_centavos": 16000,
                    "origem": "chamada_direta"},
           "modo": "urgencia", "estado": "$estadoDaVaga", "oculta": false, "alerta_vaga_vazia": false,
           "candidatos_pendentes": 0, "posicoes": [${posicoes.joinToString(",")}]}]}
        """,
    )

    private val painelConfirmado get() = painel("preenchida", posicao("p1", "confirmada"))
    private val painelComSaida get() = painel("publicada", posicao("p1", "cancelada", "profissional"), posicao("p2", "aberta"))

    @Volatile private var respostaDasChamadas: () -> Resposta = { chamadas(chamada("c1", "aceita")) }
    @Volatile private var respostaDoPainel: () -> Resposta = { painelConfirmado }

    /** De que casa cada pedido falou. */
    private val casasDoPainel = CopyOnWriteArrayList<String>()
    private val casasDaEquipe = CopyOnWriteArrayList<String>()

    /** Quando não nulo, o painel desta casa só responde depois de liberado. */
    @Volatile private var painelPreso: Pair<String, CompletableDeferred<Unit>>? = null
    @Volatile private var paineisDeOutrasCasas: Map<String, Resposta> = emptyMap()

    /** A resposta de `cancelar_chamada`; a rede pode cair logo depois dela. */
    @Volatile private var respostaDoCancelar: () -> Resposta = { error("o teste não cancela") }
    @Volatile private var painelSemRede = false
    @Volatile private var chamadasSemRede = false
    private val leiturasDoPainel = AtomicInteger()

    private val cliente = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        monitorDeConectividade = MonitorDeConectividadeFalso(),
        engine = MockEngine { pedido ->
            val casaPedida = { CASA_NO_PEDIDO.find((pedido.body as TextContent).text)!!.groupValues[1] }
            val resposta = when (pedido.url.encodedPath.substringAfterLast('/')) {
                "minhas_chamadas" -> {
                    if (chamadasSemRede) throw IOException("sem rede")
                    respostaDasChamadas()
                }
                "painel_estabelecimento" -> {
                    // A casa deste pedido, e a resposta dele, ficam fechadas antes de qualquer espera.
                    val casa = casaPedida()
                    casasDoPainel += casa
                    leiturasDoPainel.incrementAndGet()
                    if (painelSemRede) throw IOException("sem rede")
                    // O painel de outra casa não traz a vaga.
                    val dela = if (casa == casaDaVaga) {
                        respostaDoPainel()
                    } else {
                        paineisDeOutrasCasas[casa]
                            ?: ok("""{"estabelecimento_id": "$casa", "checkins_pendentes": [], "vagas": []}""")
                    }
                    painelPreso?.takeIf { it.first == casa }?.second?.await()
                    dela
                }
                "cancelar_chamada" -> respostaDoCancelar()
                "equipe_de_confianca" -> {
                    casasDaEquipe += casaPedida()
                    ok("[]")
                }
                else -> error("pedido inesperado: ${pedido.url.encodedPath}")
            }
            respond(resposta.corpo, resposta.status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    /** Por dentro do app, como em Minhas vagas: a rota já leva a casa. */
    private fun abrir() = abrirEm(RotasChamadaCasa.acompanhar(vaga, false, casaEmUso))

    /** Pelo toque num aviso: a rota é a que o app monta para o tipo, e não leva a casa. */
    private fun abrirPeloAviso(tipo: String) = abrirEm(
        rotaDoAviso(AvisoDoToque(tipo, vagaId = vaga), PapelDaRaiz.Contratante(casaEmUso, Rotas.minhasVagas(casaEmUso)))!!,
    )

    private fun abrirEm(rota: String) {
        val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
            every { estaAutenticado() } returns false
            every { isBiometriaAtivada() } returns false
            // Cada ação usa a sessão de quem a pediu.
            every { obterSessao() } returns sessaoDeTeste()
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        // Só a tela de entrada, que fica embaixo na pilha, é de mentira; o resto do grafo é o do app.
        val entradaComSenha = mockk<EntradaComSenhaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntradaComSenha())
        }
        rule.setContent {
            KoinApplication(application = {
                modules(
                    moduloFeatures,
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single { ServicoChamadaDireta { cliente } }
                        single { ServicoVagas { cliente } }
                        single { ServicoConfianca(cliente) }
                        viewModel { entrada }
                        viewModel<EntradaComSenhaViewModel> { entradaComSenha }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    biometriaHabilitada = true,
                    chamadaDiretaHabilitada = true,
                )
            }
        }
        rule.runOnIdle { nav.navigate(rota) }
    }

    private fun sessaoDeTeste(): Sessao {
        val corpo = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"sessao-a"}""".toByteArray())
        return Sessao("cabecalho.$corpo.assinatura-sintetica", "r", "bearer", 3600)
    }

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    /** Na falha, diz o que a tela está afirmando. */
    private fun esperar(texto: String) {
        runCatching { rule.waitUntil(5_000) { contar(texto) > 0 } }.getOrElse {
            throw AssertionError(
                "não apareceu '$texto'; na tela: aceita=${contar(aceita)}, publicar=${contar(publicar)}, " +
                    "chamar outra=${contar(chamarOutra)}, saiu=${contar(saiu)}, não conferido=${contar(naoConferido)}",
            )
        }
    }

    /**
     * Toca em "Chamar outra pessoa" e devolve os pedidos de equipe que saíram DEPOIS do toque. A lista pode já ter pedidos
     * de antes: esperar "não estar vazia" lia o anterior antes de o novo sair.
     */
    private fun pedirEquipe(): List<String> {
        val antes = casasDaEquipe.size
        tocar(chamarOutra)
        rule.waitUntil(5_000) { rule.runOnIdle { }; casasDaEquipe.size > antes }
        rule.waitForIdle()
        return casasDaEquipe.drop(antes)
    }

    private fun tocar(texto: String) {
        rule.onNodeWithText(texto).performScrollTo().performClick()
    }

    /**
     * O selo "Aceita" pintado como confirmado tem fundo próprio (amarelo); sem confirmação, o fundo é o da tela.
     * Compara o ponto logo antes do texto, dentro do selo, com um ponto da margem na mesma altura.
     */
    private fun seloComFundoDeConfirmado(cartao: Int = 0): Pair<Int, Int> {
        rule.waitForIdle()
        val vista = (rule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val imagem = Bitmap.createBitmap(vista.width, vista.height, Bitmap.Config.ARGB_8888)
        vista.draw(Canvas(imagem))
        val texto = rule.onAllNodesWithText(aceita)[cartao].fetchSemanticsNode().boundsInRoot
        val altura = texto.center.y.toInt()
        return imagem.getPixel(texto.left.toInt() - 2, altura) to imagem.getPixel(2, altura)
    }

    @Test
    fun `com o painel lido e a pessoa confirmada a tela afirma a confirmacao como antes`() {
        abrir()

        esperar(aceita)
        assertEquals("o painel não foi lido", 1, leiturasDoPainel.get())
        assertEquals(0, contar(naoConferido))
        assertEquals(0, contar(publicar))
        val (selo, margem) = seloComFundoDeConfirmado()
        assertNotEquals(margem, selo)
    }

    @Test
    fun `com o painel recusando a leitura a tela diz que nao conferiu e nao pinta como confirmado`() {
        respostaDoPainel = { falhaDoServidor }
        abrir()

        esperar(naoConferido)
        assertEquals(1, contar(aceita))
        val (selo, margem) = seloComFundoDeConfirmado()
        assertEquals(margem, selo)
        assertEquals(1, contar(tentar))
        assertEquals(0, contar(publicar))
        assertEquals(0, contar(chamarOutra))
    }

    @Test
    fun `sem rede no painel a tela diz que nao conferiu`() {
        painelSemRede = true
        abrir()

        esperar(naoConferido)
        assertEquals(0, contar(publicar))
        assertEquals(0, contar(chamarOutra))
    }

    @Test
    fun `painel que nao traz a vaga tambem nao confere`() {
        respostaDoPainel = { painel("preenchida", posicao("p1", "confirmada"), vagaId = "outra-vaga") }
        abrir()

        esperar(naoConferido)
    }

    @Test
    fun `tentar novamente le o painel e mostra a saida de quem aceitou com as saidas para a casa`() {
        respostaDoPainel = { falhaDoServidor }
        abrir()
        esperar(naoConferido)

        respostaDoPainel = { painelComSaida }
        tocar(tentar)

        esperar(saiu)
        assertEquals(0, contar(naoConferido))
        assertEquals(1, contar(publicar))
        assertEquals(1, contar(chamarOutra))
    }

    @Test
    fun `tentar novamente com a pessoa confirmada volta a afirmar a confirmacao`() {
        painelSemRede = true
        abrir()
        esperar(naoConferido)

        painelSemRede = false
        tocar(tentar)

        rule.waitUntil(5_000) { contar(naoConferido) == 0 && contar(aceita) == 1 }
        val (selo, margem) = seloComFundoDeConfirmado()
        assertNotEquals(margem, selo)
    }

    // ── Com o painel lido: quem aceitou ainda está no turno? ───────────────────

    private fun semDestaque(cartao: Int = 0) {
        val (selo, margem) = seloComFundoDeConfirmado(cartao)
        assertEquals("o cartão $cartao ficou em destaque", margem, selo)
    }

    private fun emDestaque(cartao: Int = 0) {
        val (selo, margem) = seloComFundoDeConfirmado(cartao)
        assertNotEquals("o cartão $cartao perdeu o destaque", margem, selo)
    }

    @Test
    fun `quem aceitou saiu e a posicao reabriu, o selo perde o destaque`() {
        respostaDoPainel = { painelComSaida }
        abrir()

        esperar(saiu)
        semDestaque()
    }

    @Test
    fun `a casa tirou a pessoa sem reabrir a posicao, o selo perde o destaque`() {
        respostaDoPainel = { painel("cancelada", posicao("p1", "cancelada", "estabelecimento")) }
        abrir()

        esperar(aceita)
        semDestaque()
    }

    @Test
    fun `outra pessoa na posicao, o selo de quem aceitou perde o destaque`() {
        respostaDoPainel = { painel("preenchida", posicao("p1", "confirmada", profissional = "prof-outra")) }
        abrir()

        esperar(aceita)
        semDestaque()
    }

    @Test
    fun `a mesma pessoa na posicao mantem o destaque`() {
        respostaDoPainel = { painel("preenchida", posicao("p1", "confirmada", profissional = "prof-c1")) }
        abrir()

        esperar(aceita)
        emDestaque()
    }

    @Test
    fun `com duas aceitas, so perde o destaque a de quem nao esta no turno`() {
        respostaDasChamadas = { chamadas(chamada("c1", "aceita"), chamada("c2", "aceita")) }
        respostaDoPainel = {
            painel("publicada", posicao("p1", "confirmada", profissional = "prof-c2"), posicao("p2", "aberta"))
        }
        abrir()

        rule.waitUntil(5_000) { contar(aceita) == 2 }
        semDestaque(cartao = 0)
        emDestaque(cartao = 1)
    }

    // ── Pelo aviso: a casa vem da chamada ──────────────────────────────────────

    /** A primeira pessoa recusou, a segunda aceitou e saiu: o aviso antigo da recusa abre a mesma vaga. */
    private fun recusaAntigaComAceiteESaida() {
        respostaDasChamadas = { chamadas(chamada("c2", "aceita"), chamada("c1", "recusada", "2030-12-31T10:00:00Z")) }
        respostaDoPainel = { painelComSaida }
    }

    private fun conferirSaidaComAsDuasAcoes() {
        esperar(saiu)
        assertEquals(1, contar(publicar))
        assertEquals(1, contar(chamarOutra))
        assertEquals(0, contar(naoConferido))
        assertEquals(listOf(casaDaVaga), casasDoPainel.distinct())
    }

    @Test
    fun `aviso antigo de recusa mostra que quem aceitou depois saiu`() {
        recusaAntigaComAceiteESaida()
        abrirPeloAviso("chamada_recusada")

        conferirSaidaComAsDuasAcoes()
    }

    @Test
    fun `aviso de aceite sem turno mostra a saida`() {
        recusaAntigaComAceiteESaida()
        abrirPeloAviso("chamada_aceita")

        conferirSaidaComAsDuasAcoes()
    }

    @Test
    fun `aviso de chamada expirada mostra a saida`() {
        recusaAntigaComAceiteESaida()
        abrirPeloAviso("chamada_expirada")

        conferirSaidaComAsDuasAcoes()
    }

    @Test
    fun `na conta com varias casas o painel e a equipe sao os da casa da vaga, e nao os da casa em uso`() {
        casaDaVaga = "casa-2"
        recusaAntigaComAceiteESaida()
        abrirPeloAviso("chamada_recusada")

        conferirSaidaComAsDuasAcoes()
        assertEquals(listOf("casa-2"), pedirEquipe())
    }

    @Test
    fun `pelo aviso, painel que falha diz que nao conferiu e tentar novamente consulta de novo`() {
        respostaDoPainel = { falhaDoServidor }
        abrirPeloAviso("chamada_recusada")

        esperar(naoConferido)
        val (selo, margem) = seloComFundoDeConfirmado()
        assertEquals(margem, selo)
        val antes = leiturasDoPainel.get()
        tocar(tentar)
        rule.waitUntil(5_000) { rule.runOnIdle { }; leiturasDoPainel.get() > antes }
        assertTrue(casasDoPainel.all { it == casaDaVaga })
    }

    @Test
    fun `sem saber a casa a tela nao afirma que nao ha chamada, e tentar novamente acha a casa`() {
        respostaDasChamadas = { chamadas() }
        abrirPeloAviso("chamada_recusada")

        esperar(vagaNaoConferida)
        assertEquals(0, contar(nenhumaChamada))

        recusaAntigaComAceiteESaida()
        tocar(tentar)
        conferirSaidaComAsDuasAcoes()
    }

    @Test
    fun `lista que falha depois da saida lida nao deixa a saida nem as acoes como leitura atual`() {
        recusaAntigaComAceiteESaida()
        abrirPeloAviso("chamada_recusada")
        esperar(saiu)

        // Vai a "Chamar outra pessoa" e volta: a tela relê, e desta vez a lista não vem.
        assertEquals(listOf(casaDaVaga), pedirEquipe())
        chamadasSemRede = true
        rule.onNodeWithContentDescription("Voltar").performClick()

        esperar(naoConferido)
        assertEquals(0, contar(saiu))
        assertEquals(0, contar(publicar))
        assertEquals(0, contar(chamarOutra))
        assertEquals(1, contar(tentar))

        chamadasSemRede = false
        tocar(tentar)
        conferirSaidaComAsDuasAcoes()
    }

    @Test
    fun `sem chamada aceita a lista que falha na releitura suspende publicar e da como tentar de novo`() {
        respostaDasChamadas = { chamadas(chamada("c1", "recusada")) }
        respostaDoPainel = { painel("publicada", posicao("p1", "aberta")) }
        abrirPeloAviso("chamada_recusada")
        esperar(publicar)

        assertEquals(listOf(casaDaVaga), pedirEquipe())
        chamadasSemRede = true
        rule.onNodeWithContentDescription("Voltar").performClick()

        esperar(tentar)
        assertEquals(0, contar(publicar))
        assertEquals(0, contar(chamarOutra))
        assertEquals(0, contar(naoConferido))

        chamadasSemRede = false
        tocar(tentar)
        esperar(publicar)
    }

    // ── Um "Tentar novamente", e um só ─────────────────────────────────────────

    private fun chamadaDeResposta(id: String, estado: String) = ok(
        """
        {"id": "$id", "vaga_id": "$vaga", "profissional_id": "prof-$id", "estabelecimento_id": "$casaDaVaga",
         "estado": "$estado", "expira_em": "2099-11-12T18:00:00Z", "criada_em": "2031-01-01T09:00:00Z"}
        """,
    )

    private fun cancelarAUnicaAbertaEPerderARede(resposta: () -> Resposta) {
        respostaDasChamadas = { chamadas(chamada("c1", "aberta")) }
        respostaDoPainel = { painel("publicada", posicao("p1", "aberta")) }
        respostaDoCancelar = {
            chamadasSemRede = true
            resposta()
        }
        abrir()
        esperar("Cancelar chamada")
        tocar("Cancelar chamada")
        rule.onNodeWithText("Confirmar cancelamento").performClick()
    }

    private fun tentarDeNovoTrazAsAcoes() {
        esperar(tentar)
        assertEquals(1, contar(tentar))
        assertEquals(0, contar(publicar))
        assertEquals(0, contar(chamarOutra))

        chamadasSemRede = false
        respostaDasChamadas = { chamadas(chamada("c1", "cancelada")) }
        val antes = leiturasDoPainel.get()
        tocar(tentar)

        esperar(publicar)
        assertEquals(1, contar(chamarOutra))
        assertEquals(0, contar(tentar))
        assertTrue(leiturasDoPainel.get() > antes)
    }

    @Test
    fun `cancelar a unica chamada aberta e perder a rede na releitura deixa um Tentar novamente`() {
        cancelarAUnicaAbertaEPerderARede { chamadaDeResposta("c1", "cancelada") }

        tentarDeNovoTrazAsAcoes()
    }

    @Test
    fun `cancelamento que encontrou resposta e releitura que falhou tambem deixam um Tentar novamente`() {
        cancelarAUnicaAbertaEPerderARede {
            Resposta(HttpStatusCode.Conflict, """{"code":"chamada_indisponivel","message":"x","details":null}""")
        }

        tentarDeNovoTrazAsAcoes()
    }

    @Test
    fun `duas aceitas e painel que falha tem duas ressalvas e um so Tentar novamente`() {
        respostaDasChamadas = { chamadas(chamada("c2", "aceita"), chamada("c1", "aceita", "2030-12-31T10:00:00Z")) }
        respostaDoPainel = { falhaDoServidor }
        abrirPeloAviso("chamada_recusada")

        rule.waitUntil(5_000) { contar(naoConferido) == 2 }
        assertEquals(1, contar(tentar))
        val antes = leiturasDoPainel.get()
        tocar(tentar)
        rule.waitUntil(5_000) { rule.runOnIdle { }; leiturasDoPainel.get() > antes }
    }

    // ── O aviso de outra vaga, com a tela aberta ───────────────────────────────

    private val outraVaga = "40000000-0000-0000-0000-000000000002"

    /** Como o app navega no toque de um aviso, com a tela que estiver aberta. */
    private fun tocarAvisoDe(vagaId: String) {
        val rota = rotaDoAviso(AvisoDoToque("chamada_recusada", vagaId = vagaId), PapelDaRaiz.Contratante(casaEmUso, Rotas.minhasVagas(casaEmUso)))!!
        // Como o app abre o toque num aviso.
        rule.runOnIdle { nav.abrirRota(rota) }
        rule.waitForIdle()
    }

    /** A vaga A é da casa em uso, com chamada recusada; a B é de outra casa, e quem aceitou saiu. */
    private fun duasVagas() {
        respostaDasChamadas = {
            chamadas(
                chamada("a1", "recusada", vagaId = vaga, casa = casaEmUso),
                chamada("b1", "aceita", vagaId = outraVaga, casa = "casa-2"),
            )
        }
        respostaDoPainel = { painel("publicada", posicao("p1", "aberta")) }
        paineisDeOutrasCasas = mapOf(
            "casa-2" to painel(
                "publicada", posicao("p1", "cancelada", "profissional"), posicao("p2", "aberta"), vagaId = outraVaga, casa = "casa-2",
            ),
        )
        abrirPeloAviso("chamada_recusada")
        esperar("Pessoa de Teste a1")
        esperar(publicar)
    }

    /** O modelo da tela de acompanhar que está na entrada de navegação; só há um enquanto uma vaga só foi aberta. */
    private fun modeloDeAcompanhar(): AcompanharChamadasViewModel {
        lateinit var modelo: AcompanharChamadasViewModel
        rule.runOnIdle {
            val loja = nav.currentBackStackEntry!!.viewModelStore
            modelo = loja.keys().mapNotNull { loja[it] }.filterIsInstance<AcompanharChamadasViewModel>().single()
        }
        return modelo
    }

    private fun conferirATelaDaVagaB() {
        esperar("Pessoa de Teste b1")
        esperar(saiu)
        assertEquals(0, contar("Pessoa de Teste a1"))
        assertEquals(listOf(casaEmUso, "casa-2"), casasDoPainel.toList())
        assertEquals(listOf("casa-2"), pedirEquipe())
    }

    @Test
    fun `o aviso de outra vaga troca a tela, o painel, a casa e as acoes`() {
        duasVagas()

        tocarAvisoDe(outraVaga)

        conferirATelaDaVagaB()
    }

    @Test
    fun `a pergunta de publicar aberta na vaga A nao sobrevive ao aviso da vaga B`() {
        duasVagas()
        tocar(publicar)
        esperar("Publicar para todos?")

        tocarAvisoDe(outraVaga)

        esperar("Pessoa de Teste b1")
        assertEquals(0, contar("Publicar para todos?"))
        conferirATelaDaVagaB()
    }

    @Test
    fun `a escolha de outra pessoa aberta na vaga A nao passa para a vaga B`() {
        duasVagas()
        assertEquals(listOf(casaEmUso), pedirEquipe())

        tocarAvisoDe(outraVaga)

        conferirATelaDaVagaB()
    }

    @Test
    fun `a resposta da vaga A que chega com a B na tela nao aparece nela`() {
        val resposta = CompletableDeferred<Unit>()
        painelPreso = casaEmUso to resposta
        respostaDasChamadas = {
            chamadas(
                chamada("a1", "recusada", vagaId = vaga, casa = casaEmUso),
                chamada("b1", "aceita", vagaId = outraVaga, casa = "casa-2"),
            )
        }
        respostaDoPainel = { painel("publicada", posicao("p1", "aberta")) }
        paineisDeOutrasCasas = mapOf(
            "casa-2" to painel(
                "publicada", posicao("p1", "cancelada", "profissional"), posicao("p2", "aberta"), vagaId = outraVaga, casa = "casa-2",
            ),
        )
        abrirPeloAviso("chamada_recusada")
        rule.waitUntil(5_000) { rule.runOnIdle { }; casasDoPainel.contains(casaEmUso) }
        val daVagaA = modeloDeAcompanhar()

        tocarAvisoDe(outraVaga)
        esperar(saiu)
        assertTrue("a A ainda esperava o painel quando a B apareceu", daVagaA.estado.value.carregando)
        resposta.complete(Unit)
        // O fim da carga da A, no modelo dela, com o painel que é dela.
        rule.waitUntil(5_000) { rule.runOnIdle { }; !daVagaA.estado.value.carregando }
        rule.waitForIdle()
        assertEquals(vaga, daVagaA.estado.value.vagaNoPainel?.vaga?.id)
        assertEquals(listOf("a1"), daVagaA.estado.value.chamadas.map { it.id })

        assertEquals(0, contar("Pessoa de Teste a1"))
        assertEquals(1, contar("Pessoa de Teste b1"))
        assertEquals(1, contar(saiu))
        assertEquals(listOf("casa-2"), pedirEquipe())
    }

    private companion object {
        val CASA_NO_PEDIDO = Regex(""""estabelecimento_id"\s*:\s*"([^"]+)"""")
    }
}
