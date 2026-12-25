package br.com.frila.feature.vagas.publicacao

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Garante o comportamento do seletor de data (`FrilaSeletorDeDataDialog`) em fonte normal (100%) e grande (200%):
 * - A 200%, abre em `DisplayMode.Input`, mantém o alternador para o calendário e o cabeçalho exibe o ano inteiro sem corte.
 * - A 100%, continua abrindo em `DisplayMode.Picker` (calendário) com o ano inteiro no cabeçalho.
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

    private fun abrirSeletor(fontScale: Float) {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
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

    private fun assertCabecalhoSemCorte() {
        val cabecalho = rule.onNodeWithText("dez.", substring = true, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        cabecalho.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val layout = layouts.single()
        assertFalse("cabeçalho cortou o ano: '${layout.layoutInput.text}'", layout.hasVisualOverflow)
        assertEquals(layout.layoutInput.text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    @Test
    @Config(sdk = [35], qualifiers = "pt-rBR-w411dp-h891dp-xxhdpi", fontScale = 2f)
    fun `em fonte 200 por cento abre no modo digitavel, mostra o ano inteiro e mantem alternador para calendario`() {
        abrirSeletor(fontScale = 2f)

        // Modo inicial DisplayMode.Input: há campo editável para digitar a data.
        assertEquals(1, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        assertCabecalhoSemCorte()

        // Alternador para o calendário continua disponível e abre a grade de dias.
        val alternarParaCalendario = rule.onNode(
            SemanticsMatcher("alternar para calendário") { node ->
                val desc = node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
                    ?.joinToString(" ").orEmpty().lowercase(Locale("pt", "BR"))
                "agenda" in desc || "calendário" in desc || "calendar" in desc
            },
        )
        alternarParaCalendario.performClick()
        rule.waitForIdle()

        assertEquals(0, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        assertCabecalhoSemCorte()
    }

    @Test
    @Config(sdk = [35], qualifiers = "pt-rBR-w411dp-h891dp-xxhdpi", fontScale = 1f)
    fun `em fonte 100 por cento continua abrindo no calendario e mostra o ano inteiro`() {
        abrirSeletor(fontScale = 1f)

        // Modo inicial DisplayMode.Picker: sem campo digitável e com os dias do mês visíveis.
        assertEquals(0, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        rule.onNodeWithText("25 de dezembro de 2026", substring = true).assertExists()
        assertCabecalhoSemCorte()
    }
}
