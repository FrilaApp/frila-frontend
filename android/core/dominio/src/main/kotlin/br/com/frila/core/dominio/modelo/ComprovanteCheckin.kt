package br.com.frila.core.dominio.modelo

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Tipo de verificação do check-in presencial (RF13/RN06/RN22).
 */
enum class TipoVerificacaoCheckin(val descricao: String) {
    GEOLOCALIZADO("Geolocalizado na vaga"),
    MANUAL_PENDENTE("Check-in manual pendente de confirmação"),
    MANUAL_CONFIRMADO("Check-in manual confirmado"),
    NAO_VERIFICADO("Sem verificação"),
}

/** Quem confirmou a presença (`checkin_confirmado_por`, contrato 0.2.163). */
enum class QuemConfirmouPresenca(private val valorDoServidor: String) {
    ESTABELECIMENTO("estabelecimento"),
    EQUIPE_FRILA("equipe_frila"),
    ;

    companion object {
        /** Campo ausente, nulo ou com um valor que o app não conhece fica nulo, e a tela não diz quem (como no iPhone). */
        fun doServidor(valor: String?): QuemConfirmouPresenca? = entries.firstOrNull { it.valorDoServidor == valor }
    }
}

/**
 * Comprovante de check-in com carimbo temporal e hash verificador (RN06/RN22).
 * Não guarda a posição: ela só serve para medir a distância no toque e não aparece aqui nem no texto compartilhado.
 */
data class ComprovanteCheckin(
    val turnoId: String,
    /** Nulo quando o servidor registrou o check-in mas a hora veio ilegível: o check-in foi feito, a hora é desconhecida (nunca "agora"). */
    val registradoEm: Instant?,
    val tipoVerificacao: TipoVerificacaoCheckin,
    val codigoAutenticacao: String,
    val confirmadoPor: QuemConfirmouPresenca? = null,
) {
    /** A frase da confirmação pela Equipe Frila, ou nulo se não foi ela: a dela nunca é atribuída à casa. */
    val fraseDaEquipe: String?
        get() = CONFIRMADA_PELA_EQUIPE.takeIf { confirmadoPor == QuemConfirmouPresenca.EQUIPE_FRILA }

    /** O status do comprovante, na tela e no texto compartilhado. A casa só é citada quando o servidor diz que foi ela. */
    val descricao: String
        get() = fraseDaEquipe ?: if (
            tipoVerificacao == TipoVerificacaoCheckin.MANUAL_CONFIRMADO && confirmadoPor == QuemConfirmouPresenca.ESTABELECIMENTO
        ) {
            "${tipoVerificacao.descricao} pelo contratante"
        } else {
            tipoVerificacao.descricao
        }

    fun horarioFormatado(fuso: ZoneId = FUSO_BRASILIA): String =
        registradoEm?.let { FORMATO_DATA_HORA.withZone(fuso).format(it) } ?: HORARIO_INDISPONIVEL

    fun textoCompartilhamento(): String = buildString {
        appendLine("Comprovante de Check-in · Frila")
        appendLine("Código: $codigoAutenticacao")
        appendLine("Horário: ${horarioFormatado()}")
        appendLine("Status: $descricao")
        append("Turno: $turnoId")
    }

    companion object {
        /** O que a tela e o texto compartilhado dizem quando a hora do check-in é desconhecida. */
        const val HORARIO_INDISPONIVEL = "indisponível"
        const val CONFIRMADA_PELA_EQUIPE = "Presença confirmada pela equipe do Frila."
        private val FUSO_BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
        private val FORMATO_DATA_HORA: DateTimeFormatter =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
    }
}

/**
 * Gerador de comprovante com cálculo determinístico de hash SHA-256 (RN22). Não recebe coordenada.
 */
object GeradorComprovanteCheckin {

    fun gerar(
        turnoId: String,
        registradoEm: Instant?,
        tipoVerificacao: TipoVerificacaoCheckin,
        confirmadoPor: QuemConfirmouPresenca? = null,
    ): ComprovanteCheckin = ComprovanteCheckin(
        turnoId = turnoId,
        registradoEm = registradoEm,
        tipoVerificacao = tipoVerificacao,
        codigoAutenticacao = calcularCodigoAutenticacao(turnoId, registradoEm),
        confirmadoPor = confirmadoPor,
    )

    fun calcularCodigoAutenticacao(turnoId: String, registradoEm: Instant?): String {
        val entrada = "$turnoId:${registradoEm?.toEpochMilli() ?: "sem-horario"}"
        val digest = MessageDigest.getInstance("SHA-256").digest(entrada.toByteArray(Charsets.UTF_8))
        val hex = digest.take(4).joinToString("") { "%02X".format(it) }
        return "CHK-$hex"
    }
}
