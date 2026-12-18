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

/**
 * Sem estado conhecido, não compõe a rota protegida antes da conferência; com último estado sem pendência, compõe na hora e reconfere em
 * segundo plano. A tela do documento nunca é escondida. Não interrompe o sincronizador da fila.
 */
@Composable
internal fun conferirDocumentoDaRota(
    ligado: Boolean,
    guarda: GuardaDocumento?,
    nav: NavHostController,
    sessao: ArmazenamentoDeSessao,
    conectividade: StatusConectividade,
): Boolean {
    if (!ligado || guarda == null) return true
    val topo by nav.currentBackStackEntryAsState()
    val rota = topo?.destination?.route
    val identidade = contaDaSessaoParaTelemetria(sessao.obterSessao())
    val precisa = sessao.estaAutenticado() && !GuardaDocumento.dispensa(rota)
    val koin = getKoin()
    val fila = remember(koin) { koin.getOrNull<FilaDeAcoes>() }
    val turnos = remember(koin) { koin.getOrNull<ServicoTurnos>() }
    val conta = remember(koin) { koin.getOrNull<ServicoConta>() }
    val versaoFila = fila?.versao?.collectAsStateWithLifecycle()?.value
    val versaoPresenca = turnos?.versaoPresenca?.collectAsStateWithLifecycle()?.value
    val versaoDocumento = conta?.versaoDocumento?.collectAsStateWithLifecycle()?.value
    var conferida by remember(guarda, identidade) { mutableStateOf<String?>(null) }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    // A conferência que manda a Meus turnos vale lá: repeti-la somaria outra espera inteira com a tela escondida.
    // Só vale se nada do que a provocaria mudou, e é usada uma vez; o temporizador dela continua no destino.
    val contexto = listOf(identidade, conectividade, versaoFila, versaoPresenca, versaoDocumento)
    val herdada = remember(guarda) { arrayOfNulls<Pair<List<Any?>, DecisaoDocumento>>(1) }
    LaunchedEffect(precisa, guarda, topo?.id, identidade, conectividade, versaoFila, versaoPresenca, versaoDocumento, ciclo) {
        if (!precisa || rota == null) return@LaunchedEffect
        val entrada = topo ?: return@LaunchedEffect
        var recebida = herdada[0]?.takeIf { rota == Rotas.MEUS_TURNOS && it.first == contexto }?.second
        herdada[0] = null
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val decisao = recebida?.also { recebida = null }
                    ?: guarda.avaliar(rota, entrada.arguments?.getString("turnoId"))
                if (identidade != contaDaSessaoParaTelemetria(sessao.obterSessao()) || nav.currentBackStackEntry?.id != entrada.id) break
                if (decisao.destino != null && decisao.destino != rota) {
                    if (decisao.destino == Rotas.MEUS_TURNOS) herdada[0] = contexto to decisao.copy(destino = null)
                    nav.navigate(decisao.destino) { popUpTo(entrada.destination.id) { inclusive = true }; launchSingleTop = true }
                    break
                }
                conferida = entrada.id
                val espera = decisao.reavaliarEmMs ?: break
                delay(espera)
            }
        }
    }
    if (sessao.estaAutenticado() && topo == null) return false
    return !precisa || rota == Rotas.DOCUMENTO || conferida == topo?.id || guarda.liberaDeImediato(identidade)
}
