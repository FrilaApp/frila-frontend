package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** `concluirLoginSocialIdToken`: valida o id_token e o nonce antes da rede e manda fluxo e plataforma fixos. */
class ServicoAutenticacaoIdTokenSocialTest {

    private val tokenValido = "abcdefghijklmnop"
    private val nonceValido = "0123456789abcdef"

    private fun servicoCom(engine: MockEngine) = ServicoAutenticacao(
        ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
    )

    private suspend fun recusa(idToken: String, nonce: String): Pair<ErroDaApi?, Int> {
        val chamadas = AtomicInteger(0)
        val engine = MockEngine {
            chamadas.incrementAndGet()
            respond(content = "{}", status = HttpStatusCode.OK)
        }
        val erro = runCatching { servicoCom(engine).concluirLoginSocialIdToken(ProvedorSocial.GOOGLE, idToken, nonce) }
            .exceptionOrNull() as? ErroDaApi
        return erro to chamadas.get()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "curto", "abcdefghijklmno", "   abcdefghijklmno   "])
    fun `id_token com menos de 16 caracteres apos aparar e recusado sem chamar a rede`(idToken: String) = runTest {
        val (erro, chamadas) = recusa(idToken, nonceValido)

        assertNotNull(erro)
        assertEquals(CodigoErroAPI.CAMPO_INVALIDO, erro?.codigo)
        assertEquals("callback_invalido", erro?.codigoOriginal)
        assertEquals(0, chamadas)
    }

    @ParameterizedTest
    @ValueSource(strings = ["abcdefgh ijklmnop", "abcdefgh\tijklmnop", "abcdefgh\nijklmnop"])
    fun `id_token com espaco no meio e recusado sem chamar a rede`(idToken: String) = runTest {
        val (erro, chamadas) = recusa(idToken, nonceValido)

        assertEquals("callback_invalido", erro?.codigoOriginal)
        assertEquals(0, chamadas)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "curto", "0123456789abcde", "   0123456789abcde   "])
    fun `nonce com menos de 16 caracteres apos aparar e recusado sem chamar a rede`(nonce: String) = runTest {
        val (erro, chamadas) = recusa(tokenValido, nonce)

        assertEquals(CodigoErroAPI.CAMPO_INVALIDO, erro?.codigo)
        assertEquals("callback_invalido", erro?.codigoOriginal)
        assertEquals(0, chamadas)
    }

    @Test
    fun `apara id_token e nonce e manda fluxo id_token e plataforma android`() = runTest {
        var caminho: String? = null
        var corpo: String? = null
        val engine = MockEngine { request ->
            caminho = request.url.encodedPath
            corpo = (request.body as TextContent).text
            respond(
                content = """{"sessao":{"access_token":"tok","refresh_token":"ref","token_type":"bearer","expires_in":3600},"provedor":"apple"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val resposta = servicoCom(engine).concluirLoginSocialIdToken(
            ProvedorSocial.APPLE,
            "  abcdefghijklmnop\n",
            "\t0123456789abcdef  ",
        )

        assertEquals("/functions/v1/autenticar-social", caminho)
        assertEquals(
            """{"provedor":"apple","fluxo":"id_token","plataforma":"android","id_token":"abcdefghijklmnop","nonce":"0123456789abcdef"}""",
            corpo,
        )
        assertEquals("tok", resposta.sessao.accessToken)
        assertEquals("apple", resposta.provedor)
    }
}
