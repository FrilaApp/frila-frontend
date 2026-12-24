package br.com.frila.feature.chamadas.profissional

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ChamadaResumoDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PaginaDeChamadasDto
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

enum class StatusChamadasRecebidas {
    CARREGANDO,
    CONTEUDO,
    VAZIO,
    SEM_REDE,

    /** `recurso_desligado`: não há o que tentar de novo. */
    DESLIGADO,
    CONTA_SUSPENSA,
    ERRO,
}

data class EstadoChamadasRecebidas(
    val status: StatusChamadasRecebidas = StatusChamadasRecebidas.CARREGANDO,
    /** Abertas primeiro, depois da mais nova para a mais antiga; `estado` já é o que se mostra (aberta vencida vem como expirada). */
    val chamadas: List<ChamadaResumoDto> = emptyList(),
    val temMais: Boolean = false,
    /** Há uma leitura em voo. */
    val lendo: Boolean = false,
    /** A pessoa puxou para atualizar. */
    val atualizando: Boolean = false,
    /** A releitura falhou com a lista na tela: o que aparece pode estar velho. */
    val desatualizada: Boolean = false,
    val falhouAoCarregarMais: Boolean = false,
)

/**
 * "Chamadas recebidas" do profissional (CD-RF08; paridade com `ChamadasRecebidasViewModel.swift`): o caminho até uma chamada
 * direta para quem perdeu o aviso.
 *
 * Há uma leitura só, que sempre começa do zero: todas as abertas (o servidor pagina por data, e uma aberta antiga cairia numa
 * página seguinte) e, depois, tantas páginas do resto quantas a pessoa abriu. "Carregar mais" é a mesma leitura com uma página a
 * mais. Nenhum cursor é guardado entre leituras, e vale a última que começou, que cancela a anterior.
 *
 * [listar] é `ServicoChamadaDireta.minhasChamadas` (estado, cursor, limite).
 */
class ChamadasRecebidasViewModel(
    private val listar: suspend (estado: String?, cursor: String?, limite: Int?) -> PaginaDeChamadasDto,
    private val agora: () -> Instant = Instant::now,
    private val prazoMs: Long = PRAZO_POR_PAGINA_MS,
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoChamadasRecebidas())
    val estado: StateFlow<EstadoChamadasRecebidas> = _estado.asStateFlow()

    /** Páginas do resto que estão na tela. */
    private var paginas = 1
    private var leitura: Job? = null

    /** A primeira leitura, a volta do detalhe e o "Tentar novamente". */
    fun carregar(): Job = ler(paginasDoResto = paginas)

    fun atualizar(): Job {
        _estado.update { it.copy(atualizando = true) }
        return ler(paginasDoResto = paginas)
    }

    fun carregarMais(): Job? {
        val tela = _estado.value
        if (tela.status != StatusChamadasRecebidas.CONTEUDO || !tela.temMais || tela.lendo) return null
        return ler(paginasDoResto = paginas + 1, pedindoMais = true)
    }

    private fun ler(paginasDoResto: Int, pedindoMais: Boolean = false): Job {
        leitura?.cancel()
        _estado.update {
            // Com a lista, ou o vazio, na tela, relê sem apagar.
            val manter = it.status == StatusChamadasRecebidas.CONTEUDO || it.status == StatusChamadasRecebidas.VAZIO
            it.copy(lendo = true, status = if (manter) it.status else StatusChamadasRecebidas.CARREGANDO)
        }
        return escopoDeTrabalho.launch {
            val nova = try {
                val abertas = lerPaginas(ABERTA, ate = Int.MAX_VALUE)
                val resto = lerPaginas(null, ate = paginasDoResto)
                paginas = resto.lidas
                // O resto foi lido depois: se a chamada mudou entre os dois pedidos, vale o dele.
                val chamadas = ordenar((abertas.itens + resto.itens).associateBy { it.id }.values)
                EstadoChamadasRecebidas(
                    status = if (chamadas.isEmpty() && !resto.temMais) StatusChamadasRecebidas.VAZIO else StatusChamadasRecebidas.CONTEUDO,
                    chamadas = chamadas,
                    temMais = resto.temMais,
                )
            } catch (_: TimeoutCancellationException) {
                depoisDaFalha(null, pedindoMais)
            } catch (cancelada: CancellationException) {
                throw cancelada
            } catch (erro: Exception) {
                depoisDaFalha(erro as? ErroDaApi, pedindoMais)
            }
            _estado.value = nova
        }.also { leitura = it }
    }

    private class Paginas(val itens: List<ChamadaResumoDto>, val lidas: Int, val temMais: Boolean)

    private suspend fun lerPaginas(estado: String?, ate: Int): Paginas {
        val itens = mutableListOf<ChamadaResumoDto>()
        val cursoresVistos = mutableSetOf<String>()
        var cursor: String? = null
        var lidas = 0
        do {
            val pagina = withTimeout(prazoMs) { listar(estado, cursor, POR_PAGINA) }
            itens += pagina.itens
            lidas += 1
            cursor = pagina.proximoCursor
            // Cursor que volta não avança: sem isto o laço pediria a mesma página para sempre.
            if (cursor != null && !cursoresVistos.add(cursor)) error("cursor repetido")
        } while (cursor != null && lidas < ate)
        return Paginas(itens, lidas, temMais = cursor != null)
    }

    private fun depoisDaFalha(erro: ErroDaApi?, pedindoMais: Boolean): EstadoChamadasRecebidas {
        val tela = _estado.value.copy(lendo = false, atualizando = false)
        return when {
            erro?.recursoDesligado == true -> esvaziar(StatusChamadasRecebidas.DESLIGADO)
            erro?.contaSuspensa == true -> esvaziar(StatusChamadasRecebidas.CONTA_SUSPENSA)
            tela.status == StatusChamadasRecebidas.CONTEUDO ->
                if (pedindoMais) tela.copy(falhouAoCarregarMais = true) else tela.copy(desatualizada = true)
            erro?.codigo == CodigoErroAPI.SEM_REDE -> tela.copy(status = StatusChamadasRecebidas.SEM_REDE)
            else -> tela.copy(status = StatusChamadasRecebidas.ERRO)
        }
    }

    private fun esvaziar(status: StatusChamadasRecebidas): EstadoChamadasRecebidas {
        paginas = 1
        return EstadoChamadasRecebidas(status = status)
    }

    private fun ordenar(chamadas: Collection<ChamadaResumoDto>): List<ChamadaResumoDto> {
        val instante = agora()
        return chamadas
            .map { if (it.estado == ABERTA && venceu(it, instante)) it.copy(estado = EXPIRADA) else it }
            .sortedWith(
                compareByDescending<ChamadaResumoDto> { it.estado == ABERTA }
                    .thenByDescending { FormatoChamada.instante(it.criadaEm) ?: Instant.MIN }
                    .thenBy { it.id },
            )
    }

    /** A aberta cujo prazo já passou, e que o servidor ainda não expirou, já não pode ser respondida. */
    private fun venceu(chamada: ChamadaResumoDto, instante: Instant): Boolean =
        FormatoChamada.instante(chamada.expiraEm)?.let { !instante.isBefore(it) } == true

    companion object {
        /** O máximo que `minhas_chamadas` devolve por página. */
        const val POR_PAGINA = 20
        const val PRAZO_POR_PAGINA_MS = 20_000L
        private const val ABERTA = "aberta"
        private const val EXPIRADA = "expirada"
    }
}
