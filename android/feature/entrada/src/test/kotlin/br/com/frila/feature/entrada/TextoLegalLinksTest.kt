package br.com.frila.feature.entrada

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TextoLegalLinksTest {

    @get:Rule
    val rule = createComposeRule()

    private fun frase(): AnnotatedString {
        var resultado = AnnotatedString("")
        rule.setContent {
            FrilaTheme {
                resultado = fraseComLinksLegais(
                    antes = "Ao entrar, aceito os ",
                    termos = "Termos de Uso",
                    conector = " e a ",
                    privacidade = "Política de Privacidade",
                    depois = ".",
                )
            }
        }
        rule.waitForIdle()
        return resultado
    }

    @Test
    fun `termos e privacidade apontam para as urls certas, cada uma no seu texto`() {
        val texto = frase()
        val links = texto.getLinkAnnotations(0, texto.length)
            .map { it.item as LinkAnnotation.Url to texto.substring(it.start, it.end) }
            .sortedBy { texto.text.indexOf(it.second) }

        assertEquals(2, links.size)
        assertEquals("https://frilabr.com/termos", links[0].first.url)
        assertEquals("Termos de Uso", links[0].second)
        assertEquals("https://frilabr.com/privacidade", links[1].first.url)
        assertEquals("Política de Privacidade", links[1].second)
    }

    @Test
    fun `o texto da frase mantem a ordem e so os dois trechos sao link`() {
        val texto = frase()

        assertEquals("Ao entrar, aceito os Termos de Uso e a Política de Privacidade.", texto.text)
        assertEquals(0, texto.getLinkAnnotations(0, "Ao entrar, aceito os ".length).size)
        assertEquals(0, texto.getLinkAnnotations(texto.length - 1, texto.length).size)
    }
}
