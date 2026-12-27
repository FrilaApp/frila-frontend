package br.com.frila.feature.vagas.publicacao

import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * O gesto de voltar começa como um toque na borda, fora do cartão do seletor. Se o seletor fechar já nesse toque, o
 * voltar chega sem diálogo aberto e fecha a tela "Nova vaga" inteira, com o que foi preenchido. Com o Compose 1.8.3
 * era o que acontecia; o seletor só pode fechar por toque fora quando o toque termina fora (e não é cancelado).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SeletorDeInstanteToqueForaTest {

    @get:Rule
    val rule = createComposeRule()

    private fun abrirSeletorDeData() {
        rule.setContent {
            FrilaTheme {
                SeletorDeInstante(
                    titulo = "Início",
                    rotuloData = "Data do início",
                    rotuloHora = "Hora do início",
                    instante = Instant.parse("2026-11-10T15:00:00Z"),
                    erro = null,
                    habilitado = true,
                    textoDeConfirmar = "Confirmar",
                    textoDeCancelar = "Cancelar",
                    aoMudar = {},
                )
            }
        }
        rule.onNodeWithContentDescription("Data do início", substring = true).performClick()
        rule.onNodeWithText("Cancelar").assertExists()
    }

    private fun tocarFora(vararg acoes: Int) {
        rule.runOnUiThread {
            val dialogo = ShadowDialog.getLatestDialog()
            acoes.forEach { acao ->
                val toque = MotionEvent.obtain(0L, 0L, acao, -10f, -10f, 0)
                dialogo.onTouchEvent(toque)
                toque.recycle()
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `toque fora cancelado pelo gesto do sistema nao fecha o seletor`() {
        abrirSeletorDeData()

        tocarFora(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL)

        rule.onNodeWithText("Cancelar").assertExists()
    }

    @Test
    fun `toque fora completo continua fechando o seletor`() {
        abrirSeletorDeData()

        tocarFora(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)

        rule.onNodeWithText("Cancelar").assertDoesNotExist()
    }
}
