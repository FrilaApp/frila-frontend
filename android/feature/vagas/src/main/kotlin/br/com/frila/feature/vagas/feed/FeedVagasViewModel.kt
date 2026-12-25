package br.com.frila.feature.vagas.feed

import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.RepositorioVagas
import br.com.frila.core.rede.aindaDisponivelEm
import br.com.frila.core.rede.ResultadoVagas
import br.com.frila.core.rede.VagaAbertaDto
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val FUSO_BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
private val INICIO_MANHA: LocalTime = LocalTime.of(6, 0)
private val INICIO_TARDE: LocalTime = LocalTime.of(12, 0)
private val INICIO_NOITE: LocalTime = LocalTime.of(18, 0)

/**
 * Feed de vagas abertas (RF05/RF07/RN01). `escopo` é nulo em produção (usa `viewModelScope`); testes
 * injetam um escopo próprio e esperam o `Job` devolvido com `.join()` — ver a nota detalhada em
 * `br.com.frila.feature.entrada.entrada.EntradaViewModel` sobre por que isso é necessário com
 * o cliente Ktor de `:core:rede`.
 */
class FeedVagasViewModel(
    private val servicoVagas: ServicoVagas,
    private val armazenamentoPreferencias: ArmazenamentoPreferenciasFiltro = ArmazenamentoPreferenciasFiltroEmMemoria(),
    escopo: CoroutineScope? = null,
    private val repositorioVagas: RepositorioVagas? = null,
    private val agora: () -> Instant = Instant::now,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    /** I1PonzKJ: estabelecimentos que o profissional bloqueou nesta sessão não aparecem no feed (iOS: `FeedVagasViewModel.bloqueios`). */
    private val bloqueios: BloqueiosDaSessao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoFeed())
    val estado: StateFlow<EstadoFeed> = _estado.asStateFlow()

    private val vagasVistas = mutableSetOf<String>()

    /**
     * Vagas que o servidor acabou de recusar com `vaga_encerrada`, e até quando ficam fora da lista (OiL8roRZ, paridade
     * com `FeedVagasViewModel.retiradas` do iOS). O agendador fecha a vaga em até um minuto: nesse intervalo
     * `vagas_abertas` ainda pode trazê-la. Depois do prazo vale o servidor, porque uma posição pode reabrir em urgência.
     */
    private val retiradas = mutableMapOf<String, Instant>()

    fun registrarVagaVista(id: String) {
        if (vagasVistas.add(id)) registrarEvento(EventoDeTelemetria.VAGA_VISTA, id, null)
    }

    /** A candidatura voltou `409 vaga_encerrada`: a vaga sai da lista já, sem esperar a próxima leitura. */
    fun retirarEncerrada(vagaId: String) {
        retiradas[vagaId] = agora().plus(PRAZO_FORA_DA_LISTA)
        val status = _estado.value.status
        if (status == StatusFeed.SUCESSO || status == StatusFeed.VAZIO) aplicarFiltros()
    }

    private fun limparRetiradasVencidas(instante: Instant = agora()) {
        retiradas.entries.removeAll { !instante.isBefore(it.value) }
    }

    private var vagasCarregadas: List<VagaAbertaDto> = emptyList()
    private var validadeDoCache: Job? = null

    /** A página seguinte em voo. Uma primeira página nova a cancela: a página pedida antes não se junta à lista nova. */
    private var paginaEmVoo: Job? = null

    init {
        repositorioVagas?.observarInvalidacao {
            validadeDoCache?.cancel()
            vagasCarregadas = emptyList()
            retiradas.clear()
            _estado.value = EstadoFeed()
        }
        // Bloquear (ou desbloquear) com o feed aberto refaz a lista já carregada, sem nova ida ao servidor. Antes de a lista chegar,
        // ou com ela em erro, não há o que refazer: o próprio carregamento já filtra pelo conjunto.
        bloqueios?.let { sessao ->
            escopoDeTrabalho.launch {
                sessao.alvos.collect {
                    val status = _estado.value.status
                    if (status == StatusFeed.SUCESSO || status == StatusFeed.VAZIO) aplicarFiltros()
                }
            }
        }
    }

    private fun VagaAbertaDto.deEstabelecimentoBloqueado(): Boolean =
        bloqueios?.contem(TipoDeAlvo.ESTABELECIMENTO, estabelecimento.id) == true

    private var preferenciasRestauradas = false
    private var gravacaoPreferencia: Job? = null

    private suspend fun restaurarPreferencias() {
        if (preferenciasRestauradas) return
        try {
            withTimeoutOrNull(2_000) {
                val salva = armazenamentoPreferencias.obterFaixaRemuneracaoHora()
                // Uma interação durante a leitura tem prioridade sobre o valor antigo.
                if (!preferenciasRestauradas) {
                    salva?.let {
                        _estado.update { estado -> estado.copy(
                            faixaRemuneracaoHora = FaixaRemuneracaoHora(it.minima, it.maxima, it.ativa),
                        ) }
                    }
                    preferenciasRestauradas = true
                }
            }
        } catch (_: IOException) {
            // O feed continua disponível; não apaga nem sobrescreve a preferência indisponível.
        }
    }

    private fun persistirPreferencia(operacao: suspend () -> Unit): Job {
        preferenciasRestauradas = true
        val anterior = gravacaoPreferencia
        return escopoDeTrabalho.launch {
            anterior?.join()
            try {
                operacao()
            } catch (_: IOException) {
                _estado.update { it.copy(mensagemErro = "Não foi possível salvar os filtros. Tente novamente.") }
            }
        }.also { gravacaoPreferencia = it }
    }

    fun carregar(): Job {
        _estado.update { it.copy(status = StatusFeed.CARREGANDO, mensagemErro = null, semPontoBase = false, perfilIncompativel = false) }
        return escopoDeTrabalho.launch {
            try {
                restaurarPreferencias()
                // Exibe o disco antes de esperar a rede, inclusive na abertura offline.
                repositorioVagas?.obterCache()?.let(::aplicarResultado)
                aplicarResultado(buscarVagas())
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                _estado.update {
                    it.copy(
                        status = StatusFeed.ERRO,
                        mensagemErro = mensagemDeErro(erro),
                        semPontoBase = faltaPontoBase(erro),
                        perfilIncompativel = ehPerfilIncompativel(erro),
                    )
                }
            }
        }
    }

    /** Como no iOS (`FalhaDaLista.perfilIncompativel`): a lista é de quem procura turno; conta de contratante recebe `422 perfil_incompativel`. */
    private fun ehPerfilIncompativel(erro: Exception): Boolean =
        erro is ErroDaApi && erro.codigo == CodigoErroAPI.PERFIL_INCOMPATIVEL

    /** Como no iOS (`FalhaDoFeed.semPontoDeReferencia`): sem ponto base, o servidor não tem de onde medir. */
    private fun faltaPontoBase(erro: Exception): Boolean =
        erro is ErroDaApi && erro.codigo == CodigoErroAPI.CAMPO_OBRIGATORIO && erro.detalhes == "latitude"

    /**
     * O feed não lê a posição do aparelho: o servidor ordena pelo ponto base do perfil, como no iOS.
     * Sem filtro de raio no servidor: ampliar o chip continua sendo uma operação local.
     */
    private suspend fun buscarVagas(): ResultadoVagas =
        repositorioVagas?.listar() ?: ResultadoVagas(servicoVagas.listarVagasAbertas(), emCache = false)

    private fun aplicarResultado(resultado: ResultadoVagas) {
        val aplicar = {
            validadeDoCache?.cancel()
            paginaEmVoo?.cancel()
            vagasCarregadas = resultado.vagas
            _estado.update {
                it.copy(
                    emCache = resultado.emCache,
                    // O cache é só a primeira página, e offline não há a seguinte.
                    haMaisPaginas = !resultado.emCache && resultado.vagas.size >= ServicoVagas.TAMANHO_DA_PAGINA_DO_FEED,
                    carregandoMais = false,
                )
            }
            aplicarFiltros()
            if (resultado.emCache) validadeDoCache = escopoDeTrabalho.launch {
                while (vagasCarregadas.isNotEmpty()) {
                    val proximoFim = vagasCarregadas.minOf { instanteDoServidor(it.fimEm) }
                    delay(Duration.between(agora(), proximoFim).toMillis().coerceAtLeast(1))
                    repositorioVagas?.usarSeValido { aplicarFiltros() }
                }
            }
        }
        if (repositorioVagas == null) aplicar() else repositorioVagas.usarSeValido(aplicar)
    }

    /**
     * A página seguinte do feed, a partir de quantas vagas já estão carregadas (paridade com `carregarMais` do iOS). Só com a lista
     * da rede na tela, sem outra página, carga ou puxar para atualizar em voo. As repetidas (a ordem do servidor mudou entre as
     * páginas) ficam de fora pelo id. Uma falha não apaga o que está na tela, e o próximo pedido tenta de novo.
     */
    fun carregarMais(): Job {
        val atual = _estado.value
        if (!atual.haMaisPaginas || atual.carregandoMais || atual.emCache || atual.atualizando ||
            (atual.status != StatusFeed.SUCESSO && atual.status != StatusFeed.VAZIO)
        ) {
            return escopoDeTrabalho.launch { }
        }
        val deslocamento = vagasCarregadas.size
        _estado.update { it.copy(carregandoMais = true) }
        return escopoDeTrabalho.launch {
            try {
                val pagina = repositorioVagas?.proximaPagina(deslocamento)
                    ?: servicoVagas.listarVagasAbertas(deslocamento = deslocamento)
                val juntar = {
                    val vistas = HashSet<String>()
                    vagasCarregadas = (vagasCarregadas + pagina).filter { vistas.add(it.id) }
                    _estado.update {
                        it.copy(haMaisPaginas = pagina.size >= ServicoVagas.TAMANHO_DA_PAGINA_DO_FEED, carregandoMais = false)
                    }
                    aplicarFiltros()
                }
                if (repositorioVagas == null) juntar() else repositorioVagas.usarSeValido(juntar)
            } catch (erro: CancellationException) {
                // Quem cancela já desligou `carregandoMais` (a primeira página nova, ou o fim da sessão). Desligar aqui de novo
                // apagaria a trava de uma página pedida depois.
                throw erro
            } catch (_: Exception) {
                _estado.update { it.copy(carregandoMais = false) }
            }
        }.also { paginaEmVoo = it }
    }

    /** Mesma operação de [carregar]; nome próprio só para deixar a intenção explícita na tela de erro. */
    fun tentarNovamente(): Job = carregar()

    /**
     * Recarregamento reativo via pull-to-refresh (RNF10). Preserva a lista e filtros ativos
     * enquanto atualiza os dados em segundo plano com indicador de progresso no topo.
     */
    fun atualizar(): Job {
        _estado.update { it.copy(atualizando = true, mensagemErro = null) }
        return escopoDeTrabalho.launch {
            try {
                aplicarResultado(buscarVagas())
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                _estado.update { it.copy(mensagemErro = mensagemDeErro(erro)) }
            } finally {
                _estado.update { it.copy(atualizando = false) }
            }
        }
    }

    /**
     * Só com a lista na tela (SUCESSO ou VAZIO) e sem carga ou puxar para atualizar em voo, como o iOS: em CARREGANDO a releitura
     * disputaria a carga e, se esta falhasse depois, trocaria a lista por erro; em ERRO ela chamaria o servidor à toa e, se a
     * resposta virasse SUCESSO, deixaria a mensagem de erro e as marcas de `semPontoBase` e `perfilIncompativel` para trás.
     */
    private fun podeReler(): Boolean = _estado.value.let {
        (it.status == StatusFeed.SUCESSO || it.status == StatusFeed.VAZIO) && !it.atualizando &&
            // Como o iOS: com mais de uma página na tela, ou a seguinte em voo, a releitura da primeira apagaria o que a pessoa rolou.
            vagasCarregadas.size <= ServicoVagas.TAMANHO_DA_PAGINA_DO_FEED && !it.carregandoMais
    }

    /**
     * Releitura automática (volta do segundo plano, push): troca a lista sem indicador e sem esqueleto, e uma falha deixa a lista
     * como está, sem mensagem de erro (a tela não pode piscar nem perder o que mostra). Paridade com a releitura em silêncio do iOS.
     */
    fun atualizarEmSilencio(): Job = escopoDeTrabalho.launch {
        if (!podeReler()) return@launch
        try {
            val resultado = buscarVagas()
            // A carga ou um erro pode ter começado durante a leitura: quem manda na tela agora não é esta releitura.
            if (podeReler()) aplicarResultado(resultado)
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            // Segue com o que já está na tela.
        }
    }

    /**
     * Vaga já carregada pelo feed, pelo id — usado pela navegação para abrir o detalhe sem
     * refazer a chamada de `/rpc/vagas_abertas` só para reler o mesmo objeto.
     */
    fun encontrarVagaPorId(id: String): VagaAbertaDto? {
        val instante = agora()
        limparRetiradasVencidas(instante)
        return vagasCarregadas.firstOrNull {
            it.id == id && !it.deEstabelecimentoBloqueado() && it.id !in retiradas &&
                (!_estado.value.emCache || it.aindaDisponivelEm(instante))
        }
    }

    fun aoAlterarTextoBusca(texto: String) {
        _estado.update { it.copy(textoBusca = texto) }
        aplicarFiltros()
    }

    fun aoLimparBusca() {
        _estado.update { it.copy(textoBusca = "") }
        aplicarFiltros()
    }

    fun aoSelecionarFiltroDistancia(filtro: FiltroDistancia) {
        _estado.update { it.copy(filtroDistancia = filtro) }
        aplicarFiltros()
    }

    /** `null` seleciona "todas as funções". */
    fun aoSelecionarFiltroFuncao(funcao: String?) {
        _estado.update { it.copy(filtroFuncao = funcao) }
        aplicarFiltros()
    }

    fun aoAbrirFiltrosAvancados() {
        _estado.update { it.copy(exibindoFiltrosAvancados = true) }
    }

    fun aoFecharFiltrosAvancados() {
        _estado.update { it.copy(exibindoFiltrosAvancados = false) }
    }

    fun aoSelecionarFiltroRemuneracao(filtro: FiltroRemuneracao) {
        _estado.update { it.copy(filtroRemuneracao = filtro) }
        aplicarFiltros()
    }

    /**
     * RF05/RN01: Atualiza a faixa de remuneração líquida por hora através do RangeSlider
     * e persiste a preferência localmente.
     */
    fun aoAlterarFaixaRemuneracaoHora(faixa: ClosedFloatingPointRange<Float>, ativa: Boolean = true): Job {
        _estado.update {
            it.copy(
                faixaRemuneracaoHora = FaixaRemuneracaoHora(
                    minima = faixa.start,
                    maxima = faixa.endInclusive,
                    ativa = ativa,
                ),
            )
        }
        aplicarFiltros()
        return persistirPreferencia {
            armazenamentoPreferencias.salvarFaixaRemuneracaoHora(faixa.start, faixa.endInclusive, ativa)
        }
    }

    /** Desativa o filtro de faixa por hora sem apagar os limites configurados. */
    fun aoDesativarFaixaRemuneracaoHora(): Job {
        val faixa = _estado.value.faixaRemuneracaoHora.copy(ativa = false)
        _estado.update { it.copy(faixaRemuneracaoHora = faixa) }
        aplicarFiltros()
        return persistirPreferencia {
            armazenamentoPreferencias.salvarFaixaRemuneracaoHora(faixa.minima, faixa.maxima, false)
        }
    }

    fun aoSelecionarFiltroPeriodo(filtro: FiltroPeriodo) {
        _estado.update { it.copy(filtroPeriodo = filtro) }
        aplicarFiltros()
    }

    /** RF10/RNF04: reordena 100% em memória sobre [vagasCarregadas] — 0 requisições HTTP. */
    fun aoSelecionarOrdenacao(opcao: OpcaoOrdenacaoVagas) {
        _estado.update { it.copy(opcaoOrdenacao = opcao) }
        aplicarFiltros()
    }

    fun aoLimparFiltrosAvancados(): Job {
        _estado.update {
            it.copy(
                filtroRemuneracao = FiltroRemuneracao.QUALQUER,
                filtroPeriodo = FiltroPeriodo.QUALQUER,
                faixaRemuneracaoHora = FaixaRemuneracaoHora.PADRAO,
            )
        }
        aplicarFiltros()
        return persistirPreferencia { armazenamentoPreferencias.limparFaixaRemuneracaoHora() }
    }

    private fun aplicarFiltros() {
        val filtroAtual = _estado.value
        val instante = agora()
        limparRetiradasVencidas(instante)
        if (filtroAtual.emCache) vagasCarregadas = vagasCarregadas.filter { it.aindaDisponivelEm(instante) }
        val termoBusca = filtroAtual.textoBusca.trim()

        val visiveis = vagasCarregadas.filterNot { it.deEstabelecimentoBloqueado() || it.id in retiradas }
        val filtradas = visiveis
            .filter { vaga ->
                termoBusca.isBlank() ||
                    vaga.funcao.nome.contains(termoBusca, ignoreCase = true) ||
                    vaga.estabelecimento.nome.contains(termoBusca, ignoreCase = true)
            }
            .filter { vaga ->
                val limite = filtroAtual.filtroDistancia.limiteKm
                limite == null || vaga.distanciaKm <= limite
            }
            .filter { vaga ->
                filtroAtual.filtroFuncao == null || vaga.funcao.nome == filtroAtual.filtroFuncao
            }
            .filter { vaga ->
                val minimo = filtroAtual.filtroRemuneracao.minimoCentavos
                minimo == null || vaga.valorCentavos >= minimo
            }
            .filter { vaga ->
                val faixaHora = filtroAtual.faixaRemuneracaoHora
                if (!faixaHora.ativa) {
                    true
                } else {
                    val valorHora = vaga.calcularValorHoraReais()
                    valorHora >= faixaHora.minima && valorHora <= faixaHora.maxima
                }
            }
            .filter { vaga -> filtroAtual.filtroPeriodo.aceita(vaga.inicioEm) }
            .sortedWith(comparadorPara(filtroAtual.opcaoOrdenacao))
            .map { it.paraItem() }

        val funcoesDisponiveis = visiveis.map { it.funcao.nome }.distinct().sorted()

        _estado.update {
            it.copy(
                status = if (filtradas.isEmpty()) StatusFeed.VAZIO else StatusFeed.SUCESSO,
                vagas = filtradas,
                funcoesDisponiveis = funcoesDisponiveis,
            )
        }
    }

    private fun mensagemDeErro(erro: Exception): String = when ((erro as? ErroDaApi)?.codigo?.name) {
        "SEM_REDE" -> "Sem conexão. Verifique sua internet e tente de novo."
        "PERFIL_INCOMPATIVEL" -> TEXTO_PERFIL_INCOMPATIVEL
        else -> "Não foi possível carregar as vagas. Tente de novo em instantes."
    }

    companion object {
        val PRAZO_FORA_DA_LISTA: Duration = Duration.ofMinutes(2)
    }
}

