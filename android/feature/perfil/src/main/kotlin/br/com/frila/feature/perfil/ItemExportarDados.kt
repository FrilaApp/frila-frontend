package br.com.frila.feature.perfil

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.CodigoErroAPI

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
@Composable
fun ItemExportarDados(
    viewModel: ExportarDadosViewModel,
    abrir: (Intent) -> Unit = LocalContext.current::startActivity,
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val contexto = LocalContext.current
    val titulo = stringResource(R.string.exportar_dados_titulo)
    LaunchedEffect(estado.arquivo) {
        val arquivo = estado.arquivo ?: return@LaunchedEffect
        try {
            val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.fileprovider", arquivo)
            abrir(Intent.createChooser(intentDeEnvioDosDados(uri), titulo))
            viewModel.compartilhamentoAberto()
        } catch (_: Exception) {
            viewModel.falhouAoCompartilhar()
        }
    }
    ConteudoItemExportarDados(estado) { viewModel.exportar(contexto.cacheDir) }
}

internal fun intentDeEnvioDosDados(uri: Uri): Intent = Intent(Intent.ACTION_SEND).apply {
    type = "application/json"
    putExtra(Intent.EXTRA_STREAM, uri)
    clipData = ClipData.newRawUri(null, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

@Composable
internal fun ConteudoItemExportarDados(estado: EstadoExportarDados, aoExportar: () -> Unit) {
    val cores = FrilaTema.cores
    val habilitado = !estado.carregando && estado.arquivo == null
    Column(Modifier.fillMaxWidth()) {
        // A mesma margem e os mesmos estilos da `FrilaLinhaDeNavegacao`, sem a seta: aqui o toque gera o arquivo, não abre tela (T53).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = habilitado, role = Role.Button, onClick = aoExportar)
                .heightIn(min = FrilaMetricas.alvoMinimo)
                .padding(horizontal = FrilaEspacamento.bloco, vertical = FrilaEspacamento.item)
                .testTag("perfil-exportar-dados"),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.fio),
        ) {
            Text(
                text = stringResource(R.string.exportar_dados_titulo),
                style = FrilaTipo.rotuloSecundario,
                color = if (habilitado) cores.tinta else cores.tintaSuave,
            )
            Text(stringResource(R.string.exportar_dados_explicacao), style = FrilaTipo.apoio, color = cores.tintaSuave)
        }
        if (estado.carregando) AvisoDoItem(stringResource(R.string.historico_turnos_gerando), LiveRegionMode.Polite)
        estado.erro?.let { erro ->
            val recurso = when (erro) {
                CodigoErroAPI.NAO_AUTENTICADO -> R.string.exportar_dados_sessao_expirada
                CodigoErroAPI.NAO_ENCONTRADO -> R.string.exportar_dados_nao_encontrado
                CodigoErroAPI.SEM_REDE -> R.string.por_que_recebo_vagas_erro_sem_rede
                else -> R.string.exportar_dados_erro
            }
            AvisoDoItem(stringResource(recurso), LiveRegionMode.Assertive)
        }
    }
}

@Composable
private fun AvisoDoItem(texto: String, anuncio: LiveRegionMode) {
    Text(
        text = texto,
        style = FrilaTipo.corpo,
        color = FrilaTema.cores.tinta,
        modifier = Modifier
            .padding(start = FrilaEspacamento.bloco, end = FrilaEspacamento.bloco, bottom = FrilaEspacamento.item)
            .semantics { liveRegion = anuncio },
    )
}
