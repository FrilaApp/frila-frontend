package br.com.frila.core.designsystem.componentes

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CanaisDoLigue180Test {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `abre a pagina oficial do Ligue 180 com ACTION_VIEW, NEW_TASK e alvo de 48dp`() {
        val abertos = mutableListOf<Intent>()
        compose.setContent {
            val origem = LocalContext.current
            val contexto = object : ContextWrapper(origem) {
                override fun startActivity(intent: Intent) {
                    abertos += intent
                }
            }
            CompositionLocalProvider(LocalContext provides contexto) {
                FrilaTheme { CanaisDoLigue180() }
            }
        }

        compose.onNodeWithText(TextosCanaisDoLigue180.ROTULO)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()

        assertEquals(1, abertos.size)
        assertEquals(Intent.ACTION_VIEW, abertos.single().action)
        assertEquals(TextosCanaisDoLigue180.ENDERECO, abertos.single().dataString)
        assertTrue(abertos.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `sem navegador nao derruba a tela e avisa a pessoa`() {
        compose.setContent {
            val origem = LocalContext.current
            val contexto = object : ContextWrapper(origem) {
                override fun startActivity(intent: Intent) {
                    throw ActivityNotFoundException("sem navegador")
                }
            }
            CompositionLocalProvider(LocalContext provides contexto) {
                FrilaTheme { CanaisDoLigue180() }
            }
        }

        compose.onNodeWithText(TextosCanaisDoLigue180.ROTULO).performClick()
        compose.waitForIdle()

        assertEquals(
            "Não encontramos um navegador neste aparelho. O endereço é: www.gov.br/mulheres/pt-br/ligue180",
            ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun `desabilitado nao tenta abrir o navegador`() {
        val abertos = mutableListOf<Intent>()
        compose.setContent {
            val origem = LocalContext.current
            val contexto = object : ContextWrapper(origem) {
                override fun startActivity(intent: Intent) {
                    abertos += intent
                }
            }
            CompositionLocalProvider(LocalContext provides contexto) {
                FrilaTheme { CanaisDoLigue180(habilitado = false) }
            }
        }

        compose.onNodeWithText(TextosCanaisDoLigue180.ROTULO).performClick()

        assertTrue(abertos.isEmpty())
    }
}
