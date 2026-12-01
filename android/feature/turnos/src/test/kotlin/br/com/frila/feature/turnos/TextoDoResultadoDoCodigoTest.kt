package br.com.frila.feature.turnos

import br.com.frila.core.rede.ResultadoRegistroDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TextoDoResultadoDoCodigoTest {

    @Test
    fun `aguardando e enviando nao mostram texto`() {
        assertNull(textoDoResultado(ResultadoDaValidacao.Aguardando))
        assertNull(textoDoResultado(ResultadoDaValidacao.Enviando))
    }

    @Test
    fun `fora do raio e sem localizacao tem textos proprios`() {
        assertEquals(
            "Você está longe do local. Chegue mais perto e tente de novo.",
            textoDoResultado(ResultadoDaValidacao.ForaDoRaio),
        )
        assertEquals(
            "Não conseguimos ler sua localização. Peça à casa para confirmar sua presença.",
            textoDoResultado(ResultadoDaValidacao.SemLocalizacao),
        )
    }

    @Test
    fun `chegue mais perto traz a distancia em metros`() {
        assertEquals(
            "Você está a 120 m do local. Chegue mais perto (até 50 m) e tente de novo.",
            textoDoResultado(ResultadoDaValidacao.ChegueMaisPerto(120)),
        )
        assertEquals(
            "Você está a 51 m do local. Chegue mais perto (até 50 m) e tente de novo.",
            textoDoResultado(ResultadoDaValidacao.ChegueMaisPerto(51)),
        )
    }

    @Test
    fun `bloqueio temporario e encerrado tem textos diferentes`() {
        assertEquals(
            "Muitas tentativas. Espere alguns minutos e tente de novo.",
            textoDoResultado(ResultadoDaValidacao.Bloqueado(BloqueioDoCodigo.TEMPORARIO)),
        )
        assertEquals(
            "O código não vale mais neste turno. Peça à casa para confirmar sua presença.",
            textoDoResultado(ResultadoDaValidacao.Bloqueado(BloqueioDoCodigo.ENCERRADO)),
        )
    }

    @Test
    fun `os demais resultados mapeiam o texto proprio`() {
        val registro = ResultadoRegistroDto(turnoId = "t1", tipo = "checkin", verificacao = "codigo", registradoEm = "2026-12-01T10:00:00Z")
        assertEquals("O código tem 6 números.", textoDoResultado(ResultadoDaValidacao.FormatoInvalido))
        assertEquals("Presença confirmada pelo código.", textoDoResultado(ResultadoDaValidacao.Verificado(registro)))
        assertEquals("A presença já estava confirmada.", textoDoResultado(ResultadoDaValidacao.JaVerificado))
        assertEquals("Código incorreto. Confira os 6 números e tente de novo.", textoDoResultado(ResultadoDaValidacao.Invalido))
        assertEquals(
            "Confirmar por código não está disponível agora. Peça à casa para confirmar sua presença.",
            textoDoResultado(ResultadoDaValidacao.RecursoDesligado),
        )
        assertEquals(
            "Não recebemos a resposta. Veja se a presença já foi confirmada e, se não, digite o código de novo.",
            textoDoResultado(ResultadoDaValidacao.RespostaPerdida),
        )
        assertEquals("Não foi possível confirmar o código. Tente de novo.", textoDoResultado(ResultadoDaValidacao.Falhou))
    }
}
