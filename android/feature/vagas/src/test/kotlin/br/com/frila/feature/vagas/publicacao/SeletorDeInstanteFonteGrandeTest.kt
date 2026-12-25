package br.com.frila.feature.vagas.publicacao

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import br.com.frila.core.designsystem.tema.FrilaTheme
import java.time.Instant
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reproduz o achado A8: no seletor de data do Material 3 com fonte 200% em pt-BR,
 * o cabeçalho corta o ano ("25 de dez. de 2026") e o botão de próximo mês é empurrado
 * para fora da largura fixa do DatePickerDialog (360 dp).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pt-rBR-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeletorDeInstanteFonteGrandeTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var localeAnterior: Locale

    @Before
    fun setUp() {
        localeAnterior = Locale.getDefault()
        Locale.setDefault(Locale("pt", "BR"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(localeAnterior)
    }

    private fun abrirSeletorEm200() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                FrilaTheme {
                    SeletorDeInstante(
                        titulo = "Início",
                        rotuloData = "Data do início",
                        rotuloHora = "Hora do início",
                        instante = Instant.parse("2026-12-25T15:00:00Z"),
                        erro = null,
                        habilitado = true,
                        textoDeConfirmar = "Confirmar",
                        textoDeCancelar = "Cancelar",
                        aoMudar = {},
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("Data do início", substring = true).performClick()
        rule.onNodeWithText("Confirmar").assertExists()
    }

    @Test
    fun `em fonte 200 por cento cabecalho mostra o ano inteiro`() {
        abrirSeletorEm200()

        val cabecalho = rule.onNodeWithText("dez.", substring = true, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        cabecalho.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val layout = layouts.single()
        assertFalse("cabeçalho cortou o ano: '${layout.layoutInput.text}'", layout.hasVisualOverflow)
    }
}
