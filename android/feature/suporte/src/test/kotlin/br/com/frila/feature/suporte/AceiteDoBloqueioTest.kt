package br.com.frila.feature.suporte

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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AceiteDoBloqueioTest {
    @get:Rule
    val rule = createComposeRule()

    private val pedidos = mutableListOf<String>()
    private val bloqueio = BloqueioDto("profissional", "a", "2026-11-10T12:00:00Z")

    private fun aceite(ligado: suspend () -> Boolean) = AceiteDoBloqueio(ligado) { _, _ -> pedidos += "com-regra"; bloqueio }

    private fun avulso(aceite: AceiteDoBloqueio?) = BloqueioDeAlvoViewModel(
        alvoTipo = TipoDeAlvo.PROFISSIONAL,
        alvoId = "a",
        bloquear = { _, _ -> pedidos += "de-sempre"; bloqueio },
        escopo = CoroutineScope(Dispatchers.Unconfined),
        aceite = aceite,
    )

    private fun daDenuncia(aceite: AceiteDoBloqueio?) = DenunciaViewModel(
        alvoTipo = TipoDeAlvo.PROFISSIONAL,
        alvoId = "a",
        denunciar = { error("não denuncia") },
        bloquear = { _, _ -> pedidos += "de-sempre"; bloqueio },
        escopo = CoroutineScope(Dispatchers.Unconfined),
        aceite = aceite,
    )

    @Test
    fun ligadoODialogoMostraAFraseEOPedidoLevaARegra() {
        val vm = avulso(aceite { true })
        runBlocking { vm.lerRegra() }
        vm.abrirDialogo()
        assertEquals(true, vm.estado.value.regraNoDialogo)
        vm.confirmar()
        val denuncia = daDenuncia(aceite { true })
        runBlocking { denuncia.lerRecursos() }
        denuncia.abrirDialogoBloqueio()
        denuncia.confirmarBloqueio()

        assertEquals(listOf("com-regra", "com-regra"), pedidos)
    }

    @Test
    fun desligadoOuSemLeituraBloqueiaComoSempre() {
        listOf(null, aceite { false }, aceite { error("sem rede") }).forEach { aceite ->
            val vm = avulso(aceite)
            runBlocking { vm.lerRegra() }
            vm.abrirDialogo()
            assertEquals(false, vm.estado.value.regraNoDialogo)
            vm.confirmar()
            assertEquals(true, vm.estado.value.bloqueado)
        }

        assertEquals(listOf("de-sempre", "de-sempre", "de-sempre"), pedidos)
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
                aceite = aceite { true },
            )
            runBlocking { vm.lerRegra() }
            vm.carregar()
            vm.desbloquear(item)
            assertEquals(true, vm.estado.value.regraLigada)
            vm.bloquearDeNovo(mostrouRegra)
        }

        assertEquals(listOf("de-sempre", "com-regra"), pedidos)
    }

    /** A própria tela lê a chave: sem isto a frase nunca apareceria no app. */
    @Test
    fun aTelaLeAChaveEMostraAFraseAoTocarEmBloquear() {
        val vm = avulso(aceite { true })
        rule.setContent { FrilaTheme { AcoesDeSeguranca(nome = "Ana", viewModel = vm, aoDenunciar = {}) } }
        rule.waitForIdle()

        rule.onNodeWithTag("seguranca-bloquear").performClick()

        rule.onNodeWithTag("regra-do-bloqueio").assertIsDisplayed()
    }

    @Test
    fun aFraseApareceNoDialogoComOsTermos() {
        rule.setContent {
            FrilaTheme {
                DialogoDeConfirmacao("Título", "Mensagem", "Sim", {}, "Cancelar", {}, comRegraDoBloqueio = true)
            }
        }

        rule.onNodeWithTag("regra-do-bloqueio").assertIsDisplayed()
        rule.onNodeWithText(
            "O bloqueio não cancela turno já confirmado. Ele pode alcançar outros estabelecimentos com pessoas em comum e, " +
                "no bloqueio feito por um estabelecimento, outra pessoa da equipe também pode desfazer. " +
                "Ao bloquear, você aceita esta regra dos Termos de Uso (seção 8).",
        ).assertIsDisplayed()
    }
}
