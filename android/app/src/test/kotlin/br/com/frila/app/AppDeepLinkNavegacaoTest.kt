package br.com.frila.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.navigation.NavDestination
import androidx.navigation.navDeepLink
import br.com.frila.core.notificacoes.EntradaDoAvisoActivity
import br.com.frila.core.rede.MonitorDeConectividade
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppDeepLinkNavegacaoTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val contexto: Application
        get() = RuntimeEnvironment.getApplication()

    @Test
    fun `intent de vaga resolve MainActivity e corresponde ao destino de detalhe`() {
        val intent = intentPara("frila://vagas/v1")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
        assertTrue(destino(Rotas.DETALHE, DeepLinks.DETALHE_VAGA).hasDeepLink(intent.data!!))
    }

    @Test
    fun `intent de meus turnos resolve MainActivity e corresponde ao destino de turnos`() {
        val intent = intentPara("frila://meus_turnos")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
        assertTrue(destino(Rotas.MEUS_TURNOS, DeepLinks.MEUS_TURNOS).hasDeepLink(intent.data!!))
    }

    @Test
    fun `intent de turno do aviso resolve MainActivity e corresponde ao destino do turno com id`() {
        val intent = intentPara("frila://meus_turnos/turno-999")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
        assertTrue(destino(Rotas.TURNO_AVISO, DeepLinks.TURNO_AVISO).hasDeepLink(intent.data!!))
    }

    /** C0-10 (achado L do F-036): sem o host `chamadas` no manifesto, o link do aviso da chamada não chegava ao app. */
    @Test
    fun `intent de chamada recebida resolve MainActivity e corresponde ao destino da chamada`() {
        val intent = intentPara("frila://chamadas/chamada-9")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
        assertTrue(
            destino(RotasChamadaProfissional.RECEBIDA, RotasChamadaProfissional.DEEP_LINK_RECEBIDA)
                .hasDeepLink(intent.data!!),
        )
    }

    /** O toque num push entra pela `EntradaDoAvisoActivity`, não exportada: `frila://aviso` não tem filtro no app. */
    @Test
    fun `frila aviso nao abre o app por filtro, e a entrada do aviso nao e exportada`() {
        val implicito = Intent(Intent.ACTION_VIEW, Uri.parse("frila://aviso?tipo=vaga")).setPackage(contexto.packageName)

        assertNull(implicito.resolveActivity(contexto.packageManager))
        val entrada = contexto.packageManager.getActivityInfo(ComponentName(contexto, EntradaDoAvisoActivity::class.java), 0)
        assertFalse(entrada.exported)
    }

    @Test
    fun `o link do aviso leva o tipo e os ids, e so ele com tipo vira aviso`() {
        assertEquals(
            AvisoDoToque("cancelamento", vagaId = "v1", posicaoId = "p1"),
            avisoDoLink("frila://aviso?tipo=cancelamento&vaga_id=v1&posicao_id=p1"),
        )
        assertNull(avisoDoLink("frila://vagas/v1"))
        assertNull(avisoDoLink("frila://aviso?vaga_id=v1"))
        assertNull(avisoDoLink(null))
    }

    // ---- NUapsI9J: link HTTPS de convite ----

    @Test
    fun `intent https de convite em frilabr com path estrito resolve MainActivity e extrai link canonico`() {
        val token = "A".repeat(64)
        val intent = intentPara("https://frilabr.com/app/convite#$token")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
        assertEquals(
            "https://frilabr.com/app/convite#${token.lowercase()}",
            extrairLinkDeConviteDoIntent(intent, permitirHostDev = false),
        )
    }

    @Test
    fun `intent https de convite dev resolve MainActivity em debug e e recusado fora de debug`() {
        val token = "b".repeat(64)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://frila-web-dev.frilabr.workers.dev/app/convite#$token"))
            .setPackage(contexto.packageName)

        if (BuildConfig.DEBUG) {
            assertEquals(
                ComponentName(contexto, MainActivity::class.java),
                intent.resolveActivity(contexto.packageManager),
            )
        } else {
            assertNull(
                "host DEV não pode resolver MainActivity no manifesto release",
                intent.resolveActivity(contexto.packageManager),
            )
        }
        assertEquals(
            "https://frila-web-dev.frilabr.workers.dev/app/convite#$token",
            extrairLinkDeConviteDoIntent(intent, permitirHostDev = true),
        )
        assertNull(extrairLinkDeConviteDoIntent(intent, permitirHostDev = false))
    }

    @Test
    fun `links de convite invalidos nao passam na extracao nem abrem o app`() {
        val token = "c".repeat(64)
        val externosInvalidos = listOf(
            "https://evil.example/app/convite#$token",
            "https://frilabr.com/app/convite/extra#$token",
            "http://frilabr.com/app/convite#$token",
            "https://frilabr.com/app/outra-rota#$token",
        )
        for (url in externosInvalidos) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(contexto.packageName)
            assertNull("não devia resolver MainActivity: $url", intent.resolveActivity(contexto.packageManager))
            assertNull("não devia extrair link inválido: $url", extrairLinkDeConviteDoIntent(intent, permitirHostDev = true))
        }

        val comQuery = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite?x=1#$token"))
        assertNull(extrairLinkDeConviteDoIntent(comQuery, permitirHostDev = true))

        val fragmentoCurto = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#abc123"))
        assertNull(extrairLinkDeConviteDoIntent(fragmentoCurto, permitirHostDev = true))

        val acaoErrada = Intent(Intent.ACTION_MAIN, Uri.parse("https://frilabr.com/app/convite#$token"))
        assertNull(extrairLinkDeConviteDoIntent(acaoErrada, permitirHostDev = true))
    }

    @Test
    fun `guarda de sessao e perfil para abrir convite por link`() {
        val contratante = PapelDaRaiz.Contratante("casa-1", Rotas.minhasVagas("casa-1"))
        assertTrue(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.MINHAS_VAGAS, autenticado = true))
        assertTrue(podeAbrirConvitePorLink(null, contaContratante = true, padraoAtual = Rotas.CADASTRO_ESTABELECIMENTO, autenticado = true))
        assertFalse(podeAbrirConvitePorLink(PapelDaRaiz.Profissional, contaContratante = false, padraoAtual = Rotas.FEED, autenticado = true))
        assertFalse(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.MINHAS_VAGAS, autenticado = false))
        assertFalse(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.ENTRADA, autenticado = true))
        assertFalse(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.ABERTURA, autenticado = true))
        assertFalse(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.CONTA_SUSPENSA, autenticado = true))
        assertFalse(podeAbrirConvitePorLink(contratante, contaContratante = true, padraoAtual = Rotas.CRIAR_PERFIL, autenticado = true))

        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.ABERTURA, autenticado = true))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.ENTRADA, autenticado = false))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.CODIGO, autenticado = false))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.CODIGO, autenticado = true))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.DEFINIR_SENHA, autenticado = true))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.CONSENTIMENTO_FALHAS, autenticado = true))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.CADASTRO, autenticado = true))
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.DESBLOQUEIO, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.MINHAS_VAGAS, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.FEED, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CONTA_SUSPENSA, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CONTA_EXCLUIDA, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CRIAR_PERFIL, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.EXCLUSAO_DE_CONTA, autenticado = true))
    }

    @Test
    fun `MainActivity preserva pendencia em memoria na recriacao por configuracao e copia apenas extras permitidos`() {
        val token1 = "12".repeat(32)
        val intentInicial = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token1"))
            .setClass(contexto, MainActivity::class.java)
            .putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)
            .putExtra("extra_externo_nao_permitido", "nao_copiar")

        val controller = Robolectric.buildActivity(MainActivity::class.java, intentInicial).setup()
        try {
            rule.waitForIdle()
            val activityAntes = controller.get()
            assertEquals("https://frilabr.com/app/convite#$token1", activityAntes.linkDeConvitePendenteParaTeste())
            // Intent inutilizado, copiando apenas a lista explícita de extras permitidos.
            assertNull(activityAntes.intent.data)
            assertEquals(Intent.ACTION_MAIN, activityAntes.intent.action)
            assertNull(extrairLinkDeConviteDoIntent(activityAntes.intent, permitirHostDev = true))
            assertTrue(activityAntes.intent.getBooleanExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, false))
            assertFalse(activityAntes.intent.hasExtra("extra_externo_nao_permitido"))

            // Recriação por configuração ANTES do consumo: pendência sobrevive em memória no ViewModel da Activity.
            rule.runOnUiThread { controller.recreate() }
            rule.waitForIdle()
            val activityRecriada = controller.get()
            assertEquals("https://frilabr.com/app/convite#$token1", activityRecriada.linkDeConvitePendenteParaTeste())
            assertNull(activityRecriada.intent.data)
        } finally {
            runCatching { controller.pause().stop().destroy() }
            rule.waitForIdle()
        }
    }

    @Test
    fun `MainActivity nao ressuscita token apos consumo ou nova instancia com savedInstanceState`() {
        val token1 = "12".repeat(32)
        val token2 = "34".repeat(32)
        val intentInicial = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token1"))
            .setClass(contexto, MainActivity::class.java)
            .putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)

        val controller = Robolectric.buildActivity(MainActivity::class.java, intentInicial).setup()
        try {
            rule.waitForIdle()
            val activity1 = controller.get()
            assertEquals("https://frilabr.com/app/convite#$token1", activity1.linkDeConvitePendenteParaTeste())

            // onNewIntent também atualiza em memória e inutiliza o Intent imediatamente.
            rule.runOnUiThread {
                controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token2")))
            }
            rule.waitForIdle()
            assertEquals("https://frilabr.com/app/convite#$token2", activity1.linkDeConvitePendenteParaTeste())
            assertNull(activity1.intent.data)

            // Após consumo/descarte/logout, recriação por configuração NUNCA ressuscita o token.
            rule.runOnUiThread { activity1.consumirLinkDeConvite() }
            rule.waitForIdle()
            assertNull(activity1.linkDeConvitePendenteParaTeste())
            rule.runOnUiThread { controller.recreate() }
            rule.waitForIdle()
            assertNull(controller.get().linkDeConvitePendenteParaTeste())
            assertNull(controller.get().intent.data)
        } finally {
            runCatching { controller.pause().stop().destroy() }
            rule.waitForIdle()
        }

        // Sem persistência em Bundle: nova instância restaurada após morte de processo não restaura token do Intent.
        val intentOriginalReentregue = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token1"))
            .setClass(contexto, MainActivity::class.java)
            .putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)
        val controllerNovoProcesso = Robolectric.buildActivity(MainActivity::class.java, intentOriginalReentregue).setup(Bundle())
        try {
            rule.waitForIdle()
            assertNull(controllerNovoProcesso.get().linkDeConvitePendenteParaTeste())
            assertNull(controllerNovoProcesso.get().intent.data)
        } finally {
            runCatching { controllerNovoProcesso.pause().stop().destroy() }
            rule.waitForIdle()
        }
    }

    private fun intentPara(uri: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(contexto.packageName).also {
            assertNotNull(it.resolveActivity(contexto.packageManager))
        }

    private fun destino(rota: String, padrao: String) = NavDestination("composable").apply {
        route = rota
        addDeepLink(navDeepLink { uriPattern = padrao })
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun iniciarKoin() {
            runCatching { stopKoin() }
            startKoin {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> {
                            mockk(relaxed = true) {
                                every { estaAutenticado() } returns false
                                every { isBiometriaAtivada() } returns false
                            }
                        }
                        single<MonitorDeConectividade> { MonitorDeConectividadeFalso() }
                        viewModel {
                            mockk<EntradaViewModel>(relaxed = true) {
                                every { estado } returns MutableStateFlow(EstadoEntrada())
                            }
                        }
                    },
                )
            }
        }

        @JvmStatic
        @AfterClass
        fun encerrarKoin() {
            runCatching { stopKoin() }
        }
    }
}
