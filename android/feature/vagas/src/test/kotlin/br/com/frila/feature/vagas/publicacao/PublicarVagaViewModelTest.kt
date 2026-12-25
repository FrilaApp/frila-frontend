package br.com.frila.feature.vagas.publicacao

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.ServicoVagas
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PublicarVagaViewModelTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val html = headersOf(HttpHeaders.ContentType, "text/html")

    /** Quarta-feira, 12h em Brasília. Tudo o que depende do relógio parte daqui. */
    private val base: Instant = Instant.parse("2026-11-10T15:00:00Z")

    private val funcoesJson = """
        [{"id":"f1","nome":"Garçom","categoria":"Salão"},{"id":"f2","nome":"Cozinheiro","categoria":"Cozinha"}]
    """.trimIndent()
    private val publicadaJson = """{"vaga_id":"v1","posicoes":["p1","p2"]}"""

    private class Pedido(val caminho: String, val corpo: JsonObject?)

    private class Rede(
        val publicar: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        val funcoes: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { respond("[]", HttpStatusCode.OK) },
    ) {
        val pedidos = mutableListOf<Pedido>()
        val publicacoes get() = pedidos.filter { it.caminho.endsWith("/publicar_vaga") }
    }

    private var agora: Instant = base
    private var chaves = 0

    private fun viewModelCom(rede: Rede): PublicarVagaViewModel {
        val engine = MockEngine { request ->
            val corpo = (request.body as? TextContent)?.text?.let { ClienteSupabase.jsonFrila.parseToJsonElement(it).jsonObject }
            rede.pedidos += Pedido(request.url.encodedPath, corpo)
            if (request.url.encodedPath.endsWith("/funcao")) rede.funcoes(this, request) else rede.publicar(this, request)
        }
        val servico = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return PublicarVagaViewModel(
            estabelecimento = EstabelecimentoDaVaga(
                id = "e1",
                endereco = "CLS 408, Bloco B, Loja 12",
                regiaoAdministrativa = "Plano Piloto",
                ponto = CoordenadaDto(-15.7942, -47.8822),
            ),
            buscarFuncoes = servico::listarFuncoes,
            enviarVaga = servico::publicarVaga,
            relogio = { agora },
            novaChave = { "chave-${++chaves}" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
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

    /** Formulário válido: função, valor R$ 140,00, 2 posições e responsável. O início é daqui a 3 horas. */
    private fun PublicarVagaViewModel.preencher(
        valor: String = "140",
        posicoes: String = "2",
        responsavel: String = "  Lia  ",
    ) {
        runBlocking { carregarFuncoes().join() }
        escolherFuncao("f1")
        editarValor(valor)
        editarPosicoes(posicoes)
        editarResponsavel(responsavel)
    }

    @Test
    fun `publicacao valida manda POST rpc publicar_vaga com o corpo do contrato`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.editarLocal("  CLS 408, Bloco B  ")
        vm.alternarRefeicao(true)
        vm.alternarMaterialProprio(true)
        vm.editarTraje("  Preto  ")

        vm.publicar().join()

        val pedido = rede.publicacoes.single()
        assertEquals("/rest/v1/rpc/publicar_vaga", pedido.caminho)
        val corpo = pedido.corpo!!
        assertEquals(
            setOf(
                "estabelecimento_id", "funcao_id", "inicio_em", "fim_em", "local", "regiao_administrativa", "ponto",
                "valor_centavos", "posicoes", "inclui_refeicao", "inclui_transporte", "exige_material_proprio",
                "responsavel_local", "traje", "participa_rateio", "observacoes", "modo", "alerta_antecedencia_min", "chave",
            ),
            corpo.keys,
        )
        assertEquals("e1", corpo["estabelecimento_id"]!!.jsonPrimitive.content)
        assertEquals("f1", corpo["funcao_id"]!!.jsonPrimitive.content)
        assertEquals("2026-11-10T18:00:00Z", corpo["inicio_em"]!!.jsonPrimitive.content)
        assertEquals("2026-11-10T21:00:00Z", corpo["fim_em"]!!.jsonPrimitive.content)
        assertEquals("CLS 408, Bloco B", corpo["local"]!!.jsonPrimitive.content)
        assertEquals("Plano Piloto", corpo["regiao_administrativa"]!!.jsonPrimitive.content)
        assertEquals(-15.7942, corpo["ponto"]!!.jsonObject["latitude"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals("14000", corpo["valor_centavos"]!!.jsonPrimitive.content)
        assertEquals("2", corpo["posicoes"]!!.jsonPrimitive.content)
        assertEquals("true", corpo["inclui_refeicao"]!!.jsonPrimitive.content)
        assertEquals("false", corpo["inclui_transporte"]!!.jsonPrimitive.content)
        assertEquals("true", corpo["exige_material_proprio"]!!.jsonPrimitive.content)
        assertEquals("Lia", corpo["responsavel_local"]!!.jsonPrimitive.content)
        assertEquals("Preto", corpo["traje"]!!.jsonPrimitive.content)
        assertEquals("urgencia", corpo["modo"]!!.jsonPrimitive.content)
        assertEquals("180", corpo["alerta_antecedencia_min"]!!.jsonPrimitive.content)
        assertEquals("chave-1", corpo["chave"]!!.jsonPrimitive.content)
        assertEquals("v1", vm.estado.value.publicada?.vagaId)
        assertNull(vm.estado.value.pendente)
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `depois de publicada um novo toque nao cria outra vaga`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()
        vm.publicar().join()
        vm.editarValor("999")

        assertEquals(1, rede.publicacoes.size)
        assertEquals("140", vm.estado.value.valor)
    }

    @Test
    fun `formulario vazio aponta todos os campos obrigatorios e nao chama a rede`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)

        vm.publicar().join()

        assertEquals(
            setOf(CampoPublicacao.FUNCAO, CampoPublicacao.VALOR, CampoPublicacao.RESPONSAVEL),
            vm.estado.value.errosDeCampo.keys,
        )
        assertTrue(rede.publicacoes.isEmpty())
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `validacao local mostra confira os campos no rodape sem chamar a rede`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)

        vm.publicar().join()

        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, vm.estado.value.erro)
        assertTrue(rede.publicacoes.isEmpty())
    }

    @Test
    fun `o confira os campos some ao corrigir e a publicacao seguinte segue sem erro`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.publicar().join()
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, vm.estado.value.erro)

        vm.preencher()
        assertNull(vm.estado.value.erro)

        vm.publicar().join()

        assertEquals(1, rede.publicacoes.size)
        assertNull(vm.estado.value.erro)
        assertEquals("v1", vm.estado.value.publicada?.vagaId)
    }

    @Test
    fun `inicio no passado avisa na hora de escolher, sem esperar o publicar`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.preencher()

        vm.editarInicio(base.minusSeconds(60))
        assertEquals(TextosPublicarVaga.HORARIO_INICIO_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.INICIO])

        vm.editarInicio(base.plusSeconds(86_400))
        assertNull(vm.estado.value.errosDeCampo[CampoPublicacao.INICIO])
    }

    @Test
    fun `inicio no passado e fim antes do inicio sao recusados`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.editarInicio(base.minusSeconds(60))
        vm.editarFim(base.minusSeconds(3600))

        vm.publicar().join()

        assertEquals(TextosPublicarVaga.HORARIO_INICIO_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.INICIO])
        assertEquals(TextosPublicarVaga.HORARIO_FIM_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.FIM])
        assertTrue(rede.publicacoes.isEmpty())
    }

    @Test
    fun `fim igual ao inicio e recusado`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.preencher()
        vm.editarFim(vm.estado.value.inicio)

        vm.publicar().join()

        assertNotNull(vm.estado.value.errosDeCampo[CampoPublicacao.FIM])
    }

    @Test
    fun `selecao com exatas 24 horas de antecedencia e recusada e com 24 horas e um minuto passa`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.editarInicio(base.plus(Duration.ofHours(24).plusSeconds(60)))
        vm.escolherModo(ModoDaVaga.SELECAO)
        // O início encosta nas 24 horas: a seleção deixou de caber e o servidor a recusaria.
        agora = base.plusSeconds(60)

        vm.publicar().join()

        assertEquals(TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.INICIO])
        assertTrue(rede.publicacoes.isEmpty())

        agora = base
        vm.publicar().join()

        assertEquals("selecao", rede.publicacoes.single().corpo!!["modo"]!!.jsonPrimitive.content)
    }

    @Test
    fun `escolher selecao sem antecedencia e ignorado e explica o motivo`() = runBlocking {
        val vm = viewModelCom(redeOk())

        vm.escolherModo(ModoDaVaga.SELECAO)

        assertEquals(ModoDaVaga.URGENCIA, vm.estado.value.modo)
        assertEquals(TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.MODO])
    }

    @Test
    fun `mover o inicio para menos de 24 horas devolve a selecao para urgencia`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.editarInicio(base.plus(Duration.ofHours(48)))
        vm.escolherModo(ModoDaVaga.SELECAO)
        assertEquals(ModoDaVaga.SELECAO, vm.estado.value.modo)

        vm.editarInicio(base.plus(Duration.ofHours(5)))

        assertEquals(ModoDaVaga.URGENCIA, vm.estado.value.modo)
    }

    @Test
    fun `mover o inicio leva o fim junto e preserva a duracao`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.editarFim(vm.estado.value.inicio.plus(Duration.ofHours(6)))

        vm.editarInicio(base.plus(Duration.ofHours(10)))

        assertEquals(Duration.ofHours(6), vm.estado.value.duracao)
        assertEquals(base.plus(Duration.ofHours(10)), vm.estado.value.inicio)
    }

    @Test
    fun `posicoes aceitam de 1 a 200`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()

        for (invalida in listOf("0", "201", "")) {
            vm.editarPosicoes(invalida)
            vm.publicar().join()
            assertEquals(TextosPublicarVaga.POSICOES_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.POSICOES], invalida)
        }
        assertTrue(rede.publicacoes.isEmpty())

        vm.editarPosicoes("200")
        vm.publicar().join()

        assertEquals("200", rede.publicacoes.single().corpo!!["posicoes"]!!.jsonPrimitive.content)
    }

    @Test
    fun `valor zero ou ilegivel e recusado`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()

        for (invalido in listOf("0", "abc", "", "10,555")) {
            vm.editarValor(invalido)
            vm.publicar().join()
            assertEquals(TextosPublicarVaga.VALOR_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.VALOR], invalido)
        }
        assertTrue(rede.publicacoes.isEmpty())
    }

    @Test
    fun `local em branco e recusado e responsavel em branco tambem`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.preencher(responsavel = "   ")
        vm.editarLocal("   ")

        vm.publicar().join()

        assertEquals(setOf(CampoPublicacao.LOCAL, CampoPublicacao.RESPONSAVEL), vm.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `total e valor por hora vem do valor por pessoa, das posicoes e da duracao`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.editarValor("140")
        vm.editarPosicoes("3")

        val estado = vm.estado.value
        assertEquals(42_000L, estado.valorTotalCentavos)
        // 14.000 centavos em 3 horas: 4.666,67 por hora, arredondado.
        assertEquals(4_667L, estado.valorPorHoraCentavos)

        vm.editarFim(estado.inicio.plus(Duration.ofHours(1)))
        assertEquals(14_000L, vm.estado.value.valorPorHoraCentavos)
        vm.editarPosicoes("")
        assertNull(vm.estado.value.valorTotalCentavos)
    }

    @Test
    fun `mais e menos uma posicao respeitam os limites`() = runBlocking {
        val vm = viewModelCom(redeOk())

        vm.menosUmaPosicao()
        assertEquals("1", vm.estado.value.posicoes)
        vm.maisUmaPosicao()
        assertEquals("2", vm.estado.value.posicoes)
        vm.editarPosicoes("200")
        vm.maisUmaPosicao()
        assertEquals("200", vm.estado.value.posicoes)
    }

    @Test
    fun `editar um campo limpa o erro dele e o erro global`() = runBlocking {
        val vm = viewModelCom(Rede(publicar = { recusa(HttpStatusCode.UnprocessableEntity, "campo_invalido", "valor_centavos") }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
        vm.preencher()
        vm.publicar().join()
        assertEquals(setOf(CampoPublicacao.VALOR), vm.estado.value.errosDeCampo.keys)
        assertNotNull(vm.estado.value.erro)

        vm.editarValor("150")

        assertTrue(vm.estado.value.errosDeCampo.isEmpty())
        assertNull(vm.estado.value.erro)
    }

    // ---- Recusas do servidor ----

    private fun recusaDe(status: HttpStatusCode, codigo: String, detalhes: String? = null): PublicarVagaViewModel {
        val vm = viewModelCom(Rede(publicar = { recusa(status, codigo, detalhes) }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
        vm.preencher()
        runBlocking { vm.publicar().join() }
        return vm
    }

    @Test
    fun `422 campo_obrigatorio marca o campo indicado em details`() {
        val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_obrigatorio", "responsavel_local").estado.value

        assertEquals(TextosPublicarVaga.CAMPO_OBRIGATORIO, estado.errosDeCampo[CampoPublicacao.RESPONSAVEL])
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, estado.erro)
        assertNull(estado.pendente)
    }

    @Test
    fun `422 campo_invalido marca o campo e ponto vira estabelecimento`() {
        val valor = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "valor_centavos").estado.value
        val ponto = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "ponto").estado.value

        assertEquals(TextosPublicarVaga.CAMPO_INVALIDO, valor.errosDeCampo[CampoPublicacao.VALOR])
        assertEquals(TextosPublicarVaga.CAMPO_INVALIDO, ponto.errosDeCampo[CampoPublicacao.ESTABELECIMENTO])
    }

    // ---- mc9fVV5W: observações com contato (filtro da diretriz 1.2) ----

    private val textoAntiContato = "Tire telefone, e-mail, link ou Pix das observações. Combine tudo pelo Frila."

    @Test
    fun `422 campo_invalido em observacoes mostra o texto anti-contato no campo e libera a edicao`() {
        val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "observacoes").estado.value

        assertEquals(textoAntiContato, estado.errosDeCampo[CampoPublicacao.OBSERVACOES])
        assertEquals(setOf(CampoPublicacao.OBSERVACOES), estado.errosDeCampo.keys)
        assertEquals(ErroGlobalPublicacao.ANTI_CONTATO, estado.erro)
        assertEquals(textoAntiContato, estado.erro?.mensagem)
        assertNull(estado.pendente)
        assertTrue(estado.podeEditar)
    }

    @Test
    fun `422 campo_invalido em outro campo, inclusive os outros do filtro, segue com o texto generico`() {
        for (campo in listOf("local", "responsavel_local", "traje", "valor_centavos")) {
            val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", campo).estado.value

            assertEquals(TextosPublicarVaga.CAMPO_INVALIDO, estado.errosDeCampo.values.single(), campo)
            assertTrue(CampoPublicacao.OBSERVACOES !in estado.errosDeCampo, campo)
            assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, estado.erro, campo)
        }
    }

    @Test
    fun `422 campo_obrigatorio em observacoes nao vira o texto anti-contato`() {
        val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_obrigatorio", "observacoes").estado.value

        assertEquals(TextosPublicarVaga.CAMPO_OBRIGATORIO, estado.errosDeCampo[CampoPublicacao.OBSERVACOES])
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, estado.erro)
    }

    @Test
    fun `editar as observacoes depois da recusa limpa o erro do campo`() {
        val vm = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "observacoes")

        vm.editarObservacoes("Entrada pela portaria lateral")

        assertTrue(CampoPublicacao.OBSERVACOES !in vm.estado.value.errosDeCampo)
    }

    @Test
    fun `422 campo_invalido sem campo conhecido mostra so o erro global`() {
        val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "campo_novo").estado.value

        assertTrue(estado.errosDeCampo.isEmpty())
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, estado.erro)
    }

    @Test
    fun `editar o inicio depois de horario_invalido limpa o erro do inicio e o do fim`() {
        val vm = recusaDe(HttpStatusCode.UnprocessableEntity, "horario_invalido")
        assertEquals(setOf(CampoPublicacao.INICIO, CampoPublicacao.FIM), vm.estado.value.errosDeCampo.keys)

        vm.editarInicio(base.plus(Duration.ofHours(5)))

        assertEquals(emptySet<CampoPublicacao>(), vm.estado.value.errosDeCampo.keys)
        assertNull(vm.estado.value.erro)
    }

    @Test
    fun `editar o fim depois de horario_invalido limpa so o erro do fim`() {
        val vm = recusaDe(HttpStatusCode.UnprocessableEntity, "horario_invalido")

        vm.editarFim(vm.estado.value.inicio.plus(Duration.ofHours(6)))

        assertEquals(setOf(CampoPublicacao.INICIO), vm.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `editar o inicio limpa o erro do modo, e deixa o erro de outro campo`() {
        val comModo = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "modo")
        assertEquals(setOf(CampoPublicacao.MODO), comModo.estado.value.errosDeCampo.keys)
        comModo.editarInicio(base.plus(Duration.ofHours(5)))
        assertEquals(emptySet<CampoPublicacao>(), comModo.estado.value.errosDeCampo.keys)

        val comValor = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "valor_centavos")
        comValor.editarInicio(base.plus(Duration.ofHours(5)))
        assertEquals(setOf(CampoPublicacao.VALOR), comValor.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `escolher o modo depois da recusa limpa o erro do modo e o do inicio, e deixa o de outro campo`() {
        val semAntecedencia = recusaDe(HttpStatusCode.UnprocessableEntity, "selecao_sem_antecedencia")
        assertEquals(setOf(CampoPublicacao.INICIO), semAntecedencia.estado.value.errosDeCampo.keys)
        semAntecedencia.escolherModo(ModoDaVaga.URGENCIA)
        assertEquals(emptySet<CampoPublicacao>(), semAntecedencia.estado.value.errosDeCampo.keys)
        assertNull(semAntecedencia.estado.value.erro)

        val comModo = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "modo")
        comModo.escolherModo(ModoDaVaga.URGENCIA)
        assertEquals(emptySet<CampoPublicacao>(), comModo.estado.value.errosDeCampo.keys)

        val comValor = recusaDe(HttpStatusCode.UnprocessableEntity, "campo_invalido", "valor_centavos")
        comValor.escolherModo(ModoDaVaga.URGENCIA)
        assertEquals(setOf(CampoPublicacao.VALOR), comValor.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `cada details da recusa marca o campo certo, tanto em campo_obrigatorio quanto em campo_invalido`() {
        val esperado = mapOf(
            "estabelecimento_id" to CampoPublicacao.ESTABELECIMENTO,
            "regiao_administrativa" to CampoPublicacao.ESTABELECIMENTO,
            "ponto" to CampoPublicacao.ESTABELECIMENTO,
            "latitude" to CampoPublicacao.ESTABELECIMENTO,
            "longitude" to CampoPublicacao.ESTABELECIMENTO,
            "funcao_id" to CampoPublicacao.FUNCAO,
            "inicio_em" to CampoPublicacao.INICIO,
            "fim_em" to CampoPublicacao.FIM,
            "local" to CampoPublicacao.LOCAL,
            "valor_centavos" to CampoPublicacao.VALOR,
            "posicoes" to CampoPublicacao.POSICOES,
            "responsavel_local" to CampoPublicacao.RESPONSAVEL,
            "modo" to CampoPublicacao.MODO,
            "traje" to CampoPublicacao.TRAJE,
            "observacoes" to CampoPublicacao.OBSERVACOES,
        )
        for ((detalhe, campo) in esperado) {
            for (codigo in listOf("campo_obrigatorio", "campo_invalido")) {
                val estado = recusaDe(HttpStatusCode.UnprocessableEntity, codigo, detalhe).estado.value

                assertEquals(setOf(campo), estado.errosDeCampo.keys, "$codigo / $detalhe")
                val antiContato = codigo == "campo_invalido" && campo == CampoPublicacao.OBSERVACOES
                val erroGlobal = if (antiContato) ErroGlobalPublicacao.ANTI_CONTATO else ErroGlobalPublicacao.CONFIRA_CAMPOS
                assertEquals(erroGlobal, estado.erro, "$codigo / $detalhe")
            }
        }
    }

    @Test
    fun `422 selecao_sem_antecedencia aponta o inicio e libera a edicao`() {
        val vm = recusaDe(HttpStatusCode.UnprocessableEntity, "selecao_sem_antecedencia")
        val estado = vm.estado.value

        assertEquals(TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO, estado.errosDeCampo[CampoPublicacao.INICIO])
        assertEquals(ErroGlobalPublicacao.SELECAO_SEM_ANTECEDENCIA, estado.erro)
        assertTrue(estado.podeEditar)
    }

    @Test
    fun `422 horario_invalido aponta inicio e fim`() {
        val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "horario_invalido").estado.value

        assertEquals(setOf(CampoPublicacao.INICIO, CampoPublicacao.FIM), estado.errosDeCampo.keys)
    }

    @Test
    fun `422 perfil_incompativel e 403 sem_permissao tem mensagem propria`() {
        assertEquals(ErroGlobalPublicacao.PERFIL_INCOMPATIVEL, recusaDe(HttpStatusCode.UnprocessableEntity, "perfil_incompativel").estado.value.erro)
        assertEquals(ErroGlobalPublicacao.SEM_PERMISSAO, recusaDe(HttpStatusCode.Forbidden, "sem_permissao").estado.value.erro)
    }

    @Test
    fun `403 sem_permissao com details conta_suspensa vira conta suspensa`() {
        val estado = recusaDe(HttpStatusCode.Forbidden, "sem_permissao", "conta_suspensa").estado.value

        assertEquals(ErroGlobalPublicacao.CONTA_SUSPENSA, estado.erro)
        assertTrue(estado.podeEditar)
    }

    @Test
    fun `401 vira sessao expirada e mantem a publicacao pendente`() {
        val estado = recusaDe(HttpStatusCode.Unauthorized, "nao_autenticado").estado.value

        assertEquals(ErroGlobalPublicacao.SESSAO_EXPIRADA, estado.erro)
        assertNotNull(estado.pendente)
    }

    @Test
    fun `erro 500 em JSON cai no generico e mantem a publicacao pendente`() {
        val estado = recusaDe(HttpStatusCode.InternalServerError, "erro_interno").estado.value

        assertEquals(ErroGlobalPublicacao.GENERICO, estado.erro)
        assertNotNull(estado.pendente)
        assertFalse(estado.enviando)
    }

    @Test
    fun `sem rede mostra mensagem propria e mantem a publicacao pendente`() = runBlocking {
        val vm = viewModelCom(Rede(publicar = { throw ConnectTimeoutException("sem rede") }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
        vm.preencher()

        vm.publicar().join()

        assertEquals(ErroGlobalPublicacao.SEM_REDE, vm.estado.value.erro)
        assertNotNull(vm.estado.value.pendente)
        assertFalse(vm.estado.value.enviando)
    }

    // ---- Resposta que não é o JSON esperado (Yugao R1) ----

    private fun comResposta(resposta: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): PublicarVagaViewModel {
        val vm = viewModelCom(Rede(publicar = resposta, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
        vm.preencher()
        runBlocking { vm.publicar().join() }
        return vm
    }

    @Test
    fun `200 com HTML cai no catch generico e libera o botao`() {
        val estado = comResposta { respond("<html>ok</html>", HttpStatusCode.OK, html) }.estado.value

        assertEquals(ErroGlobalPublicacao.GENERICO, estado.erro)
        assertFalse(estado.enviando)
        assertNull(estado.publicada)
    }

    @Test
    fun `502 com HTML do gateway cai no catch generico e libera o botao`() {
        val estado = comResposta { respond("<html>502 Bad Gateway</html>", HttpStatusCode.BadGateway, html) }.estado.value

        assertEquals(ErroGlobalPublicacao.GENERICO, estado.erro)
        assertFalse(estado.enviando)
    }

    @Test
    fun `200 sem o campo obrigatorio vaga_id cai no catch generico e libera o botao`() {
        val estado = comResposta { respond("""{"posicoes":[]}""", HttpStatusCode.OK, json) }.estado.value

        assertEquals(ErroGlobalPublicacao.GENERICO, estado.erro)
        assertFalse(estado.enviando)
        assertNull(estado.publicada)
    }

    // ---- Idempotência pela chave ----

    @Test
    fun `reenviar depois de falha incerta manda o mesmo corpo e a mesma chave e trava a edicao`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) respond("<html>502</html>", HttpStatusCode.BadGateway, html) else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()
        vm.editarValor("999")
        agora = base.plusSeconds(30)
        vm.publicar().join()

        assertEquals(2, rede.publicacoes.size)
        assertEquals(rede.publicacoes[0].corpo, rede.publicacoes[1].corpo)
        assertEquals("chave-1", rede.publicacoes[1].corpo!!["chave"]!!.jsonPrimitive.content)
        assertEquals("14000", rede.publicacoes[1].corpo!!["valor_centavos"]!!.jsonPrimitive.content)
        assertEquals(1, chaves)
        assertEquals("v1", vm.estado.value.publicada?.vagaId)
        assertNull(vm.estado.value.pendente)
    }

    @Test
    fun `com publicacao pendente o formulario fica travado`() = runBlocking {
        val vm = viewModelCom(Rede(publicar = { throw ConnectTimeoutException("sem rede") }, funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) }))
        vm.preencher()
        vm.publicar().join()

        vm.editarValor("999")
        vm.escolherFuncao("f2")
        vm.alternarTransporte(true)
        vm.escolherModo(ModoDaVaga.SELECAO)

        val estado = vm.estado.value
        assertFalse(estado.podeEditar)
        assertEquals("140", estado.valor)
        assertEquals("f1", estado.funcaoId)
        assertFalse(estado.incluiTransporte)
    }

    @Test
    fun `recusa definitiva descarta o corpo e a proxima tentativa usa chave nova`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) recusa(HttpStatusCode.UnprocessableEntity, "campo_invalido", "valor_centavos") else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()
        assertNull(vm.estado.value.pendente)
        vm.editarValor("150")
        vm.publicar().join()

        assertEquals("chave-1", rede.publicacoes[0].corpo!!["chave"]!!.jsonPrimitive.content)
        assertEquals("chave-2", rede.publicacoes[1].corpo!!["chave"]!!.jsonPrimitive.content)
        assertEquals("15000", rede.publicacoes[1].corpo!!["valor_centavos"]!!.jsonPrimitive.content)
    }

    @Test
    fun `segundo toque durante o envio nao manda segunda publicacao`() = runBlocking {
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
        assertEquals("v1", vm.estado.value.publicada?.vagaId)
    }

    // ---- Funções ----

    @Test
    fun `carregarFuncoes preenche o catalogo e le a tabela funcao`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)

        vm.carregarFuncoes().join()

        assertEquals(listOf("Garçom", "Cozinheiro"), vm.estado.value.funcoes.map { it.nome })
        assertEquals("/rest/v1/funcao", rede.pedidos.single().caminho)
        assertFalse(vm.estado.value.carregandoFuncoes)
        assertFalse(vm.estado.value.falhaAoCarregarFuncoes)
    }

    @Test
    fun `carregarFuncoes com falha marca a falha e permite tentar de novo`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { respond(publicadaJson, HttpStatusCode.OK, json) },
            // 200 com HTML: um 502 seria repetido pelo retry de GET do cliente e a primeira chamada já teria sucesso.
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
    fun `catalogo vazio conta como falha e funcao fora do catalogo e recusada`() = runBlocking {
        val vm = viewModelCom(Rede(publicar = { respond(publicadaJson, HttpStatusCode.OK, json) }, funcoes = { respond("[]", HttpStatusCode.OK, json) }))
        vm.carregarFuncoes().join()
        assertTrue(vm.estado.value.falhaAoCarregarFuncoes)

        val outro = viewModelCom(redeOk())
        outro.preencher()
        outro.escolherFuncao("inexistente")
        outro.publicar().join()
        assertEquals(TextosPublicarVaga.FUNCAO_CAMPO, outro.estado.value.errosDeCampo[CampoPublicacao.FUNCAO])
    }

    @Test
    fun `valores positivos fora da faixa sao aceitos na publicacao e zero ou negativo seguem recusados`() = runBlocking {
        for ((texto, centavosEsperados) in listOf("0,01" to "1", "49,99" to "4999", "2000,01" to "200001", "1000000" to "100000000")) {
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher(valor = texto)

            vm.publicar().join()

            assertEquals(centavosEsperados, rede.publicacoes.single().corpo!!["valor_centavos"]!!.jsonPrimitive.content)
        }
        for (invalido in listOf("0", "-10")) {
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher(valor = invalido)

            vm.publicar().join()

            assertTrue(rede.publicacoes.isEmpty())
            assertEquals(TextosPublicarVaga.VALOR_CAMPO, vm.estado.value.errosDeCampo[CampoPublicacao.VALOR])
        }
    }

    // ---- X0YONSwz: 422 funcao_incompativel marca o campo Função ----

    @Test
    fun `422 funcao_incompativel marca so o campo Funcao, com o texto de valor invalido, e libera a edicao`() {
        for (detalhes in listOf(null, "funcao_id")) {
            val estado = recusaDe(HttpStatusCode.UnprocessableEntity, "funcao_incompativel", detalhes).estado.value

            assertEquals(mapOf(CampoPublicacao.FUNCAO to TextosPublicarVaga.CAMPO_INVALIDO), estado.errosDeCampo, "details=$detalhes")
            assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, estado.erro, "details=$detalhes")
            assertNull(estado.pendente, "details=$detalhes")
            assertTrue(estado.podeEditar, "details=$detalhes")
        }
    }

    @Test
    fun `escolher outra funcao depois do 422 funcao_incompativel limpa o erro do campo`() {
        val vm = recusaDe(HttpStatusCode.UnprocessableEntity, "funcao_incompativel", null)
        assertTrue(CampoPublicacao.FUNCAO in vm.estado.value.errosDeCampo)

        vm.escolherFuncao("f2")

        assertTrue(CampoPublicacao.FUNCAO !in vm.estado.value.errosDeCampo)
    }

    // ---- Quando avisar se a vaga seguir vazia: 2, 3 ou 6 horas (cartão 0Nm8bS1q) ----

    @Test
    fun `escolher 2, 3 ou 6 horas poe alerta_antecedencia_min de 120, 180 ou 360 no corpo`() = runBlocking {
        for ((minutos, esperado) in listOf(120 to "120", 180 to "180", 360 to "360")) {
            val rede = redeOk()
            val vm = viewModelCom(rede)
            vm.preencher()

            vm.escolherAlertaAntecedencia(minutos)
            vm.publicar().join()

            assertEquals(esperado, rede.publicacoes.single().corpo!!["alerta_antecedencia_min"]!!.jsonPrimitive.content, "$minutos")
        }
    }

    @Test
    fun `sem escolher o aviso fica em 3 horas, o padrao do contrato`() = runBlocking {
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.publicar().join()

        assertEquals(180, vm.estado.value.alertaAntecedenciaMin)
        assertEquals("180", rede.publicacoes.single().corpo!!["alerta_antecedencia_min"]!!.jsonPrimitive.content)
    }

    @Test
    fun `so 2, 3 e 6 horas valem, outro valor e ignorado`() = runBlocking {
        val vm = viewModelCom(redeOk())
        vm.escolherAlertaAntecedencia(360)

        for (invalido in listOf(0, -60, 1, 90, 121, 240, 361, 1440)) {
            vm.escolherAlertaAntecedencia(invalido)
            assertEquals(360, vm.estado.value.alertaAntecedenciaMin, "$invalido")
        }
    }

    @Test
    fun `com a publicacao pendente a escolha do aviso nao muda o que ja foi enviado`() = runBlocking {
        var tentativa = 0
        val rede = Rede(
            publicar = { if (++tentativa == 1) throw io.ktor.client.network.sockets.ConnectTimeoutException("sem rede") else respond(publicadaJson, HttpStatusCode.OK, json) },
            funcoes = { respond(funcoesJson, HttpStatusCode.OK, json) },
        )
        val vm = viewModelCom(rede)
        vm.preencher()
        vm.escolherAlertaAntecedencia(360)
        vm.publicar().join()
        assertEquals(1, rede.publicacoes.size)

        vm.escolherAlertaAntecedencia(120) // a tela trava os campos com a publicação pendente: nada muda
        vm.publicar().join()

        assertEquals(2, rede.publicacoes.size)
        assertEquals(rede.publicacoes[0].corpo, rede.publicacoes[1].corpo)
        assertEquals("360", rede.publicacoes[1].corpo!!["alerta_antecedencia_min"]!!.jsonPrimitive.content)
    }

    // ---- cHT8Zvtw (item 202): o prazo exato de escolha e a janela curta, como o iOS ----

    private val agoraDoPrazo: Instant = Instant.parse("2026-11-10T15:00:00Z")

    /** Uma vaga em seleção cujo prazo de escolha (24 h antes do início) fica a [ate] de agora. */
    private fun emSelecaoComPrazoA(ate: java.time.Duration, modo: ModoDaVaga = ModoDaVaga.SELECAO): EstadoPublicarVaga {
        val inicio = agoraDoPrazo.plus(EstadoPublicarVaga.ANTECEDENCIA_DA_SELECAO).plus(ate)
        return EstadoPublicarVaga(inicio = inicio, fim = inicio.plus(java.time.Duration.ofHours(4)), modo = modo, agora = agoraDoPrazo)
    }

    @Test
    fun `o prazo de escolha e 24 horas antes do inicio`() {
        val estado = emSelecaoComPrazoA(java.time.Duration.ofHours(30))
        assertEquals(estado.inicio.minus(java.time.Duration.ofHours(24)), estado.prazoDeEscolha)
    }

    @Test
    fun `fora do modo selecao nao ha prazo nem aviso`() {
        val estado = emSelecaoComPrazoA(java.time.Duration.ofHours(2), modo = ModoDaVaga.URGENCIA)
        assertNull(estado.prazoDeEscolha)
        assertFalse(estado.janelaDeEscolhaCurta)
    }

    @Test
    fun `12 horas exatas para escolher nao e prazo curto`() {
        assertFalse(emSelecaoComPrazoA(java.time.Duration.ofHours(12)).janelaDeEscolhaCurta)
    }

    @Test
    fun `12 horas e 1 minuto para escolher nao e prazo curto`() {
        assertFalse(emSelecaoComPrazoA(java.time.Duration.ofHours(12).plusMinutes(1)).janelaDeEscolhaCurta)
    }

    @Test
    fun `11 horas e 59 minutos para escolher e prazo curto`() {
        assertTrue(emSelecaoComPrazoA(java.time.Duration.ofHours(12).minusMinutes(1)).janelaDeEscolhaCurta)
    }

    @Test
    fun `o prazo sai no fuso de Sao Paulo`() {
        // 02:30 UTC do dia 11 é 23:30 do dia 10 em São Paulo.
        assertEquals("10/11/2026 às 23:30", formatarDataEHora(Instant.parse("2026-11-11T02:30:00Z")))
    }

    @Test
    fun `aceita publicar com inicio no dia 60 mesmo terminando no dia 61`() = runBlocking {
        // 2026-11-10 12:00 em Brasília -> dia 60 = 2027-01-09.
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        val inicioDia60Noite = Instant.parse("2027-01-10T01:00:00Z") // 2027-01-09 22:00 em Brasília
        val fimDia61Madrugada = Instant.parse("2027-01-10T07:00:00Z") // 2027-01-10 04:00 em Brasília
        vm.editarInicio(inicioDia60Noite)
        vm.editarFim(fimDia61Madrugada)
        assertNull(vm.estado.value.errosDeCampo[CampoPublicacao.INICIO])

        vm.publicar().join()

        assertEquals(1, rede.publicacoes.size)
        assertTrue(vm.estado.value.concluida)
    }

    @Test
    fun `recusa inicio no dia 61 ao editar e ao publicar sem chamar o servidor`() = runBlocking {
        // 2026-11-10 12:00 em Brasília -> dia 61 = 2027-01-10.
        val rede = redeOk()
        val vm = viewModelCom(rede)
        vm.preencher()
        val inicioDia61 = Instant.parse("2027-01-10T03:00:00Z") // 2027-01-10 00:00 em Brasília
        vm.editarInicio(inicioDia61)
        assertEquals(
            TextosPublicarVaga.HORARIO_INICIO_LIMITE_DIAS_CAMPO,
            vm.estado.value.errosDeCampo[CampoPublicacao.INICIO],
        )

        vm.publicar().join()

        assertTrue(rede.publicacoes.isEmpty())
        assertEquals(
            TextosPublicarVaga.HORARIO_INICIO_LIMITE_DIAS_CAMPO,
            vm.estado.value.errosDeCampo[CampoPublicacao.INICIO],
        )
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, vm.estado.value.erro)
    }
}
