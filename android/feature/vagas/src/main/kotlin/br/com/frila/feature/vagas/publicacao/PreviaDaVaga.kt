package br.com.frila.feature.vagas.publicacao

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstiloDoSelo
import br.com.frila.core.designsystem.componentes.FrilaDivisoria
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeDado
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.RotuloDeGrupo
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.regra.enderecoComRegiao
import br.com.frila.core.rede.InclusosDto
import br.com.frila.feature.vagas.detalhe.ItemIncluso
import br.com.frila.feature.vagas.detalhe.LinhaDeItemIncluso
import br.com.frila.feature.vagas.detalhe.TextosAberturaDeVaga
import br.com.frila.feature.vagas.detalhe.TextosDaFaixaDoModo
import br.com.frila.feature.vagas.detalhe.TextosDoValor
import br.com.frila.feature.vagas.detalhe.dataPorExtenso
import br.com.frila.feature.vagas.detalhe.duracaoCurta
import br.com.frila.feature.vagas.detalhe.itensInclusos
import br.com.frila.feature.vagas.feed.IconeCamisa
import br.com.frila.feature.vagas.feed.IconeFuncao

/**
 * A vaga como o profissional vai ver antes de ser confirmado, montada com o cadastro da casa e o que ela escreveu. O que só o
 * confirmado vê não aparece: o nome de quem recebe dá lugar à frase do servidor. Não diz distância, que só o servidor responde. O formulário continua no
 * ViewModel, então voltar não perde nada. Tela provisória, com as peças do detalhe da vaga.
 */
@Composable
internal fun PreviaDaVaga(estado: EstadoPublicarVaga, aoPublicar: () -> Unit, aoVoltar: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = aoVoltar)
    val cores = FrilaTema.cores
    val urgencia = estado.modo == ModoDaVaga.URGENCIA
    val inicio = estado.inicio.atZone(FUSO_DA_VAGA)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        topBar = { BarraDeTopoDoFormulario(aoVoltar = aoVoltar, rotuloDoVoltar = TextosPublicarVaga.PREVIA_VOLTAR, habilitado = true) },
        bottomBar = {
            RodapeAncorado {
                BotaoSecundario(texto = TextosPublicarVaga.PREVIA_VOLTAR, aoClicar = aoVoltar, modifier = Modifier.fillMaxWidth())
                BotaoPrimario(texto = TextosPublicarVaga.PUBLICAR, aoClicar = aoPublicar, modifier = Modifier.fillMaxWidth())
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.bloco),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela(TextosPublicarVaga.PREVIA_TITULO)
            Text(text = TextosPublicarVaga.PREVIA_EXPLICACAO, style = FrilaTipo.apoio, color = cores.tintaSuave)

            if (estado.nomeDaCasa.isNotBlank()) Text(text = estado.nomeDaCasa, style = FrilaTipo.nome, color = cores.tinta)

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                if (urgencia) {
                    SeloDeStatus(texto = TextosPublicarVaga.MODO_URGENCIA, estilo = EstiloDoSelo.URGENCIA)
                } else {
                    SeloDeStatus(texto = "Por seleção", estilo = EstiloDoSelo.CONTORNO)
                }
                Text(
                    text = if (urgencia) TextosDaFaixaDoModo.SE_ACEITAR else TextosDaFaixaDoModo.CASA_ESCOLHE,
                    style = FrilaTipo.fraseDoModo,
                    color = cores.tinta,
                )
            }

            CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    estado.funcoes.firstOrNull { it.id == estado.funcaoId }?.let { FrilaLinhaDeDado(icone = IconeFuncao, valor = it.nome) }
                    FrilaLinhaDeDado(
                        icone = Icons.Default.DateRange,
                        valor = dataPorExtenso(inicio.toLocalDate()) + "\ndas ${formatarHora(estado.inicio)} às ${formatarHora(estado.fim)}",
                        qualificador = "(${duracaoCurta(estado.duracao)} de turno)",
                    )
                    FrilaLinhaDeDado(icone = Icons.Default.Place, valor = enderecoComRegiao(estado.local.trim(), estado.regiaoAdministrativa))
                    Text(text = TextosPublicarVaga.PREVIA_ENDERECO_COM_CPF, style = FrilaTipo.apoio, color = cores.tintaSuave)
                    estado.traje.trim().takeIf { it.isNotEmpty() }?.let {
                        FrilaLinhaDeDado(icone = IconeCamisa, valor = "${TextosAberturaDeVaga.TRAJE}: $it")
                    }
                }
                FrilaDivisoria(modifier = Modifier.padding(vertical = FrilaEspacamento.bloco))
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                    estado.valorCentavos?.let { Text(text = Dinheiro(it).formatado(), style = FrilaTipo.valorEmDestaque, color = cores.tinta) }
                    Text(text = TextosDoValor.POR_PESSOA, style = FrilaTipo.apoio, color = cores.tintaSuave)
                    Text(text = TextosDoValor.VALOR_INTEGRAL, style = FrilaTipo.apoio, color = cores.tintaSuave)
                }
            }

            FrilaGrupoDeLinhas(titulo = TextosAberturaDeVaga.INCLUSO) {
                itensDaPrevia(estado).forEach { item -> linha { LinhaDeItemIncluso(item.rotulo, item.valor) } }
            }

            estado.posicoesNumero?.let { posicoes ->
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    RotuloDeGrupo(texto = TextosAberturaDeVaga.DETALHES)
                    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${TextosAberturaDeVaga.POSICOES_ABERTAS}: ${TextosAberturaDeVaga.POSICOES_DE.format(posicoes, posicoes)}",
                            style = FrilaTipo.corpo,
                            color = cores.tinta,
                        )
                    }
                }
            }
        }
    }
}

/** Os mesmos itens, na mesma ordem, do detalhe que o profissional abre. */
private fun itensDaPrevia(estado: EstadoPublicarVaga): List<ItemIncluso> = buildList {
    addAll(itensInclusos(InclusosDto(estado.incluiRefeicao, estado.incluiTransporte, estado.exigeMaterialProprio), detalhe = null))
    add(ItemIncluso(TextosAberturaDeVaga.QUEM_RECEBE, TextosPublicarVaga.PREVIA_QUEM_RECEBE))
    add(ItemIncluso(TextosAberturaDeVaga.RATEIO, if (estado.participaRateio) TextosAberturaDeVaga.SIM else TextosAberturaDeVaga.NAO))
    estado.observacoes.trim().takeIf { it.isNotEmpty() }?.let { add(ItemIncluso(TextosAberturaDeVaga.OBSERVACOES, it)) }
}
