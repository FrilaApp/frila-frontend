package br.com.frila.feature.vagas.detalhe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.rede.VagaDto

/**
 * Liga o [AberturaDeVagaViewModel] ao [ConteudoAberturaDeVaga] e carrega ao abrir. [vagaAberta] desenha a vaga que
 * aceita candidatura; quem monta a navegação põe ali a `TelaDetalheVaga`, com `vaga.paraVagaAberta()` e o detalhe.
 */
@Composable
fun TelaAberturaDeVaga(
    viewModel: AberturaDeVagaViewModel,
    aoVoltarParaFeed: () -> Unit,
    modifier: Modifier = Modifier,
    /** O texto do botão da vaga indisponível; `null` é o padrão ("Ver outras vagas perto de você"). */
    rotuloDoVoltar: String? = null,
    aoAbrirMeuTurno: (String) -> Unit = {},
    vagaAberta: @Composable (VagaDto) -> Unit,
) {
    val estado by viewModel.estado.collectAsState()
    LaunchedEffect(viewModel) { viewModel.carregar() }
    ConteudoAberturaDeVaga(
        estado,
        aoTentarDeNovo = { viewModel.carregar() },
        aoVoltarParaFeed = aoVoltarParaFeed,
        modifier = modifier,
        rotuloDoVoltar = rotuloDoVoltar,
        aoAbrirMeuTurno = aoAbrirMeuTurno,
        vagaAberta = vagaAberta,
    )
}

/** Os momentos de abrir a vaga pelo id: carregando, falha com "Tentar de novo", turno confirmado, vaga indisponível e vaga aberta. */
@Composable
fun ConteudoAberturaDeVaga(
    estado: EstadoAberturaDeVaga,
    aoTentarDeNovo: () -> Unit,
    aoVoltarParaFeed: () -> Unit,
    modifier: Modifier = Modifier,
    rotuloDoVoltar: String? = null,
    aoAbrirMeuTurno: (String) -> Unit = {},
    vagaAberta: @Composable (VagaDto) -> Unit,
) {
    when (estado) {
        EstadoAberturaDeVaga.Carregando -> Box(
            modifier = modifier
                .fillMaxSize()
                .background(FrilaTema.cores.fundo),
            contentAlignment = Alignment.TopCenter,
        ) { EstadoCarregando(modifier = Modifier.semantics { contentDescription = TextosAberturaDeVaga.CARREGANDO }) }
        is EstadoAberturaDeVaga.Falha -> Box(
            modifier = modifier
                .fillMaxSize()
                .background(FrilaTema.cores.fundo),
            contentAlignment = Alignment.TopCenter,
        ) {
            EstadoErro(
                titulo = TextosAberturaDeVaga.ERRO_TITULO,
                mensagem = estado.mensagem,
                textoBotao = TextosAberturaDeVaga.TENTAR_DE_NOVO,
                aoTentarNovamente = aoTentarDeNovo.takeIf { estado.podeTentarDeNovo },
            )
        }
        is EstadoAberturaDeVaga.Indisponivel -> TelaVagaIndisponivel(
            motivo = estado.motivo,
            aoVoltarParaFeed = aoVoltarParaFeed,
            modifier = modifier,
            modo = estado.modo,
            vagaCancelada = estado.vagaCancelada,
            candidatura = estado.candidatura,
            candidaturaExpirada = estado.candidaturaExpirada,
            rotuloBotaoVoltar = rotuloDoVoltar,
        )
        is EstadoAberturaDeVaga.TurnoConfirmado -> {
            LaunchedEffect(estado.turnoId) { aoAbrirMeuTurno(estado.turnoId) }
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(FrilaTema.cores.fundo),
                contentAlignment = Alignment.TopCenter,
            ) { EstadoCarregando(modifier = Modifier.semantics { contentDescription = TextosAberturaDeVaga.CARREGANDO }) }
        }
        is EstadoAberturaDeVaga.Aberta -> vagaAberta(estado.vaga)
    }
}
