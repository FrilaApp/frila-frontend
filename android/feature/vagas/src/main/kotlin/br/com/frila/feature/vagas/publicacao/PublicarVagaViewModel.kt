package br.com.frila.feature.vagas.publicacao

import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EventoDeTelemetria
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.core.rede.ValorParaCompararDto
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Como a vaga é preenchida (RN24). [chave] é o valor do contrato (`ModoPreenchimento`). */
enum class ModoDaVaga(val chave: String) { URGENCIA("urgencia"), SELECAO("selecao") }

/** Campos do formulário que podem receber uma recusa. */
enum class CampoPublicacao { ESTABELECIMENTO, FUNCAO, INICIO, FIM, LOCAL, VALOR, POSICOES, RESPONSAVEL, MODO, TRAJE, OBSERVACOES }

/** Erro que não é de um campo só, mostrado acima do botão. */
enum class ErroGlobalPublicacao(val mensagem: String) {
    CONFIRA_CAMPOS(TextosPublicarVaga.ERRO_CONFIRA_CAMPOS),
    SELECAO_SEM_ANTECEDENCIA(TextosPublicarVaga.ERRO_SELECAO_SEM_ANTECEDENCIA),
    PERFIL_INCOMPATIVEL(TextosPublicarVaga.ERRO_PERFIL_INCOMPATIVEL),
    SEM_PERMISSAO(TextosPublicarVaga.ERRO_SEM_PERMISSAO),
    CONTA_SUSPENSA(TextosPublicarVaga.ERRO_CONTA_SUSPENSA),
    SESSAO_EXPIRADA(TextosPublicarVaga.ERRO_SESSAO),
    SEM_REDE(TextosPublicarVaga.ERRO_SEM_REDE),
    ANTI_CONTATO(TextosPublicarVaga.ERRO_ANTI_CONTATO),
    RECUSADA_NA_FILA(TextosPublicarVaga.RECUSADA_NA_FILA),
    SEM_SESSAO(PedidoDaSessao.SEM_SESSAO),
    GENERICO(TextosPublicarVaga.ERRO_GENERICO),
}

/**
 * O estabelecimento em nome do qual a vaga é publicada. Endereço, Região Administrativa e ponto vêm
 * do cadastro (contrato 0.2.20: o turno nasce com os do estabelecimento); o contratante só ajusta o
 * texto do endereço.
 */
data class EstabelecimentoDaVaga(
    val id: String,
    val endereco: String,
    val regiaoAdministrativa: String,
    val ponto: CoordenadaDto,
    /** O nome da casa, como o profissional o lê na vaga. */
    val nome: String = "",
)

