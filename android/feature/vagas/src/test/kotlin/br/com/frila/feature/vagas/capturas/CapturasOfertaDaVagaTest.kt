package br.com.frila.feature.vagas.capturas

import androidx.compose.ui.test.junit4.createComposeRule
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.BuscaEncerradaDto
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.feature.vagas.capturas.r5.capturarJanela
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import br.com.frila.feature.vagas.painel.TelaMinhasVagas
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Minhas vagas com a busca aberta, encerrada e fora de oferta, e a pergunta de "Parar de procurar". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xhdpi")
class CapturasOfertaDaVagaTest {

    @get:Rule
    val compose = createComposeRule()

    private val agora = Instant.parse("2026-11-10T21:30:00Z")
    private val ana = PerfilPublicoDto("p1", "profissional", "Ana", listOf("garçom"), ReputacaoDto(1, 1, null, 1, 1))

    private fun vaga(id: String, funcao: String, inicio: String, fim: String, estado: String, emOferta: Int, encerrada: String?, vararg posicoes: PosicaoNoPainelDto) =
        VagaNoPainelDto(
            vaga = VagaResumoDto(id, funcao, "SQN 108", "Asa Norte", inicio, fim, 16_000),
            modo = "urgencia", estado = estado, oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
            posicoes = posicoes.toList(), posicoesAbertas = emOferta, buscaEncerradaEm = encerrada,
        )

    private fun aberta(id: String) = PosicaoNoPainelDto(id = id, estado = "aberta", emAtraso = false)
    private fun confirmada(id: String) = PosicaoNoPainelDto(id = id, estado = "confirmada", emAtraso = false, turnoId = "t-$id", profissional = ana)

    private fun abrir(): MinhasVagasViewModel {
        val vagas = listOf(
            vaga("v1", "Garçom", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", "publicada", 1, null, confirmada("p1"), aberta("p2")),
            vaga("v2", "Barman", "2026-11-13T21:00:00Z", "2026-11-14T03:00:00Z", "preenchida", 0, "2026-11-10T12:00:00Z", confirmada("p3")),
            vaga("v3", "Cozinheiro", "2026-11-10T21:00:00Z", "2026-11-11T03:00:00Z", "publicada", 0, null, confirmada("p4"), aberta("p5")),
        )
        val vm = MinhasVagasViewModel(
            estabelecimentoId = "est-1",
            buscarPainel = { _, _, _ -> Result.success(PainelDto("est-1", vagas, emptyList())) },
            relogio = { agora },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            pararDeProcurar = { id -> BuscaEncerradaDto(id, "preenchida", "2026-11-10T21:30:00Z") },
        ).also { it.carregar() }
        compose.setContent {
            FrilaTheme(temaEscuro = false) {
                TelaMinhasVagas(viewModel = vm, aoVoltar = null, aoVerCandidatos = { _, _, _ -> }, aoPublicarVaga = {}, aoCancelarVaga = {})
            }
        }
        return vm
    }

    @Test fun lista() { abrir(); compose.capturar("oferta-1-lista") }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h2600dp-xhdpi", fontScale = 1.5f)
    fun listaComFonteGrande() { abrir(); compose.capturar("oferta-2-lista-fonte-grande") }

    @Test fun pergunta() { val vm = abrir(); compose.runOnIdle { vm.perguntarSeParaDeProcurar("v1") }; compose.capturarJanela("oferta-3-pergunta", janela = 1) }
}
