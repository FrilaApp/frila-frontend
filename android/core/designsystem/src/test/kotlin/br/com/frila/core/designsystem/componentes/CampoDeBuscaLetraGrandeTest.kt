package br.com.frila.core.designsystem.componentes

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** T51: a dica em duas linhas não encosta na borda da caixa, e com uma linha a caixa segue na altura de sempre. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CampoDeBuscaLetraGrandeTest {

    @get:Rule
    val compose = createComposeRule()

    private val dica = "Buscar função ou estabelecimento"

    private fun montar() = compose.setContent {
        FrilaTheme { CampoDeBusca(texto = "", aoMudar = {}, dica = dica, modifier = Modifier.width(320.dp)) }
    }

    @Test
    @Config(sdk = [35], fontScale = 2f)
    fun `com letra 200 por cento sobra margem em cima e embaixo`() {
        montar()
        val caixa = compose.onNodeWithContentDescription(dica).getUnclippedBoundsInRoot()
        val texto = compose.onNodeWithText(dica, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("em cima: ${texto.top - caixa.top}", texto.top - caixa.top >= FrilaEspacamento.item)
        assertTrue("embaixo: ${caixa.bottom - texto.bottom}", caixa.bottom - texto.bottom >= FrilaEspacamento.item)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp")
    fun `com letra normal a altura nao muda`() {
        compose.setContent { FrilaTheme { CampoDeBusca(texto = "", aoMudar = {}, dica = "Buscar") } }
        val caixa = compose.onNodeWithContentDescription("Buscar").getUnclippedBoundsInRoot()
        assertEquals(FrilaMetricas.alturaCampo.value, (caixa.bottom - caixa.top).value, 0.5f)
    }
}
