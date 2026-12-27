package br.com.frila.feature.suporte

import androidx.lifecycle.SavedStateHandle
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.DenunciarDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ProtocoloDto
import br.com.frila.core.rede.ServicoConfianca
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DenunciaViewModelTest {

    private val alvoId = "11111111-1111-1111-1111-111111111111"
    private val relatoOk = "Relato com mais de dez caracteres."

    private val protocolo = ProtocoloDto(
        ocorrenciaId = "6f1c2a4e-1111-2222-3333-444455556666",
        tipo = "denuncia",
        criadaEm = "2026-11-10T12:00:00Z",
        prazoRespostaAte = "2026-11-17",
    )
    private val bloqueio = BloqueioDto("estabelecimento", alvoId, "2026-11-10T12:00:00Z")

    private fun erro(codigo: CodigoErroAPI, detalhes: String? = null) =
        ErroDaApi(codigo = codigo, codigoOriginal = codigo.name.lowercase(), detalhes = detalhes, mensagemCrua = "x")

    private class Fabrica {
        var contador = 0
        val corpos = mutableListOf<DenunciarDto>()
    }

    private fun viewModel(
        fabrica: Fabrica = Fabrica(),
        turnoId: String? = null,
        chamadaId: String? = null,
        fotoId: String? = null,
        vagaId: String? = null,
        enviarVagaId: Boolean = false,
        motivo: MotivoDenuncia? = MotivoDenuncia.ASSEDIO,
        bloquear: suspend (String, String) -> BloqueioDto = { _, _ -> bloqueio },
        estadoSalvo: SavedStateHandle = SavedStateHandle(),
        gerarChave: () -> String = { "chave-${++fabrica.contador}" },
        denunciar: suspend (DenunciarDto) -> ProtocoloDto = { protocolo },
    ) = DenunciaViewModel(
        alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
        alvoId = alvoId,
        denunciar = { corpo -> fabrica.corpos += corpo; denunciar(corpo) },
        bloquear = bloquear,
        turnoId = turnoId,
        chamadaId = chamadaId,
        fotoId = fotoId,
        vagaId = vagaId,
        enviarVagaId = enviarVagaId,
        gerarChave = gerarChave,
        escopo = CoroutineScope(Dispatchers.Unconfined),
        estadoSalvo = estadoSalvo,
    ).also { vm -> motivo?.let(vm::escolherMotivo) }

    @Test
    fun `relato com menos de 10 caracteres nao sai e mostra o minimo`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica)
        vm.editarRelato("curto")
        assertFalse(vm.estado.value.podeEnviar)

        vm.enviarDenuncia().join()

        assertTrue(fabrica.corpos.isEmpty())
        assertEquals(TextosSuporte.RELATO_MINIMO, vm.estado.value.erroDenuncia)
    }

    @Test
    fun `espacos nao contam para o minimo e o relato sai aparado`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica)
        vm.editarRelato("   123456789   ")
        assertFalse(vm.estado.value.relatoValido)

        vm.editarRelato("  $relatoOk  ")
        vm.enviarDenuncia().join()

        assertEquals(relatoOk, fabrica.corpos.single().relato)
    }

    @Test
    fun `envia alvo, motivo, turno e chamada e guarda o protocolo`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, turnoId = "turno-1", chamadaId = "chamada-1")
        vm.escolherMotivo(MotivoDenuncia.RISCO_SEGURANCA)
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()

        val corpo = fabrica.corpos.single()
        assertEquals("estabelecimento", corpo.alvoTipo)
        assertEquals(alvoId, corpo.alvoId)
        assertEquals("risco_seguranca", corpo.motivo)
        assertEquals("turno-1", corpo.turnoId)
        assertEquals("chamada-1", corpo.chamadaId)
        assertEquals(protocolo, vm.estado.value.protocolo)
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `sem associacao, turno e chamada vao nulos`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica)
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()

        assertNull(fabrica.corpos.single().turnoId)
        assertNull(fabrica.corpos.single().chamadaId)
    }

    @Test
    fun `reenviar o mesmo conteudo depois de falha reutiliza a chave, editar gera outra`() = runBlocking {
        val fabrica = Fabrica()
        var falhar = true
        val vm = viewModel(fabrica, denunciar = { if (falhar) throw erro(CodigoErroAPI.SEM_REDE) else protocolo })
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()
        vm.enviarDenuncia().join()
        assertEquals(TextosSuporte.ERRO_SEM_REDE, vm.estado.value.erroDenuncia)
        vm.editarRelato("$relatoOk Mais um detalhe.")
        vm.enviarDenuncia().join()
        falhar = false
        vm.enviarDenuncia().join()

        assertEquals(listOf("chave-1", "chave-1", "chave-2", "chave-2"), fabrica.corpos.map { it.chave })
    }

    @Test
    fun `com foto e a opcao ligada, midia_id e o foto_id do perfil`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, fotoId = "foto-1")
        assertTrue(vm.podeDenunciarFoto)
        vm.editarRelato(relatoOk)
        vm.marcarSobreAFoto(true)

        vm.enviarDenuncia().join()

        assertEquals("foto-1", fabrica.corpos.single().midiaId)
    }

    @Test
    fun `com foto e a opcao desligada, a denuncia e sobre o perfil, sem midia_id`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, fotoId = "foto-1")
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()

        assertFalse(vm.estado.value.sobreAFoto)
        assertNull(fabrica.corpos.single().midiaId)
    }

    @Test
    fun `sem foto no perfil nao ha o que denunciar e a opcao nao liga`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, fotoId = null)
        vm.editarRelato(relatoOk)
        vm.marcarSobreAFoto(true)

        vm.enviarDenuncia().join()

        assertFalse(vm.podeDenunciarFoto)
        assertFalse(vm.estado.value.sobreAFoto)
        assertNull(fabrica.corpos.single().midiaId)
    }

    @Test
    fun `ligar a foto depois de uma falha muda o corpo e gera outra chave, repetir igual mantem`() = runBlocking {
        val fabrica = Fabrica()
        var falhar = true
        val vm = viewModel(fabrica, fotoId = "foto-1", denunciar = { if (falhar) throw erro(CodigoErroAPI.SEM_REDE) else protocolo })
        vm.editarRelato(relatoOk)
        vm.enviarDenuncia().join()
        vm.enviarDenuncia().join()
        vm.marcarSobreAFoto(true)
        falhar = false
        vm.enviarDenuncia().join()

        assertEquals(listOf("chave-1", "chave-1", "chave-2"), fabrica.corpos.map { it.chave })
        assertEquals(listOf(null, null, "foto-1"), fabrica.corpos.map { it.midiaId })
    }

    @Test
    fun `a opcao da foto nao muda com o envio em voo nem depois do protocolo`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, fotoId = "foto-1")
        vm.editarRelato(relatoOk)
        vm.enviarDenuncia().join()

        vm.marcarSobreAFoto(true)

        assertNotNull(vm.estado.value.protocolo)
        assertFalse(vm.estado.value.sobreAFoto)
    }

    @Test
    fun `trocar o motivo tambem gera outra chave`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, denunciar = { throw erro(CodigoErroAPI.SEM_REDE) })
        vm.editarRelato(relatoOk)
        vm.enviarDenuncia().join()
        vm.escolherMotivo(MotivoDenuncia.OUTRO)
        vm.enviarDenuncia().join()

        assertNotEquals(fabrica.corpos[0].chave, fabrica.corpos[1].chave)
    }

    @Test
    fun `segundo toque durante o envio e depois do protocolo nao abre outra denuncia`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, denunciar = { liberar.await(); protocolo })
        vm.editarRelato(relatoOk)

        val primeiro = vm.enviarDenuncia()
        assertTrue(vm.estado.value.enviando)
        val segundo = vm.enviarDenuncia()
        liberar.complete(Unit)
        withTimeout(5_000) { primeiro.join(); segundo.join() }
        vm.enviarDenuncia().join()

        assertEquals(1, fabrica.corpos.size)
    }

    @Test
    fun `mapeia os erros da API para mensagens e libera a tela`() = runBlocking {
        val casos = listOf(
            erro(CodigoErroAPI.SEM_REDE) to TextosSuporte.ERRO_SEM_REDE,
            erro(CodigoErroAPI.CAMPO_INVALIDO, "relato") to TextosSuporte.RELATO_MINIMO,
            erro(CodigoErroAPI.CAMPO_OBRIGATORIO, "relato") to TextosSuporte.RELATO_MINIMO,
            erro(CodigoErroAPI.CAMPO_INVALIDO, "chamada_id") to TextosSuporte.ERRO_DADOS,
            erro(CodigoErroAPI.NAO_ENCONTRADO) to TextosSuporte.INDISPONIVEL,
            erro(CodigoErroAPI.CONTA_SUSPENSA) to TextosSuporte.ERRO_GENERICO,
        )
        casos.forEach { (falha, mensagem) ->
            val vm = viewModel(denunciar = { throw falha })
            vm.editarRelato(relatoOk)
            vm.enviarDenuncia().join()
            assertEquals(mensagem, vm.estado.value.erroDenuncia, "${falha.codigo} ${falha.detalhes}")
            assertFalse(vm.estado.value.enviando)
            assertNull(vm.estado.value.protocolo)
        }
    }

    @Test
    fun `excecao que nao e ErroDaApi nao deixa a tela travada em enviando`() = runBlocking {
        val vm = viewModel(denunciar = { throw IllegalStateException("html do gateway") })
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()

        assertFalse(vm.estado.value.enviando)
        assertTrue(vm.estado.value.respostaPerdidaDenuncia)
        assertNull(vm.estado.value.erroDenuncia)
    }

    @Test
    fun `bloqueio so acontece depois do dialogo e cancelar nao chama a API`() = runBlocking {
        var chamadas = 0
        val vm = viewModel(bloquear = { _, _ -> chamadas++; bloqueio })

        vm.abrirDialogoBloqueio()
        assertTrue(vm.estado.value.dialogoBloqueioAberto)
        assertEquals(0, chamadas)
        vm.cancelarBloqueio()

        assertFalse(vm.estado.value.dialogoBloqueioAberto)
        assertFalse(vm.estado.value.bloqueado)
        assertEquals(0, chamadas)
    }

    @Test
    fun `confirmar bloqueia o par certo uma vez e nao repete`() = runBlocking {
        val chamadas = mutableListOf<Pair<String, String>>()
        val vm = viewModel(bloquear = { tipo, id -> chamadas += tipo to id; bloqueio })

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()
        vm.confirmarBloqueio().join()
        vm.abrirDialogoBloqueio()

        assertEquals(listOf("estabelecimento" to alvoId), chamadas)
        assertTrue(vm.estado.value.bloqueado)
        assertFalse(vm.estado.value.dialogoBloqueioAberto)
    }

    @Test
    fun `falha no bloqueio mostra o erro, nao marca bloqueado e permite tentar de novo`() = runBlocking {
        var falhar = true
        val vm = viewModel(bloquear = { _, _ -> if (falhar) throw erro(CodigoErroAPI.SEM_REDE) else bloqueio })

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertEquals(TextosSuporte.ERRO_SEM_REDE, vm.estado.value.erroBloqueio)
        assertFalse(vm.estado.value.bloqueado)
        assertFalse(vm.estado.value.bloqueando)

        falhar = false
        vm.abrirDialogoBloqueio()
        assertNull(vm.estado.value.erroBloqueio)
        vm.confirmarBloqueio().join()
        assertTrue(vm.estado.value.bloqueado)
    }

    @Test
    fun `protocolo curto e prazo seguem as regras do contrato`() {
        assertEquals("6F1C2A4E", protocolo.protocoloCurto)
        assertEquals("17/11/2026", formatarPrazo("2026-11-17"))
        assertEquals("17/11/2026", formatarPrazo("2026-11-17T12:00:00Z"))
        assertEquals("amanhã", formatarPrazo("amanhã"))
    }

    @Test
    fun `contra o ServicoConfianca real o corpo sai no formato do contrato`() = runBlocking {
        var corpoDenuncia: kotlinx.serialization.json.JsonObject? = null
        var corpoBloqueio: kotlinx.serialization.json.JsonObject? = null
        val engine = MockEngine { request ->
            val json = ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject
            if (request.url.encodedPath.endsWith("/denunciar")) {
                corpoDenuncia = json
                respond(
                    """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                corpoBloqueio = json
                respond(
                    """{"alvo_tipo":"estabelecimento","alvo_id":"$alvoId","criado_em":"2026-11-10T12:00:00Z"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val servico = ServicoConfianca(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        val vm = DenunciaViewModel(
            alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
            alvoId = alvoId,
            denunciar = servico::denunciar,
            bloquear = servico::bloquear,
            chamadaId = "33333333-3333-3333-3333-333333333333",
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()
        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertEquals("33333333-3333-3333-3333-333333333333", corpoDenuncia!!["chamada_id"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, corpoDenuncia!!["turno_id"])
        assertEquals("assedio", corpoDenuncia!!["motivo"]!!.jsonPrimitive.content)
        assertEquals(36, corpoDenuncia!!["chave"]!!.jsonPrimitive.content.length)
        assertEquals(setOf("alvo_tipo", "alvo_id"), corpoBloqueio!!.keys)
        assertEquals("6F1C2A4E", vm.estado.value.protocolo!!.protocoloCurto)
        assertTrue(vm.estado.value.bloqueado)
    }

    @Test
    fun `sem chamada, contra o ServicoConfianca real o corpo vai sem chamada_id`() = runBlocking {
        var corpoDenuncia: kotlinx.serialization.json.JsonObject? = null
        val vm = viewModelComServicoReal(MockEngine { request ->
            corpoDenuncia = ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(
                """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()

        // Com "chamada_id": null o servidor de hoje responde 404 PGRST202: sem chamada, o campo não vai.
        assertFalse(corpoDenuncia!!.containsKey("chamada_id"))
        assertEquals("estabelecimento", corpoDenuncia!!["alvo_tipo"]!!.jsonPrimitive.content)
        assertEquals("6F1C2A4E", vm.estado.value.protocolo!!.protocoloCurto)
    }

    private fun viewModelComServicoReal(engine: MockEngine) = ServicoConfianca(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine),
    ).let { servico ->
        DenunciaViewModel(
            alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
            alvoId = alvoId,
            denunciar = servico::denunciar,
            bloquear = servico::bloquear,
            gerarChave = { "chave-1" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private val html = headersOf(HttpHeaders.ContentType, "text/html")

    @Test
    fun `bloqueio com resposta nao JSON vira duvida, libera a tela e deixa tentar de novo`() = runBlocking {
        var gateway = true
        val vm = viewModelComServicoReal(MockEngine {
            if (gateway) respond("<html>502 Bad Gateway</html>", HttpStatusCode.OK, html)
            else respond("""{"alvo_tipo":"estabelecimento","alvo_id":"$alvoId","criado_em":"2026-11-10T12:00:00Z"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertTrue(vm.estado.value.respostaPerdidaBloqueio)
        assertNull(vm.estado.value.erroBloqueio)
        assertFalse(vm.estado.value.bloqueando)
        assertFalse(vm.estado.value.bloqueado)

        gateway = false
        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()
        assertTrue(vm.estado.value.bloqueado)
        assertFalse(vm.estado.value.respostaPerdidaBloqueio)
        assertNull(vm.estado.value.erroBloqueio)
    }

    @Test
    fun `bloqueio com erro 502 em HTML vira duvida`() = runBlocking {
        val vm = viewModelComServicoReal(MockEngine { respond("<html>502</html>", HttpStatusCode.BadGateway, html) })

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertTrue(vm.estado.value.respostaPerdidaBloqueio)
        assertNull(vm.estado.value.erroBloqueio)
        assertFalse(vm.estado.value.bloqueando)
        assertFalse(vm.estado.value.bloqueado)
    }

    @Test
    fun `denuncia com resposta nao JSON vira duvida e a mesma chave serve na nova tentativa`() = runBlocking {
        val chaves = mutableListOf<String>()
        var gateway = true
        val vm = viewModelComServicoReal(MockEngine { request ->
            chaves += ClienteSupabase.jsonFrila.parseToJsonElement((request.body as TextContent).text).jsonObject["chave"]!!.jsonPrimitive.content
            if (gateway) respond("<html>502</html>", HttpStatusCode.OK, html)
            else respond(
                """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()
        assertTrue(vm.estado.value.respostaPerdidaDenuncia)
        assertNull(vm.estado.value.erroDenuncia)
        assertEquals(relatoOk, vm.estado.value.relato)
        assertFalse(vm.estado.value.enviando)

        gateway = false
        vm.enviarDenuncia().join()

        assertNotNull(vm.estado.value.protocolo)
        assertFalse(vm.estado.value.respostaPerdidaDenuncia)
        assertEquals(listOf("chave-1", "chave-1"), chaves)
    }

    @Test
    fun `prazo, conexao interrompida e 5xx sem codigo viram duvida na denuncia, mas recusa com codigo desconhecido nao`() = runBlocking {
        for (falha in listOf(
            ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout"),
            ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_CONEXAO_INTERROMPIDA, null, "io"),
            ErroDaApi(CodigoErroAPI.DESCONHECIDO, "", null, "bad gateway", statusHttp = 502),
        )) {
            val vm = viewModel(denunciar = { throw falha })
            vm.editarRelato(relatoOk)
            vm.enviarDenuncia().join()
            assertTrue(vm.estado.value.respostaPerdidaDenuncia, "$falha")
            assertNull(vm.estado.value.erroDenuncia, "$falha")
            assertEquals(relatoOk, vm.estado.value.relato)
        }

        val recusaComCodigoDesconhecido = viewModelComServicoReal(
            MockEngine { respond("""{"code":"recusa_nova"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        recusaComCodigoDesconhecido.escolherMotivo(MotivoDenuncia.ASSEDIO)
        recusaComCodigoDesconhecido.editarRelato(relatoOk)
        recusaComCodigoDesconhecido.enviarDenuncia().join()
        assertFalse(recusaComCodigoDesconhecido.estado.value.respostaPerdidaDenuncia)
        assertEquals(TextosSuporte.ERRO_GENERICO, recusaComCodigoDesconhecido.estado.value.erroDenuncia)
    }

    @Test
    fun `duvida no bloqueio depois do protocolo mantem o protocolo e nao marca bloqueado`() = runBlocking {
        val vm = viewModelComServicoReal(
            MockEngine { request ->
                if (request.url.encodedPath.endsWith("/denunciar")) {
                    respond(
                        """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond("<html>502</html>", HttpStatusCode.BadGateway, html)
                }
            },
        )
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.editarRelato(relatoOk)
        vm.enviarDenuncia().join()
        val protocoloRecebido = vm.estado.value.protocolo
        assertNotNull(protocoloRecebido)

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertEquals(protocoloRecebido, vm.estado.value.protocolo)
        assertTrue(vm.estado.value.respostaPerdidaBloqueio)
        assertFalse(vm.estado.value.bloqueado)
    }

    @Test
    fun `abre sem motivo marcado e nada sai ate a pessoa escolher`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(fabrica, motivo = null)
        assertEquals(null, vm.estado.value.motivo)
        vm.editarRelato(relatoOk)
        assertFalse(vm.estado.value.podeEnviar)

        vm.enviarDenuncia().join()
        assertEquals("Escolha um motivo para continuar.", vm.estado.value.erroDenuncia)
        assertTrue(fabrica.corpos.isEmpty())

        vm.escolherMotivo(MotivoDenuncia.DISCRIMINACAO)
        assertEquals(null, vm.estado.value.erroDenuncia)
        assertTrue(vm.estado.value.podeEnviar)
        vm.enviarDenuncia().join()
        assertEquals(MotivoDenuncia.DISCRIMINACAO.chave, fabrica.corpos.single().motivo)
    }

    @Test
    fun `duvida em A, envio de B e volta para A reutiliza a chave de A e alterna o aviso`() = runBlocking {
        val fabrica = Fabrica()
        val vm = viewModel(
            fabrica,
            denunciar = { corpo ->
                if (corpo.motivo == MotivoDenuncia.DISCRIMINACAO.chave && fabrica.corpos.count { it.motivo == MotivoDenuncia.DISCRIMINACAO.chave } == 1) {
                    throw ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", null, "422")
                }
                throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout")
            },
        )
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.editarRelato(relatoOk)
        vm.enviarDenuncia().join()
        assertTrue(vm.estado.value.respostaPerdidaDenuncia)
        assertFalse(vm.estado.value.mudouDepoisDeDuvidaDenuncia)

        // Muda para B -> avisa que mudou (sem prometer não duplicar)
        vm.escolherMotivo(MotivoDenuncia.OUTRO)
        assertFalse(vm.estado.value.respostaPerdidaDenuncia)
        assertTrue(vm.estado.value.mudouDepoisDeDuvidaDenuncia)
        vm.enviarDenuncia().join()

        // Volta para A -> retoma a chave de A e a instrução de A
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        assertTrue(vm.estado.value.respostaPerdidaDenuncia)
        assertFalse(vm.estado.value.mudouDepoisDeDuvidaDenuncia)
        vm.enviarDenuncia().join()

        assertEquals(listOf("chave-1", "chave-2", "chave-1"), fabrica.corpos.map { it.chave })

        // Recusa clara em C remove a chave de C, gerando nova na tentativa seguinte, mantendo A intacta
        vm.escolherMotivo(MotivoDenuncia.DISCRIMINACAO)
        vm.enviarDenuncia().join()
        vm.enviarDenuncia().join()
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.enviarDenuncia().join()

        assertEquals(listOf("chave-1", "chave-2", "chave-1", "chave-3", "chave-4", "chave-1"), fabrica.corpos.map { it.chave })
    }

    @Test
    fun `com vagaId e chave ligada, envia vaga_id certo e repete chave e vaga_id apos resposta perdida`(): Unit = runBlocking {
        val corposJson = mutableListOf<String>()
        var falhar = true
        val engine = MockEngine { request ->
            corposJson += (request.body as TextContent).text
            if (falhar) {
                respond("erro", HttpStatusCode.BadGateway, headersOf(HttpHeaders.ContentType, "text/plain"))
            } else {
                respond(
                    """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val servico = ServicoConfianca(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        val fabrica = Fabrica()
        val vm = viewModel(
            fabrica = fabrica,
            vagaId = "88888888-8888-8888-8888-888888888888",
            enviarVagaId = true,
            denunciar = servico::denunciar,
        )
        vm.editarRelato(relatoOk)

        vm.enviarDenuncia().join()
        assertTrue(vm.estado.value.respostaPerdidaDenuncia)

        falhar = false
        vm.enviarDenuncia().join()
        assertNotNull(vm.estado.value.protocolo)

        assertEquals(2, corposJson.size)
        val primeiro = ClienteSupabase.jsonFrila.parseToJsonElement(corposJson[0]).jsonObject
        val segundo = ClienteSupabase.jsonFrila.parseToJsonElement(corposJson[1]).jsonObject
        assertEquals("88888888-8888-8888-8888-888888888888", primeiro["vaga_id"]?.jsonPrimitive?.content)
        assertEquals("88888888-8888-8888-8888-888888888888", segundo["vaga_id"]?.jsonPrimitive?.content)
        assertEquals(primeiro["chave"], segundo["chave"])
    }

    @Test
    fun `com vagaId e chave desligada, corpo serializado e identico ao sem vaga`(): Unit = runBlocking {
        suspend fun corpoJson(vagaId: String?): String {
            var texto = ""
            val engine = MockEngine { request ->
                texto = (request.body as TextContent).text
                respond(
                    """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val servico = ServicoConfianca(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
            val vm = viewModel(vagaId = vagaId, enviarVagaId = false, denunciar = servico::denunciar)
            vm.editarRelato(relatoOk)
            vm.enviarDenuncia().join()
            return texto
        }

        val semVaga = corpoJson(vagaId = null)
        val comVagaDesligada = corpoJson(vagaId = "88888888-8888-8888-8888-888888888888")

        assertEquals(semVaga, comVagaDesligada)
        assertFalse(ClienteSupabase.jsonFrila.parseToJsonElement(comVagaDesligada).jsonObject.containsKey("vaga_id"))
    }

    @Test
    fun `denuncia de turno, chamada, perfil e foto nao mandam vaga_id mesmo com chave ligada`(): Unit = runBlocking {
        val corposJson = mutableListOf<String>()
        val engine = MockEngine { request ->
            corposJson += (request.body as TextContent).text
            respond(
                """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val servico = ServicoConfianca(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        val casos = listOf(
            viewModel(turnoId = "turno-1", enviarVagaId = true, denunciar = servico::denunciar),
            viewModel(chamadaId = "chamada-1", enviarVagaId = true, denunciar = servico::denunciar),
            viewModel(vagaId = null, enviarVagaId = true, denunciar = servico::denunciar),
            viewModel(fotoId = "foto-1", enviarVagaId = true, denunciar = servico::denunciar).apply { marcarSobreAFoto(true) },
        )
        casos.forEach { vm ->
            vm.editarRelato(relatoOk)
            vm.enviarDenuncia().join()
        }
        assertEquals(4, corposJson.size)
        assertTrue(corposJson.none { ClienteSupabase.jsonFrila.parseToJsonElement(it).jsonObject.containsKey("vaga_id") })
    }

    @Test
    fun `duvida e chave sobrevivem ao encerramento do processo sem gravar o relato e mudam ao alterar o texto`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        val fabricaAntes = Fabrica()
        val vmAntes = viewModel(
            fabrica = fabricaAntes,
            fotoId = "foto-1",
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout") },
        )
        val relatoSensivel = "Relato confidencial que nao pode ir para disco."
        vmAntes.editarRelato(relatoSensivel)
        vmAntes.enviarDenuncia().join()

        assertTrue(vmAntes.estado.value.respostaPerdidaDenuncia)
        assertEquals(listOf("chave-1"), fabricaAntes.corpos.map { it.chave })

        // Nenhuma chave nem valor salvo em SavedStateHandle contém o texto do relato.
        val valoresSalvos = estadoSalvo.keys().joinToString("\n") { chave -> "$chave=${estadoSalvo.get<Any?>(chave)}" }
        assertFalse(valoresSalvos.contains("confidencial"))
        assertFalse(valoresSalvos.contains(relatoSensivel))

        // Processo recriado com o mesmo SavedStateHandle, ViewModel novo.
        val fabricaDepois = Fabrica()
        val vmDepois = viewModel(
            fabrica = fabricaDepois,
            fotoId = "foto-1",
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { corpo ->
                if (corpo.relato == relatoSensivel) {
                    throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout")
                }
                protocolo
            },
        )
        assertFalse(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertTrue(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)

        // Ao preencher exatamente o mesmo motivo e relato, volta a instrucao de envio sem duplicar e usa a mesma chave.
        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vmDepois.editarRelato(relatoSensivel)
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertFalse(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals("chave-1", fabricaDepois.corpos.single().chave)

        // Alterar o relato depois da recriacao avisa da mudanca e gera uma chave nova.
        vmDepois.editarRelato("Relato diferente do que foi enviado antes.")
        assertFalse(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertTrue(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)
        vmDepois.enviarDenuncia().join()

        assertEquals(listOf("chave-1", "chave-2"), fabricaDepois.corpos.map { it.chave })
        assertTrue(estadoSalvo.keys().isEmpty())
    }

    @Test
    fun `recusa clara apos recriacao apaga a chave e a duvida do estado salvo`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        val fabrica = Fabrica()
        val vmAntes = viewModel(
            fabrica = fabrica,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout") },
        )
        vmAntes.editarRelato(relatoOk)
        vmAntes.enviarDenuncia().join()
        assertTrue(estadoSalvo.keys().isNotEmpty())

        val vmDepois = viewModel(
            fabrica = fabrica,
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw erro(CodigoErroAPI.CAMPO_INVALIDO, "relato") },
        )
        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vmDepois.editarRelato(relatoOk)
        vmDepois.enviarDenuncia().join()

        assertFalse(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertEquals(TextosSuporte.RELATO_MINIMO, vmDepois.estado.value.erroDenuncia)
        assertTrue(estadoSalvo.keys().isEmpty())

        val vmTerceiro = viewModel(fabrica = fabrica, motivo = null, estadoSalvo = estadoSalvo, gerarChave = geradorDeChave)
        assertFalse(vmTerceiro.estado.value.mudouDepoisDeDuvidaDenuncia)
    }

    @Test
    fun `vinte edicoes com falha sem rede nao gravam nada no estado salvo`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        val fabrica = Fabrica()
        val vm = viewModel(
            fabrica = fabrica,
            estadoSalvo = estadoSalvo,
            denunciar = { throw erro(CodigoErroAPI.SEM_REDE) },
        )

        repeat(20) { i ->
            vm.editarRelato("Relato sem rede edicao numero $i com tamanho valido.")
            vm.enviarDenuncia().join()
        }

        assertEquals(20, fabrica.corpos.size)
        assertTrue(estadoSalvo.keys().isEmpty(), "falha sem rede não vai para o estado salvo")
    }

    @Test
    fun `teto de 5 duvidas no estado salvo descarta a mais antiga quando entra a sexta`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        val fabricaAntes = Fabrica()
        val vmAntes = viewModel(
            fabrica = fabricaAntes,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout") },
        )

        val relatos = (1..6).map { "Relato em duvida numero $it com tamanho suficiente." }
        relatos.forEach { texto ->
            vmAntes.editarRelato(texto)
            vmAntes.enviarDenuncia().join()
        }
        assertEquals(listOf("chave-1", "chave-2", "chave-3", "chave-4", "chave-5", "chave-6"), fabricaAntes.corpos.map { it.chave })

        val fabricaDepois = Fabrica()
        val vmDepois = viewModel(
            fabrica = fabricaDepois,
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout") },
        )
        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)

        // A 2ª e a 6ª continuam preservadas no estado salvo com a mesma chave.
        vmDepois.editarRelato(relatos[1])
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals("chave-2", fabricaDepois.corpos.last().chave)

        vmDepois.editarRelato(relatos[5])
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals("chave-6", fabricaDepois.corpos.last().chave)

        // A 1ª foi derrubada pelo teto de 5: ao voltar para ela, avisa mudança e gera chave nova (chave-7).
        vmDepois.editarRelato(relatos[0])
        assertFalse(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertTrue(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals("chave-7", fabricaDepois.corpos.last().chave)
    }

    @Test
    fun `processo recriado com o envio no ar mantem a duvida e reutiliza a mesma chave para o mesmo conteudo`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        val fabricaAntes = Fabrica()
        val pedidoNoAr = CompletableDeferred<ProtocoloDto>()
        val vmAntes = viewModel(
            fabrica = fabricaAntes,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { pedidoNoAr.await() },
        )
        val relatoSensivel = "Relato enviado no ar antes de o sistema encerrar o app."
        vmAntes.editarRelato(relatoSensivel)

        val envioNoAr = vmAntes.enviarDenuncia()
        assertTrue(vmAntes.estado.value.enviando)
        assertEquals(listOf("chave-1"), fabricaAntes.corpos.map { it.chave })

        // O processo morre com o envio ainda pendente (pedidoNoAr nunca completa neste processo).
        val valoresSalvos = estadoSalvo.keys().joinToString("\n") { chave -> "$chave=${estadoSalvo.get<Any?>(chave)}" }
        assertFalse(valoresSalvos.contains(relatoSensivel))

        val fabricaDepois = Fabrica()
        val vmDepois = viewModel(
            fabrica = fabricaDepois,
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
        )
        assertFalse(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertTrue(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)

        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vmDepois.editarRelato(relatoSensivel)
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        assertFalse(vmDepois.estado.value.mudouDepoisDeDuvidaDenuncia)

        vmDepois.enviarDenuncia().join()
        assertEquals(listOf("chave-1"), fabricaDepois.corpos.map { it.chave })
        assertTrue(estadoSalvo.keys().isEmpty())

        envioNoAr.cancel()
    }

    @Test
    fun `sem rede depois de cinco duvidas salvas preserva todas as cinco duvidas anteriores`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        val fabricaAntes = Fabrica()
        val vmAntes = viewModel(
            fabrica = fabricaAntes,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout") },
        )
        val relatos = (1..5).map { "Relato em duvida preservado numero $it com tamanho valido." }
        relatos.forEach { texto ->
            vmAntes.editarRelato(texto)
            vmAntes.enviarDenuncia().join()
        }

        // Sexto relato falha com SEM_REDE (nao saiu): nao entra nas 5 nem expulsa a 1ª duvida.
        val vmSemRede = viewModel(
            fabrica = fabricaAntes,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = { throw erro(CodigoErroAPI.SEM_REDE) },
        )
        vmSemRede.editarRelato("Sexto relato sem rede que nao saiu do aparelho.")
        vmSemRede.enviarDenuncia().join()
        assertEquals(TextosSuporte.ERRO_SEM_REDE, vmSemRede.estado.value.erroDenuncia)

        val fabricaDepois = Fabrica()
        val vmDepois = viewModel(
            fabrica = fabricaDepois,
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
        )
        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vmDepois.editarRelato(relatos.first())
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals("chave-1", fabricaDepois.corpos.last().chave)
    }

    @Test
    fun `sem rede ao reenviar duvida anterior mantem a duvida e a mesma chave`(): Unit = runBlocking {
        val estadoSalvo = SavedStateHandle()
        var seqChave = 0
        val geradorDeChave = { "chave-${++seqChave}" }
        var modo = "timeout"
        val fabrica = Fabrica()
        val vmAntes = viewModel(
            fabrica = fabrica,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
            denunciar = {
                when (modo) {
                    "timeout" -> throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "timeout")
                    "sem_rede" -> throw erro(CodigoErroAPI.SEM_REDE)
                    else -> protocolo
                }
            },
        )
        vmAntes.editarRelato(relatoOk)
        vmAntes.enviarDenuncia().join()
        assertTrue(vmAntes.estado.value.respostaPerdidaDenuncia)

        modo = "sem_rede"
        vmAntes.enviarDenuncia().join()
        assertEquals(TextosSuporte.ERRO_SEM_REDE, vmAntes.estado.value.erroDenuncia)

        modo = "ok"
        val fabricaDepois = Fabrica()
        val vmDepois = viewModel(
            fabrica = fabricaDepois,
            motivo = null,
            estadoSalvo = estadoSalvo,
            gerarChave = geradorDeChave,
        )
        vmDepois.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vmDepois.editarRelato(relatoOk)
        assertTrue(vmDepois.estado.value.respostaPerdidaDenuncia)
        vmDepois.enviarDenuncia().join()
        assertEquals(listOf("chave-1"), fabricaDepois.corpos.map { it.chave })
    }
}
