package br.com.frila.core.designsystem.componentes

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.input.TextFieldValue
import br.com.frila.core.designsystem.tema.FrilaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cartão do item 304: a decoração do `CampoDeTexto` (dica, apoio e erro). A dica só aparece com o campo vazio, e o erro toma o lugar do apoio.
 * As duas sobrecargas (`String` e `TextFieldValue`) montam a mesma decoração, então cada caso roda nas duas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CampoDeTextoDicaEApoioTest {

    @get:Rule
    val compose = createComposeRule()

    private val dica = "Ex.: Garçom de salão"
    private val apoio = "Aparece para quem busca a vaga."
    private val erro = "Preencha este campo."
    private val digitado = "Barman"

    private fun montar(comValor: Boolean, texto: String = "", apoio: String? = this.apoio, erro: String? = null) {
        compose.setContent { FrilaTheme { Campo(comValor, texto, apoio, erro) } }
    }

    @Composable
    private fun Campo(comValor: Boolean, texto: String, apoio: String?, erro: String?) {
        if (comValor) {
            CampoDeTexto(valor = TextFieldValue(texto), aoMudar = {}, rotulo = "Função", dica = dica, apoio = apoio, erro = erro)
        } else {
            CampoDeTexto(valor = texto, aoMudar = {}, rotulo = "Função", dica = dica, apoio = apoio, erro = erro)
        }
    }

    private fun quantos(texto: String) = compose.onAllNodesWithText(texto).fetchSemanticsNodes().size.toLong()

    private fun vazio_mostra_a_dica(comValor: Boolean) {
        montar(comValor)
        assertEquals(1L, quantos(dica))
    }

    private fun com_texto_a_dica_some(comValor: Boolean) {
        montar(comValor, texto = digitado)
        assertEquals("o texto digitado aparece", 1L, quantos(digitado))
        assertEquals("a dica some com texto", 0L, quantos(dica))
    }

    private fun sem_erro_apoio_aparece(comValor: Boolean) {
        montar(comValor)
        assertEquals(1L, quantos(apoio))
    }

    private fun com_erro_apoio_some(comValor: Boolean) {
        montar(comValor, erro = erro)
        assertEquals("o erro aparece", 1L, quantos(erro))
        assertEquals("o erro toma o lugar do apoio", 0L, quantos(apoio))
    }

    private fun com_erro_sem_apoio(comValor: Boolean) {
        montar(comValor, apoio = null, erro = erro)
        assertEquals(1L, quantos(erro))
    }

    @Test
    fun `campo vazio mostra a dica (String)`() = vazio_mostra_a_dica(false)

    @Test
    fun `campo vazio mostra a dica (TextFieldValue)`() = vazio_mostra_a_dica(true)

    @Test
    fun `com texto digitado, a dica some (String)`() = com_texto_a_dica_some(false)

    @Test
    fun `com texto digitado, a dica some (TextFieldValue)`() = com_texto_a_dica_some(true)

    @Test
    fun `sem erro, o apoio aparece (String)`() = sem_erro_apoio_aparece(false)

    @Test
    fun `sem erro, o apoio aparece (TextFieldValue)`() = sem_erro_apoio_aparece(true)

    @Test
    fun `com erro, o erro aparece e o apoio some (String)`() = com_erro_apoio_some(false)

    @Test
    fun `com erro, o erro aparece e o apoio some (TextFieldValue)`() = com_erro_apoio_some(true)

    @Test
    fun `com erro e sem apoio, o erro aparece (String)`() = com_erro_sem_apoio(false)

    @Test
    fun `com erro e sem apoio, o erro aparece (TextFieldValue)`() = com_erro_sem_apoio(true)
}
