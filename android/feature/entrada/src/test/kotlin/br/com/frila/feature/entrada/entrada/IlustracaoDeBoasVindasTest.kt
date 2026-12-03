package br.com.frila.feature.entrada.entrada

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IlustracaoDeBoasVindasTest {

    @Test
    fun exibeNoTemaClaroComFonteNormalETelaAlta() {
        assertTrue(
            deveExibirIlustracaoDeBoasVindas(
                temaEscuro = false,
                fontScale = 1.0f,
                screenHeightDp = 640,
            ),
        )
        assertTrue(
            deveExibirIlustracaoDeBoasVindas(
                temaEscuro = false,
                fontScale = 1.49f,
                screenHeightDp = 640,
            ),
        )
    }

    @Test
    fun escondeNoTemaEscuro() {
        assertFalse(
            deveExibirIlustracaoDeBoasVindas(
                temaEscuro = true,
                fontScale = 1.0f,
                screenHeightDp = 800,
            ),
        )
    }

    @Test
    fun escondeComFonteEm15OuMais() {
        assertFalse(
            deveExibirIlustracaoDeBoasVindas(
                temaEscuro = false,
                fontScale = 1.5f,
                screenHeightDp = 800,
            ),
        )
    }

    @Test
    fun escondeComAlturaAbaixoDe640Dp() {
        assertFalse(
            deveExibirIlustracaoDeBoasVindas(
                temaEscuro = false,
                fontScale = 1.0f,
                screenHeightDp = 639,
            ),
        )
    }
}
