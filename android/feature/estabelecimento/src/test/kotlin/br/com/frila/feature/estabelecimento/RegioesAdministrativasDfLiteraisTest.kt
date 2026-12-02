package br.com.frila.feature.estabelecimento

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Cartão do item 327: as 35 Regiões Administrativas com a grafia exata, na ordem. A lista é a do iOS
 * (`CadastroEstabelecimento.swift`, `regioesAdministrativas`), conferida linha a linha ao escrever este teste.
 */
class RegioesAdministrativasDfLiteraisTest {

    @Test
    fun `as 35 regioes administrativas tem a grafia e a ordem do iOS`() {
        val esperado = listOf(
            "Água Quente", "Águas Claras", "Arapoanga", "Arniqueira", "Brazlândia", "Candangolândia",
            "Ceilândia", "Cruzeiro", "Fercal", "Gama", "Guará", "Itapoã", "Jardim Botânico", "Lago Norte",
            "Lago Sul", "Núcleo Bandeirante", "Paranoá", "Park Way", "Planaltina", "Plano Piloto",
            "Recanto das Emas", "Riacho Fundo", "Riacho Fundo II", "Samambaia", "Santa Maria", "São Sebastião",
            "SCIA / Estrutural", "SIA", "Sobradinho", "Sobradinho II", "Sol Nascente/Pôr do Sol",
            "Sudoeste/Octogonal", "Taguatinga", "Varjão", "Vicente Pires",
        )
        assertEquals(35, esperado.size)
        assertEquals(esperado, REGIOES_ADMINISTRATIVAS_DF)
    }

    @Test
    fun `nenhuma regiao se repete`() {
        assertEquals(REGIOES_ADMINISTRATIVAS_DF.size, REGIOES_ADMINISTRATIVAS_DF.toSet().size)
    }
}
