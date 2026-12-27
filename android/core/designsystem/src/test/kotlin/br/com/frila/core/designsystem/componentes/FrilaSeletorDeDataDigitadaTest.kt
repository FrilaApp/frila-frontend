package br.com.frila.core.designsystem.componentes

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import br.com.frila.core.designsystem.tema.FrilaTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A data digitada é a data usada: o que não existe, ou não pode, é recusado com aviso, nunca ajustado. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pt-rBR-w411dp-h891dp-xxhdpi", fontScale = 2f)
class FrilaSeletorDeDataDigitadaTest {

    @get:Rule
    val rule = createComposeRule()

    private var escolhida: Instant? = null
    private var fechou = false

    private fun digitar(texto: String, datas: SelectableDates? = null) {
        rule.setContent {
            FrilaTheme {
                FrilaSeletorDeDataDialog(
                    dataInicialUtcMs = Instant.parse("2027-01-10T00:00:00Z").toEpochMilli(),
                    aoConfirmar = { escolhida = Instant.ofEpochMilli(it) },
                    aoFechar = { fechou = true },
                    textoDeConfirmar = "Confirmar",
                    textoDeCancelar = "Cancelar",
                    datasSelecionaveis = datas ?: object : SelectableDates {},
                )
            }
        }
        rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(texto)
        rule.onNodeWithText("Confirmar").performClick()
        rule.waitForIdle()
    }

    private fun recusada(aviso: String) {
        assertEquals(null, escolhida)
        assertEquals(false, fechou)
        rule.onNodeWithText(aviso, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `31 de fevereiro e recusado com aviso`() {
        digitar("31022027")
        recusada("Essa data não existe.")
    }

    @Test
    fun `29 de fevereiro fora de ano bissexto e recusado`() {
        digitar("29022027")
        recusada("Essa data não existe.")
    }

    @Test
    fun `29 de fevereiro em ano bissexto vale`() {
        digitar("29022028")
        assertEquals(Instant.parse("2028-02-29T00:00:00Z"), escolhida)
        assertEquals(true, fechou)
    }

    @Test
    fun `data passada que a tela nao permite e recusada`() {
        val desde2027 = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                utcTimeMillis >= Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()
        }
        digitar("01012020", desde2027)
        recusada("Essa data não pode ser escolhida.")
    }

    @Test
    fun `data incompleta nao fecha o dialogo`() {
        digitar("3101")
        recusada("Digite a data no formato dd/mm/aaaa.")
    }

    @Test
    fun `o alternador leva ao calendario e a data digitada vai junto`() {
        rule.setContent {
            FrilaTheme {
                FrilaSeletorDeDataDialog(
                    dataInicialUtcMs = null,
                    aoConfirmar = { escolhida = Instant.ofEpochMilli(it) },
                    aoFechar = {},
                    textoDeConfirmar = "Confirmar",
                    textoDeCancelar = "Cancelar",
                )
            }
        }
        rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("15032028")
        rule.onNodeWithContentDescription("Mudar para o calendário").performScrollTo().performClick()
        rule.onNodeWithText("março de 2028", ignoreCase = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Confirmar").performClick()
        assertEquals(Instant.parse("2028-03-15T00:00:00Z"), escolhida)
    }
}
