package br.com.frila.feature.turnos

import br.com.frila.core.rede.ResultadoRegistroDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TextoDoResultadoDoCodigoTest {

    @Test
    fun `aguardando nao mostra texto e enviando diz Conferindo o codigo, como o iOS`() {
        // Fonte: iOS EntradaDoCodigo.swift:159 (Textos.enviando, TextosDoCheckinPorCodigo.swift:21).
        assertNull(textoDoResultado(ResultadoDaValidacao.Aguardando))
        assertEquals("Conferindo o código…", textoDoResultado(ResultadoDaValidacao.Enviando))
    }

    @Test
    fun `fora do raio e sem localizacao tem textos proprios`() {
        assertEquals(
            "Você ainda está longe do local. Aproxime-se e tente de novo.",
            textoDoResultado(ResultadoDaValidacao.ForaDoRaio),
        )
        assertEquals(
            "Não conseguimos sua localização. Peça ao responsável da casa que confirme sua chegada.",
            textoDoResultado(ResultadoDaValidacao.SemLocalizacao),
        )
    }

    @Test
    fun `chegue mais perto traz a distancia em metros`() {
        assertEquals(
            "Você está a 120 m do local. Chegue mais perto e tente de novo: o código não foi enviado.",
            textoDoResultado(ResultadoDaValidacao.ChegueMaisPerto(120)),
        )
        assertEquals(
            "Você está a 51 m do local. Chegue mais perto e tente de novo: o código não foi enviado.",
            textoDoResultado(ResultadoDaValidacao.ChegueMaisPerto(51)),
        )
    }

    @Test
    fun `bloqueio temporario e encerrado tem textos diferentes`() {
        assertEquals(
            "Você errou várias vezes. Espere alguns minutos ou peça à casa para confirmar a sua chegada.",
            textoDoResultado(ResultadoDaValidacao.Bloqueado(BloqueioDoCodigo.TEMPORARIO)),
        )
        assertEquals(
            "O código não vale mais neste turno. Peça à casa para confirmar a sua chegada.",
            textoDoResultado(ResultadoDaValidacao.Bloqueado(BloqueioDoCodigo.ENCERRADO)),
        )
    }

    @Test
    fun `os demais resultados mapeiam o texto proprio`() {
        val registro = ResultadoRegistroDto(turnoId = "t1", tipo = "checkin", verificacao = "codigo", registradoEm = "2026-12-01T10:00:00Z")
        assertEquals("O código tem 6 números.", textoDoResultado(ResultadoDaValidacao.FormatoInvalido))
        assertEquals("Presença confirmada pelo código.", textoDoResultado(ResultadoDaValidacao.Verificado(registro)))
        assertEquals("A presença já estava confirmada.", textoDoResultado(ResultadoDaValidacao.JaVerificado))
        assertEquals("Esse código não vale. Confira com a casa e digite de novo.", textoDoResultado(ResultadoDaValidacao.Invalido))
        assertEquals(
            "A leitura do código não está disponível agora. Peça à casa para confirmar a sua chegada.",
            textoDoResultado(ResultadoDaValidacao.RecursoDesligado),
        )
        assertEquals(
            "Não deu para saber se o código foi aceito. Veja se a sua presença já aparece como verificada; se não, digite de novo.",
            textoDoResultado(ResultadoDaValidacao.RespostaPerdida),
        )
        assertEquals("Não foi possível confirmar o código. Tente de novo.", textoDoResultado(ResultadoDaValidacao.Falhou))
    }
}
