package br.com.frila.core.rede

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** RNF01: 502/504 (como o 503) são falha transitória do proxy; só GET é refeito, até 3 refeitas. */
class ClienteSupabaseRetryStatusTransitorioTest {

    private fun clienteCom(engine: MockEngine) = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-anonima-de-teste",
        provedorDeToken = ProvedorDeToken { "token-de-sessao-123" },
        engine = engine,
    )

    @ParameterizedTest
    @ValueSource(ints = [502, 503, 504])
    fun `GET com 502, 503 ou 504 e refeito e para na primeira resposta boa`(status: Int) = runTest {
        val tentativas = AtomicInteger(0)
        val engine = MockEngine {
            if (tentativas.incrementAndGet() < 3) {
                respond(content = "", status = HttpStatusCode.fromValue(status))
            } else {
                respond(content = "{}", status = HttpStatusCode.OK)
            }
        }
        val cliente = clienteCom(engine)

        val resposta = cliente.http.get(cliente.urlRpc("vagas_abertas"))

        assertEquals(3, tentativas.get())
        assertEquals(200, resposta.status.value)
    }

    @ParameterizedTest
    @ValueSource(ints = [502, 503, 504])
    fun `GET com 502, 503 ou 504 persistente para depois de 3 refeitas e totaliza 4 tentativas`(status: Int) = runTest {
        val tentativas = AtomicInteger(0)
        val engine = MockEngine {
            tentativas.incrementAndGet()
            respond(content = "", status = HttpStatusCode.fromValue(status))
        }
        val cliente = clienteCom(engine)

        val resposta = runCatching { cliente.http.get(cliente.urlRpc("vagas_abertas")) }.getOrNull()

        assertEquals(4, tentativas.get())
        assertEquals(status, resposta?.status?.value)
    }

    @ParameterizedTest
    @ValueSource(ints = [502, 503, 504])
    fun `POST com 502, 503 ou 504 nunca e refeito`(status: Int) = runTest {
        val tentativas = AtomicInteger(0)
        val engine = MockEngine {
            tentativas.incrementAndGet()
            respond(content = "", status = HttpStatusCode.fromValue(status))
        }
        val cliente = clienteCom(engine)

        cliente.http.post(cliente.urlRpc("candidatar"))

        assertEquals(1, tentativas.get())
    }

    @Test
    fun `GET com 500 nao e refeito`() {
        runTest {
            val tentativas = AtomicInteger(0)
            val engine = MockEngine {
                tentativas.incrementAndGet()
                respond(content = "", status = HttpStatusCode.InternalServerError)
            }
            val cliente = clienteCom(engine)

            cliente.http.get(cliente.urlRpc("vagas_abertas"))

            assertEquals(1, tentativas.get())
        }
    }

    @Test
    fun `POST com excecao de rede e tentado uma vez so`() = runTest {
        val tentativas = AtomicInteger(0)
        val engine = MockEngine {
            tentativas.incrementAndGet()
            throw ConnectTimeoutException("timeout", null)
        }
        val cliente = clienteCom(engine)

        runCatching { cliente.http.post(cliente.urlRpc("candidatar")) }

        assertEquals(1, tentativas.get())
    }

    @Test
    fun `GET com excecao de rede e refeito ate 4 tentativas`() = runTest {
        val tentativas = AtomicInteger(0)
        val engine = MockEngine {
            tentativas.incrementAndGet()
            throw ConnectTimeoutException("timeout", null)
        }
        val cliente = clienteCom(engine)

        runCatching { cliente.http.get(cliente.urlRpc("vagas_abertas")) }

        assertEquals(4, tentativas.get())
    }
}
