package br.com.frila.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import br.com.frila.feature.entrada.senha.EstadoEntradaComSenha
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.EstadoAvaliacao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A regra da releitura em Acompanhar chamadas, estado por estado: se a última leitura da lista ou do painel não deu
 * certo, há um "Tentar novamente" (um só) que consulta de novo; o que não foi lido não se afirma.
 *
 * Pilha real (navegação, ligação do Koin, ViewModel, serviços e cliente) contra um servidor de mentira. A releitura é a
 * que o app faz: sair para outra tela e voltar.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabelaDaReleituraDeChamadasTest(
    private val lista: Lista,
    private val painel: Painel,
    private val conversa: Conversa,
) {

    enum class Lista { CERTA, FALHA_NA_PRIMEIRA, FALHA_NA_RELEITURA }

    enum class Painel { LIDO, FALHA, SEM_A_VAGA }

    enum class Conversa { NENHUMA, NENHUMA_SEM_CASA, ABERTA, RECUSADA, ACEITA, DUAS_ACEITAS, ACEITA_E_SAIDA }

    /** O que a tela mostra: quantos de cada. */
    data class Tela(
        val tentarNovamente: Int = 0,
        val publicar: Int = 0,
        val chamarOutra: Int = 0,
        val cancelar: Int = 0,
        val saiu: Int = 0,
        val ressalvas: Int = 0,
        val naoConferiuAVaga: Int = 0,
        val nenhumaChamada: Int = 0,
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "lista {0}, painel {1}, chamadas {2}")
        fun casos(): List<Array<Any>> = Lista.entries.flatMap { l ->
            Painel.entries.flatMap { p -> Conversa.entries.map { c -> arrayOf<Any>(l, p, c) } }
        }
    }

    /** A tabela, escrita pela regra e não pelo código. */
    private fun esperado(): Tela {
        val aceitas = when (conversa) {
            Conversa.ACEITA, Conversa.ACEITA_E_SAIDA -> 1
            Conversa.DUAS_ACEITAS -> 2
            else -> 0
        }
        val abertas = if (conversa == Conversa.ABERTA) 1 else 0
        val semChamada = conversa == Conversa.NENHUMA || conversa == Conversa.NENHUMA_SEM_CASA
        return when {
            // Sem lista: a tela inteira é o erro, com o botão dela.
            lista == Lista.FALHA_NA_PRIMEIRA -> Tela(tentarNovamente = 1)
            lista == Lista.FALHA_NA_RELEITURA && semChamada -> Tela(tentarNovamente = 1)
            lista == Lista.FALHA_NA_RELEITURA -> Tela(tentarNovamente = 1, cancelar = abertas, ressalvas = aceitas)
            // Sem chamada nem casa não há painel a consultar.
            conversa == Conversa.NENHUMA_SEM_CASA -> Tela(tentarNovamente = 1, naoConferiuAVaga = 1)
            painel == Painel.LIDO -> when (conversa) {
                Conversa.NENHUMA -> Tela(nenhumaChamada = 1)
                Conversa.ABERTA -> Tela(cancelar = 1)
                Conversa.RECUSADA -> Tela(publicar = 1, chamarOutra = 1)
                Conversa.ACEITA, Conversa.DUAS_ACEITAS -> Tela()
                Conversa.ACEITA_E_SAIDA -> Tela(publicar = 1, chamarOutra = 1, saiu = 1)
                Conversa.NENHUMA_SEM_CASA -> error("tratado acima")
            }
            // Painel não lido, com aceite: a ressalva fica em cada cartão aceito, e o botão é um só.
            aceitas > 0 -> Tela(tentarNovamente = 1, ressalvas = aceitas)
            // Painel não lido, sem aceite: a tela diz o que ficou sem ler. "Publicar para todos" se apoia na lista, que foi
            // lida (ninguém aceitou), e o servidor recusa vaga preenchida; "Chamar outra pessoa" precisa dos dados do painel.
            else -> Tela(
                tentarNovamente = 1,
                naoConferiuAVaga = 1,
                publicar = if (conversa == Conversa.RECUSADA) 1 else 0,
                cancelar = abertas,
                nenhumaChamada = if (conversa == Conversa.NENHUMA) 1 else 0,
            )
        }
    }

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var nav: NavHostController

    private val vaga = "40000000-0000-0000-0000-000000000001"
    private val casa = "casa-1"

    @Volatile private var listaFora = false
    private val leiturasDaLista = AtomicInteger()
    private val leiturasDoPainel = AtomicInteger()

    private fun chamada(id: String, estado: String, respondidaEm: String = "2031-01-01T10:00:00Z") = """
        {"id": "$id", "vaga_id": "$vaga", "profissional_id": "prof-$id", "estabelecimento_id": "$casa",
         "estado": "$estado", "expira_em": "2099-11-12T18:00:00Z", "respondida_em": "$respondidaEm",
         "criada_em": "2031-01-01T09:00:00Z", "funcao": {"id": "f1", "nome": "Garçom", "categoria": "salao"},
         "inicio_em": "2099-11-12T21:00:00Z", "fim_em": "2099-11-13T03:00:00Z", "valor_centavos": 16000,
         "outra_parte": {"id": "prof-$id", "tipo": "profissional", "nome": "Pessoa de Teste $id",
                         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}}}
    """

    private fun itens(): List<String> = when (conversa) {
        Conversa.NENHUMA, Conversa.NENHUMA_SEM_CASA -> emptyList()
        Conversa.ABERTA -> listOf(chamada("c1", "aberta"))
        Conversa.RECUSADA -> listOf(chamada("c1", "recusada"))
        Conversa.ACEITA, Conversa.ACEITA_E_SAIDA -> listOf(chamada("c1", "aceita"))
        Conversa.DUAS_ACEITAS -> listOf(chamada("c2", "aceita"), chamada("c1", "aceita", "2030-12-31T10:00:00Z"))
    }

    private fun posicao(id: String, estado: String, causa: String? = null) = """
        {"id": "$id", "estado": "$estado", "em_atraso": false,
         "cancelamento": ${causa?.let { """{"causa": "$it", "falta": false, "cancelada_em": "2031-01-02T10:00:00Z"}""" } ?: "null"}}
    """

    private fun corpoDoPainel(): String {
        val (estado, posicoes) = when (conversa) {
            Conversa.ACEITA -> "preenchida" to listOf(posicao("p1", "confirmada"))
            // A primeira saiu, a vaga reabriu e outra pessoa aceitou.
            Conversa.DUAS_ACEITAS -> "preenchida" to listOf(posicao("p1", "cancelada", "profissional"), posicao("p2", "confirmada"))
            Conversa.ACEITA_E_SAIDA -> "publicada" to listOf(posicao("p1", "cancelada", "profissional"), posicao("p2", "aberta"))
            else -> "publicada" to listOf(posicao("p1", "aberta"))
        }
        val idDaVaga = if (painel == Painel.SEM_A_VAGA) "outra-vaga" else vaga
        return """
            {"estabelecimento_id": "$casa", "checkins_pendentes": [], "vagas": [
              {"vaga": {"id": "$idDaVaga", "funcao": "Garçom", "local": "SQN 108", "regiao_administrativa": "Asa Norte",
                        "inicio_em": "2099-11-12T21:00:00Z", "fim_em": "2099-11-13T03:00:00Z", "valor_centavos": 16000,
                        "origem": "chamada_direta"},
               "modo": "urgencia", "estado": "$estado", "oculta": false, "alerta_vaga_vazia": false,
               "candidatos_pendentes": 0, "posicoes": [${posicoes.joinToString(",")}]}]}
        """
    }

    private val cliente = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        monitorDeConectividade = MonitorDeConectividadeFalso(),
        engine = MockEngine { pedido ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (pedido.url.encodedPath.substringAfterLast('/')) {
                "minhas_chamadas" -> {
                    leiturasDaLista.incrementAndGet()
                    if (listaFora) throw IOException("sem rede")
                    respond("""{"itens": [${itens().joinToString(",")}], "proximo_cursor": null}""", HttpStatusCode.OK, json)
                }
                "painel_estabelecimento" -> {
                    leiturasDoPainel.incrementAndGet()
                    if (painel == Painel.FALHA) {
                        respond("""{"code":"erro","message":"x"}""", HttpStatusCode.InternalServerError, json)
                    } else {
                        respond(corpoDoPainel(), HttpStatusCode.OK, json)
                    }
                }
                else -> error("pedido inesperado: ${pedido.url.encodedPath}")
            }
        },
    )

    private fun abrir() {
        val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
            every { estaAutenticado() } returns false
            every { isBiometriaAtivada() } returns false
        }
        val entrada = mockk<EntradaViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoEntrada()) }
        val entradaComSenha = mockk<EntradaComSenhaViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoEntradaComSenha())
        }
        val avaliacao = mockk<AvaliacaoViewModel>(relaxed = true) { every { estado } returns MutableStateFlow(EstadoAvaliacao()) }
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
                        viewModel { avaliacao }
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
        // Sem chamada, só a rota de dentro do app leva a casa; nos outros casos vale o aviso, que não a leva.
        val rota = if (conversa == Conversa.NENHUMA) {
            RotasChamadaCasa.acompanhar(vaga, false, casa)
        } else {
            rotaDoAviso(AvisoDoToque("chamada_recusada", vagaId = vaga), PapelDaRaiz.Contratante(casa, Rotas.minhasVagas(casa)))!!
        }
        rule.runOnIdle { nav.navigate(rota) }
    }

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun assentar(condicao: () -> Boolean) {
        rule.waitUntil(5_000) {
            rule.runOnIdle { }
            condicao()
        }
        rule.waitForIdle()
    }

    private fun naTela() = Tela(
        tentarNovamente = contar("Tentar novamente"),
        publicar = contar("Publicar para todos"),
        chamarOutra = contar("Chamar outra pessoa"),
        cancelar = contar("Cancelar chamada"),
        saiu = contar("Quem aceitou a chamada saiu do turno"),
        ressalvas = contar("Não deu para conferir se quem aceitou continua no turno."),
        naoConferiuAVaga = contar("Não deu para conferir esta vaga."),
        nenhumaChamada = contar("Nenhuma chamada encontrada para esta vaga."),
    )

    /** Fundo de cada selo "Aceita" comparado com o da tela: diferente é o amarelo do confirmado. */
    private fun selos(): List<Pair<Int, Int>> {
        val nos = rule.onAllNodesWithText("Aceita").fetchSemanticsNodes()
        val vista = (rule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val imagem = Bitmap.createBitmap(vista.width, vista.height, Bitmap.Config.ARGB_8888)
        vista.draw(Canvas(imagem))
        return nos.map { no ->
            val altura = no.boundsInRoot.center.y.toInt()
            imagem.getPixel(no.boundsInRoot.left.toInt() - 2, altura) to imagem.getPixel(2, altura)
        }
    }

    @Test
    fun `a tela mostra o que a tabela diz e o botao consulta de verdade`() {
        listaFora = lista == Lista.FALHA_NA_PRIMEIRA
        abrir()
        // Em todo caso o primeiro pedido tem de ter saído, também no que falha.
        assentar { leiturasDaLista.get() >= 1 }
        // O pedido contado não é a carga terminada: "Chamadas enviadas" só existe com a lista já na tela. Trocar a rede antes
        // disso derrubaria a primeira leitura, e não a releitura; e conferir antes leria o carregando como tela sem nada.
        if (lista != Lista.FALHA_NA_PRIMEIRA) assentar { contar("Chamadas enviadas") > 0 }

        if (lista == Lista.FALHA_NA_RELEITURA) {
            listaFora = true
            val antes = leiturasDaLista.get()
            rule.runOnIdle { nav.navigate(Rotas.avaliacao("t1")) }
            rule.waitForIdle()
            rule.runOnIdle { nav.popBackStack() }
            assentar { leiturasDaLista.get() > antes }
        }

        val esperado = esperado()
        runCatching { rule.waitUntil(3_000) { rule.runOnIdle { }; naTela() == esperado } }
        assertEquals(esperado, naTela())

        // O que não foi lido não se afirma: com ressalva, nenhum selo "Aceita" fica pintado como confirmado.
        if (esperado.ressalvas > 0) {
            val pintados = selos()
            assertEquals(esperado.ressalvas, pintados.size)
            pintados.forEach { (selo, margem) -> assertEquals(margem, selo) }
        }
        if (lista == Lista.CERTA && painel == Painel.LIDO && conversa == Conversa.ACEITA) {
            val pintados = selos()
            assertEquals(1, pintados.size)
            pintados.forEach { (selo, margem) -> assertNotEquals(margem, selo) }
        }

        if (esperado.tentarNovamente == 1) {
            listaFora = false
            val listaAntes = leiturasDaLista.get()
            val painelAntes = leiturasDoPainel.get()
            rule.onNodeWithText("Tentar novamente").performScrollTo().performClick()
            assentar { leiturasDaLista.get() > listaAntes }
            // Com a lista e a casa em mãos, o painel também é consultado.
            if (conversa != Conversa.NENHUMA_SEM_CASA) assentar { leiturasDoPainel.get() > painelAntes }
        }
    }
}
