package br.com.frila.feature.vagas.escala

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.ModoDaVaga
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EscalaDeEventoViewModelTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val html = headersOf(HttpHeaders.ContentType, "text/html")

    /** Quarta-feira, 12h em Brasília. O evento nasce daqui a 7 dias (17/11), às 18h. */
    private val base: Instant = Instant.parse("2026-11-10T15:00:00Z")

    private val funcoesJson = """
        [{"id":"f1","nome":"Garçom","categoria":"Salão"},{"id":"f2","nome":"Cozinheiro","categoria":"Cozinha"}]
    """.trimIndent()
    private val publicadaJson = """{"evento_id":"ev1","vagas":[{"vaga_id":"v1","posicoes":["p1","p2"]},{"vaga_id":"v2","posicoes":["p3"]}]}"""

    private class Pedido(val caminho: String, val corpo: JsonObject?)

    private class Rede(
        val publicar: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        val funcoes: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { respond("[]", HttpStatusCode.OK) },
    ) {
        val pedidos = mutableListOf<Pedido>()
        val publicacoes get() = pedidos.filter { it.caminho.endsWith("/publicar_escala") }
    }

    private var agora: Instant = base
    private var chaves = 0

    private fun viewModelCom(rede: Rede, guarda: GuardaDaEscala? = null): EscalaDeEventoViewModel {
        val engine = MockEngine { request ->
            val corpo = (request.body as? TextContent)?.text?.let { ClienteSupabase.jsonFrila.parseToJsonElement(it).jsonObject }
            rede.pedidos += Pedido(request.url.encodedPath, corpo)
            if (request.url.encodedPath.endsWith("/funcao")) rede.funcoes(this, request) else rede.publicar(this, request)
        }
        val servico = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return EscalaDeEventoViewModel(
            estabelecimento = EstabelecimentoDaVaga(
                id = "e1",
                endereco = "CLS 408, Bloco B, Loja 12",
                regiaoAdministrativa = "Plano Piloto",
                ponto = CoordenadaDto(-15.7942, -47.8822),
            ),
            buscarFuncoes = servico::listarFuncoes,
            enviarEscala = servico::publicarEscala,
            relogio = { agora },
            novaChave = { "chave-${++chaves}" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            guarda = guarda,
        )
    }

    private fun redeOk() = Rede(
        publicar = { respond(publicadaJson, HttpStatusCode.OK, json) },
        funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
    )

    private fun MockRequestHandleScope.recusa(status: HttpStatusCode, codigo: String, detalhes: String? = null) =
        respond(
            content = """{"code":"$codigo","message":"x","details":${detalhes?.let { "\"$it\"" } ?: "null"}}""",
            status = status,
            headers = json,
        )

    /** Evento com nome e duas vagas válidas: Garçom (R$ 180, 4 pessoas) e Cozinheiro (R$ 220, 2 pessoas). */
    private fun EscalaDeEventoViewModel.preencher() {
        runBlocking { carregarFuncoes().join() }
        editarNome("  Formatura de Direito  ")
        val primeira = estado.value.itens.single().id
        escolherFuncao(primeira, "f1")
        editarValor(primeira, "180")
        editarPosicoes(primeira, "4")
        editarResponsavel(primeira, "  Lia  ")
        adicionarVaga()
        val segunda = estado.value.itens.last().id
        escolherFuncao(segunda, "f2")
        editarValor(segunda, "220,50")
        editarPosicoes(segunda, "2")
    }

    // ---- Publicação válida ----

    @Test
    fun `escala valida manda um POST so com o evento, as vagas e a chave unica`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()

        val pedido = rede.publicacoes.single()
        assertEquals("/rest/v1/rpc/publicar_escala", pedido.caminho)
        val corpo = pedido.corpo!!
        assertEquals(setOf("estabelecimento_id", "evento", "vagas", "chave"), corpo.keys)
        assertEquals("e1", corpo["estabelecimento_id"]!!.jsonPrimitive.content)
        assertEquals("chave-1", corpo["chave"]!!.jsonPrimitive.content)
        val evento = corpo["evento"]!!.jsonObject
        assertEquals("Formatura de Direito", evento["nome"]!!.jsonPrimitive.content)
        assertEquals("2026-11-17", evento["data"]!!.jsonPrimitive.content)
        assertEquals("CLS 408, Bloco B, Loja 12", evento["local"]!!.jsonPrimitive.content)
        assertEquals("Plano Piloto", evento["regiao_administrativa"]!!.jsonPrimitive.content)
        val vagas = corpo["vagas"]!!.jsonArray
        assertEquals(2, vagas.size)
        val primeira = vagas[0].jsonObject
        assertEquals("f1", primeira["funcao_id"]!!.jsonPrimitive.content)
        assertEquals("2026-11-17T21:00:00Z", primeira["inicio_em"]!!.jsonPrimitive.content)
        assertEquals("2026-11-18T01:00:00Z", primeira["fim_em"]!!.jsonPrimitive.content)
        assertEquals("18000", primeira["valor_centavos"]!!.jsonPrimitive.content)
        assertEquals("4", primeira["posicoes"]!!.jsonPrimitive.content)
        assertEquals("Lia", primeira["responsavel_local"]!!.jsonPrimitive.content)
        assertEquals("urgencia", primeira["modo"]!!.jsonPrimitive.content)
        // A segunda vaga herda o horário e o responsável da primeira; só o que mudou é dela.
        val segunda = vagas[1].jsonObject
        assertEquals("f2", segunda["funcao_id"]!!.jsonPrimitive.content)
        assertEquals("22050", segunda["valor_centavos"]!!.jsonPrimitive.content)
        assertEquals("Lia", segunda["responsavel_local"]!!.jsonPrimitive.content)
        assertTrue("chave" !in primeira.keys && "local" !in primeira.keys)

        val estado = vm.estado.value
        assertEquals("ev1", estado.publicada?.eventoId)
        assertEquals(2, estado.publicada?.vagas?.size)
        assertTrue(estado.concluida)
        assertNull(estado.pendente)
        assertFalse(estado.enviando)
    }

    // ---- Tudo ou nada, antes da rede ----

    @Test
    fun `uma vaga errada impede a escala inteira e nada vai ao servidor`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        val segunda = vm.estado.value.itens.last().id
        vm.editarValor(segunda, "")

        vm.publicar().join()

        assertTrue(rede.publicacoes.isEmpty())
        val estado = vm.estado.value
        assertEquals(ErroGlobalEscala.CONFIRA_CAMPOS, estado.erro)
        assertEquals(setOf(CampoDoItem.VALOR), estado.errosDosItens[segunda]!!.keys)
        assertNull(estado.errosDosItens[estado.itens.first().id])
        assertNull(estado.publicada)
        assertTrue(estado.podeEditar)
    }

    @Test
    fun `nome do evento aceita de 3 a 100 letras depois de aparado`() = runBlocking {
        listOf("abc", "x".repeat(100), "  abc  ", " " + "x".repeat(100) + " ").forEach { nome ->
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher()
            vm.editarNome(nome)

            vm.publicar().join()

            assertNull(vm.estado.value.errosDoEvento[CampoDoEvento.NOME], "'$nome'")
            assertEquals(1, rede.publicacoes.size, "'$nome'")
        }
    }

    @Test
    fun `nome do evento com 2 ou 101 letras, ou so espacos em volta, nao publica`() = runBlocking {
        listOf("ab", "  ab  ", "x".repeat(101), "   ").forEach { nome ->
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher()
            vm.editarNome(nome)

            vm.publicar().join()

            assertEquals(TextosEscala.NOME_CAMPO, vm.estado.value.errosDoEvento[CampoDoEvento.NOME], "'$nome'")
            assertTrue(rede.publicacoes.isEmpty(), "'$nome'")
        }
    }

    @Test
    fun `cada erro global da publicacao tem o texto literal do iOS`() {
        // iOS/.../Contratante/Escala/TextosDaEscala.swift:60-68 (enum Erro).
        val esperado = mapOf(
            ErroGlobalEscala.CONFIRA_CAMPOS to "Confira os campos marcados antes de publicar. Nada foi publicado.",
            ErroGlobalEscala.QUANTIDADE to "Uma escala tem de 1 a 10 vagas. Nada foi publicado.",
            ErroGlobalEscala.SOMA_DE_POSICOES to "A escala passou de 100 pessoas somando todas as vagas. Diminua ou publique outra escala. Nada foi publicado.",
            ErroGlobalEscala.CADASTRO_DA_CASA to "Confira o endereço no cadastro da casa e tente de novo. Nada foi publicado.",
            ErroGlobalEscala.PERFIL_INCOMPATIVEL to "Só quem contrata publica escalas. Nada foi publicado.",
            ErroGlobalEscala.SEM_PERMISSAO to "Sua conta não pode publicar escalas nesta casa. Nada foi publicado.",
            ErroGlobalEscala.CONTA_SUSPENSA to "Sua conta está suspensa e não pode publicar escalas. Nada foi publicado.",
            ErroGlobalEscala.GENERICO to "Não foi possível publicar a escala. Nada foi publicado. Tente novamente.",
        )
        esperado.forEach { (erro, texto) -> assertEquals(texto, erro.mensagem, erro.name) }
    }

    @Test
    fun `texto da incerta e o do iOS, e so a recusa definitiva da primeira tentativa diz que nada foi publicado`() = runBlocking {
        // iOS/.../TextosDaEscala.swift:64 (Erro.incerta).
        assertEquals(
            "Não sabemos se a escala foi publicada. Toque em Tentar de novo: a mesma escala é enviada, sem repetir vagas. Se fechar o app, confira em Minhas vagas antes de publicar de novo.",
            ErroGlobalEscala.INCERTA.mensagem,
        )
        // 1ª tentativa recusada por permissão: foi solta, "Nada foi publicado" é verdade.
        val primeira = viewModelCom(redeEmTres(primeira = recusasDeQuemPode[0], segunda = null))
        primeira.preencher()
        primeira.publicar().join()
        assertEquals("Sua conta não pode publicar escalas nesta casa. Nada foi publicado.", primeira.estado.value.erro?.mensagem)
        // Reenvio recusado por permissão depois de uma tentativa incerta: o texto da incerta.
        val reenvio = viewModelCom(redeEmTres(primeira = null, segunda = recusasDeQuemPode[0]))
        reenvio.preencher()
        reenvio.publicar().join()
        reenvio.publicar().join()
        assertEquals(ErroGlobalEscala.INCERTA.mensagem, reenvio.estado.value.erro?.mensagem)
    }

    @Test
    fun `rotulos do formulario da escala tem o texto literal do iOS`() {
        // iOS/.../Contratante/Escala/TextosDaEscala.swift:37 (somaDePessoas), :50 (verMinhasVagas), :56 (funcao), :55 (responsavel).
        assertEquals("Na escala, cada vaga leva até 100 pessoas, e a soma de todas também.", TextosEscala.POSICOES_NA_ESCALA)
        assertEquals("Ver em Minhas vagas", TextosEscala.VER_MINHAS_VAGAS)
        assertEquals("Escolha a função desta vaga.", TextosEscala.FUNCAO_CAMPO)
        assertEquals("Informe quem recebe os profissionais no local.", TextosEscala.RESPONSAVEL_CAMPO)
    }

    @Test
    fun `mostra todos os campos errados de uma vez`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        runBlocking { vm.carregarFuncoes().join() }
        vm.editarNome("ab")

        vm.publicar().join()

        val estado = vm.estado.value
        assertTrue(rede.publicacoes.isEmpty())
        assertNotNull(estado.errosDoEvento[CampoDoEvento.NOME])
        assertEquals(
            setOf(CampoDoItem.FUNCAO, CampoDoItem.VALOR, CampoDoItem.RESPONSAVEL),
            estado.errosDosItens[estado.itens.single().id]!!.keys,
        )
    }

    @Test
    fun `a soma de posicoes acima de 100 recusa antes da rede`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.editarPosicoes(vm.estado.value.itens[0].id, "60")
        vm.editarPosicoes(vm.estado.value.itens[1].id, "41")

        vm.publicar().join()

        assertTrue(rede.publicacoes.isEmpty())
        assertEquals(ErroGlobalEscala.SOMA_DE_POSICOES, vm.estado.value.erro)
        assertEquals(101, vm.estado.value.totalDePessoas)
    }

    @Test
    fun `posicoes por vaga vao de 1 a 100 na escala`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.preencher()
        val id = vm.estado.value.itens[0].id

        vm.editarPosicoes(id, "101")
        vm.publicar().join()
        assertNotNull(vm.estado.value.errosDosItens[id]?.get(CampoDoItem.POSICOES))

        vm.editarPosicoes(id, "0")
        vm.publicar().join()
        assertNotNull(vm.estado.value.errosDosItens[id]?.get(CampoDoItem.POSICOES))
    }

    @Test
    fun `a selecao exige inicio a mais de 24 horas e volta para urgencia ao mover o inicio`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.preencher()
        val id = vm.estado.value.itens[0].id

        vm.escolherModo(id, ModoDaVaga.SELECAO)
        assertEquals(ModoDaVaga.SELECAO, vm.estado.value.itens[0].modo)

        vm.editarInicio(id, base.plus(Duration.ofHours(3)))
        assertEquals(ModoDaVaga.URGENCIA, vm.estado.value.itens[0].modo)
        vm.escolherModo(id, ModoDaVaga.SELECAO)
        assertEquals(ModoDaVaga.URGENCIA, vm.estado.value.itens[0].modo)
        assertEquals(TextosEscala.SELECAO_SEM_ANTECEDENCIA_CAMPO, vm.estado.value.errosDosItens[id]?.get(CampoDoItem.MODO))
    }

    // ---- Vagas da escala ----

    @Test
    fun `de 1 a 10 vagas, a unica nao sai e a decima primeira nao entra`() {
        val vm = viewModelCom(redeOk())
        vm.removerVaga(vm.estado.value.itens.single().id)
        assertEquals(1, vm.estado.value.itens.size)

        repeat(12) { vm.adicionarVaga() }
        assertEquals(10, vm.estado.value.itens.size)
        assertFalse(vm.estado.value.podeAdicionar)
        assertEquals(10, vm.estado.value.itens.map { it.id }.toSet().size)

        val removida = vm.estado.value.itens[3].id
        vm.removerVaga(removida)
        assertEquals(9, vm.estado.value.itens.size)
        assertTrue(vm.estado.value.itens.none { it.id == removida })
    }

    @Test
    fun `mudar o dia do evento leva os horarios de todas as vagas junto`() {
        val vm = viewModelCom(redeOk())
        vm.adicionarVaga()
        val antes = vm.estado.value.itens.map { it.inicio to it.fim }

        vm.editarData(LocalDate.of(2026, 11, 20))

        val estado = vm.estado.value
        assertEquals(LocalDate.of(2026, 11, 20), estado.data)
        estado.itens.forEachIndexed { indice, item ->
            assertEquals(antes[indice].first.plus(Duration.ofDays(3)), item.inicio)
            assertEquals(antes[indice].second.plus(Duration.ofDays(3)), item.fim)
        }
    }

    // ---- Recusas do servidor: nada foi gravado ----

    @Test
    fun `422 com o caminho de um item marca a vaga certa e libera a edicao`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) recusa(HttpStatusCode.UnprocessableEntity, "campo_invalido", "vagas[1].valor_centavos") else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()

        val estado = vm.estado.value
        val segunda = estado.itens[1].id
        assertEquals(ErroGlobalEscala.CONFIRA_CAMPOS, estado.erro)
        assertEquals(mapOf(segunda to mapOf(CampoDoItem.VALOR to TextosEscala.CAMPO_INVALIDO)), estado.errosDosItens)
        assertNull(estado.pendente)
        assertNull(estado.publicada)
        assertTrue(estado.podeEditar)
        assertFalse(estado.enviando)

        // A tentativa seguinte é outra publicação, com chave nova.
        vm.editarValor(segunda, "200")
        vm.publicar().join()
        assertEquals("chave-1", rede.publicacoes[0].corpo!!["chave"]!!.jsonPrimitive.content)
        assertEquals("chave-2", rede.publicacoes[1].corpo!!["chave"]!!.jsonPrimitive.content)
        assertTrue(vm.estado.value.concluida)
    }

    @Test
    fun `a recusa de uma vaga apos remover outra continua na vaga certa`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) recusa(HttpStatusCode.UnprocessableEntity, "campo_obrigatorio", "vagas[2].responsavel_local") else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.adicionarVaga()
        val terceira = vm.estado.value.itens[2].id
        vm.escolherFuncao(terceira, "f1")
        vm.editarValor(terceira, "100")

        vm.publicar().join()

        assertEquals(setOf(terceira), vm.estado.value.errosDosItens.keys)
        assertEquals(TextosEscala.CAMPO_OBRIGATORIO, vm.estado.value.errosDosItens[terceira]?.get(CampoDoItem.RESPONSAVEL))
        // Remover a primeira vaga não desloca o erro: ele é da vaga, não da posição na lista.
        vm.removerVaga(vm.estado.value.itens[0].id)
        assertEquals(setOf(terceira), vm.estado.value.errosDosItens.keys)
    }

    @Test
    fun `422 do evento marca o nome e o resto vira erro geral`() = runBlocking {
        val casos = listOf(
            Triple("campo_invalido", "evento.nome", ErroGlobalEscala.CONFIRA_CAMPOS),
            Triple("campo_invalido", "evento.local", ErroGlobalEscala.CADASTRO_DA_CASA),
            Triple("campo_invalido", "vagas", ErroGlobalEscala.QUANTIDADE),
            Triple("campo_invalido", "posicoes", ErroGlobalEscala.SOMA_DE_POSICOES),
            Triple("perfil_incompativel", null, ErroGlobalEscala.PERFIL_INCOMPATIVEL),
        )
        casos.forEach { (codigo, detalhes, esperado) ->
            val vm = viewModelCom(Rede(publicar = { recusa(HttpStatusCode.UnprocessableEntity, codigo, detalhes) }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
            vm.preencher()
            vm.publicar().join()
            assertEquals(esperado, vm.estado.value.erro, "$codigo $detalhes")
            assertNull(vm.estado.value.pendente, "$codigo $detalhes")
            if (detalhes == "evento.nome") assertEquals(TextosEscala.NOME_CAMPO, vm.estado.value.errosDoEvento[CampoDoEvento.NOME])
        }
    }

    @Test
    fun `horario invalido e selecao sem antecedencia por vaga apontam o item`() = runBlocking {
        listOf("horario_invalido" to CampoDoItem.FIM, "selecao_sem_antecedencia" to CampoDoItem.MODO).forEach { (codigo, campo) ->
            val vm = viewModelCom(Rede(publicar = { recusa(HttpStatusCode.UnprocessableEntity, codigo, "vagas[0]") }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
            vm.preencher()
            vm.publicar().join()
            val primeira = vm.estado.value.itens[0].id
            assertTrue(campo in vm.estado.value.errosDosItens[primeira]!!.keys, codigo)
            assertEquals(ErroGlobalEscala.CONFIRA_CAMPOS, vm.estado.value.erro)
        }
    }

    @Test
    fun `403 do servidor mostra a mensagem certa`() = runBlocking {
        val casos = listOf(
            Triple(HttpStatusCode.Forbidden, "sem_permissao" to null, ErroGlobalEscala.SEM_PERMISSAO),
            Triple(HttpStatusCode.Forbidden, "sem_permissao" to "conta_suspensa", ErroGlobalEscala.CONTA_SUSPENSA),
            Triple(HttpStatusCode.Unauthorized, "PGRST301" to null, ErroGlobalEscala.SESSAO_EXPIRADA),
        )
        casos.forEach { (status, codigo, esperado) ->
            val vm = viewModelCom(Rede(publicar = { recusa(status, codigo.first, codigo.second) }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
            vm.preencher()
            vm.publicar().join()
            assertEquals(esperado, vm.estado.value.erro, "$status ${codigo.first}")
            assertFalse(vm.estado.value.enviando)
            assertNull(vm.estado.value.publicada)
        }
    }

    // ---- Erro de rede e idempotência ----

    @Test
    fun `sem rede o corpo fica pendente e o reenvio manda a mesma escala com a mesma chave`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) throw ConnectTimeoutException("sem rede") else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()
        assertEquals(ErroGlobalEscala.SEM_REDE, vm.estado.value.erro)
        assertNotNull(vm.estado.value.pendente)
        assertFalse(vm.estado.value.enviando)
        assertFalse(vm.estado.value.podeEditar)

        // Com a escala pendente nada muda: o reenvio é exatamente o que saiu.
        vm.editarNome("Outro nome")
        vm.adicionarVaga()
        vm.removerVaga(vm.estado.value.itens[0].id)
        assertEquals("  Formatura de Direito  ", vm.estado.value.nome)
        assertEquals(2, vm.estado.value.itens.size)

        agora = base.plusSeconds(30)
        vm.publicar().join()

        assertEquals(2, rede.publicacoes.size)
        assertEquals(rede.publicacoes[0].corpo, rede.publicacoes[1].corpo)
        assertEquals("chave-1", rede.publicacoes[1].corpo!!["chave"]!!.jsonPrimitive.content)
        assertEquals(1, chaves)
        assertEquals("ev1", vm.estado.value.publicada?.eventoId)
        assertNull(vm.estado.value.pendente)
    }

    @Test
    fun `resposta que nao e o JSON esperado libera o botao e deixa a escala pendente`() {
        listOf(
            { s: MockRequestHandleScope -> s.respond("<html>ok</html>", HttpStatusCode.OK, html) },
            { s: MockRequestHandleScope -> s.respond("<html>502</html>", HttpStatusCode.BadGateway, html) },
            { s: MockRequestHandleScope -> s.respond("""{"vagas":[]}""", HttpStatusCode.OK, json) },
        ).forEach { resposta ->
            val vm = viewModelCom(Rede(publicar = { resposta(this) }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
            vm.preencher()
            runBlocking { vm.publicar().join() }
            val estado = vm.estado.value
            assertEquals(ErroGlobalEscala.INCERTA, estado.erro)
            assertFalse(estado.enviando)
            assertNull(estado.publicada)
            assertNotNull(estado.pendente)
        }
    }

    @Test
    fun `segundo toque durante o envio nao manda segunda escala`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        val rede = Rede(
            publicar = { runBlocking { liberar.await() }; respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()

        val primeiro = vm.publicar()
        assertTrue(vm.estado.value.enviando)
        vm.publicar()
        liberar.complete(Unit)
        withTimeout(5_000) { primeiro.join() }

        assertEquals(1, rede.publicacoes.size)
        assertEquals("ev1", vm.estado.value.publicada?.eventoId)
    }

    // ---- Funções ----

    @Test
    fun `carregarFuncoes preenche o catalogo e falha com mensagem para tentar de novo`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { if (++tentativa == 1) respond("<html>ok</html>", HttpStatusCode.OK, html) else respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)

        vm.carregarFuncoes().join()
        assertTrue(vm.estado.value.falhaAoCarregarFuncoes)
        assertFalse(vm.estado.value.carregandoFuncoes)

        vm.carregarFuncoes().join()
        assertFalse(vm.estado.value.falhaAoCarregarFuncoes)
        assertEquals(2, vm.estado.value.funcoes.size)
    }

    @Test
    fun `valores positivos fora da faixa sao aceitos na escala e zero ou negativo seguem recusados`() = runBlocking {
        for ((texto, centavosEsperados) in listOf("0,01" to "1", "1000000" to "100000000")) {
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher()
            val primeiro = vm.estado.value.itens.first().id
            vm.editarValor(primeiro, texto)

            vm.publicar().join()

            assertEquals(
                centavosEsperados,
                rede.publicacoes.single().corpo!!["vagas"]!!.jsonArray[0].jsonObject["valor_centavos"]!!.jsonPrimitive.content,
            )
        }
        for (invalido in listOf("0", "-10")) {
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher()
            val primeiro = vm.estado.value.itens.first().id
            vm.editarValor(primeiro, invalido)

            vm.publicar().join()

            assertTrue(rede.publicacoes.isEmpty())
            assertEquals(TextosEscala.VALOR_CAMPO, vm.estado.value.errosDosItens[primeiro]!![CampoDoItem.VALOR])
        }
    }

    // ---- Quando a chave sai: primeira tentativa x reenvio de uma tentativa incerta (cartão UAYzdSdy) ----

    private class Recusa(val status: HttpStatusCode, val codigo: String, val detalhes: String? = null, val erro: ErroGlobalEscala)

    private val sessaoExpirada = Recusa(HttpStatusCode.Unauthorized, "nao_autenticado", null, ErroGlobalEscala.SESSAO_EXPIRADA)
    private val limiteExcedido = Recusa(HttpStatusCode.TooManyRequests, "limite_excedido", null, ErroGlobalEscala.LIMITE_EXCEDIDO)

    /** O servidor confere quem pode ANTES da `chave`: estas recusas não provam que a tentativa anterior não gravou. */
    private val recusasDeQuemPode = listOf(
        Recusa(HttpStatusCode.Forbidden, "sem_permissao", null, ErroGlobalEscala.SEM_PERMISSAO),
        Recusa(HttpStatusCode.Forbidden, "sem_permissao", "conta_suspensa", ErroGlobalEscala.CONTA_SUSPENSA),
        Recusa(HttpStatusCode.UnprocessableEntity, "perfil_incompativel", null, ErroGlobalEscala.PERFIL_INCOMPATIVEL),
        Recusa(HttpStatusCode.Forbidden, "conta_suspensa", null, ErroGlobalEscala.CONTA_SUSPENSA),
        Recusa(HttpStatusCode.NotFound, "nao_encontrado", null, ErroGlobalEscala.GENERICO),
    )

    /** Vêm da conferência do corpo, DEPOIS da `chave`: provam que nada foi gravado, mesmo num reenvio. */
    private val recusasDeConteudo = listOf(
        Recusa(HttpStatusCode.UnprocessableEntity, "campo_invalido", "evento.nome", ErroGlobalEscala.CONFIRA_CAMPOS),
        Recusa(HttpStatusCode.UnprocessableEntity, "campo_obrigatorio", "evento.nome", ErroGlobalEscala.CONFIRA_CAMPOS),
        Recusa(HttpStatusCode.UnprocessableEntity, "horario_invalido", "vagas[0]", ErroGlobalEscala.CONFIRA_CAMPOS),
        Recusa(HttpStatusCode.UnprocessableEntity, "selecao_sem_antecedencia", "vagas[0]", ErroGlobalEscala.CONFIRA_CAMPOS),
        Recusa(HttpStatusCode.UnprocessableEntity, "funcao_incompativel", "vagas[0]", ErroGlobalEscala.CONFIRA_CAMPOS),
    )

    /** A 1ª tentativa recebe [primeira]; a 2ª, [segunda]; da 3ª em diante o servidor publica. `null` na 1ª = sem rede (incerta). */
    private fun redeEmTres(primeira: Recusa?, segunda: Recusa?): Rede {
        var tentativa = 0
        return Rede(
            publicar = {
                val vez = ++tentativa
                val recusa = if (vez == 1) primeira else if (vez == 2) segunda else null
                when {
                    vez == 1 && primeira == null -> throw ConnectTimeoutException("sem rede")
                    recusa != null -> recusa(recusa.status, recusa.codigo, recusa.detalhes)
                    else -> respond(publicadaJson, HttpStatusCode.OK, json)
                }
            },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
    }

    private fun chaveDe(rede: Rede, indice: Int) = rede.publicacoes[indice].corpo!!["chave"]!!.jsonPrimitive.content

    @Test
    fun `401 e 429 na primeira tentativa soltam a escala, devolvem a edicao e o proximo envio leva chave nova`() = runBlocking {
        for (recusa in listOf(sessaoExpirada, limiteExcedido)) {
            chaves = 0
            val rede = redeEmTres(recusa, null)
            val vm = viewModelCom(rede)
            vm.preencher()

            vm.publicar().join()

            assertNull(vm.estado.value.pendente, recusa.codigo)
            assertTrue(vm.estado.value.podeEditar, recusa.codigo)
            assertFalse(vm.estado.value.enviando, recusa.codigo)
            assertEquals(recusa.erro, vm.estado.value.erro, recusa.codigo)

            vm.publicar().join()

            assertEquals(2, rede.publicacoes.size, recusa.codigo)
            assertEquals("chave-1", chaveDe(rede, 0), recusa.codigo)
            assertEquals("chave-2", chaveDe(rede, 1), recusa.codigo)
            assertEquals("ev1", vm.estado.value.publicada?.eventoId, recusa.codigo)
        }
    }

    @Test
    fun `401 e 429 no reenvio de uma tentativa incerta mantem a escala pendente e a mesma chave`() = runBlocking {
        for (recusa in listOf(sessaoExpirada, limiteExcedido)) {
            chaves = 0
            val rede = redeEmTres(primeira = null, segunda = recusa)
            val vm = viewModelCom(rede)
            vm.preencher()
            vm.publicar().join() // sem rede: incerta, pode ter gravado

            vm.publicar().join() // reenvio recusado antes de gravar, mas isso nada diz sobre a 1ª tentativa

            assertNotNull(vm.estado.value.pendente, recusa.codigo)
            assertFalse(vm.estado.value.podeEditar, recusa.codigo)
            assertEquals(recusa.erro, vm.estado.value.erro, recusa.codigo)

            vm.publicar().join()

            assertEquals(3, rede.publicacoes.size, recusa.codigo)
            assertEquals(List(3) { "chave-1" }, List(3) { chaveDe(rede, it) }, recusa.codigo)
            assertEquals(1, chaves, recusa.codigo)
            assertEquals("ev1", vm.estado.value.publicada?.eventoId, recusa.codigo)
        }
    }

    @Test
    fun `429 mostra a mensagem do limite, e nao a generica, na primeira tentativa e no reenvio`() = runBlocking {
        val texto = "Você fez muitas tentativas. Aguarde antes de tentar novamente."

        // Primeira tentativa: o corpo é solto, a edição volta.
        val primeira = viewModelCom(redeEmTres(limiteExcedido, null))
        primeira.preencher()
        primeira.publicar().join()
        assertEquals(ErroGlobalEscala.LIMITE_EXCEDIDO, primeira.estado.value.erro)
        assertEquals(texto, primeira.estado.value.erro?.mensagem)
        assertNull(primeira.estado.value.pendente)

        // Reenvio de uma tentativa incerta: o corpo e a chave ficam.
        val reenvio = viewModelCom(redeEmTres(primeira = null, segunda = limiteExcedido))
        reenvio.preencher()
        reenvio.publicar().join()
        reenvio.publicar().join()
        assertEquals(ErroGlobalEscala.LIMITE_EXCEDIDO, reenvio.estado.value.erro)
        assertEquals(texto, reenvio.estado.value.erro?.mensagem)
        assertNotNull(reenvio.estado.value.pendente)
    }

    @Test
    fun `a mensagem do limite e so do 429, e os outros erros nao a usam`() = runBlocking {
        for (recusa in recusasDeQuemPode + sessaoExpirada) {
            val vm = viewModelCom(redeEmTres(recusa, null))
            vm.preencher()
            vm.publicar().join()
            assertTrue(vm.estado.value.erro != ErroGlobalEscala.LIMITE_EXCEDIDO, recusa.codigo)
        }
    }

    @Test
    fun `recusa de quem pode no reenvio de uma tentativa incerta mantem a escala pendente e a mesma chave`() = runBlocking {
        for (recusa in recusasDeQuemPode) {
            chaves = 0
            val rede = redeEmTres(primeira = null, segunda = recusa)
            val vm = viewModelCom(rede)
            vm.preencher()
            vm.publicar().join()

            vm.publicar().join()

            val rotulo = "${recusa.codigo} ${recusa.detalhes}"
            assertNotNull(vm.estado.value.pendente, rotulo)
            assertFalse(vm.estado.value.podeEditar, rotulo)
            // Reenvio de tentativa incerta: a recusa não prova que a 1ª não gravou, então nunca diz "Nada foi publicado".
            assertEquals(ErroGlobalEscala.INCERTA, vm.estado.value.erro, rotulo)

            vm.publicar().join() // a conta voltou a poder: o mesmo corpo e a mesma chave devolvem a escala já gravada

            assertEquals(List(3) { "chave-1" }, List(3) { chaveDe(rede, it) }, rotulo)
            assertEquals(1, chaves, rotulo)
            assertEquals("ev1", vm.estado.value.publicada?.eventoId, rotulo)
        }
    }

    @Test
    fun `recusa de conteudo no reenvio de uma tentativa incerta solta a escala porque nada foi gravado`() = runBlocking {
        for (recusa in recusasDeConteudo) {
            chaves = 0
            val rede = redeEmTres(primeira = null, segunda = recusa)
            val vm = viewModelCom(rede)
            vm.preencher()
            vm.publicar().join()

            vm.publicar().join()

            val rotulo = "${recusa.codigo} ${recusa.detalhes}"
            assertNull(vm.estado.value.pendente, rotulo)
            assertTrue(vm.estado.value.podeEditar, rotulo)
            assertEquals(recusa.erro, vm.estado.value.erro, rotulo)
        }
    }

    @Test
    fun `recusa de quem pode na primeira tentativa solta a escala e o proximo envio leva chave nova`() = runBlocking {
        for (recusa in recusasDeQuemPode) {
            chaves = 0
            val rede = redeEmTres(primeira = recusa, segunda = null)
            val vm = viewModelCom(rede)
            vm.preencher()

            vm.publicar().join()

            val rotulo = "${recusa.codigo} ${recusa.detalhes}"
            assertNull(vm.estado.value.pendente, rotulo)
            assertTrue(vm.estado.value.podeEditar, rotulo)
            assertEquals(recusa.erro, vm.estado.value.erro, rotulo)

            vm.publicar().join()

            assertEquals("chave-2", chaveDe(rede, 1), rotulo)
        }
    }

    @Test
    fun `quem sai da tela depois da tentativa incerta e volta reenvia, entao a recusa de quem pode mantem a escala e a chave`() = runBlocking {
        val guarda = GuardaDaEscala()
        val rede = redeEmTres(primeira = null, segunda = recusasDeQuemPode.first())
        val antes = viewModelCom(rede, guarda)
        antes.preencher()
        antes.publicar().join() // sem rede: incerta; a tela some e o view model com ela

        val depois = viewModelCom(rede, guarda) // a tela volta: o estado vem da guarda, com o corpo e a chave
        assertNotNull(depois.estado.value.pendente)
        depois.publicar().join()

        assertNotNull(depois.estado.value.pendente)
        assertNotNull(guarda.obter("e1"))
        depois.publicar().join()
        assertEquals(List(3) { "chave-1" }, List(3) { chaveDe(rede, it) })
        assertEquals(1, chaves)
        assertEquals("ev1", depois.estado.value.publicada?.eventoId)
        assertNull(guarda.obter("e1"))
    }

    @Test
    fun `escala aceita dia 60 no evento e nos itens e recusa dia 61 no evento ou em qualquer item`() = runBlocking {
        // base = 2026-11-10 12:00 em Brasília -> dia 60 = 2027-01-09, dia 61 = 2027-01-10.
        val dia60 = LocalDate.of(2027, 1, 9)
        val dia61 = LocalDate.of(2027, 1, 10)

        // 1) Dia 60 no evento e nos dois itens (item 0 terminando no dia 61): aceita e publica.
        val redeOk = redeOk()
        val vmOk = viewModelCom(redeOk)
        vmOk.preencher()
        vmOk.editarData(dia60)
        val id0 = vmOk.estado.value.itens[0].id
        vmOk.editarInicio(id0, Instant.parse("2027-01-10T01:00:00Z")) // 2027-01-09 22:00 em Brasília
        vmOk.editarFim(id0, Instant.parse("2027-01-10T07:00:00Z")) // 2027-01-10 04:00 em Brasília
        vmOk.publicar().join()
        assertEquals(1, redeOk.publicacoes.size)
        assertNotNull(vmOk.estado.value.publicada)

        // 2) Data do evento no dia 61 (com itens no dia 60): recusa sem chamar o servidor.
        val redeEv = redeOk()
        val vmEv = viewModelCom(redeEv)
        vmEv.preencher()
        vmEv.editarData(dia61)
        vmEv.estado.value.itens.forEach { item ->
            vmEv.editarInicio(item.id, Instant.parse("2027-01-09T21:00:00Z")) // dia 60 18:00 em Brasília
        }
        vmEv.publicar().join()
        assertTrue(redeEv.publicacoes.isEmpty())
        assertEquals("Escolha uma data em até 60 dias.", vmEv.estado.value.errosDoEvento[CampoDoEvento.DATA])

        // 3) Evento no dia 60, segundo item com início no dia 61: recusa o segundo item sem chamar o servidor.
        val redeItem = redeOk()
        val vmItem = viewModelCom(redeItem)
        vmItem.preencher()
        vmItem.editarData(dia60)
        val id1 = vmItem.estado.value.itens[1].id
        vmItem.editarInicio(id1, Instant.parse("2027-01-10T03:00:00Z")) // dia 61 00:00 em Brasília
        vmItem.publicar().join()
        assertTrue(redeItem.publicacoes.isEmpty())
        assertNull(vmItem.estado.value.errosDoEvento[CampoDoEvento.DATA])
        assertNull(vmItem.estado.value.errosDosItens[vmItem.estado.value.itens[0].id])
        assertEquals(
            "Escolha uma data em até 60 dias.",
            vmItem.estado.value.errosDosItens[id1]?.get(CampoDoItem.INICIO),
        )
    }
}
