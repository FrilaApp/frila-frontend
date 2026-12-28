package br.com.frila.feature.vagas.publicacao

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.VagaPublicadaDto
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A prévia da vaga antes de publicar: o que mostra, o que não envia, o que não se perde ao voltar e o toque repetido. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class PreviaDaVagaTest {

    @get:Rule
    val rule = createComposeRule()

    private val enviadas = mutableListOf<NovaVagaDto>()
    private val resposta = CompletableDeferred<VagaPublicadaDto>()

    private val viewModel = PublicarVagaViewModel(
        estabelecimento = EstabelecimentoDaVaga("e1", "CLS 408, Bloco B", "Asa Sul", CoordenadaDto(-15.8, -47.9)),
        buscarFuncoes = { listOf(FuncaoDto("f1", "Garçom", "Salão")) },
        enviarVaga = { enviadas += it; resposta.await() },
        relogio = { Instant.parse("2026-11-10T15:00:00Z") },
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun preencher() = viewModel.run {
        runBlocking { carregarFuncoes().join() }
        escolherFuncao("f1")
        editarValor("140")
        editarResponsavel("Lia")
        editarObservacoes("Trazer avental.")
    }

    private fun montar() = rule.setContent { FrilaTheme(temaEscuro = false) { TelaPublicarVaga(viewModel, aoPublicar = {}, aoVoltar = {}) } }

    private fun conta(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun abrirPrevia() = rule.onNodeWithText(TextosPublicarVaga.PREVIA).performClick()

    @Test
    fun `a previa mostra o que a casa escreveu e nao envia nada`() {
        preencher()
        montar()

        abrirPrevia()

        rule.onNodeWithText(TextosPublicarVaga.PREVIA_EXPLICACAO).assertIsDisplayed()
        rule.onNodeWithText("Garçom").assertIsDisplayed()
        rule.onNodeWithText("CLS 408, Bloco B, Asa Sul").assertIsDisplayed()
        rule.onNodeWithText("Quem recebe: Lia").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Observações: Trazer avental.").performScrollTo().assertIsDisplayed()
        assertEquals(0, enviadas.size)
    }

    @Test
    fun `voltar da previa nao perde o que foi escrito`() {
        preencher()
        montar()
        abrirPrevia()

        rule.onAllNodesWithText(TextosPublicarVaga.PREVIA_VOLTAR).let { botoes -> botoes[botoes.fetchSemanticsNodes().size - 1].performClick() }

        assertEquals(0, conta(TextosPublicarVaga.PREVIA_EXPLICACAO))
        rule.onNodeWithText("Lia").assertExists()
        assertEquals("140", viewModel.estado.value.valor)
        assertEquals("Lia", viewModel.estado.value.responsavelLocal)
        assertEquals("Trazer avental.", viewModel.estado.value.observacoes)
    }

    @Test
    fun `com campo faltando a previa nao abre e o campo e apontado`() {
        montar()

        abrirPrevia()

        assertEquals(0, conta(TextosPublicarVaga.PREVIA_EXPLICACAO))
        assertEquals(ErroGlobalPublicacao.CONFIRA_CAMPOS, viewModel.estado.value.erro)
        assertEquals(0, enviadas.size)
    }

    @Test
    fun `publicar pela previa fecha a previa, e o toque repetido nao publica duas vezes`() {
        preencher()
        montar()
        abrirPrevia()

        rule.onNodeWithText(TextosPublicarVaga.PUBLICAR).performClick()
        viewModel.publicar()
        rule.waitForIdle()

        assertEquals(0, conta(TextosPublicarVaga.PREVIA_EXPLICACAO))
        assertEquals(0, conta(TextosPublicarVaga.PREVIA))
        rule.onNodeWithText(TextosPublicarVaga.PUBLICANDO).assertExists()
        assertEquals(1, enviadas.size)
    }
}
