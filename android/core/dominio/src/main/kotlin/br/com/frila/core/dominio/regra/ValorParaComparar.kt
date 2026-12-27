package br.com.frila.core.dominio.regra

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Uma função da tabela da convenção coletiva, o texto de apoio que a casa vê embaixo do campo de valor ao publicar
 * (frila-docs, `design/valor-para-comparar-ao-publicar-a-vaga.md`).
 *
 * É só texto: nada aqui lê o valor que a casa digitou. Não preenche, não bloqueia, não ordena, não avisa e não registra
 * nada por causa da tabela (condição do Jurídico). Os dois valores são duas situações, e não um mínimo e um máximo.
 */
data class ValorParaComparar(
    val funcaoId: String,
    /** O título pronto do servidor. */
    val titulo: String,
    val noEstabelecimentoCentavos: Long,
    val foraCentavos: Long,
    val horasLimite: Int,
    val fonteUrl: String,
    /** O último dia em que a referência aparece, inclusive, no horário de Brasília. */
    val validoAte: LocalDate,
) {
    /** Veio inteiro do servidor. Faltou algo, o bloco não aparece. */
    val completo: Boolean
        get() = titulo.isNotBlank() && noEstabelecimentoCentavos > 0 && foraCentavos > 0 && horasLimite > 0 && fonteUrl.startsWith("https://")

    /** O instante em que deixa de aparecer: a virada para o dia seguinte ao último, em Brasília. */
    val venceEm: Instant get() = validoAte.plusDays(1).atStartOfDay(BRASILIA).toInstant()

    fun valeEm(agora: Instant): Boolean = agora.isBefore(venceEm)

    private companion object {
        val BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
    }
}

/** O texto do bloco, na ordem da tela. [turnoLongo] só existe quando o turno passa do limite da tabela. */
data class TextoParaComparar(
    val titulo: String,
    val valores: String,
    val paragrafo: String,
    val turnoLongo: String?,
    val fonteUrl: String,
)

/** Monta o bloco "Para comparar". As palavras fixas são as do Jurídico: mudar qualquer uma passa por ele. */
object BlocoParaComparar {
    const val PARAGRAFO =
        "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. " +
            "Você e o profissional combinam o valor."
    const val VER_A_FONTE = "Ver a fonte"

    /** A linha da tabela para a função escolhida; `null` sem função, sem linha ou com a linha incompleta. */
    fun da(funcaoId: String?, tabela: List<ValorParaComparar>): ValorParaComparar? =
        funcaoId?.let { id -> tabela.firstOrNull { it.funcaoId == id && it.completo } }

    /** O texto para um turno de [inicio] a [fim]; `null` quando o horário não forma um turno. */
    fun texto(valor: ValorParaComparar, inicio: Instant, fim: Instant): TextoParaComparar? {
        if (!fim.isAfter(inicio)) return null
        val duracao = Duration.between(inicio, fim)
        return TextoParaComparar(
            titulo = valor.titulo,
            valores = "${reais(valor.noEstabelecimentoCentavos)} no próprio estabelecimento ou ${reais(valor.foraCentavos)} fora dele, " +
                "por até ${valor.horasLimite} horas, antes dos descontos.",
            paragrafo = PARAGRAFO,
            turnoLongo = if (duracao > Duration.ofHours(valor.horasLimite.toLong())) {
                "Seu turno tem ${porExtenso(duracao)}. A tabela vale para até ${valor.horasLimite}."
            } else {
                null
            },
            fonteUrl = valor.fonteUrl,
        )
    }

    /** "R$ 178", "R$ 178,50", "R$ 1.250": sem centavos quando a conta é redonda. O espaço não quebra a linha. */
    internal fun reais(centavos: Long): String {
        val inteiros = (centavos / 100).toString().reversed().chunked(3).joinToString(".").reversed()
        val resto = centavos % 100
        return "R$\u00A0$inteiros" + if (resto == 0L) "" else ",${resto.toString().padStart(2, '0')}"
    }

    /** "9 horas", "7 horas e 1 minuto", "12 horas e 15 minutos". */
    internal fun porExtenso(duracao: Duration): String {
        val horas = duracao.toHours()
        val minutos = duracao.toMinutes() % 60
        return listOfNotNull(
            horas.takeIf { it > 0 }?.let { if (it == 1L) "1 hora" else "$it horas" },
            minutos.takeIf { it > 0 }?.let { if (it == 1L) "1 minuto" else "$it minutos" },
        ).joinToString(" e ")
    }
}
