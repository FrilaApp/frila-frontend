package br.com.frila.core.notificacoes

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Cartão do item 321: ids, nomes, descrições, importância e vibração dos canais fixados pelo literal. O teste existente compara a constante
 * com ela mesma. Importância: IMPORTANCE_HIGH = 4, IMPORTANCE_DEFAULT = 3 (valores públicos do Android, que o canal já criado não deixa mudar).
 */
class EspecificacoesDosCanaisLiteraisTest {

    private fun canal(id: String) = GerenciadorDeCanais.especificacoes().single { it.id == id }

    @Test
    fun `os ids dos canais sao os literais do contrato com o app`() {
        assertEquals(listOf("canal_urgencia", "canal_turnos", "canal_sistema"), GerenciadorDeCanais.especificacoes().map { it.id })
    }

    @Test
    fun `canal de urgencia`() {
        val c = canal("canal_urgencia")
        assertEquals("Vagas urgentes", c.nome)
        assertEquals("Novas vagas urgentes e convites — som e vibração.", c.descricao)
        assertEquals(4, c.importancia)
    }

    @Test
    fun `canal de turnos`() {
        val c = canal("canal_turnos")
        assertEquals("Turnos", c.nome)
        assertEquals("Lembretes de turno, check-in/check-out e atrasos.", c.descricao)
        assertEquals(3, c.importancia)
        assertNull(c.padraoVibracao)
    }

    @Test
    fun `canal geral`() {
        val c = canal("canal_sistema")
        assertEquals("Geral", c.nome)
        assertEquals("Informações administrativas e suporte.", c.descricao)
        assertEquals(3, c.importancia)
        assertNull(c.padraoVibracao)
    }

    @Test
    fun `a vibracao da urgencia e o padrao literal`() {
        assertArrayEquals(longArrayOf(0, 500, 250, 500), canal("canal_urgencia").padraoVibracao)
        assertArrayEquals(longArrayOf(0, 500, 250, 500), GerenciadorDeCanais.PADRAO_VIBRACAO_URGENCIA)
    }
}
