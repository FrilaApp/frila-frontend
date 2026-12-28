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

    @Test
    fun `os textos de copiar dados sao os mesmos do iOS`() {
        assertEquals("Copiar dados do e-mail", TextosOcorrencia.COPIAR_DADOS)
        assertEquals("Dados copiados para a área de transferência.", TextosOcorrencia.DADOS_COPIADOS)
    }

    @Test
    fun `textoParaCopiarDoEmailDeSuporte inclui endereco assunto e identificacao do turno`() {
        val pedido = PedidoDeEmailDeSuporte(
            protocoloCurto = "6F1C2A4E",
            motivo = br.com.frila.core.dominio.modelo.MotivoOcorrencia.OUTRO,
            relato = "Preciso de ajuda.",
        )
        val esperado = listOf(
            "Para: suporte@exemplo.test",
            "Assunto: Ocorrência no turno · protocolo #6F1C2A4E",
            "",
            "Identificação do turno:",
            "- ID: turno-123",
            "- Protocolo: #6F1C2A4E",
            "",
            "Motivo do chamado:",
            br.com.frila.core.dominio.modelo.MotivoOcorrencia.OUTRO.descricao,
            "",
            "Relato:",
            "Preciso de ajuda.",
        ).joinToString("\n")
        assertEquals(esperado, textoParaCopiarDoEmailDeSuporte("suporte@exemplo.test", "turno-123", pedido))
    }
}
