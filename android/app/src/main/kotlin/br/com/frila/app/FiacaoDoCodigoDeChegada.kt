package br.com.frila.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.frila.feature.turnos.ItemTurno
import br.com.frila.feature.turnos.LocalCriarValidacaoDoCodigo
import br.com.frila.feature.turnos.ValidacaoDoCodigoViewModel
import br.com.frila.feature.turnos.contratante.CodigoDaCasaViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Liga o campo do código de chegada (L1-4b) à lista de Meus turnos, atrás da chave `checkin_por_codigo` do servidor (`configuracao_do_app`).
 * Desligada, a tela não recebe criador nenhum e fica como era. Ligada, cada turno tem o seu [ValidacaoDoCodigoViewModel] (por chave), que mede a
 * distância no toque, com o ponto que o cartão informa; ao verificar a presença, [aoPresencaVerificada] relê o turno.
 */
@Composable
fun ComConfirmacaoPorCodigo(habilitada: Boolean, aoPresencaVerificada: () -> Unit, conteudo: @Composable () -> Unit) {
    val aoVerificar by rememberUpdatedState(aoPresencaVerificada)
    val criar: (@Composable (ItemTurno) -> ValidacaoDoCodigoViewModel)? =
        if (!habilitada) {
            null
        } else {
            remember {
                val criador: @Composable (ItemTurno) -> ValidacaoDoCodigoViewModel = { turno ->
                    koinViewModel(
                        key = "codigo-${turno.turnoId}",
                        parameters = { parametersOf(turno.turnoId, turno.pontoDaVaga, { aoVerificar() }) },
                    )
                }
                criador
            }
        }
    CompositionLocalProvider(LocalCriarValidacaoDoCodigo provides criar, content = conteudo)
}

/** O código de chegada da casa (L1-5) no turno, atrás da mesma chave. Desligada, devolve `null` e o cartão não aparece; [aoConfirmar] relê o turno. */
@Composable
fun codigoDaCasaDoTurno(habilitado: Boolean, turnoId: String, aoConfirmar: () -> Unit): CodigoDaCasaViewModel? {
    if (!habilitado) return null
    val aoConfirmarNaTelaAberta = daTelaAberta("ao-confirmar-$turnoId", aoConfirmar)
    return koinViewModel(key = "codigo-da-casa-$turnoId", parameters = { parametersOf(turnoId, aoConfirmarNaTelaAberta) })
}

internal class FuncaoDaTela : ViewModel() {
    var atual: () -> Unit = {}
}

/**
 * O modelo recebe a função uma vez, ao nascer, e vive mais que a composição (girar o aparelho, ir ao perfil e voltar). A que
 * sai daqui chama sempre a da tela que está aberta.
 */
@Composable
private fun daTelaAberta(chave: String, funcao: () -> Unit): () -> Unit {
    val guardada = viewModel(key = chave) { FuncaoDaTela() }
    DisposableEffect(guardada, funcao) {
        guardada.atual = funcao
        // A tela que saiu não é mais chamada: quem a substituir põe a sua.
        onDispose { if (guardada.atual === funcao) guardada.atual = {} }
    }
    return remember(guardada) { { guardada.atual() } }
}
