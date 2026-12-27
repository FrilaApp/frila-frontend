package br.com.frila.feature.conta

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo

/**
 * O fim da exclusão: a conta já não existe e a sessão já saiu do aparelho. Só informa, e fica até a pessoa tocar em "Voltar para
 * a entrada" (o voltar do sistema faz o mesmo). [turnosCancelados] nulo: a resposta do servidor se perdeu. Falta o desenho final.
 */
@Composable
fun TelaContaExcluida(turnosCancelados: Int?, aoVoltarParaEntrada: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = aoVoltarParaEntrada)
    Scaffold(modifier = modifier.fillMaxSize(), containerColor = FrilaTema.cores.fundo) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela(
                texto = TextosExclusaoDeConta.CONCLUIDA_TITULO,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                text = turnosCancelados?.let(TextosExclusaoDeConta::concluidaResumo) ?: TextosExclusaoDeConta.CONCLUIDA_SEM_RESUMO,
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tinta,
            )
            BotaoPrimario(
                texto = TextosExclusaoDeConta.CONCLUIDA_VOLTAR,
                aoClicar = aoVoltarParaEntrada,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
