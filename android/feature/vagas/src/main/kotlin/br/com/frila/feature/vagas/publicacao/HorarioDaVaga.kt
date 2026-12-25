package br.com.frila.feature.vagas.publicacao

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.regra.AvisoValorDiaria
import br.com.frila.core.dominio.regra.ReferenciaValorDiaria
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Fuso em que o contratante pensa o turno (contrato: `HoraDoDia` em America/Sao_Paulo). */
val FUSO_DA_VAGA: ZoneId = ZoneId.of("America/Sao_Paulo")

/** Janela máxima da data de início da vaga (paridade com `FrilaJobShiftCalendarPolicy.defaultBookableDays` do Estúdio iOS). */
const val LIMITE_DIAS_DATA_INICIO_VAGA: Long = 60L

/** Último dia civil aceito para o início da vaga (hoje + 60 dias, incluso), no fuso [fuso]. */
fun dataMaximaInicioVaga(agora: Instant, fuso: ZoneId = FUSO_DA_VAGA): LocalDate =
    agora.atZone(fuso).toLocalDate().plusDays(LIMITE_DIAS_DATA_INICIO_VAGA)

/** Confere se a data civil de início de [inicio] está até [LIMITE_DIAS_DATA_INICIO_VAGA] dias de [agora] (dia 60 incluso). */
fun inicioDentroDoLimiteDeDias(inicio: Instant, agora: Instant, fuso: ZoneId = FUSO_DA_VAGA): Boolean =
    !inicio.atZone(fuso).toLocalDate().isAfter(dataMaximaInicioVaga(agora, fuso))

/**
 * Datas selecionáveis no `DatePicker` de início da vaga: `hoje..hoje+60` (incluso) em [fuso].
 * Pronto para reuso em Republicar e Publicar escala quando habilitados.
 */
@OptIn(ExperimentalMaterial3Api::class)
fun datasSelecionaveisInicioVaga(agora: Instant, fuso: ZoneId = FUSO_DA_VAGA): SelectableDates {
    val hoje = agora.atZone(fuso).toLocalDate()
    val maxima = hoje.plusDays(LIMITE_DIAS_DATA_INICIO_VAGA)
    val minimoUtcMs = hoje.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val maximoUtcMs = maxima.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    return object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis in minimoUtcMs..maximoUtcMs
        override fun isSelectableYear(year: Int): Boolean = year in hoje.year..maxima.year
    }
}

private val FORMATO_DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
private val FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm", Locale.forLanguageTag("pt-BR"))

fun formatarData(instante: Instant, fuso: ZoneId = FUSO_DA_VAGA): String = instante.atZone(fuso).format(FORMATO_DATA)

fun formatarHora(instante: Instant, fuso: ZoneId = FUSO_DA_VAGA): String = instante.atZone(fuso).format(FORMATO_HORA)

/** "14/11/2026 às 15:00", no fuso da vaga (o `FormatadorFrila.dataEHora` do iOS). */
fun formatarDataEHora(instante: Instant, fuso: ZoneId = FUSO_DA_VAGA): String = "${formatarData(instante, fuso)} às ${formatarHora(instante, fuso)}"

/**
 * Troca o dia de [instante] pelo dia escolhido no `DatePicker` do Material 3, que devolve a meia-noite
 * UTC do dia tocado ([dataEscolhidaUtcMs]). A hora local é mantida.
 */
fun trocarData(instante: Instant, dataEscolhidaUtcMs: Long, fuso: ZoneId = FUSO_DA_VAGA): Instant {
    val data = Instant.ofEpochMilli(dataEscolhidaUtcMs).atZone(ZoneOffset.UTC).toLocalDate()
    return combinar(data, instante.atZone(fuso).toLocalTime(), fuso)
}

/** Troca a hora local de [instante], mantendo o dia local. */
fun trocarHora(instante: Instant, hora: Int, minuto: Int, fuso: ZoneId = FUSO_DA_VAGA): Instant =
    combinar(instante.atZone(fuso).toLocalDate(), LocalTime.of(hora, minuto), fuso)

private fun combinar(data: LocalDate, hora: LocalTime, fuso: ZoneId): Instant = data.atTime(hora).atZone(fuso).toInstant()

/** Meia-noite UTC do dia local de [instante], que é o que o `DatePicker` espera como data inicial. */
fun dataParaSeletorUtcMs(instante: Instant, fuso: ZoneId = FUSO_DA_VAGA): Long =
    instante.atZone(fuso).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** "6 h", "1 h 30 min", "45 min". */
fun formatarDuracao(duracao: Duration): String {
    val minutos = duracao.toMinutes().coerceAtLeast(0)
    val horas = minutos / 60
    val resto = minutos % 60
    return when {
        horas == 0L -> "$resto min"
        resto == 0L -> "$horas h"
        else -> "$horas h $resto min"
    }
}

/** "R$ 1.260,00", o mesmo texto de [Dinheiro.formatado]; o valor nunca passa por ponto flutuante. */
fun formatarReais(centavos: Long): String = Dinheiro(centavos).formatado()

/**
 * Lê o valor digitado em reais e devolve centavos: "140", "140,5", "140.50", "R$ 1.400,00".
 * `null` se não for um valor positivo com até duas casas decimais. O ponto é milhar só quando
 * há vírgula ("1.400,00"); sem vírgula, "140.50" é decimal.
 */
fun lerCentavos(texto: String): Long? {
    val limpo = texto.trim().removePrefix("R$").trim()
    val normalizado = if (',' in limpo) limpo.replace(".", "").replace(',', '.') else limpo
    val partes = normalizado.split('.')
    if (partes.size > 2) return null
    val inteiro = partes[0]
    val fracao = partes.getOrNull(1) ?: ""
    if (inteiro.isEmpty() || inteiro.length > 9 || !inteiro.all(Char::isDigit)) return null
    if (fracao.length > 2 || !fracao.all(Char::isDigit)) return null
    val centavos = inteiro.toLong() * 100 + fracao.padEnd(2, '0').toLong()
    return centavos.takeIf { it > 0 }
}

/** Aviso não bloqueante para valor fora da faixa de referência (B-124); `null` dentro da faixa, vazio ou <= 0. */
fun avisoValorDiaria(centavos: Long?): String? = when (ReferenciaValorDiaria.avaliar(centavos)) {
    AvisoValorDiaria.MUITO_BAIXO -> TextosPublicarVaga.VALOR_MUITO_BAIXO
    AvisoValorDiaria.MUITO_ALTO -> TextosPublicarVaga.VALOR_MUITO_ALTO
    null -> null
}
