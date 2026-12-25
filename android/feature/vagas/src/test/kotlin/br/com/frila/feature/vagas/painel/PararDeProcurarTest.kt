package br.com.frila.feature.vagas.painel

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.BuscaEncerradaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Parar de procurar" em Minhas vagas (contrato 0.2.138): quando aparece, o que pergunta antes e o que fica depois. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class PararDeProcurarTest {

    @get:Rule
    val rule = createComposeRule()

    private val agora = Instant.parse("2026-11-10T15:00:00Z")
    private val escopo = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val enviados = mutableListOf<String>()
    private var leituras = 0
    private var servidor = vaga()
    private var responder: suspend () -> BuscaEncerradaDto = { BuscaEncerradaDto("v1", "preenchida", "2026-11-10T15:00:00Z") }

    @After
    fun encerrar() = escopo.cancel()

    private fun vaga(estado: String = "publicada", posicoesAbertas: Int? = 2, buscaEncerradaEm: String? = null) = VagaNoPainelDto(
        vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000),
        modo = "urgencia", estado = estado, oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
        posicoes = listOf(PosicaoNoPainelDto(id = "p1", estado = "aberta", emAtraso = false)),
        buscaEncerradaEm = buscaEncerradaEm, posicoesAbertas = posicoesAbertas,
    )

    private fun viewModel(ligado: Boolean = true, fila: FilaDeAcoes? = null) = MinhasVagasViewModel(
        estabelecimentoId = "est-1",
        buscarPainel = { _, _, _ -> leituras++; Result.success(PainelDto("est-1", listOf(servidor), emptyList())) },
        relogio = { agora },
        escopo = escopo,
        filaDeAcoes = fila,
        contaAtual = { "conta" },
        pararDeProcurar = if (ligado) ({ id -> enviados += id; responder() }) else null,
    ).also { it.carregar() }

    private fun MinhasVagasViewModel.item() = (estado.value.lista as ListaMinhasVagas.Sucesso).itens.single()

    private fun abrir(vm: MinhasVagasViewModel) {
        rule.setContent {
            FrilaTheme { TelaMinhasVagas(viewModel = vm, aoVoltar = null, aoVerCandidatos = { _, _, _ -> }, aoPublicarVaga = {}, aoCancelarVaga = {}) }
        }
        rule.waitForIdle()
    }

    private val botao = "Parar de procurar gente para a vaga de Garçom"

    @Test
    fun `so oferece com lugar em oferta pela conta do servidor, busca aberta e a chave ligada`() {
        assertTrue(viewModel().item().podePararDeProcurar)
        assertFalse("chave desligada", viewModel(ligado = false).item().podePararDeProcurar)
        servidor = vaga(posicoesAbertas = 0)
        assertFalse("nenhum lugar em oferta", viewModel().item().podePararDeProcurar)
        servidor = vaga(posicoesAbertas = null)
        assertFalse("servidor anterior", viewModel().item().podePararDeProcurar)
        servidor = vaga(posicoesAbertas = 2, buscaEncerradaEm = "2026-11-10T14:00:00Z")
        assertFalse("busca já encerrada", viewModel().item().podePararDeProcurar)
    }

    @Test
    fun `a vaga com a busca encerrada diz isso, e a cancelada nao`() {
        servidor = vaga(estado = "preenchida", posicoesAbertas = 0, buscaEncerradaEm = "2026-11-10T14:00:00Z")
        assertTrue(viewModel().item().buscaEncerrada)
        servidor = vaga(estado = "cancelada", posicoesAbertas = 0, buscaEncerradaEm = "2026-11-10T14:00:00Z")
        assertFalse(viewModel().item().buscaEncerrada)
    }

    @Test
    fun `pergunta antes, e so confirmar envia`() {
        val vm = viewModel()
        abrir(vm)

        rule.onNodeWithContentDescription(botao).performClick()
        rule.onNodeWithText("Parar de procurar?").assertIsDisplayed()
        rule.onNodeWithText("Os lugares vazios fecham e não abrem de novo. Quem já aceitou continua.").assertIsDisplayed()
        assertTrue(enviados.isEmpty())

        servidor = vaga(estado = "preenchida", posicoesAbertas = 0, buscaEncerradaEm = "2026-11-10T15:00:00Z")
        rule.onNodeWithText("Sim, parar de procurar").performClick()
        rule.waitForIdle()

        assertEquals(listOf("v1"), enviados)
        assertNull(vm.estado.value.pararDeProcurar)
        rule.onNodeWithText("A casa parou de procurar gente para esta vaga.").assertIsDisplayed()
        rule.onAllNodesWithContentDescription(botao).assertCountEquals(0)
    }

    @Test
    fun `desistir fecha a pergunta sem enviar`() {
        val vm = viewModel()
        vm.perguntarSeParaDeProcurar("v1")

        vm.desistirDePararDeProcurar()

        assertNull(vm.estado.value.pararDeProcurar)
        assertNull(vm.confirmarPararDeProcurar())
        assertTrue(enviados.isEmpty())
    }

    @Test
    fun `dois toques enviam um pedido so, e nao se desiste com ele em voo`() {
        val resposta = CompletableDeferred<BuscaEncerradaDto>()
        responder = { resposta.await() }
        val vm = viewModel()
        vm.perguntarSeParaDeProcurar("v1")

        vm.confirmarPararDeProcurar()
        assertNull(vm.confirmarPararDeProcurar())
        vm.desistirDePararDeProcurar()

        assertTrue(vm.estado.value.pararDeProcurar!!.enviando)
        assertEquals(1, enviados.size)
    }

    @Test
    fun `cada recusa vira texto do Frila na propria pergunta, e a vaga que acabou rele o painel`() {
        val casos = listOf(
            CodigoErroAPI.VAGA_ENCERRADA to "Esta vaga já acabou.",
            CodigoErroAPI.NAO_ENCONTRADO to TextosPararDeProcurar.NAO_ENCONTRADA,
            CodigoErroAPI.PERFIL_INCOMPATIVEL to TextosPararDeProcurar.PERFIL_INCOMPATIVEL,
            CodigoErroAPI.NAO_AUTENTICADO to TextosPararDeProcurar.SESSAO_EXPIRADA,
            CodigoErroAPI.SEM_REDE to TextosPararDeProcurar.SEM_REDE,
            CodigoErroAPI.DESCONHECIDO to TextosPararDeProcurar.INDISPONIVEL,
        )
        for ((codigo, texto) in casos) {
            responder = { throw ErroDaApi(codigo, codigo.name.lowercase(), null, "x") }
            val vm = viewModel()
            vm.perguntarSeParaDeProcurar("v1")
            val antes = leituras

            vm.confirmarPararDeProcurar()

            assertEquals(texto, vm.estado.value.pararDeProcurar?.erro)
            assertFalse(vm.estado.value.pararDeProcurar!!.enviando)
            assertEquals(codigo.name, if (codigo == CodigoErroAPI.VAGA_ENCERRADA) antes + 1 else antes, leituras)
        }
    }

    @Test
    fun `a conta suspensa tem o texto dela`() {
        responder = { throw ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "conta_suspensa", "x") }
        val vm = viewModel()
        vm.perguntarSeParaDeProcurar("v1")

        vm.confirmarPararDeProcurar()

        assertEquals("A sua conta está suspensa.", vm.estado.value.pararDeProcurar?.erro)
    }

    @Test
    fun `a recusa de cancelar a vaga no cartao lembra que da para parar de procurar`() {
        val fila = FilaDeAcoes(null)
        val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_VAGA, "conta", agora.toString(), alvoId = "v1", motivo = "Imprevisto")
        fila.enfileirar(acao)
        fila.recusar(acao, CodigoErroAPI.POSICAO_NAO_CANCELAVEL, presencaConfirmada = true)

        abrir(viewModel(fila = fila))

        rule.onNodeWithText("Você pode parar de procurar gente para os lugares vazios.").assertIsDisplayed()
        rule.onNodeWithContentDescription(botao).assertIsDisplayed()
    }

    @Test
    fun `sem lugar em oferta a recusa de cancelar nao sugere parar`() {
        rule.setContent {
            FrilaTheme {
                TelaCancelarVaga(
                    viewModel = CancelarVagaViewModel("v1", agora, cancelar = { _, _ -> error("não cancela") }, relogio = { agora }, escopo = escopo),
                    aoFechar = {},
                )
            }
        }

        rule.onNodeWithText(TextosCancelarVaga.VAGA_JA_FECHADA).assertIsDisplayed()
        rule.onAllNodesWithText(TextosPararDeProcurar.PODE_PARAR).assertCountEquals(0)
        rule.onAllNodesWithText(TextosPararDeProcurar.BOTAO).assertCountEquals(0)
    }
}
