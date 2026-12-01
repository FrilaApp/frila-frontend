package br.com.frila.core.dominio.modelo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Cada motivo manda ao backend a chave de `CategoriaSuporte` (openapi.yaml:7999:
 * `endereco, atraso, conduta, seguranca, outro`). Trocar uma chave muda o que o suporte recebe.
 */
class MotivoOcorrenciaCategoriaTest {

    @Test
    fun `cada motivo manda a categoria certa do contrato`() {
        assertEquals("seguranca", MotivoOcorrencia.RISCO_SEGURANCA.categoria)
        assertEquals("atraso", MotivoOcorrencia.ATRASO_OU_IMPREVISTO.categoria)
        assertEquals("endereco", MotivoOcorrencia.PROBLEMA_NO_LOCAL.categoria)
        assertEquals("conduta", MotivoOcorrencia.DIFICULDADE_DE_PRESENCA.categoria)
        assertEquals("outro", MotivoOcorrencia.OUTRO.categoria)
    }

    @Test
    fun `as categorias enviadas cobrem o enum do contrato sem repetir nem inventar`() {
        val contrato = setOf("endereco", "atraso", "conduta", "seguranca", "outro")
        val enviadas = MotivoOcorrencia.entries.map { it.categoria }
        assertEquals(contrato, enviadas.toSet())
        assertEquals(contrato.size, enviadas.size)
    }
}
