package br.com.frila.core.designsystem.componentes

import android.content.res.Configuration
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import java.util.Locale

private val LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")

/**
 * Diálogo de escolha de data sobre o `DatePicker` do Material 3.
 *
 * - Mantém o seletor em `pt-BR` localmente (via `LocalConfiguration` e `LocalContext` do conteúdo),
 *   mesmo quando o aparelho está em outro idioma, sem alterar o idioma global do app.
 * - No modo digitado, o campo é o [DigitacaoDeData] (dd/mm/aaaa): data que não existe é recusada, não ajustada.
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
    val contextoBase = LocalContext.current
    val configBase = LocalConfiguration.current
    val configPtBr = remember(configBase) {
        Configuration(configBase).apply { setLocale(LOCALE_PT_BR) }
    }
    val contextoPtBr = remember(contextoBase, configPtBr) {
        contextoBase.createConfigurationContext(configPtBr)
    }

    // O DatePickerDialog mantém o LocalContext original da Activity; apenas o estado e o DatePicker
    // interno recebem a configuração/recursos em pt-BR.
    CompositionLocalProvider(LocalConfiguration provides configPtBr) {
        val estado = rememberDatePickerState(
            initialSelectedDateMillis = dataInicialUtcMs,
            initialDisplayMode = modoInicial,
            selectableDates = datasSelecionaveis,
        )
        val formatador = remember { DatePickerDefaults.dateFormatter() }
        // Modo digitado: `null` quer dizer "mostre a data já escolhida"; depois de digitar, vale o que está no campo.
        var digitado by rememberSaveable { mutableStateOf<String?>(null) }
        var tentouConfirmar by rememberSaveable { mutableStateOf(false) }
        val digitos = digitado ?: digitosDaData(estado.selectedDateMillis)
        val avaliada = avaliarDataDigitada(digitos, estado.yearRange, datasSelecionaveis)
        DatePickerDialog(
            onDismissRequest = aoFechar,
            confirmButton = {
                TextButton(
                    onClick = {
                        if (estado.displayMode != DisplayMode.Input) {
                            estado.selectedDateMillis?.let(aoConfirmar)
                            aoFechar()
                        } else if (avaliada.utcMs != null) {
                            aoConfirmar(avaliada.utcMs)
                            aoFechar()
                        } else {
                            // Recusada: o diálogo fica aberto e diz o motivo.
                            tentouConfirmar = true
                        }
                    },
                ) { Text(textoDeConfirmar) }
            },
            dismissButton = { TextButton(onClick = aoFechar) { Text(textoDeCancelar) } },
        ) {
            CompositionLocalProvider(
                LocalConfiguration provides configPtBr,
                LocalContext provides contextoPtBr,
            ) {
                val cabecalho = @Composable {
                    CabecalhoDaDataQuebrandoLinha(
                        dataSelecionadaUtcMs = estado.selectedDateMillis,
                        modo = estado.displayMode,
                        formatador = formatador,
                        modifier = Modifier.padding(start = FrilaEspacamento.bloco, end = FrilaEspacamento.item, bottom = 12.dp),
                    )
                }
                if (estado.displayMode == DisplayMode.Input) {
                    DigitacaoDeData(
                        titulo = titulo ?: "Selecionar data",
                        digitos = digitos,
                        recusa = avaliada.recusa?.takeIf { tentouConfirmar || digitos.length == 8 },
                        aoDigitar = {
                            digitado = it
                            val nova = avaliarDataDigitada(it, estado.yearRange, datasSelecionaveis).utcMs
                            estado.selectedDateMillis = nova
                            if (nova != null) estado.displayedMonthMillis = nova
                        },
                        aoIrParaOCalendario = {
                            digitado = null
                            tentouConfirmar = false
                            estado.displayMode = DisplayMode.Picker
                        },
                        cabecalho = cabecalho,
                    )
                } else {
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
                        headline = cabecalho,
                    )
                }
            }
        }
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
    val textoFormatado = formatador.formatDate(dateMillis = dataSelecionadaUtcMs, locale = LOCALE_PT_BR)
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
