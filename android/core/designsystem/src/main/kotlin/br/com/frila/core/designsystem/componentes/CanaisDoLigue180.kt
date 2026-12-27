package br.com.frila.core.designsystem.componentes

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** Textos e endereço oficiais dos canais alternativos ao telefone do Ligue 180. */
object TextosCanaisDoLigue180 {
    const val ROTULO = "Outros canais do Ligue 180"
    const val ENDERECO = "https://www.gov.br/mulheres/pt-br/ligue180"
    const val SEM_NAVEGADOR =
        "Não encontramos um navegador neste aparelho. O endereço é: www.gov.br/mulheres/pt-br/ligue180"
}

/**
 * Abre a página oficial do Ligue 180 no navegador do aparelho. Devolve `false` quando não há
 * navegador ou o sistema recusa a abertura, sem derrubar a tela.
 */
internal fun abrirCanaisDoLigue180(contexto: Context): Boolean = try {
    contexto.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(TextosCanaisDoLigue180.ENDERECO))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/**
 * Link discreto para os outros canais do Ligue 180 (WhatsApp, Telegram, e-mail e carta de serviços).
 * Acompanha o atalho de ligar 180 na Denúncia e na Ocorrência, sem navegar dentro do app.
 */
@Composable
fun CanaisDoLigue180(
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
) {
    val contexto = LocalContext.current
    LinkFrila(
        texto = TextosCanaisDoLigue180.ROTULO,
        aoClicar = {
            if (!abrirCanaisDoLigue180(contexto)) {
                Toast.makeText(contexto, TextosCanaisDoLigue180.SEM_NAVEGADOR, Toast.LENGTH_LONG).show()
            }
        },
        modifier = modifier,
        habilitado = habilitado,
    )
}
