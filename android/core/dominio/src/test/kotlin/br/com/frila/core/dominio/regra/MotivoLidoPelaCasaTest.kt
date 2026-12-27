package br.com.frila.core.dominio.regra

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MotivoLidoPelaCasaTest {

    @Test
    fun `o motivo antigo de saude vira Imprevisto pessoal, sem o detalhe`() {
        for (antigo in listOf(
            "Problema de saúde", "Problema de saúde: Febre desde ontem", "  problema de saude : gripe", "PROBLEMA DE SAÚDE",
            "Problema de sau\u0301de: exame", "\nProblema de saúde.",
            "Problema de  saúde: consulta", "Problema\nde\nsaúde: febre", "Problema\u00A0de\u00A0saúde: exame",
            "\u00A0Problema \t de\r\n saúde: detalhe",
            "Pro\u200Bblema\u200C de\u200D sa\u2060úde\uFEFF: detalhe",
        )) assertEquals("Imprevisto pessoal", motivoSemDadoDeSaude(antigo), antigo)
    }

    @Test
    fun `os outros motivos passam iguais`() {
        for (motivo in listOf("Imprevisto pessoal: Mudança", "Não consigo chegar ao local", " Outro ", "", "Problema de transporte",
            "Imprevisto: problema de saúde do carro")) assertEquals(motivo, motivoSemDadoDeSaude(motivo))
        assertNull(motivoSemDadoDeSaude(null))
    }

    @Test
    fun `marca de exclusao de conta devolve nulo`() {
        assertNull(motivoSemDadoDeSaude("[removido por exclusão de conta]"))
    }

    @Test
    fun `marca da moderacao devolve nulo`() {
        assertNull(motivoSemDadoDeSaude("[removido pela moderação]"))
    }

    @Test
    fun `marca de expurgo LGPD devolve nulo`() {
        assertNull(motivoSemDadoDeSaude("Expurgado (LGPD)"))
    }
}
