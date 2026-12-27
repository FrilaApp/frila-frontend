package br.com.frila.feature.turnos

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import br.com.frila.core.designsystem.componentes.ContornoDeFocoVisivelFrila
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h800dp")
class TelaMeusTurnosFocoTest {

    @get:Rule
    val compose = createComposeRule()

    private val provedorDeLocalizacaoFalso = object : ProvedorDeLocalizacao {
        override suspend fun obterCoordenadaAtual(): Coordenada? = null
        override fun temPermissaoDeLocalizacao(): Boolean = false
        override fun isGpsAtivado(): Boolean = false
    }

    private fun item(id: String, indice: Int, estado: String = "confirmada"): ItemTurno = ItemTurno(
        turnoId = id,
        posicaoId = "pos-$id",
        inicio = Instant.parse("2026-12-28T21:00:00Z").plusSeconds(indice * 86_400L),
        fim = Instant.parse("2026-12-29T02:00:00Z").plusSeconds(indice * 86_400L),
        funcaoNome = "Garçom $indice",
        estabelecimentoNome = "Casa $id",
        dataHorarioFormatado = "Seg 28/12 · 18:00–23:00",
        valorFormatado = "R$ 180",
        estado = estado,
    )

    private fun criarCheckin(turnoId: String): CheckinViewModel {
        val cliente = ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { respond("") })
        return CheckinViewModel(
            turnoId = turnoId,
            coordenadaDaVaga = null,
            servicoTurnos = ServicoTurnos(cliente),
            provedorDeLocalizacao = provedorDeLocalizacaoFalso,
        )
    }

    private fun viewModelCom(fluxo: MutableStateFlow<EstadoMeusTurnos>): MeusTurnosViewModel =
        mockk(relaxed = true) {
            every { estado } returns fluxo
            every { aoSelecionarAba(any()) } answers {
                val aba = firstArg<AbaDeTurnos>()
                fluxo.value = fluxo.value.copy(abaSelecionada = aba)
                Unit
            }
            every { carregarMaisHistorico() } answers {
                fluxo.value = fluxo.value.copy(paginaHistorico = fluxo.value.paginaHistorico + 1)
                null
            }
        }

    @Test
    fun `abre no turno pedido em agendados, rola ate o cartao e leva o foco`() {
        val agendados = (1..12).map { item("t-$it", it) }
        val fluxo = MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.SUCESSO, agendados = agendados))
        val vm = viewModelCom(fluxo)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "t-12")
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("cartao-turno-t-12").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("cartao-turno-t-12").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-t-12").assertIsFocused()
        compose.onNodeWithTag("cartao-turno-t-12").assert(SemanticsMatcher.expectValue(ContornoDeFocoVisivelFrila, true))
    }

    @Test
    fun `abre no grupo historico e carrega pagina seguinte quando o turno esta fora da primeira fatia`() {
        val agendados = listOf(item("ag-1", 1))
        val historico = (1..12).map { item("h-$it", it, estado = "cumprida") }
        val fluxo = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = agendados,
                historicoCompleto = historico,
            ),
        )
        val vm = viewModelCom(fluxo)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "h-12")
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("cartao-turno-h-12").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Histórico").assertIsSelected()
        compose.onNodeWithTag("cartao-turno-h-12").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-h-12").assertIsFocused()
    }

    @Test
    fun `sem turnoId tudo fica igual ao comportamento atual, no topo de agendados sem focar cartao`() {
        val agendados = (1..12).map { item("t-$it", it) }
        val fluxo = MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.SUCESSO, agendados = agendados))
        val vm = viewModelCom(fluxo)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) })
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText("Agendados").assertIsSelected()
        compose.onNodeWithTag("cartao-turno-t-1").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-t-1").assert(semFoco())
    }

    @Test
    fun `turno ausente abre a lista normal sem erro nem espera infinita`() {
        val agendados = listOf(item("t-1", 1), item("t-2", 2))
        val fluxo = MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.SUCESSO, agendados = agendados))
        val vm = viewModelCom(fluxo)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "t-cancelado")
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag("cartao-turno-t-1").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-t-1").assert(semFoco())
    }

    private fun semFoco(): SemanticsMatcher = SemanticsMatcher("sem foco") { node ->
        node.config.getOrElseNullable(SemanticsProperties.Focused) { false } == false
    }

    @Test
    fun `lista ainda carregando nao trava e rola com foco assim que o turno chega`() {
        val agendados = (1..10).map { item("t-$it", it) }
        val fluxo = MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.CARREGANDO))
        val vm = viewModelCom(fluxo)

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "t-10")
            }
        }

        compose.waitForIdle()
        fluxo.value = EstadoMeusTurnos(status = StatusMeusTurnos.SUCESSO, agendados = agendados)

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("cartao-turno-t-10").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("cartao-turno-t-10").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-t-10").assertIsFocused()
    }

    @Test
    fun `rola e foca uma vez so sem repetir ao atualizar lista ou restaurar estado`() {
        val agendados = (1..10).map { item("t-$it", it) }
        val fluxo = MutableStateFlow(EstadoMeusTurnos(status = StatusMeusTurnos.SUCESSO, agendados = agendados))
        val vm = viewModelCom(fluxo)
        val restorationTester = StateRestorationTester(compose)

        restorationTester.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "t-10")
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("cartao-turno-t-10").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("cartao-turno-t-10").assertIsFocused()

        // Pessoa rola de volta ao topo e a lista é atualizada: não pode pular de volta para t-10.
        compose.onNodeWithTag("lista-de-turnos").performScrollToIndex(0)
        compose.waitForIdle()
        fluxo.value = fluxo.value.copy(agendados = agendados + item("t-11", 11))
        compose.waitForIdle()
        compose.onNodeWithTag("cartao-turno-t-1").assertIsDisplayed()

        // Simula rotação / volta de outra tela restaurando o estado salvo.
        restorationTester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithTag("cartao-turno-t-1").assertIsDisplayed()
        compose.onAllNodesWithTag("cartao-turno-t-10").fetchSemanticsNodes().firstOrNull()?.let {
            compose.onNodeWithTag("cartao-turno-t-10").assertIsNotFocused()
        }
    }

    @Test
    fun `toque em aba durante o carregamento paginado cancela o alvo e nao puxa de volta`() {
        val agendados = listOf(item("ag-1", 1))
        val historico = (1..12).map { item("h-$it", it, estado = "cumprida") }
        val fluxo = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.AGENDADOS,
                agendados = agendados,
                historicoCompleto = historico,
            ),
        )
        val vm: MeusTurnosViewModel = mockk(relaxed = true) {
            every { estado } returns fluxo
            every { aoSelecionarAba(any()) } answers {
                fluxo.value = fluxo.value.copy(abaSelecionada = firstArg())
                Unit
            }
            every { carregarMaisHistorico() } answers {
                fluxo.value = fluxo.value.copy(carregandoMaisHistorico = true)
                null
            }
        }

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "h-12")
            }
        }

        compose.waitUntil(5_000) {
            fluxo.value.abaSelecionada == AbaDeTurnos.HISTORICO && fluxo.value.carregandoMaisHistorico
        }

        compose.onNodeWithText("Agendados").performClick()
        compose.waitForIdle()

        // Página seguinte do Histórico termina de chegar depois da escolha da pessoa.
        fluxo.value = fluxo.value.copy(carregandoMaisHistorico = false, paginaHistorico = 2)
        compose.waitForIdle()

        compose.onNodeWithText("Agendados").assertIsSelected()
        compose.onNodeWithTag("cartao-turno-ag-1").assertIsDisplayed()
        compose.onAllNodesWithTag("cartao-turno-h-12").fetchSemanticsNodes().firstOrNull()?.let {
            compose.onNodeWithTag("cartao-turno-h-12").assert(semFoco())
        }
    }

    @Test
    fun `rolagem com o dedo antes do foco cancela o alvo e nao puxa quando a pagina chega`() {
        val historico = (1..12).map { item("h-$it", it, estado = "cumprida") }
        val fluxo = MutableStateFlow(
            EstadoMeusTurnos(
                status = StatusMeusTurnos.SUCESSO,
                abaSelecionada = AbaDeTurnos.HISTORICO,
                historicoCompleto = historico,
            ),
        )
        val vm: MeusTurnosViewModel = mockk(relaxed = true) {
            every { estado } returns fluxo
            every { aoSelecionarAba(any()) } answers {
                fluxo.value = fluxo.value.copy(abaSelecionada = firstArg())
                Unit
            }
            every { carregarMaisHistorico() } answers {
                fluxo.value = fluxo.value.copy(carregandoMaisHistorico = true)
                null
            }
        }

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "h-12")
            }
        }

        compose.waitUntil(5_000) { fluxo.value.carregandoMaisHistorico }

        compose.onNodeWithTag("lista-de-turnos").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -120f))
            up()
        }
        compose.waitForIdle()

        fluxo.value = fluxo.value.copy(carregandoMaisHistorico = false, paginaHistorico = 2)
        compose.waitForIdle()

        compose.onAllNodesWithTag("cartao-turno-h-12").fetchSemanticsNodes().firstOrNull()?.let {
            compose.onNodeWithTag("cartao-turno-h-12").assert(semFoco())
        }
        compose.onNodeWithTag("cartao-turno-h-12").assertDoesNotExist()
        compose.onNodeWithTag("cartao-turno-h-2").assertIsDisplayed()
    }

    @Test
    fun `com MeusTurnosViewModel real carrega paginas ate turno cancelado antigo no historico e rola com foco`() {
        fun dto(id: String, estado: String, inicio: String, fim: String) = """
            {
              "id": "$id",
              "posicao_id": "pos-$id",
              "vaga": {
                "id": "vaga-$id",
                "funcao": "garçom",
                "local": "SCS Quadra 2, Bloco B",
                "regiao_administrativa": "Plano Piloto",
                "inicio_em": "$inicio",
                "fim_em": "$fim",
                "valor_centavos": 18000
              },
              "contraparte": {
                "id": "e1",
                "tipo": "estabelecimento",
                "nome": "Bar Ciclo",
                "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}
              },
              "contato_visivel_ate": null,
              "a_caminho_em": null,
              "checkin_em": null,
              "checkin_tipo": null,
              "checkin_distancia_m": null,
              "checkin_confirmado_em": null,
              "checkout_em": null,
              "checkout_distancia_m": null,
              "verificacao": "pendente",
              "valor_acordado_centavos": 18000,
              "pode_avaliar": false,
              "estado": "$estado",
              "avaliacao": null,
              "cancelamento": ${if (estado == "cancelada") """{"causa":"contratante_cancelou","falta":false,"cancelada_em":"2026-12-28T12:00:00Z"}""" else "null"}
            }
        """.trimIndent()

        val lista = buildList {
            add(dto("ag-1", "confirmada", "2027-01-27T21:00:00Z", "2027-01-28T01:00:00Z"))
            (1..24).forEach { i ->
                add(dto("h-$i", "cancelada", "2026-12-29T13:00:00Z", "2026-12-29T15:00:00Z"))
            }
            add(dto("h-antigo-cancelado", "cancelada", "2027-01-07T13:00:00Z", "2027-01-07T15:00:00Z"))
        }
        val turnosJson = lista.joinToString(prefix = "[", postfix = "]")
        val cliente = ClienteSupabase(
            "https://frila.supabase.co",
            "chave-teste",
            engine = MockEngine {
                respond(
                    turnosJson,
                    io.ktor.http.HttpStatusCode.OK,
                    io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val vm = MeusTurnosViewModel(servicoTurnos = ServicoTurnos(cliente))
        vm.carregar()

        compose.setContent {
            FrilaTheme {
                TelaMeusTurnos(viewModel = vm, criarCheckinViewModel = { criarCheckin(it.turnoId) }, turnoId = "h-antigo-cancelado")
            }
        }

        compose.waitUntil(5_000) {
            vm.estado.value.status != StatusMeusTurnos.CARREGANDO
        }
        org.junit.Assert.assertEquals("erro=${vm.estado.value.mensagemErro}", StatusMeusTurnos.SUCESSO, vm.estado.value.status)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("cartao-turno-h-antigo-cancelado").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Histórico").assertIsSelected()
        compose.onNodeWithTag("cartao-turno-h-antigo-cancelado").assertIsDisplayed()
        compose.onNodeWithTag("cartao-turno-h-antigo-cancelado").assertIsFocused()
    }
}
