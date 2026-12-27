package br.com.frila.feature.chamadas.casa

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoVazio
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.rede.PerfilPublicoDto

/**
 * TELA PROVISÓRIA (vWyU8iDS / F13): falta o desenho final do Fabrício.
 * A equipe de confiança da casa, para escolher quem chamar para a mesma vaga direta (paridade com `TelaChamarOutraPessoa`
 * em `SaidasDaVagaPorChamada.swift`).
 */
@Composable
fun TelaChamarOutraPessoa(
    viewModel: ChamarOutraPessoaViewModel,
    aoFechar: () -> Unit,
    aoEnviar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val estado by viewModel.estado.collectAsState()
    var escolhida by remember { mutableStateOf<PerfilPublicoDto?>(null) }

    LaunchedEffect(viewModel) { viewModel.carregar() }
    LaunchedEffect(estado.enviada) {
        if (estado.enviada) {
            viewModel.consumirEnvio()
            aoEnviar()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = FrilaTema.cores.fundo,
        topBar = { FrilaBarraDeTopo(aoVoltar = aoFechar) },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo)
                .padding(bottom = FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
        ) {
            TituloDaTela(TextosChamadaCasa.CHAMAR_OUTRA_PESSOA)
            estado.erro?.let {
                AvisoFrila(
                    tom = TomAviso.ERRO,
                    mensagem = it,
                    modifier = Modifier.testTag("erro-chamar-outra-pessoa"),
                )
            }
            when (val lista = estado.lista) {
                EstadoListaChamarOutra.Carregando -> EstadoCarregando()
                EstadoListaChamarOutra.Erro -> EstadoErro(
                    titulo = TextosChamadaCasa.CHAMAR_OUTRA_ERRO,
                    mensagem = null,
                    textoBotao = TextosChamadaCasa.TENTAR_NOVAMENTE,
                    aoTentarNovamente = { viewModel.carregar() },
                )
                is EstadoListaChamarOutra.Conteudo -> if (lista.pessoas.isEmpty()) {
                    EstadoVazio(
                        titulo = TextosChamadaCasa.CHAMAR_OUTRA_VAZIO_TITULO,
                        mensagem = TextosChamadaCasa.CHAMAR_OUTRA_VAZIO_MENSAGEM,
                    )
                } else {
                    Text(
                        text = TextosChamadaCasa.CHAMAR_OUTRA_EXPLICACAO,
                        style = FrilaTipo.corpo,
                        color = FrilaTema.cores.tinta,
                    )
                    lista.pessoas.forEach { pessoa ->
                        CartaoFrila(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = FrilaMetricas.alvoMinimo)
                                .clickable(enabled = !estado.enviando) { escolhida = pessoa }
                                .testTag("chamar-para-a-vaga-${pessoa.id}"),
                        ) {
                            Text(text = pessoa.nome, style = FrilaTipo.nome, color = FrilaTema.cores.tinta)
                        }
                    }
                }
            }
        }
    }

    escolhida?.let { pessoa ->
        AlertDialog(
            onDismissRequest = { escolhida = null },
            containerColor = FrilaTema.cores.superficie,
            title = {
                Text(
                    text = TextosChamadaCasa.confirmarChamada(pessoa.nome),
                    style = FrilaTipo.nome,
                    color = FrilaTema.cores.tinta,
                    modifier = Modifier.semantics { heading() },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = pessoa.id
                        escolhida = null
                        viewModel.chamar(id)
                    },
                    modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo),
                ) { Text(TextosChamadaCasa.ENVIAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tinta) }
            },
            dismissButton = {
                TextButton(
                    onClick = { escolhida = null },
                    modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo),
                ) { Text(TextosChamadaCasa.VOLTAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tintaSuave) }
            },
        )
    }

    if (estado.pedeConfirmacaoDeRecorrencia) {
        AlertDialog(
            onDismissRequest = { viewModel.dispensarRecorrencia() },
            containerColor = FrilaTema.cores.superficie,
            title = {
                Text(
                    text = TextosChamadaCasa.J7_TITULO,
                    style = FrilaTipo.nome,
                    color = FrilaTema.cores.tinta,
                    modifier = Modifier.semantics { heading() },
                )
            },
            text = { Text(TextosChamadaCasa.J7_MENSAGEM, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmarRecorrencia() },
                    modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo),
                ) { Text(TextosChamadaCasa.J7_CONFIRMAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tinta) }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dispensarRecorrencia() },
                    modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo),
                ) { Text(TextosChamadaCasa.VOLTAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tintaSuave) }
            },
        )
    }
}
