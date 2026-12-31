package br.com.frila.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.navigation.NavDestination
import androidx.navigation.navDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import br.com.frila.core.notificacoes.EntradaDoAvisoActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppDeepLinkNavegacaoTest {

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
        val intent = intentPara("https://frila-web-dev.frilabr.workers.dev/app/convite#$token")

        assertEquals(
            ComponentName(contexto, MainActivity::class.java),
            intent.resolveActivity(contexto.packageManager),
        )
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
        assertTrue(deveAguardarAutenticacaoParaConvite(Rotas.DESBLOQUEIO, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.MINHAS_VAGAS, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.FEED, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CONTA_SUSPENSA, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CONTA_EXCLUIDA, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.CRIAR_PERFIL, autenticado = true))
        assertFalse(deveAguardarAutenticacaoParaConvite(Rotas.EXCLUSAO_DE_CONTA, autenticado = true))
    }

    @Test
    fun `MainActivity inutiliza Intent de convite em onCreate e onNewIntent e recriacao nao restaura token`() {
        val token1 = "12".repeat(32)
        val token2 = "34".repeat(32)
        val intentInicial = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token1"))
            .setClass(contexto, MainActivity::class.java)
            .putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)

        val controller1 = Robolectric.buildActivity(MainActivity::class.java, intentInicial).create()
        val activity1 = controller1.get()
        try {
            assertEquals("https://frilabr.com/app/convite#$token1", activity1.linkDeConvitePendenteParaTeste())
            // O Intent da Activity foi inutilizado imediatamente (preservando extras não sensíveis).
            assertNull(activity1.intent.data)
            assertEquals(Intent.ACTION_MAIN, activity1.intent.action)
            assertNull(extrairLinkDeConviteDoIntent(activity1.intent, permitirHostDev = true))
            assertTrue(activity1.intent.getBooleanExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, false))

            // onNewIntent também extrai e inutiliza o Intent sem reter o token no Intent.
            val novoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token2"))
            controller1.newIntent(novoIntent)
            assertEquals("https://frilabr.com/app/convite#$token2", activity1.linkDeConvitePendenteParaTeste())
            assertNull(activity1.intent.data)
            assertEquals(Intent.ACTION_MAIN, activity1.intent.action)
            assertNull(extrairLinkDeConviteDoIntent(activity1.intent, permitirHostDev = true))

            // Simula recriação da Activity (salva instância e recria com o Intent atual da Activity).
            val estadoSalvo = Bundle()
            controller1.saveInstanceState(estadoSalvo)
            val intentAposConsumo = activity1.intent
            controller1.destroy()

            val controller2 = Robolectric.buildActivity(MainActivity::class.java, intentAposConsumo).create(estadoSalvo)
            try {
                assertNull(controller2.get().linkDeConvitePendenteParaTeste())
                assertNull(controller2.get().intent.data)
            } finally {
                controller2.destroy()
            }

            // Mesmo se o sistema reentregasse o Intent original numa recriação com savedInstanceState != null,
            // onCreate não restaura token e inutiliza o Intent.
            val intentOriginalReentregue = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/convite#$token1"))
                .setClass(contexto, MainActivity::class.java)
                .putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)
            val controller3 = Robolectric.buildActivity(MainActivity::class.java, intentOriginalReentregue).create(Bundle())
            try {
                assertNull(controller3.get().linkDeConvitePendenteParaTeste())
                assertNull(controller3.get().intent.data)
            } finally {
                controller3.destroy()
            }
        } finally {
            runCatching { controller1.destroy() }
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
}
