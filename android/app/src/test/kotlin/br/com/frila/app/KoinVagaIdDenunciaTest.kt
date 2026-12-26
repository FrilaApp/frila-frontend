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
import java.io.File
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** Rodado em Debug e Release: a chave nasce desligada por padrão, só debug lê env/propriedade e release é sempre false. */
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
    fun `com chave desligada no grafo real nao envia vaga_id`() {
        val corpo = enviarComModulo(vagaIdNaDenunciaAtivo = false, vagaId = "vaga-9")
        val jsonObj = ClienteSupabase.jsonFrila.parseToJsonElement(corpo).jsonObject
        assertFalse(jsonObj.containsKey("vaga_id"))
    }

    @Test
    fun `chave VAGA_ID_NA_DENUNCIA_ATIVO acompanha a configuracao do debug e nasce desligada por padrao`() {
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }.readText()
        val blocoChave = gradle.substringAfter("val vagaIdNaDenunciaAtivo").substringBefore("\n// ")
        assertTrue(blocoChave.contains("""System.getenv("FRILA_VAGA_ID_NA_DENUNCIA")"""))
        assertTrue(blocoChave.contains("""equals("true", ignoreCase = true) == true"""))

        val optInDebug = BuildConfig.DEBUG &&
            System.getenv("FRILA_VAGA_ID_NA_DENUNCIA")?.trim()?.equals("true", ignoreCase = true) == true
        assertEquals(optInDebug, BuildConfig.VAGA_ID_NA_DENUNCIA_ATIVO)

        val corpo = enviarComModulo(vagaIdNaDenunciaAtivo = null, vagaId = "vaga-9")
        val jsonObj = ClienteSupabase.jsonFrila.parseToJsonElement(corpo).jsonObject
        if (optInDebug) {
            assertEquals("vaga-9", jsonObj["vaga_id"]?.jsonPrimitive?.content)
        } else {
            assertFalse(jsonObj.containsKey("vaga_id"))
        }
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

    @Test
    fun `build release fixa VAGA_ID_NA_DENUNCIA_ATIVO em false e nao le variavel nem propriedade`() {
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }.readText()
        val blocoRelease = gradle
            .substringAfter("buildTypes {")
            .substringAfter("release {")
            .substringBefore("\n        debug {")
        val blocoDebug = gradle
            .substringAfter("buildTypes {")
            .substringAfter("\n        debug {")
            .substringBefore("\n    }")

        assertTrue(
            blocoRelease.contains("""buildConfigField("boolean", "VAGA_ID_NA_DENUNCIA_ATIVO", "false")"""),
            "release precisa fixar VAGA_ID_NA_DENUNCIA_ATIVO em false",
        )
        assertFalse(
            blocoRelease.contains("vagaIdNaDenunciaAtivo"),
            "release não pode ler vagaIdNaDenunciaAtivo",
        )
        assertTrue(
            blocoDebug.contains("""buildConfigField("boolean", "VAGA_ID_NA_DENUNCIA_ATIVO", vagaIdNaDenunciaAtivo.toString())"""),
            "debug precisa ler vagaIdNaDenunciaAtivo",
        )
    }

    @Test
    fun `no build release a chave segue false mesmo com FRILA_VAGA_ID_NA_DENUNCIA no ambiente`() {
        assumeFalse(BuildConfig.DEBUG, "só vale no build release")
        assertFalse(BuildConfig.VAGA_ID_NA_DENUNCIA_ATIVO)
        val corpo = enviarComModulo(vagaIdNaDenunciaAtivo = null, vagaId = "vaga-9")
        val jsonObj = ClienteSupabase.jsonFrila.parseToJsonElement(corpo).jsonObject
        assertFalse(jsonObj.containsKey("vaga_id"))
    }
}
