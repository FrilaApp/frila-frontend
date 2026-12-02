package br.com.frila.core.localizacao

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** `casarRegiaoAdministrativa`: regras de texto livre que a classe principal não cobre (a ordem das regras importa). */
class GeocodificadorDfOfflineCasarRegiaoTest {

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "QC 05 Conjunto 2 - Riacho Fundo II|Riacho Fundo II",
            "QC 05 Conjunto 2 - Riacho Fundo 2|Riacho Fundo II",
            "QN 10 - Riacho Fundo|Riacho Fundo",
            "Quadra 5 - Sobradinho II|Sobradinho II",
            "Quadra 5 - Sobradinho 2|Sobradinho II",
            "Quadra 5 - Sobradinho|Sobradinho",
            "Rua 3 - Sol Nascente|Sol Nascente/Pôr do Sol",
            "Rua 3 - Pôr do Sol|Sol Nascente/Pôr do Sol",
            "SQSW 300 - Sudoeste|Sudoeste/Octogonal",
            "SQSW 300 - Octogonal|Sudoeste/Octogonal",
            "Cidade Estrutural, Brasília|SCIA / Estrutural",
            "SCIA Quadra 2|SCIA / Estrutural",
            "QN 5 - Estrutural|SCIA / Estrutural",
            "SIA Trecho 3|SIA",
            "Setor de Indústria e Abastecimento|SIA",
            "Vila Planalto, Brasília|Plano Piloto",
            "Rua 5 - Itapoã|Itapoã",
            "Quadra 9 - Jardim Botânico|Jardim Botânico",
            "Av. Central - Brazlândia|Brazlândia",
            "Rua 1 - Candangolândia|Candangolândia",
            "Quadra 4 - Núcleo Bandeirante|Núcleo Bandeirante",
            "Quadra 7 - Santa Maria|Santa Maria",
            "Rua 8 - São Sebastião|São Sebastião",
            "Quadra 3 - Recanto das Emas|Recanto das Emas",
            "Lago Sul - SHIS QL 10|Lago Sul",
            "Lago Norte - SHIN QI 5|Lago Norte",
            "QNN 20 - ceilândia|Ceilândia",
            "ÁGUAS CLARAS NORTE|Águas Claras",
        ],
    )
    fun `casa a RA pelas regras de texto livre`(texto: String, esperada: String) {
        assertEquals(esperada, GeocodificadorDfOffline.casarRegiaoAdministrativa(texto))
    }

    @Test
    fun `sigla SIA nao casa dentro de outra palavra`() {
        assertNull(GeocodificadorDfOffline.casarRegiaoAdministrativa("Rua da Ásia, 10"))
    }

    @Test
    fun `texto vazio nao casa nenhuma RA`() {
        assertNull(GeocodificadorDfOffline.casarRegiaoAdministrativa(""))
    }
}
