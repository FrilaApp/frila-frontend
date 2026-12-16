package br.com.frila.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import br.com.frila.core.designsystem.tema.FrilaMetricas

/**
 * Os textos da explicação que a casa vê depois de publicar, os do iOS (`TextosDoPush.swift`, versão do contratante). No iOS
 * estão marcados como provisórios (sem texto aprovado). O rodapé do iOS fala em "Ajustes do iPhone" e não foi trazido.
 */
internal object TextosPermissaoDaCasa {
    const val TITULO = "Ative as notificações"
    const val MENSAGEM =
        "É pela notificação que você fica sabendo quando alguém aceita a sua vaga e quando a pessoa chega para o turno."
    val ITENS = listOf(
        "Confirmação de quem vai trabalhar",
        "Check-in, atraso e vaga que ainda está sem ninguém",
        "Aviso quando alguém cancela",
    )
    const val ATIVAR = "Ativar notificações"

    /** iOS `TextosDoPush.swift:65` (`Aviso.negada`, contratante) e `:57` (`Aviso.abrirAjustes`); os dois valem sem mudança no Android. */
    const val AVISO_DESATIVADAS =
        "As notificações estão desativadas. Você não recebe o aviso de quem aceitou a vaga, de check-in nem de atraso."
    const val ABRIR_AJUSTES = "Abrir Ajustes"
    const val AGORA_NAO = "Agora não"

    const val TAG_DIALOGO = "dialogo-permissao-casa"
    const val TAG_ATIVAR = "permissao-casa-ativar"
    const val TAG_AGORA_NAO = "permissao-casa-agora-nao"
    const val TAG_AVISO_AJUSTES = "permissao-casa-aviso-ajustes"
    const val TAG_ABRIR_AJUSTES = "permissao-casa-abrir-ajustes"
    const val TAG_AVISO_AGORA_NAO = "permissao-casa-aviso-agora-nao"
}

/**
 * Quando a casa é perguntada (`PermissaoDePushModelo.oferecer`, iOS): só no Android 13+ (antes não há permissão a pedir), só se
 * as notificações ainda não estão concedidas, no máximo uma vez por sessão e nunca a quem já recusou o pedido do sistema. O
 * Android não diz "negada" como o iOS: a recusa é lida pelo que o app guardou (`jaPediuAoSistema`) e pelo sistema
 * (`recusouAntes`, a justificativa de permissão, que só vale depois de uma recusa).
 */
internal fun devePedirNotificacoesDaCasa(
    versaoDoSistema: Int,
    concedida: Boolean,
    jaMostradaNaSessao: Boolean,
    jaPediuAoSistema: Boolean,
    recusouAntes: Boolean,
): Boolean = versaoDoSistema >= Build.VERSION_CODES.TIRAMISU &&
    !concedida && !jaMostradaNaSessao && !jaPediuAoSistema && !recusouAntes

/** A explicação aparece no máximo uma vez por sessão do app, como no iOS (`jaMostradaNaSessao`). */
internal object SessaoDoPedidoDaCasa {
    @Volatile
    var jaMostrada: Boolean = false

    fun resetarParaTestes() {
        jaMostrada = false
    }
}

/** A intenção que abre os ajustes de notificação do app (o pacote no extra é o que leva à tela do Frila, não à lista geral). */
internal fun intencaoDosAjustesDeNotificacao(pacote: String): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pacote)

private const val PREFERENCIAS = "frila_pedido_notificacao_casa"
private const val CHAVE_PEDIU_AO_SISTEMA = "pediu_ao_sistema"

private fun Context.atividade(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.atividade()
    else -> null
}

/**
 * A explicação das notificações para a casa, no momento em que a vaga foi publicada (iOS: `FluxoDoContratante.swift:370-376`).
 * "Ativar notificações" faz o pedido do sistema; "Agora não" só fecha. Quando [devePedirNotificacoesDaCasa] diz que não, não
 * mostra nada. Os parâmetros com padrão existem para o teste.
 */
