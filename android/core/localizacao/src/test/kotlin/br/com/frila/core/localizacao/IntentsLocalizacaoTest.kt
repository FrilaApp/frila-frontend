package br.com.frila.core.localizacao

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.mockk.EqMatcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * O módulo não usa Robolectric: `Intent` e `Uri` são stubs do android.jar, então o teste observa
 * a construção (ação e dados) por MockK em vez de ler o estado do Intent.
 */
class IntentsLocalizacaoTest {

    @BeforeEach
    fun preparar() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setData(any()) } returns mockk<Intent>()
        mockkStatic(Uri::class)
    }

    @AfterEach
    fun limpar() {
        unmockkAll()
    }

    @Test
    fun `intent do app abre os detalhes do app com o pacote em package`() {
        val uri = mockk<Uri>()
        every { Uri.fromParts("package", "br.com.frila.teste", null) } returns uri
        val contexto = mockk<Context>()
        every { contexto.packageName } returns "br.com.frila.teste"
        every {
            constructedWith<Intent>(EqMatcher(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)).action
        } returns ACAO_CONSTRUIDA

        val intent = criarIntentConfiguracoesApp(contexto)

        assertEquals(ACAO_CONSTRUIDA, intent.action)
        verify(exactly = 1) {
            constructedWith<Intent>(EqMatcher(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)).setData(uri)
        }
    }

    @Test
    fun `intent do GPS abre as fontes de localizacao e nao leva dados`() {
        every {
            constructedWith<Intent>(EqMatcher(Settings.ACTION_LOCATION_SOURCE_SETTINGS)).action
        } returns ACAO_CONSTRUIDA

        val intent = criarIntentConfiguracoesGps()

        assertEquals(ACAO_CONSTRUIDA, intent.action)
        verify(exactly = 0) { anyConstructed<Intent>().setData(any()) }
    }

    @Test
    fun `abrir configuracoes dispara a activity e devolve true`() {
        val contexto = mockk<Context>(relaxed = true)
        val intent = mockk<Intent>()

        assertTrue(abrirConfiguracoesComFallback(contexto, intent))
        verify(exactly = 1) { contexto.startActivity(intent) }
    }

    @Test
    fun `sem activity para a tela devolve false sem lancar`() {
        val contexto = mockk<Context>()
        val intent = mockk<Intent>()
        every { contexto.startActivity(intent) } throws ActivityNotFoundException()

        assertFalse(abrirConfiguracoesComFallback(contexto, intent))
    }

    private companion object {
        // Só o Intent criado com a ação esperada devolve este valor; qualquer outra ação devolve null.
        const val ACAO_CONSTRUIDA = "acao-construida"
    }
}
