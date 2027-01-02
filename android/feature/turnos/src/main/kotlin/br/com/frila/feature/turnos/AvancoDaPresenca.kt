package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import java.time.Instant

/** Até onde o servidor já disse que a chegada ou a saída foi. A ordem é a do avanço; a saída registrada é [CONFIRMADA]. */
internal enum class Etapa { PENDENTE, CONFIRMADA }

internal interface Passo {
    val etapa: Etapa
}

internal sealed interface ChegadaDoTurno : Passo {
    /** O servidor tem a chegada. [pedidoEm] é a hora do toque que a pediu: entre duas pendentes, vale a do toque mais novo. */
    data class Registrada(val comprovante: ComprovanteCheckin, val codigoLiberadoEm: Instant?, val pedidoEm: Instant) : ChegadaDoTurno {
        override val etapa get() = when (comprovante.tipoVerificacao) {
            TipoVerificacaoCheckin.GEOLOCALIZADO, TipoVerificacaoCheckin.MANUAL_CONFIRMADO -> Etapa.CONFIRMADA
            TipoVerificacaoCheckin.MANUAL_PENDENTE, TipoVerificacaoCheckin.NAO_VERIFICADO -> Etapa.PENDENTE
        }
    }
}

internal sealed interface SaidaDoTurno : Passo {
    data class Registrada(val em: Instant) : SaidaDoTurno {
        override val etapa get() = Etapa.CONFIRMADA
    }
}

/**
 * O que vale depois de [chega] sobre o que já se sabia ([atual]): o único lugar que decide o que é mais novo, venha do toque,
 * do código, da fila ou de uma leitura. Só se avança.
 */
internal fun <T : Passo> avancar(atual: T?, chega: T): T = when {
    atual == null || chega.etapa > atual.etapa -> chega
    chega is ChegadaDoTurno.Registrada && atual is ChegadaDoTurno.Registrada && chega.etapa == Etapa.PENDENTE &&
        atual.etapa == Etapa.PENDENTE && chega.valeSobre(atual) -> chega
    else -> atual
}

/** De um toque mais novo. Do mesmo toque, só se trouxer o código liberado: uma leitura dos turnos não fala dele. */
private fun ChegadaDoTurno.Registrada.valeSobre(atual: ChegadaDoTurno.Registrada): Boolean =
    pedidoEm.isAfter(atual.pedidoEm) || (pedidoEm == atual.pedidoEm && codigoLiberadoEm != null)
