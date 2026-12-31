package br.com.frila.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.FragmentActivity
import br.com.frila.app.desempenho.MedidorDeColdStart
import br.com.frila.core.designsystem.abertura.AberturaAnimada
import br.com.frila.core.designsystem.abertura.aquecerAberturaAnimada
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.SegurancaOAuthSocial
import br.com.frila.core.notificacoes.CaixaDoAvisoDoToque
import br.com.frila.core.notificacoes.RegistradorDeDispositivo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.koin.core.context.GlobalContext

internal fun extrairCallbackOAuthSocialDoIntent(
    intent: Intent?,
    permitirCustomSchemeDev: Boolean = BuildConfig.DEBUG,
): String? {
    if (intent?.action != Intent.ACTION_VIEW) return null
    val uri = intent.dataString ?: return null
    return uri.takeIf {
        SegurancaOAuthSocial.ehCallbackOAuthSocial(it, permitirCustomSchemeDev = permitirCustomSchemeDev)
    }
}

/** Abre o login social no navegador; `false` quando o aparelho não tem navegador (a [AppNavegacao] avisa). */
internal fun abrirNavegadorLoginSocial(contexto: Context, url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    return abrirExterno(contexto, intent)
}

/**
 * Retém o link de convite pendente SOMENTE em memória no escopo da `MainActivity` durante a sessão
 * atual (sobrevive a recriação por mudança de configuração antes do consumo, sem persistir token em
 * `Bundle`/disco e sem ressuscitar após consumo, descarte ou logout).
 */
internal class EstadoDeConviteDaActivity : ViewModel() {
    val linkDeConvite = MutableStateFlow<String?>(null)
}

/** `FragmentActivity` (não `ComponentActivity`) porque `BiometricPrompt` exige um host com `FragmentManager` (RN15). */
class MainActivity : FragmentActivity() {
    private val callbackOAuthSocial = MutableStateFlow<String?>(null)
    private val linkComAppAberto = MutableStateFlow<Uri?>(null)
    private val estadoDeConvite: EstadoDeConviteDaActivity by lazy {
        ViewModelProvider(this)[EstadoDeConviteDaActivity::class.java]
    }

    internal fun linkDeConvitePendenteParaTeste(): String? = estadoDeConvite.linkDeConvite.value

