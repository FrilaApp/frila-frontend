package br.com.frila.feature.turnos.pagamento

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDoProfissional
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** As telas do pagamento de ponta a ponta com o servidor falso: a entrada, as duas folhas e o que cada lado pode ver. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class TelasDoPagamentoTest {

    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun contar(texto: String) = rule.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().size

    private fun montar(fonte: FonteDoPagamento?, lado: LadoDoPagamento) {
        rule.setContent {
            FrilaTheme { CompositionLocalProvider(LocalFonteDoPagamento provides fonte) { EntradaDoPagamento("t1", lado) } }
        }
        rule.waitForIdle()
    }

    private fun abrir() {
        rule.onNodeWithTag("abrir-pagamento").performClick()
        rule.waitForIdle()
    }

    private fun voltarAoApp() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    @Test
    fun `desligada por padrao, a entrada nao desenha nada`() {
        rule.setContent { FrilaTheme { EntradaDoPagamento("t1", LadoDoPagamento.CASA) } }
        rule.waitForIdle()
        assertEquals(0, contar(TextosDoPagamento.TITULO))
    }

    @Test
    fun `sem pagamento nao ha linha, ela aparece na volta e uma falha nao a esconde`() {
        val fonte = FonteDeTeste()
        montar(fonte, LadoDoPagamento.CASA)
        assertEquals(0, contar(TextosDoPagamento.TITULO))
        fonte.casa = { casa("devolvido") }
        voltarAoApp()
        rule.onNodeWithTag("abrir-pagamento").assertIsDisplayed()
        fonte.casa = { throw IOException("sem rede") }
        voltarAoApp()
        rule.onNodeWithTag("abrir-pagamento").assertIsDisplayed()
        fonte.casa = { null }
        voltarAoApp()
        assertEquals(0, contar(TextosDoPagamento.TITULO))
    }

    @Test
    fun `casa copia o pix, paga fora do app e ve a confirmacao na volta`() {
        val fonte = FonteDeTeste(casa = { casa("aguardando_pagamento", pixPor = 900) })
        montar(fonte, LadoDoPagamento.CASA)
        abrir()
        for (texto in listOf("Aguardando pagamento", "Diária", "Taxa do Frila", "Total", "Vence em 22/12/2026 às 09:15")) {
            rule.onNodeWithText(texto).assertExists()
        }
        rule.onNodeWithText(TextosDoPagamento.COPIAR_PIX).performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
        val area = rule.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(CODIGO_DE_TESTE, area.primaryClip?.getItemAt(0)?.text.toString())
        assertEquals("android.content.extra.IS_SENSITIVE", ClipDescription.EXTRA_IS_SENSITIVE)
        assertTrue(area.primaryClip!!.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals(1, contar(TextosDoPagamento.PIX_COPIADO))
        assertEquals("o código não aparece na tela", 0, contar(CODIGO_DE_TESTE))

        fonte.casa = { casa("pago", em = 60) }
        voltarAoApp()
        rule.onNodeWithText("Pagamento confirmado").assertExists()
        assertEquals(0, contar(TextosDoPagamento.COPIAR_PIX))
    }

    @Test
    fun `pix no zero bloqueia copiar e nao se apresenta como vencido`() {
        montar(FonteDeTeste(casa = { casa("aguardando_pagamento", pixPor = 0) }), LadoDoPagamento.CASA)
        abrir()
        rule.onNodeWithText(TextosDoPagamento.COPIAR_PIX).assertIsNotEnabled()
        assertEquals(1, contar(TextosDoPagamento.PIX_NO_ZERO))
        assertEquals(0, contar("Pix vencido"))
    }

    @Test
    fun `falha na primeira leitura oferece tentar de novo, e depois avisa que pode estar desatualizado`() {
        var caiu = false
        val fonte = FonteDeTeste(casa = { if (caiu) throw IOException("sem rede") else casa("pago") })
        montar(fonte, LadoDoPagamento.CASA)
        caiu = true
        abrir()
        assertEquals(1, contar(TextosDoPagamento.FALHOU))
        assertEquals(0, contar("Pagamento confirmado"))
        caiu = false
        rule.onNodeWithText("Tentar novamente").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Pagamento confirmado").assertExists()
        caiu = true
        rule.onNodeWithText(TextosDoPagamento.ATUALIZAR).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("pagamento-desatualizado").assertExists()
        rule.onNodeWithText("Pagamento confirmado").assertExists()
        assertEquals(1, contar("Última leitura: "))
    }

    @Test
    fun `estado desconhecido mostra a mensagem neutra, sem valores`() {
        montar(FonteDeTeste(casa = { casa("em_analise") }), LadoDoPagamento.CASA)
        abrir()
        rule.onNodeWithTag("pagamento-neutro").assertExists()
        assertEquals(0, contar("R$"))
    }

    @Test
    fun `profissional ve o valor dele e nada do que e da casa`() {
        val fonte = FonteDeTeste(profissional = { RespostaDoPagamentoDoProfissional("confirmado_retido", 20_000, INICIO) })
        montar(fonte, LadoDoPagamento.PROFISSIONAL)
        abrir()
        rule.onNodeWithText("Confirmado e retido").assertExists()
        rule.onNodeWithText("Seu valor").assertExists()
        for (daCasa in listOf("Taxa", "Total", "Diária", "Pix")) assertEquals(daCasa, 0, contar(daCasa))
    }

    @Test
    fun `cada estado tem texto proprio, e so a devolucao concluida mostra o valor devolvido`() {
        val daCasa = EstadoDoPagamentoDaCasa.entries.map { estado ->
            val pix = 900.takeIf { estado == EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO }
            PagamentoDaCasa.de(casa(estado.codigo, pixPor = pix, devolvido = 21_000))!!
        }
        val doProfissional = EstadoDoPagamentoDoProfissional.entries.map {
            PagamentoDoProfissional.de(RespostaDoPagamentoDoProfissional(it.codigo, 20_000, INICIO))!!
        }
        rule.setContent {
            FrilaTheme {
                Column {
                    Text("inicio")
                    daCasa.forEach { PagamentoDaCasaNaTela(it, EstadoDoPix(segundos = 900)) {} }
                    doProfissional.forEach { PagamentoDoProfissionalNaTela(it) }
                }
            }
        }
        val textos = daCasa.map { TextosDoPagamento.situacao(it.estado) } + doProfissional.map { TextosDoPagamento.situacao(it.estado) }
        assertEquals(textos.size, textos.map { it.selo }.toSet().size)
        assertEquals(textos.size, textos.map { it.explicacao }.toSet().size)
        for (texto in textos) assertEquals(texto.explicacao, 1, contar(texto.explicacao))
        assertEquals(1, contar(TextosDoPagamento.VALOR_DEVOLVIDO))
        assertEquals(1, contar("210,00"))
    }
}
