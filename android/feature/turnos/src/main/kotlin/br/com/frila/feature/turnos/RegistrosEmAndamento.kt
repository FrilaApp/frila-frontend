package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.TurnoDto
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** O que um registro de presença faz: de cada tipo, um por turno de cada vez. */
enum class AcaoDePresenca { CHEGADA, SAIDA, CODIGO }

/** A última vez que alguém começou uma ação: um cartão com diálogo velho o fecha quando o número muda. */
internal data class Tentativa(val numero: Long, val dono: Any)

internal data class RegistrosDoTurno(
    val emAndamento: Map<AcaoDePresenca, Any> = emptyMap(),
    val tentativas: Map<AcaoDePresenca, Tentativa> = emptyMap(),
    val chegada: ChegadaDoTurno? = null,
    val saida: SaidaDoTurno? = null,
    /** O local da leitura do servidor cujo pedido saiu por último. */
    val local: LocalDoTurno? = null,
    /** Sobe quando o turno passa de com a sem endereço, ou volta. */
    val versaoDoLocal: Int = 0,
)

/**
 * O que a sessão sabe da presença de cada turno. O mesmo turno tem um cartão na lista e outro na tela dele, cada um com o
 * seu ViewModel. Aqui ficam só duas coisas: quem está com uma ação em andamento, e o que o servidor disse, venha de um
 * envio ou de uma leitura, sempre por [avancar]. O que espera a rede não é copiado para cá: quem sabe é a própria fila, e
 * os cartões a observam. Só em memória; sair da conta, trocar de conta ou a sessão expirar esvazia.
 */
class RegistrosEmAndamento {
    private val _turnos = MutableStateFlow<Map<String, RegistrosDoTurno>>(emptyMap())
    internal val turnos: StateFlow<Map<String, RegistrosDoTurno>> = _turnos.asStateFlow()

    /** Muda a cada [limpar]: identifica a sessão. */
    private var geracaoAtual = 0L

    @Synchronized fun geracao(): Long = geracaoAtual

    /** A ordem de saída das leituras, e a do pedido que deu o local anotado de cada turno. */
    private var ultimoPedido = 0L
    private val pedidoDoLocal = mutableMapOf<String, Long>()

    internal fun doTurno(turnoId: String): RegistrosDoTurno = _turnos.value[turnoId] ?: RegistrosDoTurno()

    /**
     * Segura a [acao] do turno para [dono] e só então confere, nesta ordem: a fila ([naFila]) e o que o servidor já disse.
     * `false` quando a ação já está em andamento ou quando o turno já não a pede: quem chamou não envia nada. [deNovo] é a
     * chegada de novo, que vale com a presença ainda pendente.
     *
     * A ordem não deixa intervalo: quem envia só solta depois de guardar na fila, e o reenvio publica aqui o que o servidor
     * aceitou antes de tirar a ação da fila.
     */
    fun pegar(turnoId: String, acao: AcaoDePresenca, dono: Any, deNovo: Boolean = false, naFila: () -> Boolean = { false }): Boolean {
        if (!segurar(turnoId, acao, dono)) return false
        val livre = !naFila() && doTurno(turnoId).pede(acao, deNovo)
        if (livre) comecou(turnoId, acao, dono) else soltar(turnoId, acao, dono)
        return livre
    }

    @Synchronized private fun segurar(turnoId: String, acao: AcaoDePresenca, dono: Any): Boolean {
        if (acao in doTurno(turnoId).emAndamento) return false
        mudar(turnoId) { it.copy(emAndamento = it.emAndamento + (acao to dono)) }
        return true
    }

    private fun comecou(turnoId: String, acao: AcaoDePresenca, dono: Any) = seForDono(turnoId, acao, dono) { turno ->
        val tentativa = Tentativa((turno.tentativas[acao]?.numero ?: 0) + 1, dono)
        turno.copy(tentativas = turno.tentativas + (acao to tentativa))
    }

    private fun RegistrosDoTurno.pede(acao: AcaoDePresenca, deNovo: Boolean): Boolean = when (acao) {
        AcaoDePresenca.CHEGADA -> chegada == null || (deNovo && chegada.etapa == Etapa.PENDENTE)
        AcaoDePresenca.SAIDA -> saida == null
        AcaoDePresenca.CODIGO -> chegada?.etapa != Etapa.CONFIRMADA
    }

    internal fun soltar(turnoId: String, acao: AcaoDePresenca, dono: Any) =
        seForDono(turnoId, acao, dono) { it.copy(emAndamento = it.emAndamento - acao) }

    // ---- O que o servidor disse ----

    /**
     * Entra o que o servidor respondeu a quem segura a [acao], e volta o que vale: pode ser mais novo que [nova]. Vale na
     * sessão em que o envio começou.
     */
    @Synchronized
    internal fun chegou(turnoId: String, acao: AcaoDePresenca, dono: Any, nova: ChegadaDoTurno): ChegadaDoTurno {
        var vale = nova
        seForDono(turnoId, acao, dono) { turno ->
            vale = avancar(turno.chegada, nova)
            turno.copy(chegada = vale)
        }
        return vale
    }

