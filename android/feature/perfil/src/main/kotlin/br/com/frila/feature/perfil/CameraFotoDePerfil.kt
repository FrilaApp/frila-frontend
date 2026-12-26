package br.com.frila.feature.perfil

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import java.io.File
import java.util.UUID

/**
 * Apoio para captura pela câmera do sistema (`ActivityResultContracts.TakePicture`) via `FileProvider`,
 * sem pedir `android.permission.CAMERA` (cartão `fsidGZJ9`, paridade com `SeletorDeCamera.swift`).
 */
object CameraFotoDePerfil {
    private const val PASTA_CACHE = "camera-foto-perfil"

    data class DestinoTemporario(val arquivo: File, val uri: Uri)

    /** Confere se o aparelho anuncia câmera de sistema disponível. */
    fun disponivel(contexto: Context): Boolean =
        contexto.packageManager?.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) == true

    /** Cria arquivo temporário em `cacheDir/camera-foto-perfil` e devolve a URI do `FileProvider` do app. */
    fun criarDestino(contexto: Context): DestinoTemporario? = runCatching {
        val pasta = File(contexto.cacheDir, PASTA_CACHE).apply { mkdirs() }
        val arquivo = File(pasta, "captura-${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.fileprovider", arquivo)
        DestinoTemporario(arquivo = arquivo, uri = uri)
    }.getOrNull()

    /** Apaga com segurança o arquivo temporário criado para a captura da câmera. */
    fun limparTemporario(destino: DestinoTemporario?) {
        runCatching { destino?.arquivo?.delete() }
    }

    /**
     * Trata o retorno de `TakePicture`: só entrega a URI quando a captura foi confirmada (`sucesso == true`).
     * Ao cancelar (`sucesso == false`), apaga o arquivo temporário e não dispara o fluxo, preservando a foto anterior.
     */
    fun processarResultado(
        sucesso: Boolean,
        destino: DestinoTemporario?,
        aoCapturar: (Uri) -> Unit,
    ) {
        if (sucesso && destino != null) {
            aoCapturar(destino.uri)
        } else {
            limparTemporario(destino)
        }
    }
}

/**
 * Diálogo de escolha entre câmera e galeria (paridade com `SecaoFotoDePerfil.swift:87-95`: "Dicas para a foto").
 */
@Composable
internal fun DialogoOrigemDaFoto(
    aoTirarFoto: () -> Unit,
    aoEscolherDaGaleria: () -> Unit,
    aoCancelar: () -> Unit,
) {
    val cores = FrilaTema.cores
    AlertDialog(
        onDismissRequest = aoCancelar,
        title = {
            Text(
                text = TextosDaFotoDePerfil.AVISO_PREVIO_TITULO,
                style = FrilaTipo.nome,
                color = cores.tinta,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                Text(
                    text = TextosDaFotoDePerfil.AVISO_PREVIO_MENSAGEM,
                    style = FrilaTipo.corpo,
                    color = cores.tinta,
                )
                BotaoPrimario(
                    texto = TextosDaFotoDePerfil.TIRAR_FOTO,
                    aoClicar = {
                        aoCancelar()
                        aoTirarFoto()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("origem-foto-camera"),
                )
                BotaoSecundario(
                    texto = TextosDaFotoDePerfil.ESCOLHER_DA_GALERIA,
                    aoClicar = {
                        aoCancelar()
                        aoEscolherDaGaleria()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("origem-foto-galeria"),
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = aoCancelar) {
                Text(TextosDaFotoDePerfil.CANCELAR, color = cores.tinta)
            }
        },
    )
}
