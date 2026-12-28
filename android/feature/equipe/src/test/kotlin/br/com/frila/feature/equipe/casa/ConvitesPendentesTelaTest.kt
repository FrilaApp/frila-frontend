package br.com.frila.feature.equipe.casa

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.PapelMembro
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A parte dos convites pendentes na tela da equipe. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConvitesPendentesTelaTest {

    @get:Rule
    val rule = createComposeRule()

    private val convite = ConvitePendente(
        "conv-a", "a@exemplo.com", PapelMembro.OPERADOR, Instant.parse("2026-12-27T12:00:00Z"), Instant.parse("2027-01-03T12:00:00Z"),
    )

    private fun montar(estado: EstadoEquipeDaCasa, acoes: AcoesEquipeDaCasa = AcoesEquipeDaCasa()) = rule.setContent {
        FrilaTheme(temaEscuro = false) { ConteudoEquipeDaCasa(estado, "Casa de teste", acoes) }
    }

    private fun estado(convites: ConvitesDaEquipe, aConfirmar: ConvitePendente? = null) = EstadoEquipeDaCasa(
        papel = PapelMembro.ADMINISTRADOR, lista = ListaDaEquipe.Conteudo(emptyList()), convites = convites, conviteACancelar = aConfirmar,
    )

    private fun conta(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    @Test
    fun `oculto, a tela e a de antes`() {
        montar(estado(ConvitesDaEquipe.Oculto))

        assertEquals(0, conta(TextosEquipeDaCasa.CONVITES_PENDENTES))
        assertEquals(0, conta(TextosEquipeDaCasa.CANCELAR_CONVITE))
    }

    @Test
    fun `o pendente mostra e-mail, papel, datas e o cancelar, que pede o convite tocado`() {
        val pedidos = mutableListOf<String>()
        montar(estado(ConvitesDaEquipe.Conteudo(listOf(convite))), AcoesEquipeDaCasa(aoPedirCancelamento = { pedidos += it.conviteId }))

        rule.onNodeWithText("a@exemplo.com").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Criado em 27/12 às 09:00").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Vale até 03/01 às 09:00").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Cancelar convite de a@exemplo.com").performScrollTo().performClick()

        assertEquals(listOf("conv-a"), pedidos)
    }

    @Test
    fun `a confirmacao diz o que acontece e separa voltar de cancelar`() {
        var confirmou = 0
        var voltou = 0
        montar(
            estado(ConvitesDaEquipe.Conteudo(listOf(convite)), aConfirmar = convite),
            AcoesEquipeDaCasa(aoConfirmarCancelamento = { confirmou++ }, aoDesistirDoCancelamento = { voltou++ }),
        )

        rule.onNodeWithText("O link do convite de a@exemplo.com deixará de valer.").assertIsDisplayed()
        rule.onNodeWithText(TextosEquipeDaCasa.VOLTAR_DO_CANCELAMENTO).performClick()
        assertEquals(0, confirmou)
        assertEquals(1, voltou)
    }

    @Test
    fun `lista desatualizada diz isso, oferece consultar de novo e nao deixa cancelar`() {
        var releu = 0
        montar(estado(ConvitesDaEquipe.Conteudo(listOf(convite), desatualizada = true)), AcoesEquipeDaCasa(aoRelerConvites = { releu++ }))

        rule.onNodeWithText(TextosEquipeDaCasa.CONVITES_DESATUALIZADOS).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Cancelar convite de a@exemplo.com").assertIsNotEnabled()
        rule.onNodeWithText(TextosEquipeDaCasa.TENTAR_NOVAMENTE).performScrollTo().performClick()

        assertEquals(1, releu)
    }

    @Test
    fun `lista vazia e desatualizada nao afirma que nao ha convites`() {
        montar(estado(ConvitesDaEquipe.Conteudo(emptyList(), desatualizada = true)))

        rule.onNodeWithText(TextosEquipeDaCasa.CONVITES_DESATUALIZADOS).performScrollTo().assertIsDisplayed()
        assertEquals(0, conta(TextosEquipeDaCasa.SEM_CONVITES))
    }

    @Test
    fun `sem convites, diz que nao ha`() {
        montar(estado(ConvitesDaEquipe.Conteudo(emptyList())))

        rule.onNodeWithText(TextosEquipeDaCasa.SEM_CONVITES).performScrollTo().assertIsDisplayed()
    }
}
