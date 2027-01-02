package br.com.frila.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.feature.turnos.contratante.CodigoDaCasaViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O modelo do código de chegada da casa vive mais que a tela: ele chama a tela que está aberta, e nenhuma que já saiu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReleituraDaCasaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var naTela by mutableStateOf(true)
    private var releituras = 0
    private var modelo: CodigoDaCasaViewModel? = null

    private val modulo = module {
        viewModel { (turnoId: String, aoConfirmar: (() -> Unit)?) ->
            CodigoDaCasaViewModel(
                turnoId = turnoId,
                gerar = {
                    Result.failure(ErroDaApi(CodigoErroAPI.CHECKIN_JA_CONFIRMADO, "checkin_ja_confirmado", null, "ja confirmado"))
                },
                aoConfirmar = aoConfirmar,
            )
        }
    }

    private fun montar(): CodigoDaCasaViewModel {
        rule.setContent {
            KoinApplication(application = { modules(modulo) }) {
                if (naTela) modelo = codigoDaCasaDoTurno(habilitado = true, turnoId = "t1", aoConfirmar = { releituras++ })
            }
        }
        rule.waitForIdle()
        return modelo!!
    }

    private fun mostrar(aTela: Boolean) {
        rule.runOnIdle { naTela = aTela }
        rule.waitForIdle()
    }

    /** O servidor responde que a presença já está confirmada, e o modelo avisa quem lhe deu a função. */
    private fun oModeloDescobreAConfirmacao(doModelo: CodigoDaCasaViewModel) {
        rule.runOnIdle { runBlocking { doModelo.carregar() } }
        rule.waitForIdle()
    }

    @Test
    fun `a tela aberta e relida`() {
        val doModelo = montar()

        oModeloDescobreAConfirmacao(doModelo)

        assertEquals(1, releituras)
    }

    @Test
    fun `a tela que saiu nao e mais chamada`() {
        val doModelo = montar()
        mostrar(false)

        oModeloDescobreAConfirmacao(doModelo)

        assertEquals(0, releituras)
    }

    @Test
    fun `ao voltar, a tela volta a ser relida`() {
        val doModelo = montar()
        mostrar(false)
        mostrar(true)

        oModeloDescobreAConfirmacao(doModelo)

        assertEquals(1, releituras)
    }
}
