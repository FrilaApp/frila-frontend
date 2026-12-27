package br.com.frila.feature.chamadas.profissional

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoVazio
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeDado
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.rede.ChamadaResumoDto
import br.com.frila.feature.chamadas.casa.estiloDoEstado
import br.com.frila.feature.chamadas.casa.rotuloDoEstadoDaChamada

/** Liga o [ChamadasRecebidasViewModel] ao [ConteudoChamadasRecebidas]. */
@Composable
fun TelaChamadasRecebidas(
    viewModel: ChamadasRecebidasViewModel,
    aoVoltar: () -> Unit,
    aoAbrirChamada: (chamadaId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    // Roda também na volta do detalhe: é assim que a resposta dada lá aparece aqui.
    LaunchedEffect(viewModel) { viewModel.carregar() }
    ConteudoChamadasRecebidas(
        tela = estado,
        aoVoltar = aoVoltar,
        aoAbrirChamada = aoAbrirChamada,
        aoTentarNovamente = { viewModel.carregar() },
        aoAtualizar = { viewModel.atualizar() },
        aoCarregarMais = { viewModel.carregarMais() },
        modifier = modifier,
    )
}

/**
 * "Chamadas recebidas" (CD-RF08; paridade com `TelaChamadasRecebidas.swift`): um cartão por chamada, com o selo do estado em cima;
 * o toque abre o detalhe que o aviso já abria. Montada com os componentes que já existem; falta o desenho final.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConteudoChamadasRecebidas(
    tela: EstadoChamadasRecebidas,
    aoVoltar: () -> Unit,
    aoAbrirChamada: (chamadaId: String) -> Unit,
    aoTentarNovamente: () -> Unit,
    aoAtualizar: () -> Unit,
    aoCarregarMais: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = FrilaTema.cores.fundo,
        topBar = { FrilaBarraDeTopo(aoVoltar = aoVoltar) },
    ) { preenchimento ->
        PullToRefreshBox(
            isRefreshing = tela.atualizando,
            onRefresh = aoAtualizar,
            modifier = Modifier.fillMaxSize().padding(preenchimento),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("tela-chamadas-recebidas"),
                contentPadding = PaddingValues(
                    start = FrilaEspacamento.grupo,
                    end = FrilaEspacamento.grupo,
                    bottom = FrilaEspacamento.grupo,
                ),
                verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
            ) {
                item { TituloDaTela(TextosChamadaProfissional.RECEBIDAS_TITULO) }
                when (tela.status) {
                    StatusChamadasRecebidas.CARREGANDO -> item { EstadoCarregando(mensagem = TextosChamadaProfissional.CARREGANDO) }
                    StatusChamadasRecebidas.VAZIO -> item {
                        EstadoVazio(
                            titulo = TextosChamadaProfissional.RECEBIDAS_VAZIO_TITULO,
                            mensagem = TextosChamadaProfissional.RECEBIDAS_VAZIO_MENSAGEM,
                        )
                    }
                    StatusChamadasRecebidas.SEM_REDE -> item {
                        EstadoErro(titulo = TextosChamadaProfissional.RECEBIDAS_SEM_REDE, mensagem = null, aoTentarNovamente = aoTentarNovamente)
                    }
                    StatusChamadasRecebidas.ERRO -> item {
                        EstadoErro(titulo = TextosChamadaProfissional.RECEBIDAS_ERRO, mensagem = null, aoTentarNovamente = aoTentarNovamente)
                    }
                    StatusChamadasRecebidas.DESLIGADO -> aviso(TomAviso.INFORMATIVO, TextosChamadaProfissional.DESLIGADO)
                    StatusChamadasRecebidas.CONTA_SUSPENSA -> aviso(TomAviso.INFORMATIVO, TextosChamadaProfissional.RECEBIDAS_CONTA_SUSPENSA)
                    StatusChamadasRecebidas.CONTEUDO -> {
                        if (tela.desatualizada) aviso(TomAviso.ALERTA, TextosChamadaProfissional.RECEBIDAS_DESATUALIZADA)
                        items(tela.chamadas, key = { it.id }) { chamada ->
                            CartaoDaChamadaRecebida(chamada, aoAbrir = { aoAbrirChamada(chamada.id) })
                        }
                        if (tela.falhouAoCarregarMais) aviso(TomAviso.ERRO, TextosChamadaProfissional.RECEBIDAS_ERRO_AO_CARREGAR_MAIS)
                        if (tela.temMais) {
                            item {
                                BotaoSecundario(
                                    texto = TextosChamadaProfissional.RECEBIDAS_CARREGAR_MAIS,
                                    aoClicar = aoCarregarMais,
                                    habilitado = !tela.lendo,
                                    modifier = Modifier.fillMaxWidth().testTag("chamadas-recebidas-carregar-mais"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.aviso(tom: TomAviso, mensagem: String) = item {
    AvisoFrila(tom = tom, mensagem = mensagem, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun CartaoDaChamadaRecebida(chamada: ChamadaResumoDto, aoAbrir: () -> Unit) {
    val cores = FrilaTema.cores
    CartaoFrila(
        modifier = Modifier.fillMaxWidth().testTag("chamada-recebida-${chamada.id}"),
        aoClicar = aoAbrir,
        rotuloDaAcao = TextosChamadaProfissional.RECEBIDAS_ABRIR,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
            SeloDeStatus(texto = rotuloDoEstadoDaChamada(chamada.estado), estilo = estiloDoEstado(chamada.estado))
            Text(text = chamada.outraParte.nome, style = FrilaTipo.nome, color = cores.tinta)
            Text(text = chamada.funcao.nome, style = FrilaTipo.corpo, color = cores.tinta)
            FrilaLinhaDeDado(
                icone = Icons.Default.DateRange,
                valor = TextosChamadaProfissional.intervalo(
                    inicio = FormatoChamada.dataEHora(chamada.inicioEm),
                    fim = FormatoChamada.hora(chamada.fimEm),
                ),
            )
            Text(text = FormatoChamada.dinheiro(chamada.valorCentavos), style = FrilaTipo.valorEmDestaque, color = cores.tinta)
        }
    }
}
