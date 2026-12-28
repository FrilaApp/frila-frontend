package br.com.frila.app.ui

import android.os.ParcelFileDescriptor
import android.view.ViewTreeObserver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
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

    /** Tela e letra de um teste. A altura é a `screenHeightDp` que a confirmação lê, sem as barras do sistema. */
    annotation class Tela(val largura: Int = 360, val altura: Int = 0, val letra: Float)

    private var tela = Tela(letra = 1.0f)

    /** Trocadas antes de a Activity abrir. A 320 dpi, 1 dp são 2 px. */
    private val aparelho = TestRule { base, descricao ->
        object : Statement() {
            override fun evaluate() {
                tela = descricao.getAnnotation(Tela::class.java)
                val recursos = InstrumentationRegistry.getInstrumentation().targetContext.resources
                try {
                    var alturaEmPx = 1560
                    executar("wm size ${tela.largura * 2}x$alturaEmPx")
                    executar("wm density 320")
                    executar("settings put system font_scale ${tela.letra}")
                    Thread.sleep(2_000)
                    if (tela.altura > 0) {
                        // As barras ocupam parte da tela: acerta a altura em px até a útil ser a pedida.
                        alturaEmPx += (tela.altura - recursos.configuration.screenHeightDp) * 2
                        executar("wm size ${tela.largura * 2}x$alturaEmPx")
                        Thread.sleep(2_000)
                    }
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

    private fun abrir() {
        var letraEmUso = 0f
        var larguraEmUso = 0
        var alturaEmUso = 0
        compose.setContent {
            letraEmUso = LocalDensity.current.fontScale
            larguraEmUso = LocalConfiguration.current.screenWidthDp
            alturaEmUso = LocalConfiguration.current.screenHeightDp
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
        assertEquals(tela.letra, letraEmUso, 0.01f)
        assertEquals(tela.largura, larguraEmUso)
        if (tela.altura > 0) assertEquals(tela.altura, alturaEmUso)
        assertQueODesenhoPara()
    }

    /** Com a confirmação parada, ninguém pode pedir outra medida nem outro desenho: seria laço, gastando bateria. */
    private fun assertQueODesenhoPara() {
        val janela = (compose.onNodeWithTag("dialogo-destaque").fetchSemanticsNode().root as ViewRootForTest).view
        var medidas = 0
        var desenhos = 0
        val aoMedir = ViewTreeObserver.OnGlobalLayoutListener { medidas++ }
        val aoDesenhar = ViewTreeObserver.OnDrawListener { desenhos++ }
        val instrumentacao = InstrumentationRegistry.getInstrumentation()
        // Deixa a animação de entrada do diálogo terminar antes de contar.
        Thread.sleep(1_000)
        instrumentacao.runOnMainSync {
            janela.viewTreeObserver.addOnGlobalLayoutListener(aoMedir)
            janela.viewTreeObserver.addOnDrawListener(aoDesenhar)
        }
        Thread.sleep(2_000)
        instrumentacao.runOnMainSync {
            janela.viewTreeObserver.removeOnGlobalLayoutListener(aoMedir)
            janela.viewTreeObserver.removeOnDrawListener(aoDesenhar)
        }
        assertTrue("A confirmação não parou de se desenhar: $medidas medidas e $desenhos desenhos em 2 s", medidas <= 2 && desenhos <= 2)
    }

    private fun SemanticsNodeInteraction.assertInteiroNaTela() {
        assertEquals(getUnclippedBoundsInRoot().height.value, getBoundsInRoot().height.value, 1f)
    }

    private fun fraseInteiraJuntoDoBotao() {
        abrir()
        val frase = compose.onNodeWithTag("regra-do-bloqueio")
        val botao = compose.onNodeWithTag("dialogo-destaque")
        // Primeiro o que a pessoa vê; a estrutura depois, para a falha dizer se a frase sumiu da tela.
        frase.assertInteiroNaTela()
        botao.assertInteiroNaTela()
        assertTrue(frase.getBoundsInRoot().bottom <= botao.getBoundsInRoot().top)
        frase.assert(!hasAnyAncestor(hasScrollAction()))
    }

    @Test
    @Tela(letra = 1.0f)
    fun letraNormal() = fraseInteiraJuntoDoBotao()

    @Test
    @Tela(letra = 1.6f)
    fun letraGrande() = fraseInteiraJuntoDoBotao()

    @Test
    @Tela(letra = 2.0f)
    fun letraMaxima() = fraseInteiraJuntoDoBotao()

    /** A altura exata em que a confirmação troca de "rola tudo" para "frase fixa". */
    @Test
    @Tela(altura = 560, letra = 2.0f)
    fun noLimiteDaAlturaAFraseSegueFixa() = fraseInteiraJuntoDoBotao()

    @Test
    @Tela(largura = 320, letra = 2.0f)
    fun janelaEstreitaComLetraMaxima() = fraseInteiraJuntoDoBotao()

    @Test
    @Tela(altura = 280, letra = 2.0f)
    fun telaBaixaRolaTudoEOBotaoVemDepoisDaFrase() {
        abrir()
        val botao = compose.onNodeWithTag("dialogo-destaque")
        botao.performScrollTo()

        botao.assertInteiroNaTela()
        val frase = compose.onNodeWithTag("regra-do-bloqueio")
        assertTrue(frase.getUnclippedBoundsInRoot().bottom <= botao.getUnclippedBoundsInRoot().top)
    }
}
