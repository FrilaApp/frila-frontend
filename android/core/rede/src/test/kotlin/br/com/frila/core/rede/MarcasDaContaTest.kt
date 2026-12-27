package br.com.frila.core.rede

import java.io.File
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class MarcasDaContaTest {
    @TempDir lateinit var pasta: File
    private val arquivo get() = File(pasta, "acoes/marcas.json")
    private val agora = Instant.parse("2026-11-01T21:05:00Z")

    @Test fun `as marcas valem depois de fechar o app, uma por turno`() {
        MarcasDaConta(arquivo).apply { guardarCodigoLiberado("t1", agora); guardarExclusaoSemConfirmacao("conta-a", true) }

        val reaberto = MarcasDaConta(arquivo)
        assertEquals(agora, reaberto.codigoLiberadoEm("t1"))
        assertNull(reaberto.codigoLiberadoEm("t2"))
        assertTrue(reaberto.exclusaoSemConfirmacao("conta-a"))
        assertFalse(reaberto.exclusaoSemConfirmacao("conta-b"), "a dúvida é só da conta que pediu")

        reaberto.guardarCodigoLiberado("t1", null)
        reaberto.guardarExclusaoSemConfirmacao("conta-a", false)
        assertNull(MarcasDaConta(arquivo).codigoLiberadoEm("t1"))
        assertFalse(MarcasDaConta(arquivo).exclusaoSemConfirmacao("conta-a"))
    }

    @Test fun `a duvida da exclusao vence em 24 horas`() {
        var relogio = agora
        val marcas = MarcasDaConta(arquivo) { relogio }
        marcas.guardarExclusaoSemConfirmacao("conta-a", true)

        relogio = agora.plusSeconds(24 * 3600 - 1)
        assertTrue(marcas.exclusaoSemConfirmacao("conta-a"))
        relogio = agora.plusSeconds(24 * 3600)
        assertFalse(marcas.exclusaoSemConfirmacao("conta-a"))
    }

    @Test fun `limpar apaga a memoria e o arquivo, e arquivo ilegivel comeca vazio`() {
        val marcas = MarcasDaConta(arquivo).apply { guardarCodigoLiberado("t1", agora) }
        assertTrue(arquivo.isFile)
        marcas.limpar()
        assertNull(marcas.codigoLiberadoEm("t1"))
        assertFalse(arquivo.exists())

        arquivo.writeText("{ilegivel")
        assertNull(MarcasDaConta(arquivo).codigoLiberadoEm("t1"))
    }
}
