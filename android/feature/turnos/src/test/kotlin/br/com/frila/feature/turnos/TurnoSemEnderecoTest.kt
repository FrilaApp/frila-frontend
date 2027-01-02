package br.com.frila.feature.turnos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.regra.enderecoNaTela
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Chegada, saída e código no turno sem endereço. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TurnoSemEnderecoTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val pasta = TemporaryFolder()

    private val semEndereco = "[removido por exclusão de conta]"
    private val comEndereco = "CLS 405 Bloco C"
    private val vaga = Coordenada(latitude = -15.7942, longitude = -47.8822)
    private val outroPonto = Coordenada(latitude = -15.7492, longitude = -47.8822)
    private val noMeioDoTurno = Instant.parse("2026-11-01T23:00:00Z")
    private val semNoCartao = LocalDoTurno(semEndereco, vaga)

    /** Os pedidos ao servidor, na ordem: a rota e o corpo. */
    private val pedidos = CopyOnWriteArrayList<Pair<String, String>>()

    @Volatile private var semRede = false

    private class Aparelho(private val ponto: Coordenada) : ProvedorDeLocalizacao {
        @Volatile var leituras = 0
        @Volatile var permitido = true
        /** Quando não nula, a leitura só volta depois de liberada. */
        @Volatile var espera: CompletableDeferred<Unit>? = null
        val lendo = CompletableDeferred<Unit>()
        override suspend fun obterCoordenadaAtual(): Coordenada = ponto
        override suspend fun lerParaCheckin(): LeituraDeLocalizacao {
            leituras++
            lendo.complete(Unit)
            espera?.await()
            return LeituraDeLocalizacao(ponto, precisaoMetros = 10f, simulada = false)
        }
        override fun temPermissaoDeLocalizacao(): Boolean = permitido
        override fun isGpsAtivado(): Boolean = true
    }

    private val aparelho = Aparelho(outroPonto)

    private fun resposta(verificacao: String) =
        """{"turno_id":"t1","tipo":"manual","verificacao":"$verificacao","registrado_em":"2026-11-01T23:00:00Z","distancia_m":null}"""

    private fun servico() = ServicoTurnos(
        ClienteSupabase(
            "https://frila.supabase.co", "chave-teste",
            engine = MockEngine { pedido ->
                if (semRede) throw IOException("sem rede sintética")
                val rota = pedido.url.encodedPath.substringAfterLast('/')
                pedidos += rota to (pedido.body as TextContent).text
                val conteudo = resposta(if (rota == "validar_codigo_checkin") "verificado" else "pendente")
                respond(conteudo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ),
    )

    private fun cartao(
        registros: RegistrosEmAndamento? = null,
        fila: FilaDeAcoes? = null,
        sessao: (() -> SessaoDaAcao?)? = null,
        escopo: CoroutineScope = CoroutineScope(Dispatchers.Default),
    ) = CheckinViewModel(
        turnoId = "t1",
        coordenadaDaVaga = vaga,
        servicoTurnos = servico(),
        provedorDeLocalizacao = aparelho,
        instanteAtual = { noMeioDoTurno },
        escopo = escopo,
        filaDeAcoes = fila,
        contaAtual = { "conta-sintetica" },
        registros = registros,
        sessaoDaAcao = sessao,
    )

    private fun codigoDaCasa(registros: RegistrosEmAndamento? = null): ValidacaoDoCodigoViewModel {
        val servico = servico()
        return ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = servico::validarCodigoCheckin,
            medirDistancia = { lugar -> MedidorDeDistancia(aparelho, if (lugar == null) vaga else lugar.ponto).medir() },
            escopo = CoroutineScope(Dispatchers.Default),
            registros = registros,
        )
    }

    /** Uma leitura do servidor traz o mesmo turno; sem dizer mais nada, sem endereço. */
    private fun releitura(registros: RegistrosEmAndamento, local: String = semEndereco, ponto: Coordenada? = vaga) {
        val turno = ClienteSupabase.jsonFrila.decodeFromString(TurnoDto.serializer(), turnoJson(local, ponto = ponto))
        registros.leitura()(listOf(turno))
    }

    private fun campoNulo(corpo: String) {
        val campos = Json.parseToJsonElement(corpo).jsonObject
        assertTrue(corpo, campos.containsKey("distancia_m"))
        assertEquals(corpo, JsonNull, campos["distancia_m"])
    }

    private fun conferirOEnvio(rota: String) {
        assertEquals(1, pedidos.size)
        assertEquals(rota, pedidos.single().first)
        campoNulo(pedidos.single().second)
        assertEquals(0, aparelho.leituras)
    }

    @Test
    fun `turno sem endereco, chegada`() = runBlocking {
        val cartao = cartao()

        cartao.fazerCheckin(semNoCartao).join()

        conferirOEnvio("fazer_checkin")
        assertEquals(StatusCheckin.MANUAL_PENDENTE, cartao.estado.value.status)
        assertNull(cartao.estado.value.dialogoDefensivo)
    }

    @Test
    fun `turno sem endereco, saida`() = runBlocking {
        val cartao = cartao()

        cartao.fazerCheckout(semNoCartao).join()

        conferirOEnvio("fazer_checkout")
        assertEquals(StatusCheckout.FEITO, cartao.estado.value.checkout)
        assertNull(cartao.estado.value.dialogoDefensivoCheckout)
    }

    @Test
    fun `turno sem endereco, nova chegada`() = runBlocking {
        val cartao = cartao()

        cartao.registrarChegadaDeNovo(semNoCartao).join()

        conferirOEnvio("fazer_checkin")
        assertEquals(false, cartao.estado.value.registrandoDeNovo)
        assertEquals(false, cartao.estado.value.avisoDaNovaChegada?.ehErro)
    }

    @Test
    fun `turno sem endereco, codigo`() = runBlocking {
        val codigo = codigoDaCasa()

        codigo.validar("123456", semNoCartao).join()

        conferirOEnvio("validar_codigo_checkin")
        assertTrue(codigo.estado.value is ResultadoDaValidacao.Verificado)
    }

    @Test
    fun `turno sem endereco, fila`() = runBlocking {
        val fila = FilaDeAcoes(File(pasta.root, "fila.json"))
        val cartao = cartao(fila = fila)
        semRede = true

        cartao.fazerCheckin(semNoCartao).join()

        val guardada = fila.pendentes().single()
        assertEquals(TipoAcaoPendente.CHECKIN, guardada.tipo)
        assertNull(guardada.distanciaMetros)
        assertEquals(StatusCheckin.NA_FILA, cartao.estado.value.status)
    }

    @Test
    fun `turno sem endereco, sessao`() = runBlocking {
        val cartao = cartao(sessao = { null })

        cartao.fazerCheckin(semNoCartao).join()

        assertTrue(pedidos.isEmpty())
        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.mensagemErro)
    }

    // ---- A releitura chega com algo em curso ou na tela: nada é registrado sozinho ----

    @Test
    fun `turno sem endereco, pedido de permissao na chegada`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)
        aparelho.permitido = false
        cartao.fazerCheckin().join()
        cartao.confirmarExplicacaoDeLocalizacao()

        releitura(registros)
        aparelho.permitido = true
        cartao.respostaDaPermissao(concedida = true).join()

        assertTrue(pedidos.isEmpty())
        assertEquals(0, aparelho.leituras)
        assertEquals(StatusCheckin.OCIOSO, cartao.estado.value.status)
        assertNull(cartao.estado.value.dialogoDefensivo)
    }

    @Test
    fun `turno sem endereco, pedido de permissao na nova chegada`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)
        aparelho.permitido = false
        cartao.registrarChegadaDeNovo().join()
        cartao.confirmarExplicacaoDeLocalizacao()

        releitura(registros)
        aparelho.permitido = true
        cartao.respostaDaPermissao(concedida = true).join()

        assertTrue(pedidos.isEmpty())
        assertEquals(0, aparelho.leituras)
        assertNull(cartao.estado.value.avisoDaNovaChegada)
    }

    /** Começa a [acao], traz a releitura antes de o provedor responder e só então o libera. */
    private suspend fun comAReleituraNoMeio(registros: RegistrosEmAndamento, acao: () -> Job) {
        val espera = CompletableDeferred<Unit>()
        aparelho.espera = espera
        withTimeout(20_000) {
            try {
                val trabalho = acao()
                aparelho.lendo.await()
                releitura(registros)
                espera.complete(Unit)
                trabalho.join()
            } finally {
                espera.complete(Unit)
            }
        }
    }

    @Test
    fun `turno sem endereco, chegada em curso`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)

        comAReleituraNoMeio(registros) { cartao.fazerCheckin() }

        assertTrue(pedidos.isEmpty())
        assertEquals(StatusCheckin.OCIOSO, cartao.estado.value.status)
        assertNull(cartao.estado.value.dialogoDefensivo)
    }

    @Test
    fun `turno sem endereco, saida em curso`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)

        comAReleituraNoMeio(registros) { cartao.fazerCheckout() }

        assertTrue(pedidos.isEmpty())
        assertEquals(StatusCheckout.OCIOSO, cartao.estado.value.checkout)
        assertNull(cartao.estado.value.dialogoDefensivoCheckout)
    }

    @Test
    fun `turno sem endereco, nova chegada em curso`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)

        comAReleituraNoMeio(registros) { cartao.registrarChegadaDeNovo() }

        assertTrue(pedidos.isEmpty())
        assertEquals(false, cartao.estado.value.registrandoDeNovo)
        assertNull(cartao.estado.value.avisoDaNovaChegada)
    }

    @Test
    fun `turno sem endereco, codigo em curso`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val codigo = codigoDaCasa(registros)

        comAReleituraNoMeio(registros) { codigo.validar("123456") }

        assertTrue(pedidos.isEmpty())
        assertEquals(ResultadoDaValidacao.Aguardando, codigo.estado.value)
    }

    @Test
    fun `turno sem endereco, avisos na tela`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)
        val codigo = codigoDaCasa(registros)
        cartao.fazerCheckin().join()
        codigo.validar("123456").join()
        assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, cartao.estado.value.dialogoDefensivo)

        releitura(registros)

        withTimeout(5_000) {
            cartao.estado.first { it.dialogoDefensivo == null }
            codigo.estado.first { it == ResultadoDaValidacao.Aguardando }
        }
        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `turno sem endereco, aviso da nova chegada na tela`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros)
        cartao.registrarChegadaDeNovo().join()
        assertEquals(true, cartao.estado.value.avisoDaNovaChegada?.ehErro)

        releitura(registros)

        withTimeout(5_000) { cartao.estado.first { it.avisoDaNovaChegada == null } }
        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `turno com endereco, chegada e codigo`() = runBlocking {
        val cartao = cartao()
        val codigo = codigoDaCasa()

        cartao.fazerCheckin().join()
        codigo.validar("123456").join()

        assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, cartao.estado.value.dialogoDefensivo)
        assertTrue(codigo.estado.value is ResultadoDaValidacao.ChegueMaisPerto)
        assertTrue(pedidos.isEmpty())
    }

    // ---- Vale a leitura cujo pedido saiu por último ----

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** O serviço de turnos ligado ao registro como o app o liga. */
    private fun servicoQueAnota(registros: RegistrosEmAndamento, cliente: ClienteSupabase) =
        ServicoTurnos({ registros.leitura() }) { cliente }

    /** Dois pedidos de leitura no ar ao mesmo tempo, respondidos na ordem pedida. */
    private suspend fun duasLeiturasNoAr(registros: RegistrosEmAndamento, antiga: String, nova: String, antigaPorUltimo: Boolean) {
        val soltar = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val sairam = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val chegadas = AtomicInteger()
        val servico = servicoQueAnota(
            registros,
            ClienteSupabase(
                "https://frila.supabase.co", "chave-teste",
                engine = MockEngine {
                    val qual = chegadas.getAndIncrement()
                    sairam[qual].complete(Unit)
                    soltar[qual].await()
                    respond("[${turnoJson(if (qual == 0) antiga else nova)}]", HttpStatusCode.OK, json)
                },
            ),
        )
        withTimeout(20_000) {
            kotlinx.coroutines.coroutineScope {
                try {
                    val leituras = sairam.map { saiu ->
                        launch(Dispatchers.Default) { servico.listarMeusTurnos() }.also { saiu.await() }
                    }
                    for (qual in if (antigaPorUltimo) listOf(1, 0) else listOf(0, 1)) {
                        soltar[qual].complete(Unit)
                        leituras[qual].join()
                    }
                } finally {
                    soltar.forEach { it.complete(Unit) }
                }
            }
        }
    }

    @Test
    fun `turno sem endereco, a resposta antiga chega por ultimo`() = runBlocking {
        val registros = RegistrosEmAndamento()
        duasLeiturasNoAr(registros, antiga = comEndereco, nova = semEndereco, antigaPorUltimo = true)

        cartao(registros = registros).fazerCheckin().join()

        conferirOEnvio("fazer_checkin")
    }

    @Test
    fun `turno sem endereco, respostas na ordem dos pedidos`() = runBlocking {
        val registros = RegistrosEmAndamento()
        duasLeiturasNoAr(registros, antiga = comEndereco, nova = semEndereco, antigaPorUltimo = false)

        cartao(registros = registros).fazerCheckin().join()

        conferirOEnvio("fazer_checkin")
    }

    @Test
    fun `turno com endereco, a resposta antiga chega por ultimo`() = runBlocking {
        val registros = RegistrosEmAndamento()
        duasLeiturasNoAr(registros, antiga = semEndereco, nova = comEndereco, antigaPorUltimo = true)
        val cartao = cartao(registros = registros)

        cartao.fazerCheckin().join()

        assertTrue(pedidos.isEmpty())
        assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, cartao.estado.value.dialogoDefensivo)
    }

    @Test
    fun `turno sem endereco, o pedido repetido depois de 401 nao passa na frente`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val soltar = CompletableDeferred<Unit>()
        val saiu = CompletableDeferred<Unit>()
        val leituras = AtomicInteger()
        val armazenamento = ArmazenamentoDeSessaoEmMemoria().apply {
            salvarSessao(Sessao("access-antigo", "refresh-antigo", "bearer", 3_600L, vinculoId = "vinculo"))
        }
        val engine = MockEngine { pedido ->
            if (pedido.url.encodedPath == "/auth/v1/token") {
                respond(
                    """{"access_token":"access-novo","refresh_token":"refresh-novo","token_type":"bearer","expires_in":3600}""",
                    HttpStatusCode.OK, json,
                )
            } else {
                when (leituras.incrementAndGet()) {
                    1 -> {
                        saiu.complete(Unit)
                        soltar.await()
                        respond(
                            """{"code":"PGRST301","message":"JWT expired"}""",
                            HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Bearer"),
                        )
                    }
                    2 -> respond("[${turnoJson(semEndereco)}]", HttpStatusCode.OK, json)
                    else -> respond("[${turnoJson(comEndereco)}]", HttpStatusCode.OK, json)
                }
            }
        }
        val servico = servicoQueAnota(
            registros,
            ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = engine),
        )

        withTimeout(20_000) {
            try {
                val primeira = launch(Dispatchers.Default) { servico.listarMeusTurnos() }
                saiu.await()
                servico.listarMeusTurnos()
                soltar.complete(Unit)
                primeira.join()
            } finally {
                soltar.complete(Unit)
            }
        }
        cartao(registros = registros).fazerCheckin().join()

        assertEquals(3, leituras.get())
        conferirOEnvio("fazer_checkin")
    }

    @Test
    fun `turno sem endereco, leitura com erro ou sem o turno nao muda`() = runBlocking {
        val registros = RegistrosEmAndamento()
        releitura(registros)
        val comErro = servicoQueAnota(
            registros,
            ClienteSupabase(
                "https://frila.supabase.co", "chave-teste",
                engine = MockEngine { respond("""{"code":"x","message":"x"}""", HttpStatusCode.BadRequest, json) },
            ),
        )

        runCatching { comErro.listarMeusTurnos() }
        registros.leitura()(emptyList())
        cartao(registros = registros).fazerCheckin().join()

        conferirOEnvio("fazer_checkin")
    }

    // ---- A mudança vale nos dois sentidos ----

    @Test
    fun `turno sem endereco, muda e volta no mesmo cartao`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros, escopo = CoroutineScope(Dispatchers.Unconfined))

        repeat(2) {
            releitura(registros, local = comEndereco)
            cartao.fazerCheckin().join()
            assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, cartao.estado.value.dialogoDefensivo)

            releitura(registros)
            assertNull(cartao.estado.value.dialogoDefensivo)
        }

        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `turno com endereco, a medida usa o ponto da leitura`() = runBlocking {
        val registros = RegistrosEmAndamento()
        releitura(registros, local = comEndereco, ponto = outroPonto)

        cartao(registros = registros).fazerCheckin().join()

        assertEquals(1, pedidos.size)
        assertTrue(pedidos.single().second, pedidos.single().second.contains("\"distancia_m\":0"))
    }

    @Test
    fun `turno sem endereco, recusa de distancia que chega depois`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val soltar = CompletableDeferred<Unit>()
        val saiu = CompletableDeferred<Unit>()
        val servico = ServicoTurnos(
            ClienteSupabase(
                "https://frila.supabase.co", "chave-teste",
                engine = MockEngine {
                    saiu.complete(Unit)
                    soltar.await()
                    respond("""{"code":"fora_do_raio","message":"x"}""", HttpStatusCode.UnprocessableEntity, json)
                },
            ),
        )
        val codigo = ValidacaoDoCodigoViewModel(
            turnoId = "t1", validar = servico::validarCodigoCheckin, medirDistancia = { 10 },
            escopo = CoroutineScope(Dispatchers.Default), registros = registros,
        )

        withTimeout(20_000) {
            try {
                val envio = codigo.validar("123456", LocalDoTurno(comEndereco, vaga))
                saiu.await()
                releitura(registros)
                soltar.complete(Unit)
                envio.join()
            } finally {
                soltar.complete(Unit)
            }
        }

        assertEquals(ResultadoDaValidacao.Falhou, codigo.estado.value)
    }

    @Test
    fun `turno sem endereco, erro de envio continua na tela`() = runBlocking {
        val registros = RegistrosEmAndamento()
        val cartao = cartao(registros = registros, escopo = CoroutineScope(Dispatchers.Unconfined))
        semRede = true
        cartao.registrarChegadaDeNovo(LocalDoTurno(comEndereco, outroPonto)).join()
        val aviso = cartao.estado.value.avisoDaNovaChegada

        releitura(registros)

        assertEquals(true, aviso?.ehErro)
        assertEquals(aviso, cartao.estado.value.avisoDaNovaChegada)
    }

    // ---- Ida e volta dentro da mesma espera: a tentativa acaba, e o toque novo passa ----

    /** O turno como a sessão o leu antes do toque: com endereço e o ponto de onde o aparelho está. */
    private fun lidoNoLocal(registros: RegistrosEmAndamento) = releitura(registros, local = comEndereco, ponto = outroPonto)

    private fun idaEVolta(registros: RegistrosEmAndamento) {
        releitura(registros)
        lidoNoLocal(registros)
    }

    /** Toca, faz a ida e volta antes de o aparelho responder, confere que nada saiu e toca de novo. */
    private suspend fun idaEVoltaNaLeituraDoAparelho(registros: RegistrosEmAndamento, acao: () -> Job) {
        val espera = CompletableDeferred<Unit>()
        aparelho.espera = espera
        withTimeout(20_000) {
            try {
                val trabalho = acao()
                aparelho.lendo.await()
                idaEVolta(registros)
                espera.complete(Unit)
                trabalho.join()
                assertTrue(pedidos.toString(), pedidos.isEmpty())
                acao().join()
            } finally {
                espera.complete(Unit)
            }
        }
        assertEquals(pedidos.toString(), 1, pedidos.size)
    }

    private suspend fun idaEVoltaNaPermissao(acao: CheckinViewModel.() -> Job) {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val cartao = cartao(registros = registros)
        aparelho.permitido = false
        cartao.acao().join()
        cartao.confirmarExplicacaoDeLocalizacao()

        idaEVolta(registros)
        aparelho.permitido = true
        cartao.respostaDaPermissao(concedida = true).join()
        assertTrue(pedidos.toString(), pedidos.isEmpty())
        assertEquals(0, aparelho.leituras)

        cartao.acao().join()
        assertEquals(pedidos.toString(), 1, pedidos.size)
    }

    @Test
    fun `duas mudancas no pedido de permissao da chegada`() = runBlocking {
        idaEVoltaNaPermissao { fazerCheckin() }
    }

    @Test
    fun `duas mudancas no pedido de permissao da nova chegada`() = runBlocking {
        idaEVoltaNaPermissao { registrarChegadaDeNovo() }
    }

    @Test
    fun `duas mudancas na leitura da chegada`() = runBlocking {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val cartao = cartao(registros = registros)

        idaEVoltaNaLeituraDoAparelho(registros) { cartao.fazerCheckin() }
    }

    @Test
    fun `duas mudancas na leitura da saida`() = runBlocking {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val cartao = cartao(registros = registros)

        idaEVoltaNaLeituraDoAparelho(registros) { cartao.fazerCheckout() }
    }

    @Test
    fun `duas mudancas na leitura da nova chegada`() = runBlocking {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val cartao = cartao(registros = registros)

        idaEVoltaNaLeituraDoAparelho(registros) { cartao.registrarChegadaDeNovo() }
    }

    @Test
    fun `duas mudancas na leitura do codigo`() = runBlocking {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val codigo = codigoDaCasa(registros)

        idaEVoltaNaLeituraDoAparelho(registros) { codigo.validar("123456") }
    }

    @Test
    fun `turno com endereco, releitura igual nao interrompe`() = runBlocking {
        val registros = RegistrosEmAndamento()
        lidoNoLocal(registros)
        val cartao = cartao(registros = registros)
        val espera = CompletableDeferred<Unit>()
        aparelho.espera = espera

        withTimeout(20_000) {
            try {
                val trabalho = cartao.fazerCheckin()
                aparelho.lendo.await()
                lidoNoLocal(registros)
                lidoNoLocal(registros)
                espera.complete(Unit)
                trabalho.join()
            } finally {
                espera.complete(Unit)
            }
        }

        assertEquals(1, pedidos.size)
    }

    @Test
    fun `turno com endereco, leitura sem o ponto nao usa o do cartao`() = runBlocking {
        val registros = RegistrosEmAndamento()
        releitura(registros, local = comEndereco, ponto = null)

        cartao(registros = registros).fazerCheckin(LocalDoTurno(comEndereco, vaga)).join()

        assertEquals(1, pedidos.size)
        campoNulo(pedidos.single().second)
    }

    // ---- Pela tela ----

    private fun turnoJson(
        local: String,
        checkinEm: String? = null,
        verificacao: String = "pendente",
        ponto: Coordenada? = vaga,
        checkoutEm: String? = null,
        checkoutDistanciaM: Int? = null,
    ) = """
        {
          "id": "t1", "posicao_id": "p1",
          "vaga": {"id": "v1", "funcao": "Garçom", "local": "$local", "regiao_administrativa": "Plano Piloto",
                   "ponto": ${ponto?.let { "{\"latitude\": ${it.latitude}, \"longitude\": ${it.longitude}}" }},
                   "inicio_em": "2026-11-01T21:00:00Z", "fim_em": "2026-11-02T03:00:00Z", "valor_centavos": 16000},
          "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar de Teste",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "contato_visivel_ate": null, "a_caminho_em": null,
          "checkin_em": ${checkinEm?.let { "\"$it\"" }}, "checkin_tipo": ${checkinEm?.let { "\"manual\"" }},
          "checkin_distancia_m": null, "checkin_confirmado_em": null,
          "checkout_em": ${checkoutEm?.let { "\"$it\"" }}, "checkout_distancia_m": $checkoutDistanciaM,
          "verificacao": "$verificacao", "valor_acordado_centavos": 16000, "pode_avaliar": false,
          "estado": "confirmada", "avaliacao": null, "cancelamento": null
        }
    """.trimIndent()

    private fun montar(turno: String, registros: RegistrosEmAndamento? = null, agora: Instant = noMeioDoTurno) {
        val meusTurnos = MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(
                ClienteSupabase(
                    "https://frila.supabase.co", "chave-teste",
                    engine = MockEngine { respond("[$turno]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
                ),
            ),
            escopo = CoroutineScope(Dispatchers.Default),
            registros = registros,
        )
        runBlocking { meusTurnos.carregar().join() }
        val codigo = codigoDaCasa()
        val criarCodigo: @Composable (ItemTurno) -> ValidacaoDoCodigoViewModel = { _ -> codigo }
        compose.setContent {
            FrilaTheme {
                CompositionLocalProvider(LocalCriarValidacaoDoCodigo provides criarCodigo) {
                    TelaMeusTurnos(
                        viewModel = meusTurnos,
                        criarCheckinViewModel = { item -> remember(item.turnoId) { cartao(registros) } },
                        relogio = { agora },
                        esperar = { kotlinx.coroutines.awaitCancellation() },
                    )
                }
            }
        }
    }

    private fun contar(texto: String) = compose.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().size

    private fun frasesDaTela() = contar("a cerca de") + contar("m do local")

    private fun esperarEnvio() {
        compose.waitUntil(5_000) { pedidos.isNotEmpty() || frasesDaTela() > 0 }
        compose.waitForIdle()
    }

    @Test
    fun `pela tela, turno sem endereco, chegada`() {
        montar(turnoJson(semEndereco))

        compose.onNodeWithText(TextosCheckin.BOTAO_FAZER_CHECKIN).performScrollTo().performClick()
        esperarEnvio()

        conferirOEnvio("fazer_checkin")
        assertEquals(0, frasesDaTela())
    }

    @Test
    fun `pela tela, turno sem endereco, saida`() {
        montar(turnoJson(semEndereco, checkinEm = "2026-11-01T21:05:00Z", verificacao = "verificado"))

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()
        esperarEnvio()

        conferirOEnvio("fazer_checkout")
    }

    @Test
    fun `pela tela, turno sem endereco, codigo`() {
        montar(turnoJson(semEndereco, checkinEm = "2026-11-01T21:05:00Z"))

        compose.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("123456")
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().performClick()
        esperarEnvio()

        conferirOEnvio("validar_codigo_checkin")
    }

    @Test
    fun `pela tela, turno sem endereco, nova chegada`() {
        montar(turnoJson(semEndereco, checkinEm = "2026-11-01T21:05:00Z"))

        assertEquals(1, contar(TextosCheckin.NOVA_CHEGADA_AJUDA_SEM_ENDERECO))
        assertEquals(0, contar(TextosCheckin.NOVA_CHEGADA_AJUDA))
        compose.onNodeWithText(TextosCheckin.BOTAO_NOVA_CHEGADA).performScrollTo().performClick()
        esperarEnvio()

        conferirOEnvio("fazer_checkin")
    }

    @Test
    fun `pela tela, turno com endereco, chegada`() {
        montar(turnoJson(comEndereco))

        compose.onNodeWithText(TextosCheckin.BOTAO_FAZER_CHECKIN).performScrollTo().performClick()
        esperarEnvio()

        assertTrue(pedidos.isEmpty())
        assertTrue(frasesDaTela() > 0)
    }

    @Test
    fun `pela tela, a ajuda da nova chegada acompanha o endereco`() {
        val registros = RegistrosEmAndamento()
        montar(turnoJson(comEndereco, checkinEm = "2026-11-01T21:05:00Z"), registros)
        assertEquals(1, contar(TextosCheckin.NOVA_CHEGADA_AJUDA))

        releitura(registros)
        compose.waitUntil(5_000) { contar(TextosCheckin.NOVA_CHEGADA_AJUDA_SEM_ENDERECO) == 1 }

        releitura(registros, local = comEndereco)
        compose.waitUntil(5_000) { contar(TextosCheckin.NOVA_CHEGADA_AJUDA) == 1 }
    }

    @Test
    fun `pela tela, turno sem endereco, saida registrada sem os metros`() {
        val registros = RegistrosEmAndamento()
        montar(
            turnoJson(
                comEndereco, checkinEm = "2026-11-01T21:05:00Z", verificacao = "verificado",
                checkoutEm = "2026-11-01T22:30:00Z", checkoutDistanciaM = 37,
            ),
            registros,
        )
        assertEquals(1, contar("37 m"))

        releitura(registros)

        compose.waitUntil(5_000) { contar("37 m") == 0 }
    }

    /** O endereço no alto do cartão acompanha a leitura, nos dois sentidos. */
    private fun conferirOEnderecoDoCartao(agora: Instant) {
        val registros = RegistrosEmAndamento()
        montar(turnoJson(comEndereco), registros, agora)
        val noAlto = { compose.onNodeWithTag("local-do-turno-t1", useUnmergedTree = true) }
        noAlto().assertTextEquals(comEndereco)

        releitura(registros)
        compose.waitUntil(5_000) { contar(comEndereco) == 0 }
        noAlto().assertTextEquals(enderecoNaTela(semEndereco))

        releitura(registros, local = comEndereco)
        compose.waitUntil(5_000) { contar(comEndereco) == 1 }
        noAlto().assertTextEquals(comEndereco)
    }

    @Test
    fun `pela tela, o endereco do cartao na janela de presenca`() = conferirOEnderecoDoCartao(noMeioDoTurno)

    @Test
    fun `pela tela, o endereco do cartao antes da janela`() = conferirOEnderecoDoCartao(Instant.parse("2026-11-01T10:00:00Z"))
}
