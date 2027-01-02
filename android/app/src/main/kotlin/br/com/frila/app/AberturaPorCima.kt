package br.com.frila.app

import android.net.Uri
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDeepLinkRequest
import androidx.navigation.NavOptions
import androidx.navigation.navOptions

internal fun NavController.abrirRota(rota: String) = abrirPorCima { navigate(rota, it) }

internal fun NavController.abrirLink(link: Uri) = abrirPorCima { navigate(NavDeepLinkRequest.Builder.fromUri(link).build(), it) }

/**
 * Abre o que um aviso ou um link pede, por cima do que está aberto.
 *
 * A mesma tela com o mesmo id é reaproveitada, para não perder texto, folha nem rolagem. Com outro id, a entrada sai e entra
 * uma nova: os modelos de tela, o que eles guardam e o estado salvo são sempre de um id só.
 */
internal fun NavController.abrirPorCima(abrir: (NavOptions) -> Unit) {
    val antes = currentBackStackEntry
    val idsDeAntes = antes?.idsDaRota()
    abrir(navOptions { launchSingleTop = true })
    val depois = currentBackStackEntry ?: return
    // O `launchSingleTop` reaproveita a entrada (o id dela não muda) e só troca os argumentos.
    if (depois.id == antes?.id && depois.idsDaRota() != idsDeAntes) {
        abrir(navOptions { popUpTo(depois.destination.id) { inclusive = true } })
    }
}

/** Os ids que estão no caminho da rota (`{vagaId}`, `{turnoId}`…). Os argumentos opcionais, depois do `?`, não trocam a tela. */
private fun NavBackStackEntry.idsDaRota(): List<String?> =
    ARGUMENTO_DO_CAMINHO.findAll(destination.route.orEmpty().substringBefore('?'))
        .map { arguments?.getString(it.groupValues[1]) }
        .toList()

private val ARGUMENTO_DO_CAMINHO = Regex("""\{(\w+)\}""")
