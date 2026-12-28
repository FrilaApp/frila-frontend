package br.com.frila.feature.suporte

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProtegerNosRecentesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var aberta by mutableStateOf(true)

    private fun protegida() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private fun abrir(sdk: Int) {
        rule.setContent { if (aberta) ProtegerNosRecentes(sdk) }
        rule.waitForIdle()
    }

    private fun sair() {
        aberta = false
        rule.waitForIdle()
    }

    @Test
    fun ateOAndroid12ProtegeEnquantoAbertaEDevolveAoSair() {
        abrir(sdk = 32)
        assertEquals(true, protegida())

        sair()

        assertEquals(false, protegida())
    }

    @Test
    fun quemJaEstavaProtegidaContinua() {
        rule.runOnUiThread { rule.activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        abrir(sdk = 28)

        sair()

        assertEquals(true, protegida())
    }

    @Test
    fun noAndroid13NadaMudaNaJanela() {
        abrir(sdk = 33)

        assertEquals(false, protegida())
    }
}
