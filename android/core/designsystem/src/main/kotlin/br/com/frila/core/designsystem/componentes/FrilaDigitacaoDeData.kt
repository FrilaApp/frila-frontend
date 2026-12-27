package br.com.frila.core.designsystem.componentes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/*
 * Modo digitado do seletor de data. É nosso porque o campo do Material 3 ajusta sozinho o dia que não existe
 * (31/02 vira 28/02) e não deixa a tela recusar.
 */

/** O que os [digitos] (ddmmaaaa, sem barras) querem dizer: ou a data, em meia-noite UTC, ou o motivo da recusa. */
internal class DataDigitada(val utcMs: Long? = null, val recusa: String? = null)

@OptIn(ExperimentalMaterial3Api::class)
internal fun avaliarDataDigitada(digitos: String, anos: IntRange, datas: SelectableDates): DataDigitada {
    if (digitos.length < 8) return DataDigitada(recusa = "Digite a data no formato dd/mm/aaaa.")
    val dia = digitos.substring(0, 2).toInt()
    val mes = digitos.substring(2, 4).toInt()
    val ano = digitos.substring(4).toInt()
    // `LocalDate.of` é estrito: não arredonda o dia para o fim do mês.
    val data = runCatching { LocalDate.of(ano, mes, dia) }.getOrNull()
        ?: return DataDigitada(recusa = "Essa data não existe.")
    val utcMs = data.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    if (ano !in anos || !datas.isSelectableYear(ano) || !datas.isSelectableDate(utcMs)) {
        return DataDigitada(recusa = "Essa data não pode ser escolhida.")
    }
    return DataDigitada(utcMs = utcMs)
}

/** Os dígitos (ddmmaaaa) de uma data em meia-noite UTC; vazio sem data. */
internal fun digitosDaData(utcMs: Long?): String {
    if (utcMs == null) return ""
    val data = Instant.ofEpochMilli(utcMs).atZone(ZoneOffset.UTC).toLocalDate()
    return "%02d%02d%04d".format(data.dayOfMonth, data.monthValue, data.year)
}

/** Mostra "31022027" como "31/02/2027"; o valor guardado continua só com os dígitos. */
private val BarrasDaData = VisualTransformation { texto ->
    val comBarras = buildString {
        texto.text.forEachIndexed { i, c ->
            if (i == 2 || i == 4) append('/')
            append(c)
        }
    }
    val posicoes = object : OffsetMapping {
        override fun originalToTransformed(offset: Int) =
            (offset + if (offset > 4) 2 else if (offset > 2) 1 else 0).coerceAtMost(comBarras.length)

        override fun transformedToOriginal(offset: Int) =
            (offset - if (offset > 5) 2 else if (offset > 2) 1 else 0).coerceIn(0, texto.text.length)
    }
    TransformedText(AnnotatedString(comBarras), posicoes)
}

@Composable
internal fun DigitacaoDeData(
    titulo: String,
    digitos: String,
    recusa: String?,
    aoDigitar: (String) -> Unit,
    aoIrParaOCalendario: () -> Unit,
    cabecalho: @Composable () -> Unit,
) {
    // Rola para nada ficar cortado em fonte grande.
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(titulo, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(FrilaEspacamento.bloco))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) { cabecalho() }
            IconButton(onClick = aoIrParaOCalendario) {
                Icon(Icons.Default.DateRange, contentDescription = "Mudar para o calendário")
            }
        }
        OutlinedTextField(
            value = digitos,
            onValueChange = { novo -> aoDigitar(novo.filter(Char::isDigit).take(8)) },
            label = { Text("Data (dd/mm/aaaa)") },
            isError = recusa != null,
            supportingText = recusa?.let {
                { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            },
            singleLine = true,
            visualTransformation = BarrasDaData,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FrilaEspacamento.bloco)
                .semantics { if (recusa != null) error(recusa) },
        )
    }
}
