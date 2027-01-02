package br.com.frila.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.feature.chamadas.profissional.EditarServicosViewModel
import br.com.frila.feature.chamadas.profissional.PreferenciasChamadaViewModel
import br.com.frila.feature.perfil.ApresentacaoERegioesViewModel
import br.com.frila.feature.perfil.FuncoesEHorariosViewModel
import br.com.frila.feature.perfil.PontoBaseViewModel
import br.com.frila.feature.suporte.BloqueiosViewModel
import br.com.frila.feature.suporte.DenunciaViewModel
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
class SessaoDaAcaoNoGrafoTest : KoinTest {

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
    fun `as telas que enviam recebem a sessao de quem pede`() {
        val telas = listOf<ViewModel>(
            get<DenunciaViewModel> { parametersOf(TipoDeAlvo.PROFISSIONAL, "alvo-sintetico") },
            get<BloqueiosViewModel>(),
            get<ApresentacaoERegioesViewModel>(),
            get<FuncoesEHorariosViewModel>(),
            get<PontoBaseViewModel>(),
            get<EditarServicosViewModel>(),
            get<PreferenciasChamadaViewModel>(),
            get<BuscaDeProfissionaisViewModel> { parametersOf("casa") },
        )

        telas.forEach {
            val campo = it.javaClass.getDeclaredField("sessaoDaAcao").apply { isAccessible = true }
            assertTrue(campo.get(it) != null, "${it.javaClass.simpleName}: cada ação usa a sessão de quem a pediu")
        }
        telas.forEach { it.viewModelScope.cancel() }
    }
}
