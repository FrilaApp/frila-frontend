package br.com.frila.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.feature.perfil.AtalhoHistorico
import br.com.frila.feature.perfil.EstadoHistorico
import br.com.frila.feature.perfil.FormatoExportacao
import br.com.frila.feature.perfil.HistoricoDeTurnosViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.mockk
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

private val moduloLocalizacaoDoGrafoDoHistoricoDaCasa = module {
    single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
}

/**
 * rUFapFEL: o grafo real liga `HistoricoDeTurnosViewModel` ao id da casa. Com o id como parâmetro, o extrato sai de
 * `meus_turnos?estabelecimento_id=<id>` e só em CSV; sem ele, é o do profissional (`meus_turnos` sem o parâmetro, CSV e PDF).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinGrafoHistoricoDaCasaTest : KoinTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val consultas = CopyOnWriteArrayList<String>()
    private val viewModels = mutableListOf<ViewModel>()
    @Volatile
    private var diaDoTurno: LocalDate? = null

    private val turnoJson = """
        [{"id": "t1", "posicao_id": "posicao-t1",
          "vaga": {"id": "vaga-t1", "funcao": "Garçom", "local": "CLS 405 Bloco C", "regiao_administrativa": "Plano Piloto",
                   "inicio_em": "__INICIO__", "fim_em": "__INICIO__", "valor_centavos": 16000},
          "contraparte": {"id": "p1", "tipo": "profissional", "nome": "Ana",
                          "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}},
          "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": null, "checkin_tipo": null, "checkin_distancia_m": null,
          "checkin_confirmado_em": null, "checkout_em": null, "checkout_distancia_m": null, "verificacao": "verificado",
          "valor_acordado_centavos": 16000, "pode_avaliar": false, "estado": "cumprida", "avaliacao": null, "cancelamento": null}]
    """.trimIndent()

    @BeforeEach
    fun antes() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val cliente = clienteSupabaseDeTeste(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { request ->
                consultas += request.url.toString()
                // Meio-dia em Brasília na data do teste: casa exatamente com o intervalo de 1 dia escolhido no ViewModel.
                val fuso = ZoneId.of("America/Sao_Paulo")
                val data = diaDoTurno ?: LocalDate.now(fuso)
                val inicio = data.atTime(12, 0).atZone(fuso).toInstant().toString()
                respond(turnoJson.replace("__INICIO__", inicio), HttpStatusCode.OK, json)
            },
        )
        startKoin {
            modules(
                listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacaoDoGrafoDoHistoricoDaCasa, moduloFeatures) +
                    module { single { ServicoTurnos { cliente } } },
            )
        }
    }

    @AfterEach
    fun depois() {
        runBlocking {
            viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() }
            viewModels.clear()
        }
        encerrarOsClientesDoTeste()
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `com o id da casa o grafo oferece CSV e PDF e le meus_turnos pelo estabelecimento_id no CSV`() = runBlocking {
        val vm = get<HistoricoDeTurnosViewModel> { parametersOf("casa-1") }.also { viewModels += it }
        val pasta = Files.createTempDirectory("hist-casa").toFile()
        try {
            // Intervalo explícito de 1 dia relativo à data do ViewModel: evita exceder o limite funcional de 30 dias
            // quando `ESTE_MES` cai no dia 31 de um mês de 31 dias, preservando o grafo real e a regra de 30 dias.
            val hoje = vm.estado.value.hoje
            diaDoTurno = hoje
            vm.escolher(AtalhoHistorico.INTERVALO)
            vm.escolherInicio(hoje)
            vm.escolherFim(hoje)
            vm.escolher(FormatoExportacao.CSV)
            vm.exportar(pasta)
            // `exportar` lança em viewModelScope e a rede simulada responde em outra thread: aguarda o término via StateFlow.
            withTimeout(5_000) {
                vm.estado.first {
                    it.arquivoParaCompartilhar != null || it.estado is EstadoHistorico.Erro || it.estado == EstadoHistorico.SemTurnos
                }
            }

            assertEquals(listOf(FormatoExportacao.CSV, FormatoExportacao.PDF), vm.formatosDisponiveis)
            assertTrue(consultas.any { it.contains("meus_turnos") && it.contains("estabelecimento_id=casa-1") }, "esperava estabelecimento_id=casa-1 em $consultas")
            assertTrue(vm.estado.value.arquivoParaCompartilhar?.name?.endsWith(".csv") == true)
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `sem o id o grafo entrega o historico do profissional, CSV e PDF`() {
        val vm = get<HistoricoDeTurnosViewModel>().also { viewModels += it }

        assertEquals(listOf(FormatoExportacao.CSV, FormatoExportacao.PDF), vm.formatosDisponiveis)
    }
}
