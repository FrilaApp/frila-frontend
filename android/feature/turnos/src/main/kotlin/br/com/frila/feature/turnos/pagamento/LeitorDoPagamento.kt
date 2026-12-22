package br.com.frila.feature.turnos.pagamento

import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional
import br.com.frila.core.dominio.modelo.PixDoPagamento
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface SituacaoDaLeitura<out P> {
    data object Carregando : SituacaoDaLeitura<Nothing>

    /** Nenhuma leitura deu certo ainda. */
    data object Falhou : SituacaoDaLeitura<Nothing>

    /** O servidor respondeu algo que esta versão não sabe mostrar com segurança. */
    data object Neutra : SituacaoDaLeitura<Nothing>
    data class Mostrando<P>(val pagamento: P) : SituacaoDaLeitura<P>
}

data class EstadoDaLeitura<out P>(
    val situacao: SituacaoDaLeitura<P> = SituacaoDaLeitura.Carregando,
    /** A última tentativa falhou: o que está na tela pode não ser o atual. */
    val desatualizado: Boolean = false,
    /** A hora, no aparelho, da leitura que está na tela. */
    val lidoEm: Instant? = null,
    val emVoo: Boolean = false,
) {
    val pagamento: P? get() = (situacao as? SituacaoDaLeitura.Mostrando<P>)?.pagamento
}

/** [pagamento] nulo é resposta que não passou na conferência; a data dela ainda conta para a ordem. */
class LeituraDoPagamento<out P>(val pagamento: P?, val atualizadoEm: Instant?)

/**
 * Lê o pagamento de um lado do turno (paridade com `LeitorDoPagamento` do iOS). Só o servidor muda o estado: aqui se decide
 * apenas o que dá para mostrar. Usado só na thread principal.
 *
 * [relogioMs] não pode mudar com o ajuste de hora e tem de contar com o aparelho dormindo: `SystemClock.elapsedRealtime`.
 * `System.nanoTime` para no sono do aparelho e esticaria o prazo do Pix.
 */
class LeitorDoPagamento<P>(
    private val agora: () -> Instant,
    private val relogioMs: () -> Long,
    private val ler: suspend () -> LeituraDoPagamento<P>,
) {
    private val _estado = MutableStateFlow(EstadoDaLeitura<P>())
    val estado: StateFlow<EstadoDaLeitura<P>> = _estado.asStateFlow()

    /** Os dois valem o começo do pedido: a demora da rede encurta o prazo do Pix, nunca o estica. */
    internal var ultimaTentativaMs: Long? = null
        private set
    internal var leituraNaTelaMs: Long? = null
        private set

    private var maisNova: Instant? = null
    private var lerDeNovo = false

    /** Uma leitura por vez: pedido feito com outra em voo não abre uma segunda. */
    suspend fun carregar() {
        if (_estado.value.emVoo) return
        _estado.update { it.copy(emVoo = true) }
        try {
            do {
                lerDeNovo = false
                lerUmaVez()
            } while (lerDeNovo)
        } finally {
            _estado.update { it.copy(emVoo = false) }
        }
    }

    /** Ao voltar do segundo plano: se já havia uma leitura em voo, ela pode ser de antes do pagamento, e outra vem em seguida. */
    suspend fun retomar() {
        if (_estado.value.emVoo) lerDeNovo = true else carregar()
    }

    private suspend fun lerUmaVez() {
        val tentativa = relogioMs()
        ultimaTentativaMs = tentativa
        val resposta = try {
            ler()
        } catch (cancelada: CancellationException) {
            // Sair da tela cancela a leitura; isso não é falha de rede.
            throw cancelada
        } catch (_: Exception) {
            _estado.update {
                when (it.situacao) {
                    SituacaoDaLeitura.Carregando, SituacaoDaLeitura.Falhou -> it.copy(situacao = SituacaoDaLeitura.Falhou)
                    else -> it.copy(desatualizado = true)
                }
            }
            return
        }
        // Resposta antiga que chegou depois não diz nada sobre a que está na tela: sai sem mudar nem o aviso.
        val data = resposta.atualizadoEm
        val anterior = maisNova
        if (data != null && anterior != null && data < anterior) return
        maisNova = data ?: anterior
        leituraNaTelaMs = tentativa
        _estado.update {
            it.copy(
                situacao = resposta.pagamento?.let { p -> SituacaoDaLeitura.Mostrando(p) } ?: SituacaoDaLeitura.Neutra,
                desatualizado = false,
                lidoEm = agora(),
            )
        }
    }
}

