package br.com.frila.core.dominio.regra

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BlocoParaCompararTest {

    private val garcom = ValorParaComparar(
        funcaoId = "garcom",
        titulo = "Para comparar: garçom em serviço de bufê no DF",
        noEstabelecimentoCentavos = 17_800,
        foraCentavos = 25_200,
        horasLimite = 7,
        fonteUrl = "https://exemplo.invalid/convencao.pdf",
        validoAte = LocalDate.of(2027, 4, 30),
    )

    /** 19h em Brasília: com 7 horas ou mais o turno já vira a noite. */
    private val inicio = Instant.parse("2027-01-10T22:00:00Z")

    private fun turnoLongo(duracao: Duration) = BlocoParaComparar.texto(garcom, inicio, inicio.plus(duracao))!!.turnoLongo

    @Test
    fun `o texto e o do Juridico, palavra por palavra`() {
        val texto = BlocoParaComparar.texto(garcom, inicio, inicio.plus(Duration.ofHours(5)))!!
        assertEquals("Para comparar: garçom em serviço de bufê no DF", texto.titulo)
        assertEquals(
            "R$ 178 no próprio estabelecimento ou R$ 252 fora dele, por até 7 horas, antes dos descontos.",
            texto.valores.replace('\u00A0', ' '),
        )
        assertEquals(
            "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. Você e o profissional combinam o valor.",
            texto.paragrafo,
        )
        assertNull(texto.turnoLongo)
        assertEquals("https://exemplo.invalid/convencao.pdf", texto.fonteUrl)
        assertEquals("Ver a fonte", BlocoParaComparar.VER_A_FONTE)
    }

    @Test
    fun `a linha do turno longo so aparece depois do limite, por extenso`() {
        assertNull(turnoLongo(Duration.ofHours(7)))
        assertEquals("Seu turno tem 7 horas e 1 minuto. A tabela vale para até 7.", turnoLongo(Duration.ofMinutes(421)))
        assertEquals("Seu turno tem 7 horas e 30 minutos. A tabela vale para até 7.", turnoLongo(Duration.ofMinutes(450)))
        assertEquals("Seu turno tem 9 horas. A tabela vale para até 7.", turnoLongo(Duration.ofHours(9)))
        assertEquals("Seu turno tem 12 horas e 15 minutos. A tabela vale para até 7.", turnoLongo(Duration.ofMinutes(735)))
    }

    @Test
    fun `dinheiro sai sem centavos quando a conta e redonda, e com ponto no milhar`() {
        assertEquals("R$\u00A0178", BlocoParaComparar.reais(17_800))
        assertEquals("R$\u00A0178,50", BlocoParaComparar.reais(17_850))
        assertEquals("R$\u00A0178,05", BlocoParaComparar.reais(17_805))
        assertEquals("R$\u00A01.250", BlocoParaComparar.reais(125_000))
        assertEquals("R$\u00A01.234.567,89", BlocoParaComparar.reais(123_456_789))
    }

    @Test
    fun `vale ate o fim do ultimo dia em Brasilia`() {
        assertTrue(garcom.valeEm(Instant.parse("2027-05-01T02:59:59Z")), "30/04 às 23h59")
        assertFalse(garcom.valeEm(Instant.parse("2027-05-01T03:00:00Z")), "01/05 à 0h")
    }

    @Test
    fun `sem funcao, sem linha ou com a linha incompleta nao ha bloco`() {
        assertEquals(garcom, BlocoParaComparar.da("garcom", listOf(garcom)))
        assertNull(BlocoParaComparar.da(null, listOf(garcom)))
        assertNull(BlocoParaComparar.da("hostess", listOf(garcom)))
        assertNull(BlocoParaComparar.da("garcom", emptyList()))
        listOf(
            garcom.copy(titulo = " "),
            garcom.copy(noEstabelecimentoCentavos = 0),
            garcom.copy(foraCentavos = -1),
            garcom.copy(horasLimite = 0),
            garcom.copy(fonteUrl = "http://exemplo.invalid/convencao.pdf"),
        ).forEach { assertNull(BlocoParaComparar.da("garcom", listOf(it)), "$it") }
    }

    @Test
    fun `horario que nao forma um turno nao tem bloco`() {
        assertNull(BlocoParaComparar.texto(garcom, inicio, inicio))
        assertNull(BlocoParaComparar.texto(garcom, inicio, inicio.minusSeconds(60)))
    }
}
