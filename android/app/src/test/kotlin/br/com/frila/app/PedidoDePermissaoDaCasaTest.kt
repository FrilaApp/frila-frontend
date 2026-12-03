package br.com.frila.app

import android.Manifest
import android.app.Application
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Item 249: depois de publicar, a casa é perguntada sobre notificações como no iOS (`FluxoDoContratante.swift:370-376`,
 * `PermissaoDePushModelo.swift:35-53`): só no Android 13+, uma vez por sessão, nunca a quem já concedeu ou recusou.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PedidoDePermissaoDaCasaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val pedidosAoSistema = mutableListOf<String>()
    private var marcadoComoPedido = 0
    private var ajustesAbertos = 0
    private var respostaDoSistema = false
    private var justificativaAposPedir = false

    @Before
    fun zerar() {
        SessaoDoPedidoDaCasa.resetarParaTestes()
    }

    @After
    fun limpar() {
        SessaoDoPedidoDaCasa.resetarParaTestes()
    }

    private fun montar(
        versao: Int = 33,
        concedida: Boolean = false,
        recusouAntes: Boolean = false,
        jaPediu: Boolean = false,
    ) {
        val registro = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                assertTrue(contract is ActivityResultContracts.RequestPermission)
                pedidosAoSistema += input as String
                dispatchResult(requestCode, respostaDoSistema)
            }
        }
        val dono = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registro
        }
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides dono) {
                PedidoDePermissaoDaCasa(
                    versaoDoSistema = versao,
                    concedida = { concedida },
                    recusouAntes = { if (pedidosAoSistema.isEmpty()) recusouAntes else justificativaAposPedir },
                    jaPediuAoSistema = { jaPediu },
                    marcarPediuAoSistema = { marcadoComoPedido++ },
                    abrirAjustes = { ajustesAbertos++ },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun dialogos() = rule.onAllNodesWithTag(TextosPermissaoDaCasa.TAG_DIALOGO).fetchSemanticsNodes().size

    @Test
    fun `no Android 13 pergunta depois de publicar e Ativar faz o pedido do sistema`() {
        montar(versao = 33)

        assertEquals(1, dialogos())
        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), pedidosAoSistema)
        assertEquals(1, marcadoComoPedido)
        assertEquals(0, dialogos())
    }

    private fun avisos() = rule.onAllNodesWithTag(TextosPermissaoDaCasa.TAG_AVISO_AJUSTES).fetchSemanticsNodes().size

    @Test
    fun `negado sem justificativa mostra o aviso com Abrir Ajustes e nada abre sozinho`() {
        justificativaAposPedir = false
        montar(versao = 33)

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        assertEquals(1, avisos())
        assertEquals(0, ajustesAbertos)
        assertEquals(0, dialogos())
    }

    @Test
    fun `tocar Abrir Ajustes no aviso abre os ajustes de notificacao`() {
        justificativaAposPedir = false
        montar(versao = 33)
        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ABRIR_AJUSTES).performClick()
        rule.waitForIdle()

        assertEquals(1, ajustesAbertos)
        assertEquals(0, avisos())
    }

    @Test
    fun `quem so dispensa o aviso nao vai aos ajustes`() {
        justificativaAposPedir = false
        montar(versao = 33)
        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_AVISO_AGORA_NAO).performClick()
        rule.waitForIdle()

        assertEquals(0, ajustesAbertos)
        assertEquals(0, avisos())
    }

    @Test
    fun `negado com justificativa (a pessoa acabou de recusar) nao mostra o aviso`() {
        justificativaAposPedir = true
        montar(versao = 33)

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        assertEquals(0, avisos())
        assertEquals(0, ajustesAbertos)
        assertEquals(0, dialogos())
    }

    @Test
    fun `concedido no pedido nao abre os ajustes`() {
        respostaDoSistema = true
        montar(versao = 33)

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_ATIVAR).performClick()
        rule.waitForIdle()

        assertEquals(0, ajustesAbertos)
        assertEquals(0, avisos())
    }

    @Test
    fun `Agora nao fecha sem pedir ao sistema`() {
        montar(versao = 33)

        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_AGORA_NAO).performClick()
        rule.waitForIdle()

        assertEquals(emptyList<String>(), pedidosAoSistema)
        assertEquals(0, marcadoComoPedido)
        assertEquals(0, dialogos())
    }

    @Test
    fun `no Android 12 ou antes nao pergunta`() {
        montar(versao = 32)

        assertEquals(0, dialogos())
    }

    @Test
    fun `quem ja concedeu nao e perguntado de novo`() {
        montar(concedida = true)

        assertEquals(0, dialogos())
    }

    @Test
    fun `quem recusou o pedido do sistema nao e perguntado de novo`() {
        montar(recusouAntes = true)

        assertEquals(0, dialogos())
    }

    @Test
    fun `quem ja foi perguntado pela casa nao e perguntado de novo`() {
        montar(jaPediu = true)

        assertEquals(0, dialogos())
    }

    @Test
    fun `depois de mostrada nao volta na mesma sessao`() {
        montar(versao = 33)
        rule.onNodeWithTag(TextosPermissaoDaCasa.TAG_AGORA_NAO).performClick()
        rule.waitForIdle()

        assertEquals(true, SessaoDoPedidoDaCasa.jaMostrada)
        assertEquals(
            false,
            devePedirNotificacoesDaCasa(33, concedida = false, jaMostradaNaSessao = true, jaPediuAoSistema = false, recusouAntes = false),
        )
    }

    @Test
    fun `a intencao dos ajustes e a de notificacoes do app com o pacote no extra`() {
        val intencao = intencaoDosAjustesDeNotificacao("br.com.frila.teste")

        assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS, intencao.action)
        assertEquals("br.com.frila.teste", intencao.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun `os textos sao os do iOS`() {
        // iOS TextosDoPush.swift:11, :31, :47, :48, :49, :13, :14
        assertEquals("Ative as notificações", TextosPermissaoDaCasa.TITULO)
        assertEquals(
            "É pela notificação que você fica sabendo quando alguém aceita a sua vaga e quando a pessoa chega para o turno.",
            TextosPermissaoDaCasa.MENSAGEM,
        )
        assertEquals(
            listOf(
                "Confirmação de quem vai trabalhar",
                "Check-in, atraso e vaga que ainda está sem ninguém",
                "Aviso quando alguém cancela",
            ),
            TextosPermissaoDaCasa.ITENS,
        )
        assertEquals("Ativar notificações", TextosPermissaoDaCasa.ATIVAR)
        assertEquals("Agora não", TextosPermissaoDaCasa.AGORA_NAO)
        // iOS TextosDoPush.swift:65 (Aviso.negada, contratante) e :57 (Aviso.abrirAjustes)
        assertEquals(
            "As notificações estão desativadas. Você não recebe o aviso de quem aceitou a vaga, de check-in nem de atraso.",
            TextosPermissaoDaCasa.AVISO_DESATIVADAS,
        )
        assertEquals("Abrir Ajustes", TextosPermissaoDaCasa.ABRIR_AJUSTES)
    }
}
