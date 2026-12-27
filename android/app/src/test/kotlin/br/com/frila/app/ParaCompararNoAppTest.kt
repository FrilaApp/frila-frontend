package br.com.frila.app

import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.LeituraParaComparar
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** A fiação de verdade das duas telas de publicar com o recurso `valor_sugerido` do servidor: desligado, o app nem pede a tabela. */
@OptIn(ExperimentalCoroutinesApi::class)
class ParaCompararNoAppTest {

    private val casa = EstabelecimentoDaVaga("e1", "SCS Quadra 2", "Plano Piloto", CoordenadaDto(-15.79, -47.88))
    private val telas: List<Pair<String, (Koin) -> LeituraParaComparar>> = listOf(
        "publicar vaga" to { koin -> koin.get<PublicarVagaViewModel> { parametersOf(casa) }.paraComparar },
        "escala" to { koin -> koin.get<EscalaDeEventoViewModel> { parametersOf(casa) }.paraComparar },
    )

    /** Quantas linhas a tela recebeu e quantas vezes o app pediu a tabela, com os [recursos] que o servidor respondeu. */
    private fun abrir(recursos: String, tela: (Koin) -> LeituraParaComparar): Pair<Int, Int> = runBlocking {
        val pedidos = CopyOnWriteArrayList<String>()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val gestor = GestorClienteKtor {
            clienteSupabaseDeTeste(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine { pedido ->
                    val caminho = pedido.url.encodedPath
                    pedidos += caminho
                    val corpo = when {
                        caminho.endsWith("/configuracao_do_app") -> """{"plataforma":"android","versao_minima":"1.0.0","recursos":$recursos}"""
                        caminho.endsWith("/valores_para_comparar") ->
                            """[{"funcao_id":"f1","titulo":"Para comparar: garçom em serviço de bufê no DF","valor_no_estabelecimento_centavos":17800,
                                "valor_fora_centavos":25200,"horas_limite":7,"fonte_url":"https://exemplo.invalid/c.pdf","valido_ate":"2099-04-30"}]"""
                        else -> "[]"
                    }
                    respond(corpo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            )
        }
        val servidor = module { single { gestor } }
        val app = koinApplication { modules(moduloSeguranca, moduloRede, moduloFeatures, servidor) }
        try {
            val leitura = tela(app.koin)
            leitura.carregar().join()
            leitura.tabela.value.size to pedidos.count { it.endsWith("/valores_para_comparar") }
        } finally {
            app.close()
            encerrarOsClientesDoTeste()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `recurso ligado le a tabela uma vez`() = telas.forEach { (nome, tela) ->
        assertEquals(1 to 1, abrir("""{"valor_sugerido":true}""", tela), nome)
    }

    @Test
    fun `recurso desligado ou ausente nem pede a tabela`() = telas.forEach { (nome, tela) ->
        assertEquals(0 to 0, abrir("""{"valor_sugerido":false}""", tela), nome)
        assertEquals(0 to 0, abrir("""{"chamada_direta":true}""", tela), nome)
    }
}
