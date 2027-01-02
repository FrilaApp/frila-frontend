package br.com.frila.app

import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** A avaliação que esperou a internet, aceita ou já registrada, vale na lista de turnos do aparelho. */
class AvaliacaoPelaFilaTest {

    private val turno = """
        [{"id": "t1", "posicao_id": "p1",
          "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                   "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
          "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Casa sintética",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "valor_acordado_centavos": 16000, "estado": "cumprida", "verificacao": "verificado", "pode_avaliar": true}]
    """

    private fun reenviar(jaRegistrada: Boolean, conferir: (podeAvaliar: Boolean, resposta: Boolean?) -> Unit) = runBlocking<Unit> {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { pedido ->
            when {
                pedido.url.encodedPath.endsWith("meus_turnos") -> respond(turno, HttpStatusCode.OK, json)
                jaRegistrada -> respond("""{"code":"avaliacao_ja_registrada","message":"x"}""", HttpStatusCode.Conflict, json)
                else -> respond("""{"turno_id":"t1","resposta":true,"criada_em":"2031-11-03T00:00:00Z"}""", HttpStatusCode.OK, json)
            }
        }
        val fila = FilaDeAcoes(null)
        val conta = mockk<ServicoConta> { coEvery { minhaConta().id } returns "conta-sintetica" }
        val app = koinApplication {
            modules(moduloRede, module {
                single { GestorClienteKtor { ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine) } }
                single { conta }
                single { mockk<ServicoVagas>() }
                single { fila }
                single<ArmazenamentoDeSessao> { mockk(relaxed = true) }
                single { CacheVagasDaSessao(null) }
                single { MarcasDaConta(null) }
            })
        }
        try {
            val lista = app.koin.get<RepositorioTurnos>()
            lista.listar()
            fila.enfileirar(AcaoPendente(TipoAcaoPendente.AVALIACAO, "conta-sintetica", "2031-11-02T03:10:00Z", turnoId = "t1", resposta = true))

            app.koin.get<SincronizadorDeAcoes>().sincronizar()

            val item = lista.jaSabidos()!!.single()
            conferir(item.podeAvaliar, item.avaliacao?.resposta)
        } finally {
            app.close()
        }
    }

    @Test
    fun `aceita pela fila, a lista passa a dizer avaliado`() = reenviar(jaRegistrada = false) { podeAvaliar, resposta ->
        assertFalse(podeAvaliar)
        assertEquals(true, resposta)
    }

    @Test
    fun `ja registrada no reenvio, a lista deixa de oferecer`() = reenviar(jaRegistrada = true) { podeAvaliar, _ ->
        assertFalse(podeAvaliar)
    }
}
