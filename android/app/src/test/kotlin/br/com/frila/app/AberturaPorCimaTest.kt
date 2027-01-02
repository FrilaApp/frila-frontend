package br.com.frila.app

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O que um aviso ou link abre: cada item tem a sua entrada na pilha, a de outro item entra por cima sem tirar a de antes, e
 * voltar a um item que ficou logo abaixo não o empilha outra vez.
 */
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
                composable(
                    "item/{itemId}?origem={origem}",
                    deepLinks = listOf(navDeepLink { uriPattern = "frila://item/{itemId}" }),
                ) { modelo = viewModel { Modelo() } }
                composable("lista") { modelo = viewModel { Modelo() } }
            }
        }
        rule.waitForIdle()
    }

    private fun abrir(rota: String) {
        rule.runOnIdle { nav.abrirRota(rota) }
        rule.waitForIdle()
    }

    private fun abrirPeloLink(link: String) {
        rule.runOnIdle { nav.abrirLink(Uri.parse(link)) }
        rule.waitForIdle()
    }

    private fun entrada(): String? = rule.runOnIdle { nav.currentBackStackEntry?.id }

    private fun rota(): String? = rule.runOnIdle { nav.currentDestination?.route }

    private fun voltar() {
        rule.runOnIdle { nav.popBackStack() }
        rule.waitForIdle()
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
        voltar()
        assertEquals("inicio", rota())
    }

    @Test
    fun `outro id entra por cima, o anterior segue vivo, e voltar o devolve`() {
        montar()
        abrir("item/a")
        val primeira = entrada()
        val primeiro = modelo!!

        abrir("item/b")

        assertNotEquals(primeira, entrada())
        assertNotSame(primeiro, modelo)
        assertFalse(primeiro.encerrado)
        voltar()
        assertEquals(primeira, entrada())
        assertSame(primeiro, modelo)
    }

    @Test
    fun `voltar a um item que ficou logo abaixo volta a entrada dele, sem empilhar`() {
        montar()
        abrir("item/a")
        val primeira = entrada()
        abrir("item/b")

        abrir("item/a")

        assertEquals(primeira, entrada())
        voltar()
        assertEquals("inicio", rota())
    }

    @Test
    fun `com outra tela no meio, o item entra por cima e nao fecha o que estava aberto`() {
        montar()
        abrir("item/a")
        val primeira = entrada()
        abrir("lista")

        abrir("item/a")

        assertNotEquals(primeira, entrada())
        voltar()
        assertEquals("lista", rota())
    }

    @Test
    fun `tela sem id no caminho segue reaproveitada`() {
        montar()
        abrir("lista")
        val primeira = entrada()

        abrir("lista")

        assertEquals(primeira, entrada())
        voltar()
        assertEquals("inicio", rota())
    }

    @Test
    fun `o link segue a mesma regra`() {
        montar()
        abrirPeloLink("frila://item/a")
        val primeira = entrada()
        abrirPeloLink("frila://item/b")
        val segunda = entrada()

        abrirPeloLink("frila://item/b")

        assertNotEquals(primeira, segunda)
        assertEquals(segunda, entrada())
        voltar()
        assertEquals(primeira, entrada())
    }
}