    internal fun consumirLinkDeConvite() {
        estadoDeConvite.linkDeConvite.value = null
        inutilizarIntentDeConvite(intent)?.let(::setIntent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val callback = extrairCallbackOAuthSocialDoIntent(intent)
        val convite = if (callback == null) extrairLinkDeConviteDoIntent(intent) else null
        setIntent(inutilizarIntentDeConvite(intent) ?: intent)
        if (callback != null) {
            callbackOAuthSocial.value = callback
        } else if (convite != null) {
            estadoDeConvite.linkDeConvite.value = convite
        } else if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.takeIf { it.scheme == "frila" }?.let { linkComAppAberto.value = it }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val callbackInicial = extrairCallbackOAuthSocialDoIntent(intent)
        if (callbackInicial != null) {
            callbackOAuthSocial.value = callbackInicial
        } else if (savedInstanceState == null) {
            extrairLinkDeConviteDoIntent(intent)?.let {
                estadoDeConvite.linkDeConvite.value = it
                inutilizarIntentDeConvite(intent)?.let(::setIntent)
            }
        } else {
            inutilizarIntentDeConvite(intent)?.let(::setIntent)
        }
        // O app desenha de borda a borda em todas as versões (no Android 15+ já é obrigatório): as telas recuam para as
        // barras do sistema e o rodapé ancorado sobe com o teclado. Sem isto, no Android 14 ou menos o teclado cobria o botão.
        enableEdgeToEdge()
        // Sem miniatura da tela no seletor de apps (Android 13+; abaixo disso, nada: ver CortinaDosRecentes).
        esconderMiniaturaNosRecentes(this)
        // A abertura animada toca só na abertura a frio do processo (ver PoliticaDaAbertura) e cobre o app SEM segurá-lo:
        // a configuração do app, o registro do push e a primeira tela carregam por baixo desde o primeiro quadro.
        val inicioDaActivity = SystemClock.elapsedRealtime()
        val tocarAbertura = PoliticaDaAbertura().deveTocar(intent, primeiraCriacao = savedInstanceState == null)
        val tempoCongelado = PoliticaDaAbertura.tempoCongelado(intent, BuildConfig.DEBUG)
        val aberturaCobrindo = AtomicBoolean(tocarAbertura)
        if (tocarAbertura) aquecerAberturaAnimada()
        val preferenciasAparencia = GlobalContext.getOrNull()?.getOrNull<PreferenciasAparencia>()
        val avisosDoToque = CaixaDoAvisoDoToque.link.map(::avisoDoLink).stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        setContent {
            TemaDoAparelho(preferenciasAparencia?.temaEscuro ?: remember { flowOf(false) }) {
                val cliente = remember {
                    try {
                        GlobalContext.getOrNull()?.getOrNull<ClienteSupabase>()
                    } catch (_: Exception) {
                        null
                    }
                }
                var verificando by remember { mutableStateOf(cliente != null) }
                var estadoConfig by remember { mutableStateOf(EstadoDaConfiguracaoDoApp()) }

                LaunchedEffect(cliente) {
                    if (cliente != null) {
                        val cache = CacheDeConfiguracaoDoAppPreferencias(applicationContext)
                        carregarConfiguracaoNaAbertura(
                            cache = cache,
                            versaoApp = BuildConfig.VERSION_NAME,
                            aoAplicar = { estadoConfig = it },
                            aoLiberarAbertura = { verificando = false },
                            aoTerminarAbertura = {
                                registrarAbertura("configuração do app resolvida", inicioDaActivity, aberturaCobrindo.get())
                            },
                            esperarAppNaTela = { lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) } },
                        ) { consultarConfiguracaoDoApp(cliente) }
                    } else {
                        verificando = false
                    }
                }

                LaunchedEffect(Unit) {
                    // C0-10: ao abrir com sessão, registra o aparelho para o push (com versao_app), sem esperar. Sem sessão, o
                    // registrador não chama; sem token (sem Firebase ou sem rede), nada sai. Falha nunca trava a abertura.
                    try {
                        GlobalContext.getOrNull()?.getOrNull<RegistradorDeDispositivo>()?.registrarEmSegundoPlano()
                    } catch (cancelado: CancellationException) {
                        throw cancelado
                    } catch (_: Exception) {
                    }
                }

                AberturaAnimada(
                    ligada = tocarAbertura,
                    tempoCongelado = tempoCongelado,
                    aoTerminar = {
                        aberturaCobrindo.set(false)
                        registrarAbertura("abertura saiu de cena", inicioDaActivity, cobrindo = false)
                    },
                ) {
                    PortaoDeAtualizacaoDaLoja(
                        versaoAtual = BuildConfig.VERSION_NAME,
                        versaoMinima = estadoConfig.versaoMinima,
                        verificando = verificando,
                        mensagem = estadoConfig.mensagemBloqueio,
                        pacote = packageName,
                        contexto = this@MainActivity,
                    ) {
                        AppNavegacao(
                            perfilRicoHabilitado = estadoConfig.perfilRico,
                            fotoDePerfilHabilitada = estadoConfig.fotoDePerfil,
                            chamadaDiretaHabilitada = estadoConfig.chamadaDireta,
                            buscaProfissionaisHabilitada = estadoConfig.buscaProfissionais,
                            checkinPorCodigoHabilitado = estadoConfig.checkinPorCodigo,
                            reenviarOtpEmSegundos = estadoConfig.reenviarOtpEmSegundos,
                            callbackOAuthSocial = callbackOAuthSocial,
                            aoConsumirCallbackOAuthSocial = { callbackOAuthSocial.value = null },
                            aoAbrirLoginSocial = { url -> abrirNavegadorLoginSocial(this@MainActivity, url) },
                            // O toque num push chega pela entrada não exportada, nunca pelo Intent desta activity.
                            avisoDoToque = avisosDoToque,
                            aoConsumirAvisoDoToque = CaixaDoAvisoDoToque::consumir,
                            linkComAppAberto = linkComAppAberto,
                            aoConsumirLinkComAppAberto = { linkComAppAberto.value = null },
                            linkDeConvite = estadoDeConvite.linkDeConvite,
                            aoConsumirLinkDeConvite = ::consumirLinkDeConvite,
                            aoPronto = {
                                MedidorDeColdStart.marcarInterfacePronta(this@MainActivity)
                                registrarAbertura("interface do app pronta", inicioDaActivity, aberturaCobrindo.get())
                            },
                        )
                    }
                }
            }
        }
        // Observa o primeiro quadro real via doOnPreDraw (TTID), em vez de agendamento arbitrário na fila de mensagens (decorView.post)
        window.decorView.doOnPreDraw {
            MedidorDeColdStart.marcarPrimeiroQuadro()
        }
    }
}
