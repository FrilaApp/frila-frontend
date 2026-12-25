package br.com.frila.feature.vagas.capturas

import androidx.compose.ui.test.junit4.createComposeRule
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.detalhe.SituacaoTurnoDaVaga
import br.com.frila.feature.vagas.detalhe.TelaDetalheVaga
import br.com.frila.feature.vagas.detalhe.TextosDaFaixaDoModo
import br.com.frila.feature.vagas.detalhe.TextosDaVagaIndisponivel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Capturas do D63 (vaga fechada com turno em NAO_SEI e vaga fechada com turno confirmado).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class CapturasJaConfirmadoTest {

    @get:Rule
    val compose = createComposeRule()

    private val vagaDaLista = VagaAbertaDto(
        id = "vaga-d63-1",
        funcao = FuncaoDto(id = "f1", nome = "Garçom", categoria = "salao"),
        estabelecimento = PerfilPublicoDto(
            id = "est-1",
            tipo = "estabelecimento",
            nome = "Restaurante Panelinha",
            reputacao = ReputacaoDto(30, 28, null, 28, 28),
        ),
        inicioEm = "2026-11-21T18:00:00Z",
        fimEm = "2026-11-22T00:00:00Z",
        local = "CLN 402 Bloco B",
        regiaoAdministrativa = "Asa Norte",
        distanciaKm = 2.5,
        valorCentavos = 18000,
        posicoesAbertas = 1,
        inclusos = InclusosDto(incluiRefeicao = true, incluiTransporte = false, exigeMaterialProprio = false),
        modo = "urgencia",
    )

    private val detalheFechado = VagaDto(
        id = "vaga-d63-1",
        funcao = vagaDaLista.funcao,
        estabelecimento = vagaDaLista.estabelecimento,
        inicioEm = vagaDaLista.inicioEm,
        fimEm = vagaDaLista.fimEm,
        local = vagaDaLista.local,
        regiaoAdministrativa = vagaDaLista.regiaoAdministrativa,
        ponto = CoordenadaDto(-15.76, -47.88),
        distanciaKm = vagaDaLista.distanciaKm,
        valorCentavos = vagaDaLista.valorCentavos,
        posicoes = 2,
        posicoesAbertas = 0,
        inclusos = vagaDaLista.inclusos,
        responsavelLocal = "Carlos Silva",
        modo = vagaDaLista.modo,
        estado = "preenchida",
        oculta = false,
        publicadoEm = "2026-11-20T12:00:00Z",
    )

    private fun servicoFechado() = ServicoVagas(
        ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine {
                respond(
                    ClienteSupabase.jsonFrila.encodeToString(VagaDto.serializer(), detalheFechado),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ),
    )

    @Test
    fun `vaga fechada com turno NAO_SEI`() {
        val vm = DetalheVagaViewModel(
            vaga = vagaDaLista,
            servicoVagas = servicoFechado(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { throw IOException("sem rede") },
        )
        compose.setContent { FrilaTheme(temaEscuro = false) { TelaDetalheVaga(viewModel = vm) } }
        compose.waitUntil(5_000) {
            vm.estado.value.detalheIndisponivel && vm.estado.value.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(TextosDaVagaIndisponivel.VER_MEUS_TURNOS)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.capturar("01-vaga-fechada-turno-nao-sei")
    }

    @Test
    fun `vaga fechada com turno confirmado`() {
        val vm = DetalheVagaViewModel(
            vaga = vagaDaLista,
            servicoVagas = servicoFechado(),
            escopo = CoroutineScope(Dispatchers.Main),
            buscarTurnoConfirmado = { "turno-1" },
        )
        compose.setContent { FrilaTheme(temaEscuro = false) { TelaDetalheVaga(viewModel = vm) } }
        compose.waitUntil(5_000) {
            vm.estado.value.detalheIndisponivel && vm.estado.value.situacaoTurno == SituacaoTurnoDaVaga.SIM
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(TextosDaFaixaDoModo.CONFIRMADO)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.capturar("02-vaga-fechada-turno-confirmado")
    }
}