/**
 * RF10: desempate cruzado — cada ordenação quebra empates pela outra dimensão, nunca por ordem
 * de chegada arbitrária.
 */
private fun comparadorPara(opcao: OpcaoOrdenacaoVagas): Comparator<VagaAbertaDto> = when (opcao) {
    OpcaoOrdenacaoVagas.MENOR_DISTANCIA ->
        compareBy<VagaAbertaDto> { it.distanciaKm }.thenByDescending { it.valorCentavos }
    OpcaoOrdenacaoVagas.MAIOR_VALOR ->
        compareByDescending<VagaAbertaDto> { it.valorCentavos }.thenBy { it.distanciaKm }
}

/**
 * Calcula o valor líquido por hora de uma vaga em reais (RF05/RN01).
 * O valor anunciado é integral sem comissões da plataforma (RN01).
 */
fun VagaAbertaDto.calcularValorHoraReais(): Double {
    val inicio = runCatching { instanteDoServidor(inicioEm) }.getOrNull()
    val fim = runCatching { instanteDoServidor(fimEm) }.getOrNull()
    val duracaoHoras = if (inicio != null && fim != null) {
        val minutos = Duration.between(inicio, fim).toMinutes()
        if (minutos > 0) minutos / 60.0 else 1.0
    } else {
        1.0
    }
    val totalReais = valorCentavos / 100.0
    return totalReais / duracaoHoras
}

private fun FiltroPeriodo.aceita(inicioEm: String): Boolean {
    if (this == FiltroPeriodo.QUALQUER) return true

    val horario = instanteDoServidor(inicioEm).atZone(FUSO_BRASILIA).toLocalTime()
    return when (this) {
        FiltroPeriodo.QUALQUER -> true
        FiltroPeriodo.MANHA -> horario >= INICIO_MANHA && horario < INICIO_TARDE
        FiltroPeriodo.TARDE -> horario >= INICIO_TARDE && horario < INICIO_NOITE
        FiltroPeriodo.NOITE -> horario >= INICIO_NOITE || horario < INICIO_MANHA
    }
}
