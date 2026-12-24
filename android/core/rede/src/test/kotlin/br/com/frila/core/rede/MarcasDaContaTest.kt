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
        MarcasDaConta(arquivo).apply { guardarCodigoLiberado("t1", agora); exclusaoSemConfirmacao = true }

        val reaberto = MarcasDaConta(arquivo)
        assertEquals(agora, reaberto.codigoLiberadoEm("t1"))
        assertNull(reaberto.codigoLiberadoEm("t2"))
        assertTrue(reaberto.exclusaoSemConfirmacao)

        reaberto.guardarCodigoLiberado("t1", null)
        reaberto.exclusaoSemConfirmacao = false
        assertNull(MarcasDaConta(arquivo).codigoLiberadoEm("t1"))
        assertFalse(MarcasDaConta(arquivo).exclusaoSemConfirmacao)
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
