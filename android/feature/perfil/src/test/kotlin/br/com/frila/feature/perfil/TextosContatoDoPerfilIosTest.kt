package br.com.frila.feature.perfil

import org.junit.Assert.assertEquals
import org.junit.Test

/** Os textos do bloco de contato presos aos literais do iOS (`PerfisDaConta.swift:9`, `:10`, `:23`, `:25`, `:38`), não às constantes. */
class TextosContatoDoPerfilIosTest {

    @Test
    fun `os textos do contato sao os do iOS`() {
        assertEquals(
            listOf("Telefone", "E-mail", "Copiar", "Copiado", "—"),
            listOf(
                TextosContatoDoPerfil.TELEFONE,
                TextosContatoDoPerfil.EMAIL,
                TextosContatoDoPerfil.COPIAR,
                TextosContatoDoPerfil.COPIADO,
                TextosContatoDoPerfil.NAO_INFORMADO,
            ),
        )
    }

    @Test
    fun `o marcador de nao informado e o travessao U+2014`() {
        assertEquals("—", TextosContatoDoPerfil.NAO_INFORMADO)
    }
}
