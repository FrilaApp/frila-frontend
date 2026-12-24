package br.com.frila.feature.turnos

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.enviarCheckinDaFila
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TipoAcaoPendente
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O que a tela mostra quando o servidor sabe mais do que este aparelho: presença confirmada depois, código liberado, saída recusada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2000dp")
class PresencaConfirmadaDepoisTest {

    @get:Rule
    val compose = createComposeRule()

    private val agora = Instant.parse("2026-11-01T23:00:00Z")
    private val casa = Coordenada(-15.8222, -47.8998)
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val noLocal = object : ProvedorDeLocalizacao {
        override suspend fun lerParaCheckin() = LeituraDeLocalizacao(coordenada = casa, precisaoMetros = 10f, simulada = false)
        override suspend fun obterCoordenadaAtual(): Coordenada = casa
        override fun temPermissaoDeLocalizacao(): Boolean = true
        override fun isGpsAtivado(): Boolean = true
    }

    private fun turno(verificacao: String, tipo: String) = """
        [{"id": "t1", "posicao_id": "p1",
          "vaga": {"id": "v1", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                   "inicio_em": "2026-11-01T21:00:00Z", "fim_em": "2026-11-02T03:00:00Z", "valor_centavos": 16000},
          "contraparte": {"id": "e1", "tipo": "estabelecimento", "nome": "Bar do Zé",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": "2026-11-01T21:05:00Z", "checkin_tipo": "$tipo",
          "checkin_distancia_m": 20, "checkin_confirmado_em": null, "checkout_em": null, "checkout_distancia_m": null,
          "verificacao": "$verificacao", "valor_acordado_centavos": 16000, "pode_avaliar": false,
          "estado": "confirmada", "avaliacao": null, "cancelamento": null}]
    """

    private var turnoNoServidor = turno("pendente", "manual")
    private var codigoDisponivel = true

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            val corpo = if (pedido.url.encodedPath.endsWith("fazer_checkin")) {
                """{"turno_id":"t1","tipo":"manual","verificacao":"pendente","registrado_em":"2026-11-01T21:05:00Z","distancia_m":0,
                    "codigo_exigido":true,"codigo_disponivel":$codigoDisponivel}"""
            } else {
                turnoNoServidor
            }
            respond(corpo, HttpStatusCode.OK, json)
        }),
    )
    private val lista = MeusTurnosViewModel(servicoTurnos = servico, escopo = CoroutineScope(Dispatchers.Default))

    private val marcas = MarcasDaConta(null)

    private fun checkin(fila: FilaDeAcoes? = null) = CheckinViewModel(
        turnoId = "t1", coordenadaDaVaga = casa, servicoTurnos = servico, provedorDeLocalizacao = noLocal, instanteAtual = { agora },
        escopo = CoroutineScope(Dispatchers.Default), filaDeAcoes = fila, contaAtual = { "conta-a" }, marcas = marcas,
    )

    private fun checkinFeitoAqui() = checkin().also {
        runBlocking { it.fazerCheckin().join() }
        assertEquals(StatusCheckin.MANUAL_PENDENTE, it.estado.value.status)
    }

    private fun montar(checkin: CheckinViewModel) {
        runBlocking { lista.carregar().join() }
        val codigo = ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = { _, _, _ -> Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:10:00Z", 20)) },
            medirDistancia = { 20 },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        compose.setContent {
            FrilaTheme {
                CompositionLocalProvider(LocalCriarValidacaoDoCodigo provides { codigo }) {
                    TelaMeusTurnos(viewModel = lista, criarCheckinViewModel = { checkin }, relogio = { agora })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun contar(texto: String) = compose.onAllNodesWithText(texto).fetchSemanticsNodes().size

    @Test
    fun `presenca confirmada depois do check-in deste aparelho tira o pendente, o campo do codigo e a nova chegada`() {
        val checkin = checkinFeitoAqui()
        montar(checkin)
        compose.onNodeWithText(TextosCheckin.CHECKIN_MANUAL_PENDENTE).performScrollTo().assertIsDisplayed()

        turnoNoServidor = turno("verificado", "codigo")
        runBlocking { lista.carregar().join() }

        compose.waitUntil(5_000) { contar(TextosCheckin.CHECKIN_MANUAL_PENDENTE) == 0 }
        compose.onNodeWithText(TextosCheckin.CHECKIN_VERIFICADO).performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO))
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }

    @Test
    fun `com o codigo da casa liberado, digitar o codigo e o caminho unico`() {
        val checkin = checkinFeitoAqui()
        montar(checkin)

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }

    @Test
    fun `sem o codigo liberado, registrar a chegada de novo aparece`() {
        codigoDisponivel = false
        val checkin = checkinFeitoAqui()
        montar(checkin)

        compose.onNodeWithText(TextosCheckin.BOTAO_NOVA_CHEGADA).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `check-out guardado e recusado por antes do inicio diz o motivo`() {
        val fila = FilaDeAcoes(null)
        val saida = AcaoPendente(TipoAcaoPendente.CHECKOUT, "conta-a", "2026-11-01T20:40:00Z", turnoId = "t1")
        fila.enfileirar(saida)
        fila.recusar(saida, CodigoErroAPI.FORA_DA_JANELA, antesDoInicio = true)
        montar(checkin(fila))

        compose.onNodeWithText(TextosDaFilaDePresenca.CHECKOUT_RECUSADO_ANTES_DO_INICIO).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CHECKOUT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `app reaberto com o codigo ja liberado nao volta a oferecer a chegada de novo`() {
        checkinFeitoAqui()
        montar(checkin())

        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }

    @Test
    fun `check-in enviado pela fila tambem guarda o codigo liberado`() {
        val fila = FilaDeAcoes(null)
        val entrada = AcaoPendente(TipoAcaoPendente.CHECKIN, "conta-a", "2026-11-01T21:05:00Z", turnoId = "t1", distanciaMetros = 20)
        fila.enfileirar(entrada)
        val checkin = checkin(fila)
        assertEquals(StatusCheckin.NA_FILA, checkin.estado.value.status)
        montar(checkin)

        runBlocking { enviarCheckinDaFila(servico, marcas, entrada) { agora } }
        fila.remover(entrada.id)

        compose.waitUntil(5_000) { checkin.estado.value.status == StatusCheckin.MANUAL_PENDENTE }
        compose.onNodeWithText(TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO).performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(TextosCheckin.BOTAO_NOVA_CHEGADA))
    }
}
