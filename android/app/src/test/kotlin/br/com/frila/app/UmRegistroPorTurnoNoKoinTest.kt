package br.com.frila.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.feature.turnos.AcaoDePresenca
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.EstadoCheckin
import br.com.frila.feature.turnos.RegistrosEmAndamento
import br.com.frila.feature.turnos.StatusCheckin
import br.com.frila.feature.turnos.StatusCheckout
import br.com.frila.feature.turnos.ValidacaoDoCodigoViewModel
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.feature.chamadas.profissional.ChamadaRecebidaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.GuardaDaPublicacao
import br.com.frila.feature.vagas.publicacao.GuardaDaRepublicacao
import br.com.frila.feature.vagas.publicacao.RepublicacaoPendente
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

/** A trava de um registro por turno é uma só na sessão: os dois cartões a recebem, e sair da conta a esvazia. */
@OptIn(ExperimentalCoroutinesApi::class)
class UmRegistroPorTurnoNoKoinTest : KoinTest {

    private val localizacaoFalsa = module { single<ProvedorDeLocalizacao> { mockk(relaxed = true) } }

    private fun comOGrafo(vararg trocas: Module) = startKoin {
        modules(moduloSeguranca, moduloRede, moduloNotificacoes, localizacaoFalsa, moduloFeatures, moduloDestinoDaConta, *trocas)
    }

    /** Para as telas que leem ao abrir: um servidor de mentira que não tem nada. */
    private val servidorVazio = module {
        single {
            GestorClienteKtor {
                ClienteSupabase(
                    "https://frila.supabase.co", "chave-teste",
                    engine = MockEngine { respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
                )
            }
        }
    }

    /** As telas do grafo leem no escopo delas, que precisa de um `Main`. */
    @BeforeEach
    fun antesDeCada() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun depoisDeCada() {
        stopKoin()
        Dispatchers.resetMain()
    }

    private fun fechar(vararg telas: Any) = telas.forEach { (it as ViewModel).viewModelScope.cancel() }

    @Test
    fun `sair da conta solta os registros em andamento`() {
        comOGrafo()
        val registros = get<RegistrosEmAndamento>()
        assertTrue(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()))
        assertFalse(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()), "um registro por turno de cada vez")

        get<CacheVagasDaSessao>().limpar()

