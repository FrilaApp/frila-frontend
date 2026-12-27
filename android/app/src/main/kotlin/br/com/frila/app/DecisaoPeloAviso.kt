package br.com.frila.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.componentes.IndicadorCarregando
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaRaios
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo

/** O que fazer com o aviso tocado enquanto o papel da conta não tinha sido confirmado pelo servidor. */
internal sealed interface DecisaoPeloAviso {
    /** O servidor confirmou o papel da raiz, ou disse qual é ([papel]): a tela do aviso abre. */
    data class Abrir(val papel: PapelDaRaiz) : DecisaoPeloAviso

    /** A conta mudou enquanto o app estava sem o servidor (suspensa, sem perfil): a abertura leva à tela dela. */
    data object ContaMudou : DecisaoPeloAviso

    /** A pessoa mudou de tela durante a espera: nada abre por cima do que ela está fazendo. */
    data class SaiuDaTela(val papelConfirmado: Boolean) : DecisaoPeloAviso

    /** A conta ainda não tem perfil nem casa: não há tela para o aviso, e a pessoa segue onde está. */
    data object SemPapel : DecisaoPeloAviso

    /** Sem rede, erro do servidor ou prazo vencido. */
    data object SemResposta : DecisaoPeloAviso
}

/**
 * Pergunta uma vez ao servidor, com o prazo da abertura. [telaAtual] é lida antes e depois da espera. [raiz] é `null` quando ninguém
 * disse ainda qual é o papel: o app aberto por um link de vaga não passa pela abertura, e a tela da vaga serve aos dois papéis.
 */
internal suspend fun decidirPeloAviso(
    raiz: PapelDaRaiz?,
    avaliar: suspend () -> ResultadoDaAbertura,
    telaAtual: () -> String?,
): DecisaoPeloAviso {
    val telaDoToque = telaAtual()
    val destino = (avaliar() as? ResultadoDaAbertura.Destino)?.takeIf { it.doServidor }?.destino
    val papel = if (raiz == null) destino?.papelDaRaiz() else raiz.takeIf { destino?.mesmoPapelDe(it) == true }
    val confirmado = papel != null
    return when {
        destino != null && !confirmado ->
            if (raiz == null && destino != DestinoDaConta.ContaSuspensa) DecisaoPeloAviso.SemPapel else DecisaoPeloAviso.ContaMudou
        telaAtual() != telaDoToque -> DecisaoPeloAviso.SaiuDaTela(papelConfirmado = confirmado)
        papel != null -> DecisaoPeloAviso.Abrir(papel)
        else -> DecisaoPeloAviso.SemResposta
    }
}

internal const val TEXTO_ABRINDO_PELO_AVISO = "Abrindo o aviso…"

/** Falta o desenho final. Um sinal curto no rodapé: não cobre a tela nem prende o toque de quem quiser seguir. */
@Composable
internal fun SinalDeAbrindoPeloAviso(modifier: Modifier = Modifier) {
    val cores = FrilaTema.cores
    val forma = RoundedCornerShape(FrilaRaios.cartao)
    Row(
        modifier = modifier
            .padding(FrilaEspacamento.bloco)
            .background(cores.superficie, forma)
            .border(1.dp, cores.borda, forma)
            .padding(horizontal = FrilaEspacamento.bloco, vertical = FrilaEspacamento.item)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IndicadorCarregando(modifier = Modifier.size(20.dp).clearAndSetSemantics { })
        Text(TEXTO_ABRINDO_PELO_AVISO, style = FrilaTipo.corpo, color = cores.tinta)
    }
}
