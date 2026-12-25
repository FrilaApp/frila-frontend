package br.com.frila.feature.vagas.publicacao

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleStartEffect
import br.com.frila.core.designsystem.componentes.LinkFrila
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.regra.BlocoParaComparar
import br.com.frila.core.dominio.regra.ValorParaComparar
import br.com.frila.core.rede.ValorParaCompararDto
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A tabela da convenção coletiva de uma visita à tela de publicar: uma leitura só, com todas as funções, que não vai para o
 * aparelho. Fica fora do estado do formulário de propósito: publicar, guardar e reenviar nunca a carregam junto. Falhou, não
 * há bloco nem aviso, e a casa publica do mesmo jeito.
 */
class LeituraParaComparar(
    private val escopo: CoroutineScope,
    /** `ServicoVagas.valoresParaComparar`; devolve vazio, sem ir à rede, com o recurso `valor_sugerido` desligado. */
    private val ler: suspend () -> List<ValorParaCompararDto>,
) {
    private val _tabela = MutableStateFlow<List<ValorParaComparar>>(emptyList())
    val tabela: StateFlow<List<ValorParaComparar>> = _tabela.asStateFlow()

    private var leitura: Job? = null

    /** Lê na primeira vez que a tela abre; girar a tela ou voltar do navegador não lê de novo. */
    fun carregar(): Job = leitura ?: escopo.launch {
        try {
            _tabela.value = ler().mapNotNull { it.paraValor() }
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            // Sem rede, recusa ou resposta ilegível: a tela fica como sem o recurso.
        }
    }.also { leitura = it }
}

/** `null` quando falta um campo ou a data não dá para ler. */
internal fun ValorParaCompararDto.paraValor(): ValorParaComparar? {
    return ValorParaComparar(
        funcaoId = funcaoId ?: return null,
        titulo = titulo ?: return null,
        noEstabelecimentoCentavos = valorNoEstabelecimentoCentavos ?: return null,
        foraCentavos = valorForaCentavos ?: return null,
        horasLimite = horasLimite ?: return null,
        fonteUrl = fonteUrl ?: return null,
        validoAte = try {
            LocalDate.parse(validoAte ?: return null)
        } catch (_: DateTimeParseException) {
            return null
        },
    )
}

/**
 * O bloco "Para comparar", embaixo do campo de valor (`design/valor-para-comparar-ao-publicar-a-vaga.md`): inteiro ou nada, e
 * sem deixar espaço quando não aparece. Não recebe o valor digitado, para o texto e a cor nunca dependerem dele, e só o link
 * responde ao toque. Some sozinho quando a tabela vence com a tela aberta.
 */
@Composable
internal fun ParaComparar(
    tabela: List<ValorParaComparar>,
    funcaoId: String?,
    inicio: Instant,
    fim: Instant,
    aoAbrirFonte: (String) -> Unit,
    relogio: () -> Instant = Instant::now,
) {
    val valor = BlocoParaComparar.da(funcaoId, tabela) ?: return
    if (!valendo(valor, relogio)) return
    val texto = BlocoParaComparar.texto(valor, inicio, fim) ?: return
    val cores = FrilaTema.cores
    Column(
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto),
        modifier = Modifier.testTag(TAG_PARA_COMPARAR),
    ) {
        Text(text = texto.titulo, style = FrilaTipo.rotuloDeGrupo, color = cores.tinta)
        Text(text = texto.valores, style = FrilaTipo.apoio, color = cores.tintaSuave)
        Text(text = texto.paragrafo, style = FrilaTipo.apoio, color = cores.tintaSuave)
        texto.turnoLongo?.let { Text(text = it, style = FrilaTipo.apoio, color = cores.tintaSuave) }
        LinkFrila(texto = BlocoParaComparar.VER_A_FONTE, aoClicar = { aoAbrirFonte(texto.fonteUrl) })
    }
}

/** Se a tabela ainda vale, conferido ao abrir, ao voltar para a tela e, com ela aberta, na hora de vencer. */
@Composable
private fun valendo(valor: ValorParaComparar, relogio: () -> Instant): Boolean {
    var vale by remember(valor) { mutableStateOf(valor.valeEm(relogio())) }
    // A espera não conta o tempo com o aparelho dormindo: cada volta à tela confere de novo e recomeça a contar.
    var voltas by remember { mutableIntStateOf(0) }
    LifecycleStartEffect(Unit) {
        voltas++
        onStopOrDispose { }
    }
    LaunchedEffect(valor, voltas) {
        val falta = Duration.between(relogio(), valor.venceEm).toMillis()
        if (falta > 0) delay(falta)
        vale = valor.valeEm(relogio())
    }
    return vale
}

internal const val TAG_PARA_COMPARAR = "para-comparar"
