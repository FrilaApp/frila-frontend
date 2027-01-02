package br.com.frila.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** [abrirPorCima]: a mesma tela com o mesmo id é reaproveitada; com outro id, a entrada sai e entra uma nova. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AberturaPorCimaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    class Modelo : ViewModel() {
        var encerrado = false
        override fun onCleared() {
            encerrado = true
        }
    }

    /** O modelo que a tela no topo está usando. */
    private var modelo: Modelo? = null

    private fun montar() {
        rule.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = "inicio") {
                composable("inicio") {}
                composable("item/{itemId}?origem={origem}") { modelo = viewModel { Modelo() } }
                composable("lista") { modelo = viewModel { Modelo() } }
            }
        }
        rule.waitForIdle()
    }

    private fun abrir(rota: String) {
        rule.runOnIdle { nav.abrirPorCima { nav.navigate(rota, it) } }
        rule.waitForIdle()
    }

    private fun entrada(): String? = rule.runOnIdle { nav.currentBackStackEntry?.id }

    private fun voltar(): String? {
        rule.runOnIdle { nav.popBackStack() }
        rule.waitForIdle()
        return rule.runOnIdle { nav.currentDestination?.route }
    }

    @Test
    fun `o mesmo id reaproveita a entrada e o modelo, mesmo com outro argumento opcional`() {
        montar()
        abrir("item/a?origem=lista")
        val primeira = entrada()
        val primeiro = modelo

        abrir("item/a")

        assertEquals(primeira, entrada())
        assertSame(primeiro, modelo)
        assertEquals("inicio", voltar())
    }

    @Test
    fun `outro id abre uma entrada nova no lugar, e o modelo do anterior e encerrado`() {
        montar()
        abrir("item/a")
        val primeira = entrada()
        val primeiro = modelo!!

        abrir("item/b")

        assertNotEquals(primeira, entrada())
        assertNotSame(primeiro, modelo)
        rule.waitUntil(5_000) { primeiro.encerrado }
        assertEquals("inicio", voltar())
    }

    @Test
    fun `tela sem id no caminho segue reaproveitada`() {
        montar()
        abrir("lista")
        val primeira = entrada()

        abrir("lista")

        assertEquals(primeira, entrada())
        assertEquals("inicio", voltar())
    }

    @Test
    fun `outra tela entra por cima, e voltar devolve a de antes`() {
        montar()
        abrir("item/a")
        val primeiro = modelo!!

        abrir("lista")

        assertTrue(!primeiro.encerrado)
        assertEquals("item/{itemId}?origem={origem}", voltar())
    }
}