    /** O servidor respondeu ao código que a presença já está confirmada, sem dizer a hora: vale a que a sessão já tinha. */
    @Synchronized
    internal fun jaConfirmada(turnoId: String, dono: Any) {
        seForDono(turnoId, AcaoDePresenca.CODIGO, dono) { turno ->
            val antes = turno.chegada as? ChegadaDoTurno.Registrada
            val comprovante = GeradorComprovanteCheckin.gerar(
                turnoId, antes?.comprovante?.registradoEm, TipoVerificacaoCheckin.MANUAL_CONFIRMADO,
            )
            val confirmada = ChegadaDoTurno.Registrada(comprovante, codigoLiberadoEm = null, pedidoEm = antes?.pedidoEm ?: Instant.EPOCH)
            turno.copy(chegada = avancar(turno.chegada, confirmada))
        }
    }

    @Synchronized
    internal fun saiu(turnoId: String, dono: Any, nova: SaidaDoTurno): SaidaDoTurno {
        var vale = nova
        seForDono(turnoId, AcaoDePresenca.SAIDA, dono) { turno ->
            vale = avancar(turno.saida, nova)
            turno.copy(saida = vale)
        }
        return vale
    }

    /** A releitura depois de a fila enviar, que não segura ação nenhuma. */
    @Synchronized
    internal fun chegadaLida(turnoId: String, lida: ChegadaDoTurno, desde: Long? = null): ChegadaDoTurno {
        var vale = lida
        if (desde != null && desde != geracaoAtual) return vale
        mudar(turnoId) { turno ->
            vale = avancar(turno.chegada, lida)
            turno.copy(chegada = vale)
        }
        return vale
    }

    /**
     * Para o `ServicoTurnos`: chamado antes de cada leitura dos turnos de quem usa o app, e o que volta recebe a lista lida.
     * Serve a qualquer leitura (a lista, uma tela, a conferência da fila), com ou sem cartão aberto.
     */
    fun leitura(): (List<TurnoDto>) -> Unit {
        // O número sai antes do pedido e vale para as repetições dele.
        val (desde, pedido) = synchronized(this) { geracaoAtual to ++ultimoPedido }
        return { lidos -> lidos.forEach { entrouLido(it, desde, pedido) } }
    }

    @Synchronized private fun entrouLido(turno: TurnoDto, desde: Long, pedido: Long) {
        if (desde != geracaoAtual) return
        // Linha que o app não consegue ler não confirma nada.
        val item = runCatching { turno.paraItem() }.getOrNull() ?: return
        if (pedido > (pedidoDoLocal[turno.id] ?: 0L)) {
            pedidoDoLocal[turno.id] = pedido
            mudar(turno.id) {
                val mudou = item.semEndereco != (it.local?.semEndereco == true)
                it.copy(local = item.localDoTurno, versaoDoLocal = it.versaoDoLocal + if (mudou) 1 else 0)
            }
        }
        val chegada = item.comprovante?.let {
            ChegadaDoTurno.Registrada(it, codigoLiberadoEm = null, pedidoEm = it.registradoEm ?: Instant.EPOCH)
        }
        val saida = item.checkoutEm?.let { SaidaDoTurno.Registrada(it) }
        if (chegada == null && saida == null) return
        mudar(turno.id) {
            it.copy(
                chegada = chegada?.let { nova -> avancar(it.chegada, nova) } ?: it.chegada,
                saida = saida?.let { nova -> avancar(it.saida, nova) } ?: it.saida,
            )
        }
    }

    /**
     * O reenvio da fila foi aceito. Chamado ANTES de a ação sair da fila, para o turno não ficar livre no meio. [desde] é a
     * [geracao] de antes do envio.
     */
    @Synchronized
    fun aceitaPelaFila(acao: AcaoPendente, resultado: ResultadoRegistroDto? = null, codigoLiberadoEm: Instant? = null, desde: Long? = null) {
        if (desde != null && desde != geracaoAtual) return
        val turnoId = acao.turnoId ?: return
        val toque = runCatching { instanteDoServidor(acao.instanteDoToque) }.getOrDefault(Instant.now())
        when (acao.tipo) {
            TipoAcaoPendente.CHECKIN -> {
                val tipo = resultado?.let { mapearTipoVerificacaoCheckin(verificacao = it.verificacao, checkinTipo = it.tipo) }
                    ?: TipoVerificacaoCheckin.MANUAL_PENDENTE
                val hora = resultado?.let { runCatching { instanteDoServidor(it.registradoEm) }.getOrNull() } ?: toque
                val aceita = ChegadaDoTurno.Registrada(GeradorComprovanteCheckin.gerar(turnoId, hora, tipo), codigoLiberadoEm, toque)
                mudar(turnoId) { it.copy(chegada = avancar(it.chegada, aceita)) }
            }
            TipoAcaoPendente.CHECKOUT -> mudar(turnoId) { it.copy(saida = avancar(it.saida, SaidaDoTurno.Registrada(toque))) }
            else -> Unit
        }
    }

    @Synchronized fun limpar() {
        geracaoAtual++
        pedidoDoLocal.clear()
        _turnos.value = emptyMap()
    }

    @Synchronized private fun mudar(turnoId: String, como: (RegistrosDoTurno) -> RegistrosDoTurno) {
        val todos = _turnos.value
        val antes = todos[turnoId] ?: RegistrosDoTurno()
        val depois = como(antes)
        if (depois != antes) _turnos.value = todos + (turnoId to depois)
    }

    private fun seForDono(turnoId: String, acao: AcaoDePresenca, dono: Any, como: (RegistrosDoTurno) -> RegistrosDoTurno) =
        mudar(turnoId) { if (it.emAndamento[acao] !== dono) it else como(it) }
}
