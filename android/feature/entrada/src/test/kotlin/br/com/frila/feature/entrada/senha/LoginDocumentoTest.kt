package br.com.frila.feature.entrada.senha

import androidx.compose.ui.text.AnnotatedString
import br.com.frila.core.dominio.modelo.DataCivil
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.DocumentoLogin
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.seguranca.ArmazenamentoDeDispositivoEmMemoria
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.cadastro.PerfilDaConta
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.codigo.ModoCodigo
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class LoginDocumentoTest {
    @Test
    fun normalizacaoMascaraEOffsetsPreservamEmailERejeitamUnicode() {
        assertEquals("12ABC34501DE35", DocumentoLogin.normalizar(" 12.abc.345/01de-35 "))
        for ((entrada, esperado) in listOf("11144477735" to "111.444.777-35", "12abc34501de35" to "12.ABC.345/01DE-35", "a@b.test" to "a@b.test", "123" to "123")) {
            val resultado = DocumentoVisualTransformation.filter(AnnotatedString(entrada))
            assertEquals(esperado, resultado.text.text)
            for (offset in 0..entrada.length) {
                assertEquals(offset, resultado.offsetMapping.transformedToOriginal(resultado.offsetMapping.originalToTransformed(offset)))
            }
        }
        for (invalido in listOf("111_44477735", "11144477735\t", "11144477735\u00a0", "１２ABC34501DE35", "12ABC34501DEAA")) {
            assertFalse(invalido, DocumentoLogin.formatoValido(invalido))
        }
    }

    @Test
    fun flagOffRecusaDocumentoSemRedeEOnEnviaXorSemPersistirIdentificador() = runTest {
        val corpos = mutableListOf<String>()
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            corpos += (req.body as TextContent).text
            respond("""{"status":"autenticado","sessao":{"access_token":"sintetico","refresh_token":"sintetico","token_type":"bearer","expires_in":3600}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            for (ativo in listOf(false, true)) {
                val armazenamento = ArmazenamentoDeSessaoEmMemoria()
                val vm = EntradaComSenhaViewModel(ServicoAutenticacao(cliente), armazenamento, escopo = this, loginDocumentoAtivo = ativo)
                vm.aoMudarEmail("12.abc.345/01de-35")
                vm.aoMudarSenha("SenhaSintetica#2026")
                vm.entrar()?.join()
                assertEquals(ativo, vm.estado.value.autenticado)
                assertNull(armazenamento.obterSessao()?.email)
            }
            val corpo = Json.parseToJsonElement(corpos.single()).jsonObject
            assertEquals("12ABC34501DE35", corpo["identificador"]?.jsonPrimitive?.content)
            assertFalse(corpo.containsKey("email"))
            val vm = EntradaComSenhaViewModel(ServicoAutenticacao(cliente), ArmazenamentoDeSessaoEmMemoria(), escopo = this, loginDocumentoAtivo = true)
            vm.aoMudarEmail(" Pessoa@Example.Test "); vm.aoMudarSenha("SenhaSintetica#2026"); vm.entrar()?.join()
            val email = Json.parseToJsonElement(corpos.last()).jsonObject
            assertEquals("pessoa@example.test", email["email"]?.jsonPrimitive?.content)
            assertFalse(email.containsKey("identificador"))
        } finally { cliente.close() }
    }

    @Test
    fun desafioPorDocumentoConfirmaEReenviaSoComIdELembraTokenPorHash() = runTest {
        val corpos = mutableListOf<String>()
        val dispositivos = ArmazenamentoDeDispositivoEmMemoria()
        val armazenamento = ArmazenamentoDeSessaoEmMemoria()
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            corpos += (req.body as TextContent).text
            val resposta = when {
                req.url.encodedPath.endsWith("autenticar-senha") -> """{"status":"desafio_otp","desafio_id":"des-sintetico","reenviar_em_segundos":1}"""
                req.url.encodedPath.endsWith("reenviar-dispositivo-otp") -> """{"ok":true,"desafio_id":"des-novo","reenviar_em_segundos":1}"""
                else -> """{"sessao":{"access_token":"sintetico","refresh_token":"sintetico","token_type":"bearer","expires_in":3600},"device_token":"nao-associar-a-documento","precisa_definir_senha":false}"""
            }
            respond(resposta, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val servico = ServicoAutenticacao(cliente, dispositivos)
            val entrada = EntradaComSenhaViewModel(servico, armazenamento, escopo = this, loginDocumentoAtivo = true)
            entrada.aoMudarEmail("11144477735"); entrada.aoMudarSenha("SenhaSintetica#2026"); entrada.entrar()?.join()
            val desafio = entrada.estado.value.desafioOtp!!
            assertEquals("", desafio.email)
            var agora = java.time.Instant.parse("2026-12-16T12:00:00Z")
            val codigo = CodigoViewModel(desafio.email, servico, armazenamento, escopo = this, agora = { agora }, modo = ModoCodigo.LOGIN_DISPOSITIVO, desafioIdInicial = desafio.desafioId, reenviarEmSegundosInicial = 1, chaveDocumento = desafio.chaveDocumento)
            agora = agora.plusSeconds(2); codigo.reenviarCodigo()?.join()
            codigo.aoAlternarLembrarDispositivo(true)
            codigo.aoMudarCodigo("123456"); codigo.confirmarCodigo()?.join()
            assertTrue(codigo.estado.value.autenticado)
            assertNull(armazenamento.obterSessao()?.email)
            assertNull(dispositivos.obterToken("11144477735"))
            assertEquals("nao-associar-a-documento", dispositivos.obterToken(DocumentoLogin.chaveDispositivo("111.444.777-35").valor))
            assertTrue(corpos.last().contains("des-novo"))
            assertFalse(corpos.drop(1).any { it.contains("11144477735") })
            assertEquals(kotlinx.serialization.json.JsonNull, Json.parseToJsonElement(corpos.last()).jsonObject["email"])
            servico.entrarComSenha("111.444.777-35", "SenhaSintetica#2026", porDocumento = true)
            assertTrue(corpos.last().contains("\"device_token\":\"nao-associar-a-documento\""))

        } finally { cliente.close() }
    }

    @Test
    fun cadastroOnRecusaDigitosUnicodeSemRedeEOffPreservaLegado() = runTest {
        var envios = 0
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            envios++
            assertFalse((req.body as TextContent).text.contains("documento"))
            respond("""{"id":"u1","perfil":"profissional","nome":"Pessoa Sintética","email":"p@example.test","nascimento":"1990-01-01","estado":"ativa"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            for (ativo in listOf(true, false)) {
                val vm = CadastroViewModel(ServicoConta(cliente), escopo = this, loginDocumentoAtivo = ativo)
                vm.aoMudarNome("Pessoa Sintética"); vm.aoMudarNascimento(DataCivil.de(1990, 1, 1)); vm.aoMudarAceiteDeTermos(true)
                vm.aoMudarCpf("１１１４４４７７７３５")
                if (ativo) {
                    assertEquals("", vm.estado.value.cpf)
                    assertNull(vm.concluirCadastro())
                    assertEquals(0, envios)
                } else {
                    assertEquals("１１１４４４７７７３５", vm.estado.value.cpf)
                    vm.concluirCadastro()!!.join()
                    assertEquals(1, envios)
                }
            }
        } finally { cliente.close() }
    }

    @Test
    fun cadastroOffPreservaPayloadEOnEnviaCpfSoDoProfissional() = runTest {
        val corpos = mutableListOf<String>()
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            corpos += (req.body as TextContent).text
            respond("""{"id":"u1","perfil":"profissional","nome":"Pessoa Sintética","email":"p@example.test","nascimento":"1990-01-01","estado":"ativa"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            for ((ativo, perfil) in listOf(false to PerfilDaConta.PROFISSIONAL, true to PerfilDaConta.PROFISSIONAL, true to PerfilDaConta.CONTRATANTE)) {
                val vm = CadastroViewModel(ServicoConta(cliente), escopo = this, loginDocumentoAtivo = ativo, versaoApp = "1.2.0")
                vm.aoMudarNome("Pessoa Sintética"); vm.aoMudarNascimento(DataCivil.de(1990, 1, 1)); vm.aoMudarAceiteDeTermos(true); vm.aoEscolherPerfil(perfil)
                assertEquals(!ativo || perfil == PerfilDaConta.PROFISSIONAL, vm.estado.value.exigeCpf)
                if (vm.estado.value.exigeCpf) {
                    assertNull(vm.concluirCadastro())
                    vm.aoMudarCpf("111.444.777-35")
                }
                vm.concluirCadastro()!!.join()
                assertTrue(vm.estado.value.concluido)
            }
            val payloads = corpos.map { Json.parseToJsonElement(it).jsonObject }
            assertFalse(payloads[0].containsKey("documento")); assertFalse(payloads[0].containsKey("plataforma"))
            assertEquals("11144477735", payloads[1]["documento"]?.jsonPrimitive?.content)
            assertEquals("android", payloads[1]["plataforma"]?.jsonPrimitive?.content)
            assertEquals("1.2.0", payloads[1]["versao_app"]?.jsonPrimitive?.content)
            assertFalse(payloads[2].containsKey("documento"))
        } finally { cliente.close() }
    }
}
