package br.com.frila.core.dominio.modelo

import java.time.Duration
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Resultado canônico do cancelamento de uma posição confirmada. */
@Serializable
data class ResultadoCancelamento(
    @SerialName("posicao_id") val posicaoId: String,
    val falta: Boolean,
    val reaberta: Boolean,
    @SerialName("nova_posicao_id") val novaPosicaoId: String? = null,
)

/**
 * Os motivos que o profissional escolhe ao desistir do turno, com os textos do iOS. Problema de saúde não é opção (pedido do Jurídico): quem
 * passa por isso escolhe [IMPREVISTO_PESSOAL], porque a casa lê o motivo. O servidor recebe texto, não código.
 */
enum class MotivoCancelamento(val descricao: String, val exigeDetalhes: Boolean = false) {
    IMPREVISTO_PESSOAL("Imprevisto pessoal"),
    TRANSPORTE("Não consigo chegar ao local"),
    OUTRO_COMPROMISSO("Surgiu outro compromisso"),
    OUTRO("Outro motivo", exigeDetalhes = true),
    ;

    /** O motivo e, se houver, o detalhe depois de dois pontos; em [OUTRO], só o detalhe. `null` enquanto não dá para enviar. */
    fun textoParaOServidor(detalhes: String): String? {
        val detalhe = detalhes.trim()
        if (exigeDetalhes) return detalhe.takeIf { it.length >= MotivoDeCancelamentoDaCasa.MINIMO_DO_MOTIVO }
        return if (detalhe.isEmpty()) descricao else "$descricao: $detalhe"
    }
}

/** Regra RN12 pura: apenas antecedência estritamente menor que 24 horas conta como falta. */
object RegraCancelamentoTurno {
    private val ANTECEDENCIA_SEM_FALTA: Duration = Duration.ofHours(24)

    fun contaComoFalta(inicioTurno: Instant, agora: Instant): Boolean =
        Duration.between(agora, inicioTurno) < ANTECEDENCIA_SEM_FALTA
}
