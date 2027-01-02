package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoTurnos
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

/**
 * Um registro de presença por turno de cada vez. O mesmo turno aparece em mais de um cartão (a lista de Meus turnos e a
 * tela do turno), cada um com o seu ViewModel: o toque num deles vale para todos.
 */
class UmRegistroPorTurnoTest {

    private val casa = Coordenada(-15.7942, -47.8822)
    private val perto = Coordenada(-15.7932, -47.8822)
    private val longe = Coordenada(-15.7842, -47.8822)
    private val primeiroToque = Instant.parse("2026-11-01T21:05:00Z")
    private val toqueSeguinte = Instant.parse("2026-11-01T21:11:00Z")

    private val registros = RegistrosEmAndamento()
    private val agora = AtomicReference(primeiroToque)
    private val envios = CopyOnWriteArrayList<String>()

    @Volatile private var tipo = "geolocalizado"
    @Volatile private var verificacao = "verificado"
    @Volatile private var recusar = false

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            envios += pedido.url.encodedPath.substringAfterLast('/')
            if (recusar) {
                respond("""{"code":"recusa_sintetica","message":"recusa_sintetica"}""", HttpStatusCode.Conflict, json)
            } else {
                respond(
                    """{"turno_id":"t1","tipo":"$tipo","verificacao":"$verificacao",
                        "registrado_em":"2026-11-01T21:05:00Z","distancia_m":null}""",
                    HttpStatusCode.OK, json,
                )
            }
        }),
    )

    /** Segura a leitura até [soltar]: é o tempo em que o registro está em andamento. */
    private class Gps(val coordenada: Coordenada?, preso: Boolean = true) : ProvedorDeLocalizacao {
        private val portao = CompletableDeferred<Unit>().also { if (!preso) it.complete(Unit) }
        fun soltar() { portao.complete(Unit) }
        override suspend fun obterCoordenadaAtual(): Coordenada? = coordenada
        override suspend fun lerParaCheckin(): LeituraDeLocalizacao? {
            portao.await()
            return coordenada?.let { LeituraDeLocalizacao(it, precisaoMetros = 10f, simulada = false) }
        }
        override fun temPermissaoDeLocalizacao() = true
        override fun isGpsAtivado() = true
    }

    private fun cartao(gps: Gps, escopo: CoroutineScope = CoroutineScope(Dispatchers.Default)) = CheckinViewModel(
        turnoId = "t1", coordenadaDaVaga = casa, servicoTurnos = servico, provedorDeLocalizacao = gps,
        instanteAtual = { agora.get() }, escopo = escopo, registros = registros,
    )

    private fun campoDoCodigo(validar: suspend () -> Unit) = ValidacaoDoCodigoViewModel(
        turnoId = "t1",
        validar = { _, _, _ ->
            envios += "validar_codigo_checkin"
            validar()
            Result.success(ResultadoRegistroDto("t1", "codigo", "verificado", "2026-11-01T21:05:00Z", 20))
        },
        medirDistancia = { 20 },
        escopo = CoroutineScope(Dispatchers.Default),
        registros = registros,
    )

    private fun turno(comprovante: ComprovanteCheckin? = null) = ItemTurno(
        turnoId = "t1", posicaoId = "p1", inicio = Instant.parse("2026-11-01T21:00:00Z"), funcaoNome = "Garçom",
        estabelecimentoNome = "Bar do Zé", dataHorarioFormatado = "01/11, 18:00", valorFormatado = "R$ 160,00",
        estado = "confirmada", comprovante = comprovante,
    )

    private fun comprovante(tipo: TipoVerificacaoCheckin) = GeradorComprovanteCheckin.gerar("t1", primeiroToque, tipo)

    private suspend fun CheckinViewModel.esperarQue(o: String, condicao: (EstadoCheckin) -> Boolean) {
        withTimeoutOrNull(2_000) { estado.first { condicao(it) } } ?: fail<Unit>("não chegou: $o")
    }

    private suspend fun terminar(vararg trabalhos: Job) = withTimeout(5_000) { trabalhos.forEach { it.join() } }

    // ---- Chegada ----

    @Test
    fun `com a chegada em andamento, o toque no outro cartao nao manda outra e vale a hora do primeiro toque`() = runBlocking<Unit> {
        val gps = Gps(perto)
        val primeiro = cartao(gps)
        val segundo = cartao(gps)

        val um = primeiro.fazerCheckin()
        agora.set(toqueSeguinte)
        val dois = segundo.fazerCheckin()
        gps.soltar()
        terminar(um, dois)

        assertEquals(listOf("fazer_checkin"), envios.toList())
        assertEquals(primeiroToque, primeiro.estado.value.comprovante?.registradoEm)
    }

    @Test
    fun `o outro cartao mostra Registrando enquanto a chegada esta em andamento`() = runBlocking<Unit> {
        val gps = Gps(perto)
        val um = cartao(gps).fazerCheckin()
        val segundo = cartao(gps)

        segundo.esperarQue("o outro cartão mostrar Registrando") { it.comOServidor(turno()).status == StatusCheckin.REGISTRANDO }
        gps.soltar()
        terminar(um)
    }

    @Test
    fun `concluida a chegada, o outro cartao mostra o registro sem ler a rede`() = runBlocking<Unit> {
        val gps = Gps(perto)
        val segundo = cartao(gps)
        val um = cartao(gps).fazerCheckin()
        gps.soltar()
        terminar(um)

        segundo.esperarQue("o outro cartão mostrar a chegada") { it.comOServidor(turno()).status == StatusCheckin.VERIFICADO }
        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    @Test
    fun `um cartao criado depois tambem mostra a chegada ja feita`() = runBlocking<Unit> {
        val gps = Gps(perto, preso = false)
        terminar(cartao(gps).fazerCheckin())

        cartao(gps).esperarQue("o cartão novo mostrar a chegada") { it.status == StatusCheckin.VERIFICADO }
    }

    @Test
    fun `com a chegada ja feita num cartao, o toque no outro nao manda outra`() = runBlocking<Unit> {
        val gps = Gps(perto, preso = false)
        val segundo = cartao(gps)
        terminar(cartao(gps).fazerCheckin())

        terminar(segundo.fazerCheckin())
        terminar(segundo.prosseguirCheckinManual())

        assertEquals(listOf("fazer_checkin"), envios.toList())
        segundo.esperarQue("o cartão barrado mostrar a chegada") { it.status == StatusCheckin.VERIFICADO }
    }

    @Test
    fun `o turno verificado lido do servidor vale mais que a chegada pendente vinda do outro cartao`() = runBlocking<Unit> {
        tipo = "manual"
        verificacao = "pendente"
        val gps = Gps(perto, preso = false)
        val segundo = cartao(gps)
        terminar(cartao(gps).fazerCheckin())
        segundo.esperarQue("o outro cartão mostrar a chegada pendente") { it.status == StatusCheckin.MANUAL_PENDENTE }

        val visto = segundo.estado.value.comOServidor(turno(comprovante(TipoVerificacaoCheckin.MANUAL_CONFIRMADO)))

        assertEquals(StatusCheckin.OCIOSO, visto.status)
        assertNull(visto.comprovante)
    }

    @Test
    fun `a falha antiga sai quando o turno relido ja traz a chegada`() = runBlocking<Unit> {
        recusar = true
        val cartao = cartao(Gps(perto, preso = false))
        terminar(cartao.fazerCheckin())
        assertEquals(StatusCheckin.ERRO, cartao.estado.value.status)

        val visto = cartao.estado.value.comOServidor(turno(comprovante(TipoVerificacaoCheckin.GEOLOCALIZADO)))

        assertEquals(StatusCheckin.OCIOSO, visto.status)
        assertNull(visto.mensagemErro)
    }

    @Test
    fun `o registro comecado num cartao fecha o dialogo velho do outro`() = runBlocking<Unit> {
        val primeiro = cartao(Gps(longe, preso = false))
        terminar(primeiro.fazerCheckin())
        assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, primeiro.estado.value.dialogoDefensivo)

        val gps = Gps(perto)
        val dois = cartao(gps).fazerCheckin()

        primeiro.esperarQue("o primeiro cartão fechar o diálogo velho") { it.dialogoDefensivo == null }
        gps.soltar()
        terminar(dois)
    }

    @Test
    fun `sem outra tentativa, o dialogo continua no cartao`() = runBlocking<Unit> {
        val primeiro = cartao(Gps(longe, preso = false))
        terminar(primeiro.fazerCheckin())

        cartao(Gps(perto))

        assertEquals(DialogoDefensivoLocalizacao.LONGE_DO_LOCAL, primeiro.estado.value.dialogoDefensivo)
    }

    @Test
    fun `depois de uma recusa, o outro cartao pode registrar`() = runBlocking<Unit> {
        val gps = Gps(perto, preso = false)
        val segundo = cartao(gps)
        recusar = true
        terminar(cartao(gps).fazerCheckin())
        recusar = false

        terminar(segundo.fazerCheckin())

        assertEquals(listOf("fazer_checkin", "fazer_checkin"), envios.toList())
        assertEquals(StatusCheckin.VERIFICADO, segundo.estado.value.status)
    }

    @Test
    fun `fechar o cartao com a chegada em andamento libera o turno`() = runBlocking<Unit> {
        val telaDoPrimeiro = CoroutineScope(Job() + Dispatchers.Default)
        val um = cartao(Gps(perto), telaDoPrimeiro).fazerCheckin()
        val segundo = cartao(Gps(perto, preso = false))
        segundo.esperarQue("o outro cartão mostrar Registrando") { it.comOServidor(turno()).status == StatusCheckin.REGISTRANDO }

        telaDoPrimeiro.coroutineContext[Job]!!.cancel()
        terminar(um)
        segundo.esperarQue("o outro cartão voltar a oferecer o registro") { it.comOServidor(turno()).status == StatusCheckin.OCIOSO }
        terminar(segundo.fazerCheckin())

        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    @Test
    fun `com a chegada de novo em andamento, o outro cartao mostra que esta registrando e nao manda outra`() = runBlocking<Unit> {
        val pendente = turno(comprovante(TipoVerificacaoCheckin.MANUAL_PENDENTE))
        tipo = "manual"
        verificacao = "pendente"
        // A chegada de novo só sai de dentro do raio do código (50 m): o GPS está no ponto da vaga.
        val gps = Gps(casa)
        val primeiro = cartao(gps)
        val segundo = cartao(gps)

        val um = primeiro.registrarChegadaDeNovo()
        val dois = segundo.registrarChegadaDeNovo()
        gps.soltar()
        terminar(um, dois)

        assertEquals(listOf("fazer_checkin"), envios.toList())

        val outroGps = Gps(casa)
        val tres = cartao(outroGps).registrarChegadaDeNovo()
        segundo.esperarQue("o outro cartão mostrar a chegada de novo em andamento") { it.comOServidor(pendente).registrandoDeNovo }
        outroGps.soltar()
        terminar(tres)
    }

    // ---- Saída ----

    @Test
    fun `com a saida em andamento, o toque no outro cartao nao manda outra`() = runBlocking<Unit> {
        val gps = Gps(perto)
        val primeiro = cartao(gps)
        val segundo = cartao(gps)

        val um = primeiro.fazerCheckout()
        val dois = segundo.fazerCheckout()
        gps.soltar()
        terminar(um, dois)

        assertEquals(listOf("fazer_checkout"), envios.toList())
    }

    @Test
    fun `registrada a saida num cartao, o outro mostra a saida e nao manda outra`() = runBlocking<Unit> {
        val gps = Gps(perto, preso = false)
        val segundo = cartao(gps)
        terminar(cartao(gps).fazerCheckout())

        segundo.esperarQue("o outro cartão mostrar a saída") { it.checkout == StatusCheckout.FEITO && it.checkoutEm == primeiroToque }
        terminar(segundo.fazerCheckout())
        terminar(segundo.prosseguirCheckoutSemLocalizacao())
        assertEquals(listOf("fazer_checkout"), envios.toList())
    }

    // ---- Código da casa ----

    @Test
    fun `com o codigo em conferencia, o outro campo nao manda outro`() = runBlocking<Unit> {
        val portao = CompletableDeferred<Unit>()
        val primeiro = campoDoCodigo { portao.await() }
        val segundo = campoDoCodigo { portao.await() }

        val um = primeiro.validar("049215")
        val dois = segundo.validar("049215")
        portao.complete(Unit)
        terminar(um, dois)

        assertEquals(listOf("validar_codigo_checkin"), envios.toList())
    }

    @Test
    fun `enquanto um campo confere o codigo, o outro fica ocupado`() = runBlocking<Unit> {
        val portao = CompletableDeferred<Unit>()
        val um = campoDoCodigo { portao.await() }.validar("049215")
        val segundo = campoDoCodigo { portao.await() }

        withTimeoutOrNull(2_000) { segundo.emOutroCartao.first { it } } ?: fail<Unit>("não chegou: o outro campo ficar ocupado")
        portao.complete(Unit)
        terminar(um)
        withTimeoutOrNull(2_000) { segundo.emOutroCartao.first { !it } } ?: fail<Unit>("não chegou: o outro campo voltar ao normal")
    }

    @Test
    fun `codigo aceito num cartao, o outro mostra a presenca confirmada e nao manda o codigo de novo`() = runBlocking<Unit> {
        val presenca = cartao(Gps(perto, preso = false))
        val outroCampo = campoDoCodigo {}
        terminar(campoDoCodigo {}.validar("049215"))

        presenca.esperarQue("o cartão de presença mostrar a confirmação") {
            it.status == StatusCheckin.VERIFICADO && it.comprovante?.tipoVerificacao == TipoVerificacaoCheckin.MANUAL_CONFIRMADO
        }
        terminar(outroCampo.validar("049215"))

        assertEquals(listOf("validar_codigo_checkin"), envios.toList())
        assertEquals(ResultadoDaValidacao.JaVerificado, outroCampo.estado.value)
    }
}
