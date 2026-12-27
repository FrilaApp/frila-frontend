package br.com.frila.feature.turnos.contratante

import br.com.frila.core.dominio.modelo.MotivoDeCancelamentoDaCasa
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.VagaResumoDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class AcompanhamentoContratanteViewModelTest {
    @TempDir lateinit var diretorio: File

    @Test fun `cancelamento aplica reaberta ou descoberta e releitura velha nao desfaz`() = runBlocking {
        for (reaberta in listOf(false, true)) {
            var leituras = 0
            val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
                cancelar = { id, motivo ->
                    assertEquals("posicao", id); assertEquals("Imprevisto", motivo)
                    br.com.frila.core.dominio.modelo.ResultadoCancelamento(id, false, reaberta)
                }, relogio = { Instant.EPOCH }, reler = { leituras++; c })
            vm.pedirCancelamento(); vm.confirmarCancelamento("  Imprevisto  ")!!.join()
            assertEquals(reaberta, vm.estado.value.cancelamento?.reaberta)
            assertEquals("cancelada", vm.estado.value.contexto.estadoDaPosicao)
            assertTrue(vm.estado.value.avisoDoCancelamento!!.contains(if (reaberta) "procurar" else "descoberto"))
            assertEquals(1, leituras); assertFalse(vm.estado.value.podeCancelar); assertFalse(vm.estado.value.podeConfirmar)
        }
    }

    @Test fun `motivo curto posicao nao confirmada e fim passado impedem envio`() {
        val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
        for (contexto in listOf(c, c.copy(estadoDaPosicao = "aberta"), c.copy(fim = Instant.EPOCH), c.copy(fim = null))) {
            val vm = AcompanhamentoContratanteViewModel(contexto, { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
                cancelar = { _, _ -> error("não cancela") }, relogio = { Instant.EPOCH })
            vm.pedirCancelamento()
            assertNull(vm.confirmarCancelamento(if (contexto == c) " ab " else "Imprevisto"))
            if (contexto == c) assertTrue(vm.estado.value.avisoDoCancelamento!!.contains("3 caracteres"))
            vm.desistir(); assertFalse(vm.estado.value.pedindoCancelamento); assertNull(vm.estado.value.avisoDoCancelamento)
        }
    }

    @Test fun `recusas 409 403 e 422 avisam e nunca entram na fila`() = runBlocking {
        for (codigo in listOf(CodigoErroAPI.POSICAO_NAO_CANCELAVEL, CodigoErroAPI.SEM_PERMISSAO, CodigoErroAPI.CAMPO_INVALIDO)) {
            val fila = br.com.frila.core.rede.FilaDeAcoes(null)
            val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
            try {
                val vm = AcompanhamentoContratanteViewModel(contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada"),
                    { error("não confirma") }, escopo, cancelar = { _, _ -> throw ErroDaApi(codigo, "recusa", null, "privado") },
                    relogio = { Instant.EPOCH }, filaDeAcoes = fila, contaAtual = { "conta" })
                vm.pedirCancelamento(); vm.confirmarCancelamento("Imprevisto")!!.join()
                assertFalse(vm.estado.value.cancelando); assertTrue(vm.estado.value.cancelamentoRecusado)
                assertFalse(vm.estado.value.podeCancelar); assertTrue(fila.pendentes().isEmpty())
                assertEquals("Não foi possível cancelar a posição. Atualize a tela e tente de novo.", vm.estado.value.avisoDoCancelamento)
                vm.atualizarContexto(vm.estado.value.contexto); assertTrue(vm.estado.value.podeCancelar)
            } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        }
    }

    @Test fun `com a presenca verificada a casa nao cancela, e com a chegada pendente ainda cancela (D41)`() {
        fun tela(verificacao: String) = AcompanhamentoContratanteViewModel(
            contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada", checkinTipo = "manual", verificacao = verificacao),
            { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined), cancelar = { _, _ -> error("não cancela") },
            relogio = { Instant.EPOCH })
        assertFalse(tela("verificado").estado.value.podeCancelar)
        assertTrue(tela("pendente").estado.value.podeCancelar)
    }

    @Test fun `saida registrada com a presenca pendente tira o cancelar da casa (D41)`() {
        fun tela(saiu: Boolean) = AcompanhamentoContratanteViewModel(
            contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada", checkinTipo = "manual", verificacao = "pendente",
                estabelecimentoId = "casa-1"),
            { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined), cancelar = { _, _ -> error("não cancela") },
            relogio = { Instant.EPOCH }, lerTurnoDaCasa = { _, _ -> LidoDoTurnoDaCasa(avaliacao = null, saiu = saiu) })
        assertFalse(tela(saiu = true).estado.value.podeCancelar)
        assertTrue(tela(saiu = false).estado.value.podeCancelar)
    }

    @Test fun `recusa por presenca confirmada diz o motivo a casa e rele o painel (D41)`() = runBlocking {
        val antes = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
        val vm = AcompanhamentoContratanteViewModel(antes,
            { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
            cancelar = { _, _ -> throw ErroDaApi(CodigoErroAPI.POSICAO_NAO_CANCELAVEL, "posicao_nao_cancelavel", "presenca_confirmada", "x") },
            relogio = { Instant.EPOCH }, reler = { it.copy(checkinTipo = "manual", verificacao = "verificado") })
        vm.pedirCancelamento(); vm.confirmarCancelamento("Imprevisto")!!.join()
        assertEquals(
            "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. " +
                "Em caso de perigo, ligue 190.\n\nSe houve um problema, toque em \"Pedir ajuda com o turno\".",
            vm.estado.value.avisoDoCancelamento,
        )
        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)
        assertFalse(vm.estado.value.podeCancelar)
    }

    @Test fun `cancelamento da fila recusado por presenca confirmada diz o motivo, sem mandar tentar de novo (D41)`() {
        val fila = FilaDeAcoes(null)
        val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
        var leituras = 0
        try {
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, escopo, cancelar = { _, _ -> error("não cancela") },
                relogio = { Instant.EPOCH }, filaDeAcoes = fila, contaAtual = { "conta" }, reler = { leituras++; null })
            val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_POSICAO, "conta", Instant.EPOCH.toString(),
                turnoId = c.turnoId, alvoId = c.posicaoId, motivo = "Imprevisto")
            fila.enfileirar(acao); fila.recusar(acao, CodigoErroAPI.POSICAO_NAO_CANCELAVEL, presencaConfirmada = true)

            assertEquals(TextosTurnoDoContratante.CANCELAR_PRESENCA_CONFIRMADA, vm.estado.value.avisoDoCancelamento)
            assertFalse(vm.estado.value.podeCancelar)
            assertEquals(1, leituras)
        } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
    }

    @Test fun `dois toques com cancelamento em voo fazem uma chamada`() = runBlocking {
        val retorno = kotlinx.coroutines.CompletableDeferred<br.com.frila.core.dominio.modelo.ResultadoCancelamento>()
        var envios = 0
        val vm = AcompanhamentoContratanteViewModel(contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada"),
            { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
            cancelar = { _, _ -> envios++; retorno.await() }, relogio = { Instant.EPOCH })
        vm.pedirCancelamento(); val job = vm.confirmarCancelamento("Imprevisto")!!
        vm.pedirCancelamento(); assertNull(vm.confirmarCancelamento("Outro motivo")); assertEquals(1, envios)
        retorno.complete(br.com.frila.core.dominio.modelo.ResultadoCancelamento("posicao", false, false)); job.join()
    }

    @Test fun `recusa da fila fica avisada ate releitura e nao reaparece ao reabrir`() {
        val fila = FilaDeAcoes(null)
        val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
        fun tela() = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, escopo,
            cancelar = { _, _ -> error("não cancela") }, relogio = { Instant.EPOCH },
            filaDeAcoes = fila, contaAtual = { "conta" })
        try {
            val vm = tela()
            val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_POSICAO, "conta", Instant.EPOCH.toString(),
                turnoId = c.turnoId, alvoId = c.posicaoId, motivo = "Imprevisto")
            fila.enfileirar(acao); fila.recusar(acao, CodigoErroAPI.SEM_PERMISSAO)
            assertTrue(vm.estado.value.cancelamentoRecusado); assertFalse(vm.estado.value.podeCancelar)
            assertTrue(vm.estado.value.avisoDoCancelamento!!.contains("não foi aceito"))
            assertFalse(fila.recusadas().single().avisoReconhecido)
            vm.atualizarContexto(c)
            assertTrue(vm.estado.value.podeCancelar); assertFalse(vm.estado.value.cancelamentoRecusado)
            assertTrue(fila.recusadas().isEmpty()); assertTrue(fila.recusadas(true).single().avisoReconhecido)
            val reaberta = tela()
            assertTrue(reaberta.estado.value.podeCancelar); assertNull(reaberta.estado.value.avisoDoCancelamento)
        } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
    }

    @Test fun `resposta incerta nao afirma que falhou e so libera depois da releitura`() = runBlocking {
        for (erro in listOf(IllegalStateException("privado"),
            ErroDaApi(CodigoErroAPI.NAO_AUTENTICADO, "401", null, "privado"),
            ErroDaApi(CodigoErroAPI.DESCONHECIDO, "500", null, "privado"),
            ErroDaApi(CodigoErroAPI.RESPOSTA_INVALIDA, "resposta_invalida", null, "privado"))) {
            val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
                cancelar = { _, _ -> throw erro }, relogio = { Instant.EPOCH })
            vm.pedirCancelamento(); vm.confirmarCancelamento("Imprevisto")!!.join()
            assertEquals("Não deu para confirmar o cancelamento. Atualize a tela para ver se a posição foi cancelada.",
                vm.estado.value.avisoDoCancelamento)
            assertFalse(vm.estado.value.cancelando); assertFalse(vm.estado.value.podeCancelar)
            vm.atualizarContexto(c); assertTrue(vm.estado.value.podeCancelar)
        }
    }

    @Test fun `geracao trocada com mesma conta libera cancelando sem aplicar retorno antigo`() = runBlocking {
        for (falha in listOf(false, true)) {
            val fila = FilaDeAcoes(null)
            val retorno = CompletableDeferred<br.com.frila.core.dominio.modelo.ResultadoCancelamento>()
            val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
            try {
                val vm = AcompanhamentoContratanteViewModel(contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada"),
                    { error("não confirma") }, escopo, cancelar = { _, _ -> retorno.await() },
                    relogio = { Instant.EPOCH }, filaDeAcoes = fila, contaAtual = { "conta" })
                vm.pedirCancelamento(); val job = vm.confirmarCancelamento("Imprevisto")!!
                assertTrue(vm.estado.value.cancelando); fila.limpar()
                if (falha) retorno.completeExceptionally(ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "privado"))
                else retorno.complete(br.com.frila.core.dominio.modelo.ResultadoCancelamento("posicao", false, true))
                job.join()
                assertFalse(vm.estado.value.cancelando); assertNull(vm.estado.value.cancelamento)
                assertNull(vm.estado.value.avisoDoCancelamento); assertTrue(fila.pendentes().isEmpty())
                assertEquals("confirmada", vm.estado.value.contexto.estadoDaPosicao)
            } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        }
    }

    @Test fun `troca de conta continua bloqueando mesmo depois de uma releitura`() {
        val fila = FilaDeAcoes(null)
        val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
        var conta = "conta-a"
        try {
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, escopo,
                cancelar = { _, _ -> error("não cancela") }, relogio = { Instant.EPOCH },
                filaDeAcoes = fila, contaAtual = { conta })
            assertTrue(vm.estado.value.podeCancelar)
            conta = "conta-b"; vm.pedirCancelamento()
            assertTrue(vm.estado.value.cancelamentoRecusado); assertFalse(vm.estado.value.podeCancelar)
            vm.atualizarContexto(c.copy(local = "Outro endereço"))
            assertTrue(vm.estado.value.cancelamentoRecusado); assertFalse(vm.estado.value.podeCancelar)
        } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
    }

    @Test fun `volta para a conta dona e releitura dela libera, passando por outra conta ou por sem sessao`() {
        for (intermediaria in listOf<String?>("conta-b", null)) {
            val fila = FilaDeAcoes(null)
            val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
            val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
            var conta: String? = "conta-a"
            try {
                val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, escopo,
                    cancelar = { _, _ -> error("não cancela") }, relogio = { Instant.EPOCH },
                    filaDeAcoes = fila, contaAtual = { conta })
                conta = intermediaria; vm.pedirCancelamento()
                assertTrue(vm.estado.value.cancelamentoRecusado)
                conta = "conta-a"; vm.pedirCancelamento()
                assertTrue(vm.estado.value.cancelamentoRecusado); assertFalse(vm.estado.value.podeCancelar)
                vm.atualizarContexto(c.copy(local = "Outro endereço"))
                assertFalse(vm.estado.value.cancelamentoRecusado); assertTrue(vm.estado.value.podeCancelar)
            } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        }
    }

    @Test fun `resposta incerta le o painel sozinha e a tela se resolve, mas recusa definitiva nao`() = runBlocking {
        for (definitiva in listOf(false, true)) {
            var leituras = 0
            val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
                cancelar = { _, _ -> throw if (definitiva) ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "403", null, "privado")
                    else ErroDaApi(CodigoErroAPI.DESCONHECIDO, "500", null, "privado") },
                relogio = { Instant.EPOCH }, reler = { leituras++; c.copy(estadoDaPosicao = "cancelada") })
            vm.pedirCancelamento(); vm.confirmarCancelamento("Imprevisto")!!.join()
            assertEquals(if (definitiva) 0 else 1, leituras)
            assertEquals(if (definitiva) "confirmada" else "cancelada", vm.estado.value.contexto.estadoDaPosicao)
            assertFalse(vm.estado.value.cancelando); assertFalse(vm.estado.value.podeCancelar)
        }
    }

    @Test fun `sem rede com disco quebrado avisa a falha, nao diz que esta na fila e a acao nao sai depois`() = runBlocking {
        val arquivo = File(diretorio, "acoes/fila.json")
        val fila = FilaDeAcoes(arquivo)
        val escopo = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val eventos = mutableListOf<br.com.frila.core.rede.EventoDeTelemetria>()
        try {
            val c = contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada")
            val vm = AcompanhamentoContratanteViewModel(c, { error("não confirma") }, escopo,
                cancelar = { _, _ -> throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "privado") },
                relogio = { Instant.EPOCH }, filaDeAcoes = fila, contaAtual = { "conta" },
                registrarEvento = { e, _, _ -> eventos += e })
            // A pasta da fila vira um arquivo: gravar lança IOException.
            assertTrue(File(diretorio, "acoes").createNewFile())
            val versao = fila.versao.value
            vm.pedirCancelamento(); vm.confirmarCancelamento("Imprevisto")!!.join()
            val estado = vm.estado.value
            assertFalse(estado.cancelamentoNaFila); assertFalse(estado.cancelando); assertTrue(estado.cancelamentoRecusado)
            assertEquals("Não deu para confirmar o cancelamento. Atualize a tela para ver se a posição foi cancelada.", estado.avisoDoCancelamento)
            assertTrue(fila.pendentes().isEmpty()); assertEquals(versao, fila.versao.value); assertTrue(eventos.isEmpty())
            var envios = 0
            SincronizadorDeAcoes(fila, { "conta" }, mapOf(TipoAcaoPendente.CANCELAMENTO_POSICAO to { _ -> envios++; Unit })).sincronizar()
            assertEquals(0, envios)
            assertTrue(File(diretorio, "acoes").delete()); assertTrue(FilaDeAcoes(arquivo).pendentes().isEmpty())
        } finally { escopo.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
    }

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val html = headersOf(HttpHeaders.ContentType, "text/html")
    private val verificadoJson = """{"turno_id":"t1","tipo":"manual","verificacao":"verificado","registrado_em":"2026-11-12T21:05:00Z"}"""

    private fun contexto(
        verificacao: String? = "pendente",
        checkinTipo: String? = "manual",
        emAtraso: Boolean = false,
        aCaminhoEm: Instant? = null,
        checkinEm: Instant? = Instant.parse("2026-11-12T21:02:00Z"),
    ) = ContextoDoTurnoContratante(
        turnoId = "t1", funcao = "Garçom", local = "SQN 108",
        inicio = Instant.parse("2026-11-12T21:00:00Z"), fim = Instant.parse("2026-11-13T03:00:00Z"),
        profissional = null, aCaminhoEm = aCaminhoEm, checkinEm = checkinEm, checkinTipo = checkinTipo,
        verificacao = verificacao, emAtraso = emAtraso,
    )

    private class Rede(val resposta: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val corpos = mutableListOf<String?>()
        val caminhos = mutableListOf<String>()
    }

    private fun viewModelCom(rede: Rede, contexto: ContextoDoTurnoContratante = contexto()): AcompanhamentoContratanteViewModel {
        val engine = MockEngine { request ->
            rede.caminhos += request.url.encodedPath
            rede.corpos += (request.body as? TextContent)?.text
            rede.resposta(this, request)
        }
        val servico = ServicoTurnos(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return AcompanhamentoContratanteViewModel(
            contexto = contexto,
            confirmar = servico::confirmarCheckinManual,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun MockRequestHandleScope.recusa(status: HttpStatusCode, codigo: String) =
        respond("""{"code":"$codigo","message":"x"}""", status, json)

    // ---- Presença ----

    @ParameterizedTest
    @CsvSource(
        "verificado, geolocalizado, false, false, VERIFICADA",
        "verificado, manual, true, true, VERIFICADA",
        "pendente, manual, false, false, CHECKIN_MANUAL_PENDENTE",
        "pendente, codigo, true, true, CHECKIN_MANUAL_PENDENTE",
        "pendente, tipo_novo, false, false, CHECKIN_MANUAL_PENDENTE",
        "nao_verificado, manual, false, false, NAO_VERIFICADA",
        "NULO, NULO, true, false, EM_ATRASO",
        "NULO, NULO, true, true, EM_ATRASO",
        "NULO, NULO, false, true, A_CAMINHO",
        "NULO, NULO, false, false, AGUARDANDO",
        "pendente, NULO, false, false, AGUARDANDO",
    )
    fun `presencaDe segue a prioridade verificada, pendente, nao verificada, atraso, a caminho, aguardando`(
        verificacao: String,
        tipo: String,
        emAtraso: Boolean,
        aCaminho: Boolean,
        esperada: PresencaDoTurno,
    ) {
        val c = contexto(
            verificacao = verificacao.takeIf { it != "NULO" },
            checkinTipo = tipo.takeIf { it != "NULO" },
            emAtraso = emAtraso,
            aCaminhoEm = if (aCaminho) Instant.parse("2026-11-12T20:00:00Z") else null,
        )

        assertEquals(esperada, presencaDe(c))
    }

    @Test
    fun `dePainel monta o contexto da linha do painel e devolve nulo sem turno`() {
        val vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000, origem = "chamada_direta")
        val profissional = PerfilPublicoDto("p1", "profissional", "Ana", reputacao = ReputacaoDto(1, 1, null, 1, 1))
        val posicao = PosicaoNoPainelDto(
            id = "pos-1", estado = "confirmada", profissional = profissional, turnoId = "t1", verificacao = "pendente",
            emAtraso = false, aCaminhoEm = "2026-11-12T19:00:00Z", checkinEm = "2026-11-12T21:02:00Z", checkinTipo = "manual",
        )

        val contexto = ContextoDoTurnoContratante.dePainel(vaga, posicao)!!

        assertEquals("t1", contexto.turnoId)
        assertEquals("Garçom", contexto.funcao)
        assertEquals("Ana", contexto.profissional?.nome)
        assertEquals(Instant.parse("2026-11-12T19:00:00Z"), contexto.aCaminhoEm)
        assertEquals(Instant.parse("2026-11-12T21:02:00Z"), contexto.checkinEm)
        assertEquals("manual", contexto.checkinTipo)
        assertEquals("chamada_direta", contexto.origem)
        assertFalse(contexto.buscaEncerrada)
        assertTrue(ContextoDoTurnoContratante.dePainel(vaga, posicao, buscaEncerrada = true)!!.buscaEncerrada)
        assertEquals(PresencaDoTurno.CHECKIN_MANUAL_PENDENTE, presencaDe(contexto))
        assertNull(ContextoDoTurnoContratante.dePainel(vaga, posicao.copy(turnoId = null)))
    }

    @ParameterizedTest
    @CsvSource("pendente, manual", "NULO, NULO", "nao_verificado, manual")
    fun `painel atrasado nao regride a presenca ja confirmada`(verificacao: String, tipo: String) = runBlocking {
        val rede = Rede { respond(verificadoJson, HttpStatusCode.OK, json) }
        val vm = viewModelCom(rede)
        vm.confirmarPresenca().join()
        val confirmada = vm.estado.value

        vm.atualizarContexto(contexto(
            verificacao = verificacao.takeIf { it != "NULO" },
            checkinTipo = tipo.takeIf { it != "NULO" },
        ))
        vm.confirmarPresenca().join()

        assertEquals(confirmada, vm.estado.value)
        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)
        assertFalse(vm.estado.value.podeConfirmar)
        assertEquals(1, rede.caminhos.size)
    }

    @Test
    fun `painel avanca a presenca e atualiza o contexto ja verificado`() {
        val vm = viewModelCom(Rede { error("sem confirmação manual") })
        val verificado = contexto(verificacao = "verificado")
        vm.atualizarContexto(verificado)
        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)

        val atualizado = verificado.copy(local = "Local atualizado")
        vm.atualizarContexto(atualizado)
        assertEquals(atualizado, vm.estado.value.contexto)
    }

    @Test
    fun `verificacao de um turno nao impede receber outro turno pendente`() {
        val vm = viewModelCom(Rede { error("sem confirmação manual") }, contexto(verificacao = "verificado"))
        val outro = contexto().copy(turnoId = "t2")
        vm.atualizarContexto(outro)
        assertEquals(outro, vm.estado.value.contexto)
        assertTrue(vm.estado.value.podeConfirmar)
    }

    // ---- Confirmar ----

    @Test
    fun `confirmar manda POST com o turno e a presenca passa a verificada`() = runBlocking {
        val rede = Rede { respond(verificadoJson, HttpStatusCode.OK, json) }
        val vm = viewModelCom(rede)

        vm.confirmarPresenca().join()

        assertEquals(listOf("/rest/v1/rpc/confirmar_checkin_manual"), rede.caminhos)
        assertEquals("t1", ClienteSupabase.jsonFrila.parseToJsonElement(rede.corpos.single()!!).jsonObject["turno_id"]!!.jsonPrimitive.content)
        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)
        assertEquals(AvisoDaConfirmacao.CONFIRMADA_AGORA, vm.estado.value.aviso)
        assertFalse(vm.estado.value.enviando)
        assertFalse(vm.estado.value.podeConfirmar)
    }

    @Test
    fun `sem check-in manual pendente confirmar nao chama a rede`() = runBlocking {
        val rede = Rede { respond(verificadoJson, HttpStatusCode.OK, json) }
        val aguardando = viewModelCom(rede, contexto(verificacao = null, checkinTipo = null, checkinEm = null))
        val verificada = viewModelCom(rede, contexto(verificacao = "verificado"))

        aguardando.confirmarPresenca().join()
        verificada.confirmarPresenca().join()

        assertTrue(rede.caminhos.isEmpty())
    }

    @Test
    fun `segundo toque com a confirmacao em voo nao manda outra`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        val rede = Rede { runBlocking { liberar.await() }; respond(verificadoJson, HttpStatusCode.OK, json) }
        val vm = viewModelCom(rede)

        val primeira = vm.confirmarPresenca()
        assertTrue(vm.estado.value.enviando)
        vm.confirmarPresenca()
        liberar.complete(Unit)
        withTimeout(5_000) { primeira.join() }

        assertEquals(1, rede.caminhos.size)
    }

    @Test
    fun `409 checkin_ja_confirmado nao e falha e a presenca passa a verificada`() = runBlocking {
        val vm = viewModelCom(Rede { recusa(HttpStatusCode.Conflict, "checkin_ja_confirmado") })

        vm.confirmarPresenca().join()

        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)
        assertEquals(AvisoDaConfirmacao.JA_CONFIRMADA, vm.estado.value.aviso)
        assertFalse(vm.estado.value.aviso!!.erro)
    }

    @Test
    fun `409 checkin_pendente diz que o painel esta velho e tira o botao`() = runBlocking {
        val vm = viewModelCom(Rede { recusa(HttpStatusCode.Conflict, "checkin_pendente") })

        vm.confirmarPresenca().join()

        assertEquals(AvisoDaConfirmacao.CHECKIN_PENDENTE, vm.estado.value.aviso)
        assertEquals(PresencaDoTurno.AGUARDANDO, vm.estado.value.presenca)
        assertFalse(vm.estado.value.podeConfirmar)
        assertNull(vm.estado.value.contexto.checkinEm)
    }

    private fun falhaDe(rede: Rede): EstadoTurnoDoContratante {
        val vm = viewModelCom(rede)
        runBlocking { vm.confirmarPresenca().join() }
        return vm.estado.value
    }

    @Test
    fun `404, 403 e 401 tem mensagem propria e deixam o botao disponivel`() {
        val casos = listOf(
            Triple(HttpStatusCode.NotFound, "nao_encontrado", AvisoDaConfirmacao.NAO_ENCONTRADO),
            Triple(HttpStatusCode.Forbidden, "sem_permissao", AvisoDaConfirmacao.SEM_PERMISSAO),
            Triple(HttpStatusCode.Unauthorized, "nao_autenticado", AvisoDaConfirmacao.SESSAO_EXPIRADA),
        )
        for ((status, codigo, esperado) in casos) {
            val estado = falhaDe(Rede { recusa(status, codigo) })

            assertEquals(esperado, estado.aviso, codigo)
            assertTrue(estado.aviso!!.erro, codigo)
            assertTrue(estado.podeConfirmar, codigo)
        }
    }

    @Test
    fun `sem rede avisa e deixa tentar de novo`() {
        val estado = falhaDe(Rede { throw ConnectTimeoutException("sem rede") })

        assertEquals(AvisoDaConfirmacao.SEM_REDE, estado.aviso)
        assertTrue(estado.podeConfirmar)
    }

    @Test
    fun `erro 500 em JSON e codigo desconhecido viram generico`() {
        assertEquals(AvisoDaConfirmacao.GENERICO, falhaDe(Rede { recusa(HttpStatusCode.InternalServerError, "erro_interno") }).aviso)
        assertEquals(AvisoDaConfirmacao.GENERICO, falhaDe(Rede { recusa(HttpStatusCode.UnprocessableEntity, "codigo_novo") }).aviso)
    }

    @Test
    fun `200 com HTML, 502 com HTML e 200 sem campo obrigatorio viram generico e liberam o botao`() {
        val casos = listOf<Rede>(
            Rede { respond("<html>ok</html>", HttpStatusCode.OK, html) },
            Rede { respond("<html>502</html>", HttpStatusCode.BadGateway, html) },
            Rede { respond("""{"turno_id":"t1"}""", HttpStatusCode.OK, json) },
        )
        for (rede in casos) {
            val estado = falhaDe(rede)

            assertEquals(AvisoDaConfirmacao.GENERICO, estado.aviso)
            assertFalse(estado.enviando)
            assertTrue(estado.podeConfirmar)
        }
    }

    @Test
    fun `lancamento escapando do servico tambem vira generico e libera o botao`() = runBlocking {
        val vm = AcompanhamentoContratanteViewModel(
            contexto = contexto(),
            confirmar = { error("explodiu") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.confirmarPresenca().join()

        assertEquals(AvisoDaConfirmacao.GENERICO, vm.estado.value.aviso)
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `nova tentativa depois da falha limpa o aviso e confirma`() = runBlocking {
        var tentativa = 0
        val vm = viewModelCom(Rede { if (++tentativa == 1) throw ConnectTimeoutException("sem rede") else respond(verificadoJson, HttpStatusCode.OK, json) })

        vm.confirmarPresenca().join()
        assertEquals(AvisoDaConfirmacao.SEM_REDE, vm.estado.value.aviso)
        vm.confirmarPresenca().join()

        assertEquals(AvisoDaConfirmacao.CONFIRMADA_AGORA, vm.estado.value.aviso)
        assertEquals(PresencaDoTurno.VERIFICADA, vm.estado.value.presenca)
    }

    // ── A folha de motivos da casa (Vmfnk4gQ) ─────────────────────────────────────────────────────────────────────────

    private fun viewModelDoCancelamento(enviados: MutableList<Pair<String, String>>): AcompanhamentoContratanteViewModel =
        AcompanhamentoContratanteViewModel(
            contexto().copy(posicaoId = "posicao", estadoDaPosicao = "confirmada"),
            { error("não confirma") },
            CoroutineScope(Dispatchers.Unconfined),
            cancelar = { posicao, motivo ->
                enviados += posicao to motivo
                br.com.frila.core.dominio.modelo.ResultadoCancelamento("posicao", true, false)
            },
            relogio = { Instant.EPOCH },
        )

    @Test fun `escolher Movimento menor manda esse texto como motivo, e nao o nome do enum`() {
        val enviados = mutableListOf<Pair<String, String>>()
        val vm = viewModelDoCancelamento(enviados)
        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.MOVIMENTO_MENOR)

        vm.confirmarCancelamento()!!.let { kotlinx.coroutines.runBlocking { it.join() } }

        assertEquals(listOf("posicao" to "Movimento menor que o esperado"), enviados)
    }

    @Test fun `o detalhe opcional vai depois de dois pontos`() {
        val enviados = mutableListOf<Pair<String, String>>()
        val vm = viewModelDoCancelamento(enviados)
        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.PROBLEMA_NO_LOCAL)
        vm.mudarDetalhesDoCancelamento("  Faltou luz  ")

        kotlinx.coroutines.runBlocking { vm.confirmarCancelamento()!!.join() }

        assertEquals("Problema no estabelecimento: Faltou luz", enviados.single().second)
    }

    @Test fun `Outro motivo sem detalhe fica travado, e com 2 caracteres tambem`() {
        val enviados = mutableListOf<Pair<String, String>>()
        val vm = viewModelDoCancelamento(enviados)
        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.OUTRO)

        assertNull(vm.estado.value.motivoCompletoDoCancelamento)
        assertNull(vm.confirmarCancelamento())
        vm.mudarDetalhesDoCancelamento("ab")
        assertNull(vm.estado.value.motivoCompletoDoCancelamento)
        assertNull(vm.confirmarCancelamento())
        assertTrue(enviados.isEmpty(), "nada foi enviado")
    }

    @Test fun `Outro motivo com detalhe manda so o detalhe`() {
        val enviados = mutableListOf<Pair<String, String>>()
        val vm = viewModelDoCancelamento(enviados)
        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.OUTRO)
        vm.mudarDetalhesDoCancelamento("Fechamos mais cedo")

        kotlinx.coroutines.runBlocking { vm.confirmarCancelamento()!!.join() }

        assertEquals("Fechamos mais cedo", enviados.single().second)
    }

    @Test fun `sem motivo escolhido nao envia`() {
        val enviados = mutableListOf<Pair<String, String>>()
        val vm = viewModelDoCancelamento(enviados)
        vm.pedirCancelamento()

        assertNull(vm.confirmarCancelamento())
        assertTrue(enviados.isEmpty())
    }

    @Test fun `abrir de novo ou desistir limpa o motivo e o detalhe`() {
        val vm = viewModelDoCancelamento(mutableListOf())
        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.OUTRO)
        vm.mudarDetalhesDoCancelamento("texto")

        vm.desistir()
        assertNull(vm.estado.value.motivoDoCancelamento)
        assertEquals("", vm.estado.value.detalhesDoCancelamento)

        vm.pedirCancelamento()
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.OUTRO)
        vm.pedirCancelamento()
        assertNull(vm.estado.value.motivoDoCancelamento, "a folha reaberta começa sem motivo")
    }

    @Test fun `escolher motivo fora da folha aberta nao muda o estado`() {
        val vm = viewModelDoCancelamento(mutableListOf())
        vm.escolherMotivoDoCancelamento(MotivoDeCancelamentoDaCasa.OUTRO)
        assertNull(vm.estado.value.motivoDoCancelamento)
    }

    // ── Turno já avaliado pela casa (QBAAgKth) ────────────────────────────────────────────────────────────────────────

    private fun viewModelDaAvaliacao(
        contexto: ContextoDoTurnoContratante = contexto(verificacao = "verificado").copy(estabelecimentoId = "casa-1"),
        fila: FilaDeAcoes? = null,
        lerAvaliacaoDaCasa: (suspend (String, String) -> Boolean?)?,
    ) = AcompanhamentoContratanteViewModel(
        contexto = contexto,
        confirmar = { error("não confirma") },
        escopo = CoroutineScope(Dispatchers.Unconfined),
        filaDeAcoes = fila,
        contaAtual = { "conta" },
        lerTurnoDaCasa = lerAvaliacaoDaCasa?.let { ler -> { turno, casa -> LidoDoTurnoDaCasa(ler(turno, casa), saiu = false) } },
    )

    @Test fun `o servidor traz a avaliacao da casa e o turno passa a avaliado, com a resposta`() {
        var pedido: Pair<String, String>? = null
        val vm = viewModelDaAvaliacao { turnoId, casa -> pedido = turnoId to casa; true }

        assertEquals("t1" to "casa-1", pedido)
        assertTrue(vm.estado.value.jaAvaliado)
        assertEquals(true, vm.estado.value.respostaDaAvaliacao)
    }

    @Test fun `sem avaliacao no servidor o turno segue por avaliar, e uma falha de leitura tambem`() {
        assertFalse(viewModelDaAvaliacao { _, _ -> null }.estado.value.jaAvaliado)
        assertFalse(viewModelDaAvaliacao { _, _ -> throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x") }.estado.value.jaAvaliado)
    }

    @Test fun `sem a casa no contexto nao le o servidor`() {
        var leituras = 0
        viewModelDaAvaliacao(contexto = contexto(verificacao = "verificado")) { _, _ -> leituras++; true }
        assertEquals(0, leituras)
    }

    @Test fun `a avaliacao que esta na fila offline conta como avaliada, e a do servidor tem a palavra final`() {
        val fila = FilaDeAcoes(null)
        val vm = viewModelDaAvaliacao(fila = fila) { _, _ -> null }
        assertFalse(vm.estado.value.jaAvaliado)

        fila.enfileirar(AcaoPendente(TipoAcaoPendente.AVALIACAO, "conta", Instant.EPOCH.toString(), turnoId = "t1", resposta = false))
        assertTrue(vm.estado.value.jaAvaliado)
        assertEquals(false, vm.estado.value.respostaDaAvaliacao, "a fila diz Não")

        // O servidor, quando traz a dele, é o que vale.
        val comServidor = viewModelDaAvaliacao(fila = fila) { _, _ -> true }
        assertEquals(true, comServidor.estado.value.respostaDaAvaliacao)
    }

    @Test fun `a avaliacao de outro turno ou de outra conta na fila nao conta`() {
        val fila = FilaDeAcoes(null)
        val vm = viewModelDaAvaliacao(fila = fila) { _, _ -> null }

        fila.enfileirar(AcaoPendente(TipoAcaoPendente.AVALIACAO, "conta", Instant.EPOCH.toString(), turnoId = "outro", resposta = true))
        fila.enfileirar(AcaoPendente(TipoAcaoPendente.AVALIACAO, "outra-conta", Instant.EPOCH.toString(), turnoId = "t1", resposta = true))

        assertFalse(vm.estado.value.jaAvaliado)
    }

    @Test fun `ao voltar da tela de avaliacao a releitura do contexto traz a avaliacao nova`() {
        var gravada: Boolean? = null
        val vm = viewModelDaAvaliacao { _, _ -> gravada }
        assertFalse(vm.estado.value.jaAvaliado)

        gravada = true
        vm.atualizarContexto(vm.estado.value.contexto)

        assertTrue(vm.estado.value.jaAvaliado)
        assertEquals(true, vm.estado.value.respostaDaAvaliacao)
    }
}
