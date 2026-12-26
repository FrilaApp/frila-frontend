package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.MotivoOcorrencia
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mesma ressalva de `MockEngine` + escopo próprio documentada em `MeusTurnosViewModelTest` e em
 * `br.com.frila.feature.entrada.entrada.EntradaViewModel`: o teste espera o `Job` com `.join()`.
 */
class OcorrenciaTurnoViewModelTest {

    private val turnoId = "t-1"

    private fun protocoloJson() = """
        {
          "ocorrencia_id": "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88",
          "tipo": "suporte",
          "criada_em": "2026-10-08T14:00:00Z",
          "prazo_resposta_ate": "2026-10-15"
        }
    """.trimIndent()

    private fun viewModelComEngine(engine: MockEngine, chave: String = "chave-fixa"): OcorrenciaTurnoViewModel {
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        return OcorrenciaTurnoViewModel(
            turnoId = turnoId,
            servicoTurnos = ServicoTurnos(cliente),
            geradorDeChave = { chave },
            escopo = CoroutineScope(Dispatchers.Default),
        )
    }

    @Test
    fun `cada motivo normativo pode ser selecionado e reflete no estado`() {
        val viewModel = viewModelComEngine(MockEngine { respond(content = protocoloJson(), status = HttpStatusCode.OK) })

        MotivoOcorrencia.entries.forEach { motivo ->
            viewModel.selecionarMotivo(motivo)
            assertEquals(motivo, viewModel.estado.value.motivo)
        }
    }

    @Test
    fun `enviar sem motivo selecionado nao chama a API e devolve Job nulo`() {
        var chamadas = 0
        val viewModel = viewModelComEngine(
            MockEngine { chamadas++; respond(content = protocoloJson(), status = HttpStatusCode.OK) },
        )

        val job = viewModel.enviar()

        assertNull(job)
        assertEquals(0, chamadas)
    }

    @Test
    fun `enviar com motivo chama abrir_suporte com turno_id e categoria corretos`() = runBlocking {
        var caminhoChamado: String? = null
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            caminhoChamado = request.url.encodedPath
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = protocoloJson(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val viewModel = viewModelComEngine(engine)
        viewModel.selecionarMotivo(MotivoOcorrencia.RISCO_SEGURANCA)

        viewModel.enviar()?.join()

        assertEquals("/rest/v1/rpc/abrir_suporte", caminhoChamado)
        assertTrue(corpoChamado!!.contains("\"turno_id\":\"t-1\""))
        assertTrue(corpoChamado!!.contains("\"categoria\":\"seguranca\""))
        assertTrue(corpoChamado!!.contains("\"chave\":\"chave-fixa\""))
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)
    }

