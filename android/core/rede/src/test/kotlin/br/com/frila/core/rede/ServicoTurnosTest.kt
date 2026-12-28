package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServicoTurnosTest {

    private val turnoJson = """
        {
          "id": "11111111-1111-1111-1111-111111111111",
          "posicao_id": "33333333-3333-3333-3333-333333333333",
          "vaga": {
            "id": "22222222-2222-2222-2222-222222222222",
            "funcao": "garçom",
            "local": "CLS 405 Bloco C",
            "regiao_administrativa": "Plano Piloto",
            "inicio_em": "2026-11-01T21:00:00Z",
            "fim_em": "2026-11-02T03:00:00Z",
            "valor_centavos": 16000
          },
          "contraparte": {
            "id": "e1",
            "tipo": "estabelecimento",
            "nome": "Bar do Zé",
            "reputacao": {
              "positivas": 7,
              "total": 7,
              "turnos_considerados": 7,
              "turnos_realizados": 7
            }
          },
          "contato_visivel_ate": "2026-11-09T03:00:00Z",
          "a_caminho_em": null,
          "checkin_em": null,
          "checkin_tipo": null,
          "checkin_distancia_m": null,
          "checkin_confirmado_em": null,
          "checkout_em": null,
          "checkout_distancia_m": null,
          "verificacao": "pendente",
          "valor_acordado_centavos": 16000,
          "pode_avaliar": false,
          "estado": "confirmada",
          "avaliacao": null,
          "cancelamento": null
        }
    """.trimIndent()

    private fun servicoComTurnos(json: String) = ServicoTurnos(
        ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        ),
    )

    @Test
    fun `checkoutGravado e verdadeiro so para o turno pedido com checkout_em`() = runTest {
        val gravado = turnoJson.replace("\"checkout_em\": null", "\"checkout_em\": \"2026-11-02T03:30:00Z\"")
        val outro = turnoJson.replace("11111111-1111-1111-1111-111111111111", "99999999-9999-9999-9999-999999999999")
        val servico = servicoComTurnos("[$gravado,$outro]")

        assertTrue(servico.checkoutGravado("11111111-1111-1111-1111-111111111111"))
        assertFalse(servico.checkoutGravado("99999999-9999-9999-9999-999999999999"), "turno sem checkout_em")
        assertFalse(servico.checkoutGravado("00000000-0000-0000-0000-000000000000"), "turno que não está na lista")
    }

    @Test
    fun `checkinGravado e verdadeiro so para o turno pedido com checkin_em`() = runTest {
        val gravado = turnoJson.replace("\"checkin_em\": null", "\"checkin_em\": \"2026-11-01T21:00:00Z\"")
        assertTrue(servicoComTurnos("[$gravado]").checkinGravado("11111111-1111-1111-1111-111111111111"))
        val sem = turnoJson.replace(Regex("\"checkin_em\": \"[^\"]*\""), "\"checkin_em\": null")
        assertFalse(servicoComTurnos("[$sem]").checkinGravado("11111111-1111-1111-1111-111111111111"), "turno sem checkin_em")
    }

    @Test
    fun `checkoutGravado propaga a falha da leitura, nunca responde gravado`() = runTest {
        val servico = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine { respond("<html>gateway</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
            ),
        )

        assertTrue(runCatching { servico.checkoutGravado("11111111-1111-1111-1111-111111111111") }.isFailure)
    }

    @Test
    fun `listarMeusTurnos chama GET rpc meus_turnos e decodifica a lista`() = runTest {
        var caminhoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            respond(
                content = "[$turnoJson]",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val turnos = servico.listarMeusTurnos()

        assertEquals("/rest/v1/rpc/meus_turnos", caminhoChamado)
        assertEquals(1, turnos.size)
        assertEquals("confirmada", turnos.first().estado)
        assertEquals("garçom", turnos.first().vaga.funcao)
        assertEquals(16000L, turnos.first().valorAcordadoCentavos)
        assertEquals("11111111-1111-1111-1111-111111111111", turnos.first().id)
    }

    @Test
    fun `contato_visivel_ate e descontinuado no contrato - ausente ou nulo, o turno decodifica`() = runTest {
        // Turno.contato_visivel_ate (0.2.49): opcional e nulável; o servidor que parar de entregar o contato omite ou manda null.
        val semCampo = turnoJson.replace("  \"contato_visivel_ate\": \"2026-11-09T03:00:00Z\",\n", "")
        val comNulo = turnoJson.replace("\"contato_visivel_ate\": \"2026-11-09T03:00:00Z\"", "\"contato_visivel_ate\": null")
        assertTrue(!semCampo.contains("contato_visivel_ate"), "o JSON de teste ficou sem o campo")
        val engine = MockEngine {
            respond(
                content = "[$semCampo, $comNulo]",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine))

        val turnos = servico.listarMeusTurnos()

        assertEquals(2, turnos.size)
        assertNull(turnos[0].contatoVisivelAte)
        assertNull(turnos[1].contatoVisivelAte)
        assertEquals("confirmada", turnos[1].estado)
    }

    @Test
    fun `turno cancelado (RN12) continua na lista, nao e filtrado pelo servico`() = runTest {
        val jsonCancelado = """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "posicao_id": "33333333-3333-3333-3333-333333333333",
              "vaga": {
                "id": "22222222-2222-2222-2222-222222222222",
                "funcao": "garçom",
                "local": "CLS 405 Bloco C",
                "regiao_administrativa": "Plano Piloto",
                "inicio_em": "2026-11-01T21:00:00Z",
                "fim_em": "2026-11-02T03:00:00Z",
                "valor_centavos": 16000
              },
              "contraparte": {
                "id": "e1",
                "tipo": "estabelecimento",
                "nome": "Bar do Zé",
                "reputacao": {
                  "positivas": 7,
                  "total": 7,
                  "turnos_considerados": 7,
                  "turnos_realizados": 7
                }
              },
              "contato_visivel_ate": "2026-11-09T03:00:00Z",
              "a_caminho_em": null,
              "checkin_em": null,
              "checkin_tipo": null,
              "checkin_distancia_m": null,
              "checkin_confirmado_em": null,
              "checkout_em": null,
              "checkout_distancia_m": null,
              "verificacao": "pendente",
              "valor_acordado_centavos": 16000,
              "pode_avaliar": false,
              "estado": "cancelada",
              "avaliacao": null,
              "cancelamento": {
                "causa": "estabelecimento",
                "falta": false,
                "cancelada_em": "2026-11-01T15:00:00Z"
              }
            }
        """.trimIndent()
        val engine = MockEngine {
            respond(
                content = "[$jsonCancelado]",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val turnos = servico.listarMeusTurnos()

        assertEquals(1, turnos.size)
        assertEquals("cancelada", turnos.first().estado)
        assertEquals("estabelecimento", turnos.first().cancelamento?.causa)
        assertEquals(false, turnos.first().cancelamento?.falta)
    }

    @Test
    fun `checkin e avaliacao nulos decodificam sem erro quando ausentes`() = runTest {
        val engine = MockEngine {
            respond(content = "[$turnoJson]", status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val turno = servico.listarMeusTurnos().first()

        assertNull(turno.checkinEm)
        assertNull(turno.avaliacao)
        assertNull(turno.cancelamento)
    }

    @Test
    fun `lista vazia decodifica sem erro`() = runTest {
        val engine = MockEngine {
            respond(content = "[]", status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        assertTrue(servico.listarMeusTurnos().isEmpty())
    }

    @Test
    fun `fazerCheckin chama POST rpc fazer_checkin com o corpo certo e decodifica sucesso geolocalizado`() = runTest {
        var caminhoChamado: String? = null
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = """
                    {
                      "turno_id": "11111111-1111-1111-1111-111111111111",
                      "tipo": "geolocalizado",
                      "verificacao": "verificado",
                      "registrado_em": "2026-11-01T21:05:00Z",
                      "distancia_m": 42
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val resultado = servico.fazerCheckin(
            turnoId = "11111111-1111-1111-1111-111111111111",
            distanciaMetros = 42,
            registradoEm = "2026-11-01T21:05:00Z",
        )

        assertEquals("/rest/v1/rpc/fazer_checkin", caminhoChamado)
        assertTrue(corpoChamado!!.contains("\"distancia_m\":42"))
        assertEquals("geolocalizado", resultado.tipo)
        assertEquals("verificado", resultado.verificacao)
        assertEquals(42, resultado.distanciaM)
    }

    @Test
    fun `fazerCheckin sem localizacao decodifica sucesso manual pendente`() = runTest {
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = """
                    {
                      "turno_id": "11111111-1111-1111-1111-111111111111",
                      "tipo": "manual",
                      "verificacao": "pendente",
                      "registrado_em": "2026-11-01T21:05:00Z",
                      "distancia_m": null
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val resultado = servico.fazerCheckin(
            turnoId = "11111111-1111-1111-1111-111111111111",
            distanciaMetros = null,
            registradoEm = "2026-11-01T21:05:00Z",
        )

        assertTrue(corpoChamado!!.contains("\"distancia_m\":null"))
        assertEquals("manual", resultado.tipo)
        assertEquals("pendente", resultado.verificacao)
        assertNull(resultado.distanciaM)
    }

    @Test
    fun `fazerCheckin fora da janela propaga o codigo de dominio`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"fora_da_janela","message":"toque fora da janela do turno"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val excecao = runCatching {
            servico.fazerCheckin(
                turnoId = "11111111-1111-1111-1111-111111111111",
                distanciaMetros = 10,
                registradoEm = "2026-11-01T21:05:00Z",
            )
        }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.FORA_DA_JANELA, (excecao as ErroDaApi).codigo)
    }

    @Test
    fun `avaliarTurno chama POST rpc avaliar com o corpo certo e decodifica a avaliacao`() = runTest {
        var caminhoChamado: String? = null
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = """
                    {
                      "turno_id": "11111111-1111-1111-1111-111111111111",
                      "resposta": true,
                      "criada_em": "2026-11-02T04:00:00Z"
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val avaliacao = servico.avaliarTurno(turnoId = "11111111-1111-1111-1111-111111111111", resposta = true)

        assertEquals("/rest/v1/rpc/avaliar", caminhoChamado)
        assertTrue(corpoChamado!!.contains("\"resposta\":true"))
        assertEquals("11111111-1111-1111-1111-111111111111", avaliacao.turnoId)
        assertEquals(true, avaliacao.resposta)
    }

    @Test
    fun `avaliarTurno com avaliacao_indisponivel propaga o codigo de dominio`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"avaliacao_indisponivel","message":"antes_do_fim"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val excecao = runCatching {
            servico.avaliarTurno(turnoId = "11111111-1111-1111-1111-111111111111", resposta = true)
        }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.AVALIACAO_INDISPONIVEL, (excecao as ErroDaApi).codigo)
    }

    @Test
    fun `avaliarTurno com avaliacao_ja_registrada propaga o codigo de dominio`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"avaliacao_ja_registrada","message":"resposta diferente da ja gravada"}""",
                status = HttpStatusCode.Conflict,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val servico = ServicoTurnos(cliente)

        val excecao = runCatching {
            servico.avaliarTurno(turnoId = "11111111-1111-1111-1111-111111111111", resposta = false)
        }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.AVALIACAO_JA_REGISTRADA, (excecao as ErroDaApi).codigo)
    }

    @Test
    fun `cancelarPosicao envia posicao e motivo e decodifica falta verdadeira`() = runTest {
        var caminhoChamado: String? = null
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = """
                    {
                      "posicao_id": "33333333-3333-3333-3333-333333333333",
                      "falta": true,
                      "reaberta": true,
                      "nova_posicao_id": "44444444-4444-4444-4444-444444444444"
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val resultado = servico.cancelarPosicao(
            posicaoId = "33333333-3333-3333-3333-333333333333",
            motivo = "Imprevisto pessoal",
        )

        assertEquals("/rest/v1/rpc/cancelar_posicao", caminhoChamado)
        assertTrue(corpoChamado!!.contains("\"posicao_id\":\"33333333-3333-3333-3333-333333333333\""))
        assertTrue(corpoChamado!!.contains("\"motivo\":\"Imprevisto pessoal\""))
        assertTrue(resultado.falta)
        assertTrue(resultado.reaberta)
        assertEquals("44444444-4444-4444-4444-444444444444", resultado.novaPosicaoId)
    }

    @Test
    fun `cancelarPosicao decodifica cancelamento sem falta`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "posicao_id": "33333333-3333-3333-3333-333333333333",
                      "falta": false,
                      "reaberta": false,
                      "nova_posicao_id": null
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val resultado = servico.cancelarPosicao("33333333-3333-3333-3333-333333333333", "Imprevisto pessoal")

        assertEquals(false, resultado.falta)
        assertEquals(false, resultado.reaberta)
        assertNull(resultado.novaPosicaoId)
    }

    @Test
    fun `cancelarPosicao 409 propaga posicao nao cancelavel`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"posicao_nao_cancelavel","message":"turno em andamento"}""",
                status = HttpStatusCode.Conflict,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val excecao = runCatching { servico.cancelarPosicao("p1", "Imprevisto pessoal") }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.POSICAO_NAO_CANCELAVEL, (excecao as ErroDaApi).codigo)
    }

    @Test
    fun `cancelarPosicao 422 propaga campo invalido`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"campo_invalido","message":"motivo recusado","details":"motivo"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val excecao = runCatching { servico.cancelarPosicao("p1", "motivo bloqueado") }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.CAMPO_INVALIDO, (excecao as ErroDaApi).codigo)
        assertEquals("motivo", excecao.detalhes)
    }

    @Test
    fun `abrirSuporte chama POST rpc abrir_suporte com o corpo certo e decodifica o protocolo`() = runTest {
        var caminhoChamado: String? = null
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = """
                    {
                      "ocorrencia_id": "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88",
                      "tipo": "suporte",
                      "criada_em": "2026-10-08T14:00:00Z",
                      "prazo_resposta_ate": "2026-10-15"
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val protocolo = servico.abrirSuporte(turnoId = "t-1", categoria = "seguranca", chave = "chave-1")

        assertEquals("/rest/v1/rpc/abrir_suporte", caminhoChamado)
        assertTrue(corpoChamado!!.contains("\"turno_id\":\"t-1\""))
        assertTrue(corpoChamado!!.contains("\"categoria\":\"seguranca\""))
        assertTrue(corpoChamado!!.contains("\"chave\":\"chave-1\""))
        assertEquals("6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", protocolo.ocorrenciaId)
        assertEquals("suporte", protocolo.tipo)
    }

    @Test
    fun `abrirSuporte com campo_invalido propaga o codigo de dominio`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"campo_invalido","message":"categoria fora do enum","details":"categoria"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val excecao = runCatching {
            servico.abrirSuporte(turnoId = "t-1", categoria = "invalida", chave = "chave-1")
        }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.CAMPO_INVALIDO, (excecao as ErroDaApi).codigo)
        assertEquals("categoria", excecao.detalhes)
    }

    @Test
    fun `abrirSuporte com limite_excedido propaga o codigo de dominio`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":"limite_excedido","message":"maximo de chamados diarios atingido"}""",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoTurnos(
            ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine),
        )

        val excecao = runCatching {
            servico.abrirSuporte(turnoId = "t-1", categoria = "outro", chave = "chave-1")
        }.exceptionOrNull()

        assertTrue(excecao is ErroDaApi)
        assertEquals(CodigoErroAPI.LIMITE_EXCEDIDO, (excecao as ErroDaApi).codigo)
    }

    private fun servicoQueResponde(
        status: HttpStatusCode,
        conteudo: String,
        aoReceber: (io.ktor.client.request.HttpRequestData) -> Unit = {},
    ): ServicoTurnos {
        val engine = MockEngine { request ->
            aoReceber(request)
            respond(conteudo, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return ServicoTurnos(ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine))
    }

    @Test
    fun `confirmarCheckinManual faz POST com turno_id e decodifica o registro verificado`() = runTest {
        var metodo: HttpMethod? = null
        var caminho: String? = null
        var corpo: kotlinx.serialization.json.JsonObject? = null
        val servico = servicoQueResponde(
            HttpStatusCode.OK,
            """{"turno_id":"t1","tipo":"manual","verificacao":"verificado","registrado_em":"2026-11-12T21:05:00Z","distancia_m":null}""",
        ) { request ->
            metodo = request.method
            caminho = request.url.encodedPath
            corpo = ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject
        }

        val resultado = servico.confirmarCheckinManual("t1").getOrThrow()

        assertEquals(HttpMethod.Post, metodo)
        assertEquals("/rest/v1/rpc/confirmar_checkin_manual", caminho)
        assertEquals(setOf("turno_id"), corpo!!.keys)
        assertEquals("t1", corpo!!["turno_id"]!!.jsonPrimitive.content)
        assertEquals("verificado", resultado.verificacao)
        assertEquals("manual", resultado.tipo)
        assertNull(resultado.distanciaM)
    }

    @Test
    fun `confirmarCheckinManual devolve falha com o codigo de cada recusa do contrato, sem lancar`() = runTest {
        val casos = listOf(
            Pair(HttpStatusCode.Conflict to "checkin_pendente", CodigoErroAPI.CHECKIN_PENDENTE),
            Pair(HttpStatusCode.Conflict to "checkin_ja_confirmado", CodigoErroAPI.CHECKIN_JA_CONFIRMADO),
            Pair(HttpStatusCode.NotFound to "nao_encontrado", CodigoErroAPI.NAO_ENCONTRADO),
            Pair(HttpStatusCode.Forbidden to "sem_permissao", CodigoErroAPI.SEM_PERMISSAO),
        )
        for ((resposta, esperado) in casos) {
            val servico = servicoQueResponde(resposta.first, """{"code":"${resposta.second}","message":"x"}""")

            val resultado = servico.confirmarCheckinManual("t1")

            assertTrue(resultado.isFailure, resposta.second)
            assertEquals(esperado, (resultado.exceptionOrNull() as ErroDaApi).codigo, resposta.second)
        }
    }

    @Test
    fun `confirmarCheckinManual devolve falha quando o corpo nao e JSON, sem lancar`() = runTest {
        val resultado = servicoQueResponde(HttpStatusCode.OK, "<html>gateway</html>").confirmarCheckinManual("t1")

        assertTrue(resultado.isFailure)
        assertTrue(resultado.exceptionOrNull() !is ErroDaApi)
    }

    // ---- L1-5: gerar_codigo_checkin (0.2.68) ----

    @Test
    fun `gerarCodigoCheckin faz POST so com turno_id e preserva o zero a esquerda do codigo`() = runTest {
        var metodo: HttpMethod? = null
        var caminho: String? = null
        var corpo: kotlinx.serialization.json.JsonObject? = null
        val servico = servicoQueResponde(
            HttpStatusCode.OK,
            """{"turno_id":"t1","codigo":"049215","expira_em":"2026-11-12T21:05:00+00:00","segundos_restantes":272}""",
        ) { request ->
            metodo = request.method
            caminho = request.url.encodedPath
            corpo = ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject
        }

        val codigo = servico.gerarCodigoCheckin("t1").getOrThrow()

        assertEquals(HttpMethod.Post, metodo)
        assertEquals("/rest/v1/rpc/gerar_codigo_checkin", caminho)
        assertEquals(setOf("turno_id"), corpo!!.keys)
        assertEquals("t1", corpo!!["turno_id"]!!.jsonPrimitive.content)
        assertEquals("049215", codigo.codigo)
        assertEquals(272, codigo.segundosRestantes)
        assertEquals("t1", codigo.turnoId)
    }

    @Test
    fun `gerarCodigoCheckin devolve falha com o codigo de cada recusa do contrato, sem lancar`() = runTest {
        val casos = listOf(
            Triple(HttpStatusCode.Conflict, "checkin_pendente", CodigoErroAPI.CHECKIN_PENDENTE),
            Triple(HttpStatusCode.Conflict, "checkin_ja_confirmado", CodigoErroAPI.CHECKIN_JA_CONFIRMADO),
            Triple(HttpStatusCode.UnprocessableEntity, "fora_da_janela", CodigoErroAPI.FORA_DA_JANELA),
            Triple(HttpStatusCode.NotFound, "nao_encontrado", CodigoErroAPI.NAO_ENCONTRADO),
            Triple(HttpStatusCode.Forbidden, "sem_permissao", CodigoErroAPI.SEM_PERMISSAO),
            Triple(HttpStatusCode.Unauthorized, "nao_autenticado", CodigoErroAPI.NAO_AUTENTICADO),
        )
        for ((status, codigo, esperado) in casos) {
            val resultado = servicoQueResponde(status, """{"code":"$codigo","message":"x"}""").gerarCodigoCheckin("t1")

            assertTrue(resultado.isFailure, codigo)
            assertEquals(esperado, (resultado.exceptionOrNull() as ErroDaApi).codigo, codigo)
        }
    }

    @Test
    fun `gerarCodigoCheckin guarda o codigo original e os detalhes de codigo_bloqueado e de recurso_desligado`() = runTest {
        val bloqueado = servicoQueResponde(
            HttpStatusCode.Conflict,
            """{"code":"codigo_bloqueado","message":"x","details":"encerrado"}""",
        ).gerarCodigoCheckin("t1").exceptionOrNull() as ErroDaApi
        val desligado = servicoQueResponde(
            HttpStatusCode.Forbidden,
            """{"code":"sem_permissao","message":"x","details":"recurso_desligado"}""",
        ).gerarCodigoCheckin("t1").exceptionOrNull() as ErroDaApi

        assertEquals("codigo_bloqueado", bloqueado.codigoOriginal)
        assertEquals("encerrado", bloqueado.detalhes)
        assertEquals(CodigoErroAPI.SEM_PERMISSAO, desligado.codigo)
        assertEquals("recurso_desligado", desligado.detalhes)
    }

    @Test
    fun `gerarCodigoCheckin devolve falha quando o corpo nao e JSON, sem lancar`() = runTest {
        val resultado = servicoQueResponde(HttpStatusCode.OK, "<html>gateway</html>").gerarCodigoCheckin("t1")

        assertTrue(resultado.isFailure)
        assertTrue(resultado.exceptionOrNull() !is ErroDaApi)
    }

    // ---- L1-4: fazer_checkout e validar_codigo_checkin ----

    private val registroJson =
        """{"turno_id":"t1","tipo":"codigo","verificacao":"verificado","registrado_em":"2026-11-12T21:05:00Z","distancia_m":30}"""

    private class Chamada(var metodo: HttpMethod? = null, var caminho: String? = null, var corpo: kotlinx.serialization.json.JsonObject? = null, var vezes: Int = 0)

    private fun servicoQueGrava(status: HttpStatusCode, conteudo: String, chamada: Chamada): ServicoTurnos {
        val engine = MockEngine { request ->
            chamada.vezes++
            chamada.metodo = request.method
            chamada.caminho = request.url.encodedPath
            chamada.corpo = ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(conteudo, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return ServicoTurnos(ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine))
    }

    @Test
    fun `fazerCheckout faz POST com turno_id, distancia_m e registrado_em e decodifica o registro`() = runTest {
        val chamada = Chamada()
        val servico = servicoQueGrava(HttpStatusCode.OK, registroJson, chamada)

        val resultado = servico.fazerCheckout("t1", distanciaMetros = 42, registradoEm = "2026-11-12T21:05:00Z")

        assertEquals(HttpMethod.Post, chamada.metodo)
        assertEquals("/rest/v1/rpc/fazer_checkout", chamada.caminho)
        assertEquals(setOf("turno_id", "distancia_m", "registrado_em"), chamada.corpo!!.keys)
        assertEquals("42", chamada.corpo!!["distancia_m"]!!.jsonPrimitive.content)
        assertEquals("2026-11-12T21:05:00Z", chamada.corpo!!["registrado_em"]!!.jsonPrimitive.content)
        assertEquals("verificado", resultado.verificacao)
    }

    @Test
    fun `fazerCheckout sem localizacao manda distancia_m nulo`() = runTest {
        val chamada = Chamada()
        val servico = servicoQueGrava(HttpStatusCode.OK, registroJson, chamada)

        servico.fazerCheckout("t1", distanciaMetros = null, registradoEm = "2026-11-12T21:05:00Z")

        assertTrue(chamada.corpo!!.containsKey("distancia_m"))
        assertTrue(chamada.corpo!!["distancia_m"] is kotlinx.serialization.json.JsonNull)
    }

    @Test
    fun `fazerCheckout lanca o codigo de cada recusa do contrato`() = runTest {
        val casos = listOf(
            Triple(HttpStatusCode.Conflict, "checkin_pendente", CodigoErroAPI.CHECKIN_PENDENTE),
            Triple(HttpStatusCode.UnprocessableEntity, "fora_da_janela", CodigoErroAPI.FORA_DA_JANELA),
            Triple(HttpStatusCode.UnprocessableEntity, "registro_no_futuro", CodigoErroAPI.REGISTRO_NO_FUTURO),
            Triple(HttpStatusCode.NotFound, "nao_encontrado", CodigoErroAPI.NAO_ENCONTRADO),
        )
        for ((status, codigo, esperado) in casos) {
            val servico = servicoQueResponde(status, """{"code":"$codigo","message":"x"}""")

            val erro = runCatching { servico.fazerCheckout("t1", null, "2026-11-12T21:05:00Z") }.exceptionOrNull()

            assertEquals(esperado, (erro as ErroDaApi).codigo, codigo)
        }
    }

    @Test
    fun `validarCodigoCheckin faz POST com turno_id, codigo e distancia_m e decodifica o registro por codigo`() = runTest {
        val chamada = Chamada()
        val servico = servicoQueGrava(HttpStatusCode.OK, registroJson, chamada)

        val resultado = servico.validarCodigoCheckin("t1", "049215", distanciaMetros = 30).getOrThrow()

        assertEquals(HttpMethod.Post, chamada.metodo)
        assertEquals("/rest/v1/rpc/validar_codigo_checkin", chamada.caminho)
        assertEquals(setOf("turno_id", "codigo", "distancia_m"), chamada.corpo!!.keys)
        assertEquals("049215", chamada.corpo!!["codigo"]!!.jsonPrimitive.content)
        assertEquals("30", chamada.corpo!!["distancia_m"]!!.jsonPrimitive.content)
        assertEquals("codigo", resultado.tipo)
        assertEquals("verificado", resultado.verificacao)
    }

    @Test
    fun `validarCodigoCheckin sem localizacao manda distancia_m nulo, o campo e obrigatorio`() = runTest {
        val chamada = Chamada()
        val servico = servicoQueGrava(HttpStatusCode.OK, registroJson, chamada)

        servico.validarCodigoCheckin("t1", "049215", distanciaMetros = null)

        assertTrue(chamada.corpo!!["distancia_m"] is kotlinx.serialization.json.JsonNull)
    }

    @Test
    fun `validarCodigoCheckin devolve falha com o codigo cru de cada recusa, sem lancar`() = runTest {
        val casos = listOf(
            Triple(HttpStatusCode.UnprocessableEntity, "codigo_invalido", null),
            Triple(HttpStatusCode.Conflict, "codigo_bloqueado", "temporario"),
            Triple(HttpStatusCode.Conflict, "codigo_bloqueado", "encerrado"),
            Triple(HttpStatusCode.UnprocessableEntity, "fora_do_raio", null),
            Triple(HttpStatusCode.UnprocessableEntity, "sem_localizacao", null),
            Triple(HttpStatusCode.Conflict, "checkin_ja_confirmado", null),
        )
        for ((status, codigo, detalhes) in casos) {
            val extra = detalhes?.let { ""","details":"$it"""" } ?: ""
            val servico = servicoQueResponde(status, """{"code":"$codigo","message":"x"$extra}""")

            val resultado = servico.validarCodigoCheckin("t1", "049215", 30)

            val erro = resultado.exceptionOrNull() as ErroDaApi
            assertEquals(codigo, erro.codigoOriginal)
            assertEquals(detalhes, erro.detalhes)
        }
    }

    @Test
    fun `validarCodigoCheckin nunca repete sozinho, nem em falha do servidor`() = runTest {
        val chamada = Chamada()
        val servico = servicoQueGrava(HttpStatusCode.ServiceUnavailable, """{"code":"x","message":"fora do ar"}""", chamada)

        val resultado = servico.validarCodigoCheckin("t1", "049215", 30)

        assertTrue(resultado.isFailure)
        assertEquals(1, chamada.vezes)
    }

    @Test
    fun `validarCodigoCheckin devolve falha quando o corpo nao e JSON, sem lancar`() = runTest {
        val resultado = servicoQueResponde(HttpStatusCode.OK, "<html>gateway</html>").validarCodigoCheckin("t1", "049215", 30)

        assertTrue(resultado.isFailure)
        assertTrue(resultado.exceptionOrNull() !is ErroDaApi)
    }

    @Test
    fun `turnoConfirmadoNaVaga devolve o id so para turno ativo na mesma vaga`() = runTest {
        val vagaId = "22222222-2222-2222-2222-222222222222"
        val cancelado = turnoJson
            .replace("11111111-1111-1111-1111-111111111111", "44444444-4444-4444-4444-444444444444")
            .replace("\"estado\": \"confirmada\"", "\"estado\": \"cancelada\"")
        val outraVaga = turnoJson
            .replace("11111111-1111-1111-1111-111111111111", "55555555-5555-5555-5555-555555555555")
            .replace(vagaId, "66666666-6666-6666-6666-666666666666")

        assertEquals("11111111-1111-1111-1111-111111111111", servicoComTurnos("[$turnoJson]").turnoConfirmadoNaVaga(vagaId))
        assertNull(servicoComTurnos("[$cancelado]").turnoConfirmadoNaVaga(vagaId))
        assertNull(servicoComTurnos("[$outraVaga]").turnoConfirmadoNaVaga(vagaId))
        assertNull(servicoComTurnos("[]").turnoConfirmadoNaVaga(vagaId))
    }

    @Test
    fun `turnoConfirmadoNaVaga propaga erro da leitura`() = runTest {
        val servico = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine { respond("<html>502</html>", HttpStatusCode.BadGateway, headersOf(HttpHeaders.ContentType, "application/json")) },
            ),
        )

        assertTrue(runCatching { servico.turnoConfirmadoNaVaga("22222222-2222-2222-2222-222222222222") }.isFailure)
    }

    @Test
    fun `exportarTurnos envia corpo JSON e devolve bytes do PDF quando 200 application pdf`() = runTest {
        val pdfBytes = "%PDF-1.4\nconteudo-teste\n".toByteArray()
        var corpoEnviado = ""
        var urlChamada = ""
        val servico = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine { pedido ->
                    urlChamada = pedido.url.toString()
                    corpoEnviado = when (val body = pedido.body) {
                        is TextContent -> body.text
                        is io.ktor.http.content.OutgoingContent.ByteArrayContent -> body.bytes().decodeToString()
                        else -> error("Body inesperado: ${body::class}")
                    }
                    respond(
                        content = pdfBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/pdf; charset=binary"),
                    )
                },
            ),
        )

        val resultado = servico.exportarTurnos(
            de = "2026-10-01T03:00:00Z",
            ate = "2026-10-04T02:59:59Z",
            formato = "pdf",
            estabelecimentoId = "casa-1",
        )

        assertTrue(urlChamada.endsWith("/functions/v1/exportar-turnos"))
        assertTrue(corpoEnviado.contains("\"formato\":\"pdf\""))
        assertTrue(corpoEnviado.contains("\"estabelecimento_id\":\"casa-1\""))
        assertTrue(corpoEnviado.contains("\"de\":\"2026-10-01T03:00:00Z\""))
        assertTrue(corpoEnviado.contains("\"ate\":\"2026-10-04T02:59:59Z\""))
        assertEquals(ResultadoExportacaoTurnos.Arquivo(pdfBytes), resultado)
    }

    @Test
    fun `exportarTurnos mapeia 204 para SemTurnos`() = runTest {
        val servico = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine { respond(content = ByteArray(0), status = HttpStatusCode.NoContent) },
            ),
        )

        val resultado = servico.exportarTurnos(formato = "pdf", estabelecimentoId = "casa-1")

        assertEquals(ResultadoExportacaoTurnos.SemTurnos, resultado)
    }

    @Test
    fun `exportarTurnos recusa 200 com Content-Type invalido ou corpo vazio`() = runTest {
        val servicoJson = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine {
                    respond(
                        content = """{"erro":"inesperado"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )
        val erroTipo = runCatching { servicoJson.exportarTurnos(formato = "pdf", estabelecimentoId = "casa-1") }.exceptionOrNull() as ErroDaApi
        assertEquals(br.com.frila.core.dominio.modelo.CodigoErroAPI.RESPOSTA_INVALIDA, erroTipo.codigo)

        val servicoVazio = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine {
                    respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/pdf"),
                    )
                },
            ),
        )
        val erroVazio = runCatching { servicoVazio.exportarTurnos(formato = "pdf", estabelecimentoId = "casa-1") }.exceptionOrNull() as ErroDaApi
        assertEquals(br.com.frila.core.dominio.modelo.CodigoErroAPI.RESPOSTA_INVALIDA, erroVazio.codigo)
    }

    @Test
    fun `exportarTurnos propaga 422 intervalo_maximo_excedido como ErroDaApi`() = runTest {
        val servico = ServicoTurnos(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                engine = MockEngine {
                    respond(
                        content = """{"code":"intervalo_maximo_excedido","message":"Intervalo acima de 30 dias"}""",
                        status = HttpStatusCode.UnprocessableEntity,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
        )

        val erro = runCatching { servico.exportarTurnos(formato = "pdf", estabelecimentoId = "casa-1") }.exceptionOrNull() as ErroDaApi
        assertEquals("intervalo_maximo_excedido", erro.codigoOriginal)
    }
}
