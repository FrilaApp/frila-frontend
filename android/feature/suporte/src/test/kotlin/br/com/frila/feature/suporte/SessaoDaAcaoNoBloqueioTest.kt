package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNoBloqueioTest {

    private val doToque = SessaoDaAcao("conta-a", "s1")
    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()

    private fun guardar(sessao: String) {
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"$sessao"}""".toByteArray())
        armazenamento.salvarSessao(Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-$sessao", "bearer", 3600))
    }

    private val enviados = CopyOnWriteArrayList<String>()
    private val escopo = CoroutineScope(Dispatchers.Unconfined)

    private suspend fun esperar(envio: Job) = withTimeout(5_000) { envio.join() }

    private val confianca = ServicoConfianca(
        ClienteSupabase(
            "https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento,
            engine = MockEngine { pedido ->
                enviados += pedido.url.encodedPath.substringAfterLast('/')
                respond(
                    """{"alvo_tipo":"estabelecimento","alvo_id":"e1","criado_em":"2026-11-10T12:00:00Z"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ),
    )

    @Test
    fun `o bloqueio usa a sessao de quem o pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = BloqueioDeAlvoViewModel(
            alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
            alvoId = "e1",
            bloquear = confianca::bloquear,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        tela.abrirDialogo()

        esperar(tela.confirmar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(false, tela.estado.value.bloqueado)
        assertEquals(false, tela.estado.value.respostaPerdida)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        tela.abrirDialogo()
        esperar(tela.confirmar())
        assertEquals(listOf("bloquear"), enviados.toList())
        assertEquals(true, tela.estado.value.bloqueado)
    }
}