data class EstadoPublicarVaga(
    val funcoes: List<FuncaoDto> = emptyList(),
    val carregandoFuncoes: Boolean = false,
    val falhaAoCarregarFuncoes: Boolean = false,
    val funcaoId: String? = null,
    val inicio: Instant,
    val fim: Instant,
    val modo: ModoDaVaga = ModoDaVaga.URGENCIA,
    val local: String = "",
    val nomeDaCasa: String = "",
    /** A região do cadastro da casa; vai junto do endereço na vaga. */
    val regiaoAdministrativa: String = "",
    /** Texto digitado, em reais. */
    val valor: String = "",
    val posicoes: String = "1",
    val incluiRefeicao: Boolean = false,
    val incluiTransporte: Boolean = false,
    val exigeMaterialProprio: Boolean = false,
    val responsavelLocal: String = "",
    val traje: String = "",
    val observacoes: String = "",
    val participaRateio: Boolean = false,
    /** Quando avisar a casa se a vaga seguir vazia (`alerta_antecedencia_min`, contrato 0.2.x): 120, 180 (padrão) ou 360 minutos antes do início. */
    val alertaAntecedenciaMin: Int = 180,
    val naFila: Boolean = false,
    val enviadaPelaFila: Boolean = false,
    val enviando: Boolean = false,
    /** Mensagem por campo, preenchida pela validação local ou pela recusa do servidor. */
    val errosDeCampo: Map<CampoPublicacao, String> = emptyMap(),
    val erro: ErroGlobalPublicacao? = null,
    val publicada: VagaPublicadaDto? = null,
    /**
     * A publicação já montada, com a `chave` de idempotência, enquanto o resultado é incerto (sem rede,
     * resposta ilegível). Reenviar manda exatamente este corpo: a mesma vaga, nunca uma segunda.
     */
    val pendente: NovaVagaDto? = null,
    /** O relógio do aparelho no último cálculo; só a tela de seleção depende dele. */
    val agora: Instant,
) {
    val concluida: Boolean get() = publicada != null || enviadaPelaFila
    val podeEditar: Boolean get() = !enviando && !concluida && !naFila && pendente == null
    val valorCentavos: Long? get() = lerCentavos(valor)
    val posicoesNumero: Int? get() = posicoes.toIntOrNull()?.takeIf { it in POSICOES_MIN..POSICOES_MAX }
    val duracao: Duration get() = Duration.between(inicio, fim)

    /** Valor por pessoa vezes as posições (RN01: o profissional recebe o valor integral). */
    val valorTotalCentavos: Long? get() {
        val centavos = valorCentavos ?: return null
        val quantidade = posicoesNumero ?: return null
        return centavos * quantidade
    }

    /** Referência para o contratante: o valor anunciado é por turno, não por hora. `null` sem duração válida. */
    val valorPorHoraCentavos: Long? get() {
        val centavos = valorCentavos ?: return null
        val minutos = duracao.toMinutes()
        if (minutos <= 0) return null
        return (centavos * 60 + minutos / 2) / minutos
    }

    /** RN24: a seleção só existe com o início a mais de 24 horas. */
    val selecaoDisponivel: Boolean get() = inicio.isAfter(agora.plus(ANTECEDENCIA_DA_SELECAO))

    /** D2 (MS-RF02, cHT8Zvtw): até quando a casa escolhe, 24 h antes do início; `null` fora do modo seleção (como o iOS). */
    val prazoDeEscolha: Instant? get() =
        if (modo == ModoDaVaga.SELECAO && selecaoDisponivel) inicio.minus(ANTECEDENCIA_DA_SELECAO) else null

    /** A vaga nasce com menos de 12 horas para escolher: o formulário avisa antes de publicar. 12 h exatas não é curta. */
    val janelaDeEscolhaCurta: Boolean get() {
        val prazo = prazoDeEscolha ?: return false
        return Duration.between(agora, prazo) < JANELA_DE_ESCOLHA_CURTA
    }

    companion object {
        /** As antecedências do aviso de vaga vazia, em minutos, na ordem da tela: 2, 3 (padrão) e 6 horas. */
        val ALERTAS_DE_ANTECEDENCIA_MIN = listOf(120, 180, 360)
        const val POSICOES_MIN = 1
        const val POSICOES_MAX = 200
        val ANTECEDENCIA_DA_SELECAO: Duration = Duration.ofHours(24)

        /** Abaixo disso a janela de escolha é "curta" (iOS `janelaDeEscolhaCurta`; inferência do app, o requisito não fixa). */
        val JANELA_DE_ESCOLHA_CURTA: Duration = Duration.ofHours(12)
    }
}

/**
 * Publicação de vaga pelo contratante (RF04, RN02, RN24, UC01; paridade com `PublicarVagaViewModel` de
 * `PublicarVaga.swift`). Valida tudo o que o contrato exige antes de chamar a rede e mostra todos os
 * campos errados de uma vez.
 *
 * Idempotência: a `chave` nasce uma vez por publicação. Se a resposta se perde (sem rede, corpo que
 * não é JSON), o formulário trava e "Tentar novamente" reenvia o mesmo corpo com a mesma `chave`; o
 * servidor devolve a mesma vaga. Só uma recusa definitiva ([CodigoErroAPI.recusaDefinitivaDePublicacao])
 * descarta o corpo e libera a edição, com `chave` nova na próxima tentativa. Nenhuma falha deixa o
 * botão preso em "Publicando…".
 *
 * [buscarFuncoes] é `ServicoVagas.listarFuncoes`; [enviarVaga] é `ServicoVagas.publicarVaga`.
 * `escopo`: mesma razão do `PerfilViewModel`. [relogio] e [novaChave] existem para o teste.
 */
