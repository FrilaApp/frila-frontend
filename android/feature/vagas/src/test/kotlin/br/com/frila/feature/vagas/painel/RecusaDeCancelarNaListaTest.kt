package br.com.frila.feature.vagas.painel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O cancelamento da vaga guardado sem internet e recusado depois aparece no cartão, com a tela de cancelar já fechada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class RecusaDeCancelarNaListaTest {

    @get:Rule
    val rule = createComposeRule()

    private val agora = Instant.parse("2026-11-10T15:00:00Z")
    private val escopo = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val fila = FilaDeAcoes(null)
    private var conta: String? = "conta"
    private val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_VAGA, "conta", agora.toString(), alvoId = "v1", motivo = "Imprevisto")

    @After
    fun encerrar() = escopo.cancel()

    private var leituras = 0
    private var semRede = false

    private fun viewModel() = MinhasVagasViewModel(
        estabelecimentoId = "est-1",
        buscarPainel = { _, _, _ ->
            leituras++
            if (semRede) throw java.io.IOException("sem rede")
            Result.success(
                PainelDto(
                    estabelecimentoId = "est-1",
                    checkinsPendentes = emptyList(),
                    vagas = listOf(
                        VagaNoPainelDto(
                            vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000),
                            modo = "primeiro", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
                            posicoes = listOf(PosicaoNoPainelDto(id = "p1", estado = "confirmada", emAtraso = false)),
                        ),
                    ),
                ),
            )
        },
        relogio = { agora },
        escopo = escopo,
        filaDeAcoes = fila,
        contaAtual = { conta },
    )

    private fun abrir(vm: MinhasVagasViewModel) {
        rule.setContent {
            FrilaTheme {
                TelaMinhasVagas(viewModel = vm, aoVoltar = null, aoVerCandidatos = { _, _, _ -> }, aoPublicarVaga = {}, aoCancelarVaga = {})
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `a recusa por presenca confirmada aparece no cartao e o cancelar some`() {
        val vm = viewModel()
        abrir(vm)
        fila.enfileirar(acao)
        rule.waitForIdle()
        rule.onAllNodesWithTag("recusa-de-cancelar-v1").assertCountEquals(0)

        fila.recusar(acao, CodigoErroAPI.POSICAO_NAO_CANCELAVEL, presencaConfirmada = true)
        rule.waitForIdle()

        rule.onNodeWithTag("recusa-de-cancelar-v1").assertIsDisplayed()
        rule.onNodeWithText(TextosCancelarVaga.PRESENCA_CONFIRMADA, useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Cancelar a vaga de Garçom").assertCountEquals(0)
    }

    @Test
    fun `cada recusa tem o seu texto e so a que permite tentar de novo mantem o cancelar`() {
        val vm = viewModel()
        abrir(vm)
        for ((codigo, texto, botoes) in listOf(
            Triple(CodigoErroAPI.VAGA_ENCERRADA, TextosCancelarVaga.VAGA_JA_FECHADA, 0),
            Triple(CodigoErroAPI.SEM_PERMISSAO, TextosCancelarVaga.RECUSADA, 1),
        )) {
            fila.limpar()
            fila.enfileirar(acao)
            fila.recusar(acao, codigo)
            rule.waitForIdle()

            rule.onNodeWithText(texto, useUnmergedTree = true).assertIsDisplayed()
            rule.onAllNodesWithContentDescription("Cancelar a vaga de Garçom").assertCountEquals(botoes)
        }
    }

    @Test
    fun `dispensar fecha o aviso sem devolver a acao aos reenvios`() {
        val vm = viewModel()
        abrir(vm)
        fila.enfileirar(acao)
        fila.recusar(acao, CodigoErroAPI.SEM_PERMISSAO)
        rule.waitForIdle()
        rule.onNodeWithTag("recusa-de-cancelar-v1").assertIsDisplayed()

        vm.dispensarRecusaDeCancelar("v1")
        rule.waitForIdle()

        rule.onAllNodesWithTag("recusa-de-cancelar-v1").assertCountEquals(0)
        assertTrue(fila.pendentes().isEmpty())
        assertEquals(1, fila.recusadas(incluirReconhecidas = true).size)
    }

    @Test
    fun `fechar o aviso da recusa sem volta nao devolve o cancelar, nem com a releitura falhando`() {
        val vm = viewModel()
        abrir(vm)
        val antes = leituras
        fila.enfileirar(acao)
        semRede = true
        fila.recusar(acao, CodigoErroAPI.POSICAO_NAO_CANCELAVEL, presencaConfirmada = true)
        rule.waitForIdle()
        assertEquals("a recusa relê a lista", antes + 1, leituras)

        vm.dispensarRecusaDeCancelar("v1")
        rule.waitForIdle()

        rule.onAllNodesWithTag("recusa-de-cancelar-v1").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Cancelar a vaga de Garçom").assertCountEquals(0)
        assertEquals("fechar o aviso não lê de novo", antes + 1, leituras)
    }

    @Test
    fun `a recusa de outra conta nao aparece`() {
        conta = "outra"
        fila.enfileirar(acao)
        fila.recusar(acao, CodigoErroAPI.SEM_PERMISSAO)

        val vm = viewModel()

        assertTrue(vm.estado.value.recusasDeCancelar.isEmpty())
    }

    @Test
    fun `a tela de cancelar uma vaga ja comecada so oferece fechar`() {
        rule.setContent {
            FrilaTheme {
                TelaCancelarVaga(
                    viewModel = CancelarVagaViewModel("v1", agora, cancelar = { _, _ -> error("não cancela") }, relogio = { agora }, escopo = escopo),
                    aoFechar = {},
                )
            }
        }

        rule.onNodeWithText(TextosCancelarVaga.VAGA_JA_FECHADA).assertIsDisplayed()
        rule.onNodeWithText(TextosCancelarVaga.FECHAR).assertIsDisplayed()
        rule.onAllNodesWithText(TextosCancelarVaga.CONFIRMAR).assertCountEquals(0)
        rule.onAllNodesWithText(MotivoDeCancelamentoDaVaga.PREENCHIDA_FORA.texto).assertCountEquals(0)
    }
}
