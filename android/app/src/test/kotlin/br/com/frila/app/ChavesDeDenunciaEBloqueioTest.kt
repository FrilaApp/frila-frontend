package br.com.frila.app

import br.com.frila.core.rede.ClienteSupabase
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChavesDeDenunciaEBloqueioTest {
    private fun cliente(corpo: String) = ClienteSupabase(
        "https://frila.supabase.co",
        "chave-teste",
        engine = MockEngine { respond(corpo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
    )

    @Test
    fun ausentesValemDesligadas() = runBlocking {
        val corpo = """{"plataforma":"android","versao_minima":"1.0.0","recursos":{}}"""

        assertFalse(consultarAceiteDoBloqueio(cliente(corpo), "1.0.0"))
        assertFalse(configuracaoDoAppDeJson(Json.parseToJsonElement(corpo).jsonObject).recursos.denunciaUrgente)
    }

    @Test
    fun ligadasSoQuandoOServidorDiz() = runBlocking {
        val corpo = """{"plataforma":"android","versao_minima":"1.0.0","recursos":{"denuncia_urgente":true,"aceite_do_bloqueio":true}}"""

        assertTrue(consultarAceiteDoBloqueio(cliente(corpo), "1.0.0"))
        assertTrue(configuracaoDoAppDeJson(Json.parseToJsonElement(corpo).jsonObject).recursos.denunciaUrgente)
    }
}
