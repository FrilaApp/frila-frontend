package br.com.frila.app.ui

import android.os.ParcelFileDescriptor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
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
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * A frase do aceite tem de estar inteira na tela, logo acima do botão que bloqueia, sem rolar nada, também com letra grande em
 * tela de 360 dp. Só numa tela baixa demais ela rola junto com os botões, que vão depois dela. Roda no emulador porque só ali o
 * texto é medido de verdade.
 */
@RunWith(AndroidJUnit4::class)
class AceiteDoBloqueioAVistaInstrumentedTest {

    private val compose = createComposeRule()

    private fun executar(comando: String) {
        val saida = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(comando)
        ParcelFileDescriptor.AutoCloseInputStream(saida).use { it.readBytes() }
    }

    /** Tela e letra de cada teste, trocadas antes de a Activity abrir. A 320 dpi, 720 px são 360 dp. */
    private val aparelho = TestRule { base, descricao ->
        object : Statement() {
            override fun evaluate() {
                val letra = descricao.methodName.substringAfter("letra").take(2).let { "${it[0]}.${it[1]}" }
                val altura = if (descricao.methodName.startsWith("telaBaixa")) 720 else 1560
                try {
                    executar("wm size 720x$altura")
                    executar("wm density 320")
                    executar("settings put system font_scale $letra")
                    Thread.sleep(2_000)
                    base.evaluate()
                } finally {
                    executar("wm size reset")
                    executar("wm density reset")
                    executar("settings put system font_scale 1.0")
                }
            }
        }
    }

    @get:Rule
    val regras: RuleChain = RuleChain.outerRule(aparelho).around(compose)

    private fun abrir(letra: Float) {
        var letraEmUso = 0f
        var larguraEmUso = 0
        compose.setContent {
            letraEmUso = LocalDensity.current.fontScale
            larguraEmUso = LocalConfiguration.current.screenWidthDp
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
        // Sem isto, um aparelho que ignorasse a troca deixaria o teste passar sem provar nada.
        assertEquals(letra, letraEmUso, 0.01f)
        assertEquals(360, larguraEmUso)
    }

    private fun SemanticsNodeInteraction.assertInteiroNaTela() {
        assertEquals(getUnclippedBoundsInRoot().height.value, getBoundsInRoot().height.value, 1f)
    }

    private fun fraseInteiraJuntoDoBotao(letra: Float) {
        abrir(letra)
        val frase = compose.onNodeWithTag("regra-do-bloqueio")
        val botao = compose.onNodeWithTag("dialogo-destaque")
        frase.assert(!hasAnyAncestor(hasScrollAction()))
        frase.assertInteiroNaTela()
        botao.assertInteiroNaTela()
        assertTrue(frase.getBoundsInRoot().bottom <= botao.getBoundsInRoot().top)
    }

    @Test
    fun letra10() = fraseInteiraJuntoDoBotao(1.0f)

    @Test
    fun letra16() = fraseInteiraJuntoDoBotao(1.6f)

    @Test
    fun letra20() = fraseInteiraJuntoDoBotao(2.0f)

    @Test
    fun telaBaixaComLetra20RolaTudoEOBotaoVemDepoisDaFrase() {
        abrir(2.0f)
        val botao = compose.onNodeWithTag("dialogo-destaque")
        botao.performScrollTo()

        botao.assertInteiroNaTela()
        val frase = compose.onNodeWithTag("regra-do-bloqueio")
        assertTrue(frase.getUnclippedBoundsInRoot().bottom <= botao.getUnclippedBoundsInRoot().top)
    }
}
