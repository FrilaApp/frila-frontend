package br.com.frila.feature.turnos

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.VagaResumoDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MeusTurnosCacheOfflineTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val pastaTemporaria = TemporaryFolder()

    private val agoraBase = Instant.parse("2026-12-22T15:00:00Z")

    private val provedorDeLocalizacaoFalso = object : ProvedorDeLocalizacao {
        override suspend fun obterCoordenadaAtual(): Coordenada? = null
        override fun temPermissaoDeLocalizacao(): Boolean = false
        override fun isGpsAtivado(): Boolean = false
    }

    private val turnoAgendado = TurnoDto(
        id = "turno-offline-1",
        posicaoId = "pos-offline-1",
        vaga = VagaResumoDto(
            id = "vaga-offline-1",
            funcao = "Garçom",
            local = "CLS 405 Bloco C",
            regiaoAdministrativa = "Plano Piloto",
            inicioEm = agoraBase.plusSeconds(1800).toString(),
            fimEm = agoraBase.plusSeconds(6 * 3600).toString(),
            valorCentavos = 16000,
        ),
        contraparte = PerfilPublicoDto(
            id = "casa-1",
            tipo = "estabelecimento",
            nome = "Bar do Zé",
            reputacao = ReputacaoDto(1, 1, turnosConsiderados = 1, turnosRealizados = 1),
        ),
        verificacao = "pendente",
        valorAcordadoCentavos = 16000,
        podeAvaliar = false,
        estado = "confirmada",
    )

    @Test
    fun reaberturaSemRedeExibeTurnoDoCacheEAvisoDeDadoGuardadoSemChamarQuemRecebe() {
        val arquivo = File(pastaTemporaria.root, "turnos.json")
        runBlocking {
            RepositorioTurnos(arquivo, agora = { agoraBase }) { listOf(turnoAgendado) }.listar()
        }

        var semRede = true
        var chamouQuemRecebe = 0
        val repoOffline = RepositorioTurnos(arquivo, agora = { agoraBase }) {
            if (semRede) {
                throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "Sem rede")
            }
            listOf(turnoAgendado)
        }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = MockEngine { respond("[]") })
        val vm = MeusTurnosViewModel(
            servicoTurnos = ServicoTurnos(cliente),
            escopo = CoroutineScope(Dispatchers.Default),
            quemRecebeDasVagas = QuemRecebeDasVagas {
                chamouQuemRecebe++
                QuemRecebeDasVagas.DetalheDoLocal("Dona Maria", null)
            },
            repositorioTurnos = repoOffline,
        )

        runBlocking { vm.carregar().join() }

        assertEquals(StatusMeusTurnos.SUCESSO, vm.estado.value.status)
        assertTrue(vm.estado.value.emCache)
        assertEquals(1, vm.estado.value.agendados.size)
        assertEquals(0, chamouQuemRecebe)
        assertEquals("Bar do Zé", vm.estado.value.agendados.first().quemRecebeNaTela)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(
                    viewModel = vm,
                    criarCheckinViewModel = { turno ->
                        CheckinViewModel(
                            turnoId = turno.turnoId,
                            coordenadaDaVaga = turno.pontoDaVaga,
                            servicoTurnos = ServicoTurnos(cliente),
                            provedorDeLocalizacao = provedorDeLocalizacaoFalso,
                        )
                    },
                    relogio = { agoraBase },
                )
            }
        }

        compose.onNodeWithTag("aviso-cache-turnos").assertIsDisplayed()
        compose.onNodeWithText(AVISO_CACHE_MEUS_TURNOS).assertIsDisplayed()
        compose.onAllNodesWithText("Bar do Zé", substring = true).onFirst().assertIsDisplayed()
        compose.onNodeWithText("Quem recebe: Bar do Zé").assertIsDisplayed()

        // Ao voltar a rede e atualizar, sai do modo cache e some o aviso.
        semRede = false
        runBlocking { vm.atualizar().join() }
        compose.waitForIdle()

        assertFalse(vm.estado.value.emCache)
        assertEquals(1, chamouQuemRecebe)
        compose.onNodeWithTag("aviso-cache-turnos").assertDoesNotExist()
    }
}
