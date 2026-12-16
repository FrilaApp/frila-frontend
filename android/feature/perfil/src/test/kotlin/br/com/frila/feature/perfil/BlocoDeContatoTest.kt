package br.com.frila.feature.perfil

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O perfil mostra só o e-mail copiável; preserva retorno visual e semântica de acessibilidade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class BlocoDeContatoTest {

    @get:Rule
    val rule = createComposeRule()

    private val copiados = mutableListOf<String>()

    private fun montar(email: String? = "ana@exemplo.com") {
        rule.setContent { FrilaTheme { BlocoDeContato(email = email, aoCopiar = { copiados += it }) } }
    }

    @Test
    fun `mostra o email sem linha de telefone`() {
        montar()

        rule.onNodeWithText("Telefone").assertDoesNotExist()
        rule.onNodeWithTag("perfil-telefone").assertDoesNotExist()
        rule.onNodeWithText(TextosContatoDoPerfil.EMAIL).assertIsDisplayed()
        rule.onNodeWithText("ana@exemplo.com").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("+5561988887777").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `tocar no email copia o email`() {
        montar()

        rule.onNodeWithTag("perfil-email").performClick()

        assertEquals(listOf("ana@exemplo.com"), copiados)
    }

    @Test
    fun `depois de copiar mostra Copiado no lugar do valor e o valor volta sozinho`() {
        montar()

        rule.onNodeWithTag("perfil-email").performClick()
        rule.onNodeWithText(TextosContatoDoPerfil.COPIADO).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("ana@exemplo.com").fetchSemanticsNodes().isEmpty())
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText(TextosContatoDoPerfil.COPIADO).assertIsDisplayed()

        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("ana@exemplo.com").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText(TextosContatoDoPerfil.COPIADO).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `contato vazio mostra o travessao e nao copia nada`() {
        montar(email = null)

        rule.onAllNodesWithText(TextosContatoDoPerfil.NAO_INFORMADO).let { assertEquals(1, it.fetchSemanticsNodes().size) }
        rule.onNodeWithTag("perfil-email").performClick()

        assertTrue(copiados.isEmpty())
    }

    @Test
    fun `a acao de copiar tem o nome Copiar para o leitor de tela`() {
        montar()

        val acao = rule.onNodeWithTag("perfil-email").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)
        assertEquals(TextosContatoDoPerfil.COPIAR, acao?.label)
    }

}
