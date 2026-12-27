package br.com.frila.feature.estabelecimento

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoMembros
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CadastroEstabelecimentoLimiteTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun viewModelComLimite(): CadastroEstabelecimentoViewModel {
        val engine = MockEngine {
            respond(
                content = """{"code":"limite_excedido","message":"x","details":null}""",
                status = HttpStatusCode.TooManyRequests,
                headers = json,
            )
        }
        val servico = ServicoMembros(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return CadastroEstabelecimentoViewModel(
            cadastrar = servico::cadastrarEstabelecimento,
            escopo = CoroutineScope(Dispatchers.Unconfined),
            buscador = object : BuscadorDeEndereco {
                override val disponivel: Boolean = false
                override suspend fun buscar(consulta: String): List<EnderecoEncontrado> = emptyList()
                override suspend fun consultarLocal(latitude: Double, longitude: Double): MetadadosDeLocal =
                    MetadadosDeLocal(area = "DF", codigoDoPais = "BR")
            },
        )
    }

    private fun CadastroEstabelecimentoViewModel.preencher() {
        editarNome("Bistrô Cerrado")
        editarDocumento("11222333000181")
        escolherTipo(TipoEstabelecimento.EVENTO)
        editarEndereco("CLS 402, Asa Sul")
        escolherRegiao("Plano Piloto")
        editarLatitude("-15.81")
        editarLongitude("-47.89")
    }

    @Test
    fun `recusa 429 limite_excedido mapeia para ErroGlobalCadastro LIMITE_EXCEDIDO`(): Unit = runBlocking {
        val vm = viewModelComLimite()
        vm.preencher()

        vm.cadastrar().join()

        assertEquals(ErroGlobalCadastro.LIMITE_EXCEDIDO, vm.estado.value.erro)
    }

    @Test
    fun `429 limite_excedido mostra espera de uma hora e mantem tudo que foi digitado`(): Unit = runBlocking {
        val vm = viewModelComLimite()
        vm.preencher()

        vm.cadastrar().join()

        val estado = vm.estado.value
        assertEquals("Você tentou muitas vezes. Espere uma hora e tente de novo.", estado.erro?.mensagem)
        assertEquals("Bistrô Cerrado", estado.nome)
        assertEquals("11222333000181", estado.documento)
        assertEquals(TipoEstabelecimento.EVENTO, estado.tipo)
        assertEquals("CLS 402, Asa Sul", estado.endereco)
        assertEquals("Plano Piloto", estado.regiaoAdministrativa)
        assertEquals("-15.81", estado.latitude)
        assertEquals("-47.89", estado.longitude)
        assertFalse(estado.enviando)
        assertTrue(estado.podeEditar)
        assertNull(estado.estabelecimentoCriado)
    }
}
