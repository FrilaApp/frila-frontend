package br.com.frila.core.dominio.regra

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DadoRemovidoTest {
    private val marca = "[removido por exclusão de conta]"

    @Test
    fun `turno sem endereco`() {
        assertTrue(enderecoNaoAparece(marca))
        for (texto in listOf(null, "", "   ", "SQN 108", "Expurgado (LGPD)", "[removido pela moderação]")) {
            assertFalse(enderecoNaoAparece(texto), "$texto")
        }
    }

    @Test
    fun `a marca vira frase, no endereco e no nome`() {
        assertEquals("Endereço removido, por exclusão de conta", enderecoNaTela(marca))
        assertEquals("Endereço removido, por exclusão de conta · Gama", enderecoComRegiao(marca, "Gama"))
        assertEquals("Nome removido, por exclusão de conta", nomeNaTela(marca))
        assertEquals("Nome removido pela moderação", nomeNaTela("[removido pela moderação]"))
        assertNull(semMarca(marca))
    }

    @Test
    fun `o fim do prazo de guarda tem frase propria, e o mapa nao e oferecido`() {
        val prazo = "Expurgado (LGPD)"
        assertEquals("Endereço removido pelo fim do prazo de guarda", enderecoNaTela(prazo))
        assertEquals("Endereço removido pelo fim do prazo de guarda · Gama", enderecoComRegiao(prazo, "Gama"))
        assertEquals("Nome removido pelo fim do prazo de guarda", nomeNaTela(prazo))
        assertTrue(foiRemovido(prazo))
        assertNull(semMarca(prazo))
    }

    @Test
    fun `so a marca inteira conta, e o resto passa como veio`() {
        for (texto in listOf("SQN 108", "Bar [removido por exclusão de conta]", "[Removido por exclusão de conta]", "removido por exclusão de conta", "Expurgado", "Bar Expurgado (LGPD)", "")) {
            assertEquals(texto, enderecoNaTela(texto))
            assertEquals(texto, nomeNaTela(texto))
            assertEquals(texto, semMarca(texto))
        }
        assertEquals("SQN 108, Asa Norte", enderecoComRegiao("SQN 108", "Asa Norte"))
        assertNull(semMarca(null))
    }

    @Test
    fun `endereco ainda nao liberado mostra a frase do servidor, e a regiao depois do ponto`() {
        assertEquals("Endereço após a confirmação · Asa Norte", enderecoComRegiao("Endereço após a confirmação", "Asa Norte", liberado = false))
        assertEquals("Endereço removido, por exclusão de conta · Gama", enderecoComRegiao(marca, "Gama", liberado = false))
    }
}
