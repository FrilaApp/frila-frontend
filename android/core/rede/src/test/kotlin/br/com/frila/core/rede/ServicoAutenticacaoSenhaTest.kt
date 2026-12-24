package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.seguranca.ArmazenamentoDeDispositivoEmMemoria
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServicoAutenticacaoSenhaTest {

    @Test
    fun `token de documento usa hash normalizado descarta e revoga junto com email`() = runTest {
        val documento = "12.abc.345/01de-35"
        val chave = DocumentoLogin.chaveDispositivo(documento).valor
        assertEquals(DocumentoLogin.chaveDispositivo("12ABC34501DE35").valor, chave)
        assertTrue(Regex("doc:[0-9a-f]{64}").matches(chave))
        val dispositivo = ArmazenamentoDeDispositivoEmMemoria().apply {
            salvarToken(chave, "doc-antigo"); salvarToken("p@example.test", "email-antigo")
        }
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("revogar-dispositivos")) {
                respond("""{"ok":true,"dispositivos_revogados":2}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                assertTrue((req.body as TextContent).text.contains("doc-antigo"))
                respond("""{"status":"desafio_otp","desafio_id":"sintetico","descartar_device_token":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
        try {
            val servico = ServicoAutenticacao(cliente, dispositivo)
            servico.entrarComSenha(documento, "sintetica", porDocumento = true)
            assertEquals(null, dispositivo.obterToken(chave))
            assertEquals("email-antigo", dispositivo.obterToken("p@example.test"))
            dispositivo.salvarToken(chave, "doc-novo")
            servico.revogarDispositivos()
            assertEquals(null, dispositivo.obterToken(chave)); assertEquals(null, dispositivo.obterToken("p@example.test"))
        } finally { cliente.close() }
    }

    @Test
    fun `solicitarOtp envia create_user true e solicitarOtpRecuperacao envia create_user false`() = runTest {
        val corpos = mutableListOf<String>()
        val engine = MockEngine { request ->
            assertEquals("/auth/v1/otp", request.url.encodedPath)
            corpos += (request.body as TextContent).text
            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val servico = ServicoAutenticacao(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))

        servico.solicitarOtp("novo@exemplo.test")
        servico.solicitarOtpRecuperacao("legado@exemplo.test")

        assertEquals(2, corpos.size)
        assertTrue(corpos[0].contains("\"create_user\":true"), "esperava create_user:true, veio ${corpos[0]}")
        assertTrue(corpos[1].contains("\"create_user\":false"), "esperava create_user:false, veio ${corpos[1]}")
    }

    @Test
    fun `solicitarOtpRecuperacao so sobe o limite geral e o que nao veio do Auth`() = runTest {
        suspend fun sobe(status: Int, corpo: String): CodigoErroAPI? {
            val engine = MockEngine { respond(corpo, HttpStatusCode.fromValue(status), headersOf(HttpHeaders.ContentType, "application/json")) }
            val servico = ServicoAutenticacao(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
            return (runCatching { servico.solicitarOtpRecuperacao("pessoa@exemplo.test") }.exceptionOrNull() as ErroDaApi?)?.codigo
        }
        // O código do Auth nos dois formatos: `error_code`, e `code` textual (cabeçalho de versão da API).
        listOf<(String) -> String>({ """{"code":500,"error_code":"$it","msg":"x"}""" }, { """{"code":"$it","message":"x"}""" }).forEach { corpo ->
            assertEquals(null, sobe(500, corpo("unexpected_failure")))
            assertEquals(null, sobe(422, corpo("otp_disabled")))
            assertEquals(null, sobe(429, corpo("over_email_send_rate_limit")))
            assertEquals(null, sobe(429, corpo("over_sms_send_rate_limit")))
            assertEquals(CodigoErroAPI.LIMITE_EXCEDIDO, sobe(429, corpo("over_request_rate_limit")))
        }
        listOf("", "{}", """{"message":"upstream"}""", """{"code":500,"msg":"x"}""", "<html></html>").forEach { corpo ->
            assertEquals(CodigoErroAPI.DESCONHECIDO, sobe(500, corpo), corpo)
            assertEquals(CodigoErroAPI.LIMITE_EXCEDIDO, sobe(429, corpo), corpo)
            assertEquals(null, sobe(400, corpo), corpo)
        }
    }

    @Test
    fun `solicitarOtpRecuperacao so avisa a telemetria do que sobe como erro`() = runTest {
        suspend fun registrados(status: HttpStatusCode, corpo: String): List<String> {
            val codigos = mutableListOf<String>()
            val engine = MockEngine { respond(corpo, status, headersOf(HttpHeaders.ContentType, "application/json")) }
            val cliente = ClienteSupabase(
                "https://frila.supabase.co", "chave-teste", engine = engine,
                registroDeErros = RegistroDeErroDaApi { codigo, _, _ -> codigos += codigo },
            )
            runCatching { ServicoAutenticacao(cliente).solicitarOtpRecuperacao("pessoa@exemplo.test") }
            return codigos
        }

        assertEquals(emptyList<String>(), registrados(HttpStatusCode.OK, "{}"))
        assertEquals(emptyList<String>(), registrados(HttpStatusCode.UnprocessableEntity, """{"code":422,"error_code":"otp_disabled"}"""))
        assertEquals(emptyList<String>(), registrados(HttpStatusCode.NotFound, """{"code":404,"error_code":"user_not_found"}"""))
        assertEquals(emptyList<String>(), registrados(HttpStatusCode.BadRequest, "{}"))
        assertEquals(emptyList<String>(), registrados(HttpStatusCode.TooManyRequests, """{"code":429,"error_code":"over_email_send_rate_limit"}"""))
        assertEquals(
            listOf("over_request_rate_limit"),
            registrados(HttpStatusCode.TooManyRequests, """{"code":429,"error_code":"over_request_rate_limit"}"""),
        )
    }

    @Test
    fun `entrarComSenha usa autenticar-senha com plataforma android e decodifica autenticado`() = runTest {
        var caminho: String? = null
        var corpo: String? = null
        val dispositivo = ArmazenamentoDeDispositivoEmMemoria().apply {
            salvarToken("conta@exemplo.test", "tok-disp-30d")
        }
        val engine = MockEngine { request ->
            caminho = request.url.encodedPath
            corpo = (request.body as TextContent).text
            respond(
                content = """{"status":"autenticado","sessao":{"access_token":"tok-senha","refresh_token":"ref-senha","token_type":"bearer","expires_in":3600},"precisa_definir_senha":false}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoAutenticacao(
            ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine),
            dispositivo,
        )

        val resultado = servico.entrarComSenha("conta@exemplo.test", "SenhaSintetica#2026")

        assertEquals("/functions/v1/autenticar-senha", caminho)
        assertTrue(corpo!!.contains("\"plataforma\":\"android\""))
        assertTrue(corpo!!.contains("\"device_token\":\"tok-disp-30d\""))
        assertTrue(resultado is ResultadoEntradaComSenha.Autenticado)
        val autenticado = resultado as ResultadoEntradaComSenha.Autenticado
        assertEquals("tok-senha", autenticado.sessao.accessToken)
        assertEquals("ref-senha", autenticado.sessao.refreshToken)
    }

    @Test
    fun `entrarComSenha com desafio_otp e descartar_device_token remove token local`() = runTest {
        val dispositivo = ArmazenamentoDeDispositivoEmMemoria().apply {
            salvarToken("conta@exemplo.test", "tok-vencido")
        }
        val engine = MockEngine {
            respond(
                content = """{"status":"desafio_otp","desafio_id":"des-1","expira_em":"2026-11-25T15:00:00Z","descartar_device_token":true}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoAutenticacao(
            ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine),
            dispositivo,
        )

        val resultado = servico.entrarComSenha("conta@exemplo.test", "SenhaSintetica#2026")

        assertEquals(ResultadoEntradaComSenha.DesafioOtp("des-1", "2026-11-25T15:00:00Z"), resultado)
        assertEquals(null, dispositivo.obterToken("conta@exemplo.test"))
    }

    @Test
    fun `entrarComSenha decodifica reenviar_em_segundos valido e ignora invalido`() = runTest {
        var payload = """{"status":"desafio_otp","desafio_id":"des-30","reenviar_em_segundos":30}"""
        val servico = ServicoAutenticacao(
            ClienteSupabase(
                "https://frila.supabase.co",
                "chave-teste",
                engine = MockEngine { respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
            ),
            ArmazenamentoDeDispositivoEmMemoria(),
        )

        assertEquals(
            ResultadoEntradaComSenha.DesafioOtp("des-30", null, 30),
            servico.entrarComSenha("conta@exemplo.test", "SenhaSintetica#2026"),
        )

        payload = """{"status":"desafio_otp","desafio_id":"des-neg","reenviar_em_segundos":-10}"""
        assertEquals(
            ResultadoEntradaComSenha.DesafioOtp("des-neg", null, null),
            servico.entrarComSenha("conta@exemplo.test", "SenhaSintetica#2026"),
        )
    }

    @Test
    fun `confirmarDispositivoOtp com lembrar true salva device_token e reenviar mantem desafio`() = runTest {
        val dispositivo = ArmazenamentoDeDispositivoEmMemoria()
        val caminhos = mutableListOf<String>()
        val engine = MockEngine { request ->
            caminhos += request.url.encodedPath
            when (request.url.encodedPath) {
                "/functions/v1/reenviar-dispositivo-otp" -> respond(
                    content = """{"ok":true,"desafio_id":"des-1","expira_em":"2026-11-25T15:10:00Z","reenviar_em_segundos":45}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/functions/v1/confirmar-dispositivo-otp" -> respond(
                    content = """{"sessao":{"access_token":"tok-otp","refresh_token":"ref-otp","token_type":"bearer","expires_in":3600},"precisa_definir_senha":false,"device_token":"tok-30d-novo"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Rota inesperada: ${request.url.encodedPath}")
            }
        }
        val servico = ServicoAutenticacao(
            ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine),
            dispositivo,
        )

        val reenvio = servico.reenviarDispositivoOtp("des-1")
        assertEquals("des-1", reenvio.desafioId)
        assertEquals(45, reenvio.reenviarEmSegundos)

        val conf = servico.confirmarDispositivoOtp(
            origem = OrigemConfirmacaoDispositivoOtp.LoginDispositivo("des-1", "conta@exemplo.test"),
            codigo = "123456",
            lembrarDispositivo = true,
        )
        assertTrue(conf.dispositivoLembrado)
        assertEquals("tok-30d-novo", dispositivo.obterToken("conta@exemplo.test"))
    }

    @Test
    fun `reenviarDispositivoOtp usa fallback 60s quando reenviar_em_segundos eh zero ou negativo`() = runTest {
        var respostaJson = """{"ok":true,"desafio_id":"des-0","reenviar_em_segundos":0}"""
        val servico = ServicoAutenticacao(
            ClienteSupabase(
                "https://frila.supabase.co",
                "chave-teste",
                engine = MockEngine { respond(respostaJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
            ),
            ArmazenamentoDeDispositivoEmMemoria(),
        )

        assertEquals(60, servico.reenviarDispositivoOtp("des-0").reenviarEmSegundos)

        respostaJson = """{"ok":true,"desafio_id":"des-neg","reenviar_em_segundos":-10}"""
        assertEquals(60, servico.reenviarDispositivoOtp("des-neg").reenviarEmSegundos)
    }

    @Test
    fun `definirSenha usa Edge Function, revoga token quando manter false e revogarDispositivos limpa todos`() = runTest {
        val caminhos = mutableListOf<String>()
        val corpos = mutableListOf<String>()
        var authHeader: String? = null
        val armazenamento = ArmazenamentoDeSessaoEmMemoria().apply {
            salvarSessao(Sessao("tok-sessao-ativa", "ref-1", "bearer", 3600))
        }
        val dispositivo = ArmazenamentoDeDispositivoEmMemoria().apply {
            salvarToken("conta@exemplo.test", "tok-30d-atual")
        }
        val engine = MockEngine { request ->
            caminhos += request.url.encodedPath
            corpos += (request.body as TextContent).text
            authHeader = request.headers[HttpHeaders.Authorization]
            when (request.url.encodedPath) {
                "/functions/v1/definir-senha" -> respond(
                    """{"ok":true,"precisa_definir_senha":false,"dispositivos_revogados":1,"sessao":null}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/functions/v1/revogar-dispositivos" -> respond(
                    """{"ok":true,"dispositivos_revogados":2}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/rest/v1/rpc/estado_autenticacao" -> respond(
                    """{"autenticado":true,"dispositivo_verificado":true,"precisa_definir_senha":true,"tem_conta":true}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Rota inesperada: ${request.url.encodedPath}")
            }
        }
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            armazenamentoDeSessao = armazenamento,
            engine = engine,
        )
        val servico = ServicoAutenticacao(cliente, dispositivo)

        servico.definirSenha("NovaSenha#2026", manterDispositivoAtual = true, emailAtual = "conta@exemplo.test", refreshToken = "ref-1")
        assertEquals("/functions/v1/definir-senha", caminhos.last())
        assertEquals("Bearer tok-sessao-ativa", authHeader)
        assertTrue(corpos.last().contains("\"manter_dispositivo_atual\":true"))
        assertTrue(corpos.last().contains("\"device_token_atual\":\"tok-30d-atual\""))
        assertEquals("tok-30d-atual", dispositivo.obterToken("conta@exemplo.test"))

        servico.definirSenha("OutraSenha#2026", manterDispositivoAtual = false, emailAtual = "conta@exemplo.test")
        assertEquals(null, dispositivo.obterToken("conta@exemplo.test"))

        // Sem emailAtual: manterDispositivoAtual=true falha fechado sem bater na rede; manterDispositivoAtual=false nao apaga outras contas.
        dispositivo.salvarToken("outra@exemplo.test", "tok-outra-conta")
        val erroSemEmail = runCatching {
            servico.definirSenha("NovaSenha#2026", manterDispositivoAtual = true, emailAtual = null)
        }.exceptionOrNull()
        assertTrue(erroSemEmail is ErroDaApi)
        assertEquals(CodigoErroAPI.NAO_AUTENTICADO, (erroSemEmail as ErroDaApi).codigo)

        servico.definirSenha("NovaSenha#2026", manterDispositivoAtual = false, emailAtual = null)
        assertEquals("tok-outra-conta", dispositivo.obterToken("outra@exemplo.test"))

        dispositivo.salvarToken("conta@exemplo.test", "tok-para-revogar")
        assertEquals(2, servico.revogarDispositivos())
        assertEquals(null, dispositivo.obterToken("conta@exemplo.test"))

        val estado = servico.estadoAutenticacao()
        assertTrue(estado.precisaDefinirSenha)
        assertTrue(estado.dispositivoVerificado)
    }

    @Test
    fun `mapearCodigo converte erros de senha e recovery-only do GoTrue corretamente`() = runTest {
        assertEquals(
            CodigoErroAPI.NAO_AUTENTICADO,
            ClienteSupabase.mapearCodigo("400", HttpStatusCode.BadRequest, "invalid_credentials"),
        )
        assertEquals(
            CodigoErroAPI.NAO_AUTENTICADO,
            ClienteSupabase.mapearCodigo("401", HttpStatusCode.Unauthorized, "reauthentication_needed"),
        )
        assertEquals(
            CodigoErroAPI.CAMPO_INVALIDO,
            ClienteSupabase.mapearCodigo("422", HttpStatusCode.UnprocessableEntity, "weak_password"),
        )
        assertEquals(
            CodigoErroAPI.CAMPO_INVALIDO,
            ClienteSupabase.mapearCodigo("422", HttpStatusCode.UnprocessableEntity, "same_password"),
        )
        assertEquals(
            CodigoErroAPI.NAO_ENCONTRADO,
            ClienteSupabase.mapearCodigo("422", HttpStatusCode.UnprocessableEntity, "otp_disabled"),
        )
        assertEquals(
            CodigoErroAPI.NAO_ENCONTRADO,
            ClienteSupabase.mapearCodigo("404", HttpStatusCode.NotFound, "user_not_found"),
        )
        assertEquals(
            CodigoErroAPI.LIMITE_EXCEDIDO,
            ClienteSupabase.mapearCodigo("429", HttpStatusCode.TooManyRequests, "over_email_send_rate_limit"),
        )
    }

    @Test
    fun `entrarComSenha offline falha rapido com SEM_REDE sem bater na rede`() = runTest {
        var chamadas = 0
        val engine = MockEngine {
            chamadas++
            respond("{}", HttpStatusCode.OK)
        }
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            monitorDeConectividade = MonitorDeConectividadeFalso(StatusConectividade.SEM_CONEXAO),
            engine = engine,
        )
        val servico = ServicoAutenticacao(cliente)

        val erro = runCatching { servico.entrarComSenha("conta@exemplo.test", "Senha#2026") }.exceptionOrNull()

        assertTrue(erro is ErroDaApi)
        assertEquals(CodigoErroAPI.SEM_REDE, (erro as ErroDaApi).codigo)
        assertEquals(0, chamadas)
    }
}
