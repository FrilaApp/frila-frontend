package br.com.frila.feature.turnos.contratante

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoDeCancelamentoDaCasa
import br.com.frila.core.dominio.modelo.ResultadoCancelamento
import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** D51: o profissional desiste enquanto a casa está com o turno, ou com a folha de cancelar, na tela. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class ProfissionalDesisteComATelaAbertaTest {

    @get:Rule
    val rule = createComposeRule()

    private val vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000)
    private val ana = PerfilPublicoDto("p1", "profissional", "Ana", reputacao = ReputacaoDto(1, 1, null, 1, 1))
    private val agora = Instant.parse("2026-11-01T12:00:00Z")

    private fun posicao(estado: String = "confirmada", verificacao: String? = null, cancelamento: CancelamentoDaPosicaoDto? = null) =
        ContextoDoTurnoContratante.dePainel(
            vaga,
            PosicaoNoPainelDto(id = "pos-1", estado = estado, profissional = ana, turnoId = "t1", verificacao = verificacao,
                emAtraso = false, cancelamento = cancelamento),
            "casa-1",
        )!!

    private fun cancelada(causa: String, falta: Boolean = false, motivo: String? = null) =
        posicao("cancelada", "nao_verificado", CancelamentoDaPosicaoDto(causa, falta, motivo, "2026-11-01T14:30:00Z"))

    private var envios = 0

    private fun abrir(
        depois: ContextoDoTurnoContratante? = null,
        cancelar: suspend (String, String) -> ResultadoCancelamento = { id, _ -> envios++; ResultadoCancelamento(id, false, true) },
    ): AcompanhamentoContratanteViewModel {
        val vm = AcompanhamentoContratanteViewModel(posicao(), { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
            cancelar = cancelar, relogio = { agora }, reler = { depois })
        rule.setContent { FrilaTheme { TelaTurnoDoContratante(vm, aoVoltar = {}) } }
        return vm
    }

    private fun abrirAFolha() {
        rule.onNodeWithText("Cancelar posição").performScrollTo().performClick()
        rule.onNodeWithText(MotivoDeCancelamentoDaCasa.entries.first().texto).performScrollTo().performClick()
    }

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    @Test
    fun `com a folha aberta, a releitura fecha a folha e diz que o profissional desistiu`() {
        val vm = abrir()
        abrirAFolha()

        rule.runOnIdle { vm.atualizarContexto(cancelada("profissional")) }

        assertEquals("a folha devia ter fechado", 0, contar("Confirmar cancelamento"))
        rule.onNodeWithText("O profissional cancelou este turno. Você não precisa cancelar.").assertIsDisplayed()
        rule.onNodeWithText("Cancelado pelo profissional.").assertIsDisplayed()
        assertEquals(0, envios)
    }

    @Test
    fun `recusa porque a posicao mudou rele o painel e diz que o profissional desistiu`() {
        abrir(depois = cancelada("profissional")) { _, _ ->
            throw ErroDaApi(CodigoErroAPI.POSICAO_NAO_CANCELAVEL, "posicao_nao_cancelavel", null, "x")
        }
        abrirAFolha()
        rule.onNodeWithText("Confirmar cancelamento").performClick()

        rule.onNodeWithText("O profissional cancelou este turno. Você não precisa cancelar.").assertIsDisplayed()
        assertEquals(0, contar("Não foi possível cancelar a posição. Atualize a tela e tente de novo."))
        assertEquals(0, contar("Cancelar posição"))
    }

    @Test
    fun `posicao cancelada diz Cancelada e quem cancelou, e nao Presenca nao verificada nem as etapas`() {
        val vm = abrir()

        rule.runOnIdle { vm.atualizarContexto(cancelada("profissional", falta = true, motivo = "Fiquei doente")) }

        for (texto in listOf("Cancelada", "Esta posição foi cancelada.", "Cancelado pelo profissional.",
            "Contou como falta para o profissional.", "Motivo: Fiquei doente", "Cancelada em 01/11/2026, 11:30.")) {
            rule.onNodeWithText(texto).assertIsDisplayed()
        }
        for (texto in listOf("Presença não verificada", "Presença", "Aguardando o profissional chegar.",
            "O profissional cancelou este turno. Você não precisa cancelar.")) {
            assertEquals(texto, 0, contar(texto))
        }
    }

    @Test
    fun `o motivo antigo de saude aparece para a casa como Imprevisto pessoal, sem o detalhe`() {
        val vm = abrir()

        rule.runOnIdle { vm.atualizarContexto(cancelada("profissional", motivo = "Problema de saúde: Febre desde ontem")) }

        rule.onNodeWithText("Motivo: Imprevisto pessoal").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("saúde", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Febre", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `cancelada por outra pessoa da casa fecha a folha sem falar do profissional`() {
        val vm = abrir()
        abrirAFolha()

        rule.runOnIdle { vm.atualizarContexto(cancelada("estabelecimento")) }

        rule.onNodeWithText("Cancelado pelo estabelecimento.").assertIsDisplayed()
        rule.onNodeWithText("Não contou como falta.").assertIsDisplayed()
        assertNull(vm.estado.value.avisoDoCancelamento)
    }

    @Test
    fun `presenca confirmada com a folha aberta fecha a folha e diz por que nao cancela`() {
        val vm = abrir()
        abrirAFolha()

        rule.runOnIdle { vm.atualizarContexto(posicao(verificacao = "verificado")) }

        assertFalse(vm.estado.value.pedindoCancelamento)
        assertEquals(TextosTurnoDoContratante.CANCELAR_PRESENCA_CONFIRMADA, vm.estado.value.avisoDoCancelamento)
    }

    @Test
    fun `confirmar com o turno ja terminado fecha a folha com um recado, e nao fica mudo`() {
        var hora = agora
        val vm = AcompanhamentoContratanteViewModel(posicao(), { error("não confirma") }, CoroutineScope(Dispatchers.Unconfined),
            cancelar = { _, _ -> error("não cancela") }, relogio = { hora })
        vm.pedirCancelamento()
        assertTrue(vm.estado.value.pedindoCancelamento)

        hora = Instant.parse("2026-11-13T03:00:01Z")
        assertNull(vm.confirmarCancelamento("Imprevisto"))

        assertFalse(vm.estado.value.pedindoCancelamento)
        assertEquals("Esta posição não pode mais ser cancelada.", vm.estado.value.avisoDoCancelamento)
    }

    @Test
    fun `o cancelamento feito pela propria casa continua com o recado dele`() {
        val vm = abrir(depois = cancelada("estabelecimento"))
        abrirAFolha()
        rule.onNodeWithText("Confirmar cancelamento").performClick()

        rule.onNodeWithText("Posição cancelada. A vaga voltou a procurar profissional.").assertIsDisplayed()
        rule.onNodeWithText("Cancelado pelo estabelecimento.").assertIsDisplayed()
        assertEquals(1, envios)
        assertFalse(vm.estado.value.podeCancelar)
    }
}