    @Test
    fun `depois do sucesso, enviar de novo nao abre outro chamado`() = runBlocking {
        val chaves = mutableListOf<String>()
        var chamadas = 0
        val engine = MockEngine { request ->
            chamadas++
            val corpo = (request.body as io.ktor.http.content.TextContent).text
            chaves += Regex("\"chave\"\\s*:\\s*\"([^\"]+)\"").find(corpo)?.groupValues?.get(1).orEmpty()
            respond(content = protocoloJson(), status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        var sequencia = 0
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val viewModel = OcorrenciaTurnoViewModel(
            turnoId = turnoId,
            servicoTurnos = ServicoTurnos(cliente),
            geradorDeChave = { "chave-${++sequencia}" },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        viewModel.selecionarMotivo(MotivoOcorrencia.entries.first())
        viewModel.enviar()!!.join()
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)
        val protocolo = viewModel.estado.value.protocolo

        viewModel.enviar()?.join()

        assertEquals("o segundo enviar() abriu outro chamado, com as chaves $chaves", 1, chamadas)
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)
        assertEquals(protocolo, viewModel.estado.value.protocolo)
    }

    @Test
    fun `com um envio em voo, enviar de novo nao manda um segundo pedido`() = runBlocking {
        val liberar = kotlinx.coroutines.CompletableDeferred<Unit>()
        var chamadas = 0
        val viewModel = viewModelComEngine(
            MockEngine {
                chamadas++
                liberar.await()
                respond(content = protocoloJson(), status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        viewModel.selecionarMotivo(MotivoOcorrencia.entries.first())

        val primeiro = viewModel.enviar()!!
        val segundo = viewModel.enviar()
        liberar.complete(Unit)
        primeiro.join()
        segundo?.join()

        assertEquals(1, chamadas)
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)
    }

    @Test
    fun `o relato e cortado no limite que o e-mail aguenta`() {
        val viewModel = viewModelComEngine(MockEngine { respond(content = protocoloJson(), status = HttpStatusCode.OK) })

        viewModel.atualizarRelato("a".repeat(TextosOcorrencia.LIMITE_DO_RELATO + 500))

        assertEquals(TextosOcorrencia.LIMITE_DO_RELATO, viewModel.estado.value.relato.length)
    }

    @Test
    fun `relato e anexo de foto nunca entram no corpo da requisicao`() = runBlocking {
        var corpoChamado: String? = null
        val engine = MockEngine { request ->
            corpoChamado = (request.body as io.ktor.http.content.TextContent).text
            respond(content = protocoloJson(), status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val viewModel = viewModelComEngine(engine)
        viewModel.selecionarMotivo(MotivoOcorrencia.OUTRO)
        viewModel.atualizarRelato("Fui agredido verbalmente pelo contratante")
        viewModel.anexarFoto("content://media/foto-prova.jpg")

        viewModel.enviar()?.join()

        assertEquals(false, corpoChamado!!.contains("agredido"))
        assertEquals(false, corpoChamado!!.contains("media/foto-prova"))
    }

    @Test
    fun `erro da API resulta em status ERRO com mensagem amigavel`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """{"code":"limite_excedido","message":"maximo de chamados diarios atingido"}""",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val viewModel = viewModelComEngine(engine)
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)

        viewModel.enviar()?.join()

        assertEquals(StatusOcorrencia.ERRO, viewModel.estado.value.status)
        assertTrue(viewModel.estado.value.mensagemErro != null)
    }

    @Test
    fun `resposta 200 ilegivel resulta em status RESPOSTA_PERDIDA e mantem dados`() = runBlocking {
        val engine = MockEngine {
                respond(
                    content = "<html>portal</html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "text/html"),
                )
        }
        val viewModel = viewModelComEngine(engine)
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        viewModel.atualizarRelato("Relato guardado.")

        viewModel.enviar()?.join()

        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)
        assertNull(viewModel.estado.value.mensagemErro)
        assertEquals(MotivoOcorrencia.ATRASO_OU_IMPREVISTO, viewModel.estado.value.motivo)
        assertEquals("Relato guardado.", viewModel.estado.value.relato)
    }

    @Test
    fun `depois de envio sem resposta, mudar categoria gera chave nova e voltar a anterior retoma a chave`() = runBlocking {
        val corpos = java.util.concurrent.CopyOnWriteArrayList<String>()
        val contador = java.util.concurrent.atomic.AtomicInteger(0)
        val engine = MockEngine { request ->
            corpos += (request.body as io.ktor.http.content.TextContent).text
            if (corpos.size <= 3) {
                respond("<html>502</html>", HttpStatusCode.BadGateway, headersOf(HttpHeaders.ContentType, "text/html"))
            } else {
                respond(protocoloJson(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val viewModel = OcorrenciaTurnoViewModel(
            turnoId = turnoId,
            servicoTurnos = ServicoTurnos(cliente),
            geradorDeChave = { "chave-${contador.incrementAndGet()}" },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        fun chaveDoCorpo(indice: Int) = Regex("\"chave\"\\s*:\\s*\"([^\"]+)\"").find(corpos[indice])!!.groupValues[1]

        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)

        // Muda a categoria -> chave nova
        viewModel.selecionarMotivo(MotivoOcorrencia.PROBLEMA_NO_LOCAL)
        viewModel.enviar()?.join()
        assertNotEquals(chaveDoCorpo(0), chaveDoCorpo(1))

        // Muda apenas o relato na mesma categoria -> mesma chave
        viewModel.atualizarRelato("Detalhe novo que vai só no e-mail.")
        viewModel.enviar()?.join()
        assertEquals(chaveDoCorpo(1), chaveDoCorpo(2))

        // Volta à primeira categoria enviada -> retoma a primeira chave
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)
        assertFalse(viewModel.estado.value.mudouAposDuvida)
        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)
        assertEquals(chaveDoCorpo(0), chaveDoCorpo(3))
    }

    @Test
    fun `trocar categoria apos duvida tira promessa de nao duplicar, recusa clara remove chave e voltar retoma`() = runBlocking {
        val corpos = java.util.concurrent.CopyOnWriteArrayList<String>()
        val contador = java.util.concurrent.atomic.AtomicInteger(0)
        val engine = MockEngine { request ->
            val texto = (request.body as io.ktor.http.content.TextContent).text
            corpos += texto
            if (texto.contains("\"categoria\":\"endereco\"")) {
                respond("""{"code":"limite_excedido"}""", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                respond("<html>502</html>", HttpStatusCode.BadGateway, headersOf(HttpHeaders.ContentType, "text/html"))
            }
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val viewModel = OcorrenciaTurnoViewModel(
            turnoId = turnoId,
            servicoTurnos = ServicoTurnos(cliente),
            geradorDeChave = { "chave-${contador.incrementAndGet()}" },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        fun chaveDoCorpo(indice: Int) = Regex("\"chave\"\\s*:\\s*\"([^\"]+)\"").find(corpos[indice])!!.groupValues[1]

        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)
        assertFalse(viewModel.estado.value.mudouAposDuvida)

        // Troca categoria -> não pode manter RESPOSTA_PERDIDA ("assim não abre dois chamados")
        viewModel.selecionarMotivo(MotivoOcorrencia.PROBLEMA_NO_LOCAL)
        assertEquals(StatusOcorrencia.OCIOSO, viewModel.estado.value.status)
        assertTrue(viewModel.estado.value.mudouAposDuvida)

        // Recusa clara remove a chave de PROBLEMA_NO_LOCAL; nova tentativa gera outra chave
        viewModel.enviar()?.join()
        viewModel.enviar()?.join()
        assertNotEquals(chaveDoCorpo(1), chaveDoCorpo(2))

        // Volta à primeira categoria incerta -> retoma chave-1 e status RESPOSTA_PERDIDA
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)
        assertFalse(viewModel.estado.value.mudouAposDuvida)
        viewModel.enviar()?.join()
        assertEquals(chaveDoCorpo(0), chaveDoCorpo(3))
    }

    @Test
    fun `prazo, conexao interrompida e 5xx sem codigo viram RESPOSTA_PERDIDA, mas codigo desconhecido e sem conexao antes de sair viram ERRO`() = runBlocking {
        val duvidas = listOf(
            HttpRequestTimeoutException("https://frila.supabase.co", 15_000),
            IOException("unexpected end of stream"),
        )
        duvidas.forEach { falha ->
            val vm = viewModelComEngine(MockEngine { throw falha })
            vm.selecionarMotivo(MotivoOcorrencia.OUTRO)
            vm.enviar()?.join()
            assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, vm.estado.value.status)
            assertNull(vm.estado.value.mensagemErro)
        }

        val vm502SemCodigo = viewModelComEngine(MockEngine { respond("<html>502</html>", HttpStatusCode.BadGateway) })
        vm502SemCodigo.selecionarMotivo(MotivoOcorrencia.OUTRO)
        vm502SemCodigo.enviar()?.join()
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, vm502SemCodigo.estado.value.status)

        val vm500ComCodigo = viewModelComEngine(
            MockEngine { respond("""{"code":"codigo_novo"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        vm500ComCodigo.selecionarMotivo(MotivoOcorrencia.OUTRO)
        vm500ComCodigo.enviar()?.join()
        assertEquals(StatusOcorrencia.ERRO, vm500ComCodigo.estado.value.status)
        assertTrue(vm500ComCodigo.estado.value.mensagemErro != null)

        val vmNemSaiu = viewModelComEngine(MockEngine { throw UnknownHostException("frila.supabase.co") })
        vmNemSaiu.selecionarMotivo(MotivoOcorrencia.OUTRO)
        vmNemSaiu.enviar()?.join()
        assertEquals(StatusOcorrencia.ERRO, vmNemSaiu.estado.value.status)
        assertEquals("Sem conexão. Verifique sua internet e tente de novo.", vmNemSaiu.estado.value.mensagemErro)
    }

    /**
     * Revisão do #813: o chamado é idempotente pela chave. Depois de uma resposta 200 ilegível o chamado já
     * existe no servidor; se o "Tente de novo" gerasse chave nova, abriria um segundo. A chave fica guardada
     * até dar certo, como no iOS (`SuporteTurnoViewModel.chaveIdempotente`).
     */
    @Test
    fun `depois de uma resposta 200 ilegivel, tentar de novo manda a mesma chave`() = runBlocking {
        val corpos = java.util.concurrent.CopyOnWriteArrayList<String>()
        val contador = java.util.concurrent.atomic.AtomicInteger(0)
        val engine = MockEngine { request ->
            corpos += (request.body as io.ktor.http.content.TextContent).text
            if (corpos.size == 1) {
                respond("<html>portal</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
            } else {
                respond(protocoloJson(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = engine)
        val viewModel = OcorrenciaTurnoViewModel(
            turnoId = turnoId,
            servicoTurnos = ServicoTurnos(cliente),
            geradorDeChave = { "chave-${contador.incrementAndGet()}" },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)

        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.RESPOSTA_PERDIDA, viewModel.estado.value.status)
        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.SUCESSO, viewModel.estado.value.status)

        assertEquals(2, corpos.size)
        assertTrue(corpos[0].contains("\"chave\":\"chave-1\""))
        assertTrue(corpos[1].contains("\"chave\":\"chave-1\""))
    }

    // zbOnlFil: `403 sem_permissao` com `details: conta_suspensa` ganha texto próprio (paridade com `TextosDoSuporte.contaSuspensa` do iOS).

    private fun mensagemDoErro(status: HttpStatusCode, corpo: String): String? = runBlocking {
        val engine = MockEngine {
            respond(content = corpo, status = status, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val viewModel = viewModelComEngine(engine)
        viewModel.selecionarMotivo(MotivoOcorrencia.ATRASO_OU_IMPREVISTO)
        viewModel.enviar()?.join()
        assertEquals(StatusOcorrencia.ERRO, viewModel.estado.value.status)
        viewModel.estado.value.mensagemErro
    }

    private val textoContaSuspensa = "Sua conta está suspensa. Acesse a contestação ou escreva para o suporte."
    private val textoSemPermissao = "Você não tem permissão para abrir este chamado."

    @Test
    fun `403 sem_permissao com details conta_suspensa mostra o texto da conta suspensa`() {
        val mensagem = mensagemDoErro(
            HttpStatusCode.Forbidden,
            """{"code":"sem_permissao","message":"sem_permissao","details":"conta_suspensa","hint":null}""",
        )
        assertEquals(textoContaSuspensa, mensagem)
    }

    @Test
    fun `o codigo conta_suspensa no topo do erro tambem mostra o texto da conta suspensa`() {
        val mensagem = mensagemDoErro(HttpStatusCode.Forbidden, """{"code":"conta_suspensa","message":"conta_suspensa"}""")
        assertEquals(textoContaSuspensa, mensagem)
    }

    @Test
    fun `403 sem_permissao sem details segue com o texto de falta de permissao`() {
        val mensagem = mensagemDoErro(HttpStatusCode.Forbidden, """{"code":"sem_permissao","message":"sem_permissao","details":null}""")
        assertEquals(textoSemPermissao, mensagem)
    }

    @Test
    fun `403 sem_permissao com outro details nao vira conta suspensa`() {
        for (detalhe in listOf("recurso_desligado", "outro_motivo", "")) {
            val mensagem = mensagemDoErro(
                HttpStatusCode.Forbidden,
                """{"code":"sem_permissao","message":"sem_permissao","details":"$detalhe"}""",
            )
            assertEquals("details=$detalhe", textoSemPermissao, mensagem)
        }
    }

    @Test
    fun `limite excedido e turno nao encontrado seguem com os textos de antes`() {
        assertEquals(
            "Limite diário de chamados atingido. Tente de novo amanhã.",
            mensagemDoErro(HttpStatusCode.TooManyRequests, """{"code":"limite_excedido","message":"x"}"""),
        )
        assertEquals(
            "Não encontramos este turno.",
            mensagemDoErro(HttpStatusCode.NotFound, """{"code":"nao_encontrado","message":"x"}"""),
        )
    }
}

