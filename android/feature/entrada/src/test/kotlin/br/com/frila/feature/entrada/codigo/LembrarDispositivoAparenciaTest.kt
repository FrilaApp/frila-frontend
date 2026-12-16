package br.com.frila.feature.entrada.codigo

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class LembrarDispositivoAparenciaTest {
    @get:Rule val tela = createComposeRule()

    private fun conferir(escuro: Boolean) {
        val cliente = ClienteSupabase("https://exemplo.supabase.co", "chave-teste", engine = MockEngine { respond("{}") })
        val escopo = CoroutineScope(Dispatchers.Default)
        try {
            val vm = CodigoViewModel("captura@frila.test", ServicoAutenticacao(cliente), ArmazenamentoDeSessaoEmMemoria(), escopo = escopo)
            tela.setContent { FrilaTheme(temaEscuro = escuro) { TelaCodigo(vm, aoAutenticar = {}) } }
            val controle = tela.onNodeWithTag("codigo-lembrar-dispositivo")
            controle.performScrollTo().assertIsOff().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            capturar(escuro, false)
            controle.performClick().assertIsOn()
            capturar(escuro, true)
            controle.performClick().assertIsOff()
        } finally {
            escopo.cancel()
        }
    }

    private fun capturar(escuro: Boolean, marcado: Boolean) {
        val pasta = System.getenv("FRILA_CAPTURAS_DIR") ?: return
        tela.waitForIdle()
        val limites = tela.onNodeWithTag("codigo-lembrar-dispositivo").fetchSemanticsNode().boundsInRoot
        val vista = (tela.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        // Só a linha do controle: nenhum código ou e-mail na captura.
        val bitmap = Bitmap.createBitmap(limites.width.roundToInt(), limites.height.roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-limites.left, -limites.top)
        vista.draw(canvas)
        val etapa = System.getenv("FRILA_CAPTURAS_ETAPA") ?: "depois"
        val arquivo = File(pasta, "android-${if (escuro) "escuro" else "claro"}-${if (marcado) "marcado" else "desmarcado"}-$etapa.png")
        arquivo.parentFile?.mkdirs()
        arquivo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun claro() = conferir(false)
    @Test fun escuro() = conferir(true)
}
