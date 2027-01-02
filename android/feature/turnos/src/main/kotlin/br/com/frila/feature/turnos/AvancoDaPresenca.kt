package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import java.time.Instant

/** Até onde a chegada ou a saída de um turno já foi. A ordem é a do avanço; a saída registrada é [CONFIRMADA]. */
internal enum class Etapa { NA_FILA, PENDENTE, CONFIRMADA }

internal interface Passo {
    val etapa: Etapa
}

internal sealed interface ChegadaDoTurno : Passo {
    /** Guardada no aparelho, à espera da rede. */
    data class NaFila(val registro: RegistroNaFila) : ChegadaDoTurno {
        override val etapa get() = Etapa.NA_FILA
    }

    /** O servidor aceitou. [pedidoEm] é a hora do toque que a pediu: entre duas pendentes, vale a do toque mais novo. */
    data class Registrada(val comprovante: ComprovanteCheckin, val codigoLiberadoEm: Instant?, val pedidoEm: Instant) : ChegadaDoTurno {
        override val etapa get() = when (comprovante.tipoVerificacao) {
            TipoVerificacaoCheckin.GEOLOCALIZADO, TipoVerificacaoCheckin.MANUAL_CONFIRMADO -> Etapa.CONFIRMADA
            TipoVerificacaoCheckin.MANUAL_PENDENTE, TipoVerificacaoCheckin.NAO_VERIFICADO -> Etapa.PENDENTE
        }
    }
}

internal sealed interface SaidaDoTurno : Passo {
    data class NaFila(val registro: RegistroNaFila) : SaidaDoTurno {
        override val etapa get() = Etapa.NA_FILA
    }

    data class Registrada(val em: Instant) : SaidaDoTurno {
        override val etapa get() = Etapa.CONFIRMADA
    }
}

/** O que vale depois de [chega]. Ainda vale o último que chegar. */
internal fun <T : Passo> avancar(atual: T?, chega: T): T = chega

/** A fila recusou de vez. Ainda não tira nada. */
internal fun <T : Passo> semOQueEstavaNaFila(atual: T?): T? = atual
