package br.com.frila.app.ui

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.feature.suporte.AcoesDeSeguranca
import br.com.frila.feature.suporte.EstadoBloqueioDeAlvo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Em tela de 360 dp e letra grande, a frase do aceite tem de estar inteira na tela, logo acima do botão que bloqueia, sem rolar
 * nada. Roda no emulador porque só ali o texto é medido de verdade.
 */
@RunWith(AndroidJUnit4::class)
class AceiteDoBloqueioAVistaInstrumentedTest {

    private val compose = createComposeRule()

    private var letra = "1.6"

    private fun executar(comando: String) {
        val saida = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(comando)
        ParcelFileDescriptor.AutoCloseInputStream(saida).use { it.readBytes() }
    }

    /** Antes de a tela existir: 720 x 1560 px a 320 dpi são 360 x 780 dp. */
    private val tela = object : ExternalResource() {
        override fun before() {
            executar("wm size 720x1560")
            executar("wm density 320")
        }

        override fun after() {
            executar("wm size reset")
            executar("wm density reset")
            executar("settings put system font_scale 1.0")
        }
    }

    @get:Rule
    val regras: RuleChain = RuleChain.outerRule(tela).around(compose)

    private fun SemanticsNodeInteraction.assertInteiroNaTela() {
        assertEquals(getUnclippedBoundsInRoot().height.value, getBoundsInRoot().height.value, 1f)
    }

    private fun fraseInteiraJuntoDoBotao(escala: String) {
        letra = escala
        executar("settings put system font_scale $letra")
        val recursos = InstrumentationRegistry.getInstrumentation().targetContext.resources
        compose.waitUntil(10_000) { recursos.configuration.fontScale == escala.toFloat() && recursos.configuration.screenWidthDp == 360 }
        compose.setContent {
            FrilaTheme {
                AcoesDeSeguranca(
                    nome = "Pessoa de teste",
                    estado = EstadoBloqueioDeAlvo(dialogoAberto = true, regraNoDialogo = true),
                    aoDenunciar = {},
                    aoAbrirBloqueio = {},
                    aoConfirmarBloqueio = {},
                    aoCancelarBloqueio = {},
                )
            }
        }
        compose.waitForIdle()

        val frase = compose.onNodeWithTag("regra-do-bloqueio")
        val botao = compose.onNodeWithTag("dialogo-destaque")
        frase.assertInteiroNaTela()
        botao.assertInteiroNaTela()
        assertTrue(frase.getBoundsInRoot().bottom <= botao.getBoundsInRoot().top)
    }

    @Test
    fun letra16() = fraseInteiraJuntoDoBotao("1.6")

    @Test
    fun letra20() = fraseInteiraJuntoDoBotao("2.0")
}
