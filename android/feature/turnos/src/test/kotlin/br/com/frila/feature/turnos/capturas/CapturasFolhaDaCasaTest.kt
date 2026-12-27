package br.com.frila.feature.turnos.capturas

import androidx.compose.ui.test.junit4.createComposeRule
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.feature.turnos.contratante.AcoesTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ConteudoTurnoDoContratante
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.EstadoTurnoDoContratante
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A folha de motivos da casa ao cancelar a posição, com o aviso de dados de saúde junto do campo livre. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1100dp-xhdpi")
class CapturasFolhaDaCasaTest {

    @get:Rule
    val compose = createComposeRule()

    private fun montar() = compose.setContent {
        FrilaTheme(temaEscuro = false) {
            ConteudoTurnoDoContratante(
                EstadoTurnoDoContratante(
                    ContextoDoTurnoContratante(
                        turnoId = "t1", funcao = "Garçom", local = "SQN 108", inicio = Instant.parse("2026-11-12T21:00:00Z"),
                        fim = Instant.parse("2026-11-13T00:00:00Z"), profissional = null, aCaminhoEm = null, checkinEm = null,
                        checkinTipo = null, verificacao = null, emAtraso = false, posicaoId = "pos-1", estadoDaPosicao = "confirmada",
                    ),
                    cancelamentoDisponivel = true,
                    pedindoCancelamento = true,
                    agora = { Instant.parse("2026-11-12T12:00:00Z") },
                ),
                AcoesTurnoDoContratante(),
            )
        }
    }

    @Test fun padrao() { montar(); compose.capturar("folha-da-casa-padrao") }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h2000dp-xhdpi", fontScale = 2f)
    fun fonteEm200PorCento() { montar(); compose.capturar("folha-da-casa-fonte-200") }
}