class PublicarVagaViewModel(
    private val estabelecimento: EstabelecimentoDaVaga,
    private val buscarFuncoes: suspend () -> List<FuncaoDto>,
    private val enviarVaga: suspend (NovaVagaDto) -> VagaPublicadaDto,
    private val relogio: () -> Instant = Instant::now,
    private val novaChave: () -> String = { UUID.randomUUID().toString() },
    escopo: CoroutineScope? = null,
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    /** `ServicoVagas.valoresParaComparar`, já sabendo se o recurso `valor_sugerido` está ligado; sem ele não há tabela. */
    lerValoresParaComparar: suspend () -> List<ValorParaCompararDto> = { emptyList() },
    /** O que sobrevive à saída da tela enquanto o resultado é incerto. */
    private val guarda: GuardaDaPublicacao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    /** A tabela da convenção coletiva desta visita, fora do estado do formulário ([LeituraParaComparar]). */
    val paraComparar = LeituraParaComparar(escopoDeTrabalho, lerValoresParaComparar)

    private val naGuarda = guarda?.abrir(estabelecimento.id)
    private val _estado = MutableStateFlow(naGuarda?.first?.copy(enviando = false) ?: estadoInicial())
    val estado: StateFlow<EstadoPublicarVaga> = _estado.asStateFlow()

    private var contaObservada = contaAtual()
    private var geracaoObservada = filaDeAcoes?.geracao()
    init {
        reconciliarComAFila()
        filaDeAcoes?.let { fila -> escopoDeTrabalho.launch { fila.versao.collect { reconciliarComAFila() } } }
        guarda?.let { escopoDeTrabalho.launch { manterGuarda(it) } }
    }

    /** Guarda o formulário enquanto há um pedido sem resposta; o que foi para a fila é dela. */
    private suspend fun manterGuarda(guarda: GuardaDaPublicacao) {
        var minha: String? = null
        _estado.collect { estado ->
            val incerta = estado.pendente?.chave?.takeUnless { estado.naFila || estado.concluida }
            if (incerta != null) {
                guarda.manter(estabelecimento.id, estado, naGuarda!!.second)
            } else {
                minha?.let { dela -> guarda.tirar(estabelecimento.id, naGuarda!!.second) { it.pendente?.chave == dela } }
            }
            minha = incerta
        }
    }

    private fun reconciliarComAFila() {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual()
        if (conta != contaObservada || geracaoObservada != fila.geracao()) {
            contaObservada = conta
            geracaoObservada = fila.geracao()
            _estado.value = estadoInicial()
        }
        if (conta == null) return
        synchronized(fila) {
            val acao = fila.pendentes().firstOrNull {
                it.tipo == TipoAcaoPendente.PUBLICACAO_VAGA && it.contaId == conta && it.publicacao?.estabelecimentoId == estabelecimento.id
            }
            val recusa = fila.recusadas().any {
                it.tipo == TipoAcaoPendente.PUBLICACAO_VAGA && it.contaId == conta && it.estabelecimentoId == estabelecimento.id
            }
            _estado.update { e -> when {
                acao != null -> e.copy(naFila = true, pendente = acao.publicacao, enviando = false, erro = null)
                recusa && !e.enviando -> (if (e.naFila) estadoInicial().copy(funcoes = e.funcoes) else e)
                    .copy(naFila = false, pendente = null, erro = ErroGlobalPublicacao.RECUSADA_NA_FILA)
                e.naFila -> e.copy(naFila = false, pendente = null, enviadaPelaFila = true)
                else -> e
            } }
        }
    }

    private fun guardarNaFila(corpo: NovaVagaDto, toque: Instant, conta: String?, pedido: PedidoDaSessao): Boolean {
        val fila = filaDeAcoes ?: return false
        val geracao = pedido.geracaoDaFila ?: return false
        if (conta == null || contaAtual() != conta || !pedido.aindaVale()) return false
        return try {
            synchronized(fila) {
                val existente = fila.pendentes().any {
                    it.tipo == TipoAcaoPendente.PUBLICACAO_VAGA && it.contaId == conta && it.publicacao?.estabelecimentoId == estabelecimento.id
                }
                if (!existente) {
                    val acao = AcaoPendente(TipoAcaoPendente.PUBLICACAO_VAGA, conta, toque.toString(), chave = corpo.chave, publicacao = corpo)
                    if (!fila.enfileirar(acao, geracao)) return false
                    registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, null, null)
                }
                reconciliarComAFila()
            }
            true
        } catch (_: IOException) { false }
    }

    private fun estadoInicial(): EstadoPublicarVaga {
        val instanteAtual = relogio()
        val inicio = instanteAtual.plus(INICIO_PADRAO).truncatedTo(ChronoUnit.MINUTES)
        return EstadoPublicarVaga(
            inicio = inicio,
            fim = inicio.plus(DURACAO_PADRAO),
            local = estabelecimento.endereco,
            regiaoAdministrativa = estabelecimento.regiaoAdministrativa,
            nomeDaCasa = estabelecimento.nome,
            agora = instanteAtual,
        )
    }

    private fun editar(vararg campos: CampoPublicacao, mudar: EstadoPublicarVaga.() -> EstadoPublicarVaga) {
        _estado.update {
            if (!it.podeEditar) {
                it
            } else {
                it.mudar().let { novo ->
                    novo.copy(errosDeCampo = novo.errosDeCampo - campos.toSet(), erro = null, agora = relogio())
                }
            }
        }
    }

    /** Carrega o catálogo de funções. Sem efeito se já carregou ou se está carregando. */
    fun carregarFuncoes(): Job {
        val atual = _estado.value
        if (atual.carregandoFuncoes || atual.funcoes.isNotEmpty()) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(carregandoFuncoes = true, falhaAoCarregarFuncoes = false) }
        return escopoDeTrabalho.launch {
            try {
                val funcoes = buscarFuncoes()
                _estado.update { it.copy(carregandoFuncoes = false, funcoes = funcoes, falhaAoCarregarFuncoes = funcoes.isEmpty()) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                // ErroDaApi, sem rede ou corpo que não é JSON: o seletor mostra a falha e deixa tentar de novo.
                _estado.update { it.copy(carregandoFuncoes = false, falhaAoCarregarFuncoes = true) }
            }
        }
    }

    fun escolherFuncao(id: String) = editar(CampoPublicacao.FUNCAO) { copy(funcaoId = id) }

    /** Mover o início leva o fim junto, para a duração não mudar (como no iOS). */
    fun editarInicio(inicio: Instant) = editar(CampoPublicacao.INICIO, CampoPublicacao.FIM, CampoPublicacao.MODO) {
        val duracao = if (fim.isAfter(this.inicio)) Duration.between(this.inicio, fim) else DURACAO_PADRAO
        val movido = copy(inicio = inicio, fim = inicio.plus(duracao), agora = relogio())
        // A seleção deixou de caber com o novo início: volta para urgência, que é o que a tela oferece.
        if (movido.modo == ModoDaVaga.SELECAO && !movido.selecaoDisponivel) movido.copy(modo = ModoDaVaga.URGENCIA) else movido
    }.also { avisarInicioInvalido() }

    /** Data que já passou ou além do limite de 60 dias é avisada ao escolher; o publicar continua recusando. */
    private fun avisarInicioInvalido() = _estado.update {
        val erroInicio = when {
            !it.podeEditar -> null
            !it.inicio.isAfter(it.agora) -> TextosPublicarVaga.HORARIO_INICIO_CAMPO
            !inicioDentroDoLimiteDeDias(it.inicio, it.agora) -> TextosPublicarVaga.HORARIO_INICIO_LIMITE_DIAS_CAMPO
            else -> null
        }
        if (erroInicio == null) it
        else it.copy(errosDeCampo = it.errosDeCampo + (CampoPublicacao.INICIO to erroInicio))
    }

    fun editarFim(fim: Instant) = editar(CampoPublicacao.FIM) { copy(fim = fim) }

    fun escolherModo(modo: ModoDaVaga) {
        _estado.update {
            when {
                !it.podeEditar -> it
                modo == ModoDaVaga.SELECAO && !it.copy(agora = relogio()).selecaoDisponivel ->
                    it.copy(errosDeCampo = it.errosDeCampo + (CampoPublicacao.MODO to TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO))
                else -> it.copy(modo = modo, errosDeCampo = it.errosDeCampo - CampoPublicacao.MODO - CampoPublicacao.INICIO, erro = null)
            }
        }
    }

    fun editarLocal(local: String) = editar(CampoPublicacao.LOCAL, CampoPublicacao.ESTABELECIMENTO) { copy(local = local) }

    fun editarValor(texto: String) = editar(CampoPublicacao.VALOR) { copy(valor = texto) }

    fun editarPosicoes(texto: String) = editar(CampoPublicacao.POSICOES) { copy(posicoes = texto.filter(Char::isDigit).take(3)) }

    fun maisUmaPosicao() = editar(CampoPublicacao.POSICOES) {
        copy(posicoes = ((posicoes.toIntOrNull() ?: 0) + 1).coerceIn(POSICOES_MIN_UI, POSICOES_MAX_UI).toString())
    }

    fun menosUmaPosicao() = editar(CampoPublicacao.POSICOES) {
        copy(posicoes = ((posicoes.toIntOrNull() ?: 2) - 1).coerceIn(POSICOES_MIN_UI, POSICOES_MAX_UI).toString())
    }

    fun alternarRefeicao(incluida: Boolean) = editar { copy(incluiRefeicao = incluida) }

    fun alternarTransporte(incluido: Boolean) = editar { copy(incluiTransporte = incluido) }

    fun alternarMaterialProprio(exige: Boolean) = editar { copy(exigeMaterialProprio = exige) }

    fun editarResponsavel(texto: String) = editar(CampoPublicacao.RESPONSAVEL) { copy(responsavelLocal = texto) }

    fun editarTraje(texto: String) = editar(CampoPublicacao.TRAJE) { copy(traje = texto) }

    fun editarObservacoes(texto: String) = editar(CampoPublicacao.OBSERVACOES) { copy(observacoes = texto) }

    fun alternarRateio(participa: Boolean) = editar { copy(participaRateio = participa) }

    /** Quando avisar a casa se a vaga seguir vazia. Só 2, 3 e 6 horas (as opções do iOS, `MaisOpcoesDoEstudio`); outro valor é ignorado. */
    fun escolherAlertaAntecedencia(minutos: Int) {
        if (minutos in EstadoPublicarVaga.ALERTAS_DE_ANTECEDENCIA_MIN) editar { copy(alertaAntecedenciaMin = minutos) }
    }

    /**
     * Antes de abrir a prévia: a mesma conferência do publicar, para ela nunca mostrar campo vazio ou horário que não vale. Com
     * erro, marca os campos como o publicar faria e devolve `false`. Não envia nada.
     */
    fun conferirParaPrevia(): Boolean {
        if (!_estado.value.podeEditar) return false
        val hora = relogio()
        val erros = validar(_estado.value.copy(agora = hora))
        // Sem erro local, o que já estava na tela fica: pode ser a recusa do servidor, que a pessoa ainda não corrigiu.
        _estado.update {
            if (erros.isEmpty()) it.copy(agora = hora) else it.copy(errosDeCampo = erros, erro = ErroGlobalPublicacao.CONFIRA_CAMPOS, agora = hora)
        }
        return erros.isEmpty()
    }

    /**
     * Valida e publica. Sem efeito durante o envio ou depois de publicada: o segundo toque não cria duas
     * vagas. Com uma publicação [EstadoPublicarVaga.pendente], reenvia o mesmo corpo sem validar de novo.
     */
    fun publicar(): Job {
        reconciliarComAFila()
        val atual = _estado.value
        if (atual.enviando || atual.concluida || atual.naFila) return escopoDeTrabalho.launch { }

        val corpo = atual.pendente ?: run {
            val hora = relogio()
            val validado = atual.copy(agora = hora)
            val erros = validar(validado)
            if (erros.isNotEmpty()) {
                _estado.update { it.copy(errosDeCampo = erros, erro = ErroGlobalPublicacao.CONFIRA_CAMPOS, agora = hora) }
                return escopoDeTrabalho.launch { }
            }
            montarCorpo(validado)
        }
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes) ?: run {
            _estado.update { it.copy(erro = ErroGlobalPublicacao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        val toque = relogio()
        val conta = pedido.conta ?: contaAtual()
        val geracao = pedido.geracaoDaFila
        // A resposta vale na sessão e na fila do toque; fora delas, a tela relê.
        fun outraSessao() = !pedido.aindaVale() || (filaDeAcoes != null && (contaAtual() != conta || filaDeAcoes.geracao() != geracao))
        fun largar() {
            _estado.update { it.copy(enviando = false) }
            reconciliarComAFila()
        }
        // A falha é por causa da sessão: a tela diz. A primeira tentativa que não saiu não fica pendente, e segue editável.
        fun disseQueNaoValeu(erro: Exception): Boolean {
            pedido.avisoDeSessao(erro) ?: return false
            val nadaSaiu = erro is SessaoMudou && atual.pendente == null
            _estado.update {
                it.copy(enviando = false, erro = ErroGlobalPublicacao.SEM_SESSAO, pendente = it.pendente.takeUnless { nadaSaiu })
            }
            return true
        }
        filaDeAcoes?.let { fila -> runCatching { fila.recusadas().filter {
            it.tipo == TipoAcaoPendente.PUBLICACAO_VAGA && it.contaId == conta && it.estabelecimentoId == estabelecimento.id
        }.forEach { fila.reconhecerRecusa(it.id) } }.onFailure { if (it !is IOException) throw it } }
        _estado.update { it.copy(enviando = true, errosDeCampo = emptyMap(), erro = null, pendente = corpo) }
        return escopoDeTrabalho.launch {
            try {
                val publicada = pedido.enviar { enviarVaga(corpo) }
                if (outraSessao()) return@launch largar()
                _estado.update { it.copy(enviando = false, publicada = publicada, pendente = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (disseQueNaoValeu(erro)) return@launch
                if (outraSessao()) return@launch largar()
                if (erro.codigo == CodigoErroAPI.SEM_REDE && guardarNaFila(corpo, toque, conta, pedido)) return@launch
                _estado.update { aplicarRecusa(it.copy(enviando = false), erro) }
            } catch (erro: Exception) {
                if (disseQueNaoValeu(erro)) return@launch
                if (outraSessao()) return@launch largar()
                // Corpo não-JSON de gateway ou campo ausente escapam do ErroDaApi; sem isto o botão
                // ficaria em "Publicando…" para sempre. O resultado é incerto: o corpo (e a chave) ficam
                // pendentes para um reenvio idempotente. A mensagem nunca carrega o corpo cru.
                _estado.update { it.copy(enviando = false, erro = ErroGlobalPublicacao.GENERICO) }
            }
        }
    }

    private fun montarCorpo(estado: EstadoPublicarVaga): NovaVagaDto = NovaVagaDto(
        estabelecimentoId = estabelecimento.id,
        funcaoId = estado.funcaoId!!,
        inicioEm = estado.inicio.truncatedTo(ChronoUnit.SECONDS).toString(),
        fimEm = estado.fim.truncatedTo(ChronoUnit.SECONDS).toString(),
        local = estado.local.trim(),
        regiaoAdministrativa = estabelecimento.regiaoAdministrativa,
        ponto = estabelecimento.ponto,
        valorCentavos = estado.valorCentavos!!,
        posicoes = estado.posicoesNumero!!,
        incluiRefeicao = estado.incluiRefeicao,
        incluiTransporte = estado.incluiTransporte,
        exigeMaterialProprio = estado.exigeMaterialProprio,
        responsavelLocal = estado.responsavelLocal.trim(),
        traje = estado.traje.trim().ifEmpty { null },
        participaRateio = estado.participaRateio,
        observacoes = estado.observacoes.trim().ifEmpty { null },
        modo = estado.modo.chave,
        alertaAntecedenciaMin = estado.alertaAntecedenciaMin,
        chave = novaChave(),
    )

    private fun validar(estado: EstadoPublicarVaga): Map<CampoPublicacao, String> = buildMap {
        if (estabelecimento.id.isBlank() || estabelecimento.regiaoAdministrativa.isBlank() ||
            !estabelecimento.ponto.latitude.isFinite() || !estabelecimento.ponto.longitude.isFinite()
        ) {
            put(CampoPublicacao.ESTABELECIMENTO, TextosPublicarVaga.ESTABELECIMENTO_CAMPO)
        }
        if (estado.funcoes.none { it.id == estado.funcaoId }) put(CampoPublicacao.FUNCAO, TextosPublicarVaga.FUNCAO_CAMPO)
        if (!estado.inicio.isAfter(estado.agora)) {
            put(CampoPublicacao.INICIO, TextosPublicarVaga.HORARIO_INICIO_CAMPO)
        } else if (!inicioDentroDoLimiteDeDias(estado.inicio, estado.agora)) {
            put(CampoPublicacao.INICIO, TextosPublicarVaga.HORARIO_INICIO_LIMITE_DIAS_CAMPO)
        } else if (estado.modo == ModoDaVaga.SELECAO && !estado.selecaoDisponivel) {
            // O relógio que vale é o do servidor; esta conferência só poupa a viagem.
            put(CampoPublicacao.INICIO, TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO)
        }
        if (!estado.fim.isAfter(estado.inicio)) put(CampoPublicacao.FIM, TextosPublicarVaga.HORARIO_FIM_CAMPO)
        if (estado.local.isBlank()) put(CampoPublicacao.LOCAL, TextosPublicarVaga.LOCAL_CAMPO)
        if (estado.valorCentavos == null) put(CampoPublicacao.VALOR, TextosPublicarVaga.VALOR_CAMPO)
        if (estado.posicoesNumero == null) put(CampoPublicacao.POSICOES, TextosPublicarVaga.POSICOES_CAMPO)
        if (estado.responsavelLocal.isBlank()) put(CampoPublicacao.RESPONSAVEL, TextosPublicarVaga.RESPONSAVEL_CAMPO)
    }

    private fun aplicarRecusa(estado: EstadoPublicarVaga, erro: ErroDaApi): EstadoPublicarVaga {
        // Recusa definitiva: repetir o mesmo corpo não pode virar sucesso, então ele sai e a edição volta.
        val liberado = if (erro.codigo.recusaDefinitivaDePublicacao) estado.copy(pendente = null) else estado
        return when (erro.codigo) {
            CodigoErroAPI.SELECAO_SEM_ANTECEDENCIA -> liberado.copy(
                errosDeCampo = mapOf(CampoPublicacao.INICIO to TextosPublicarVaga.SELECAO_SEM_ANTECEDENCIA_CAMPO),
                erro = ErroGlobalPublicacao.SELECAO_SEM_ANTECEDENCIA,
            )
            CodigoErroAPI.HORARIO_INVALIDO -> liberado.copy(
                errosDeCampo = mapOf(
                    CampoPublicacao.INICIO to TextosPublicarVaga.HORARIO_INICIO_CAMPO,
                    CampoPublicacao.FIM to TextosPublicarVaga.HORARIO_FIM_CAMPO,
                ),
                erro = ErroGlobalPublicacao.CONFIRA_CAMPOS,
            )
            CodigoErroAPI.CAMPO_OBRIGATORIO, CodigoErroAPI.CAMPO_INVALIDO -> {
                val mensagem = if (erro.codigo == CodigoErroAPI.CAMPO_OBRIGATORIO) {
                    TextosPublicarVaga.CAMPO_OBRIGATORIO
                } else {
                    TextosPublicarVaga.CAMPO_INVALIDO
                }
                val campos = camposDaRecusa(erro.detalhes)
                if (erro.codigo == CodigoErroAPI.CAMPO_INVALIDO && campos == setOf(CampoPublicacao.OBSERVACOES)) {
                    // O filtro de contato (diretriz 1.2): só nas observações o texto diz o que tirar; nos outros campos filtrados
                    // (local, responsável, traje) o texto segue o genérico, como no iOS (PublicarVaga.swift).
                    liberado.copy(
                        errosDeCampo = mapOf(CampoPublicacao.OBSERVACOES to TextosPublicarVaga.ERRO_ANTI_CONTATO),
                        erro = ErroGlobalPublicacao.ANTI_CONTATO,
                    )
                } else {
                    liberado.copy(errosDeCampo = campos.associateWith { mensagem }, erro = ErroGlobalPublicacao.CONFIRA_CAMPOS)
                }
            }
            CodigoErroAPI.FUNCAO_INCOMPATIVEL -> liberado.copy(
                errosDeCampo = mapOf(CampoPublicacao.FUNCAO to TextosPublicarVaga.CAMPO_INVALIDO),
                erro = ErroGlobalPublicacao.CONFIRA_CAMPOS,
            )
            CodigoErroAPI.PERFIL_INCOMPATIVEL -> liberado.copy(erro = ErroGlobalPublicacao.PERFIL_INCOMPATIVEL)
            CodigoErroAPI.CONTA_SUSPENSA -> liberado.copy(erro = ErroGlobalPublicacao.CONTA_SUSPENSA)
            CodigoErroAPI.SEM_PERMISSAO -> liberado.copy(
                erro = if (erro.detalhes == "conta_suspensa") ErroGlobalPublicacao.CONTA_SUSPENSA else ErroGlobalPublicacao.SEM_PERMISSAO,
            )
            CodigoErroAPI.NAO_AUTENTICADO -> liberado.copy(erro = ErroGlobalPublicacao.SESSAO_EXPIRADA)
            CodigoErroAPI.SEM_REDE -> liberado.copy(erro = ErroGlobalPublicacao.SEM_REDE)
            else -> liberado.copy(erro = ErroGlobalPublicacao.GENERICO)
        }
    }

    /** O servidor devolve o nome do campo do contrato em `details`. */
    private fun camposDaRecusa(detalhes: String?): Set<CampoPublicacao> = when (detalhes) {
        "estabelecimento_id", "regiao_administrativa", "ponto", "latitude", "longitude" -> setOf(CampoPublicacao.ESTABELECIMENTO)
        "funcao_id" -> setOf(CampoPublicacao.FUNCAO)
        "inicio_em" -> setOf(CampoPublicacao.INICIO)
        "fim_em" -> setOf(CampoPublicacao.FIM)
        "local" -> setOf(CampoPublicacao.LOCAL)
        "valor_centavos" -> setOf(CampoPublicacao.VALOR)
        "posicoes" -> setOf(CampoPublicacao.POSICOES)
        "responsavel_local" -> setOf(CampoPublicacao.RESPONSAVEL)
        "modo" -> setOf(CampoPublicacao.MODO)
        "traje" -> setOf(CampoPublicacao.TRAJE)
        "observacoes" -> setOf(CampoPublicacao.OBSERVACOES)
        else -> emptySet()
    }

    private companion object {
        val INICIO_PADRAO: Duration = Duration.ofHours(3)
        val DURACAO_PADRAO: Duration = Duration.ofHours(3)
        const val POSICOES_MIN_UI = EstadoPublicarVaga.POSICOES_MIN
        const val POSICOES_MAX_UI = EstadoPublicarVaga.POSICOES_MAX
    }
}
