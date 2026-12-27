package br.com.frila.feature.suporte

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import br.com.frila.core.designsystem.tema.FrilaTheme
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A frase do aceite fica fora da parte que rola, logo acima do botão que bloqueia: assim está à vista com qualquer letra. Só numa
 * tela baixa demais ela rola junto com os botões, que vão depois dela.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi")
class AceiteVisivelNoDialogoTest {
    @get:Rule
    val rule = createComposeRule()

    /** Se a confirmação não parar de se desenhar, o teste cai em 15 s, e a mensagem diz o que ficou ocupado. */
    @Before
    fun limitarEspera() = esperarNoMaximo(15)

    @After
    fun devolverEspera() = esperarNoMaximo(60)

    /** Por reflexão: o Espresso vem junto do teste de Compose só em tempo de execução. */
    private fun esperarNoMaximo(segundos: Long) {
        val politicas = Class.forName("androidx.test.espresso.IdlingPolicies")
        listOf("setMasterPolicyTimeout", "setIdlingResourceTimeout").forEach { nome ->
            politicas.getMethod(nome, Long::class.javaPrimitiveType, TimeUnit::class.java).invoke(null, segundos, TimeUnit.SECONDS)
        }
    }

    private fun abrir(letra: Float) {
        RuntimeEnvironment.setFontScale(letra)
        rule.setContent {
            FrilaTheme {
                DialogoDeConfirmacao(
                    titulo = TextosSuporte.BLOQUEIO_TITULO,
                    mensagem = TextosSuporte.BLOQUEIO_EFEITO_ESTABELECIMENTO,
                    textoConfirmar = TextosSuporte.BLOQUEIO_CONFIRMAR,
                    aoConfirmar = {},
                    textoCancelar = TextosSuporte.CANCELAR,
                    aoCancelar = {},
                    comRegraDoBloqueio = true,
                )
            }
        }
    }

    private fun fraseFixaAcimaDoBotao(letra: Float) {
        abrir(letra)
        rule.onNodeWithTag("regra-do-bloqueio").assert(!hasAnyAncestor(hasScrollAction()))
        rule.onNodeWithTag("dialogo-destaque").assert(!hasAnyAncestor(hasScrollAction()))
        val frase = rule.onNodeWithTag("regra-do-bloqueio").getUnclippedBoundsInRoot()
        assertTrue(frase.bottom <= rule.onNodeWithTag("dialogo-destaque").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun letraNormal() = fraseFixaAcimaDoBotao(1.0f)

    @Test
    fun letraGrande() = fraseFixaAcimaDoBotao(1.6f)

    @Test
    fun letraMaxima() = fraseFixaAcimaDoBotao(2.0f)

    @Test
    @Config(qualifiers = "w360dp-h360dp-xhdpi")
    fun semEspacoRolaTudoEOBotaoVemDepoisDaFrase() {
        abrir(2.0f)
        rule.onNodeWithTag("regra-do-bloqueio").assert(hasAnyAncestor(hasScrollAction()))
        rule.onNodeWithTag("dialogo-destaque").assert(hasAnyAncestor(hasScrollAction()))
        val frase = rule.onNodeWithTag("regra-do-bloqueio").getUnclippedBoundsInRoot()
        assertTrue(frase.bottom <= rule.onNodeWithTag("dialogo-destaque").getUnclippedBoundsInRoot().top)
    }
}
