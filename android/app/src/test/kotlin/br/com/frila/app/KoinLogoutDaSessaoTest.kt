package br.com.frila.app

import br.com.frila.app.seguranca.CoordenadorDeLogout
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.perfil.PerfilViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class KoinLogoutDaSessaoTest {
    private val sessaoQueSaiu = Sessao("acesso-sintetico", "renovacao-sintetica", "bearer", 3600)

    @Test
    fun `Sair limpa a sessao e pede ao Auth para revogar apenas a sessao que saiu`() = runBlocking {
        val logout = CompletableDeferred<Pedido>()
        val gestao = GestorClienteKtor {
            ClienteSupabase(
                baseUrl = "https://auth.invalid",
                apiKey = "chave-publica-sintetica",
                engine = MockEngine { request ->
                    if (request.url.encodedPath == "/auth/v1/logout") {
                        logout.complete(
                            Pedido(
                                request.method,
                                request.url.parameters["scope"],
                                request.headers[HttpHeaders.Authorization],
                                request.headers["apikey"],
                            ),
                        )
                    }
                    respond("", HttpStatusCode.NoContent)
                },
            )
        }
        val app = koinApplication {
            modules(
                moduloSeguranca, moduloRede, moduloNotificacoes, moduloFeatures,
                module {
                    single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
                    single { gestao }
                },
            )
        }
        try {
            val sessao = app.koin.get<ArmazenamentoDeSessao>()
            sessao.salvarSessao(sessaoQueSaiu)
            app.koin.get<PerfilViewModel>().aoDeslogar()

            assertNull(sessao.obterSessao(), "a saída local não espera o servidor")
            val pedido = withTimeoutOrNull(5_000) { logout.await() }
            assertNotNull(pedido, "Sair deve pedir revogação ao Auth")
            assertEquals(Pedido(HttpMethod.Post, "local", "Bearer acesso-sintetico", "chave-publica-sintetica"), pedido)
        } finally {
            app.close()
            gestao.close()
        }
    }

    @Test
    fun `offline limpa tokens e biometria e nao envia logout quando a rede volta`() = runBlocking {
        val monitor = MonitorDeConectividadeFalso(StatusConectividade.SEM_CONEXAO)
        val pedidos = mutableListOf<String>()
        val falhas = mutableListOf<String>()
        val armazenamento = ArmazenamentoDeSessaoEmMemoria().apply {
            salvarSessao(sessaoQueSaiu)
            definirBiometriaAtivada(true)
        }
        val trabalhoRemoto = SupervisorJob()
        val escopo = CoroutineScope(trabalhoRemoto + Dispatchers.Default)
        val gestao = GestorClienteKtor {
            ClienteSupabase(
                baseUrl = "https://auth.invalid",
                apiKey = "chave-publica-sintetica",
                armazenamentoDeSessao = armazenamento,
                monitorDeConectividade = monitor,
                engine = MockEngine { request ->
                    pedidos += request.url.encodedPath
                    respond("", HttpStatusCode.NoContent)
                },
            )
        }
        try {
            val coordenador = CoordenadorDeLogout(
                armazenamento, gestorClienteKtor = gestao, escopoDaRemocao = escopo, registrarFalha = { falhas += it },
            )
            coordenador.sairDaConta()
            assertNull(armazenamento.obterSessao())
            assertFalse(armazenamento.isBiometriaAtivada())

            withTimeout(5_000) { trabalhoRemoto.children.toList().joinAll() }
            assertEquals(listOf("logout no Auth falhou: ErroDaApi"), falhas)
            monitor.definirStatus(StatusConectividade.CONECTADO)
            coordenador.sairDaConta() // Sem sessão, inclusive num novo toque, não há pedido para repetir.
            assertTrue(trabalhoRemoto.children.none())
            assertTrue(pedidos.isEmpty())
        } finally {
            escopo.cancel()
            gestao.close()
        }
    }

    @Test
    fun `401 do Auth nao repete nem renova a sessao de quem entrou depois`() = runBlocking {
        val pedidos = mutableListOf<Pair<String, String?>>()
        val chegouAoAuth = CompletableDeferred<Unit>()
        val liberarResposta = CompletableDeferred<Unit>()
        val falhas = mutableListOf<String>()
        val nova = sessaoQueSaiu.copy(accessToken = "acesso-novo-sintetico", refreshToken = "renovacao-nova-sintetica")
        val armazenamento = ArmazenamentoDeSessaoEmMemoria().apply { salvarSessao(sessaoQueSaiu) }
        val trabalhoRemoto = SupervisorJob()
        val escopo = CoroutineScope(trabalhoRemoto + Dispatchers.Default)
        val gestao = GestorClienteKtor {
            ClienteSupabase(
                baseUrl = "https://auth.invalid",
                apiKey = "chave-publica-sintetica",
                armazenamentoDeSessao = armazenamento,
                engine = MockEngine { request ->
                    pedidos += request.url.encodedPath to request.headers[HttpHeaders.Authorization]
                    chegouAoAuth.complete(Unit)
                    liberarResposta.await()
                    respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Bearer"))
                },
            )
        }
        try {
            val coordenador = CoordenadorDeLogout(
                armazenamento, gestorClienteKtor = gestao, escopoDaRemocao = escopo, registrarFalha = { falhas += it },
            )
            coordenador.sairDaConta()
            assertNull(armazenamento.obterSessao())
            withTimeout(5_000) { chegouAoAuth.await() }
            armazenamento.salvarSessao(nova)
            liberarResposta.complete(Unit)
            withTimeout(5_000) { trabalhoRemoto.children.toList().joinAll() }

            assertEquals(listOf("/auth/v1/logout" to "Bearer acesso-sintetico"), pedidos)
            assertEquals(nova, armazenamento.obterSessao())
            assertEquals(listOf("logout no Auth respondeu HTTP 401"), falhas)
        } finally {
            escopo.cancel()
            gestao.close()
        }
    }

    private data class Pedido(
        val metodo: HttpMethod,
        val escopo: String?,
        val autorizacao: String?,
        val apikey: String?,
    )
}
