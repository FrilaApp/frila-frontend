package br.com.frila.feature.conta

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoConta
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DocumentoPendenteViewModelTest {
    private fun usuario(falta: Boolean = true, perfil: String = "profissional", estado: String = "ativa") =
        """{"id":"u1","perfil":"$perfil","nome":"Pessoa Sintética","email":"p@example.test","nascimento":"1990-01-01","estado":"$estado","falta_documento":$falta}"""

    @Test
    fun `normaliza grava uma vez e so conclui com sinal autoritativo falso`() = runBlocking {
        var post = 0
        var falta = true
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            if (req.method == HttpMethod.Post) { post++; assertEquals("""{"documento":"11144477735"}""", (req.body as TextContent).text) }
            respond(usuario(falta), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), this); vm.carregar().join()
            vm.mudarDocumento("111.444.777-35")
            val job = vm.salvar()!!; assertNull(vm.salvar()); job.join()
            assertFalse(vm.estado.value.concluido)
            falta = false; vm.salvar()!!.join()
            assertTrue(vm.estado.value.concluido); assertEquals("", vm.estado.value.documento); assertEquals(2, post)
        } finally { cliente.close() }
    }

    @Test
    fun `contratante aceita cnpj alfanumerico e profissional recusa unicode antes da rede`() = runBlocking {
        var perfil = "profissional"
        var post = 0
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            if (req.method == HttpMethod.Post) {
                post++; assertEquals("""{"documento":"12ABC34501DE35"}""", (req.body as TextContent).text)
            }
            respond(usuario(perfil = perfil), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), this); vm.carregar().join()
            vm.mudarDocumento("１１１４４４７７７３５"); assertNull(vm.salvar()); assertEquals(0, post)
            vm.mudarDocumento("111_44477735"); assertNull(vm.salvar())
            perfil = "contratante"; vm.carregar().join()
            vm.mudarDocumento("12.abc.345/01de-35"); vm.salvar()!!.join(); assertEquals(1, post)
        } finally { cliente.close() }
    }

    @Test
    fun `403 exige sem_permissao e details de suspensao conflitos orientam suporte`() = runBlocking {
        var code = "sem_permissao"
        var details: String? = "conta_suspensa"
        var status = HttpStatusCode.Forbidden
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            if (req.method == HttpMethod.Get) respond(usuario(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            else respond("""{"code":"$code","details":${details?.let { "\"$it\"" } ?: "null"}}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), this); vm.carregar().join()
            vm.mudarDocumento("11144477735"); vm.salvar()!!.join(); assertTrue(vm.estado.value.suspensa)
            details = null; vm.salvar()!!.join(); assertFalse(vm.estado.value.suspensa); assertFalse(vm.estado.value.concluido)
            assertEquals(DocumentoPendenteViewModel.INDISPONIVEL, vm.estado.value.erro)
            code = "documento_ja_em_uso"; status = HttpStatusCode.Conflict
            vm.salvar()!!.join()
            assertEquals("Este documento já está em uso. Se acha que é engano, fale com suporte@frilabr.com.", vm.estado.value.erro)
            assertFalse(vm.estado.value.semSessao)
        } finally { cliente.close() }
    }

    @Test
    fun `409 de contratante orienta o cpf pessoal de quem foi convidado`() = runBlocking {
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            if (req.method == HttpMethod.Get) respond(usuario(perfil = "contratante"), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            else respond("""{"code":"documento_ja_em_uso"}""", HttpStatusCode.Conflict, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), this); vm.carregar().join()
            vm.mudarDocumento("11144477735"); vm.salvar()!!.join()
            assertEquals(
                "Este documento já está em uso. Se você foi convidado para uma casa, informe o seu CPF pessoal. " +
                    "Se acha que é engano, fale com suporte@frilabr.com.",
                vm.estado.value.erro,
            )
        } finally { cliente.close() }
    }
}
