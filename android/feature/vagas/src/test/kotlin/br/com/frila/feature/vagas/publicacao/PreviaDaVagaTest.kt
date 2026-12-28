package br.com.frila.feature.vagas.publicacao

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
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
    private var recusa: Exception? = null
    private val resposta = CompletableDeferred<VagaPublicadaDto>()

    private val viewModel by lazy { novoViewModel() }

    private fun novoViewModel() = PublicarVagaViewModel(
        estabelecimento = EstabelecimentoDaVaga("e1", "CLS 408, Bloco B", "Asa Sul", CoordenadaDto(-15.8, -47.9), nome = "Casa de teste"),
        buscarFuncoes = { listOf(FuncaoDto("f1", "Garçom", "Salão")) },
        enviarVaga = { enviadas += it; recusa?.let { erro -> throw erro }; resposta.await() },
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
        rule.onNodeWithText("Casa de teste").assertIsDisplayed()
        rule.onNodeWithText("Posições abertas: 1 de 1").performScrollTo().assertIsDisplayed()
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

    @Test
    fun `o nome de quem recebe nao aparece, que so o confirmado o ve`() {
        preencher()
        montar()

        abrirPrevia()

        rule.onNodeWithText("Quem recebe: ${TextosPublicarVaga.PREVIA_QUEM_RECEBE}").performScrollTo().assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Lia", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `valor, horarios e virada do dia saem como o profissional le`() {
        preencher()
        viewModel.editarValor("140,50")
        viewModel.editarInicio(Instant.parse("2026-11-13T01:00:00Z"))
        viewModel.editarFim(Instant.parse("2026-11-13T07:00:00Z"))
        montar()

        abrirPrevia()

        rule.onNodeWithText(Dinheiro(14_050).formatado()).assertIsDisplayed()
        rule.onNodeWithText("Quinta-feira, 12 de novembro de 2026\ndas 22:00 às 04:00", substring = true).assertIsDisplayed()
        rule.onNodeWithText("6 h de turno", substring = true).assertIsDisplayed()
    }

    @Test
    fun `abrir a previa nao apaga a recusa do servidor`() {
        preencher()
        recusa = ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "observacoes", "x")
        montar()
        viewModel.publicar()
        rule.waitForIdle()

        abrirPrevia()

        assertEquals(ErroGlobalPublicacao.ANTI_CONTATO, viewModel.estado.value.erro)
        assertEquals(setOf(CampoPublicacao.OBSERVACOES), viewModel.estado.value.errosDeCampo.keys)
    }

    @Test
    fun `recriada a tela com o formulario perdido, a previa nao volta vazia`() {
        preencher()
        var atual by mutableStateOf(viewModel)
        val restauracao = StateRestorationTester(rule)
        restauracao.setContent { FrilaTheme(temaEscuro = false) { TelaPublicarVaga(atual, aoPublicar = {}, aoVoltar = {}) } }
        abrirPrevia()

        atual = novoViewModel()
        restauracao.emulateSavedInstanceStateRestore()

        assertEquals(0, conta(TextosPublicarVaga.PREVIA_EXPLICACAO))
        rule.onNodeWithText(TextosPublicarVaga.TITULO).assertExists()
    }

    @Test
    fun `a previa mostra o endereco e nao promete esconde-lo`() {
        preencher()
        montar()

        abrirPrevia()

        rule.onNodeWithText("CLS 408, Bloco B", substring = true).performScrollTo().assertIsDisplayed()
        listOf("CPF", "só a região", "escondid", "ocult").forEach { promessa ->
            assertEquals(promessa, 0, rule.onAllNodesWithText(promessa, substring = true, ignoreCase = true).fetchSemanticsNodes().size)
        }
    }
}
