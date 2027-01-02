package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** O que vale depois de cada coisa que chega sobre a presença de um turno: o registro só avança. */
class AvancoDaPresencaTest {

    private val cedo = Instant.parse("2026-11-01T21:00:00Z")
    private val tarde = Instant.parse("2026-11-01T21:20:00Z")

    private val nada: ChegadaDoTurno? = null
    private val naFila = ChegadaDoTurno.NaFila(RegistroNaFila(cedo, manual = false))
    private val naFilaDepois = ChegadaDoTurno.NaFila(RegistroNaFila(tarde, manual = false))
    private fun registrada(tipo: TipoVerificacaoCheckin, pedidoEm: Instant) = ChegadaDoTurno.Registrada(
        GeradorComprovanteCheckin.gerar("t1", pedidoEm, tipo), codigoLiberadoEm = null, pedidoEm = pedidoEm,
    )
    private val pendente = registrada(TipoVerificacaoCheckin.MANUAL_PENDENTE, cedo)
    private val pendenteNova = registrada(TipoVerificacaoCheckin.MANUAL_PENDENTE, tarde)
    private val verificada = registrada(TipoVerificacaoCheckin.GEOLOCALIZADO, cedo)
    private val confirmada = registrada(TipoVerificacaoCheckin.MANUAL_CONFIRMADO, tarde)

    private val feita = SaidaDoTurno.Registrada(cedo)
    private val feitaDepois = SaidaDoTurno.Registrada(tarde)
    private val saidaNaFila = SaidaDoTurno.NaFila(RegistroNaFila(cedo, manual = false))

    @Test
    fun `a chegada so avanca - na fila, pendente, verificada`() {
        val casos = listOf(
            // estado atual, o que chega, o que vale
            Triple(nada, naFila, naFila),
            Triple(nada, pendente, pendente),
            Triple(nada, verificada, verificada),
            Triple(naFila, pendente, pendente),
            Triple(naFila, confirmada, confirmada),
            Triple(naFila, naFilaDepois, naFila),
            Triple(pendente, naFila, pendente),
            Triple(pendente, pendenteNova, pendenteNova),
            Triple(pendenteNova, pendente, pendenteNova),
            Triple(pendente, verificada, verificada),
            Triple(pendenteNova, verificada, verificada),
            Triple(verificada, naFila, verificada),
            Triple(verificada, pendente, verificada),
            Triple(verificada, pendenteNova, verificada),
            Triple(verificada, confirmada, verificada),
            Triple(confirmada, verificada, confirmada),
        )
        casos.forEachIndexed { i, (atual, chega, vale) -> assertEquals(vale, avancar(atual, chega), "caso $i: $atual + $chega") }
    }

    @Test
    fun `a saida so avanca - na fila, registrada`() {
        val casos = listOf(
            Triple(null, saidaNaFila, saidaNaFila),
            Triple(null, feita, feita),
            Triple(saidaNaFila, feita, feita),
            Triple(feita, saidaNaFila, feita),
            Triple(feita, feitaDepois, feita),
        )
        casos.forEachIndexed { i, (atual, chega, vale) -> assertEquals(vale, avancar(atual, chega), "caso $i: $atual + $chega") }
    }

    @Test
    fun `a recusa de vez tira so o que estava na fila`() {
        assertNull(semOQueEstavaNaFila(nada))
        assertNull(semOQueEstavaNaFila<ChegadaDoTurno>(naFila))
        assertEquals(pendente, semOQueEstavaNaFila<ChegadaDoTurno>(pendente))
        assertEquals(verificada, semOQueEstavaNaFila<ChegadaDoTurno>(verificada))
        assertNull(semOQueEstavaNaFila<SaidaDoTurno>(saidaNaFila))
        assertEquals(feita, semOQueEstavaNaFila<SaidaDoTurno>(feita))
    }
}