        assertTrue(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()))
    }

    @Test
    fun `o cartao de presenca e o campo do codigo recebem a mesma trava da sessao`() {
        comOGrafo()
        val registros = get<RegistrosEmAndamento>()
        val presenca = get<CheckinViewModel> { parametersOf("t1", null) }
        val codigo = get<ValidacaoDoCodigoViewModel> { parametersOf("t1", null, null) }

        assertSame(registros, campo(presenca, "registros"))
        assertSame(registros, campo(codigo, "registros"))
        fechar(presenca, codigo)
    }

    @Test
    fun `as telas que mandam usam o registro de pedidos da sessao, e sair da conta o esvazia`() {
        comOGrafo(servidorVazio)
        val envios = get<EnviosDaSessao>()
        val vaga = VagaAbertaDto(
            id = "v1",
            funcao = FuncaoDto(id = "f1", nome = "garçom", categoria = "Salão"),
            estabelecimento = PerfilPublicoDto(
                id = "e1", tipo = "estabelecimento", nome = "Casa sintética",
                reputacao = ReputacaoDto(positivas = 1, total = 1, turnosConsiderados = 1, turnosRealizados = 1),
            ),
            inicioEm = "2031-11-01T21:00:00Z", fimEm = "2031-11-02T03:00:00Z", local = "Endereço sintético",
            regiaoAdministrativa = "Região sintética", distanciaKm = 1.0, valorCentavos = 16_000, posicoesAbertas = 1,
            inclusos = InclusosDto(incluiRefeicao = false, incluiTransporte = false, exigeMaterialProprio = false),
            modo = "selecao",
        )
        val telas = listOf<Any>(
            get<DetalheVagaViewModel> { parametersOf(vaga) },
            get<ChamadaRecebidaViewModel> { parametersOf("c1") },
            get<MeusTurnosViewModel>(),
            get<br.com.frila.feature.vagas.painel.CancelarVagaViewModel> { parametersOf("v1", Instant.parse("2031-11-01T21:00:00Z")) },
            get<br.com.frila.feature.vagas.painel.MinhasVagasViewModel> { parametersOf("casa", null, null) },
            get<AcompanhamentoContratanteViewModel> {
                parametersOf(
                    ContextoDoTurnoContratante(
                        turnoId = "t1", funcao = "Garçom", local = "SQN 108", inicio = null, fim = null, profissional = null,
                        aCaminhoEm = null, checkinEm = null, checkinTipo = null, verificacao = "pendente", emAtraso = false,
                    ),
                )
            },
        )

        telas.forEach {
            val doPainel = it is br.com.frila.feature.vagas.painel.MinhasVagasViewModel
            assertSame(envios, campo(it, if (doPainel) "envios" else "registro"), "${it.javaClass.simpleName} usa o registro da sessão")
        }
        envios.enviar("item", Any()) { Envio(Envio.Situacao.FALHOU) }
        assertTrue(envios.de("item") != null)
        get<CacheVagasDaSessao>().limpar()
        assertTrue(envios.de("item") == null)
        fechar(*telas.toTypedArray())
    }

    @Test
    fun `publicar e republicar recebem as guardas da sessao, e sair da conta as esvazia`() {
        comOGrafo(servidorVazio)
        val publicacao = get<GuardaDaPublicacao>()
        val republicacao = get<GuardaDaRepublicacao>()
        val casa = EstabelecimentoDaVaga("casa", "Endereço sintético", "Região sintética", CoordenadaDto(0.0, 0.0))
        val telas = listOf<Any>(
            get<PublicarVagaViewModel> { parametersOf(casa) },
            get<br.com.frila.feature.vagas.painel.RepublicarVagaViewModel> { parametersOf("v1", false, java.time.Duration.ofHours(6)) },
        )
        assertSame(publicacao, campo(telas[0], "guarda"))
        assertSame(republicacao, campo(telas[1], "guarda"))
        val (_, geracao) = republicacao.abrir("v2")
        republicacao.manter("v2", RepublicacaoPendente("chave", Instant.EPOCH, Instant.EPOCH, "aviso"), geracao)
        assertTrue(republicacao.abrir("v2").first != null)

        get<CacheVagasDaSessao>().limpar()

        assertTrue(republicacao.abrir("v2").first == null)
        fechar(*telas.toTypedArray())
    }

    @Test
    fun `as telas que gravam recebem do grafo a sessao de quem toca`() {
        comOGrafo(servidorVazio)
        val casa = EstabelecimentoDaVaga("casa", "Endereço sintético", "Região sintética", CoordenadaDto(0.0, 0.0))
        val turnoDaCasa = ContextoDoTurnoContratante(
            turnoId = "t1", funcao = "Garçom", local = "SQN 108",
            inicio = Instant.parse("2031-11-12T21:00:00Z"), fim = Instant.parse("2031-11-13T03:00:00Z"),
            profissional = null, aCaminhoEm = null, checkinEm = null, checkinTipo = null, verificacao = "pendente",
            emAtraso = false,
        )
        val telas = listOf<Any>(
            get<CheckinViewModel> { parametersOf("t1", null) },
            get<ValidacaoDoCodigoViewModel> { parametersOf("t1", null, null) },
            get<br.com.frila.feature.turnos.AvaliacaoViewModel>(),
            get<br.com.frila.feature.vagas.painel.CancelarVagaViewModel> { parametersOf("v1", Instant.parse("2031-11-01T21:00:00Z")) },
            get<br.com.frila.feature.vagas.painel.RepublicarVagaViewModel> { parametersOf("v1", false, java.time.Duration.ofHours(6)) },
            get<MeusTurnosViewModel>(),
            get<PublicarVagaViewModel> { parametersOf(casa) },
            get<AcompanhamentoContratanteViewModel> { parametersOf(turnoDaCasa) },
        )

        telas.forEach { assertTrue(campo(it, "sessaoDaAcao") != null, "${it.javaClass.simpleName} recebe a sessão") }
        fechar(*telas.toTypedArray())
    }

    // ---- A fila e as leituras, ligadas como o app as liga, sem nenhum cartão aberto ----

    /**
     * Reenvia uma ação pelo sincronizador e pelo serviço de turnos de verdade e só então abre um cartão. [recusa] é o código
     * com que o servidor recusa o registro (nulo aceita); [turnos], o que `meus_turnos` responde.
     */
    private fun depoisDoReenvio(
        tipo: TipoAcaoPendente,
        recusa: String? = null,
        turnos: String = "[]",
        conferir: suspend (CheckinViewModel, RegistrosEmAndamento) -> Unit,
    ) = runBlocking<Unit> {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { pedido ->
            when {
                pedido.url.encodedPath.endsWith("/meus_turnos") -> respond(turnos, HttpStatusCode.OK, json)
                recusa != null -> respond("""{"code":"$recusa","message":"sintético"}""", HttpStatusCode.Conflict, json)
                else -> respond(
                    """{"turno_id":"t1","tipo":"manual","verificacao":"pendente","registrado_em":"2026-11-02T03:10:00Z","distancia_m":null}""",
                    HttpStatusCode.OK, json,
                )
            }
        }
        val fila = FilaDeAcoes(null)
        val registros = RegistrosEmAndamento()
        val conta = mockk<ServicoConta> { coEvery { minhaConta().id } returns "conta-sintetica" }
        val app = koinApplication {
            modules(moduloRede, module {
                single { GestorClienteKtor { ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine) } }
                single { conta }
                single { mockk<ServicoVagas>() }
                single { fila }
                single { registros }
                single { MarcasDaConta(null) }
            })
        }
        val escopo = CoroutineScope(Job() + Dispatchers.Default)
        try {
            fila.enfileirar(AcaoPendente(tipo, "conta-sintetica", "2026-11-02T03:10:00Z", turnoId = "t1"))
            app.koin.get<SincronizadorDeAcoes>().sincronizar()
            assertTrue(fila.pendentes().isEmpty(), "a passada resolveu a ação")
            val cartao = CheckinViewModel(
                turnoId = "t1", coordenadaDaVaga = null, servicoTurnos = app.koin.get<ServicoTurnos>(),
                provedorDeLocalizacao = mockk(relaxed = true), escopo = escopo, registros = registros,
            )
            conferir(cartao, registros)
        } finally {
            escopo.cancel()
            app.close()
        }
    }

    private suspend fun CheckinViewModel.esperarQue(o: String, condicao: (EstadoCheckin) -> Boolean) {
        withTimeoutOrNull(2_000) { estado.first { condicao(it) } } ?: fail<Unit>("não chegou: $o")
    }

    private val turnoComChegadaVerificadaESaida =
        """[{"id":"t1","posicao_id":"p1","vaga":{"id":"v1","funcao":"Garçom","local":"CLS 405","regiao_administrativa":"Plano Piloto",
            "inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z","valor_centavos":16000},
            "contraparte":{"id":"e1","tipo":"estabelecimento","nome":"Bar sintético","reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
            "valor_acordado_centavos":16000,"estado":"confirmada","verificacao":"verificado","pode_avaliar":false,
            "checkin_em":"2026-11-01T21:05:00Z","checkin_tipo":"geolocalizado","checkout_em":"2026-11-02T03:05:00Z"}]"""

    @Test
    fun `chegada aceita pela fila, o cartao novo a mostra com o comprovante`() = depoisDoReenvio(TipoAcaoPendente.CHECKIN) { cartao, _ ->
        cartao.esperarQue("o cartão novo mostrar a chegada pendente") {
            it.status == StatusCheckin.MANUAL_PENDENTE && it.comprovante?.registradoEm == Instant.parse("2026-11-02T03:10:00Z")
        }
    }

    @Test
    fun `saida aceita pela fila, o cartao novo a mostra`() = depoisDoReenvio(TipoAcaoPendente.CHECKOUT) { cartao, _ ->
        cartao.esperarQue("o cartão novo mostrar a saída") { it.checkout == StatusCheckout.FEITO }
    }

    @Test
    fun `chegada que o servidor ja tinha, o cartao novo mostra o que a conferencia leu`() = depoisDoReenvio(
        TipoAcaoPendente.CHECKIN, recusa = "fora_da_janela", turnos = turnoComChegadaVerificadaESaida,
    ) { cartao, registros ->
        cartao.esperarQue("o cartão novo mostrar a chegada verificada") {
            it.status == StatusCheckin.VERIFICADO && it.comprovante?.tipoVerificacao == TipoVerificacaoCheckin.GEOLOCALIZADO
        }
        assertFalse(registros.pegar("t1", AcaoDePresenca.CODIGO, Any()), "confirmada: o código não é mais pedido")
    }

    @Test
    fun `saida que o servidor ja tinha, o cartao novo a mostra`() = depoisDoReenvio(
        TipoAcaoPendente.CHECKOUT, recusa = "fora_da_janela", turnos = turnoComChegadaVerificadaESaida,
    ) { cartao, _ ->
        cartao.esperarQue("o cartão novo mostrar a saída") { it.checkout == StatusCheckout.FEITO }
    }

    @Test
    fun `recusada de vez pela fila, o turno volta a aceitar`() {
        depoisDoReenvio(TipoAcaoPendente.CHECKIN, recusa = "nao_encontrado") { _, registros ->
            assertTrue(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()))
        }
        depoisDoReenvio(TipoAcaoPendente.CHECKOUT, recusa = "nao_encontrado") { _, registros ->
            assertTrue(registros.pegar("t1", AcaoDePresenca.SAIDA, Any()))
        }
    }

    private fun campo(alvo: Any, nome: String): Any? =
        alvo.javaClass.getDeclaredField(nome).apply { isAccessible = true }.get(alvo)
}
