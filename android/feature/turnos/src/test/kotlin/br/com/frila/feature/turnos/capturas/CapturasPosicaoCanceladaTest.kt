package br.com.frila.feature.turnos.capturas

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.feature.turnos.contratante.AcoesTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ConteudoTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.EstadoTurnoDoContratante
import br.com.frila.feature.turnos.contratante.TextosTurnoDoContratante
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class CapturasPosicaoCanceladaTest {

    @get:Rule
    val compose = createComposeRule()

    private fun montar(escala: Float) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = escala)) {
            FrilaTheme(temaEscuro = false) {
                ConteudoTurnoDoContratante(
                    EstadoTurnoDoContratante(
                        ContextoDoTurnoContratante(
                            turnoId = "t1", funcao = "Garçom", local = "SQN 108", inicio = Instant.parse("2026-11-12T21:00:00Z"),
                            fim = Instant.parse("2026-11-13T00:00:00Z"),
                            profissional = PerfilPublicoDto("p1", "profissional", "Ana", listOf("garçom"), ReputacaoDto(1, 1, null, 1, 1)),
                            aCaminhoEm = null, checkinEm = null, checkinTipo = null, verificacao = "nao_verificado", emAtraso = false,
                            posicaoId = "pos-1", estadoDaPosicao = "cancelada",
                            cancelamento = CancelamentoDaPosicaoDto("profissional", false, "Imprevisto", "2026-11-01T14:30:00Z"),
                        ),
                        avisoDoCancelamento = TextosTurnoDoContratante.PROFISSIONAL_DESISTIU,
                    ),
                    AcoesTurnoDoContratante(aoPedirSuporte = {}),
                )
            }
        }
    }

    @Test fun padrao() { montar(1f); compose.capturar("d51-posicao-cancelada-padrao") }

    @Test fun fonteGrande() { montar(1.5f); compose.capturar("d51-posicao-cancelada-fonte-grande") }
}
