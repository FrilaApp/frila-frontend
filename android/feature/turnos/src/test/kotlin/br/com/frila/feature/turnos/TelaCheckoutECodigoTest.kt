package br.com.frila.feature.turnos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * L1-4 (TELA PROVISÓRIA): o check-out e o campo do código na lista de Meus turnos. O turno vai de 21:00 de 01/11 às
 * 03:00 de 02/11 (UTC); o check-out vale até 04:00 de 02/11.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaCheckoutECodigoTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val pasta = TemporaryFolder()

    private val semLocalizacao = object : ProvedorDeLocalizacao {
        override suspend fun obterCoordenadaAtual(): Coordenada? = null
        override fun temPermissaoDeLocalizacao(): Boolean = true
        override fun isGpsAtivado(): Boolean = false
    }

    private val antesDoInicio = Instant.parse("2026-11-01T20:30:00Z")
    private val noMeioDoTurno = Instant.parse("2026-11-01T23:00:00Z")
    private val logoDepoisDoFim = Instant.parse("2026-11-02T03:30:00Z")
    private val passouDaJanelaDoCheckout = Instant.parse("2026-11-02T04:10:00Z")

    private fun turnoJson(
        checkinEm: String? = "2026-11-01T21:05:00Z",
        checkinTipo: String? = "geolocalizado",
        verificacao: String = "verificado",
        checkoutEm: String? = null,
        checkoutDistanciaM: Int? = null,
        estado: String = "confirmada",
    ) = """
        {
          "id": "t1", "posicao_id": "p1",
          "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                   "inicio_em": "2026-11-01T21:00:00Z", "fim_em": "2026-11-02T03:00:00Z", "valor_centavos": 16000},
          "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar do Zé",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "contato_visivel_ate": null, "a_caminho_em": null,
          "checkin_em": ${checkinEm?.let { "\"$it\"" }}, "checkin_tipo": ${checkinTipo?.let { "\"$it\"" }},
          "checkin_distancia_m": null, "checkin_confirmado_em": null,
          "checkout_em": ${checkoutEm?.let { "\"$it\"" }}, "checkout_distancia_m": $checkoutDistanciaM,
          "verificacao": "$verificacao", "valor_acordado_centavos": 16000, "pode_avaliar": false,
          "estado": "$estado", "avaliacao": null, "cancelamento": null
        }
    """.trimIndent()

    private class Rede {
        val caminhos = mutableListOf<String>()
    }

    private fun cliente(rede: Rede, status: HttpStatusCode, corpo: String) = ClienteSupabase(
        "https://frila.supabase.co", "chave-teste",
        engine = MockEngine { request ->
            rede.caminhos += request.url.encodedPath
            respond(corpo, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    private val registroJson =
        """{"turno_id":"t1","tipo":"geolocalizado","verificacao":"verificado","registrado_em":"2026-11-02T03:10:00Z","distancia_m":null}"""

    private fun montar(
        turno: String,
        agora: Instant,
        rede: Rede = Rede(),
        statusDoCheckout: HttpStatusCode = HttpStatusCode.OK,
        corpoDoCheckout: String = registroJson,
        validacao: ValidacaoDoCodigoViewModel? = null,
        relogio: () -> Instant = { agora },
        esperar: suspend (Long) -> Unit = { kotlinx.coroutines.awaitCancellation() },
        dono: LifecycleOwner? = null,
        fila: FilaDeAcoes? = null,
        registros: RegistrosEmAndamento? = null,
    ): Rede {
        val meusTurnos = MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(
                ClienteSupabase(
                    "https://frila.supabase.co", "chave-teste",
                    engine = MockEngine { respond("[$turno]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
                ),
            ),
            escopo = CoroutineScope(Dispatchers.Default),
        )
        runBlocking { meusTurnos.carregar().join() }
        val criador: (@Composable (turno: ItemTurno) -> ValidacaoDoCodigoViewModel)? = validacao?.let { vm -> { _ -> vm } }
        compose.setContent {
            FrilaTheme {
                CompositionLocalProvider(
                    LocalCriarValidacaoDoCodigo provides criador,
                    LocalLifecycleOwner provides (dono ?: LocalLifecycleOwner.current),
                ) {
                    TelaMeusTurnos(
                        viewModel = meusTurnos,
                        criarCheckinViewModel = { item ->
                            remember(item.turnoId) {
                                CheckinViewModel(
                                    turnoId = item.turnoId,
                                    coordenadaDaVaga = null,
                                    servicoTurnos = ServicoTurnos(cliente(rede, statusDoCheckout, corpoDoCheckout)),
                                    provedorDeLocalizacao = semLocalizacao,
                                    instanteAtual = { agora },
                                    escopo = CoroutineScope(Dispatchers.Default),
                                    filaDeAcoes = fila,
                                    contaAtual = { "conta-sintetica" },
                                    registros = registros,
                                )
                            }
                        },
                        relogio = relogio,
                        esperar = esperar,
                    )
                }
            }
        }
        return rede
    }

    private fun contar(texto: String) = compose.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun selo(texto: String) = compose.onAllNodesWithContentDescription("Status: $texto").fetchSemanticsNodes().size

    // ---- Concluído depois da saída ----

    @Test
    fun `registrada a saida, o turno vira Concluido com a hora, sem o servidor encerrar`() {
        montar(turnoJson(), noMeioDoTurno)
        assertEquals(1, selo("Presença marcada"))

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()

        compose.waitUntil(5_000) { selo("Concluído") == 1 }
        assertEquals(0, selo("Presença marcada"))
        assertEquals(1, contar("Check-out registrado às 20:00."))
    }

    @Test
    fun `saida que o servidor ja tem mostra Concluido depois do fim do turno`() {
        montar(turnoJson(checkoutEm = "2026-11-02T03:10:00Z"), logoDepoisDoFim)

        assertEquals(1, selo("Concluído"))
        assertEquals(1, contar("Check-out registrado às 00:10."))
    }

    @Test
    fun `sem saida registrada o turno nunca aparece como Concluido, nem passado o horario`() {
        montar(turnoJson(), passouDaJanelaDoCheckout)

        assertEquals(0, selo("Concluído"))
        assertEquals(1, selo("Presença marcada"))
    }

    @Test
    fun `check-out recusado nao marca o turno como Concluido`() {
        montar(turnoJson(), noMeioDoTurno, statusDoCheckout = HttpStatusCode.InternalServerError, corpoDoCheckout = "erro")

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.BOTAO_CHECKOUT_TENTAR_DE_NOVO) > 0 }
        assertEquals(0, selo("Concluído"))
    }

    // ---- Recusa do check-out guardado, depois do prazo ----

    /** A fila como fica depois que a rede voltou tarde e o servidor recusou a saída; a tela é aberta de novo em seguida. */
    private fun filaComASaidaRecusada(): FilaDeAcoes {
        val fila = FilaDeAcoes(File(pasta.root, "fila.json"))
        fila.enfileirar(AcaoPendente(TipoAcaoPendente.CHECKOUT, "conta-sintetica", "2026-11-02T02:50:00Z", turnoId = "t1"))
        val recusar: suspend (AcaoPendente) -> Unit = { throw ErroDaApi(CodigoErroAPI.FORA_DA_JANELA, "fora_da_janela", null, "sintético") }
        runBlocking { SincronizadorDeAcoes(fila, { "conta-sintetica" }, mapOf(TipoAcaoPendente.CHECKOUT to recusar)).sincronizar() }
        assertTrue(fila.pendentes().isEmpty())
        return fila
    }

    @Test
    fun `ao reabrir depois do prazo, a recusa do check-out guardado aparece, sem botao para repetir`() {
        montar(turnoJson(), passouDaJanelaDoCheckout, fila = filaComASaidaRecusada())

        compose.waitUntil(5_000) { contar(TextosDaFilaDePresenca.CHECKOUT_RECUSADO) == 1 }
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
        assertEquals(0, selo("Concluído"))
    }

    @Test
    fun `no turno ja encerrado pelo servidor sem saida, a recusa aparece no historico`() {
        montar(turnoJson(estado = "cumprida"), passouDaJanelaDoCheckout, fila = filaComASaidaRecusada())

        compose.onNodeWithText("Histórico").performClick()

        compose.waitUntil(5_000) { contar(TextosDaFilaDePresenca.CHECKOUT_RECUSADO) == 1 }
    }

    // ---- Check-out ----

    @Test
    fun `no meio do turno, com check-in feito, aparece fazer check-out com alvo minimo e ele registra`() {
        val rede = montar(turnoJson(), noMeioDoTurno)

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()

        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT_MENSAGEM).assertIsDisplayed()
        assertEquals("o toque sozinho não registra nada", emptyList<String>(), rede.caminhos)
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()

        val comHora = TextosCheckoutECodigo.checkoutRegistrado(noMeioDoTurno, null)
        compose.waitUntil(5_000) { contar(comHora) > 0 }
        assertEquals(listOf("/rest/v1/rpc/fazer_checkout"), rede.caminhos)
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    @Test
    fun `voltar na confirmacao nao registra nada e o botao continua`() {
        val rede = montar(turnoJson(), noMeioDoTurno)

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT_VOLTAR).performClick()

        assertEquals(0, contar(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT))
        assertEquals(emptyList<String>(), rede.caminhos)
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `antes do inicio nao ha check-out e ele aparece sozinho na hora, com a tela aberta`() {
        var hora = antesDoInicio
        val pedidas = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val chegouAHora = kotlinx.coroutines.CompletableDeferred<Unit>()
        montar(
            turnoJson(checkinEm = "2026-11-01T20:20:00Z"), antesDoInicio,
            relogio = { hora },
            esperar = { ms -> pedidas += ms; chegouAHora.await() },
        )

        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
        assertEquals("a espera vai em passos curtos", listOf(30_000L), pedidas)

        hora = Instant.parse("2026-11-01T21:00:00Z")
        chegouAHora.complete(Unit)

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.BOTAO_CHECKOUT) > 0 }
    }

    /** O celular dormiu com a tela aberta: a espera ficou parada e só a volta à tela diz que a hora passou. */
    @Test
    fun `quem volta a tela depois do inicio ve o check-out mesmo com a espera parada`() {
        val dono = object : LifecycleOwner {
            val registro = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registro
        }
        compose.runOnUiThread { dono.registro.currentState = Lifecycle.State.RESUMED }
        var hora = antesDoInicio
        montar(turnoJson(checkinEm = "2026-11-01T20:20:00Z"), antesDoInicio, relogio = { hora }, dono = dono)
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))

        compose.runOnUiThread { dono.registro.currentState = Lifecycle.State.CREATED }
        hora = Instant.parse("2026-11-01T21:05:00Z")
        compose.runOnUiThread { dono.registro.currentState = Lifecycle.State.RESUMED }

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.BOTAO_CHECKOUT) > 0 }
    }

    @Test
    fun `logo depois do fim, ainda dentro dos 60 minutos, o botao continua`() {
        montar(turnoJson(), logoDepoisDoFim)

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `passados 60 minutos do fim o botao some`() {
        montar(turnoJson(), passouDaJanelaDoCheckout)

        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    @Test
    fun `sem check-in nao ha check-out`() {
        montar(turnoJson(checkinEm = null, checkinTipo = null, verificacao = "pendente"), noMeioDoTurno)

        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    @Test
    fun `turno que ja tem check-out mostra que foi registrado e nao oferece de novo`() {
        montar(turnoJson(checkoutEm = "2026-11-02T03:05:00Z"), logoDepoisDoFim)

        compose.onNodeWithText("Check-out registrado às 00:05.").performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    @Test
    fun `turno com check-out e distancia mostra a hora e os metros, como o iOS`() {
        montar(turnoJson(checkoutEm = "2026-11-02T03:05:00Z", checkoutDistanciaM = 20), logoDepoisDoFim)

        compose.onNodeWithText("Check-out registrado às 00:05, a 20 m do endereço.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `recusa do servidor mostra o motivo e deixa tentar de novo`() {
        montar(
            turnoJson(), noMeioDoTurno,
            statusDoCheckout = HttpStatusCode.UnprocessableEntity,
            corpoDoCheckout = """{"code":"fora_da_janela","message":"x"}""",
        )

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().performClick()
        compose.onNodeWithText(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT).performClick()

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.CHECKOUT_FORA_DA_JANELA) > 0 }
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT_TENTAR_DE_NOVO).performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).assertIsDisplayed()
    }

    // ---- Código ----

    private class Envios {
        val codigos = mutableListOf<String>()
        val distancias = mutableListOf<Int?>()
    }

    private fun validacao(envios: Envios) = ValidacaoDoCodigoViewModel(
        turnoId = "t1",
        validar = { _, codigo, distancia ->
            envios.codigos += codigo
            envios.distancias += distancia
            Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:10:00Z", 20))
        },
        medirDistancia = { 20 },
        escopo = CoroutineScope(Dispatchers.Default),
    )

    private val manualPendente = turnoJson(checkinTipo = "manual", verificacao = "pendente")

    @Test
    fun `com check-in manual pendente e a confirmacao por codigo ligada, o profissional digita e envia`() {
        val envios = Envios()
        montar(manualPendente, noMeioDoTurno, validacao = validacao(envios))

        compose.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("049215")
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).assertIsEnabled().performClick()

        compose.waitUntil(5_000) { envios.codigos.isNotEmpty() }
        assertEquals(listOf("049215"), envios.codigos)
        assertEquals(listOf<Int?>(20), envios.distancias)
        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.CODIGO_VERIFICADO) > 0 }
    }

    @Test
    fun `o botao de confirmar o codigo diz Confirmar presenca, como o iOS`() {
        // Fonte: iOS TextosDoCheckinPorCodigo.swift:18.
        montar(manualPendente, noMeioDoTurno, validacao = validacao(Envios()))

        compose.onNodeWithText("Confirmar presença").performScrollTo().assertIsDisplayed()
        assertEquals(0, contar("Confirmar código"))
    }

    @Test
    fun `enquanto o codigo e enviado o botao segue Confirmar presenca e Conferindo o codigo aparece acima, como o iOS`() {
        // Fonte: iOS EntradaDoCodigo.swift:139 (botao com carregando) e :159 (mensagem acima do botao).
        val portao = kotlinx.coroutines.CompletableDeferred<Unit>()
        val bloqueada = ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = { _, _, _ ->
                portao.await()
                Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:10:00Z", 20))
            },
            medirDistancia = { 20 },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        montar(manualPendente, noMeioDoTurno, validacao = bloqueada)

        compose.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("049215")
        compose.onNodeWithText("Confirmar presença").performScrollTo().performClick()

        compose.waitUntil(5_000) { contar("Conferindo o código…") > 0 }
        assertEquals(1, contar("Conferindo o código…"))
        compose.onNodeWithText("Confirmar presença").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Confirmar presença").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Carregando"))
        assertEquals(0, contar("Confirmando…"))
        val topoDaMensagem = compose.onNodeWithText("Conferindo o código…").getUnclippedBoundsInRoot().top
        val topoDoBotao = compose.onNodeWithText("Confirmar presença").getUnclippedBoundsInRoot().top
        assertTrue("a mensagem fica ACIMA do botão (mensagem em $topoDaMensagem, botão em $topoDoBotao)", topoDaMensagem < topoDoBotao)
        portao.complete(Unit)
    }

    @Test
    fun `a explicacao do codigo e a do iOS`() {
        // Fonte: iOS TextosDoCheckinPorCodigo.swift:9-12.
        montar(manualPendente, noMeioDoTurno, validacao = validacao(Envios()))

        compose.onNodeWithText("Peça o código à casa e digite os 6 números abaixo para confirmar a sua presença.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `o campo so aceita digitos e no maximo seis`() {
        montar(manualPendente, noMeioDoTurno, validacao = validacao(Envios()))

        compose.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("12a3 45678")

        compose.onNodeWithText("123456").assertIsDisplayed()
    }

    @Test
    fun `o botao de confirmar o codigo so liga com seis digitos`() {
        montar(manualPendente, noMeioDoTurno, validacao = validacao(Envios()))

        compose.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("12345")

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `com o check-in pendente da para registrar a chegada de novo, e sem localizacao nada e enviado (D22)`() {
        val rede = montar(manualPendente, noMeioDoTurno, validacao = validacao(Envios()))
        compose.onNodeWithText(TextosCheckin.NOVA_CHEGADA_AJUDA).performScrollTo().assertIsDisplayed()

        compose.onNodeWithText(TextosCheckin.BOTAO_NOVA_CHEGADA).performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()

        compose.waitUntil(5_000) { contar(TextosCheckin.NOVA_CHEGADA_SEM_LOCALIZACAO) > 0 }
        assertEquals(emptyList<String>(), rede.caminhos)
        compose.onNodeWithText(TextosCheckin.BOTAO_NOVA_CHEGADA).performScrollTo().assertIsEnabled()
    }

    @Test
    fun `depois do check-out nao ha nova chegada`() {
        val saiu = turnoJson(checkinTipo = "manual", verificacao = "pendente", checkoutEm = "2026-11-01T22:50:00Z")
        montar(saiu, noMeioDoTurno, validacao = validacao(Envios()))

        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }

    @Test
    fun `depois do fim do turno nao ha nova chegada, que o servidor recusaria`() {
        montar(manualPendente, logoDepoisDoFim, validacao = validacao(Envios()))

        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }

    @Test
    fun `sem a confirmacao por codigo ligada a tela e a de antes, sem campo`() {
        montar(manualPendente, noMeioDoTurno, validacao = null)
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))

        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO))
        assertEquals(0, compose.onAllNodesWithTag("campo-do-codigo").fetchSemanticsNodes().size)
    }

    @Test
    fun `com a presenca ja verificada nao ha campo de codigo`() {
        montar(turnoJson(), noMeioDoTurno, validacao = validacao(Envios()))

        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO))
    }

    // ---- Um registro por turno: outro cartão do mesmo turno está registrando ----

    /** Segura a leitura: o registro do outro cartão fica em andamento até o teste acabar. */
    private val gpsPreso = object : ProvedorDeLocalizacao {
        override suspend fun obterCoordenadaAtual(): Coordenada? = null
        override suspend fun lerParaCheckin(): br.com.frila.core.localizacao.LeituraDeLocalizacao? = kotlinx.coroutines.awaitCancellation()
        override fun temPermissaoDeLocalizacao(): Boolean = true
        override fun isGpsAtivado(): Boolean = true
    }

    private val gpsNoLocal = object : ProvedorDeLocalizacao {
        override suspend fun obterCoordenadaAtual(): Coordenada = Coordenada(-15.7942, -47.8822)
        override suspend fun lerParaCheckin() =
            br.com.frila.core.localizacao.LeituraDeLocalizacao(obterCoordenadaAtual(), precisaoMetros = 10f, simulada = false)
        override fun temPermissaoDeLocalizacao(): Boolean = true
        override fun isGpsAtivado(): Boolean = true
    }

    private fun outroCartao(registros: RegistrosEmAndamento, gps: ProvedorDeLocalizacao, coordenada: Coordenada?) = CheckinViewModel(
        turnoId = "t1",
        coordenadaDaVaga = coordenada,
        servicoTurnos = ServicoTurnos(cliente(Rede(), HttpStatusCode.OK, registroJson)),
        provedorDeLocalizacao = gps,
        instanteAtual = { noMeioDoTurno },
        escopo = CoroutineScope(Dispatchers.Default),
        registros = registros,
    )

    @Test
    fun `com a saida em andamento noutro cartao, este mostra Registrando o check-out`() {
        val registros = RegistrosEmAndamento()
        montar(turnoJson(), noMeioDoTurno, registros = registros)

        outroCartao(registros, gpsPreso, Coordenada(-15.7942, -47.8822)).fazerCheckout()

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.CHECKOUT_REGISTRANDO) == 1 }
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    @Test
    fun `com o codigo em conferencia noutro cartao, o campo diz Conferindo o codigo e o botao fica desligado`() {
        val registros = RegistrosEmAndamento()
        fun campo(aoValidar: suspend () -> Unit) = ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = { _, _, _ ->
                aoValidar()
                Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:10:00Z", 20))
            },
            medirDistancia = { 20 },
            escopo = CoroutineScope(Dispatchers.Default),
            registros = registros,
        )
        montar(manualPendente, noMeioDoTurno, validacao = campo {}, registros = registros)

        campo { kotlinx.coroutines.awaitCancellation() }.validar("049215")

        compose.waitUntil(5_000) { contar(TextosCheckoutECodigo.CODIGO_ENVIANDO) == 1 }
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `a chegada feita noutro cartao aparece neste sem abrir o comprovante por cima`() {
        val registros = RegistrosEmAndamento()
        montar(turnoJson(checkinEm = null, checkinTipo = null, verificacao = "pendente"), noMeioDoTurno, registros = registros)

        outroCartao(registros, gpsNoLocal, coordenada = null).fazerCheckin()

        compose.waitUntil(5_000) { selo("Presença marcada") == 1 }
        compose.waitForIdle()
        assertEquals(0, contar("Comprovante de presença"))
    }
}
