package br.com.frila.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import br.com.frila.core.notificacoes.RegistradorDeDispositivo
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ProvedorSocial
import br.com.frila.core.rede.SegurancaOAuthSocial
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.ArmazenamentoOAuthPendente
import br.com.frila.core.seguranca.ArmazenamentoOAuthPendenteEmMemoria
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import io.mockk.mockk
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric rodando contra SDK 36 exige JDK 21; o projeto e a CI seguem em JDK 17 (paridade com os demais testes do :app).
@Config(sdk = [35], application = Application::class)
class RoteamentoOAuthSocialIntentTest {

    private val escoposDeTrabalho = mutableListOf<CoroutineScope>()

    private fun novoEscopoDeTrabalho(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default).also(escoposDeTrabalho::add)

    @After
    fun depois() {
        runBlocking {
            escoposDeTrabalho.forEach { escopo ->
                escopo.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin()
            }
            escoposDeTrabalho.clear()
        }
        runCatching { stopKoin() }
    }

    private fun fakeJwt(email: String): String {
        val h = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val p = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"11111111-1111-4111-8111-111111111111","email":"$email"}""".toByteArray())
        return "$h.$p.sig"
    }

    private fun extrairParam(url: String, chave: String): String? {
        val rawQuery = URI(url).rawQuery ?: return null
        return rawQuery.split('&').firstNotNullOfOrNull { par ->
            val idx = par.indexOf('=')
            val k = URLDecoder.decode(if (idx >= 0) par.substring(0, idx) else par, Charsets.UTF_8.name())
            if (k == chave && idx >= 0) URLDecoder.decode(par.substring(idx + 1), Charsets.UTF_8.name()) else null
        }
    }

    @Test
    fun `extrairCallbackOAuthSocialDoIntent aceita apenas ACTION_VIEW com scheme, host auth e path callback exatos`() {
        val valido = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=abc123&tx=t1"))
        assertEquals(
            "frila-auth://auth/callback?code=abc123&tx=t1",
            extrairCallbackOAuthSocialDoIntent(valido, permitirCustomSchemeDev = true),
        )

        // Rejeita host errado, path errado, scheme diferente e action diferente
        assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://outro/callback?code=abc&tx=t1")), permitirCustomSchemeDev = true))
        assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/errado?code=abc&tx=t1")), permitirCustomSchemeDev = true))
        assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_VIEW, Uri.parse("frila://vagas/123")), permitirCustomSchemeDev = true))
        assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_MAIN, Uri.parse("frila-auth://auth/callback?code=abc&tx=t1")), permitirCustomSchemeDev = true))
        assertNull(extrairCallbackOAuthSocialDoIntent(null, permitirCustomSchemeDev = true))
    }

    @Test
    fun `fluxo Intent warm start entrega callback ao ViewModel via StateFlow e cold start sem transacao e ignorado com seguranca`() = runBlocking {
        val engine = MockEngine { request ->
            val texto = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            val json = Json.parseToJsonElement(texto).jsonObject
            if (json["fluxo"]?.jsonPrimitive?.content == "iniciar_pkce") {
                val redirectTo = json["redirect_to"]?.jsonPrimitive?.content ?: SegurancaOAuthSocial.URL_CALLBACK
                val url = "https://dev.supabase.co/auth/v1/authorize?provider=google&redirect_to=${java.net.URLEncoder.encode(redirectTo, "UTF-8")}&code_challenge_method=s256"
                respond(
                    content = """{"transacao_id":"33333333-3333-4333-8333-333333333333","url_autorizacao":"$url"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    content = """{"sessao":{"access_token":"${fakeJwt("ana@frila.test")}","refresh_token":"ref-1","token_type":"bearer","expires_in":3600},"provedor":"google","precisa_definir_senha":false}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
        val armazenamento = ArmazenamentoDeSessaoEmMemoria()
        val vm = EntradaComSenhaViewModel(
            servicoAutenticacao = ServicoAutenticacao(ClienteSupabase("https://dev.supabase.co", "anon", engine = engine)),
            armazenamentoDeSessao = armazenamento,
            escopo = novoEscopoDeTrabalho(),
            mostrarLoginSocial = true,
        )
        val canalCallback = MutableStateFlow<String?>(null)

        // 1. Cold start com Intent de callback órfão (sem transação iniciada em memória): ignorado sem autenticar
        val coldIntent = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=orfao-123&tx=antigo"))
        canalCallback.value = extrairCallbackOAuthSocialDoIntent(coldIntent, permitirCustomSchemeDev = true)
        assertNotNull(canalCallback.value)
        assertNull(vm.aoReceberCallbackOAuth(canalCallback.value!!))
        canalCallback.value = null
        assertFalse(vm.estado.value.autenticado)

        // 2. Warm start: inicia login, recebe Intent de retorno via onNewIntent -> StateFlow -> conclui sessão
        var urlAberta: String? = null
        vm.iniciarEntradaSocial(ProvedorSocial.GOOGLE) { urlAberta = it }?.join()
        assertNotNull(urlAberta)
        val tx = extrairParam(extrairParam(urlAberta!!, "redirect_to")!!, "tx")!!

        val warmIntent = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=cod-warm-999&tx=$tx"))
        canalCallback.value = extrairCallbackOAuthSocialDoIntent(warmIntent, permitirCustomSchemeDev = true)
        vm.aoReceberCallbackOAuth(canalCallback.value!!)?.join()
        canalCallback.value = null

        assertTrue(vm.estado.value.autenticado)
        assertEquals("ana@frila.test", armazenamento.obterSessao()?.email)
    }

    @Test
    fun `cold start com transacao valida persistida no armazenamento conclui sessao com sucesso`() = runBlocking {
        val engine = MockEngine { request ->
            val texto = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            val json = Json.parseToJsonElement(texto).jsonObject
            if (json["fluxo"]?.jsonPrimitive?.content == "iniciar_pkce") {
                val redirectTo = json["redirect_to"]?.jsonPrimitive?.content ?: SegurancaOAuthSocial.URL_CALLBACK
                val url = "https://dev.supabase.co/auth/v1/authorize?provider=google&redirect_to=${java.net.URLEncoder.encode(redirectTo, "UTF-8")}&code_challenge_method=s256"
                respond(
                    content = """{"transacao_id":"33333333-3333-4333-8333-333333333333","url_autorizacao":"$url"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    content = """{"sessao":{"access_token":"${fakeJwt("cold@frila.test")}","refresh_token":"ref-cold","token_type":"bearer","expires_in":3600},"provedor":"google","precisa_definir_senha":false}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
        val armazenamentoSessao = ArmazenamentoDeSessaoEmMemoria()
        val armazenamentoOAuth = br.com.frila.core.seguranca.ArmazenamentoOAuthPendenteEmMemoria()
        val servicoAuth = ServicoAutenticacao(ClienteSupabase("https://dev.supabase.co", "anon", engine = engine))

        // Processo anterior: inicia transação e salva em armazenamento privado seguro
        val vmAntes = EntradaComSenhaViewModel(
            servicoAutenticacao = servicoAuth,
            armazenamentoDeSessao = armazenamentoSessao,
            escopo = novoEscopoDeTrabalho(),
            mostrarLoginSocial = true,
            armazenamentoOAuthPendente = armazenamentoOAuth,
        )
        var urlAberta: String? = null
        vmAntes.iniciarEntradaSocial(ProvedorSocial.GOOGLE) { urlAberta = it }?.join()
        assertNotNull(urlAberta)
        val tx = extrairParam(extrairParam(urlAberta!!, "redirect_to")!!, "tx")!!

        // Simula morte de processo: vmAntes é destruído da memória
        // Novo processo / Cold Start da Activity recebe o Intent
        val coldIntent = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=cod-cold-123&tx=$tx"))
        val callbackUrl = extrairCallbackOAuthSocialDoIntent(coldIntent, permitirCustomSchemeDev = true)
        assertNotNull(callbackUrl)

        // Nova instância do ViewModel no novo processo recupera transação persistida e conclui
        val vmNovoProcesso = EntradaComSenhaViewModel(
            servicoAutenticacao = servicoAuth,
            armazenamentoDeSessao = armazenamentoSessao,
            escopo = novoEscopoDeTrabalho(),
            mostrarLoginSocial = true,
            armazenamentoOAuthPendente = armazenamentoOAuth,
        )

        vmNovoProcesso.aoReceberCallbackOAuth(callbackUrl!!)?.join()

        assertTrue(vmNovoProcesso.estado.value.autenticado)
        assertEquals("cold@frila.test", armazenamentoSessao.obterSessao()?.email)
        assertNull(armazenamentoOAuth.obter())
    }

    @Test
    fun `App Link HTTPS aceita frilabr com autoVerify e em Release rejeita custom scheme frila-auth`() = runBlocking {
        val appLink = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/auth/callback?code=abc123&tx=t1"))
        assertEquals(
            "https://frilabr.com/app/auth/callback?code=abc123&tx=t1",
            extrairCallbackOAuthSocialDoIntent(appLink, permitirCustomSchemeDev = false),
        )
        // Em Release (permitirCustomSchemeDev = false), custom scheme frila-auth e rejeitado (P2)
        val customDev = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=abc123&tx=t1"))
        assertNull(extrairCallbackOAuthSocialDoIntent(customDev, permitirCustomSchemeDev = false))
        // Em Debug (permitirCustomSchemeDev = true), custom scheme DEV continua aceito
        assertNotNull(extrairCallbackOAuthSocialDoIntent(customDev, permitirCustomSchemeDev = true))

        // Fluxo completo com urlCallbackOAuth = URL_CALLBACK_APP_LINK e permitirCustomSchemeDev = false
        val servicoAuth = servicoOAuthDeTeste()
        val armazenamentoSessao = ArmazenamentoDeSessaoEmMemoria()
        val vm = EntradaComSenhaViewModel(
            servicoAutenticacao = servicoAuth,
            armazenamentoDeSessao = armazenamentoSessao,
            escopo = novoEscopoDeTrabalho(),
            mostrarLoginSocial = true,
            urlCallbackOAuth = SegurancaOAuthSocial.URL_CALLBACK_APP_LINK,
            permitirCustomSchemeDev = false,
        )

        var urlAberta: String? = null
        vm.iniciarEntradaSocial(ProvedorSocial.GOOGLE) { urlAberta = it }?.join()
        assertNotNull(urlAberta)
        val redirectTo = extrairParam(urlAberta!!, "redirect_to")!!
        assertTrue(redirectTo.startsWith("https://frilabr.com/app/auth/callback?tx="))
        val tx = extrairParam(redirectTo, "tx")!!

        // Custom scheme forjado nao e aceito quando permitirCustomSchemeDev = false
        assertNull(vm.aoReceberCallbackOAuth("frila-auth://auth/callback?code=cod-forjado&tx=$tx"))

        // App Link HTTPS valido conclui o fluxo
        val retorno = extrairCallbackOAuthSocialDoIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/auth/callback?code=cod-al-123&tx=$tx")),
            permitirCustomSchemeDev = false,
        )
        vm.aoReceberCallbackOAuth(retorno!!)?.join()
        assertTrue(vm.estado.value.autenticado)
        assertEquals("applink@frila.test", armazenamentoSessao.obterSessao()?.email)
    }

    private fun servicoOAuthDeTeste(aoRequisitar: () -> Unit = {}): ServicoAutenticacao {
        val engine = MockEngine { request ->
            aoRequisitar()
            val corpo = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val json = Json.parseToJsonElement(corpo).jsonObject
            if (json["fluxo"]?.jsonPrimitive?.content == "iniciar_pkce") {
                respond(
                    content = """{"transacao_id":"tx-applink-1","url_autorizacao":"https://accounts.google.com/o/oauth2/v2/auth?redirect_to=${json["redirect_to"]?.jsonPrimitive?.content}","expira_em":"2099-01-01T00:00:00Z"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    content = """{"sessao":{"access_token":"${fakeJwt("applink@frila.test")}","refresh_token":"ref-al","token_type":"bearer","expires_in":3600},"provedor":"google","precisa_definir_senha":false}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
        val servicoAuth = ServicoAutenticacao(ClienteSupabase("https://supabase.test", "sb_publishable_teste", engine = engine))
        return servicoAuth
    }

    @Test
    fun `opt-in de release liga Google sem habilitar Apple no ViewModel do Koin`() {
        val botoes = botoesSociais(debug = false, optInRelease = true)
        assertTrue(botoes.mostrarGoogle)
        assertFalse(botoes.mostrarApple)
        val aplicacao = koinApplication {
            modules(moduloFeaturesCom(botoes), module {
                single { servicoOAuthDeTeste { error("Não deveria chamar a rede") } }
                single<ArmazenamentoDeSessao> { ArmazenamentoDeSessaoEmMemoria() }
                single<ArmazenamentoOAuthPendente> { ArmazenamentoOAuthPendenteEmMemoria() }
            })
        }
        try {
            val vm = aplicacao.koin.get<EntradaComSenhaViewModel>()
            assertTrue(vm.estado.value.mostrarLoginSocial)
            assertFalse(vm.estado.value.mostrarApple)
            assertNull(vm.iniciarEntradaSocial(ProvedorSocial.APPLE) {})
        } finally {
            aplicacao.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a variante real liga o OAuth conforme o BuildConfig e escolhe o callback do ambiente`() = runBlocking {
        // O job de PR roda sem opt-in. A validação local com opt-in informa a expectativa
        // separadamente para que o teste falhe se o Gradle gerar false por engano.
        val optInEsperado = System.getenv("FRILA_TESTE_LOGIN_SOCIAL_RELEASE_ESPERADO")
            ?.toBooleanStrict() ?: false
        assertEquals(!BuildConfig.DEBUG && optInEsperado, BuildConfig.LOGIN_SOCIAL_RELEASE_ATIVO)
        val habilitado = BuildConfig.DEBUG || optInEsperado

        val sessao = ArmazenamentoDeSessaoEmMemoria()
        val pendencia = ArmazenamentoOAuthPendenteEmMemoria()
        val requisicoes = AtomicInteger()
        val servico = servicoOAuthDeTeste { requisicoes.incrementAndGet() }
        val aplicacao = koinApplication {
            modules(moduloFeatures, module {
                single { servico }
                single<ArmazenamentoDeSessao> { sessao }
                single<ArmazenamentoOAuthPendente> { pendencia }
                single { mockk<RegistradorDeDispositivo>(relaxed = true) }
            })
        }

        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val vm = aplicacao.koin.get<EntradaComSenhaViewModel>()
            assertEquals(habilitado, vm.estado.value.mostrarLoginSocial)
            assertEquals(BuildConfig.DEBUG, vm.estado.value.mostrarApple)
            if (!BuildConfig.DEBUG) {
                assertNull(vm.iniciarEntradaSocial(ProvedorSocial.APPLE) {})
                assertEquals(0, requisicoes.get())
            }

            val appLink = Intent(Intent.ACTION_VIEW, Uri.parse("https://frilabr.com/app/auth/callback?code=fixture&tx=fixture"))
            val custom = Intent(Intent.ACTION_VIEW, Uri.parse("frila-auth://auth/callback?code=fixture&tx=fixture"))
            assertNotNull(extrairCallbackOAuthSocialDoIntent(appLink))
            assertEquals(BuildConfig.DEBUG, extrairCallbackOAuthSocialDoIntent(custom) != null)
            assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_VIEW, Uri.parse("http://frilabr.com/app/auth/callback?code=fixture&tx=fixture"))))

            var urlAberta: String? = null
            val inicio = vm.iniciarEntradaSocial(ProvedorSocial.GOOGLE) { urlAberta = it }
            if (!habilitado) {
                assertNull(inicio)
                assertEquals(0, requisicoes.get())
                assertNull(pendencia.obter())
                assertNull(urlAberta)
                assertFalse(vm.estado.value.autenticado)
                return@runBlocking
            }

            assertNotNull(inicio)
            inicio!!.join()
            val redirect = extrairParam(checkNotNull(urlAberta), "redirect_to")!!
            val callback = if (BuildConfig.DEBUG) "frila-auth://auth/callback" else "https://frilabr.com/app/auth/callback"
            assertTrue(redirect.startsWith("$callback?tx="))
            val tx = extrairParam(redirect, "tx")!!

            if (!BuildConfig.DEBUG) {
                val forjado = "frila-auth://auth/callback?code=cod-forjado&tx=$tx"
                assertNull(extrairCallbackOAuthSocialDoIntent(Intent(Intent.ACTION_VIEW, Uri.parse(forjado))))
                assertNull(vm.aoReceberCallbackOAuth(forjado))
                assertEquals(1, requisicoes.get())
                assertNotNull(pendencia.obter())
            }

            val retorno = Intent(Intent.ACTION_VIEW, Uri.parse("$callback?code=cod-valido&tx=$tx"))
            vm.aoReceberCallbackOAuth(checkNotNull(extrairCallbackOAuthSocialDoIntent(retorno)))?.join()
            assertEquals(2, requisicoes.get())
            assertTrue(vm.estado.value.autenticado)
            assertEquals("applink@frila.test", sessao.obterSessao()?.email)
            assertNull(pendencia.obter())
        } finally {
            aplicacao.close()
            Dispatchers.resetMain()
        }
    }
}
