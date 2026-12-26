package br.com.frila.app

import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.suporte.DenunciaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** Rodado em Debug e Release: a chave nasce desligada por padrão e liga só no build explícito do ambiente de teste. */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinVagaIdDenunciaTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeEach
    fun antes() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun depois() {
        encerrarOsClientesDoTeste()
        Dispatchers.resetMain()
    }

    private fun enviarComModulo(vagaIdNaDenunciaAtivo: Boolean?, vagaId: String?): String = runBlocking {
        var corpoEnviado = ""
        val engine = MockEngine { request ->
            corpoEnviado = (request.body as TextContent).text
            respond(
                """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                HttpStatusCode.OK,
                json,
            )
        }
        val moduloPrincipal = if (vagaIdNaDenunciaAtivo == null) {
            moduloFeatures
        } else {
            moduloFeaturesCom(botoesSociais(BuildConfig.DEBUG, BuildConfig.LOGIN_SOCIAL_RELEASE_ATIVO), vagaIdNaDenunciaAtivo)
        }
        val cliente = clienteSupabaseDeTeste(
            provedorDeToken = { null },
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = engine,
        )
        val app = koinApplication {
            modules(
                moduloSeguranca,
                moduloRede,
                moduloNotificacoes,
                module { single<ProvedorDeLocalizacao> { mockk(relaxed = true) } },
                moduloPrincipal,
                module {
                    single<ArmazenamentoDeSessao> { ArmazenamentoDeSessaoEmMemoria() }
                    single { ServicoConfianca(cliente) }
                },
            )
        }
        try {
            val vm = app.koin.get<DenunciaViewModel> {
                parametersOf(TipoDeAlvo.ESTABELECIMENTO, "e1", null, null, null, vagaId)
            }
            vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
            vm.editarRelato("Relato com mais de dez caracteres.")
            vm.enviarDenuncia().join()
        } finally {
            app.close()
        }
        corpoEnviado
    }

    @Test
    fun `chave VAGA_ID_NA_DENUNCIA_ATIVO sai desligada por padrao e nao envia vaga_id pelo grafo real`() {
        assertFalse(BuildConfig.VAGA_ID_NA_DENUNCIA_ATIVO)
        val corpo = enviarComModulo(vagaIdNaDenunciaAtivo = null, vagaId = "vaga-9")
        val jsonObj = ClienteSupabase.jsonFrila.parseToJsonElement(corpo).jsonObject
        assertFalse(jsonObj.containsKey("vaga_id"))
    }

    @Test
    fun `com chave ligada no ambiente de teste, grafo manda vaga_id da vaga e omite sem vaga`() {
        val corpoComVaga = ClienteSupabase.jsonFrila.parseToJsonElement(
            enviarComModulo(vagaIdNaDenunciaAtivo = true, vagaId = "vaga-9"),
        ).jsonObject
        assertEquals("vaga-9", corpoComVaga["vaga_id"]?.jsonPrimitive?.content)

        val corpoSemVaga = ClienteSupabase.jsonFrila.parseToJsonElement(
            enviarComModulo(vagaIdNaDenunciaAtivo = true, vagaId = null),
        ).jsonObject
        assertFalse(corpoSemVaga.containsKey("vaga_id"))
    }
}
