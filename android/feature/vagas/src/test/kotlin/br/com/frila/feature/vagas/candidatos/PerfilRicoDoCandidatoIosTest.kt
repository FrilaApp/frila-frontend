package br.com.frila.feature.vagas.candidatos

import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.ServicoNoPerfilDto
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Os textos do perfil rico do cartão presos aos literais do iOS, não às constantes do Android: faixas de experiência
 * (`TextosApresentacaoERegioes.swift:50-54`), idiomas (`:62-66`), unidades de preço (`TextosDosServicos.swift:29-34`) e os
 * ramos de `resumoDoServico` (`TextosDosServicos.swift:12-25`).
 */
class PerfilRicoDoCandidatoIosTest {

    private val nbsp = " "

    private fun servico(unidade: String, valor: Long? = null, horas: Int? = null) =
        ServicoNoPerfilDto(funcao = FuncaoDto("f1", "Garçom", "Salão"), unidade = unidade, valorCentavos = valor, horasIncluidas = horas)

    @Test
    fun `as cinco faixas de experiencia sao as do iOS`() {
        val esperado = listOf(
            "menos_de_1_ano" to "Menos de 1 ano",
            "de_1_a_3_anos" to "1 a 3 anos",
            "de_3_a_5_anos" to "3 a 5 anos",
            "de_5_a_10_anos" to "5 a 10 anos",
            "mais_de_10_anos" to "Mais de 10 anos",
        )
        assertEquals(esperado.map { it.second }, esperado.map { TextosPerfilRicoDoCandidato.experiencia(it.first) })
    }

    @Test
    fun `os cinco idiomas sao os do iOS`() {
        val esperado = listOf(
            "portugues" to "Português",
            "ingles" to "Inglês",
            "espanhol" to "Espanhol",
            "libras" to "Libras",
            "outro" to "Outro",
        )
        assertEquals(esperado.map { it.second }, esperado.map { TextosPerfilRicoDoCandidato.idioma(it.first) })
    }

    @Test
    fun `as seis unidades de preco sao as do iOS`() {
        val esperado = listOf(
            "hora" to "Hora",
            "diaria" to "Diária",
            "evento" to "Evento",
            "pacote" to "Pacote",
            "por_pessoa" to "Por pessoa",
            "a_combinar" to "A combinar",
        )
        assertEquals(esperado.map { it.second }, esperado.map { TextosPerfilRicoDoCandidato.unidade(it.first) })
    }

    @Test
    fun `sem valor o resumo e so a unidade, como o iOS`() {
        assertEquals("Hora", TextosPerfilRicoDoCandidato.resumoDoServico(servico("hora")))
        assertEquals("Por pessoa", TextosPerfilRicoDoCandidato.resumoDoServico(servico("por_pessoa")))
        assertEquals("Diária", TextosPerfilRicoDoCandidato.resumoDoServico(servico("diaria", valor = null, horas = 8)))
    }

    @Test
    fun `diaria sem horas incluidas mostra o valor e a unidade, e nao por diaria de N h`() {
        assertEquals("R\$${nbsp}150,00 • Diária", TextosPerfilRicoDoCandidato.resumoDoServico(servico("diaria", 15_000)))
    }

    @Test
    fun `diaria com valor e horas diz o valor por diaria de N h`() {
        assertEquals("R\$${nbsp}150,00 por diária de 8 h", TextosPerfilRicoDoCandidato.resumoDoServico(servico("diaria", 15_000, 8)))
    }

    @Test
    fun `a combinar ignora o valor, e os demais mostram valor e unidade`() {
        assertEquals("A combinar", TextosPerfilRicoDoCandidato.resumoDoServico(servico("a_combinar", valor = 1_000, horas = 8)))
        assertEquals("R\$${nbsp}40,00 • Hora", TextosPerfilRicoDoCandidato.resumoDoServico(servico("hora", 4_000)))
        assertEquals("R\$${nbsp}60,00 • Por pessoa", TextosPerfilRicoDoCandidato.resumoDoServico(servico("por_pessoa", 6_000)))
    }
}
