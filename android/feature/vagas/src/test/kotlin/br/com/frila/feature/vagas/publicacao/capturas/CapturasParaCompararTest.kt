package br.com.frila.feature.vagas.publicacao.capturas

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.EscalaPublicadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.core.rede.ValorParaCompararDto
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.escala.TelaEscalaDeEvento
import br.com.frila.feature.vagas.escala.capturas.capturar
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import br.com.frila.feature.vagas.publicacao.TelaPublicarVaga
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Prints do bloco "Para comparar" nas duas telas. Sem `FRILA_CAPTURAS_DIR`, só confere que a tela desenha. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class CapturasParaCompararTest {

    @get:Rule
    val compose = createComposeRule()

    private val base: Instant = Instant.parse("2026-12-28T15:00:00Z")
    private val casa = EstabelecimentoDaVaga("e1", "CLS 408, Bloco B, Loja 12", "Plano Piloto", CoordenadaDto(-15.7942, -47.8822))
    private val funcoes = listOf(FuncaoDto("f1", "garçom", "Salão"))
    private val tabela = listOf(
        ValorParaCompararDto(
            "f1", "Para comparar: garçom em serviço de bufê no DF", 17_800, 25_200, 7,
            "https://sindhobar.com.br/wp-content/uploads/2026/06/CCT-2026-2028.pdf", "2099-04-30",
        ),
    )

    private fun publicar(horas: Long, valor: String = "") {
        val vm = PublicarVagaViewModel(
            casa, { funcoes }, { VagaPublicadaDto("v", listOf("p")) }, relogio = { base },
            escopo = CoroutineScope(Dispatchers.Unconfined), lerValoresParaComparar = { tabela },
        )
        compose.setContent { FrilaTheme(temaEscuro = false) { TelaPublicarVaga(vm, aoPublicar = {}, aoVoltar = {}) } }
        compose.runOnIdle {
            vm.escolherFuncao("f1")
            vm.editarFim(vm.estado.value.inicio.plus(Duration.ofHours(horas)))
            vm.editarValor(valor)
        }
        compose.onNodeWithText("Ver a fonte").performScrollTo()
    }

    private fun escala(horas: Long) {
        val vm = EscalaDeEventoViewModel(
            casa, { funcoes }, { EscalaPublicadaDto("ev", emptyList()) }, relogio = { base },
            escopo = CoroutineScope(Dispatchers.Unconfined), lerValoresParaComparar = { tabela },
        )
        compose.setContent { FrilaTheme(temaEscuro = false) { TelaEscalaDeEvento(vm, aoConcluir = {}, aoVoltar = {}) } }
        compose.runOnIdle {
            val item = vm.estado.value.itens.single()
            vm.escolherFuncao(item.id, "f1")
            vm.editarFim(item.id, item.inicio.plus(Duration.ofHours(horas)))
        }
        compose.onNodeWithText("Ver a fonte").performScrollTo()
    }

    @Test
    fun `publicar vaga`() {
        publicar(horas = 6)
        compose.capturar("2026-12-24-android-publicar-vaga")
    }

    @Test
    fun `publicar vaga com turno longo e valor baixo`() {
        publicar(horas = 9, valor = "40")
        compose.capturar("2026-12-24-android-publicar-vaga-turno-longo")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2f)
    fun `publicar vaga com letra grande em tela pequena`() {
        publicar(horas = 9)
        compose.capturar("2026-12-24-android-publicar-vaga-letra-grande")
    }

    @Test
    fun `escala`() {
        escala(horas = 6)
        compose.capturar("2026-12-24-android-escala")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2f)
    fun `escala com letra grande em tela pequena`() {
        escala(horas = 9)
        compose.capturar("2026-12-24-android-escala-letra-grande")
    }
}
