package br.com.frila.feature.turnos

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpRect
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** T50 e T52, na largura em que o Design viu os defeitos (360 dp). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class AjustesDeTelaDosTurnosTest {

    @get:Rule
    val compose = createComposeRule()

    private fun lugar(texto: String): DpRect = compose.onNodeWithText(texto).getUnclippedBoundsInRoot()

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
    fun `com letra 200 por cento o filtro que nao cabe desce inteiro, sem partir a palavra (T50)`() {
        val viewModel = MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(
                ClienteSupabase(
                    "https://frila.supabase.co", "chave-teste",
                    engine = MockEngine { respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
                ),
            ),
            escopo = CoroutineScope(Dispatchers.Default),
        )
        runBlocking { viewModel.carregar().join() }
        compose.setContent { FrilaTheme { TelaMeusTurnos(viewModel = viewModel, criarCheckinViewModel = { error("sem turno neste teste") }) } }
        compose.waitForIdle()

        val agendados = lugar("Agendados")
        val historico = lugar("Histórico")
        assertEquals("os dois com uma linha só", (agendados.bottom - agendados.top).value, (historico.bottom - historico.top).value, 0.5f)
        assertTrue("Histórico na linha de baixo", historico.top >= agendados.bottom)
    }

    @Test
    fun `os botoes do comprovante ficam um embaixo do outro, com espaco e na mesma largura (T52)`() {
        val comprovante = ComprovanteCheckin(
            turnoId = "t1", registradoEm = Instant.parse("2026-12-24T10:30:16Z"),
            tipoVerificacao = TipoVerificacaoCheckin.GEOLOCALIZADO, codigoAutenticacao = "CHK-ABC12345",
        )
        compose.setContent { FrilaTheme { DialogoComprovanteCheckin(comprovante = comprovante, aoFechar = {}) } }

        val compartilhar = lugar("Compartilhar comprovante")
        val fechar = lugar("Fechar")
        assertTrue("espaço: ${fechar.top - compartilhar.bottom}", fechar.top - compartilhar.bottom >= FrilaEspacamento.item)
        assertEquals(compartilhar.left, fechar.left)
        assertEquals(compartilhar.right, fechar.right)
        assertEquals("o código alinha com o resto", lugar("Horário do registro").left, lugar("Código verificador").left)
    }
}
