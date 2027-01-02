package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cada ação vai ao servidor com a credencial da conta e da sessão que a pediu. */
class SessaoDaAcaoTest {

    /** [versao] distingue a credencial renovada da anterior, na mesma sessão. */
    private fun token(conta: String, sessao: String?, versao: Int = 1): String {
        val campo = if (sessao == null) "" else ",\"session_id\":\"$sessao\""
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"$conta"$campo,"versao":$versao}""".toByteArray())
        val token = "cabecalho.$corpo.assinatura-sintetica"
        // Um JSON torto passaria por token ilegível, e os testes provariam outra coisa.
        assertEquals(conta to sessao, contaDoToken(token) to textoDoToken(token, "session_id"), "o token sintético tem de ser legível")
        return token
    }

    private fun credencial(conta: String, sessao: String?, versao: Int = 1) =
        Sessao(token(conta, sessao, versao), "renovacao-$versao", "bearer", 3600)

    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()
    private val enviados = CopyOnWriteArrayList<String>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** Quantos pedidos voltam 401 antes do aceite, e o que muda no aparelho. */
    @Volatile private var respostas401 = 0
    @Volatile private var noAparelho: () -> Unit = {}

    private val turnos = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine { pedido ->
            if (pedido.url.encodedPath.endsWith("/token")) {
                respond(
                    """{"access_token":"${token("conta-a", "s1", 2)}","refresh_token":"renovacao-2","token_type":"bearer","expires_in":3600}""",
                    HttpStatusCode.OK, json,
                )
            } else {
                enviados += pedido.headers[HttpHeaders.Authorization].orEmpty()
                if (respostas401 > 0) {
                    respostas401--
                    noAparelho()
                    respond("""{"code":"PGRST301","message":"jwt expired"}""", HttpStatusCode.Unauthorized, json)
                } else {
                    respond(
                        """{"turno_id":"t1","tipo":"manual","verificacao":"pendente","registrado_em":"2026-11-01T21:05:00Z"}""",
                        HttpStatusCode.OK, json,
                    )
                }
            }
        }),
    )

    private val doToque = SessaoDaAcao("conta-a", "s1")

    private suspend fun chegada() = turnos.fazerCheckin("t1", null, "2026-11-01T21:05:00Z")

    private suspend fun erroDe(bloco: suspend () -> Unit): Throwable? = runCatching { bloco() }.exceptionOrNull()

    @Test
    fun `o toque e de quem a credencial diz`() {
        assertNull(sessaoDaAcao(null))
        assertNull(sessaoDaAcao(Sessao("texto-qualquer", "r", "bearer", 3600)))
        assertNull(sessaoDaAcao(credencial("conta-a", null)))
        assertEquals(doToque, sessaoDaAcao(credencial("conta-a", "s1")))
        assertEquals(doToque, sessaoDaAcao(credencial("conta-a", "s1", 2)), "a renovada e da mesma sessao")
    }

    @Test
    fun `o toque vai com a conta e a sessao dele`() = runBlocking<Unit> {
        for (presente in listOf(credencial("conta-a", "s2"), credencial("conta-b", "s1"), null)) {
            if (presente == null) armazenamento.limparSessao() else armazenamento.salvarSessao(presente)

            val erro = erroDe { comoAcaoDe(doToque) { chegada() } }

            assertTrue(erro is SessaoMudou, "com $presente veio $erro")
        }
        assertEquals(emptyList<String>(), enviados.toList())

        armazenamento.salvarSessao(credencial("conta-a", "s1"))
        comoAcaoDe(doToque) { chegada() }

        assertEquals(listOf("Bearer ${token("conta-a", "s1")}"), enviados.toList())
    }

    @Test
    fun `o reenvio e da conta, em qualquer sessao dela`() = runBlocking<Unit> {
        armazenamento.salvarSessao(credencial("conta-a", "s2"))

        comoReenvioDe("conta-a") { chegada() }
        val erro = erroDe { comoReenvioDe("conta-b") { chegada() } }

        assertTrue(erro is SessaoMudou, "veio $erro")
        assertEquals(listOf("Bearer ${token("conta-a", "s2")}"), enviados.toList())
    }

    @Test
    fun `o reenvio sai com credencial, e ate la a acao fica guardada`() = runBlocking<Unit> {
        val fila = FilaDeAcoes(null)
        fila.enfileirar(AcaoPendente(TipoAcaoPendente.CHECKIN, "conta-a", "2026-11-01T21:05:00Z", turnoId = "t1"))
        val sincronizador = SincronizadorDeAcoes(
            fila, { "conta-a" }, mapOf(TipoAcaoPendente.CHECKIN to { _ -> chegada(); Unit }),
        )

        sincronizador.sincronizar()

        assertEquals(emptyList<String>(), enviados.toList())
        assertEquals(1, fila.pendentes().size)

        armazenamento.salvarSessao(credencial("conta-a", "s2"))
        sincronizador.sincronizar()

        assertEquals(listOf("Bearer ${token("conta-a", "s2")}"), enviados.toList())
        assertEquals(0, fila.pendentes().size)
    }

    @Test
    fun `o pedido repetido leva a credencial renovada da mesma sessao`() = runBlocking<Unit> {
        armazenamento.salvarSessao(credencial("conta-a", "s1"))
        respostas401 = 1

        comoAcaoDe(doToque) { chegada() }

        assertEquals(listOf("Bearer ${token("conta-a", "s1")}", "Bearer ${token("conta-a", "s1", 2)}"), enviados.toList())
    }

    @Test
    fun `a repeticao do pedido confere a sessao outra vez`() = runBlocking<Unit> {
        armazenamento.salvarSessao(credencial("conta-a", "s1"))
        respostas401 = 1
        noAparelho = { armazenamento.salvarSessao(credencial("conta-b", "s9")) }

        val erro = erroDe { comoAcaoDe(doToque) { chegada() } }

        assertEquals(CodigoErroAPI.NAO_AUTENTICADO, (erro as? ErroDaApi)?.codigo, "veio $erro")
        assertEquals(listOf("Bearer ${token("conta-a", "s1")}"), enviados.toList())
    }
}