@Composable
internal fun PedidoDePermissaoDaCasa(
    versaoDoSistema: Int = Build.VERSION.SDK_INT,
    concedida: (Context) -> Boolean = { ctx ->
        versaoDoSistema < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    },
    recusouAntes: (Context) -> Boolean = { ctx ->
        ctx.atividade()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS) } ?: false
    },
    jaPediuAoSistema: (Context) -> Boolean = { ctx ->
        ctx.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE).getBoolean(CHAVE_PEDIU_AO_SISTEMA, false)
    },
    marcarPediuAoSistema: (Context) -> Unit = { ctx ->
        ctx.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE).edit().putBoolean(CHAVE_PEDIU_AO_SISTEMA, true).apply()
    },
    /** Os ajustes de notificação do Frila (a mesma intenção de `TelaPerfil`, "Configurações de notificação do sistema"). */
    abrirAjustes: (Context) -> Unit = { ctx -> ctx.startActivity(intencaoDosAjustesDeNotificacao(ctx.packageName)) },
    aoTerminar: () -> Unit = {},
) {
    val contexto = LocalContext.current
    var visivel by remember { mutableStateOf(false) }
    var avisoDosAjustes by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val deve = devePedirNotificacoesDaCasa(
            versaoDoSistema = versaoDoSistema,
            concedida = concedida(contexto),
            jaMostradaNaSessao = SessaoDoPedidoDaCasa.jaMostrada,
            jaPediuAoSistema = jaPediuAoSistema(contexto),
            recusouAntes = recusouAntes(contexto),
        )
        if (deve) {
            SessaoDoPedidoDaCasa.jaMostrada = true
            visivel = true
        }
    }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { concedida ->
        // Negada e sem justificativa: o sistema negou sem perguntar (recusa de vez, de fora deste fluxo) OU a pessoa só dispensou o
        // diálogo na primeira vez (a doc do Android: dispensar "não muda o estado" e a justificativa segue `false`). Os dois casos
        // são indistinguíveis aqui, então nada abre sozinho: aparece o aviso com "Abrir Ajustes" (iOS, negado: `PermissaoDePushModelo`
        // oferece "Abrir Ajustes") e quem só dispensou ignora. Quem acabou de recusar tem a justificativa `true` e não vê o aviso.
        if (!concedida && !recusouAntes(contexto)) avisoDosAjustes = true
        aoTerminar()
    }
    if (avisoDosAjustes) {
        AlertDialog(
            onDismissRequest = { avisoDosAjustes = false },
            modifier = Modifier.testTag(TextosPermissaoDaCasa.TAG_AVISO_AJUSTES),
            text = { Text(text = TextosPermissaoDaCasa.AVISO_DESATIVADAS, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(
                    onClick = {
                        avisoDosAjustes = false
                        abrirAjustes(contexto)
                    },
                    modifier = Modifier
                        .testTag(TextosPermissaoDaCasa.TAG_ABRIR_AJUSTES)
                        .sizeIn(minWidth = FrilaMetricas.alvoMinimo, minHeight = FrilaMetricas.alvoMinimo),
                ) { Text(TextosPermissaoDaCasa.ABRIR_AJUSTES) }
            },
            dismissButton = {
                TextButton(
                    onClick = { avisoDosAjustes = false },
                    modifier = Modifier
                        .testTag(TextosPermissaoDaCasa.TAG_AVISO_AGORA_NAO)
                        .sizeIn(minWidth = FrilaMetricas.alvoMinimo, minHeight = FrilaMetricas.alvoMinimo),
                ) { Text(TextosPermissaoDaCasa.AGORA_NAO, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            },
        )
    }
    if (!visivel) return

    AlertDialog(
        onDismissRequest = {
            visivel = false
            aoTerminar()
        },
        modifier = Modifier.testTag(TextosPermissaoDaCasa.TAG_DIALOGO),
        title = {
            Text(
                text = TextosPermissaoDaCasa.TITULO,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column {
                Text(text = TextosPermissaoDaCasa.MENSAGEM, style = MaterialTheme.typography.bodyMedium)
                TextosPermissaoDaCasa.ITENS.forEach { item ->
                    Text(text = "• $item", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    visivel = false
                    marcarPediuAoSistema(contexto)
                    pedir.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                modifier = Modifier
                    .testTag(TextosPermissaoDaCasa.TAG_ATIVAR)
                    .sizeIn(minWidth = FrilaMetricas.alvoMinimo, minHeight = FrilaMetricas.alvoMinimo),
            ) { Text(TextosPermissaoDaCasa.ATIVAR) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    visivel = false
                    aoTerminar()
                },
                modifier = Modifier
                    .testTag(TextosPermissaoDaCasa.TAG_AGORA_NAO)
                    .sizeIn(minWidth = FrilaMetricas.alvoMinimo, minHeight = FrilaMetricas.alvoMinimo),
            ) { Text(TextosPermissaoDaCasa.AGORA_NAO, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        },
    )
}
