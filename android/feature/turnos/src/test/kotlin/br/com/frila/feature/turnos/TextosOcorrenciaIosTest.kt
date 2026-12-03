package br.com.frila.feature.turnos

import org.junit.Assert.assertEquals
import org.junit.Test

/** Os textos de emergência da ocorrência presos aos literais do iOS (`TextosDoSuporte.swift:18`, `TextosDaSeguranca.swift:28` e `:29`), não às constantes. */
class TextosOcorrenciaIosTest {

    @Test
    fun `o aviso de risco imediato e o texto do iOS`() {
        assertEquals("Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)", TextosOcorrencia.EMERGENCIA)
    }

    @Test
    fun `os botoes de ligar 190 e 180 sao os textos do iOS`() {
        assertEquals("Ligar 190 — Polícia Militar", TextosOcorrencia.LIGAR_190)
        assertEquals("Ligar 180 — Central de Atendimento à Mulher", TextosOcorrencia.LIGAR_180)
    }
}
