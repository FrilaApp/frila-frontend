package br.com.frila.feature.vagas.detalhe

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reproduz o achatamento dos rótulos de "O que está incluso" quando `Modifier.weight(1f)` fica só no rótulo:
 * com valor longo ("Observações" em 100%) ou fonte grande (130% e 200%, também "Quem recebe" e "Material"),
 * o rótulo quebrava uma letra por linha e a linha disparava em altura.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinhaDeItemInclusoLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val observacao = "Casa cheia de sexta. Entrada pelos fundos."
    private val quemRecebe = "Informado após a confirmação"

    private fun montar(fontScale: Float) {
        val vaga = VagaAbertaDto(
            id = "11111111-1111-1111-1111-111111111111",
            funcao = FuncaoDto(id = "f1", nome = "Garçom", categoria = "Salão"),
            estabelecimento = PerfilPublicoDto(
                id = "e1",
                tipo = "estabelecimento",
                nome = "Bar do Zé",
                reputacao = ReputacaoDto(positivas = 7, total = 7, taxaComparecimento = 1.0, turnosConsiderados = 7, turnosRealizados = 7),
            ),
            inicioEm = "2026-11-01T21:00:00Z",
            fimEm = "2026-11-02T03:00:00Z",
            local = "SQN 108",
            regiaoAdministrativa = "Asa Norte",
            distanciaKm = 4.2,
            valorCentavos = 16_000,
            posicoesAbertas = 2,
            inclusos = InclusosDto(incluiRefeicao = true, incluiTransporte = false, exigeMaterialProprio = false),
            modo = "urgencia",
        )
        val detalhe = vagaDoServidor(
            participaRateio = true,
            observacoes = observacao,
        ).copy(responsavelLocal = quemRecebe)
        val vm = DetalheVagaViewModel(
            vaga = vaga,
            servicoVagas = ServicoVagas(ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("") })),
            detalhe = detalhe,
            escopo = CoroutineScope(Dispatchers.Main),
        )
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
                FrilaTheme { TelaDetalheVaga(viewModel = vm) }
            }
        }
    }

    private fun alturaDaLinha(texto: String) =
        compose.onNodeWithText(texto).performScrollTo().getUnclippedBoundsInRoot().height

    @Test
    fun `em fonte 100 por cento Observacoes nao quebra uma letra por linha`() {
        montar(fontScale = 1f)

        val altura = alturaDaLinha("Observações: $observacao")
        // Uma letra por linha (11 linhas) passa de 220 dp; com o rótulo inteiro e o valor quebrando, fica bem abaixo de 120 dp.
        assertTrue("Observações ficou alto demais ($altura): rótulo esmagado", altura < 120.dp)
    }

    @Test
    fun `em fonte 130 por cento Observacoes, Quem recebe e Material nao quebram uma letra por linha`() {
        montar(fontScale = 1.3f)

        val alturaObservacoes = alturaDaLinha("Observações: $observacao")
        val alturaQuemRecebe = alturaDaLinha("Quem recebe: $quemRecebe")
        val alturaMaterial = alturaDaLinha("Material: Não precisa levar")

        assertTrue("Observações a 130% ficou alto demais ($alturaObservacoes)", alturaObservacoes < 180.dp)
        assertTrue("Quem recebe a 130% ficou alto demais ($alturaQuemRecebe)", alturaQuemRecebe < 140.dp)
        assertTrue("Material a 130% ficou alto demais ($alturaMaterial)", alturaMaterial < 120.dp)
    }

    @Test
    fun `em fonte 200 por cento Observacoes, Quem recebe e Material seguem legiveis`() {
        montar(fontScale = 2f)

        val alturaObservacoes = alturaDaLinha("Observações: $observacao")
        val alturaQuemRecebe = alturaDaLinha("Quem recebe: $quemRecebe")
        val alturaMaterial = alturaDaLinha("Material: Não precisa levar")

        assertTrue("Observações a 200% ficou alto demais ($alturaObservacoes)", alturaObservacoes < 260.dp)
        assertTrue("Quem recebe a 200% ficou alto demais ($alturaQuemRecebe)", alturaQuemRecebe < 220.dp)
        assertTrue("Material a 200% ficou alto demais ($alturaMaterial)", alturaMaterial < 180.dp)
    }
}
