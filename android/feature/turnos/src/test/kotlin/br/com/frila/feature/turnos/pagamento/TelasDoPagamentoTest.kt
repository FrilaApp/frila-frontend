package br.com.frila.feature.turnos.pagamento

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals("no zero não há botão", 0, contar(TextosDoPagamento.COPIAR_PIX))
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
        montar(FonteDeTeste(casa = { casa("revisao_manual") }), LadoDoPagamento.CASA)
        abrir()
        rule.onNodeWithTag("pagamento-neutro").assertExists()
        assertEquals(0, contar("R$"))
    }

    @Test
    fun `profissional ve o valor dele e nada do que e da casa`() {
        val fonte = FonteDeTeste(profissional = { dele("confirmado_retido") })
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
            PagamentoDaCasa.de(casa(estado.codigo, pixPor = pix, devolvido = 21_000, posicao = "t1"))!!
        }
        val doProfissional = EstadoDoPagamentoDoProfissional.entries.map {
            PagamentoDoProfissional.de(dele(it.codigo, posicao = "t1"))!!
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
        val textos = daCasa.map { TextosDoPagamento.situacao(it, prazoEncerrado = false) } +
            doProfissional.map { TextosDoPagamento.situacao(it) }
        // Os selos repetem entre os lados (em análise, devolução em andamento); dentro de cada lado, não.
        assertEquals(daCasa.size, textos.take(daCasa.size).map { it.selo }.toSet().size)
        assertEquals(doProfissional.size, textos.drop(daCasa.size).map { it.selo }.toSet().size)
        assertEquals(textos.size, textos.map { it.explicacao }.toSet().size)
        for (texto in textos) assertEquals(texto.explicacao, 1, contar(texto.explicacao))
        assertEquals(1, contar(TextosDoPagamento.VALOR_DEVOLVIDO))
        assertEquals("o devolvido na linha e o em parte na explicação", 2, contar("210,00"))
    }

    @Test
    fun `os textos decididos pela CPO aparecem como foram escritos`() {
        fun daCasa(estado: String) = TextosDoPagamento
            .situacao(PagamentoDaCasa.de(casa(estado, devolvido = 10_000, posicao = "p1"))!!, prazoEncerrado = false)
            .let { it.selo to it.explicacao }
        fun doOutroLado(estado: String, confirmado: Boolean = true) = TextosDoPagamento
            .situacao(PagamentoDoProfissional.de(dele(estado, confirmado, posicao = "p1"))!!)
            .let { it.selo to it.explicacao }
        assertEquals("Gerando o Pix" to "Isso leva alguns segundos.", daCasa("gerando_pix"))
        assertEquals("Pagamento em análise" to "Estamos conferindo este pagamento. Não pague de novo.", daCasa("em_analise"))
        assertEquals(
            "Devolução não concluída" to "Estamos verificando. Você não precisa pagar nem pedir de novo.",
            daCasa("devolucao_nao_concluida"),
        )
        assertEquals("Devolvido em parte", daCasa("devolvido_em_parte").first)
        assertEquals("${Dinheiro(10_000).formatado()} voltaram para a Casa.", daCasa("devolvido_em_parte").second)
        assertEquals("Pagamento em análise" to "Estamos conferindo o pagamento da Casa.", doOutroLado("em_analise"))
        assertEquals(
            "Estamos conferindo o pagamento da Casa. O turno ainda não está confirmado.",
            doOutroLado("em_analise", confirmado = false).second,
        )
        assertTrue(doOutroLado("aguardando_casa", confirmado = false).second.endsWith(" O turno ainda não está confirmado."))
        assertFalse(TextosDoPagamento.TURNO_NAO_CONFIRMADO in doOutroLado("aguardando_casa").second)
        assertFalse(TextosDoPagamento.TURNO_NAO_CONFIRMADO in doOutroLado("cancelado", confirmado = false).second)
        assertEquals("Devolução em andamento" to "O valor está voltando para a Casa.", doOutroLado("devolucao_em_andamento"))
    }

    @Test
    fun `na tolerancia a casa continua aguardando, sem pix e sem mandar copiar, com o aviso do outro pagamento`() {
        montar(FonteDeTeste(casa = { casa("aguardando_pagamento").copy(outroPagamentoEmAnalise = true) }), LadoDoPagamento.CASA)
        abrir()
        rule.onNodeWithText("Aguardando pagamento").assertExists()
        rule.onNodeWithText(TextosDoPagamento.PRAZO_DO_PIX_ENCERRADO).assertExists()
        rule.onNodeWithTag("outro-pagamento-em-analise").assertExists()
        assertEquals(0, contar(TextosDoPagamento.COPIAR_PIX))
    }

    private fun comOutro(estado: String, pixPor: Int? = null) =
        casa(estado, pixPor = pixPor, devolvido = 10_000).copy(outroPagamentoEmAnalise = true)

    private fun abrirComOutro(estado: String, pixPor: Int? = null) {
        montar(FonteDeTeste(casa = { comOutro(estado, pixPor) }), LadoDoPagamento.CASA)
        abrir()
    }

    @Test
    fun `outro pagamento com pix a pagar diz que so este pix confirma`() {
        abrirComOutro("aguardando_pagamento", pixPor = 900)
        assertEquals(1, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
        assertEquals(0, contar("Outro pagamento desta vaga está em análise. Não pague de novo."))
    }

    @Test
    fun `outro pagamento em outro estado manda nao pagar de novo`() {
        abrirComOutro("pago")
        assertEquals(1, contar("Outro pagamento desta vaga está em análise. Não pague de novo."))
        assertEquals(0, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
        // Todos os outros estados passam pela mesma escolha, mesmo que um Pix sobre no contador.
        for (estado in EstadoDoPagamentoDaCasa.entries - EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO) {
            val atual = PagamentoDaCasa.de(comOutro(estado.codigo).copy(posicaoId = "p1"))!!
            assertEquals(estado.codigo, "Outro pagamento desta vaga está em análise. Não pague de novo.", TextosDoPagamento.outroEmAnalise(atual, prazoEncerrado = false))
        }
    }

    @Test
    fun `outro pagamento na tolerancia manda nao pagar de novo`() {
        abrirComOutro("aguardando_pagamento")
        assertEquals(1, contar("Outro pagamento desta vaga está em análise. Não pague de novo."))
        assertEquals(0, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
    }

    @Test
    fun `outro pagamento com o prazo zerado no aparelho troca a frase`() {
        abrirComOutro("aguardando_pagamento", pixPor = 0)
        assertEquals(1, contar("Outro pagamento desta vaga está em análise. Não pague de novo."))
        assertEquals(0, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
    }

    @Test
    fun `o prazo que acaba com a tela aberta troca a frase`() {
        val atual = PagamentoDaCasa.de(comOutro("aguardando_pagamento", pixPor = 10).copy(posicaoId = "p1"))!!
        var pix by mutableStateOf(EstadoDoPix(segundos = 1))
        rule.setContent { FrilaTheme { Column { PagamentoDaCasaNaTela(atual, pix) {} } } }
        assertEquals(1, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
        pix = EstadoDoPix(segundos = 0)
        rule.waitForIdle()
        assertEquals(1, contar("Outro pagamento desta vaga está em análise. Não pague de novo."))
        assertEquals(0, contar("Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."))
    }

    @Test
    fun `outro pagamento nao aparece para o profissional em estado nenhum`() {
        rule.setContent {
            FrilaTheme {
                Column {
                    EstadoDoPagamentoDoProfissional.entries.forEach {
                        PagamentoDoProfissionalNaTela(PagamentoDoProfissional.de(dele(it.codigo, posicao = "p1"))!!)
                    }
                }
            }
        }
        assertEquals(0, contar("Outro pagamento"))
        assertEquals(0, contar("pagamento anterior"))
    }

    @Test
    fun `duas posicoes em estados diferentes, cada linha diz de quem e`() {
        val respostas = ArrayDeque(
            listOf(casa("pago").copy(favorecidoNome = "Ana"), casa("em_analise").copy(favorecidoNome = "Bia")),
        )
        val fonte = FonteDeTeste(casa = { respostas.removeFirst() })
        rule.setContent {
            FrilaTheme {
                CompositionLocalProvider(LocalFonteDoPagamento provides fonte) {
                    val memoria = lembrarMemoriaDoPagamento()
                    Column {
                        EntradaDoPagamento("p1", LadoDoPagamento.CASA, memoria = memoria, identificar = true)
                        EntradaDoPagamento("p2", LadoDoPagamento.CASA, memoria = memoria, identificar = true, nomeNaVaga = "Bia da vaga")
                    }
                }
            }
        }
        rule.waitForIdle()
        val linhas = rule.onAllNodesWithTag("abrir-pagamento")
        // O nó é um só por linha: título e nome são lidos juntos pelo leitor de tela.
        linhas[0].assertTextContains(TextosDoPagamento.TITULO).assertTextContains("Ana")
        linhas[1].assertTextContains(TextosDoPagamento.TITULO).assertTextContains("Bia da vaga")
    }

    @Test
    fun `antes do turno, a candidatura so mostra a linha depois de haver cobranca`() {
        val fonte = FonteDeTeste(profissional = { dele("aguardando_casa", confirmado = false) })
        rule.setContent {
            FrilaTheme { CompositionLocalProvider(LocalFonteDoPagamento provides fonte) { PagamentoDaCandidatura("c1") } }
        }
        rule.waitForIdle()
        assertEquals(0, contar(TextosDoPagamento.TITULO))
        fonte.candidatura = { "p1" }
        voltarAoApp()
        abrir()
        rule.onNodeWithText("Aguardando o estabelecimento").assertExists()
        assertEquals(1, contar(TextosDoPagamento.TURNO_NAO_CONFIRMADO))
        assertEquals(listOf("c1", "c1", "p1"), fonte.pedidos)
    }
}
