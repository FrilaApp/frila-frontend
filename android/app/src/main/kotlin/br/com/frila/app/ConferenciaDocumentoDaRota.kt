package br.com.frila.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.rede.contaDaSessaoParaTelemetria
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import kotlinx.coroutines.delay
import org.koin.compose.getKoin

internal val LocalDocumentoLiberado = staticCompositionLocalOf { true }

/** Não compõe a rota protegida antes da primeira conferência. Não interrompe o sincronizador da fila. */
@Composable
internal fun conferirDocumentoDaRota(
    ligado: Boolean,
    guarda: GuardaDocumento?,
    nav: NavHostController,
    sessao: ArmazenamentoDeSessao,
    conectividade: StatusConectividade,
): Boolean {
    val topo by nav.currentBackStackEntryAsState()
    val rota = topo?.destination?.route
    val identidade = contaDaSessaoParaTelemetria(sessao.obterSessao())
    val precisa = ligado && guarda != null && sessao.estaAutenticado() && !GuardaDocumento.dispensa(rota)
    val koin = getKoin()
    val fila = remember(koin) { koin.getOrNull<FilaDeAcoes>() }
    val turnos = remember(koin) { koin.getOrNull<ServicoTurnos>() }
    val conta = remember(koin) { koin.getOrNull<ServicoConta>() }
    val versaoFila = fila?.versao?.collectAsStateWithLifecycle()?.value
    val versaoPresenca = turnos?.versaoPresenca?.collectAsStateWithLifecycle()?.value
    val versaoDocumento = conta?.versaoDocumento?.collectAsStateWithLifecycle()?.value
    var conferida by remember(guarda, identidade) { mutableStateOf<String?>(null) }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(precisa, guarda, topo?.id, identidade, conectividade, versaoFila, versaoPresenca, versaoDocumento, ciclo) {
        if (!precisa || guarda == null || rota == null) return@LaunchedEffect
        val entrada = topo ?: return@LaunchedEffect
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val decisao = guarda.avaliar(rota, entrada.arguments?.getString("turnoId"))
                if (identidade != contaDaSessaoParaTelemetria(sessao.obterSessao()) || nav.currentBackStackEntry?.id != entrada.id) break
                if (decisao.destino != null) {
                    nav.navigate(decisao.destino) { popUpTo(entrada.destination.id) { inclusive = true }; launchSingleTop = true }
                    break
                }
                conferida = entrada.id
                val espera = decisao.reavaliarEmMs ?: break
                delay(espera)
            }
        }
    }
    if (ligado && guarda != null && sessao.estaAutenticado() && topo == null) return false
    return !precisa || conferida == topo?.id
}
