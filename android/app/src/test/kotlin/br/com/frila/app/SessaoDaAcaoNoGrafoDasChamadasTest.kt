package br.com.frila.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel
import br.com.frila.feature.chamadas.casa.ChamadaDiretaViewModel
import br.com.frila.feature.chamadas.casa.ChamarOutraPessoaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

/** Cada ação usa a sessão de quem a pediu. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessaoDaAcaoNoGrafoDasChamadasTest : KoinTest {

    private val servidorVazio = module {
        single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
        single {
            GestorClienteKtor {
                ClienteSupabase(
                    "https://frila.supabase.co", "chave-teste",
                    engine = MockEngine { respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
                )
            }
        }
    }

    @BeforeEach
    fun antesDeCada() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        startKoin { modules(moduloSeguranca, moduloRede, moduloNotificacoes, moduloFeatures, moduloDestinoDaConta, servidorVazio) }
    }

    @AfterEach
    fun depoisDeCada() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `as telas das chamadas recebem a sessao de quem pede`() {
        val vaga = VagaNoPainelDto(
            vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-20T22:00:00Z", "2026-11-21T02:00:00Z", 18_000),
            modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
            posicoes = listOf(PosicaoNoPainelDto(id = "p1", estado = "aberta", emAtraso = false)),
        )
        val telas = listOf<ViewModel>(
            get<ChamadaDiretaViewModel> { parametersOf("pro-1", "casa", null, null) },
            get<ChamarOutraPessoaViewModel> { parametersOf(vaga, "casa") },
            get<AcompanharChamadasViewModel> { parametersOf("v1") },
        )

        telas.forEach {
            val campo = it.javaClass.getDeclaredField("sessaoDaAcao").apply { isAccessible = true }
            assertTrue(campo.get(it) != null, "${it.javaClass.simpleName}: cada ação usa a sessão de quem a pediu")
        }
        telas.forEach { it.viewModelScope.cancel() }
    }
}
