package br.com.frila.feature.turnos.pagamento

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeNavegacao
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A chave do pagamento: nula é desligada, e é o padrão. Hoje só o build de debug põe uma fonte aqui. */
val LocalFonteDoPagamento = staticCompositionLocalOf<FonteDoPagamento?> { null }

enum class LadoDoPagamento {
    CASA,
    PROFISSIONAL,
    ;

    /** Se o servidor mandou pagamento para este turno; nulo é leitura que falhou. */
    internal suspend fun temPagamento(turnoId: String, fonte: FonteDoPagamento): Boolean? = try {
        when (this) {
            CASA -> fonte.pagamentoDaCasa(turnoId) != null
            PROFISSIONAL -> fonte.pagamentoDoProfissional(turnoId) != null
        }
    } catch (cancelada: CancellationException) {
        throw cancelada
    } catch (_: Exception) {
        null
    }
}

/**
 * O único caminho para as telas do pagamento. Com a chave desligada não desenha nem pergunta nada, e a tela do turno fica como é.
 * Ligada, pergunta ao abrir e ao voltar do segundo plano, e só aparece se o servidor mandar pagamento.
 */
@Composable
fun EntradaDoPagamento(turnoId: String, lado: LadoDoPagamento, modifier: Modifier = Modifier) {
    val fonte = LocalFonteDoPagamento.current ?: return
    var tem by rememberSaveable(turnoId) { mutableStateOf(false) }
    var aberta by rememberSaveable(turnoId) { mutableStateOf(false) }
    val escopo = rememberCoroutineScope()
    LifecycleResumeEffect(turnoId, fonte) {
        // Falha não esconde a linha que já estava na tela.
        val pergunta = escopo.launch { lado.temPagamento(turnoId, fonte)?.let { tem = it } }
        onPauseOrDispose { pergunta.cancel() }
    }
    if (tem) {
        FrilaGrupoDeLinhas(modifier = modifier) {
            linha {
                FrilaLinhaDeNavegacao(
                    titulo = TextosDoPagamento.TITULO,
                    subtitulo = TextosDoPagamento.SUBTITULO_DA_ENTRADA,
                    aoClicar = { aberta = true },
                    modifier = Modifier.testTag("abrir-pagamento"),
                )
            }
        }
    }
    if (aberta) {
        when (lado) {
            LadoDoPagamento.CASA -> FolhaDoPagamentoDaCasa(turnoId, fonte, aoFechar = { aberta = false })
            LadoDoPagamento.PROFISSIONAL -> FolhaDoPagamentoDoProfissional(turnoId, fonte, aoFechar = { aberta = false })
        }
    }
}
