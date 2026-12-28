package br.com.frila.app

import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.feature.equipe.casa.EquipeDaCasaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** A chave `cancelar_convite` guardada é o que liga os convites pendentes no grafo do app. */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinConvitesPendentesTest {

    private fun pedidosComAChave(ligada: Boolean): List<String> = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val pedidos = mutableListOf<String>()
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { pedido ->
            pedidos += pedido.url.encodedPath.substringAfterLast('/')
            respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val guardada = object : CacheDeConfiguracaoDoApp {
            override fun ler(plataforma: String, versaoApp: String?) =
                ConfiguracaoDoAppDto(plataforma, "1.0.0", recursos = RecursosDoAppDto(cancelarConvite = ligada))

            override fun gravar(versaoApp: String?, configuracao: ConfiguracaoDoAppDto) = Unit
        }
        val app = koinApplication { modules(moduloFeatures, module {
            single { ServicoMembros(cliente) }
            single<CacheDeConfiguracaoDoApp> { guardada }
        }) }
        try {
            app.koin.get<EquipeDaCasaViewModel> { parametersOf("casa", PapelMembro.ADMINISTRADOR) }.carregarConvites().join()
            pedidos.toList()
        } finally {
            app.close()
            cliente.encerrarEEsperar()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aChaveLigadaLeOsConvitesEDesligadaNaoPedeNada() {
        assertEquals(emptyList<String>(), pedidosComAChave(ligada = false))
        assertEquals(listOf("convites_do_estabelecimento"), pedidosComAChave(ligada = true))
    }
}