fun leitorDoProfissional(
    posicaoId: String,
    fonte: FonteDoPagamento,
    relogioMs: () -> Long,
    agora: () -> Instant = Instant::now,
) = LeitorDoPagamento(agora, relogioMs) {
    val resposta = fonte.pagamentoDoProfissional(posicaoId)
    // Resposta de outra posição não é a desta tela.
    LeituraDoPagamento(
        resposta?.let(PagamentoDoProfissional::de)?.takeIf { it.posicaoId == posicaoId },
        resposta?.atualizadoEm,
    )
}

/** Quanto falta para o Pix vencer. No zero, copiar fica bloqueado; "vencido" só o servidor diz. */
data class EstadoDoPix(val segundos: Int = 0, val copiado: Boolean = false)

/** Enquanto o Pix é gerado, a tela relê sozinha. O intervalo é provisório: o contrato não o fixa. */
private const val INTERVALO_GERANDO_PIX_MS = 3_000L

/** O lado da Casa: a leitura e o Pix que ela copia. */
class ModeloDoPagamentoDaCasa(
    posicaoId: String,
    fonte: FonteDoPagamento,
    private val relogioMs: () -> Long,
    agora: () -> Instant = Instant::now,
    private val escrever: (String) -> Unit,
) {
    val leitor = LeitorDoPagamento(agora, relogioMs) {
        val resposta = fonte.pagamentoDaCasa(posicaoId)
        LeituraDoPagamento(resposta?.let(PagamentoDaCasa::de)?.takeIf { it.posicaoId == posicaoId }, resposta?.atualizadoEm)
    }

    private val _pix = MutableStateFlow(EstadoDoPix())
    val pix: StateFlow<EstadoDoPix> = _pix.asStateFlow()
    private var codigoCopiado: String? = null

    private val pixNaTela: PixDoPagamento? get() = leitor.estado.value.pagamento?.pix
    private val venceEmMs: Long?
        get() {
            val pix = pixNaTela ?: return null
            return leitor.leituraNaTelaMs?.plus(pix.segundosRestantes * 1000L)
        }

    suspend fun carregar() {
        leitor.carregar()
        contar()
    }

    suspend fun retomar() {
        leitor.retomar()
        contar()
    }

    /** Chamado a cada segundo. No zero, pede uma leitura nova, uma vez só por vencimento. */
    suspend fun passo() {
        contar()
        val ultimaDeGerando = leitor.ultimaTentativaMs
        if (leitor.estado.value.pagamento?.estado == EstadoDoPagamentoDaCasa.GERANDO_PIX && ultimaDeGerando != null &&
            relogioMs() - ultimaDeGerando >= INTERVALO_GERANDO_PIX_MS
        ) {
            carregar()
            return
        }
        val venceEm = venceEmMs ?: return
        val ultima = leitor.ultimaTentativaMs ?: return
        if (_pix.value.segundos == 0 && ultima < venceEm) carregar()
    }

    /** Confere o prazo na hora do toque, e não no último passo do contador. */
    fun copiarPix() {
        contar()
        val codigo = pixNaTela?.copiaECola ?: return
        if (_pix.value.segundos == 0) return
        escrever(codigo)
        codigoCopiado = codigo
        contar()
    }

    private fun contar() {
        val restanteMs = venceEmMs?.minus(relogioMs()) ?: 0
        _pix.value = EstadoDoPix(
            segundos = if (restanteMs <= 0) 0 else ((restanteMs + 999) / 1000).toInt(),
            copiado = codigoCopiado != null && codigoCopiado == pixNaTela?.copiaECola,
        )
    }
}
