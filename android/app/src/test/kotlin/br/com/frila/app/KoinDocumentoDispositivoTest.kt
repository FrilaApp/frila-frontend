package br.com.frila.app

import br.com.frila.core.notificacoes.RegistradorDeDispositivo
import br.com.frila.core.rede.*
import br.com.frila.core.seguranca.*
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.codigo.ModoCodigo
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class KoinDocumentoDispositivoTest {
    @Test
    fun desafioRecebeHashPeloGrafoESalvaTokenSemEmailNaSessao() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val dispositivos = ArmazenamentoDeDispositivoEmMemoria()
        val sessao = ArmazenamentoDeSessaoEmMemoria()
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine {
            respond("""{"sessao":{"access_token":"sintetico","refresh_token":"sintetico","token_type":"bearer","expires_in":3600},"device_token":"token-sintetico"}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val app = koinApplication { modules(moduloFeatures, module {
            single { ServicoAutenticacao(cliente, dispositivos) }
            single<ArmazenamentoDeSessao> { sessao }
            single { mockk<RegistradorDeDispositivo>(relaxed = true) }
        }) }
        try {
            val chave = DocumentoLogin.chaveDispositivo("111.444.777-35")
            val vm = app.koin.get<CodigoViewModel> { parametersOf("", ModoCodigo.LOGIN_DISPOSITIVO, "desafio-sintetico", 1, chave) }
            vm.aoAlternarLembrarDispositivo(true); vm.aoMudarCodigo("123456"); vm.confirmarCodigo()!!.join()
            assertTrue(vm.estado.value.autenticado)
            assertEquals("token-sintetico", dispositivos.obterToken(chave.valor))
            assertNull(dispositivos.obterToken("11144477735")); assertNull(sessao.obterSessao()?.email)
        } finally { app.close(); cliente.encerrarEEsperar(); Dispatchers.resetMain() }
    }
}
