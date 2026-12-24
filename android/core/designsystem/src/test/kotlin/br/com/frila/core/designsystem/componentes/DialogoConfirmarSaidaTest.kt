package br.com.frila.core.designsystem.componentes

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Cartão do item 305: `DialogoConfirmarSaida` avisa só a escolha. Fechar por fora (voltar) conta como Cancelar, e nunca como Sair.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DialogoConfirmarSaidaTest {

    @get:Rule
    val compose = createComposeRule()

    private var cancelou = 0
    private var confirmou = 0

    private fun montar() {
        compose.setContent { FrilaTheme { DialogoConfirmarSaida(aoCancelar = { cancelou++ }, aoConfirmar = { confirmou++ }) } }
    }

    @Test
    fun `o botao Cancelar chama aoCancelar e nao aoConfirmar`() {
        montar()
        compose.onNodeWithTag(TextosConfirmarSaida.TAG_CANCELAR).performClick()
        assertEquals(1 to 0, cancelou to confirmou)
    }

    @Test
    fun `o botao Sair chama aoConfirmar e nao aoCancelar`() {
        montar()
        compose.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
        assertEquals(0 to 1, cancelou to confirmou)
    }

    @Test
    fun `fechar por fora com o voltar conta como Cancelar`() {
        montar()
        val dialogo = ShadowDialog.getLatestDialog()
        dialogo.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        dialogo.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        compose.waitForIdle()
        assertEquals(1 to 0, cancelou to confirmou)
    }

    @Test
    fun `Excluir conta so aparece quando pedido e nao sai nem cancela`() {
        var excluiu = 0
        compose.setContent {
            FrilaTheme { DialogoConfirmarSaida(aoCancelar = { cancelou++ }, aoConfirmar = { confirmou++ }, aoExcluirConta = { excluiu++ }) }
        }
        compose.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performClick()
        assertEquals(Triple(0, 0, 1), Triple(cancelou, confirmou, excluiu))
    }

    @Test
    fun `sem o pedido, a confirmacao de sair continua sem Excluir conta`() {
        montar()
        compose.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).assertDoesNotExist()
    }
}
