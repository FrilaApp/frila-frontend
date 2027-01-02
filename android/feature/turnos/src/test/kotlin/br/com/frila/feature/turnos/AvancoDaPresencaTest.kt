package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** O que vale depois de cada coisa que chega sobre a presença de um turno: o registro só avança. */
class AvancoDaPresencaTest {

    private val cedo = Instant.parse("2026-11-01T21:00:00Z")
    private val tarde = Instant.parse("2026-11-01T21:20:00Z")

    private val nada: ChegadaDoTurno? = null
    private fun registrada(tipo: TipoVerificacaoCheckin, pedidoEm: Instant) = ChegadaDoTurno.Registrada(
        GeradorComprovanteCheckin.gerar("t1", pedidoEm, tipo), codigoLiberadoEm = null, pedidoEm = pedidoEm,
    )
    private val pendente = registrada(TipoVerificacaoCheckin.MANUAL_PENDENTE, cedo)
    private val pendenteComCodigo = pendente.copy(codigoLiberadoEm = cedo)
    private val pendenteNova = registrada(TipoVerificacaoCheckin.MANUAL_PENDENTE, tarde)
    private val verificada = registrada(TipoVerificacaoCheckin.GEOLOCALIZADO, cedo)
    private val confirmada = registrada(TipoVerificacaoCheckin.MANUAL_CONFIRMADO, tarde)

    private val feita = SaidaDoTurno.Registrada(cedo)
    private val feitaDepois = SaidaDoTurno.Registrada(tarde)

    @Test
    fun `a chegada so avanca - pendente, verificada`() {
        val casos = listOf(
            // estado atual, o que chega, o que vale
            Triple(nada, pendente, pendente),
            Triple(nada, verificada, verificada),
            Triple(pendente, pendenteNova, pendenteNova),
            Triple(pendenteNova, pendente, pendenteNova),
            // A mesma chegada relida, sem dizer nada do código, não apaga o código já liberado.
            Triple(pendenteComCodigo, pendente, pendenteComCodigo),
            Triple(pendente, pendenteComCodigo, pendenteComCodigo),
            Triple(pendente, verificada, verificada),
            Triple(pendenteNova, verificada, verificada),
            Triple(verificada, pendente, verificada),
            Triple(verificada, pendenteNova, verificada),
            Triple(verificada, confirmada, verificada),
            Triple(confirmada, verificada, confirmada),
        )
        casos.forEachIndexed { i, (atual, chega, vale) -> assertEquals(vale, avancar(atual, chega), "caso $i: $atual + $chega") }
    }

    @Test
    fun `a saida registrada nao muda`() {
        val casos = listOf(Triple(null, feita, feita), Triple(feita, feitaDepois, feita))
        casos.forEachIndexed { i, (atual, chega, vale) -> assertEquals(vale, avancar(atual, chega), "caso $i: $atual + $chega") }
    }
}
