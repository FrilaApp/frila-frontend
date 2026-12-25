package br.com.frila.feature.suporte

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ItemBloqueioDto
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaBloqueiosTest {

    @get:Rule
    val rule = createComposeRule()

    private val ana = ItemBloqueioDto("profissional", "a1", "Ana Souza", "2026-11-10T12:00:00Z")
    private val bar = ItemBloqueioDto("estabelecimento", "b1", "Bar do Zé", "2026-11-09T12:00:00Z")

    private class Chamadas {
        var novamente = 0
        val desbloqueados = mutableListOf<String>()
        var voltou = 0
        var atualizou = 0
        var bloqueouDeNovo = 0
    }

    private fun montar(tela: EstadoTelaBloqueios, chamadas: Chamadas = Chamadas()): Chamadas {
        rule.setContent {
            FrilaTheme {
                ConteudoBloqueios(
                    tela = tela,
                    aoTentarNovamente = { chamadas.novamente++ },
                    aoDesbloquear = { chamadas.desbloqueados += it.nome },
                    aoVoltar = { chamadas.voltou++ },
                    aoAtualizar = { chamadas.atualizou++ },
                    aoBloquearDeNovo = { chamadas.bloqueouDeNovo++ },
                )
            }
        }
        return chamadas
    }

    private fun comItens(vararg itens: ItemBloqueioDto, ajuste: EstadoTelaBloqueios.() -> EstadoTelaBloqueios = { this }) =
        EstadoTelaBloqueios(estado = EstadoBloqueios.Conteudo(itens.toList())).ajuste()

    // CLD9Yg3e (item 228): puxar para atualizar, em qualquer estado da tela, como o `.refreshable` do iOS.
    @Test
    fun `puxar a lista para baixo pede a atualizacao`() {
        val c = montar(comItens(ana, bar))

        rule.onRoot().performTouchInput { swipeDown(startY = height * 0.15f, endY = height * 0.95f, durationMillis = 800) }
        rule.waitForIdle()

        assertEquals(1, c.atualizou)
    }

    @Test
    fun `na tela ligada ao ViewModel, puxar a lista le a lista de novo`() {
        var leituras = 0
        val vm = BloqueiosViewModel(
            listar = { leituras++; listOf(ana, bar) },
            desfazer = { _, _ -> error("o teste não desbloqueia") },
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        rule.setContent { FrilaTheme { TelaBloqueios(viewModel = vm, aoVoltar = {}) } }
        rule.waitUntil(5_000) { leituras == 1 }
        rule.onNodeWithText(ana.nome).assertIsDisplayed()

        rule.onRoot().performTouchInput { swipeDown(startY = height * 0.15f, endY = height * 0.95f, durationMillis = 800) }

        rule.waitUntil(5_000) { leituras == 2 }
        assertEquals(2, leituras)
    }

    @Test
    fun `puxar a lista vazia tambem pede a atualizacao`() {
        val c = montar(EstadoTelaBloqueios(estado = EstadoBloqueios.Vazio))

        rule.onRoot().performTouchInput { swipeDown(startY = height * 0.15f, endY = height * 0.95f, durationMillis = 800) }
        rule.waitForIdle()

        assertEquals(1, c.atualizou)
    }

    @Test
    fun `sem puxar, nenhuma atualizacao e pedida`() {
        val c = montar(comItens(ana, bar))

        rule.waitForIdle()

        assertEquals(0, c.atualizou)
    }

    @Test
    fun `com a lista sendo atualizada os botoes de desbloquear ficam desligados`() {
        montar(comItens(ana, bar) { copy(atualizando = true) })

        rule.onAllNodesWithText(TextosBloqueios.DESBLOQUEAR).assertCountEquals(2)
        rule.onAllNodesWithText(TextosBloqueios.DESBLOQUEAR)[0].assertIsNotEnabled()
        rule.onAllNodesWithText(TextosBloqueios.DESBLOQUEAR)[1].assertIsNotEnabled()
    }

    @Test
    fun `cabecalho tem titulo como heading, voltar com alvo minimo e sem paragrafo antigo na lista so com pessoas`() {
        val c = montar(comItens(ana))

        rule.onNodeWithText(TextosBloqueios.TITULO).assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onAllNodesWithText(TextosBloqueios.EXPLICACAO).assertCountEquals(0)
        rule.onAllNodesWithText(TextosBloqueios.EXPLICACAO_ESTABELECIMENTO).assertCountEquals(0)
        rule.onNodeWithContentDescription(TextosBloqueios.ROTULO_VOLTAR)
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        assertEquals(1, c.voltou)
    }

    @Test
    fun `lista mostra o nome e o tipo de cada bloqueio`() {
        montar(comItens(ana, bar))

        rule.onNodeWithText("Ana Souza").assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.TIPO_PROFISSIONAL).assertIsDisplayed()
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.TIPO_ESTABELECIMENTO).assertIsDisplayed()
    }

    @Test
    fun `desbloquear abre a confirmacao e so depois de confirmar chama o desbloqueio`() {
        val c = montar(comItens(ana, bar))

        rule.onNodeWithContentDescription("Desbloquear Ana Souza")
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()
        rule.onNodeWithText(TextosBloqueios.CONFIRMAR_DESBLOQUEIO).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.efeitoDesbloqueio("Ana Souza")).assertIsDisplayed()
        assertEquals(emptyList<String>(), c.desbloqueados)

        rule.onNode(hasText(TextosBloqueios.DESBLOQUEAR) and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf("Ana Souza"), c.desbloqueados)
    }

    @Test
    fun `cancelar a confirmacao nao desbloqueia`() {
        val c = montar(comItens(ana))

        rule.onNodeWithContentDescription("Desbloquear Ana Souza").performClick()
        rule.onNodeWithText(TextosBloqueios.CANCELAR).performClick()

        assertEquals(emptyList<String>(), c.desbloqueados)
        rule.onAllNodesWithText(TextosBloqueios.CONFIRMAR_DESBLOQUEIO).assertCountEquals(0)
    }

    @Test
    fun `com um desbloqueio em voo os botoes ficam desligados`() {
        montar(comItens(ana, bar) { copy(desbloqueando = "profissional:a1") })

        rule.onNodeWithContentDescription("Desbloquear Ana Souza").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").assertIsNotEnabled()
        rule.onNodeWithText(TextosBloqueios.DESBLOQUEANDO).assertIsDisplayed()
    }

    @Test
    fun `vazio mostra o titulo e a mensagem`() {
        montar(EstadoTelaBloqueios(estado = EstadoBloqueios.Vazio))

        rule.onNodeWithText(TextosBloqueios.VAZIO_TITULO).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.VAZIO_MENSAGEM).assertIsDisplayed()
    }

    @Test
    fun `erro e sem rede mostram a mensagem com tentar novamente`() {
        val c = montar(EstadoTelaBloqueios(estado = EstadoBloqueios.Erro(TextosBloqueios.ERRO_CARREGAR)))

        rule.onNodeWithText(TextosBloqueios.ERRO_CARREGAR).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.TENTAR_NOVAMENTE).assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()

        assertEquals(1, c.novamente)
    }

    @Test
    fun `a mensagem de erro de uma acao aparece sem tirar a lista`() {
        montar(comItens(ana) { copy(mensagemErro = TextosBloqueios.ERRO_DESBLOQUEAR) })

        rule.onNodeWithText(TextosBloqueios.ERRO_DESBLOQUEAR).assertIsDisplayed()
        rule.onNodeWithText("Ana Souza").assertIsDisplayed()
    }

    // ── T13 (profissional): alto da lista, confirmação com Manter bloqueio em destaque, recado e letra grande ───────

    @Test
    fun `com estabelecimento na lista, o alto mostra a explicacao de outros estabelecimentos`() {
        montar(comItens(bar))

        rule.onNodeWithText(
            "Se você bloqueou um estabelecimento, outros em que as mesmas pessoas estejam também podem aparecer aqui. Desbloquear um pode desbloquear os outros.",
        ).assertIsDisplayed()
    }

    @Test
    fun `com lista vazia, a explicacao de estabelecimentos nao aparece`() {
        montar(EstadoTelaBloqueios(estado = EstadoBloqueios.Vazio))

        rule.onAllNodesWithText(TextosBloqueios.EXPLICACAO_ESTABELECIMENTO).assertCountEquals(0)
        rule.onAllNodesWithText(TextosBloqueios.EXPLICACAO).assertCountEquals(0)
    }

    @Test
    fun `desbloquear estabelecimento mostra Manter bloqueio em destaque e Desbloquear discreto, e manter nao desbloqueia`() {
        val c = montar(comItens(bar))

        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performClick()

        rule.onNodeWithText(
            "Ao desbloquear Bar do Zé, vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. " +
                "Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. " +
                "Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio.",
        ).assertIsDisplayed()
        rule.onNode(hasText("Manter bloqueio") and androidx.compose.ui.test.hasTestTag("dialogo-destaque"))
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .assertIsDisplayed()
        rule.onNode(hasText("Desbloquear") and androidx.compose.ui.test.hasTestTag("dialogo-discreto") and hasAnyAncestor(isDialog()))
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .assertIsDisplayed()

        rule.onNodeWithTag("dialogo-destaque").performClick()
        assertEquals(emptyList<String>(), c.desbloqueados)
        rule.onAllNodesWithText(TextosBloqueios.CONFIRMAR_DESBLOQUEIO).assertCountEquals(0)
    }

    @Test
    fun `depois de desbloquear um estabelecimento ligado a outro, ambos somem, aparece o recado e Bloquear de novo volta a bloquear`() {
        val outro = ItemBloqueioDto("estabelecimento", "b2", "Bar da Esquina", "2026-11-08T12:00:00Z")
        var itensServidor = listOf(bar, outro)
        val bloqueiosChamados = mutableListOf<Pair<String, String>>()
        val vm = BloqueiosViewModel(
            listar = { itensServidor },
            desfazer = { t, id ->
                itensServidor = emptyList()
                BloqueioDto(t, id, "2026-11-10T12:00:00Z")
            },
            bloquear = { t, id ->
                bloqueiosChamados += t to id
                itensServidor = listOf(bar, outro)
                BloqueioDto(t, id, "2026-11-10T12:00:00Z")
            },
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        rule.setContent { FrilaTheme { TelaBloqueios(viewModel = vm, aoVoltar = {}) } }
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText("Bar da Esquina").assertIsDisplayed()

        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performClick()
        rule.onNode(hasText("Desbloquear") and hasAnyAncestor(isDialog())).performClick()

        rule.onNodeWithText(
            "Bar do Zé foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.",
        ).assertIsDisplayed()
        rule.onAllNodesWithText("Bar da Esquina").assertCountEquals(0)
        rule.onNodeWithText("Bloquear Bar do Zé de novo")
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        // 'Bloquear de novo' pede confirmação com o mesmo texto do bloqueio normal de estabelecimento.
        assertEquals(emptyList<Pair<String, String>>(), bloqueiosChamados)
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_TITULO).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_EFEITO_ESTABELECIMENTO).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_CONFIRMAR).performClick()

        assertEquals(listOf("estabelecimento" to "b1"), bloqueiosChamados)
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onNodeWithText("Bar da Esquina").assertIsDisplayed()
        rule.onAllNodesWithText("Bloquear Bar do Zé de novo").assertCountEquals(0)
    }

    @Test
    fun `se a releitura falhar apos desbloquear, a tela nao mostra o recado de desbloqueado`() {
        var leituras = 0
        val vm = BloqueiosViewModel(
            listar = {
                leituras++
                if (leituras == 1) listOf(bar) else throw IOException("sem rede")
            },
            desfazer = { t, id -> BloqueioDto(t, id, "2026-11-10T12:00:00Z") },
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        rule.setContent { FrilaTheme { TelaBloqueios(viewModel = vm, aoVoltar = {}) } }
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()

        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performClick()
        rule.onNode(hasText("Desbloquear") and hasAnyAncestor(isDialog())).performClick()

        rule.onNodeWithText(TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO).assertIsDisplayed()
        rule.onAllNodesWithText("foi desbloqueado", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Bloquear Bar do Zé de novo").assertCountEquals(0)
    }

    @Test
    @Config(sdk = [35], fontScale = 2f)
    fun `com letra grande, folha de desbloqueio e recado com Bloquear de novo ficam legiveis e acionaveis`() {
        val c = montar(
            EstadoTelaBloqueios(
                estado = EstadoBloqueios.Conteudo(listOf(bar)),
                desbloqueadoRecente = ItemBloqueioDto("estabelecimento", "b0", "Cantina Central", "2026-11-01T12:00:00Z"),
            ),
        )

        rule.onNodeWithText(TextosBloqueios.EXPLICACAO_ESTABELECIMENTO).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.recadoDesbloqueado("Cantina Central")).assertIsDisplayed()
        rule.onNodeWithText("Bloquear Cantina Central de novo")
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_CONFIRMAR).performClick()
        assertEquals(1, c.bloqueouDeNovo)

        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performScrollTo().performClick()
        rule.onNodeWithText(TextosBloqueios.efeitoDesbloqueioEstabelecimento("Bar do Zé"))
            .performScrollTo()
            .assertIsDisplayed()
        rule.onNode(hasText(TextosBloqueios.MANTER_BLOQUEIO) and androidx.compose.ui.test.hasTestTag("dialogo-destaque"))
            .performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .assertIsDisplayed()
        rule.onNode(hasText(TextosBloqueios.DESBLOQUEAR) and androidx.compose.ui.test.hasTestTag("dialogo-discreto") and hasAnyAncestor(isDialog()))
            .performScrollTo()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .assertIsDisplayed()
    }

    @Test
    fun `quando bloquear de novo volta sem confirmacao na lista, mostra o aviso e mantem o botao de bloquear de novo`() {
        var itensServidor = listOf(bar)
        val vm = BloqueiosViewModel(
            listar = { itensServidor },
            desfazer = { t, id ->
                itensServidor = emptyList()
                BloqueioDto(t, id, "2026-11-10T12:00:00Z")
            },
            bloquear = { t, id -> BloqueioDto(t, id, "2026-11-10T12:00:00Z") },
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        rule.setContent { FrilaTheme { TelaBloqueios(viewModel = vm, aoVoltar = {}) } }

        rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performClick()
        rule.onNode(hasText("Desbloquear") and hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("Bloquear Bar do Zé de novo").performClick()
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_CONFIRMAR).performClick()

        rule.onNodeWithText(TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.ATUALIZAR_A_LISTA).assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).assertIsDisplayed()
        rule.onNodeWithText(TextosBloqueios.recadoBloqueioEmDuvida("Bar do Zé")).assertIsDisplayed()
        rule.onNodeWithText("Bloquear Bar do Zé de novo").assertIsDisplayed()
        rule.onAllNodesWithText(TextosBloqueios.VAZIO_TITULO).assertCountEquals(0)
        rule.onAllNodesWithText("foi desbloqueado", substring = true).assertCountEquals(0)

        // Ao tocar em Atualizar a lista quando o bloqueio voltou para a lista do servidor, a dúvida fecha e o item reaparece.
        itensServidor = listOf(bar)
        rule.onNodeWithText(TextosBloqueios.ATUALIZAR_A_LISTA).performClick()
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()
        rule.onAllNodesWithText(TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO).assertCountEquals(0)
    }

    @Test
    fun `girar a tela nao repete a leitura com lista carregada e durante desbloqueio nao traz casa de volta nem apaga recado`() {
        var leituras = 0
        var itensServidor = listOf(bar)
        val liberarDesfazer = kotlinx.coroutines.CompletableDeferred<Unit>()
        val vm = BloqueiosViewModel(
            listar = { leituras++; itensServidor },
            desfazer = { t, id ->
                liberarDesfazer.await()
                itensServidor = emptyList()
                BloqueioDto(t, id, "2026-11-10T12:00:00Z")
            },
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        val giro = androidx.compose.runtime.mutableIntStateOf(0)
        rule.setContent {
            FrilaTheme {
                androidx.compose.runtime.key(giro.intValue) {
                    TelaBloqueios(viewModel = vm, aoVoltar = {})
                }
            }
        }
        rule.waitUntil(5_000) { leituras == 1 }
        rule.onNodeWithText("Bar do Zé").assertIsDisplayed()

        // Giro com lista já carregada não repete leitura.
        rule.runOnIdle { giro.intValue++ }
        rule.waitForIdle()
        assertEquals(1, leituras)

        // Desbloqueio em curso + giro durante o desbloqueio não lê a lista antiga.
        try {
            rule.onNodeWithContentDescription("Desbloquear Bar do Zé").performClick()
            rule.onNode(hasText("Desbloquear") and hasAnyAncestor(isDialog())).performClick()
            rule.runOnUiThread { giro.intValue++ }
            rule.mainClock.advanceTimeBy(100)
            assertEquals(1, leituras)
        } finally {
            liberarDesfazer.complete(Unit)
        }
        rule.waitForIdle()

        assertEquals(2, leituras)
        rule.onAllNodesWithText("Bar do Zé foi desbloqueado", substring = true).assertCountEquals(1)
        rule.onAllNodesWithText(TextosBloqueios.TIPO_ESTABELECIMENTO).assertCountEquals(0)
    }
}
