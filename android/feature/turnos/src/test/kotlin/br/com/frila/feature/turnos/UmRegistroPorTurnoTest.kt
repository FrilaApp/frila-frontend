package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.localizacao.LeituraDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EventoDeTelemetria
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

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
    /** A hora do toque que foi no corpo de cada registro enviado. */
    private val horasEnviadas = CopyOnWriteArrayList<String>()
    private val eventos = CopyOnWriteArrayList<EventoDeTelemetria>()

    @Volatile private var tipo = "geolocalizado"
    @Volatile private var verificacao = "verificado"
    /** Nulo aceita; senão, o código com que o servidor recusa. */
    @Volatile private var recusa: String? = null
    @Volatile private var semRede = false
    /** Quando não nulos, a resposta do registro, ou a releitura dos turnos, só sai depois de liberada. */
    @Volatile private var respostaPresa: CompletableDeferred<Unit>? = null
    @Volatile private var leituraPresa: CompletableDeferred<Unit>? = null
    @Volatile private var chegadaNoServidor = false
    /** Como o turno vem em `meus_turnos`, e se o registro aceito já libera o código da casa. */
    @Volatile private var verificacaoNoServidor = "pendente"
    @Volatile private var codigoDisponivel = false
    /** Completa quando uma leitura dos turnos chega ao servidor. */
    private val leituraEntrou = CompletableDeferred<Unit>()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val servico = ServicoTurnos(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = MockEngine { pedido ->
            if (semRede) throw IOException("sem rede sintética")
            val operacao = pedido.url.encodedPath.substringAfterLast('/')
            if (operacao == "meus_turnos") {
                leituraEntrou.complete(Unit)
                leituraPresa?.await()
                return@MockEngine respond(turnosDoServidor(), HttpStatusCode.OK, json)
            }
            // Lido antes de anotar o pedido: o teste troca o portão assim que o vê sair.
            val portao = respostaPresa
            envios += operacao
            val hora = Regex("\"registrado_em\":\"([^\"]+)\"").find(pedido.body.toByteArray().decodeToString())?.groupValues?.get(1)
            hora?.let { horasEnviadas += it }
            val codigo = recusa
            portao?.await()
            if (codigo != null) {
                respond("""{"code":"$codigo","message":"$codigo"}""", HttpStatusCode.Conflict, json)
            } else {
                respond(
                    """{"turno_id":"t1","tipo":"$tipo","verificacao":"$verificacao",
                        "registrado_em":"${hora ?: primeiroToque}","distancia_m":null,"codigo_disponivel":$codigoDisponivel}""",
                    HttpStatusCode.OK, json,
                )
            }
        }),
        registros::leitura,
    )

    private fun turnosDoServidor(): String {
        if (!chegadaNoServidor) return "[]"
        return """[{"id":"t1","posicao_id":"p1","vaga":{"id":"v1","funcao":"Garçom","local":"CLS 405","regiao_administrativa":"Plano Piloto","ponto":{"latitude":-15.7942,"longitude":-47.8822},
            "inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z","valor_centavos":16000},
            "contraparte":{"id":"e1","tipo":"estabelecimento","nome":"Bar do Zé","reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
            "valor_acordado_centavos":16000,"estado":"confirmada","verificacao":"$verificacaoNoServidor","pode_avaliar":false,
            "checkin_em":"$primeiroToque","checkin_tipo":"manual"}]"""
    }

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

    private fun cartao(
        gps: Gps,
        escopo: CoroutineScope = CoroutineScope(Dispatchers.Default),
        fila: FilaDeAcoes? = null,
        aoEnfileirar: () -> Unit = {},
        marcas: MarcasDaConta? = null,
    ) = CheckinViewModel(
        turnoId = "t1", coordenadaDaVaga = casa, servicoTurnos = servico, provedorDeLocalizacao = gps,
        instanteAtual = { agora.get() }, escopo = escopo, registros = registros,
        filaDeAcoes = fila, contaAtual = { "conta-a" }, marcas = marcas,
        registrarEvento = { evento, _, _ ->
            eventos += evento
            if (evento == EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE) aoEnfileirar()
        },
    )

    @TempDir lateinit var diretorio: File

    /** A fila do aparelho e o reenvio, ligados ao registro da sessão como o app liga. */
    private val fila by lazy { FilaDeAcoes(File(diretorio, "fila.json")) }

    private suspend fun reenviar() = SincronizadorDeAcoes(
        fila, { "conta-a" },
        mapOf(
            TipoAcaoPendente.CHECKIN to { a ->
                registros.aceitaPelaFila(a, servico.fazerCheckin("t1", a.distanciaMetros, a.instanteDoToque))
            },
            TipoAcaoPendente.CHECKOUT to { a ->
                servico.fazerCheckout("t1", a.distanciaMetros, a.instanteDoToque)
                registros.aceitaPelaFila(a)
            },
        ),
        checkinJaGravado = servico::checkinGravado,
    ).sincronizar()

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
        assertEquals(listOf(primeiroToque.toString()), horasEnviadas.toList())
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
        recusa = "recusa_sintetica"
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
        recusa = "recusa_sintetica"
        terminar(cartao(gps).fazerCheckin())
        recusa = null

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

    // ---- Resposta atrasada ----

    @Test
    fun `codigo aceito com a chegada de novo ainda no ar, a resposta pendente nao desfaz a confirmacao`() = runBlocking<Unit> {
        tipo = "manual"
        verificacao = "pendente"
        val resposta = CompletableDeferred<Unit>()
        respostaPresa = resposta
        val presenca = cartao(Gps(casa, preso = false))
        val campo = campoDoCodigo {}

        val nova = presenca.registrarChegadaDeNovo()
        withTimeoutOrNull(2_000) { while ("fazer_checkin" !in envios) delay(10) } ?: fail<Unit>("não chegou: o pedido da chegada de novo")
        respostaPresa = null
        terminar(campo.validar("049215"))
        resposta.complete(Unit)
        terminar(nova)

        presenca.esperarQue("o cartão seguir confirmado depois da resposta atrasada") { it.status == StatusCheckin.VERIFICADO }
        cartao(Gps(casa)).esperarQue("o cartão criado depois ver a confirmação") { it.status == StatusCheckin.VERIFICADO }
        terminar(campo.validar("049215"))
        assertEquals(listOf("fazer_checkin", "validar_codigo_checkin"), envios.toList())
    }

    // ---- A fila ----

    private suspend fun chegadaNaFila() {
        tipo = "manual"
        verificacao = "pendente"
        semRede = true
        val primeiro = cartao(Gps(perto, preso = false), fila = fila)
        terminar(primeiro.fazerCheckin())
        assertEquals(StatusCheckin.NA_FILA, primeiro.estado.value.status)
        semRede = false
    }

    @Test
    fun `com a chegada na fila, o outro cartao mostra a fila e nao manda outra`() = runBlocking<Unit> {
        chegadaNaFila()
        val segundo = cartao(Gps(perto, preso = false), fila = fila)

        terminar(segundo.fazerCheckin())

        segundo.esperarQue("o outro cartão mostrar a chegada guardada") { it.status == StatusCheckin.NA_FILA }
        assertEquals(emptyList<String>(), envios.toList())
    }

    @Test
    fun `aceita pela fila e com a releitura ainda no ar, o cartao criado no intervalo nao manda outra`() = runBlocking<Unit> {
        chegadaNaFila()
        val leitura = CompletableDeferred<Unit>()
        leituraPresa = leitura

        reenviar()
        // A releitura de quem esperava a fila já saiu e está parada no servidor.
        withTimeout(2_000) { leituraEntrou.await() }
        val noIntervalo = cartao(Gps(perto, preso = false), fila = fila)
        terminar(noIntervalo.fazerCheckin())
        terminar(noIntervalo.prosseguirCheckinManual())

        assertEquals(listOf("fazer_checkin"), envios.toList())
        assertEquals(listOf(primeiroToque.toString()), horasEnviadas.toList())
        noIntervalo.esperarQue("o cartão criado no intervalo mostrar a chegada") { it.status == StatusCheckin.MANUAL_PENDENTE }
        leitura.complete(Unit)
    }

    @Test
    fun `recusada de vez pela fila, sem nenhum cartao vivo, o turno volta a aceitar a chegada`() = runBlocking<Unit> {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Default)
        tipo = "manual"
        verificacao = "pendente"
        semRede = true
        terminar(cartao(Gps(perto, preso = false), escopoDaTela, fila).fazerCheckin())
        escopoDaTela.coroutineContext[Job]!!.cancel()
        semRede = false
        recusa = "nao_encontrado"
        reenviar()
        recusa = null

        terminar(cartao(Gps(perto, preso = false), fila = fila).fazerCheckin())

        assertEquals(listOf("fazer_checkin", "fazer_checkin"), envios.toList())
    }

    @Test
    fun `gravada no servidor com a resposta perdida, o outro cartao nao manda outra`() = runBlocking<Unit> {
        chegadaNaFila()
        recusa = "fora_da_janela"
        chegadaNoServidor = true
        reenviar()
        recusa = null

        terminar(cartao(Gps(perto, preso = false), fila = fila).fazerCheckin())

        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    @Test
    fun `saida aceita pela fila, o cartao criado depois a mostra e nao manda outra`() = runBlocking<Unit> {
        semRede = true
        terminar(cartao(Gps(perto, preso = false), fila = fila).fazerCheckout())
        semRede = false
        reenviar()

        val depois = cartao(Gps(perto, preso = false), fila = fila)
        terminar(depois.fazerCheckout())

        assertEquals(listOf("fazer_checkout"), envios.toList())
        depois.esperarQue("o cartão criado depois mostrar a saída") { it.checkout == StatusCheckout.FEITO }
    }

    // ---- A recusa no meio e o que o servidor diz na leitura ----

    @Test
    fun `recusada antes de o cartao voltar de guardar, ele mostra a recusa e outro cartao pode registrar`() = runBlocking<Unit> {
        semRede = true
        // O cartão para logo depois de gravar na fila, e o reenvio acontece inteiro nesse intervalo: o servidor recusa de vez.
        val produtor = cartao(Gps(perto, preso = false), fila = fila, aoEnfileirar = {
            semRede = false
            recusa = "nao_encontrado"
            runBlocking { reenviar() }
            recusa = null
            Thread.sleep(200)
        })
        terminar(produtor.fazerCheckin())

        produtor.esperarQue("o cartão mostrar a recusa") {
            it.status == StatusCheckin.OCIOSO && it.avisoCheckin == TextosDaFilaDePresenca.CHECKIN_RECUSADO
        }
        terminar(cartao(Gps(perto, preso = false), fila = fila).fazerCheckin())
        assertEquals(listOf("fazer_checkin", "fazer_checkin"), envios.toList())
    }

    @Test
    fun `confirmada numa leitura dos turnos, o cartao com a lista antiga nao oferece o codigo`() = runBlocking<Unit> {
        tipo = "manual"
        verificacao = "pendente"
        val cartao = cartao(Gps(perto, preso = false))
        terminar(cartao.fazerCheckin())
        // A casa confirma, e outra tela relê os turnos.
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"
        servico.listarMeusTurnos()

        val listaAntiga = turno(comprovante(TipoVerificacaoCheckin.MANUAL_PENDENTE))
        cartao.esperarQue("o cartão mostrar a confirmação") { it.comOServidor(listaAntiga).status == StatusCheckin.VERIFICADO }
        terminar(campoDoCodigo {}.validar("049215"))
        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    @Test
    fun `reenvio fora da janela com a chegada ja verificada, o cartao novo a mostra e o codigo nao sai`() = runBlocking<Unit> {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Default)
        semRede = true
        terminar(cartao(Gps(perto, preso = false), escopoDaTela, fila).fazerCheckin())
        escopoDaTela.coroutineContext[Job]!!.cancel()
        semRede = false
        recusa = "fora_da_janela"
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"
        reenviar()
        recusa = null

        val novo = cartao(Gps(perto, preso = false), fila = fila)
        val listaAntiga = turno(comprovante(TipoVerificacaoCheckin.MANUAL_PENDENTE))
        novo.esperarQue("o cartão novo mostrar a confirmação") { it.comOServidor(listaAntiga).status == StatusCheckin.VERIFICADO }
        terminar(campoDoCodigo {}.validar("049215"))
        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    @Test
    fun `a chegada relida como pendente nao apaga o codigo ja liberado`() = runBlocking<Unit> {
        tipo = "manual"
        verificacao = "pendente"
        codigoDisponivel = true
        terminar(cartao(Gps(perto, preso = false)).fazerCheckin())
        chegadaNoServidor = true
        servico.listarMeusTurnos()

        cartao(Gps(perto, preso = false)).esperarQue("o cartão novo manter o código liberado") {
            it.status == StatusCheckin.MANUAL_PENDENTE && it.codigoLiberadoEm != null
        }
    }

    @Test
    fun `o codigo liberado guardado no aparelho continua no cartao depois de uma leitura dos turnos`() = runBlocking<Unit> {
        val marcas = MarcasDaConta(null).apply { guardarCodigoLiberado("t1", primeiroToque) }
        chegadaNoServidor = true
        servico.listarMeusTurnos()

        cartao(Gps(perto, preso = false), marcas = marcas).esperarQue("o cartão mostrar a chegada sem perder o código") {
            it.status == StatusCheckin.MANUAL_PENDENTE && it.codigoLiberadoEm == primeiroToque
        }
    }

    @Test
    fun `a leitura dos turnos vale na sessao em que foi feita`() = runBlocking<Unit> {
        chegadaNoServidor = true
        val lidos = servico.listarMeusTurnos()
        val entregar = registros.leitura()
        registros.limpar()
        entregar(lidos)

        terminar(cartao(Gps(perto, preso = false)).fazerCheckin())

        assertEquals(listOf("fazer_checkin"), envios.toList())
    }

    // ---- O cartão que esperava a fila e a confirmação que veio de fora ----

    private suspend fun CheckinViewModel.esperarAReleitura() {
        esperarQue("o cartão mostrar a chegada confirmada, como dele") {
            it.status == StatusCheckin.VERIFICADO && it.comprovante != null && !it.comprovanteDeOutroCartao
        }
        assertEquals(1, eventos.count { it == EventoDeTelemetria.CHECKIN_CONCLUIDO })
    }

    private suspend fun cartaoComAChegadaNaFila(): CheckinViewModel {
        semRede = true
        val cartao = cartao(Gps(perto, preso = false), fila = fila)
        terminar(cartao.fazerCheckin())
        semRede = false
        return cartao
    }

    @Test
    fun `chegada verificada pela fila conta um registro e o comprovante e do cartao que esperava`() = runBlocking<Unit> {
        val cartao = cartaoComAChegadaNaFila()
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"

        reenviar()

        cartao.esperarAReleitura()
    }

    @Test
    fun `fora da janela ja verificada conta um registro e o comprovante e do cartao que esperava`() = runBlocking<Unit> {
        val cartao = cartaoComAChegadaNaFila()
        recusa = "fora_da_janela"
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"

        reenviar()

        cartao.esperarAReleitura()
    }

    @Test
    fun `codigo aceito noutro cartao com a chegada na fila, o reenvio termina confirmado`() = runBlocking<Unit> {
        val cartao = cartaoComAChegadaNaFila()
        terminar(campoDoCodigo {}.validar("049215"))
        tipo = "manual"
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"

        reenviar()

        cartao.esperarAReleitura()
    }

    @Test
    fun `recusa do reenvio nao desfaz a confirmacao que o servidor ja deu`() = runBlocking<Unit> {
        val cartao = cartaoComAChegadaNaFila()
        terminar(campoDoCodigo {}.validar("049215"))
        recusa = "vaga_encerrada"
        chegadaNoServidor = true
        verificacaoNoServidor = "verificado"

        reenviar()

        cartao.esperarAReleitura()
        assertNull(cartao.estado.value.avisoCheckin)
    }

    private fun campoComAPresencaJaConfirmada() = ValidacaoDoCodigoViewModel(
        turnoId = "t1",
        validar = { _, _, _ ->
            envios += "validar_codigo_checkin"
            Result.failure(ErroDaApi(CodigoErroAPI.CHECKIN_JA_CONFIRMADO, "checkin_ja_confirmado", null, "sintético"))
        },
        medirDistancia = { 20 },
        escopo = CoroutineScope(Dispatchers.Default),
        registros = registros,
    )

    @Test
    fun `codigo ja confirmado no servidor, os outros cartoes mostram e o codigo nao sai de novo`() = runBlocking<Unit> {
        tipo = "manual"
        verificacao = "pendente"
        val cartao = cartao(Gps(perto, preso = false))
        terminar(cartao.fazerCheckin())

        terminar(campoComAPresencaJaConfirmada().validar("049215"))

        cartao.esperarQue("o cartão mostrar a confirmação") { it.status == StatusCheckin.VERIFICADO }
        assertEquals(primeiroToque, cartao.estado.value.comprovante?.registradoEm)
        terminar(campoDoCodigo {}.validar("049215"))
        assertEquals(listOf("fazer_checkin", "validar_codigo_checkin"), envios.toList())
    }

    @Test
    fun `codigo ja confirmado sem chegada conhecida na sessao, o cartao novo mostra a confirmacao`() = runBlocking<Unit> {
        terminar(campoComAPresencaJaConfirmada().validar("049215"))

        cartao(Gps(perto, preso = false)).esperarQue("o cartão novo mostrar a confirmação") { it.status == StatusCheckin.VERIFICADO }
        terminar(campoDoCodigo {}.validar("049215"))
        assertEquals(listOf("validar_codigo_checkin"), envios.toList())
    }
}
