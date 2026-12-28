package br.com.frila.feature.suporte

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ItemBloqueioDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegraDoBloqueioTest {
    @get:Rule
    val rule = createComposeRule()

    private val pedidos = mutableListOf<String>()
    private val bloqueio = BloqueioDto("profissional", "a", "2026-11-10T12:00:00Z")
    private val comRegra: suspend (String, String) -> BloqueioDto = { _, _ -> pedidos += "com-regra"; bloqueio }
    private val deSempre: suspend (String, String) -> BloqueioDto = { _, _ -> pedidos += "de-sempre"; bloqueio }

    private fun avulso(regra: (suspend (String, String) -> BloqueioDto)?) = BloqueioDeAlvoViewModel(
        alvoTipo = TipoDeAlvo.PROFISSIONAL,
        alvoId = "a",
        bloquear = deSempre,
        escopo = CoroutineScope(Dispatchers.Unconfined),
        bloquearComRegra = regra,
    )

    private fun daDenuncia(regra: (suspend (String, String) -> BloqueioDto)?) = DenunciaViewModel(
        alvoTipo = TipoDeAlvo.PROFISSIONAL,
        alvoId = "a",
        denunciar = { error("não denuncia") },
        bloquear = deSempre,
        escopo = CoroutineScope(Dispatchers.Unconfined),
        bloquearComRegra = regra,
    )

    @Test
    fun ligadaODialogoMostraAFraseEOPedidoLevaARegra() {
        listOf(comRegra, null).forEach { regra ->
            val vm = avulso(regra)
            vm.abrirDialogo()
            assertEquals(regra != null, vm.estado.value.regraNoDialogo)
            vm.confirmar()
            val denuncia = daDenuncia(regra)
            denuncia.abrirDialogoBloqueio()
            denuncia.confirmarBloqueio()
        }

        assertEquals(listOf("com-regra", "com-regra", "de-sempre", "de-sempre"), pedidos)
    }

    @Test
    fun bloquearDeNovoSoLevaARegraSeAFraseApareceu() {
        listOf(false, true).forEach { mostrouRegra ->
            val item = ItemBloqueioDto("estabelecimento", "b", "Bar", "2026-11-10T12:00:00Z")
            var bloqueado = true
            val vm = BloqueiosViewModel(
                listar = { if (bloqueado) listOf(item) else emptyList() },
                desfazer = { _, _ -> bloqueado = false; bloqueio },
                bloquear = { _, _ -> pedidos += "de-sempre"; bloqueado = true; bloqueio },
                escopo = CoroutineScope(Dispatchers.Unconfined),
                bloquearComRegra = comRegra,
            )
            vm.carregar()
            vm.desbloquear(item)
            assertEquals(true, vm.estado.value.regraLigada)
            vm.bloquearDeNovo(mostrouRegra)
        }

        assertEquals(listOf("de-sempre", "com-regra"), pedidos)
    }

    /** Abre a confirmação e confere que o primeiro parágrafo é [esperado], e nenhum dos outros. */
    private fun textoDaConfirmacao(alvo: TipoDeAlvo, regra: (suspend (String, String) -> BloqueioDto)?, esperado: String) {
        val vm = BloqueioDeAlvoViewModel(
            alvoTipo = alvo,
            alvoId = "a",
            bloquear = deSempre,
            escopo = CoroutineScope(Dispatchers.Unconfined),
            bloquearComRegra = regra,
        )
        rule.setContent { FrilaTheme { AcoesDeSeguranca(nome = "Ana", viewModel = vm, aoDenunciar = {}) } }

        rule.onNodeWithTag("seguranca-bloquear").performClick()

        listOf(TextosSuporte.BLOQUEIO_EFEITO, TextosSuporte.BLOQUEIO_EFEITO_CASA, TextosSuporte.BLOQUEIO_EFEITO_ESTABELECIMENTO).forEach {
            if (it == esperado) rule.onNodeWithText(it).assertExists() else rule.onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    fun casaComARegraLeOTextoDaEquipe() = textoDaConfirmacao(TipoDeAlvo.PROFISSIONAL, comRegra, TextosSuporte.BLOQUEIO_EFEITO_CASA)

    @Test
    fun aCasaLeUmaVezSoQueOutraPessoaDaEquipePodeDesfazer() {
        val vm = avulso(comRegra)
        rule.setContent { FrilaTheme { AcoesDeSeguranca(nome = "Ana", viewModel = vm, aoDenunciar = {}) } }

        rule.onNodeWithTag("seguranca-bloquear").performClick()

        val vezes = rule.onAllNodesWithText("utra pessoa da equipe também pode desfazer", substring = true).fetchSemanticsNodes().size
        assertEquals(1, vezes)
    }

    @Test
    fun casaSemARegraLeOTextoDeSempre() = textoDaConfirmacao(TipoDeAlvo.PROFISSIONAL, null, TextosSuporte.BLOQUEIO_EFEITO)

    @Test
    fun estabelecimentoComARegraNaoMuda() = textoDaConfirmacao(TipoDeAlvo.ESTABELECIMENTO, comRegra, TextosSuporte.BLOQUEIO_EFEITO_ESTABELECIMENTO)

    @Test
    fun aFraseApareceAoTocarEmBloquearComOsTermos() {
        val vm = avulso(comRegra)
        rule.setContent { FrilaTheme { AcoesDeSeguranca(nome = "Ana", viewModel = vm, aoDenunciar = {}) } }

        rule.onNodeWithTag("seguranca-bloquear").performClick()

        rule.onNodeWithTag("regra-do-bloqueio").assertIsDisplayed()
        rule.onNodeWithText(
            "O bloqueio não cancela turno já confirmado. Ele pode alcançar outros estabelecimentos com pessoas em comum e, " +
                "no bloqueio feito por um estabelecimento, outra pessoa da equipe também pode desfazer.",
        ).assertExists()
        rule.onNodeWithText("Ao bloquear, você aceita esta regra dos Termos de Uso (seção 8).").assertIsDisplayed()
    }
}
