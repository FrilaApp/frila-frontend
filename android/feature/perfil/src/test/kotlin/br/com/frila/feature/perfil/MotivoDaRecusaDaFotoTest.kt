package br.com.frila.feature.perfil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/** Cartão do item 318: cada motivo da recusa da foto vira o seu texto, e o que não se reconhece cai no conselho geral. Assertado pelo literal. */
class MotivoDaRecusaDaFotoTest {

    private val conselhoGeral = "Tente outra foto, com seu rosto visível e sem texto nem dados pessoais."

    @Test
    fun `cada motivo conhecido tem o seu texto`() {
        val esperado = mapOf(
            "foto_inadequada" to "Use uma foto sua, com o rosto visível.",
            "texto_ou_dado_pessoal" to "Use uma foto sem texto, telefone, Pix, QR code ou documento.",
            "nao_e_pessoa_ou_servico" to "A foto precisa mostrar você. Logos, desenhos e paisagens não servem como foto de perfil.",
            "nao_analisada" to "Não conseguimos analisar agora. Tente de novo.",
        )
        esperado.forEach { (motivo, texto) -> assertEquals(texto, TextosDaFotoDePerfil.motivoDaRecusa(motivo), "motivo $motivo") }
    }

    @Test
    fun `os quatro textos conhecidos sao diferentes entre si e do conselho geral`() {
        val textos = listOf("foto_inadequada", "texto_ou_dado_pessoal", "nao_e_pessoa_ou_servico", "nao_analisada")
            .map { TextosDaFotoDePerfil.motivoDaRecusa(it) }
        assertEquals(4, textos.toSet().size)
        textos.forEach { assertNotEquals(conselhoGeral, it) }
    }

    @Test
    fun `sem motivo, vazio ou desconhecido cai no conselho geral`() {
        assertEquals(conselhoGeral, TextosDaFotoDePerfil.motivoDaRecusa(null))
        assertEquals(conselhoGeral, TextosDaFotoDePerfil.motivoDaRecusa(""))
        assertEquals(conselhoGeral, TextosDaFotoDePerfil.motivoDaRecusa("motivo_novo"))
        assertEquals(conselhoGeral, TextosDaFotoDePerfil.motivoDaRecusa("Foto_Inadequada"))
    }
}
