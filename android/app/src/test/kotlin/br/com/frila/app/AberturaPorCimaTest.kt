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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O que um aviso ou link abre: cada item tem a sua entrada na pilha, a de outro item entra por cima sem tirar a de antes, e
 * só o item que já está no topo é reaproveitado.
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

    private var montada = false

    /** Para o teste que repete o cenário: o conteúdo só pode ser posto uma vez. */
    private fun montarUmaVez() {
        if (!montada) montar()
        montada = true
    }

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
                // As três telas do app cujo link tem nome diferente do da rota.
                composable(Rotas.DETALHE, deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.DETALHE_VAGA })) {}
                composable(Rotas.OCORRENCIA, deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.SUPORTE })) {}
                composable(
                    RotasChamadaProfissional.RECEBIDA,
                    deepLinks = listOf(navDeepLink { uriPattern = RotasChamadaProfissional.DEEP_LINK_RECEBIDA }),
                ) {}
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
    fun `um item que ficou embaixo entra por cima outra vez, e o de baixo fica como estava`() {
        montar()
        abrir("item/a")
        val primeira = entrada()
        val primeiro = modelo!!
        abrir("item/b")
        val segunda = entrada()

        abrir("item/a")

        assertNotEquals(primeira, entrada())
        assertNotEquals(segunda, entrada())
        assertFalse("o modelo de baixo foi encerrado", primeiro.encerrado)
        voltar()
        assertEquals(segunda, entrada())
        voltar()
        assertEquals(primeira, entrada())
        assertSame(primeiro, modelo)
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

    @Test
    fun `o link de nome diferente da rota reaproveita o item do topo, e o de outro entra por cima`() {
        montar()
        val casos = listOf(
            "detalhe/a" to "frila://vagas/",
            "ocorrencia/a" to "frila://suporte?turno_id=",
            "chamada/recebida/a" to "frila://chamadas/",
        )
        for ((rota, link) in casos) {
            abrir(rota)
            val primeira = entrada()

            abrirPeloLink("${link}a")
            assertEquals(link, primeira, entrada())
            abrirPeloLink("${link}b")

            assertNotEquals(link, primeira, entrada())
            voltar()
            assertEquals(link, primeira, entrada())
        }
    }

    private fun argumento(nome: String): String? = rule.runOnIdle { nav.currentBackStackEntry?.arguments?.getString(nome) }

    /** Qual dos valores repetidos vale é escolha da navegação: é o que o mesmo link dá, aberto de uma tela neutra. */
    private fun identificadorAbertoDeUmaTelaNeutra(link: String): String? {
        abrir("lista")
        abrirPeloLink(link)
        val escolhido = argumento("turnoId")
        voltar()
        voltar()
        return escolhido
    }

    private fun repetidoNoLinkNaoReaproveita(primeiro: String, segundo: String) {
        montar()
        val link = "frila://suporte?turno_id=$primeiro&turno_id=$segundo"
        val escolhido = identificadorAbertoDeUmaTelaNeutra(link)
        abrir("ocorrencia/a")
        val daA = entrada()

        abrirPeloLink(link)

        assertNotEquals(daA, entrada())
        assertEquals(escolhido, argumento("turnoId"))
        voltar()
        assertEquals(daA, entrada())
        assertEquals("a", argumento("turnoId"))
    }

    @Test
    fun `identificador repetido no link nao reaproveita a tela, a depois b`() = repetidoNoLinkNaoReaproveita("a", "b")

    @Test
    fun `identificador repetido no link nao reaproveita a tela, b depois a`() = repetidoNoLinkNaoReaproveita("b", "a")

    @Test
    fun `identificador repetido no link nao reaproveita a tela, mesmo com o mesmo valor`() = repetidoNoLinkNaoReaproveita("a", "a")

    private fun reconhecido(link: String): Boolean = rule.runOnIdle { nav.graph.hasDeepLink(Uri.parse(link)) }

    @Test
    fun `identificador vazio ou tambem fora do lugar no link nao reaproveita a tela`() {
        montar()
        abrir("ocorrencia/a")
        val daA = entrada()
        for (link in listOf("frila://suporte?turno_id=a&turno_id=", "frila://suporte?turno_id=a&turnoId=b", "frila://suporte?turno_id=")) {
            assertTrue("o link não é reconhecido: $link", reconhecido(link))

            abrirPeloLink(link)

            assertNotEquals(link, daA, entrada())
            voltar()
            assertEquals(link, daA, entrada())
        }
    }

    @Test
    fun `uma tela aberta com o identificador vazio nunca e reaproveitada`() {
        montar()
        abrirPeloLink("frila://suporte?turno_id=")
        val vazia = entrada()
        assertEquals("", argumento("turnoId"))

        abrirPeloLink("frila://suporte?turno_id=")

        assertNotEquals(vazia, entrada())
        voltar()
        assertEquals(vazia, entrada())
    }

    /** Quem não o deixa abrir é o destino do app, que exige o turno; aqui vale a regra de que ele não é o item do topo. */
    @Test
    fun `o link sem a chave do identificador nao reaproveita a tela`() {
        montar()
        abrir("ocorrencia/a")
        val daA = entrada()

        abrirPeloLink("frila://suporte")

        assertNotEquals(daA, entrada())
        voltar()
        assertEquals(daA, entrada())
    }

    @Test
    fun `o valor codificado na consulta e o mesmo identificador`() {
        montar()
        abrir("ocorrencia/a")
        val daA = entrada()

        abrirPeloLink("frila://suporte?turno_id=%61")
        assertEquals(daA, entrada())
        abrirPeloLink("frila://suporte?turno_id=%62")

        assertNotEquals(daA, entrada())
        assertEquals("b", argumento("turnoId"))
        voltar()
        assertEquals(daA, entrada())
    }

    @Test
    fun `a chave escrita codificada nao conta como identificador`() {
        montar()
        abrir("ocorrencia/a")
        val daA = entrada()

        abrirPeloLink("frila://suporte?turno_id=a&turno%5Fid=b")
        assertEquals(daA, entrada())
        assertEquals("a", argumento("turnoId"))
        abrirPeloLink("frila://suporte?turno_id=b&turno%5Fid=a")

        assertNotEquals(daA, entrada())
        voltar()
        assertEquals(daA, entrada())
    }

    @Test
    fun `o que vem depois da cerquilha no link nao troca o item`() {
        montar()
        abrir("item/a")
        val primeira = entrada()

        abrirPeloLink("frila://item/a#aviso")

        assertEquals(primeira, entrada())
        assertEquals("a", argumento("itemId"))
    }

    @Test
    fun `id codificado e parametro opcional ausente seguem sendo o mesmo item`() {
        montar()
        abrirPeloLink("frila://item/a%20b?origem=lista")
        val primeira = entrada()
        assertEquals("a b", argumento("itemId"))

        abrirPeloLink("frila://item/a%20b")

        assertEquals(primeira, entrada())
        voltar()
        assertEquals("inicio", rota())
    }
}
