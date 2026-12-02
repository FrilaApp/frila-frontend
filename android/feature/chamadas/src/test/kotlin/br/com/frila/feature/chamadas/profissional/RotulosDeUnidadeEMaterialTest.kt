package br.com.frila.feature.chamadas.profissional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 314: os rótulos de unidade de preço e de material na edição de serviços, assertados pelo literal (o teste de tela era circular). */
class RotulosDeUnidadeEMaterialTest {

    @Test
    fun `cada unidade do contrato tem o seu rotulo`() {
        val esperado = mapOf(
            "hora" to "Hora",
            "diaria" to "Diária",
            "evento" to "Evento",
            "pacote" to "Pacote",
            "por_pessoa" to "Por pessoa",
        )
        esperado.forEach { (id, rotulo) -> assertEquals(rotulo, TextosChamadaProfissional.unidade(id), "unidade $id") }
    }

    @Test
    fun `unidade desconhecida ou vazia cai em A combinar`() {
        assertEquals("A combinar", TextosChamadaProfissional.unidade("a_combinar"))
        assertEquals("A combinar", TextosChamadaProfissional.unidade(""))
        assertEquals("A combinar", TextosChamadaProfissional.unidade("Hora"))
    }

    @Test
    fun `cada material do contrato tem o seu rotulo`() {
        assertEquals("Sim", TextosChamadaProfissional.material("sim"))
        assertEquals("Não", TextosChamadaProfissional.material("nao"))
    }

    @Test
    fun `material desconhecido ou vazio cai em Depende`() {
        assertEquals("Depende", TextosChamadaProfissional.material("depende"))
        assertEquals("Depende", TextosChamadaProfissional.material(""))
        assertEquals("Depende", TextosChamadaProfissional.material("Sim"))
    }
}
