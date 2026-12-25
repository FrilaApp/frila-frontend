package br.com.frila.core.designsystem.componentes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import java.util.Locale

/**
 * Diálogo de escolha de data sobre o `DatePicker` do Material 3.
 *
 * - Com `fontScale >= 1.5f` (ex.: 200%), abre em [DisplayMode.Input] porque a barra interna de
 *   meses do Material 3 não cabe nos 360 dp do diálogo em fonte muito grande; o alternador para o
 *   calendário continua disponível (`showModeToggle = true`).
 * - Em fonte normal (`fontScale < 1.5f`), abre em [DisplayMode.Picker], sem alterar o fluxo atual.
 * - O cabeçalho (`headline`) usa o mesmo formatador do Material 3 sem `maxLines = 1`, para que a
 *   data completa (incluindo o ano) quebre linha em vez de ser cortada, sem reduzir a fonte.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrilaSeletorDeDataDialog(
    dataInicialUtcMs: Long?,
    aoConfirmar: (Long) -> Unit,
    aoFechar: () -> Unit,
    textoDeConfirmar: String,
    textoDeCancelar: String,
    titulo: String? = null,
    datasSelecionaveis: SelectableDates = DatePickerDefaults.AllDates,
) {
    val modoInicial = if (LocalDensity.current.fontScale >= 1.5f) DisplayMode.Input else DisplayMode.Picker
    val estado = rememberDatePickerState(
        initialSelectedDateMillis = dataInicialUtcMs,
        initialDisplayMode = modoInicial,
        selectableDates = datasSelecionaveis,
    )
    val formatador = remember { DatePickerDefaults.dateFormatter() }
    DatePickerDialog(
        onDismissRequest = aoFechar,
        confirmButton = {
            TextButton(
                onClick = {
                    estado.selectedDateMillis?.let(aoConfirmar)
                    aoFechar()
                },
            ) { Text(textoDeConfirmar) }
        },
        dismissButton = { TextButton(onClick = aoFechar) { Text(textoDeCancelar) } },
    ) {
        DatePicker(
            state = estado,
            dateFormatter = formatador,
            title = if (titulo != null) {
                { Text(titulo, modifier = Modifier.padding(FrilaEspacamento.bloco)) }
            } else {
                {
                    DatePickerDefaults.DatePickerTitle(
                        displayMode = estado.displayMode,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    )
                }
            },
            headline = {
                CabecalhoDaDataQuebrandoLinha(
                    dataSelecionadaUtcMs = estado.selectedDateMillis,
                    modo = estado.displayMode,
                    formatador = formatador,
                    modifier = Modifier.padding(start = FrilaEspacamento.bloco, end = FrilaEspacamento.item, bottom = 12.dp),
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CabecalhoDaDataQuebrandoLinha(
    dataSelecionadaUtcMs: Long?,
    modo: DisplayMode,
    formatador: DatePickerFormatter,
    modifier: Modifier = Modifier,
) {
    val textoFormatado = formatador.formatDate(dateMillis = dataSelecionadaUtcMs, locale = Locale.getDefault())
    if (textoFormatado != null) {
        Text(
            text = textoFormatado,
            softWrap = true,
            maxLines = 3,
            modifier = modifier.fillMaxWidth(),
        )
    } else {
        DatePickerDefaults.DatePickerHeadline(
            selectedDateMillis = dataSelecionadaUtcMs,
            displayMode = modo,
            dateFormatter = formatador,
            modifier = modifier,
        )
    }
}
