package br.com.frila.feature.turnos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.MotivoCancelamento
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A tela de desistir do turno: o efeito (RN12), quem lê o motivo, a lista e o detalhe. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaCancelarTurnoTest {

    @get:Rule
    val compose = createComposeRule()

    private var tela by mutableStateOf(estado(contaComoFalta = true))
    private val chamadas = mutableListOf<String>()

    private fun montar(inicial: EstadoCancelamentoTurno, comLinks: Boolean = true) {
        tela = inicial
        compose.setContent {
            FrilaTheme {
                TelaCancelarTurno(
                    estado = tela,
                    aoSelecionarMotivo = { tela = tela.copy(motivoSelecionado = it) },
                    aoAtualizarDetalhes = { tela = tela.copy(detalhes = it) },
                    aoConfirmar = { chamadas += "confirmar" },
                    aoVoltar = { chamadas += "voltar" },
                    aoDenunciar = if (comLinks) ({ chamadas += "denunciar" }) else null,
                    aoPedirAjuda = if (comLinks) ({ chamadas += "ajuda" }) else null,
                )
            }
        }
    }

    @Test
    fun `diz o efeito, quem le o motivo antes da lista e o aviso de saude junto do campo`() {
        montar(estado(contaComoFalta = true))
        compose.onNodeWithText("Faltam menos de 24 horas. Este cancelamento conta como falta na sua taxa de comparecimento.").assertExists()
        val quemLe = compose.onNodeWithText(
            "A casa vê o motivo que você escolher e o que você escrever. Se for assédio, ameaça ou medo, escolha \"Imprevisto pessoal\", " +
                "não escreva detalhes e conte o caso em Denunciar.",
        )
        val lista = compose.onNodeWithText("Imprevisto pessoal")
        assertTrue(quemLe.getUnclippedBoundsInRoot().bottom <= lista.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Não escreva dados de saúde.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Problema de saúde").assertDoesNotExist()

        tela = estado(contaComoFalta = false)
        compose.onNodeWithText("Este cancelamento não afeta sua taxa de comparecimento.").assertExists()
    }

    @Test
    fun `so confirma com motivo, e outro motivo pede o detalhe`() {
        montar(estado(contaComoFalta = true))
        val confirmar = compose.onNodeWithText("Confirmar cancelamento").assertIsNotEnabled().assertHeightIsAtLeast(48.dp)

        compose.onNodeWithText("Outro motivo").performScrollTo().performClick()
        confirmar.assertIsNotEnabled()
        compose.onNodeWithText("Descreva o motivo (pelo menos 3 caracteres)").performScrollTo().performTextInput("mudei de cidade")
        confirmar.assertIsEnabled()

        compose.onNodeWithText("Imprevisto pessoal").performScrollTo().performClick()
        confirmar.assertIsEnabled().performClick()
        compose.onNodeWithText("Voltar").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("confirmar", "voltar"), chamadas)
    }

    @Test
    fun `denunciar esta a mao, e some sem quem o atenda`() {
        montar(estado(contaComoFalta = true))
        compose.onNodeWithText("Denunciar").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("denunciar"), chamadas)
    }

    @Test
    fun `a recusa por presenca confirmada traz o botao de ajuda que ela cita`() {
        montar(estado(contaComoFalta = true, mensagemErro = CANCELAMENTO_RECUSADO))
        compose.onNodeWithText(CANCELAMENTO_RECUSADO).assertExists()
        compose.onNodeWithText("Pedir ajuda com o turno").assertDoesNotExist()

        tela = estado(contaComoFalta = true, mensagemErro = CANCELAMENTO_PRESENCA_CONFIRMADA).copy(semVolta = true)
        compose.onNodeWithText(CANCELAMENTO_PRESENCA_CONFIRMADA).assertExists()
        // Sem volta: nem a frase da falta, nem os motivos, nem o botão de confirmar ficam ao lado da recusa.
        for (texto in listOf(TextosCancelarTurno.COM_FALTA, TextosCancelarTurno.MOTIVO_TITULO, TextosCancelarTurno.CONFIRMAR)) {
            compose.onNodeWithText(texto).assertDoesNotExist()
        }
        compose.onNodeWithText("Denunciar").assertExists()
        compose.onNodeWithText("Pedir ajuda com o turno").performClick()
        assertEquals(listOf("ajuda"), chamadas)
    }

    @Test
    fun `enviando, nada se toca`() {
        montar(estado(contaComoFalta = true, enviando = true).copy(motivoSelecionado = MotivoCancelamento.IMPREVISTO_PESSOAL))
        compose.onNodeWithText("Cancelando…").assertIsNotEnabled()
        compose.onNodeWithText("Voltar").assertIsNotEnabled()
        compose.onNodeWithText("Imprevisto pessoal").assertIsNotEnabled()
    }

    private fun estado(
        contaComoFalta: Boolean,
        enviando: Boolean = false,
        mensagemErro: String? = null,
    ) = EstadoCancelamentoTurno(
        turno = ItemTurno(
            turnoId = "t1",
            posicaoId = "p1",
            inicio = Instant.parse("2026-11-01T21:00:00Z"),
            funcaoNome = "Garçom",
            estabelecimentoNome = "Bar do Zé",
            dataHorarioFormatado = "01/11 18:00",
            valorFormatado = "R$ 160,00",
            estado = "confirmada",
        ),
        contaComoFalta = contaComoFalta,
        enviando = enviando,
        mensagemErro = mensagemErro,
    )
}
