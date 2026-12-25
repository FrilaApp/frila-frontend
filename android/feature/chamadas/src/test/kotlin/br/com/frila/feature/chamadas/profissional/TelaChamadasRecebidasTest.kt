package br.com.frila.feature.chamadas.profissional

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TelaChamadasRecebidasTest {
    @get:Rule
    val rule = createComposeRule()

    private var tela by mutableStateOf(EstadoChamadasRecebidas())
    private val abertas = mutableListOf<String>()
    private var tentou = 0
    private var maisPedidas = 0

    private fun montar(inicial: EstadoChamadasRecebidas) {
        tela = inicial
        rule.setContent {
            FrilaTheme {
                ConteudoChamadasRecebidas(
                    tela = tela,
                    aoVoltar = {},
                    aoAbrirChamada = { abertas += it },
                    aoTentarNovamente = { tentou++ },
                    aoAtualizar = {},
                    aoCarregarMais = { maisPedidas++ },
                )
            }
        }
    }

    private fun rolarAte(tag: String) = rule.onNodeWithTag("tela-chamadas-recebidas").performScrollToNode(hasTestTag(tag))

    @Test
    fun oCartaoDizQuemChamouOQueQuandoEQuantoEAbreAChamada() {
        montar(
            EstadoChamadasRecebidas(
                status = StatusChamadasRecebidas.CONTEUDO,
                chamadas = listOf(chamadaResumo("x1", "aberta", 1), chamadaResumo("x2", "expirada", 2)),
            ),
        )
        val cartao = rule.onNodeWithTag("chamada-recebida-x1").assertHasClickAction()
        listOf("Aguardando resposta", "Bistrô Aurora", "Garçom", "20/11/2026 às 19:00 até 23:00").forEach { cartao.assertTextContains(it) }
        cartao.assertTextContains("180,00", substring = true)
        cartao.performClick()

        rolarAte("chamada-recebida-x2")
        rule.onNodeWithTag("chamada-recebida-x2").assertTextContains("Expirada")
        assertEquals(listOf("x1"), abertas)
        rule.onNodeWithText("Carregar mais chamadas").assertDoesNotExist()
    }

    @Test
    fun carregarMaisFicaDesligadoEnquantoLe() {
        montar(EstadoChamadasRecebidas(StatusChamadasRecebidas.CONTEUDO, listOf(chamadaResumo("x1", "aceita", 1)), temMais = true))
        rolarAte("chamadas-recebidas-carregar-mais")
        rule.onNodeWithTag("chamadas-recebidas-carregar-mais").assertIsEnabled().performClick()
        assertEquals(1, maisPedidas)

        tela = tela.copy(lendo = true)
        rule.onNodeWithTag("chamadas-recebidas-carregar-mais").assertIsNotEnabled()
    }

    @Test
    fun cadaEstadoTemOTextoDoIphone() {
        montar(EstadoChamadasRecebidas())
        mapOf(
            StatusChamadasRecebidas.VAZIO to "Quando um estabelecimento chamar você direto, a chamada aparece aqui.",
            StatusChamadasRecebidas.DESLIGADO to "A chamada direta está indisponível no momento.",
            StatusChamadasRecebidas.CONTA_SUSPENSA to
                "Sua conta está suspensa. Enquanto a suspensão durar, não é possível ver as chamadas.",
        ).forEach { (status, texto) ->
            tela = EstadoChamadasRecebidas(status = status)
            rule.onNodeWithText(texto).assertExists()
            rule.onNodeWithText("Tentar novamente").assertDoesNotExist()
        }
        mapOf(
            StatusChamadasRecebidas.SEM_REDE to "Sem conexão. Verifique sua internet e tente novamente.",
            StatusChamadasRecebidas.ERRO to "Não foi possível carregar suas chamadas. Tente novamente.",
        ).forEach { (status, texto) ->
            tela = EstadoChamadasRecebidas(status = status)
            rule.onNodeWithText(texto).assertExists()
            rule.onNodeWithText("Tentar novamente").performClick()
        }
        assertEquals(2, tentou)
    }

    @Test
    fun asFalhasComAListaNaTelaAvisamSemTirarAsChamadas() {
        val lista = EstadoChamadasRecebidas(StatusChamadasRecebidas.CONTEUDO, listOf(chamadaResumo("x1", "aceita", 1)))
        montar(lista.copy(desatualizada = true))
        rule.onNodeWithText("Não foi possível atualizar. A lista de chamadas pode estar desatualizada.").assertExists()
        rule.onNodeWithTag("chamada-recebida-x1").assertExists()

        tela = lista.copy(falhouAoCarregarMais = true)
        rule.onNodeWithText("Não foi possível carregar mais chamadas.").assertExists()
        rule.onNodeWithTag("chamada-recebida-x1").assertExists()
    }
}
