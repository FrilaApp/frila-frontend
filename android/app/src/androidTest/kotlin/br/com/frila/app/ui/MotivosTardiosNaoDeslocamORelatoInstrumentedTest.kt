package br.com.frila.app.ui

import android.os.ParcelFileDescriptor
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.feature.suporte.ConteudoDenuncia
import br.com.frila.feature.suporte.EstadoDenuncia
import br.com.frila.feature.suporte.TextosDenunciaUrgente
import br.com.frila.feature.suporte.perguntasUrgentes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A configuração chega com o teclado aberto no relato: o campo em uso não sai do lugar. */
@RunWith(AndroidJUnit4::class)
class MotivosTardiosNaoDeslocamORelatoInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private var estado by mutableStateOf(EstadoDenuncia(motivo = MotivoDenuncia.ASSEDIO))

    private fun executar(comando: String) {
        val saida = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(comando)
        ParcelFileDescriptor.AutoCloseInputStream(saida).use { it.readBytes() }
    }

    private fun tecladoAberto(janela: View): Boolean {
        var aberto = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            aberto = ViewCompat.getRootWindowInsets(janela)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return aberto
    }

    @Test
    fun comOTecladoAbertoOsMotivosQueChegamNaoMovemORelato() {
        executar("settings put secure show_ime_with_hard_keyboard 1")
        compose.setContent {
            FrilaTheme {
                ConteudoDenuncia(
                    estado = estado,
                    associadaAoTurno = false,
                    associadaAChamada = false,
                    aoEscolherMotivo = {},
                    aoEditarRelato = { estado = estado.copy(relato = it) },
                    aoEnviar = {},
                    aoAbrirBloqueio = {},
                    aoCancelarBloqueio = {},
                    aoConfirmarBloqueio = {},
                    aoFechar = {},
                    aoLigar = {},
                )
            }
        }
        val relato = compose.onNode(hasSetTextAction())
        relato.performScrollTo().performClick()
        relato.performTextInput("Relato de teste.")
        val janela = (relato.fetchSemanticsNode().root as ViewRootForTest).view
        compose.waitUntil(10_000) { tecladoAberto(janela) }
        compose.waitForIdle()
        val antes = relato.getBoundsInRoot()

        estado = estado.copy(urgente = perguntasUrgentes(TipoDeAlvo.PROFISSIONAL, null, null, temFoto = false).copy(noFim = true))
        compose.waitForIdle()

        compose.onNodeWithText(TextosDenunciaUrgente.motivo(MotivoDenuncia.CONTEUDO_INTIMO)).assertExists()
        assertEquals(antes, relato.getBoundsInRoot())
        assertEquals("Relato de teste.", estado.relato)
    }
}
