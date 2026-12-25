package br.com.frila.feature.vagas.painel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.height
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Minhas vagas com o aparelho deitado: os botões ancorados não podem tomar o lugar da lista quando a letra é grande. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w914dp-h411dp-land")
class MinhasVagasDeitadoTest {

    @get:Rule
    val rule = createComposeRule()

    private var publicou = 0

    private fun abrir() {
        val vaga = VagaNoPainelDto(
            vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000),
            modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
            posicoes = listOf(PosicaoNoPainelDto(id = "p1", estado = "confirmada", emAtraso = false)),
        )
        val vm = MinhasVagasViewModel(
            estabelecimentoId = "est-1",
            buscarPainel = { _, _, _ -> Result.success(PainelDto("est-1", listOf(vaga), emptyList())) },
            relogio = { Instant.parse("2026-11-10T15:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        ).also { it.carregar() }
        rule.setContent {
            FrilaTheme {
                TelaMinhasVagas(
                    viewModel = vm, aoVoltar = null, aoVerCandidatos = { _, _, _ -> },
                    aoPublicarVaga = { publicou++ }, aoPublicarEscala = {}, aoCancelarVaga = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun alturaDaLista() = rule.onNodeWithContentDescription(TextosMinhasVagas.LISTA).getUnclippedBoundsInRoot().height
    private fun alturaDaTela() = rule.onRoot().getUnclippedBoundsInRoot().height

    @Test
    @Config(fontScale = 2f)
    fun `com a letra grande a lista fica com a tela toda e os botoes vem no fim dela`() {
        abrir()

        assertEquals(alturaDaTela(), alturaDaLista())
        rule.onNodeWithContentDescription(TextosMinhasVagas.LISTA).assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText(TextosMinhasVagas.PUBLICAR_VAGA))
        rule.onNodeWithText(TextosMinhasVagas.PUBLICAR_VAGA).performClick()
        assertEquals(1, publicou)
    }

    @Test
    fun `com a letra normal os botoes seguem ancorados`() {
        abrir()

        rule.onNodeWithText(TextosMinhasVagas.PUBLICAR_VAGA).assertIsDisplayed()
        assertTrue(alturaDaLista() < alturaDaTela())
    }
}
