package br.com.frila.feature.turnos

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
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

/**
 * 0KN99zCH (F8):
 * - profissional vê quem cancelou e se contou falta no cartão do turno cancelado;
 * - casa vê hora e tipo (no local / manual / genérico) do check-in já verificado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TurnoCanceladoEPresencaVerificadaTest {

    @get:Rule
    val compose = createComposeRule()

    private fun itemCancelado(causa: String, falta: Boolean) = ItemTurno(
        turnoId = "t-canc",
        posicaoId = "p-canc",
        inicio = Instant.parse("2026-11-01T21:00:00Z"),
        fim = Instant.parse("2026-11-02T03:00:00Z"),
        funcaoNome = "Garçom",
        estabelecimentoNome = "Bar do Cerrado",
        dataHorarioFormatado = "01/11 18:00 – 02/11 00:00",
        valorFormatado = "R$ 160,00",
        estado = "cancelada",
        cancelamento = CancelamentoDoTurno(causa = causa, falta = falta),
    )

    @Test
    fun `cartao do turno cancelado mostra quem cancelou e se contou falta para o profissional`() {
        val item = itemCancelado(causa = "estabelecimento", falta = false)
        compose.setContent {
            FrilaTheme {
                CartaoDeStatusDoTurno(turno = item, selo = seloDoTurno(item, null)) {}
            }
        }

        compose.onNodeWithText("O estabelecimento cancelou este turno.").assertIsDisplayed()
        compose.onNodeWithText("Este cancelamento não contou como falta.").assertIsDisplayed()
    }

    @Test
    fun `cartao de reabertura por atraso nao duplica a linha de falta`() {
        val item = itemCancelado(causa = "reabertura_por_atraso", falta = true)
        compose.setContent {
            FrilaTheme {
                CartaoDeStatusDoTurno(turno = item, selo = seloDoTurno(item, null)) {}
            }
        }

        compose.onNodeWithText("O estabelecimento cancelou a sua participação neste turno por atraso. Isso conta como falta.")
            .assertIsDisplayed()
        compose.onAllNodesWithText("Este cancelamento contou como falta.").assertCountEquals(0)
    }

    @Test
    fun `cartao de reabertura por atraso informa que nao contou falta quando falta e falsa`() {
        val item = itemCancelado(causa = "reabertura_por_atraso", falta = false)
        compose.setContent {
            FrilaTheme {
                CartaoDeStatusDoTurno(turno = item, selo = seloDoTurno(item, null)) {}
            }
        }

        compose.onNodeWithText("O estabelecimento cancelou a sua participação neste turno por atraso. Isso não conta como falta.")
            .assertIsDisplayed()
        compose.onAllNodesWithText("Isso conta como falta.", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Este cancelamento", substring = true).assertCountEquals(0)
    }

    @Test
    fun `casa ve hora e tipo no local quando check-in esta verificado`() {
        val estado = EstadoTurnoDoContratante(
            contexto = ContextoDoTurnoContratante(
                turnoId = "t1",
                posicaoId = "p1",
                funcao = "Garçom",
                local = "SQN 108",
                inicio = Instant.parse("2026-11-01T21:00:00Z"),
                fim = Instant.parse("2026-11-02T03:00:00Z"),
                profissional = null,
                aCaminhoEm = null,
                // 21:05Z = 18:05 em America/Sao_Paulo
                checkinEm = Instant.parse("2026-11-01T21:05:00Z"),
                checkinTipo = "geolocalizado",
                verificacao = "verificado",
                emAtraso = false,
                estadoDaPosicao = "confirmada",
            ),
        )

        compose.setContent {
            FrilaTheme {
                ConteudoTurnoDoContratante(estado = estado, acoes = AcoesTurnoDoContratante())
            }
        }

        compose.onNodeWithText(TextosTurnoDoContratante.CHECKIN_NO_LOCAL.format("18:05"))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `casa ve hora e tipo manual quando check-in manual foi verificado`() {
        val estado = EstadoTurnoDoContratante(
            contexto = ContextoDoTurnoContratante(
                turnoId = "t2",
                posicaoId = "p2",
                funcao = "Garçom",
                local = "SQN 108",
                inicio = Instant.parse("2026-11-01T21:00:00Z"),
                fim = Instant.parse("2026-11-02T03:00:00Z"),
                profissional = null,
                aCaminhoEm = null,
                checkinEm = Instant.parse("2026-11-01T21:12:00Z"),
                checkinTipo = "manual",
                verificacao = "verificado",
                emAtraso = false,
                estadoDaPosicao = "confirmada",
            ),
        )

        compose.setContent {
            FrilaTheme {
                ConteudoTurnoDoContratante(estado = estado, acoes = AcoesTurnoDoContratante())
            }
        }

        compose.onNodeWithText(TextosTurnoDoContratante.CHECKIN_MANUAL.format("18:12"))
            .performScrollTo()
            .assertIsDisplayed()
    }
}
