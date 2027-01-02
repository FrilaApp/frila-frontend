package br.com.frila.feature.estabelecimento

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoMembros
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

class CadastroEstabelecimentoViewModelTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val html = headersOf(HttpHeaders.ContentType, "text/html")

    private val criadoJson = """
        {"id":"11111111-1111-1111-1111-111111111111","nome":"Bar da Lia","documento":"12345678000199",
         "tipo":"evento","endereco":"CLS 408, Bloco B, Loja 12","regiao_administrativa":"Plano Piloto",
         "ponto":{"latitude":-15.7942,"longitude":-47.8822},"papel":"administrador"}
    """.trimIndent()

    private class Pedido(val caminho: String, val corpo: JsonObject?)

    private class Rede(val resposta: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val pedidos = mutableListOf<Pedido>()
    }

    private fun buscadorLocal(resultado: suspend (Double, Double) -> MetadadosDeLocal?) = object : BuscadorDeEndereco {
        override val disponivel: Boolean = false
        override suspend fun buscar(consulta: String): List<EnderecoEncontrado> = emptyList()
        override suspend fun consultarLocal(latitude: Double, longitude: Double): MetadadosDeLocal? = resultado(latitude, longitude)
    }

    private fun viewModelCom(
        rede: Rede,
        buscador: BuscadorDeEndereco? = buscadorLocal { _, _ -> MetadadosDeLocal(area = "DF", codigoDoPais = "BR") },
    ): CadastroEstabelecimentoViewModel {
        val engine = MockEngine { request ->
            val corpo = (request.body as? TextContent)?.text?.let { ClienteSupabase.jsonFrila.parseToJsonElement(it).jsonObject }
            rede.pedidos += Pedido(request.url.encodedPath, corpo)
            rede.resposta(this, request)
        }
        val servico = ServicoMembros(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine))
        return CadastroEstabelecimentoViewModel(
            cadastrar = servico::cadastrarEstabelecimento,
            escopo = CoroutineScope(Dispatchers.Unconfined),
            buscador = buscador,
        )
    }

    private fun MockRequestHandleScope.ok() = respond(criadoJson, HttpStatusCode.OK, json)

    private fun MockRequestHandleScope.recusa(status: HttpStatusCode, codigo: String, detalhes: String? = null) =
        respond(
            content = """{"code":"$codigo","message":"x","details":${detalhes?.let { "\"$it\"" } ?: "null"}}""",
            status = status,
            headers = json,
        )

    private fun CadastroEstabelecimentoViewModel.preencher(
        nome: String = "  Bar da Lia  ",
        documento: String = "12.345.678/0001-99",
        endereco: String = " CLS 408, Bloco B, Loja 12 ",
        regiao: String = "Plano Piloto",
        latitude: String = "-15,7942",
        longitude: String = "-47.8822",
    ) {
        editarNome(nome)
        editarDocumento(documento)
        escolherTipo(TipoEstabelecimento.EVENTO)
        editarEndereco(endereco)
        escolherRegiao(regiao)
        editarLatitude(latitude)
        editarLongitude(longitude)
    }

    @Test
    fun `documento colado com o rotulo entra sem o rotulo`() {
        listOf(
            "CPF: 123.456.789-01" to "12345678901",
            "CNPJ 12.ABC.345/01DE-35" to "12ABC34501DE35",
            "  cnpj:\u00a012.345.678/0001-99" to "12345678000199",
            "\u00a0Cpf.12345678901" to "12345678901",
        ).forEach { (colado, guardado) ->
            val vm = viewModelCom(Rede { ok() })
            vm.editarDocumento(colado)
            assertEquals(guardado, vm.estado.value.documento, colado)
        }
    }

    @Test
    fun `colar por cima do que ja estava tambem tira o rotulo`() {
        val vm = viewModelCom(Rede { ok() })
        vm.editarDocumento("12345678000199")

        vm.editarDocumento("CPF 12345678901")

        assertEquals("12345678901", vm.estado.value.documento)
    }

    @Test
    fun `digitar o separador depois das letras nao apaga o que ja foi digitado`() {
        listOf(" ", ":", ".", "\u00a0").forEach { separador ->
            val vm = viewModelCom(Rede { ok() })
            listOf("c", "Cp", "CPf", "CPF$separador").forEach(vm::editarDocumento)

            assertEquals("CPF", vm.estado.value.documento, "separador '$separador'")
        }
    }

    @Test
    fun `sem separador as letras ficam, coladas ou digitadas`() {
        listOf("CPF12" to "CPF12", "cnpjab" to "CNPJAB").forEach { (colado, guardado) ->
            val vm = viewModelCom(Rede { ok() })
            vm.editarDocumento(colado)
            assertEquals(guardado, vm.estado.value.documento, colado)
        }
    }

    @Test
    fun `cadastro valido manda POST rpc cadastrar_estabelecimento com o corpo do contrato`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.preencher()

        vm.cadastrar().join()

        val pedido = rede.pedidos.single()
        assertEquals("/rest/v1/rpc/cadastrar_estabelecimento", pedido.caminho)
        val corpo = pedido.corpo!!
        assertEquals(setOf("nome", "documento", "tipo", "endereco", "regiao_administrativa", "ponto"), corpo.keys)
        assertEquals("Bar da Lia", corpo["nome"]!!.jsonPrimitive.content)
        assertEquals("12345678000199", corpo["documento"]!!.jsonPrimitive.content)
        assertEquals("evento", corpo["tipo"]!!.jsonPrimitive.content)
        assertEquals("CLS 408, Bloco B, Loja 12", corpo["endereco"]!!.jsonPrimitive.content)
        assertEquals("Plano Piloto", corpo["regiao_administrativa"]!!.jsonPrimitive.content)
        assertEquals(-15.7942, corpo["ponto"]!!.jsonObject["latitude"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(-47.8822, corpo["ponto"]!!.jsonObject["longitude"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals("administrador", vm.estado.value.estabelecimentoCriado?.papel)
        assertFalse(vm.estado.value.enviando)
        assertNull(vm.estado.value.erro)
    }

    @Test
    fun `formulario vazio mostra todos os campos obrigatorios de uma vez e nao chama a rede`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)

        vm.cadastrar().join()

        assertTrue(rede.pedidos.isEmpty())
        assertEquals(CampoCadastro.entries.toSet(), vm.estado.value.errosDeCampo.keys)
        assertEquals(TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO, vm.estado.value.errosDeCampo[CampoCadastro.NOME])
        assertEquals(TextosCadastroEstabelecimento.DOCUMENTO_INVALIDO, vm.estado.value.errosDeCampo[CampoCadastro.DOCUMENTO])
    }

    @Test
    fun `nome so com espacos nao vale`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.preencher(nome = "    ")

        vm.cadastrar().join()

        assertTrue(rede.pedidos.isEmpty())
        assertEquals(setOf(CampoCadastro.NOME), vm.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `documento aceita 11 ou 14 digitos e recusa os outros tamanhos`() = runBlocking {
        val invalidos = listOf("1234567890", "123456789012", "1234567890123")
        invalidos.forEach { documento ->
            val rede = Rede { ok() }
            val vm = viewModelCom(rede)
            vm.preencher(documento = documento)
            vm.cadastrar().join()
            assertTrue(rede.pedidos.isEmpty(), documento)
            assertEquals(setOf(CampoCadastro.DOCUMENTO), vm.estado.value.errosDeCampo.keys, documento)
        }
        listOf("12345678901", "12345678000199").forEach { documento ->
            val rede = Rede { ok() }
            val vm = viewModelCom(rede)
            vm.preencher(documento = documento)
            vm.cadastrar().join()
            assertEquals(1, rede.pedidos.size, documento)
        }
    }

    @Test
    fun `CNPJ com letras entra em maiusculas, sem pontuacao, e e enviado`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)

        vm.preencher(documento = "12.abc.345/01de-35")
        assertEquals("12ABC34501DE35", vm.estado.value.documento)
        vm.cadastrar().join()

        assertEquals("12ABC34501DE35", rede.pedidos.single().corpo!!["documento"]!!.jsonPrimitive.content)
    }

    @Test
    fun `letra so vale nas 12 primeiras posicoes, e com letra o documento tem 14`() = runBlocking {
        val vm = viewModelCom(Rede { ok() })
        vm.editarDocumento("12ABC34501DEXY35")
        assertEquals("12ABC34501DE35", vm.estado.value.documento)

        listOf("12ABC34501D", "12ABC34501DE").forEach { documento ->
            val rede = Rede { ok() }
            val outro = viewModelCom(rede)
            outro.preencher(documento = documento)
            outro.cadastrar().join()

            assertEquals(documento, outro.estado.value.documento)
            assertTrue(rede.pedidos.isEmpty(), documento)
            assertEquals(
                "Informe um CNPJ (14 caracteres) ou CPF (11 números).",
                outro.estado.value.errosDeCampo[CampoCadastro.DOCUMENTO],
                documento,
            )
        }
    }

    @Test
    fun `a ajuda do documento diz que o CNPJ pode ter letras, como na web`() {
        assertEquals("CNPJ ou CPF", TextosCadastroEstabelecimento.DOCUMENTO)
        assertEquals("Do jeito que está no documento. O CNPJ pode ter letras.", TextosCadastroEstabelecimento.DOCUMENTO_AJUDA)
    }

    @Test
    fun `editarDocumento tira a pontuacao e para em 14`() {
        val vm = viewModelCom(Rede { ok() })

        vm.editarDocumento("12.345.678/0001-99 e mais 55")

        assertEquals("12345678000199", vm.estado.value.documento)
    }

    @Test
    fun `regiao precisa ser uma das 35 do DF`() = runBlocking {
        assertEquals(35, REGIOES_ADMINISTRATIVAS_DF.size)
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.preencher(regiao = "Goiânia")

        vm.cadastrar().join()

        assertTrue(rede.pedidos.isEmpty())
        assertEquals(TextosCadastroEstabelecimento.REGIAO_INVALIDA, vm.estado.value.errosDeCampo[CampoCadastro.REGIAO_ADMINISTRATIVA])
    }

    @Test
    fun `coordenadas fora da faixa, nao numericas ou nao finitas sao recusadas, virgula e ponto valem`() = runBlocking {
        val casos = listOf(
            Triple("91", "-47", CampoCadastro.LATITUDE),
            Triple("-90,5", "-47", CampoCadastro.LATITUDE),
            Triple("-15", "181", CampoCadastro.LONGITUDE),
            Triple("-15", "abc", CampoCadastro.LONGITUDE),
            Triple("NaN", "-47", CampoCadastro.LATITUDE),
            Triple("Infinity", "-47", CampoCadastro.LATITUDE),
        )
        casos.forEach { (lat, lon, campo) ->
            val rede = Rede { ok() }
            val vm = viewModelCom(rede)
            vm.preencher(latitude = lat, longitude = lon)
            vm.cadastrar().join()
            assertTrue(rede.pedidos.isEmpty(), "$lat/$lon")
            assertEquals(setOf(campo), vm.estado.value.errosDeCampo.keys, "$lat/$lon")
        }
        // Limites válidos de faixa (-90, 180) não acusam erro de campo, mas fora do DF o cadastro é bloqueado.
        val redeFora = Rede { ok() }
        val vmFora = viewModelCom(redeFora)
        vmFora.preencher(latitude = "-90", longitude = "180")
        vmFora.cadastrar().join()
        assertTrue(redeFora.pedidos.isEmpty())
        assertTrue(vmFora.estado.value.errosDeCampo.isEmpty())
        assertEquals(ErroGlobalCadastro.FORA_DO_DF, vmFora.estado.value.erro)

        // Dentro do DF, vírgula e ponto nas coordenadas concluem normalmente.
        val redeDf = Rede { ok() }
        val vmDf = viewModelCom(redeDf)
        vmDf.preencher(latitude = "-15,7942", longitude = "-47.8822")
        vmDf.cadastrar().join()
        assertEquals(1, redeDf.pedidos.size)
    }

    @Test
    fun `editar um campo limpa o proprio erro e o erro global, sem tocar nos outros`() = runBlocking {
        val vm = viewModelCom(Rede { ok() })
        vm.cadastrar().join()
        assertTrue(CampoCadastro.NOME in vm.estado.value.errosDeCampo)

        vm.editarNome("Bar")

        assertFalse(CampoCadastro.NOME in vm.estado.value.errosDeCampo)
        assertTrue(CampoCadastro.DOCUMENTO in vm.estado.value.errosDeCampo)
    }

    @Test
    fun `segundo toque durante o envio e depois de concluido nao cria outro estabelecimento`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        var chamadas = 0
        val vm = CadastroEstabelecimentoViewModel(
            cadastrar = { chamadas++; liberar.await(); br.com.frila.core.rede.EstabelecimentoDto("e1", "Bar", "12345678901", "outro", "Rua", "Gama", br.com.frila.core.rede.CoordenadaDto(-16.0, -48.0), "administrador") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            buscador = buscadorLocal { _, _ -> MetadadosDeLocal(area = "DF", codigoDoPais = "BR") },
        )
        vm.preencher()

        val primeiro = vm.cadastrar()
        assertTrue(vm.estado.value.enviando)
        vm.editarNome("outro nome")
        val segundo = vm.cadastrar()
        liberar.complete(Unit)
        withTimeout(5_000) { primeiro.join(); segundo.join() }
        vm.cadastrar().join()
        vm.editarNome("depois de concluido")

        assertEquals(1, chamadas)
        assertEquals("  Bar da Lia  ", vm.estado.value.nome)
        assertTrue(vm.estado.value.concluido)
    }

    private data class Recusa(val status: HttpStatusCode, val codigo: String, val detalhes: String?, val esperado: ErroGlobalCadastro)

    @Test
    fun `cada recusa do contrato vira o erro certo e o botao e liberado`() = runBlocking {
        val casos = listOf(
            Recusa(HttpStatusCode.Conflict, "documento_ja_cadastrado", null, ErroGlobalCadastro.DOCUMENTO_DUPLICADO),
            Recusa(HttpStatusCode.UnprocessableEntity, "perfil_incompativel", null, ErroGlobalCadastro.PERFIL_INCOMPATIVEL),
            Recusa(HttpStatusCode.Forbidden, "sem_permissao", null, ErroGlobalCadastro.SEM_PERMISSAO),
            Recusa(HttpStatusCode.Forbidden, "sem_permissao", "conta_suspensa", ErroGlobalCadastro.CONTA_SUSPENSA),
            Recusa(HttpStatusCode.Forbidden, "conta_suspensa", null, ErroGlobalCadastro.CONTA_SUSPENSA),
            Recusa(HttpStatusCode.Unauthorized, "nao_autenticado", null, ErroGlobalCadastro.SESSAO_EXPIRADA),
            Recusa(HttpStatusCode.InternalServerError, "erro_interno", null, ErroGlobalCadastro.GENERICO),
            Recusa(HttpStatusCode.UnprocessableEntity, "campo_invalido", "desconhecido", ErroGlobalCadastro.CONFIRA_CAMPOS),
        )
        casos.forEach { caso ->
            val vm = viewModelCom(Rede { recusa(caso.status, caso.codigo, caso.detalhes) })
            vm.preencher()

            vm.cadastrar().join()

            assertEquals(caso.esperado, vm.estado.value.erro, "${caso.codigo} ${caso.detalhes}")
            assertFalse(vm.estado.value.enviando)
            assertNull(vm.estado.value.estabelecimentoCriado)
            assertTrue(vm.estado.value.podeEditar)
        }
    }

    @Test
    fun `documento repetido marca o campo do documento`() = runBlocking {
        val vm = viewModelCom(Rede { recusa(HttpStatusCode.Conflict, "documento_ja_cadastrado") })
        vm.preencher()

        vm.cadastrar().join()

        assertEquals(setOf(CampoCadastro.DOCUMENTO), vm.estado.value.errosDeCampo.keys)
        assertEquals(TextosCadastroEstabelecimento.ERRO_DOCUMENTO_DUPLICADO, vm.estado.value.errosDeCampo[CampoCadastro.DOCUMENTO])
    }

    @Test
    fun `campo_obrigatorio e campo_invalido do servidor marcam o campo indicado em details`() = runBlocking {
        val casos = listOf(
            Triple("campo_obrigatorio", "nome", setOf(CampoCadastro.NOME)),
            Triple("campo_invalido", "documento", setOf(CampoCadastro.DOCUMENTO)),
            Triple("campo_invalido", "endereco", setOf(CampoCadastro.ENDERECO)),
            Triple("campo_invalido", "regiao_administrativa", setOf(CampoCadastro.REGIAO_ADMINISTRATIVA)),
            Triple("campo_invalido", "ponto", setOf(CampoCadastro.LATITUDE, CampoCadastro.LONGITUDE)),
        )
        casos.forEach { (codigo, detalhe, campos) ->
            val vm = viewModelCom(Rede { recusa(HttpStatusCode.UnprocessableEntity, codigo, detalhe) })
            vm.preencher()

            vm.cadastrar().join()

            assertEquals(campos, vm.estado.value.errosDeCampo.keys, "$codigo $detalhe")
            assertEquals(ErroGlobalCadastro.CONFIRA_CAMPOS, vm.estado.value.erro)
        }
    }

    @Test
    fun `sem rede mostra a mensagem de conexao e permite tentar de novo com sucesso`() = runBlocking {
        var offline = true
        val vm = viewModelCom(Rede { if (offline) throw ConnectTimeoutException("sem rota", null) else ok() })
        vm.preencher()

        vm.cadastrar().join()
        assertEquals(ErroGlobalCadastro.SEM_REDE, vm.estado.value.erro)
        assertFalse(vm.estado.value.enviando)

        offline = false
        vm.cadastrar().join()
        assertNotNull(vm.estado.value.estabelecimentoCriado)
        assertNull(vm.estado.value.erro)
    }

    @Test
    fun `resposta nao JSON cai no catch generico, libera o botao e deixa tentar de novo (R1)`() = runBlocking {
        var gateway = true
        val vm = viewModelCom(Rede { if (gateway) respond("<html>502 Bad Gateway</html>", HttpStatusCode.OK, html) else ok() })
        vm.preencher()

        vm.cadastrar().join()

        assertEquals(ErroGlobalCadastro.GENERICO, vm.estado.value.erro)
        assertFalse(vm.estado.value.enviando)
        assertNull(vm.estado.value.estabelecimentoCriado)

        gateway = false
        vm.cadastrar().join()
        assertNotNull(vm.estado.value.estabelecimentoCriado)
    }

    @Test
    fun `erro 502 em HTML tambem cai no catch generico`() = runBlocking {
        val vm = viewModelCom(Rede { respond("<html>502</html>", HttpStatusCode.BadGateway, html) })
        vm.preencher()

        vm.cadastrar().join()

        assertEquals(ErroGlobalCadastro.GENERICO, vm.estado.value.erro)
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `corpo de sucesso sem campo obrigatorio tambem cai no catch generico`() = runBlocking {
        val vm = viewModelCom(Rede { respond("""{"id":"e1"}""", HttpStatusCode.OK, json) })
        vm.preencher()

        vm.cadastrar().join()

        assertEquals(ErroGlobalCadastro.GENERICO, vm.estado.value.erro)
        assertFalse(vm.estado.value.enviando)
    }

    @Test
    fun `tipos mandam a chave de fio do contrato`() {
        assertEquals(
            listOf("food_service", "evento", "varejo", "logistica", "servico_domestico", "outro"),
            TipoEstabelecimento.entries.map { it.chave },
        )
    }

    @Test
    fun `QFQf3KB9 - endereco fora do DF pela busca ativa aviso e bloqueia conclusao do cadastro`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.editarNome("Restaurante Goiânia")
        vm.editarDocumento("11222333000181")
        vm.escolherEndereco(
            EnderecoEncontrado(
                texto = "Av. Goiás, 100, Goiânia - GO",
                latitude = -16.6869,
                longitude = -49.2648,
                regiaoAdministrativa = null,
                cidade = "Goiânia",
                area = "GO",
                codigoDoPais = "BR",
            ),
        )

        assertTrue(vm.estado.value.foraDoDF)
        assertFalse(vm.estado.value.podeCadastrar)

        vm.cadastrar().join()

        assertEquals(0, rede.pedidos.size)
        assertNull(vm.estado.value.estabelecimentoCriado)
        assertEquals(ErroGlobalCadastro.FORA_DO_DF, vm.estado.value.erro)
    }

    @Test
    fun `QFQf3KB9 - coordenada fora do DF a mao bloqueia conclusao do cadastro`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.editarNome("Bar São Paulo")
        vm.editarDocumento("11222333000181")
        vm.editarEndereco("Av. Paulista, 1000")
        vm.editarLatitude("-23.5614")
        vm.editarLongitude("-46.6559")

        assertTrue(vm.estado.value.foraDoDF)
        assertFalse(vm.estado.value.podeCadastrar)

        vm.cadastrar().join()

        assertEquals(0, rede.pedidos.size)
        assertNull(vm.estado.value.estabelecimentoCriado)
        assertEquals(ErroGlobalCadastro.FORA_DO_DF, vm.estado.value.erro)
    }

    @Test
    fun `QFQf3KB9 - voltar de fora do DF para endereco no DF desbloqueia e conclui cadastro`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.editarNome("Restaurante Brasília")
        vm.editarDocumento("11222333000181")
        vm.escolherEndereco(
            EnderecoEncontrado(
                texto = "Av. Goiás, 100, Goiânia - GO",
                latitude = -16.6869,
                longitude = -49.2648,
                regiaoAdministrativa = null,
                cidade = "Goiânia",
                area = "GO",
                codigoDoPais = "BR",
            ),
        )
        assertTrue(vm.estado.value.foraDoDF)

        vm.escolherEndereco(
            EnderecoEncontrado(
                texto = "CLS 405, Asa Sul, Brasília - DF",
                latitude = -15.8150,
                longitude = -47.9050,
                regiaoAdministrativa = "Plano Piloto",
                cidade = "Brasília",
                area = "DF",
                codigoDoPais = "BR",
            ),
        )

        assertFalse(vm.estado.value.foraDoDF)
        assertTrue(vm.estado.value.podeCadastrar)

        vm.cadastrar().join()

        assertEquals(1, rede.pedidos.size)
        assertNotNull(vm.estado.value.estabelecimentoCriado)
        assertEquals("Plano Piloto", rede.pedidos.single().corpo!!["regiao_administrativa"]!!.jsonPrimitive.content)
    }

    @Test
    fun `QFQf3KB9 - busca no Entorno em Goias dentro do retangulo bloqueia imediatamente`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede)
        vm.editarNome("Restaurante Águas Lindas")
        vm.editarDocumento("11222333000181")
        vm.escolherEndereco(
            EnderecoEncontrado(
                texto = "Av. JK, Águas Lindas de Goiás - GO",
                latitude = -15.9000,
                longitude = -48.2800,
                regiaoAdministrativa = null,
                cidade = "Águas Lindas de Goiás",
                area = "GO",
                codigoDoPais = "BR",
            ),
        )

        assertTrue(vm.estado.value.foraDoDF)
        assertFalse(vm.estado.value.podeCadastrar)

        vm.cadastrar().join()

        assertEquals(0, rede.pedidos.size)
        assertEquals(ErroGlobalCadastro.FORA_DO_DF, vm.estado.value.erro)
    }

    @Test
    fun `QFQf3KB9 - coordenada manual no Entorno classificada como GO via reverse geocode bloqueia sem enviar`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(
            rede = rede,
            buscador = buscadorLocal { _, _ -> MetadadosDeLocal(area = "GO", codigoDoPais = "BR") },
        )
        vm.editarNome("Bar Entorno")
        vm.editarDocumento("11222333000181")
        vm.editarEndereco("Av. JK, Águas Lindas")
        vm.escolherRegiao("Ceilândia")
        vm.editarLatitude("-15.9000")
        vm.editarLongitude("-48.2800")

        vm.cadastrar().join()

        assertEquals(0, rede.pedidos.size)
        assertNull(vm.estado.value.estabelecimentoCriado)
        assertTrue(vm.estado.value.foraDoDF)
        assertEquals(ErroGlobalCadastro.FORA_DO_DF, vm.estado.value.erro)
    }

    @Test
    fun `QFQf3KB9 - coordenada manual no Entorno sem reverse geocode falha fechado e nao envia`() = runBlocking {
        val rede = Rede { ok() }
        val vm = viewModelCom(rede = rede, buscador = null)
        vm.editarNome("Bar Entorno")
        vm.editarDocumento("11222333000181")
        vm.editarEndereco("Av. JK, Águas Lindas")
        vm.escolherRegiao("Ceilândia")
        vm.editarLatitude("-15.9000")
        vm.editarLongitude("-48.2800")

        vm.cadastrar().join()

        assertEquals(0, rede.pedidos.size)
        assertNull(vm.estado.value.estabelecimentoCriado)
        assertEquals(ErroGlobalCadastro.COBERTURA_NAO_CONFIRMADA, vm.estado.value.erro)
    }
}
