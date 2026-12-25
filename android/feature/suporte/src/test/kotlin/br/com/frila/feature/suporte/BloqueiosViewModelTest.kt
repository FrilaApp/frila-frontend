package br.com.frila.feature.suporte

import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ItemBloqueioDto
import br.com.frila.core.rede.ServicoConfianca
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BloqueiosViewModelTest {

    private val ana = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
    private val bar = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"

    private fun item(tipo: String, id: String, nome: String) =
        """{"alvo_tipo":"$tipo","alvo_id":"$id","nome":"$nome","criado_em":"2026-11-10T12:00:00Z"}"""

    private val doisBloqueios = "[${item("profissional", ana, "Ana Souza")},${item("estabelecimento", bar, "Bar do Zé")}]"

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val desbloqueioOk = """{"alvo_tipo":"profissional","alvo_id":"$ana","criado_em":"2026-11-10T12:00:00Z"}"""

    private class Pedido(val caminho: String, val corpo: Map<String, String>)

    private class Rede(val resposta: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val pedidos = mutableListOf<Pedido>()
        fun desbloqueios() = pedidos.filter { it.caminho.endsWith("/desbloquear") }
    }

    private fun viewModelCom(rede: Rede): BloqueiosViewModel {
        val engine = MockEngine { request ->
            val corpo = (request.body as? TextContent)?.text
                ?.let { ClienteSupabase.jsonFrila.parseToJsonElement(it).jsonObject.mapValues { e -> e.value.jsonPrimitive.content } }
                .orEmpty()
            rede.pedidos += Pedido(request.url.encodedPath, corpo)
            rede.resposta(this, request)
        }
        val servico = ServicoConfianca(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return BloqueiosViewModel(
            listar = servico::listarBloqueios,
            desfazer = servico::desbloquear,
            bloquear = servico::bloquear,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun MockRequestHandleScope.ok(corpo: String) = respond(corpo, HttpStatusCode.OK, json)

    private fun MockRequestHandleScope.recusa(status: HttpStatusCode, codigo: String, detalhes: String? = null) =
        respond(
            content = """{"code":"$codigo","message":"x","details":${detalhes?.let { "\"$it\"" } ?: "null"}}""",
            status = status,
            headers = json,
        )

    private fun BloqueiosViewModel.nomes() = (estado.value.estado as EstadoBloqueios.Conteudo).itens.map { it.nome }

    @Test
    fun `comeca carregando e carregar mostra a lista lida de POST rpc listar_bloqueios`() = runBlocking {
        val rede = Rede { ok(doisBloqueios) }
        val vm = viewModelCom(rede)
        assertEquals(EstadoBloqueios.Carregando, vm.estado.value.estado)

        vm.carregar().join()

        assertEquals(listOf("Ana Souza", "Bar do Zé"), vm.nomes())
        assertEquals("/rest/v1/rpc/listar_bloqueios", rede.pedidos.single().caminho)
    }

    @Test
    fun `lista vazia e estado Vazio, nao erro`() = runBlocking {
        val vm = viewModelCom(Rede { ok("[]") })

        vm.carregar().join()

        assertEquals(EstadoBloqueios.Vazio, vm.estado.value.estado)
    }

    @Test
    fun `sem rede sem lista vira SemRede e tentar novamente recupera`() = runBlocking {
        var offline = true
        val vm = viewModelCom(Rede { if (offline) throw ConnectTimeoutException("sem rota", null) else ok(doisBloqueios) })

        vm.carregar().join()
        assertEquals(EstadoBloqueios.SemRede, vm.estado.value.estado)

        offline = false
        vm.carregar().join()
        assertEquals(listOf("Ana Souza", "Bar do Zé"), vm.nomes())
    }

    @Test
    fun `erro 500 e corpo nao JSON viram Erro com a mensagem de carregar`() = runBlocking {
        val vm500 = viewModelCom(Rede { recusa(HttpStatusCode.InternalServerError, "erro_interno") })
        vm500.carregar().join()
        assertEquals(EstadoBloqueios.Erro(TextosBloqueios.ERRO_CARREGAR), vm500.estado.value.estado)

        val vmHtml = viewModelCom(Rede { respond("<html>502</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html")) })
        vmHtml.carregar().join()
        assertEquals(EstadoBloqueios.Erro(TextosBloqueios.ERRO_CARREGAR), vmHtml.estado.value.estado)
    }

    @Test
    fun `conta suspensa ao carregar mostra o texto da suspensao`() = runBlocking {
        val vm = viewModelCom(Rede { recusa(HttpStatusCode.Forbidden, "sem_permissao", "conta_suspensa") })

        vm.carregar().join()

        assertEquals(EstadoBloqueios.Erro(TextosBloqueios.CONTA_SUSPENSA), vm.estado.value.estado)
    }

    @Test
    fun `recarga que falha com a lista na tela mantem a lista e mostra a mensagem`() = runBlocking {
        var offline = false
        val vm = viewModelCom(Rede { if (offline) throw ConnectTimeoutException("sem rota", null) else ok(doisBloqueios) })
        vm.carregar().join()

        offline = true
        vm.carregar().join()

        assertEquals(listOf("Ana Souza", "Bar do Zé"), vm.nomes())
        assertEquals(TextosBloqueios.SEM_REDE, vm.estado.value.mensagemErro)
    }

    @Test
    fun `desbloquear manda POST desbloquear com o par tipo e id e rele a lista no servidor`() = runBlocking {
        var desbloqueou = false
        val rede = Rede { request ->
            if (request.url.encodedPath.endsWith("/desbloquear")) {
                desbloqueou = true
                ok(desbloqueioOk)
            } else {
                ok(if (desbloqueou) "[${item("estabelecimento", bar, "Bar do Zé")}]" else doisBloqueios)
            }
        }
        val vm = viewModelCom(rede)
        vm.carregar().join()

        vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()).join()

        assertEquals("/rest/v1/rpc/desbloquear", rede.desbloqueios().single().caminho)
        assertEquals(mapOf("alvo_tipo" to "profissional", "alvo_id" to ana), rede.desbloqueios().single().corpo)
        assertEquals(2, rede.pedidos.count { it.caminho.endsWith("/listar_bloqueios") })
        assertEquals(listOf("Bar do Zé"), vm.nomes())
        assertNull(vm.estado.value.desbloqueando)
        assertNull(vm.estado.value.mensagemErro)
    }

    @Test
    fun `desbloquear o ultimo item leva ao estado Vazio`() = runBlocking {
        var desbloqueou = false
        val vm = viewModelCom(
            Rede { request ->
                if (request.url.encodedPath.endsWith("/desbloquear")) {
                    desbloqueou = true
                    ok(desbloqueioOk)
                } else {
                    ok(if (desbloqueou) "[]" else "[${item("profissional", ana, "Ana Souza")}]")
                }
            },
        )
        vm.carregar().join()

        vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()).join()

        assertEquals(EstadoBloqueios.Vazio, vm.estado.value.estado)
    }

    @Test
    fun `profissional e estabelecimento com o mesmo id sao itens diferentes`() = runBlocking {
        val mesmo = "cccccccc-cccc-cccc-cccc-cccccccccccc"
        var desbloqueou = false
        val vm = viewModelCom(
            Rede { request ->
                if (request.url.encodedPath.endsWith("/desbloquear")) {
                    desbloqueou = true
                    ok(desbloqueioOk)
                } else {
                    ok(if (desbloqueou) "[${item("estabelecimento", mesmo, "Casa")}]" else "[${item("profissional", mesmo, "Pessoa")},${item("estabelecimento", mesmo, "Casa")}]")
                }
            },
        )
        vm.carregar().join()

        vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()).join()

        assertEquals(listOf("Casa"), vm.nomes())
    }

    @Test
    fun `um desbloqueio por vez - o segundo toque com o primeiro em voo nao dispara outro pedido`() = runBlocking {
        val solta = CompletableDeferred<Unit>()
        var envios = 0
        var desfez = false
        val itens = listOf(
            ItemBloqueioDto("profissional", ana, "Ana Souza", "2026-11-10T12:00:00Z"),
            ItemBloqueioDto("estabelecimento", bar, "Bar do Zé", "2026-11-10T12:00:00Z"),
        )
        val vm = BloqueiosViewModel(
            listar = { if (desfez) listOf(itens[1]) else itens },
            desfazer = { tipo, id -> envios++; solta.await(); desfez = true; BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        val primeiro = vm.desbloquear(itens[0])
        assertEquals("profissional:$ana", vm.estado.value.desbloqueando)
        vm.desbloquear(itens[1]).join()
        solta.complete(Unit)
        primeiro.join()

        assertEquals(1, envios)
        assertEquals(listOf("Bar do Zé"), vm.nomes())
    }

    private fun recusaAoDesbloquear(status: HttpStatusCode, codigo: String, detalhes: String?, esperado: String) = runBlocking {
        val vm = viewModelCom(
            Rede { request ->
                if (request.url.encodedPath.endsWith("/desbloquear")) recusa(status, codigo, detalhes) else ok(doisBloqueios)
            },
        )
        vm.carregar().join()

        vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()).join()

        assertEquals(esperado, vm.estado.value.mensagemErro)
        assertNull(vm.estado.value.desbloqueando)
        assertEquals(listOf("Ana Souza", "Bar do Zé"), vm.nomes())
    }

    @Test
    fun `403 conta suspensa diz que os bloqueios nao mudam enquanto durar a suspensao`() =
        recusaAoDesbloquear(HttpStatusCode.Forbidden, "sem_permissao", "conta_suspensa", TextosBloqueios.CONTA_SUSPENSA)

    @Test
    fun `404 vira o erro de desbloquear, sem o corpo cru`() =
        recusaAoDesbloquear(HttpStatusCode.NotFound, "nao_encontrado", null, TextosBloqueios.ERRO_DESBLOQUEAR)

    @Test
    fun `422 alvo invalido vira o erro de desbloquear`() =
        recusaAoDesbloquear(HttpStatusCode.UnprocessableEntity, "campo_invalido", "alvo_tipo", TextosBloqueios.ERRO_DESBLOQUEAR)

    @Test
    fun `sem rede antes de enviar ao desbloquear diz que o bloqueio continua valendo e tentar de novo funciona`() = runBlocking {
        var offline = true
        var desbloqueou = false
        val vm = viewModelCom(
            Rede { request ->
                if (!request.url.encodedPath.endsWith("/desbloquear")) {
                    ok(if (desbloqueou) "[${item("estabelecimento", bar, "Bar do Zé")}]" else doisBloqueios)
                } else if (offline) {
                    throw ConnectTimeoutException("sem rota", null)
                } else {
                    desbloqueou = true
                    ok(desbloqueioOk)
                }
            },
        )
        vm.carregar().join()
        val primeiro = (vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()

        vm.desbloquear(primeiro).join()
        assertEquals(
            "O bloqueio continua valendo. Não deu para desbloquear agora. Tente de novo em instantes.",
            vm.estado.value.mensagemErro,
        )
        assertNull(vm.estado.value.desbloqueando)

        offline = false
        vm.desbloquear(primeiro).join()
        assertEquals(listOf("Bar do Zé"), vm.nomes())
        assertNull(vm.estado.value.mensagemErro)
    }

    @Test
    fun `quando o pedido e enviado e a resposta se perdeu, orienta a atualizar a lista`() = runBlocking {
        val causas: List<MockRequestHandleScope.() -> HttpResponseData> = listOf(
            { throw SocketTimeoutException("tempo esgotado", null) },
            { throw IOException("unexpected end of stream") },
            { recusa(HttpStatusCode.InternalServerError, "erro_interno", null) },
        )
        for (causa in causas) {
            val vm = viewModelCom(
                Rede { request ->
                    if (request.url.encodedPath.endsWith("/desbloquear")) causa() else ok(doisBloqueios)
                },
            )
            vm.carregar().join()
            vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()).join()

            assertEquals(
                "Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.",
                vm.estado.value.mensagemErro,
            )
            assertNull(vm.estado.value.desbloqueando)
            assertNull(vm.estado.value.desbloqueadoRecente)
        }
    }

    @Test
    fun `resposta ilegivel de gateway nao prende a tela em desbloqueando`() = runBlocking {
        val vm = viewModelCom(
            Rede { request ->
                if (request.url.encodedPath.endsWith("/desbloquear")) {
                    respond("<html>502</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                } else {
                    ok(doisBloqueios)
                }
            },
        )
        vm.carregar().join()

        vm.desbloquear((vm.estado.value.estado as EstadoBloqueios.Conteudo).itens.first()).join()

        assertFalse(vm.estado.value.desbloqueando != null)
        assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vm.estado.value.mensagemErro)
    }

    // ── T13 (profissional): releitura da lista, casas da mesma pessoa, falha ao reler e bloquear de novo ─────────────

    @Test
    fun `desbloquear uma casa ligada a outra pela mesma pessoa rele a lista e tira as duas`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        val barB = ItemBloqueioDto("estabelecimento", "b2", "Bar B", "2026-11-10T12:00:00Z")
        val outra = ItemBloqueioDto("estabelecimento", "b3", "Café C", "2026-11-10T12:00:00Z")
        var listaAtual = listOf(barA, barB, outra)
        val desfeitos = mutableListOf<String>()
        val vm = BloqueiosViewModel(
            listar = { listaAtual },
            desfazer = { tipo, id ->
                desfeitos += "$tipo:$id"
                // No servidor, desbloquear Bar A solta também Bar B porque compartilham a mesma pessoa na equipe.
                listaAtual = listOf(outra)
                BloqueioDto(tipo, id, "2026-11-10T12:00:00Z")
            },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        assertEquals(listOf("Bar A", "Bar B", "Café C"), vm.nomes())

        vm.desbloquear(barA).join()

        assertEquals(listOf("estabelecimento:b1"), desfeitos)
        assertEquals(listOf("Café C"), vm.nomes())
        assertEquals(barA, vm.estado.value.desbloqueadoRecente)
    }

    @Test
    fun `falha de rede ao reler depois de desbloquear nao diz que desbloqueou e nao mostra o recado`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        var leituras = 0
        val vm = BloqueiosViewModel(
            listar = {
                leituras++
                if (leituras == 1) listOf(barA) else throw ConnectTimeoutException("sem rota", null)
            },
            desfazer = { tipo, id -> BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.desbloquear(barA).join()

        assertNull(vm.estado.value.desbloqueadoRecente)
        assertNull(vm.estado.value.desbloqueando)
        assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vm.estado.value.mensagemErro)
        assertEquals(listOf("Bar A"), vm.nomes())
    }

    @Test
    fun `bloquear de novo reenvia o bloqueio do estabelecimento e rele a lista`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        val barB = ItemBloqueioDto("estabelecimento", "b2", "Bar B", "2026-11-10T12:00:00Z")
        var listaAtual = listOf(barA, barB)
        val bloqueados = mutableListOf<Pair<String, String>>()
        val vm = BloqueiosViewModel(
            listar = { listaAtual },
            desfazer = { tipo, id -> listaAtual = emptyList(); BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            bloquear = { tipo, id -> bloqueados += tipo to id; listaAtual = listOf(barA, barB); BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        vm.desbloquear(barA).join()
        assertEquals(EstadoBloqueios.Vazio, vm.estado.value.estado)
        assertEquals(barA, vm.estado.value.desbloqueadoRecente)

        vm.bloquearDeNovo().join()

        assertEquals(listOf("estabelecimento" to "b1"), bloqueados)
        assertEquals(listOf("Bar A", "Bar B"), vm.nomes())
        assertNull(vm.estado.value.desbloqueadoRecente)
        assertFalse(vm.estado.value.bloqueandoDeNovo)
    }

    @Test
    fun `se a lista relida ainda contiver o id, nao afirma que foi desbloqueado`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        val vm = BloqueiosViewModel(
            listar = { listOf(barA) },
            desfazer = { tipo, id -> BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.desbloquear(barA).join()

        assertNull(vm.estado.value.desbloqueadoRecente)
        assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vm.estado.value.mensagemErro)
        assertEquals(listOf("Bar A"), vm.nomes())
    }

    @Test
    fun `falha ao bloquear de novo mantem o recado para tentar outra vez`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        var listaAtual = listOf(barA)
        val vm = BloqueiosViewModel(
            listar = { listaAtual },
            desfazer = { tipo, id -> listaAtual = emptyList(); BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            bloquear = { _, _ -> throw ConnectTimeoutException("sem rota", null) },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        vm.desbloquear(barA).join()

        vm.bloquearDeNovo().join()

        assertEquals(barA, vm.estado.value.desbloqueadoRecente)
        assertEquals(TextosSuporte.ERRO_SEM_REDE, vm.estado.value.mensagemErro)
        assertFalse(vm.estado.value.bloqueandoDeNovo)
    }

    @Test
    fun `bloquear de novo quando pedido se perde ou falha a releitura diz nao deu para confirmar e mantem a opcao`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        val blocoJson = "[${item("estabelecimento", "b1", "Bar A")}]"
        val causas: List<Pair<String, MockRequestHandleScope.(HttpRequestData, Int) -> HttpResponseData>> = listOf(
            "timeout no bloquear" to { req, _ ->
                if (req.url.encodedPath.endsWith("/bloquear")) throw SocketTimeoutException("tempo esgotado", null)
                ok("[]")
            },
            "queda no meio no bloquear" to { req, _ ->
                if (req.url.encodedPath.endsWith("/bloquear")) throw IOException("unexpected end of stream")
                ok("[]")
            },
            "500 no bloquear" to { req, _ ->
                if (req.url.encodedPath.endsWith("/bloquear")) recusa(HttpStatusCode.InternalServerError, "erro_interno", null)
                else ok("[]")
            },
            "releitura sem rede depois de bloquear" to { req, n ->
                when {
                    req.url.encodedPath.endsWith("/bloquear") -> ok("""{"alvo_tipo":"estabelecimento","alvo_id":"b1","criado_em":"2026-11-10T12:00:00Z"}""")
                    n <= 2 -> ok(if (n == 1) blocoJson else "[]")
                    else -> throw ConnectTimeoutException("sem rota", null)
                }
            },
            "releitura falhou com 500 depois de bloquear" to { req, n ->
                when {
                    req.url.encodedPath.endsWith("/bloquear") -> ok("""{"alvo_tipo":"estabelecimento","alvo_id":"b1","criado_em":"2026-11-10T12:00:00Z"}""")
                    n <= 2 -> ok(if (n == 1) blocoJson else "[]")
                    else -> recusa(HttpStatusCode.InternalServerError, "erro_interno", null)
                }
            },
        )
        for ((_, handler) in causas) {
            var leituras = 0
            var desfez = false
            val vm = viewModelCom(
                Rede { req ->
                    when {
                        req.url.encodedPath.endsWith("/desbloquear") -> {
                            desfez = true
                            ok("""{"alvo_tipo":"estabelecimento","alvo_id":"b1","criado_em":"2026-11-10T12:00:00Z"}""")
                        }
                        req.url.encodedPath.endsWith("/listar_bloqueios") -> {
                            leituras++
                            if (leituras == 1 && !desfez) ok(blocoJson)
                            else if (leituras == 2 && desfez) ok("[]")
                            else handler(req, leituras)
                        }
                        else -> handler(req, leituras)
                    }
                },
            )
            vm.carregar().join()
            vm.desbloquear(barA).join()
            assertEquals(barA, vm.estado.value.desbloqueadoRecente)

            vm.bloquearDeNovo().join()

            assertEquals(TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO, vm.estado.value.mensagemErro)
            assertEquals(barA, vm.estado.value.desbloqueadoRecente)
            assertFalse(vm.estado.value.bloqueandoDeNovo)
        }
    }

    @Test
    fun `bloquear de novo quando a releitura volta sem o id nao afirma bloqueio e mantem a opcao`() = runBlocking {
        val barA = ItemBloqueioDto("estabelecimento", "b1", "Bar A", "2026-11-10T12:00:00Z")
        val outro = ItemBloqueioDto("profissional", "p1", "Ana Souza", "2026-11-10T12:00:00Z")
        var listaAtual = listOf(barA, outro)
        val vm = BloqueiosViewModel(
            listar = { listaAtual },
            desfazer = { tipo, id -> listaAtual = listOf(outro); BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") },
            bloquear = { tipo, id -> BloqueioDto(tipo, id, "2026-11-10T12:00:00Z") }, // servidor não devolveu na releitura seguinte
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        vm.desbloquear(barA).join()
        assertEquals(barA, vm.estado.value.desbloqueadoRecente)

        vm.bloquearDeNovo().join()

        assertEquals(TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO, vm.estado.value.mensagemErro)
        assertEquals(barA, vm.estado.value.desbloqueadoRecente)
        assertFalse(vm.estado.value.bloqueandoDeNovo)
        assertEquals(listOf("Ana Souza"), vm.nomes())
    }

    @Test
    fun `desbloquear repetido sem rede depois de duvida ou releitura perdida nao afirma bloqueio ate lista pedida depois encerrar`() =
        runBlocking {
            val perfis = listOf(
                Triple("profissional", ana, "Ana Souza"),
                Triple("estabelecimento", bar, "Bar do Zé"),
            )
            for ((tipo, id, nome) in perfis) {
                // Caso A: primeira tentativa perde a resposta; tentativa repetida sem rede segue em dúvida.
                var fase = 0
                val vmRespostaPerdida = viewModelCom(
                    Rede { req ->
                        if (req.url.encodedPath.endsWith("/desbloquear")) {
                            when (fase) {
                                0 -> throw SocketTimeoutException("tempo esgotado", null)
                                else -> throw ConnectTimeoutException("sem rota", null)
                            }
                        } else {
                            if (fase == 2) throw ConnectTimeoutException("sem rede no atualizar", null)
                            ok("[${item(tipo, id, nome)}]")
                        }
                    },
                )
                vmRespostaPerdida.carregar().join()
                val alvoA = (vmRespostaPerdida.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()

                vmRespostaPerdida.desbloquear(alvoA).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmRespostaPerdida.estado.value.mensagemErro)

                fase = 1
                vmRespostaPerdida.desbloquear(alvoA).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmRespostaPerdida.estado.value.mensagemErro)

                // Atualizar que falha não encerra a dúvida.
                fase = 2
                vmRespostaPerdida.atualizar().join()
                fase = 1
                vmRespostaPerdida.desbloquear(alvoA).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmRespostaPerdida.estado.value.mensagemErro)

                // Lista pedida depois da dúvida e recebida encerra a dúvida.
                fase = 3
                vmRespostaPerdida.atualizar().join()
                vmRespostaPerdida.desbloquear(alvoA).join()
                assertEquals(TextosBloqueios.BLOQUEIO_CONTINUA, vmRespostaPerdida.estado.value.mensagemErro)

                // Caso B: servidor desbloqueia 200 OK, releitura se perde; tentativa repetida sem rede também não afirma bloqueio.
                var leiturasB = 0
                var desbloqueiosB = 0
                val vmReleituraPerdida = viewModelCom(
                    Rede { req ->
                        if (req.url.encodedPath.endsWith("/desbloquear")) {
                            desbloqueiosB++
                            if (desbloqueiosB == 1) ok("""{"alvo_tipo":"$tipo","alvo_id":"$id","criado_em":"2026-11-10T12:00:00Z"}""")
                            else throw ConnectTimeoutException("sem rota", null)
                        } else {
                            leiturasB++
                            if (leiturasB == 1 || leiturasB == 4) ok("[${item(tipo, id, nome)}]")
                            else throw ConnectTimeoutException("sem rede na releitura", null)
                        }
                    },
                )
                vmReleituraPerdida.carregar().join()
                val alvoB = (vmReleituraPerdida.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()

                vmReleituraPerdida.desbloquear(alvoB).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmReleituraPerdida.estado.value.mensagemErro)

                vmReleituraPerdida.desbloquear(alvoB).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmReleituraPerdida.estado.value.mensagemErro)

                // Recarga que falha (leitura 3) mantém a dúvida; recarga que retorna (leitura 4) encerra.
                vmReleituraPerdida.atualizar().join()
                vmReleituraPerdida.desbloquear(alvoB).join()
                assertEquals(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO, vmReleituraPerdida.estado.value.mensagemErro)

                vmReleituraPerdida.atualizar().join()
                vmReleituraPerdida.desbloquear(alvoB).join()
                assertEquals(TextosBloqueios.BLOQUEIO_CONTINUA, vmReleituraPerdida.estado.value.mensagemErro)
            }
        }
}
