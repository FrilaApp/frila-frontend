package br.com.frila.feature.turnos

import br.com.frila.core.rede.AvaliacaoDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import java.io.IOException
import java.time.Instant
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ServicoTurnos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Avaliação binária de turno cumprido (RF15/RN07/RN08/RN11/RN22, UC06): "Você trabalharia nesse
 * local de novo?", sim ou não, nunca nota de 1 a 5. Um voto por lado do turno — reenviar a
 * mesma resposta devolve a avaliação já gravada; resposta diferente é conflito
 * (`avaliacao_ja_registrada`).
 *
 * `escopo`: ver nota em `br.com.frila.feature.entrada.entrada.EntradaViewModel` sobre por que
 * testes injetam um escopo próprio em vez de depender de `viewModelScope`/`Dispatchers.Main`.
 */
class AvaliacaoViewModel(
    private val servicoTurnos: ServicoTurnos,
    escopo: CoroutineScope? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    private val instanteAtual: () -> Instant = Instant::now,
    /** A lista de turnos do aparelho, que recebe a avaliação aceita. Sem ele, ela só muda na próxima leitura. */
    private val repositorioTurnos: RepositorioTurnos? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoAvaliacao())
    val estado: StateFlow<EstadoAvaliacao> = _estado.asStateFlow()

    /** A avaliação em voo: um segundo toque ("sim" e "não" em sequência) não envia de novo. */
    private var envio: Job? = null

    private var observacao: Job? = null
    private var leituraInicial: Job? = null
    private var turnoObservado: String? = null

    /** A casa de quem avalia como contratante: sem ela, `meus_turnos` devolve lista vazia para a conta de contratante. */
    private var estabelecimentoObservado: String? = null
    private var contaObservada: String? = null

    /**
     * Relê ao abrir e a cada mudança da fila; só considera o turno e a conta desta tela. [estabelecimentoId]: a casa, quando
     * quem avalia é o contratante (a leitura do turno precisa dela).
     */
    fun observar(turnoId: String, estabelecimentoId: String? = null) {
        if (turnoObservado == turnoId) return
        observacao?.cancel()
        leituraInicial?.cancel()
        turnoObservado = turnoId
        estabelecimentoObservado = estabelecimentoId
        contaObservada = contaAtual()
        _estado.value = EstadoAvaliacao()
        reconciliarComAFila(turnoId)
        lerAvaliacaoGravada(turnoId)
        val fila = filaDeAcoes ?: return
        observacao = escopoDeTrabalho.launch { fila.versao.collect { reconciliarComAFila(turnoId) } }
    }

    /**
     * Ao abrir: se o turno já traz `avaliacao` (contrato 0.2.31: a avaliação gravada deste lado, inclusive a da casa), a tela
     * abre direto em "já avaliado" com ela, sem a pergunta. Só vale enquanto nada aconteceu na tela (OCIOSO): um envio em voo,
     * uma avaliação na fila ou uma resposta nova não são sobrescritos. Falha de leitura: segue a pergunta, como antes.
     */
    private fun lerAvaliacaoGravada(turnoId: String) {
        leituraInicial = escopoDeTrabalho.launch {
            val gravada = lerAvaliacaoDoTurno(turnoId)?.resposta ?: return@launch
            _estado.update { e ->
                if (e.status == StatusAvaliacao.OCIOSO && turnoObservado == turnoId) {
                    e.copy(status = StatusAvaliacao.JA_AVALIADO, respostaRegistrada = gravada, mensagemErro = null)
                } else {
                    e
                }
            }
        }
    }

    /** `Turno.avaliacao` do turno desta tela, ou `null` (sem avaliação, turno fora da lista ou leitura que falhou). */
    private suspend fun lerAvaliacaoDoTurno(turnoId: String): AvaliacaoDto? = try {
        val turnos = estabelecimentoObservado?.let { servicoTurnos.listarMeusTurnosDaCasa(it) } ?: servicoTurnos.listarMeusTurnos()
        turnos.firstOrNull { it.id == turnoId }?.avaliacao
    } catch (erro: CancellationException) {
        throw erro
    } catch (_: Exception) {
        null
    }

    private fun reconciliarComAFila(turnoId: String) {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual()
        if (conta != contaObservada) {
            contaObservada = conta
            _estado.value = EstadoAvaliacao()
        }
        if (conta == null) return
        synchronized(fila) {
            val pendente = fila.pendentes().firstOrNull {
                it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == turnoId && it.contaId == conta
            }
            val recusada = fila.recusadas().any {
                it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == turnoId && it.contaId == conta
            }
            var enviada = false
            _estado.update { e ->
                enviada = false
                when {
                    pendente != null -> e.copy(status = StatusAvaliacao.NA_FILA, respostaRegistrada = pendente.resposta, mensagemErro = null)
                    recusada && e.status != StatusAvaliacao.ENVIANDO ->
                        EstadoAvaliacao(status = StatusAvaliacao.ERRO, mensagemErro = TextosDaFilaDeAvaliacao.RECUSADA)
                    e.status == StatusAvaliacao.NA_FILA -> {
                        enviada = true
                        e.copy(status = StatusAvaliacao.SUCESSO)
                    }
                    else -> e
                }
            }
            if (enviada) registrarEvento(EventoDeTelemetria.AVALIACAO_ENVIADA, null, turnoId)
        }
    }

    private fun guardarNaFila(turnoId: String, resposta: Boolean, toque: Instant, conta: String?, pedido: PedidoDaSessao): Boolean {
        val fila = filaDeAcoes ?: return false
        val geracao = pedido.geracaoDaFila ?: return false
        if (conta == null || contaAtual() != conta || !pedido.aindaVale()) return false
        return try {
            synchronized(fila) {
                val existente = fila.pendentes().firstOrNull {
                    it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == turnoId && it.contaId == conta
                }
                val acao = existente ?: AcaoPendente(TipoAcaoPendente.AVALIACAO, conta, toque.toString(),
                    turnoId = turnoId, resposta = resposta).also { if (!fila.enfileirar(it, geracao)) return false }
                _estado.update { it.copy(status = StatusAvaliacao.NA_FILA, respostaRegistrada = acao.resposta, mensagemErro = null) }
                if (existente == null) registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, null, turnoId)
            }
            true
        } catch (_: IOException) { false }
    }

    fun avaliar(turnoId: String, resposta: Boolean): Job {
        observar(turnoId)
        reconciliarComAFila(turnoId)
        if (_estado.value.status in setOf(StatusAvaliacao.NA_FILA, StatusAvaliacao.SUCESSO, StatusAvaliacao.JA_AVALIADO)) return escopoDeTrabalho.launch { }
        envio?.takeIf { it.isActive }?.let { return it }
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes) ?: run {
            _estado.update { it.copy(status = StatusAvaliacao.ERRO, mensagemErro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        val toque = instanteAtual()
        val conta = pedido.conta ?: contaAtual()
        filaDeAcoes?.let { fila ->
            runCatching { fila.recusadas().filter {
                it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == turnoId && it.contaId == conta
            }.forEach { fila.reconhecerRecusa(it.id) } }
        }
        _estado.update { it.copy(status = StatusAvaliacao.ENVIANDO, mensagemErro = null) }
        // A lista do aparelho é a da sessão deste toque.
        val daSessao = repositorioTurnos?.geracaoDaSessao()
        return escopoDeTrabalho.launch {
            try {
                val avaliacao = pedido.enviar { servicoTurnos.avaliarTurno(turnoId = turnoId, resposta = resposta) }
                // O aceite entra primeiro na lista, que confere a própria geração.
                marcarAvaliadoNaLista(daSessao, turnoId, avaliacao)
                // A resposta vale na sessão do toque.
                if (!pedido.aindaVale()) {
                    _estado.value = EstadoAvaliacao()
                    return@launch
                }
                registrarEvento(EventoDeTelemetria.AVALIACAO_ENVIADA, null, turnoId)
                _estado.update {
                    it.copy(status = StatusAvaliacao.SUCESSO, respostaRegistrada = avaliacao.resposta)
                }
            } catch (erro: ErroDaApi) {
                pedido.avisoDeSessao(erro)?.let { aviso ->
                    _estado.update { it.copy(status = StatusAvaliacao.ERRO, mensagemErro = aviso) }
                    return@launch
                }
                if (erro.codigo == CodigoErroAPI.SEM_REDE && guardarNaFila(turnoId, resposta, toque, conta, pedido)) return@launch
                if (erro.codigo == CodigoErroAPI.AVALIACAO_JA_REGISTRADA) {
                    encerrarComoJaAvaliado(turnoId, daSessao)
                    return@launch
                }
                _estado.update { it.copy(status = StatusAvaliacao.ERRO, mensagemErro = mensagemDeErro(erro)) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                // Resposta que não decodifica não é ErroDaApi: sem isto a tela ficava em "enviando".
                val aviso = pedido.avisoDeSessao(erro)
                _estado.update {
                    it.copy(
                        status = StatusAvaliacao.ERRO,
                        mensagemErro = aviso ?: "Não foi possível registrar sua avaliação. Tente de novo.",
                    )
                }
            }
        }.also { envio = it }
    }

    /**
     * `409 avaliacao_ja_registrada`: este lado do turno já tem voto (o seu ou o de outro membro da casa), com outra
     * resposta. Não é erro a tentar de novo: a pergunta acabou. Relê os turnos para mostrar `avaliacao.resposta`
     * (contrato 0.2.31); se a releitura falhar, encerra do mesmo jeito, sem inventar a resposta.
     */
    private suspend fun encerrarComoJaAvaliado(turnoId: String, daSessao: Long?) {
        val gravada = lerAvaliacaoDoTurno(turnoId)
        marcarAvaliadoNaLista(daSessao, turnoId, gravada)
        _estado.update { it.copy(status = StatusAvaliacao.JA_AVALIADO, respostaRegistrada = gravada?.resposta, mensagemErro = null) }
    }

    /** Este lado do turno já votou: a lista deixa de oferecer a avaliação. Sem [avaliacao], a resposta chega na próxima leitura. */
    private suspend fun marcarAvaliadoNaLista(daSessao: Long?, turnoId: String, avaliacao: AvaliacaoDto?) {
        if (daSessao == null) return
        repositorioTurnos?.aceitar(daSessao, turnoId) { it.copy(podeAvaliar = false, avaliacao = avaliacao ?: it.avaliacao) }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.AVALIACAO_INDISPONIVEL -> "Este turno ainda não pode ser avaliado."
        CodigoErroAPI.SEM_PERMISSAO -> "Você não tem permissão para avaliar este turno."
        CodigoErroAPI.SEM_REDE -> "Sem conexão. Verifique sua internet e tente de novo."
        // J3ZnzMGt: 401 e 429 com o texto do iOS (MensagemDoErroAPI.texto), em vez do "Tente de novo" que não resolve nenhum dos dois.
        // O mesmo texto de sessão expirada está no #1251 (TextosCheckoutECodigo.SESSAO_EXPIRADA), ainda não mesclado.
        CodigoErroAPI.NAO_AUTENTICADO -> "Sua sessão expirou. Entre novamente para continuar."
        CodigoErroAPI.LIMITE_EXCEDIDO -> "Você fez muitas tentativas. Aguarde antes de tentar novamente."
        else -> "Não foi possível registrar sua avaliação. Tente de novo."
    }
}
