package br.com.frila.core.designsystem.componentes

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import br.com.frila.core.designsystem.tema.FrilaTheme
import java.time.Instant
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reproduz o achado A4: com o aparelho em inglês (`en-US`), o seletor de data deve continuar em `pt-BR`
 * (cabeçalho e calendário em português) sem alterar `Locale.getDefault()` do app inteiro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-xxhdpi")
class FrilaSeletorDeDataIdiomaTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var localeAnterior: Locale

    @Before
    fun setUp() {
        localeAnterior = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Locale.setDefault(localeAnterior)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun `com aparelho em ingles o seletor mostra cabecalho e mes em portugues sem mudar o idioma do app`() {
        val dataNatalUtcMs = Instant.parse("2026-12-25T00:00:00Z").toEpochMilli()

        rule.setContent {
            FrilaTheme {
                FrilaSeletorDeDataDialog(
                    dataInicialUtcMs = dataNatalUtcMs,
                    aoConfirmar = {},
                    aoFechar = {},
                    textoDeConfirmar = "Confirmar",
                    textoDeCancelar = "Cancelar",
                    titulo = "Data do início",
                )
            }
        }

        rule.onNodeWithText("dez.", substring = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("dezembro de 2026", substring = true, ignoreCase = true, useUnmergedTree = true).assertExists()
        assertEquals(0, rule.onAllNodesWithText("Dec", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(Locale.US, Locale.getDefault())
    }
}
