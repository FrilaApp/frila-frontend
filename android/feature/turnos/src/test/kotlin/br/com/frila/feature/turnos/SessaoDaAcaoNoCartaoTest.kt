package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.EventoDeTelemetria
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.sessaoDaAcao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Cada ação é enviada, guardada e mostrada para a sessão que a pediu. */
class SessaoDaAcaoNoCartaoTest {

    @TempDir lateinit var diretorio: File
    private val casa = Coordenada(-15.7942, -47.8822)
    private val fila by lazy { FilaDeAcoes(File(diretorio, "fila.json")) }
    private val marcas = MarcasDaConta(null)
    private val eventos = CopyOnWriteArrayList<EventoDeTelemetria>()

    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()

    private fun entrar(sessao: String, conta: String = "conta-a") {
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"$conta","session_id":"$sessao"}""".toByteArray())
        armazenamento.salvarSessao(Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-$sessao", "bearer", 3600))
    }

    private val pedidos = AtomicInteger()
    /** O que muda no aparelho durante o pedido. */
    @Volatile private var noServidor: () -> Unit = {}
    @Volatile private var semRede = false

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine {
            pedidos.incrementAndGet()
            noServidor()
            if (semRede) throw IOException("sem rede sintética")
            respond(
                """{"turno_id":"t1","tipo":"geolocalizado","verificacao":"verificado","registrado_em":"2026-11-01T21:05:00Z","codigo_disponivel":true}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }),
    )

    private class Gps(private val casa: Coordenada, preso: Boolean = true) : ProvedorDeLocalizacao {
        val portao = CompletableDeferred<Unit>().also { if (!preso) it.complete(Unit) }
        override suspend fun obterCoordenadaAtual() = casa
        override suspend fun lerParaCheckin(): LeituraDeLocalizacao {
            portao.await()
            return LeituraDeLocalizacao(casa, precisaoMetros = 10f, simulada = false)
        }
        override fun temPermissaoDeLocalizacao() = true
        override fun isGpsAtivado() = true
    }

    private fun cartao(gps: Gps) = CheckinViewModel(
        turnoId = "t1", coordenadaDaVaga = casa, servicoTurnos = servico, provedorDeLocalizacao = gps,
        instanteAtual = { Instant.parse("2026-11-01T21:05:00Z") }, escopo = CoroutineScope(Dispatchers.Unconfined),
        registrarEvento = { evento, _, _ -> eventos += evento }, filaDeAcoes = fila, contaAtual = { "conta-a" },
        marcas = marcas, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
    )

    private suspend fun terminar(trabalho: Job) = withTimeout(5_000) { trabalho.join() }

    @Test
    fun `o cartao envia o toque com a sessao conhecida`() = runBlocking<Unit> {
        val cartao = cartao(Gps(casa, preso = false))

        terminar(cartao.fazerCheckin())

        assertEquals(StatusCheckin.ERRO, cartao.estado.value.status)
        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.mensagemErro)
        assertEquals(0, pedidos.get())
        entrar("s1")
        terminar(cartao.fazerCheckin())
        assertEquals(1, pedidos.get())
    }

    /** O toque que não passa pela conferência da sessão: nada vai ao servidor nem à fila. */
    private suspend fun toqueSemConferir(acao: (CheckinViewModel) -> Job): CheckinViewModel {
        entrar("s1")
        val gps = Gps(casa)
        val cartao = cartao(gps)
        val trabalho = acao(cartao)

        entrar("s2")
        gps.portao.complete(Unit)
        terminar(trabalho)

        assertEquals(0, pedidos.get())
        assertTrue(fila.pendentes().isEmpty())
        return cartao
    }

    @Test
    fun `a chegada e da sessao do toque, e o cartao avisa`() = runBlocking<Unit> {
        val cartao = toqueSemConferir(CheckinViewModel::fazerCheckin)

        assertEquals(StatusCheckin.ERRO, cartao.estado.value.status)
        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.mensagemErro)
        terminar(cartao.fazerCheckin())
        assertEquals(1, pedidos.get())
    }

    @Test
    fun `a saida e da sessao do toque, e o cartao avisa`() = runBlocking<Unit> {
        val cartao = toqueSemConferir(CheckinViewModel::fazerCheckout)

        assertEquals(StatusCheckout.ERRO, cartao.estado.value.checkout)
        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.mensagemErroCheckout)
        terminar(cartao.fazerCheckout())
        assertEquals(1, pedidos.get())
    }

    @Test
    fun `sem rede, a fila guarda so na sessao do toque`() = runBlocking<Unit> {
        entrar("s1")
        semRede = true
        noServidor = { entrar("s2") }
        val cartao = cartao(Gps(casa, preso = false))

        terminar(cartao.fazerCheckin())

        assertTrue(fila.pendentes().isEmpty(), "na fila: ${fila.pendentes().map { it.contaId }}")
        assertEquals(StatusCheckin.ERRO, cartao.estado.value.status)
        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.mensagemErro)
    }

    @Test
    fun `a chegada de novo avisa quando a sessao nao confere`() = runBlocking<Unit> {
        entrar("s1")
        semRede = true
        noServidor = { entrar("s2") }
        val cartao = cartao(Gps(casa, preso = false))

        terminar(cartao.registrarChegadaDeNovo())

        assertEquals(PedidoDaSessao.SEM_SESSAO, cartao.estado.value.avisoDaNovaChegada?.texto)
        assertEquals(false, cartao.estado.value.registrandoDeNovo)
    }

    @Test
    fun `a resposta vale na sessao do pedido`() = runBlocking<Unit> {
        entrar("s1")
        noServidor = { entrar("s2") }
        val cartao = cartao(Gps(casa, preso = false))

        terminar(cartao.fazerCheckin())

        assertEquals(StatusCheckin.OCIOSO, cartao.estado.value.status)
        assertNull(cartao.estado.value.comprovante)
        assertNull(marcas.codigoLiberadoEm("t1"))
        assertTrue(EventoDeTelemetria.CHECKIN_CONCLUIDO !in eventos)
    }

    @Test
    fun `a fila e as marcas gravam so na geracao atual`() {
        val geracao = fila.geracao()
        val dasMarcas = marcas.geracao()
        fila.limpar()
        marcas.limpar()
        val acao = AcaoPendente(TipoAcaoPendente.CHECKIN, "conta-a", "2026-11-01T21:05:00Z", turnoId = "t1")

        assertEquals(false, fila.enfileirar(acao, deGeracao = geracao))
        marcas.guardarCodigoLiberado("t1", Instant.parse("2026-11-01T21:05:00Z"), dasMarcas)

        assertTrue(fila.pendentes().isEmpty())
        assertNull(marcas.codigoLiberadoEm("t1"))
        assertEquals(true, fila.enfileirar(acao, deGeracao = fila.geracao()))
    }

    @Test
    fun `a resposta do codigo vale na sessao do pedido`() = runBlocking<Unit> {
        entrar("s1")
        val resposta = CompletableDeferred<Unit>()
        var releituras = 0
        val campo = ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = { _, _, _ ->
                resposta.await()
                Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:05:00Z", 0))
            },
            medirDistancia = { 0 },
            aoPresencaVerificada = { releituras++ },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
        )
        val trabalho = campo.validar("049215")

        entrar("s2")
        resposta.complete(Unit)
        terminar(trabalho)

        assertEquals(ResultadoDaValidacao.Aguardando, campo.estado.value)
        assertEquals(0, releituras)
    }

    @Test
    fun `o codigo que nao passa pela conferencia da sessao avisa e aceita novo toque`() = runBlocking<Unit> {
        entrar("s1")
        var chamadas = 0
        val campo = ValidacaoDoCodigoViewModel(
            turnoId = "t1",
            validar = { _, _, _ ->
                chamadas++
                Result.failure(SessaoMudou())
            },
            medirDistancia = { 0 },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
        )

        terminar(campo.validar("049215"))
        assertEquals(ResultadoDaValidacao.SemSessao, campo.estado.value)
        assertEquals(PedidoDaSessao.SEM_SESSAO, textoDoResultado(campo.estado.value))
        terminar(campo.validar("049215"))

        assertEquals(2, chamadas)
    }
}
