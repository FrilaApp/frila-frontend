package br.com.frila.feature.suporte

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * Do Android 9 ao 12L, enquanto esta composição existir a janela não vai para a miniatura dos apps recentes, onde o relato ficaria
 * à vista. A única saída nessas versões é `FLAG_SECURE`, que também impede a captura da tela. Ao sair, a janela volta a ser como
 * estava. Do Android 13 em diante a miniatura já está desligada no app inteiro.
 */
@Composable
internal fun ProtegerNosRecentes(sdk: Int = Build.VERSION.SDK_INT) {
    if (sdk >= Build.VERSION_CODES.TIRAMISU) return
    val janela = LocalContext.current.activity()?.window ?: return
    DisposableEffect(janela) {
        val jaProtegida = janela.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        janela.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!jaProtegida) janela.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
