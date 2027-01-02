package br.com.frila.feature.turnos

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TurnoDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * `checkin_confirmado_por` (contrato 0.2.163): a confirmação da Equipe Frila nunca é atribuída à casa. Campo ausente, nulo ou com
 * um valor que o app não conhece fica na frase neutra, que não diz quem (como no iPhone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2000dp")
class PresencaPelaEquipeTest {

    @get:Rule
    val compose = createComposeRule()

    private val agora = Instant.parse("2026-11-01T23:00:00Z")
    private val equipe = "Presença confirmada pela equipe do Frila."
    private val pelaCasa = "Check-in manual confirmado pelo contratante"
    private val neutra = "Check-in manual confirmado"

    /** `confirmadoPor` é o trecho do JSON como vem do servidor; vazio é o campo ausente. */
    private fun turnos(
        confirmadoPor: String,
        tipo: String = "manual",
        verificacao: String = "verificado",
        estado: String = "confirmada",
        saida: String? = null,
        confirmadoEm: String? = "2026-11-01T21:15:00Z",
    ) = """
        [{"id": "t1", "posicao_id": "p1",
          "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                   "inicio_em": "2026-11-01T21:00:00Z", "fim_em": "2026-11-02T03:00:00Z", "valor_centavos": 16000},
          "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar do Zé",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": "2026-11-01T21:05:00Z", "checkin_tipo": "$tipo",
          "checkin_distancia_m": null, "checkin_confirmado_em": ${confirmadoEm?.let { "\"$it\"" }}, $confirmadoPor
          "checkout_em": ${saida?.let { "\"$it\"" }}, "checkout_distancia_m": null, "verificacao": "$verificacao",
          "valor_acordado_centavos": 16000, "pode_avaliar": false, "estado": "$estado", "avaliacao": null, "cancelamento": null}]
    """

    private fun por(valor: String) = """"checkin_confirmado_por": $valor,"""

    private var noServidor = turnos(por("null"))

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            val corpo = if (pedido.url.encodedPath.endsWith("fazer_checkin")) {
                """{"turno_id":"t1","tipo":"manual","verificacao":"pendente","registrado_em":"2026-11-01T21:05:00Z","distancia_m":0}"""
            } else {
                noServidor
            }
            respond(corpo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }),
    )
    private val lista = MeusTurnosViewModel(servicoTurnos = servico, escopo = CoroutineScope(Dispatchers.Default))

    private val local = Coordenada(-15.8222, -47.8998)
    private val noLocal = object : ProvedorDeLocalizacao {
        override suspend fun lerParaCheckin() = LeituraDeLocalizacao(coordenada = local, precisaoMetros = 10f, simulada = false)
        override suspend fun obterCoordenadaAtual(): Coordenada = local
        override fun temPermissaoDeLocalizacao(): Boolean = true
        override fun isGpsAtivado(): Boolean = true
    }

    private fun checkinDoAparelho() = CheckinViewModel(
        turnoId = "t1", coordenadaDaVaga = local, servicoTurnos = servico, provedorDeLocalizacao = noLocal,
        instanteAtual = { agora }, escopo = CoroutineScope(Dispatchers.Default),
    )

    private fun desenhar(checkin: CheckinViewModel) {
        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = lista, criarCheckinViewModel = { checkin }, relogio = { agora })
            }
        }
        compose.waitForIdle()
    }

    private fun montar(confirmadoPor: String, tipo: String = "manual") {
        noServidor = turnos(confirmadoPor, tipo)
        runBlocking { lista.carregar().join() }
        desenhar(checkinDoAparelho())
    }

    private fun semAtribuirACasa() {
        assertEquals(0, compose.onAllNodes(hasText("contratante", substring = true)).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(hasContentDescription("contratante", substring = true)).fetchSemanticsNodes().size)
    }

    private fun abrirComprovante() {
        compose.onNodeWithText(TextosCheckin.BOTAO_VER_COMPROVANTE).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun comprovante(confirmadoPor: String) = ClienteSupabase.jsonFrila
        .decodeFromString(ListSerializer(TurnoDto.serializer()), turnos(confirmadoPor))
        .single().paraItem().comprovante!!

    @Test
    fun `equipe, chegada manual - o cartao e o TalkBack dizem que foi a equipe`() {
        montar(por("\"equipe_frila\""))

        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(equipe).assertIsDisplayed()
        semAtribuirACasa()
    }

    @Test
    fun `equipe, chegada pelo GPS sem verificacao - a frase da equipe vale no lugar de check-in verificado`() {
        montar(por("\"equipe_frila\""), tipo = "geolocalizado")

        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText(TextosCheckin.CHECKIN_VERIFICADO).fetchSemanticsNodes().size)
    }

    @Test
    fun `equipe - o comprovante aberto pelo cartao diz que foi a equipe`() {
        montar(por("\"equipe_frila\""))
        abrirComprovante()

        // Uma no cartão, atrás do diálogo, e outra no status do comprovante.
        assertEquals(2, compose.onAllNodesWithText(equipe).fetchSemanticsNodes().size)
        semAtribuirACasa()
    }

    @Test
    fun `equipe - o texto compartilhado do comprovante diz que foi a equipe`() {
        val texto = comprovante(por("\"equipe_frila\"")).textoCompartilhamento()

        assertTrue(texto, texto.contains("Status: $equipe"))
        assertFalse(texto, texto.contains("contratante"))
    }

    @Test
    fun `casa - continua dito que foi o contratante, no cartao, no TalkBack e no comprovante`() {
        montar(por("\"estabelecimento\""))

        compose.onNodeWithText(neutra).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(pelaCasa).assertIsDisplayed()
        abrirComprovante()
        compose.onNodeWithText(pelaCasa).assertIsDisplayed()
        assertTrue(comprovante(por("\"estabelecimento\"")).textoCompartilhamento().contains("Status: $pelaCasa"))
    }

    private fun naoDizQuem(confirmadoPor: String) {
        montar(confirmadoPor)

        compose.onNodeWithText(neutra).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(neutra).assertIsDisplayed()
        abrirComprovante()
        assertEquals(2, compose.onAllNodesWithText(neutra).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText(equipe).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithContentDescription(equipe).fetchSemanticsNodes().size)
        semAtribuirACasa()
        val texto = comprovante(confirmadoPor).textoCompartilhamento()
        assertTrue(texto, texto.contains("Status: $neutra"))
        assertFalse(texto, texto.contains("contratante"))
    }

    @Test
    fun `campo ausente nao diz quem confirmou`() = naoDizQuem("")

    @Test
    fun `campo nulo nao diz quem confirmou`() = naoDizQuem(por("null"))

    @Test
    fun `valor que o app nao conhece nao diz quem confirmou`() = naoDizQuem(por("\"quem_sabe\""))

    @Test
    fun `confirmacao da equipe que chega com a tela aberta troca o pendente pela frase da equipe`() {
        noServidor = turnos(por("null"), verificacao = "pendente")
        val checkin = checkinDoAparelho()
        runBlocking { checkin.fazerCheckin().join() }
        assertEquals(StatusCheckin.MANUAL_PENDENTE, checkin.estado.value.status)
        runBlocking { lista.carregar().join() }
        desenhar(checkin)
        compose.onNodeWithText(TextosCheckin.CHECKIN_MANUAL_PENDENTE).performScrollTo().assertIsDisplayed()

        noServidor = turnos(por("\"equipe_frila\""))
        runBlocking { lista.carregar().join() }

        compose.waitUntil(5_000) { compose.onAllNodesWithText(equipe).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        semAtribuirACasa()
    }

    // A equipe só confirma depois do fechamento: a posição já está `cumprida`, e o turno está na aba Histórico.

    private val saida = "2026-11-02T03:00:00Z"

    private fun contar(texto: String) = compose.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun abrirHistorico() {
        compose.onNodeWithText("Histórico").performClick()
        compose.waitForIdle()
    }

    private fun montarCumprido(confirmadoPor: String, tipo: String = "manual", saida: String? = this.saida, estado: String = "cumprida") {
        noServidor = turnos(confirmadoPor, tipo, estado = estado, saida = saida)
        runBlocking { lista.carregar().join() }
        desenhar(checkinDoAparelho())
        abrirHistorico()
    }

    private fun semAcaoDeChegadaNemDeSaida() {
        assertEquals(0, contar(TextosCheckin.BOTAO_FAZER_CHECKIN))
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO))
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CHECKOUT))
    }

    private fun historicoDaEquipe(tipo: String, saida: String?) {
        montarCumprido(por("\"equipe_frila\""), tipo, saida)

        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(equipe).assertIsDisplayed()
        compose.onNodeWithText(TextosCheckin.BOTAO_VER_COMPROVANTE).performScrollTo().assertIsDisplayed()
        semAcaoDeChegadaNemDeSaida()
        semAtribuirACasa()
    }

    @Test
    fun `historico, equipe, chegada manual com saida registrada`() = historicoDaEquipe("manual", saida)

    @Test
    fun `historico, equipe, chegada manual sem saida registrada`() = historicoDaEquipe("manual", null)

    @Test
    fun `historico, equipe, chegada pelo GPS com saida registrada`() = historicoDaEquipe("geolocalizado", saida)

    @Test
    fun `historico, equipe, chegada pelo GPS sem saida registrada`() = historicoDaEquipe("geolocalizado", null)

    @Test
    fun `historico, equipe - o comprovante aberto pelo cartao compartilha que foi a equipe`() {
        montarCumprido(por("\"equipe_frila\""))
        abrirComprovante()
        assertEquals(2, contar(equipe))

        compose.onNodeWithText("Compartilhar comprovante").performClick()
        compose.waitForIdle()

        val escolha = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        @Suppress("DEPRECATION")
        val envio = escolha.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val texto = envio.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(texto, texto.contains("Status: $equipe"))
        assertFalse(texto, texto.contains("contratante"))
    }

    private fun historicoSemAEquipe(confirmadoPor: String) {
        montarCumprido(confirmadoPor)

        assertEquals(1, contar("Cumprido"))
        assertEquals(0, contar(equipe))
        assertEquals(0, contar(neutra))
        assertEquals(0, contar(TextosCheckin.BOTAO_VER_COMPROVANTE))
        semAcaoDeChegadaNemDeSaida()
        semAtribuirACasa()
    }

    @Test
    fun `historico, casa - o cartao nao ganha linha nem comprovante`() = historicoSemAEquipe(por("\"estabelecimento\""))

    @Test
    fun `historico, campo ausente - o cartao nao ganha linha nem comprovante`() = historicoSemAEquipe("")

    @Test
    fun `historico, campo nulo - o cartao nao ganha linha nem comprovante`() = historicoSemAEquipe(por("null"))

    @Test
    fun `historico, valor novo - o cartao nao ganha linha nem comprovante`() = historicoSemAEquipe(por("\"quem_sabe\""))

    @Test
    fun `historico, turno cancelado nao mostra a confirmacao`() {
        montarCumprido(por("\"equipe_frila\""), estado = "cancelada")

        assertEquals(0, contar(equipe))
        assertEquals(0, contar(TextosCheckin.BOTAO_VER_COMPROVANTE))
    }

    @Test
    fun `turno fechado sem verificacao passa a mostrar a equipe depois de recarregar`() {
        noServidor = turnos(por("null"), verificacao = "nao_verificado", estado = "cumprida", confirmadoEm = null)
        runBlocking { lista.carregar().join() }
        desenhar(checkinDoAparelho())
        abrirHistorico()
        assertEquals(0, contar(equipe))

        noServidor = turnos(por("\"equipe_frila\""), estado = "cumprida")
        runBlocking { lista.carregar().join() }

        compose.waitUntil(5_000) { contar(equipe) > 0 }
        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(TextosCheckin.BOTAO_VER_COMPROVANTE).performScrollTo().assertIsDisplayed()
        semAcaoDeChegadaNemDeSaida()
    }

    @Test
    fun `pendente neste aparelho que vira cumprida com a equipe leva a frase para o historico`() {
        noServidor = turnos(por("null"), verificacao = "pendente", confirmadoEm = null)
        val checkin = checkinDoAparelho()
        runBlocking { checkin.fazerCheckin().join() }
        runBlocking { lista.carregar().join() }
        desenhar(checkin)
        compose.onNodeWithText(TextosCheckin.CHECKIN_MANUAL_PENDENTE).performScrollTo().assertIsDisplayed()

        noServidor = turnos(por("\"equipe_frila\""), estado = "cumprida")
        runBlocking { lista.carregar().join() }
        abrirHistorico()

        compose.waitUntil(5_000) { contar(equipe) > 0 }
        compose.onNodeWithText(equipe).performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckin.CHECKIN_MANUAL_PENDENTE))
        semAcaoDeChegadaNemDeSaida()
        semAtribuirACasa()
    }
}
