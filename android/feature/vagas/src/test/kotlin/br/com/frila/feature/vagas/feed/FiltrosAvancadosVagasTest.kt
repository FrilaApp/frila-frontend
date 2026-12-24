package br.com.frila.feature.vagas.feed

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoVagas
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class FiltrosAvancadosVagasTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `botao do feed abre o bottom sheet e tem alvo minimo`() {
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { respond("[]") },
        )
        val viewModel = FeedVagasViewModel(
            ServicoVagas(cliente),
            escopo = CoroutineScope(Dispatchers.Default),
        )
        compose.setContent {
            FrilaTheme {
                TelaFeedVagas(viewModel = viewModel, aoAbrirDetalhe = {})
            }
        }

        compose.onNodeWithContentDescription("Abrir filtros avançados")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        compose.onNodeWithText("Filtros avançados").assertIsDisplayed()
    }

    @Test
    fun `bottom sheet exibe titulo chips e acoes acessiveis`() {
        compose.setContent {
            FrilaTheme {
                FiltrosAvancadosVagas(
                    filtroRemuneracao = FiltroRemuneracao.CEM,
                    filtroPeriodo = FiltroPeriodo.MANHA,
                    aoSelecionarRemuneracao = {},
                    aoSelecionarPeriodo = {},
                    aoAplicar = {},
                    aoLimpar = {},
                    aoFechar = {},
                )
            }
        }

        compose.onNodeWithText("Filtros avançados")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("R$ 100+")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "selecionado"))
        compose.onNodeWithText("Manhã")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "selecionado"))
        compose.onNodeWithText("Aplicar filtros")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Limpar")
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `chips nao selecionados anunciam estado ao TalkBack`() {
        compose.setContent {
            FrilaTheme {
                FiltrosAvancadosVagas(
                    filtroRemuneracao = FiltroRemuneracao.QUALQUER,
                    filtroPeriodo = FiltroPeriodo.QUALQUER,
                    aoSelecionarRemuneracao = {},
                    aoSelecionarPeriodo = {},
                    aoAplicar = {},
                    aoLimpar = {},
                    aoFechar = {},
                )
            }
        }

        compose.onNodeWithText("R$ 150+")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "não selecionado"))
        compose.onNodeWithText("Noite")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "não selecionado"))
    }

    @Test
    fun `bottom sheet exibe secao e slider de remuneracao por hora`() {
        compose.setContent {
            FrilaTheme {
                FiltrosAvancadosVagas(
                    filtroRemuneracao = FiltroRemuneracao.QUALQUER,
                    filtroPeriodo = FiltroPeriodo.QUALQUER,
                    faixaRemuneracaoHora = FaixaRemuneracaoHora(minima = 25f, maxima = 100f, ativa = true),
                    aoSelecionarRemuneracao = {},
                    aoSelecionarPeriodo = {},
                    aoAlterarFaixaRemuneracaoHora = {},
                    aoAplicar = {},
                    aoLimpar = {},
                    aoFechar = {},
                )
            }
        }

        compose.onNodeWithText("Valor por hora").assertIsDisplayed()
        compose.onNodeWithText("R$ 25/h a R$ 100/h").assertIsDisplayed()
        compose.onNodeWithContentDescription("Faixa de valor de R$ 25 por hora até R$ 100 por hora")
            .assertIsDisplayed()
    }

    /** Lê os pontos da barra desenhada: conferir só a função das cores não pega a barra que deixar de usá-la. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a barra de valor por hora separa a faixa escolhida do resto (T49)`() {
        var tinta = Color.Unspecified
        var borda = Color.Unspecified
        compose.setContent {
            FrilaTheme {
                tinta = FrilaTema.cores.tinta
                borda = FrilaTema.cores.borda
                BarraDeValorPorHora(FaixaRemuneracaoHora(minima = 25f, maxima = 100f, ativa = true)) {}
            }
        }
        val no = compose.onNodeWithContentDescription("Faixa de valor de R$ 25 por hora até R$ 100 por hora").fetchSemanticsNode()
        val vista = (no.root as ViewRootForTest).view
        val imagem = Bitmap.createBitmap(vista.width, vista.height, Bitmap.Config.ARGB_8888)
        vista.draw(Canvas(imagem))
        val area = no.boundsInRoot
        val corMaisComum = { de: Float, ate: Float ->
            ((area.left + area.width * de).toInt()..(area.left + area.width * ate).toInt())
                .groupingBy { imagem.getPixel(it, area.center.y.toInt()) }.eachCount().maxBy { it.value }.key
        }

        // De R$ 20 a R$ 150: a faixa de 25 a 100 vai de 4% a 62% da barra.
        assertEquals(tinta.toArgb(), corMaisComum(0.15f, 0.5f))
        assertEquals(borda.toArgb(), corMaisComum(0.7f, 0.95f))
        assertNotEquals(tinta, borda)
    }
}
