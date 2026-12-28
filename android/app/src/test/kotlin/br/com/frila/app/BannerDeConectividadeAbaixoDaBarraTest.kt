package br.com.frila.app

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A faixa "Sem conexão" num app que desenha de borda a borda: nada dela pode ficar sob a barra do sistema nem no recorte. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BannerDeConectividadeAbaixoDaBarraTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste() // C0-6b: testReleaseUnitTest

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private var status by mutableStateOf(StatusConectividade.SEM_CONEXAO)

    /** Monta a faixa como o app a monta e entrega à janela as margens do aparelho, em px. */
    private fun comMargens(barraDeCima: Int, recorte: Insets = Insets.NONE) {
        rule.setContent {
            FrilaTheme {
                Column(Modifier.fillMaxSize()) {
                    FaixaEConteudo(status = status) {
                        // Como as telas do app: o título recua sozinho para a barra do sistema.
                        Text("Título da tela", Modifier.statusBarsPadding())
                    }
                }
            }
        }
        val janela = (rule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val margens = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, barraDeCima, 0, 0))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), recorte)
            .build()
        rule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(janela, margens) }
        rule.waitForIdle()
    }

    private fun faixa() = rule.onNodeWithText("Sem conexão com a internet. Verifique sua rede.", substring = true)
        .fetchSemanticsNode().boundsInRoot

    @Test
    fun `a faixa nao cobre o titulo, e o titulo nao recua duas vezes para a barra`() {
        comMargens(barraDeCima = 100)

        val titulo = rule.onNodeWithText("Título da tela").fetchSemanticsNode().boundsInRoot
        assertTrue("faixa em ${faixa()}, título em $titulo", titulo.top >= faixa().bottom)
        assertTrue("faixa em ${faixa()}, título em $titulo", titulo.top - faixa().bottom < 100f)
    }

    @Test
    @Config(fontScale = 2f)
    fun `ao voltar a conexao em letra grande, o titulo sobe sem salto ate logo abaixo da barra`() {
        comMargens(barraDeCima = 100)
        fun altoDoTitulo() = rule.onNodeWithText("Título da tela").fetchSemanticsNode().boundsInRoot.top
        val caminho = mutableListOf(altoDoTitulo())

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { status = StatusConectividade.CONECTADO }
        repeat(90) {
            rule.mainClock.advanceTimeByFrame()
            caminho += altoDoTitulo()
        }

        assertTrue("o título desceu no caminho: $caminho", caminho.zipWithNext().all { (antes, depois) -> depois <= antes + 1f })
        assertTrue("o título passou por baixo da barra: $caminho", caminho.all { it >= 99f })
        assertEquals("o título termina logo abaixo da barra: $caminho", 100f, caminho.last(), 1f)
    }

    @Test
    fun `sem recorte, a faixa fica abaixo da barra do sistema`() {
        comMargens(barraDeCima = 100)

        assertTrue("faixa em ${faixa()}", faixa().top >= 100f)
    }

    @Test
    fun `com recorte no alto, a faixa fica abaixo dele`() {
        comMargens(barraDeCima = 100, recorte = Insets.of(0, 160, 0, 0))

        assertTrue("faixa em ${faixa()}", faixa().top >= 160f)
    }

    @Test
    fun `com o aparelho deitado, a faixa nao entra no recorte do lado`() {
        comMargens(barraDeCima = 60, recorte = Insets.of(140, 0, 0, 0))

        assertTrue("faixa em ${faixa()}", faixa().top >= 60f && faixa().left >= 140f)
    }
}
