package br.com.frila.feature.turnos.contratante

import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoDeCancelamentoDaCasa
import br.com.frila.core.dominio.modelo.ResultadoCancelamento
import br.com.frila.core.dominio.modelo.TextosDoCancelamento
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.EventoDeTelemetria
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.VagaResumoDto
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/** Em que pé está a chegada do profissional ao turno, pelo que o painel diz dela. */
enum class PresencaDoTurno { AGUARDANDO, A_CAMINHO, EM_ATRASO, CHECKIN_MANUAL_PENDENTE, VERIFICADA, NAO_VERIFICADA, CANCELADA }

/**
 * O turno como a casa o vê: a vaga e a posição do painel (`painel_estabelecimento`). O Android não tem
 * leitura de turno para o contratante; quem abre a tela entrega a linha do painel ([dePainel]).
 */
data class ContextoDoTurnoContratante(
    val turnoId: String,
    val funcao: String,
    val local: String,
    val inicio: Instant?,
    val fim: Instant?,
    val profissional: PerfilPublicoDto?,
    val aCaminhoEm: Instant?,
    val checkinEm: Instant?,
    /** `geolocalizado`, `manual` ou `codigo`; valor que o app não conhece conta como check-in feito. */
    val checkinTipo: String?,
    /** `pendente`, `verificado`, `nao_verificado` ou `null` sem check-in. */
    val verificacao: String?,
    val emAtraso: Boolean,
    /** L2-2: a posição do painel (`posicao.id`), o que `reabrir_por_atraso` recebe; `null` fora do painel. */
    val posicaoId: String? = null,
    /** L2-2: `confirmada`, `cancelada`… (`posicao.estado`); só a confirmada pode ser reaberta. */
    val estadoDaPosicao: String? = null,
    val estabelecimentoId: String? = null,
    /** `VagaResumo.origem` do painel (0.2.55): `chamada_direta` na vaga criada por `chamar_profissional`; `null` vale `publicacao`. */
    val origem: String? = null,
    /** Quem cancelou a posição, se contou falta, o motivo e quando (`posicao.cancelamento`); `null` com a posição de pé. */
    val cancelamento: CancelamentoDaPosicaoDto? = null,
    /** A casa parou de procurar gente para a vaga (0.2.138): nenhum lugar dela reabre. */
    val buscaEncerrada: Boolean = false,
    /** Valor total da vaga em centavos, usado em "Chamar de novo" (rZB0pa5a / F6). */
    val valorCentavos: Long? = null,
) {
    val posicaoCancelada: Boolean get() = estadoDaPosicao == "cancelada"

    /** A vaga nasceu de uma chamada direta: reabrir por atraso não a oferece a outros profissionais (RN35). */
    val ehChamadaDireta: Boolean get() = origem == "chamada_direta"

    companion object {
        /** `null` se a posição ainda não tem turno (aberta, ou cancelada sem profissional). */
        fun dePainel(vaga: VagaResumoDto, posicao: PosicaoNoPainelDto, estabelecimentoId: String? = null, buscaEncerrada: Boolean = false): ContextoDoTurnoContratante? {
            val turnoId = posicao.turnoId ?: return null
            return ContextoDoTurnoContratante(
                turnoId = turnoId,
                funcao = vaga.funcao,
                local = vaga.local,
                inicio = lerInstante(vaga.inicioEm),
                fim = lerInstante(vaga.fimEm),
                profissional = posicao.profissional,
                aCaminhoEm = posicao.aCaminhoEm?.let(::lerInstante),
                checkinEm = posicao.checkinEm?.let(::lerInstante),
                checkinTipo = posicao.checkinTipo,
                verificacao = posicao.verificacao,
                emAtraso = posicao.emAtraso,
                posicaoId = posicao.id,
                estadoDaPosicao = posicao.estado,
                estabelecimentoId = estabelecimentoId,
                origem = vaga.origem,
                cancelamento = posicao.cancelamento,
                buscaEncerrada = buscaEncerrada,
                valorCentavos = vaga.valorCentavos,
            )
        }
    }
}

/**
 * A presença a mostrar, por prioridade: posição cancelada (como o iOS, `chegada`); verificada; check-in feito e ainda pendente (a casa confirma);
 * não verificada; atraso de 15 minutos sem check-in; a caminho; aguardando.
 */
fun presencaDe(contexto: ContextoDoTurnoContratante): PresencaDoTurno = when {
    contexto.posicaoCancelada -> PresencaDoTurno.CANCELADA
    contexto.verificacao == "verificado" -> PresencaDoTurno.VERIFICADA
    contexto.verificacao == "pendente" && contexto.checkinTipo != null -> PresencaDoTurno.CHECKIN_MANUAL_PENDENTE
    contexto.verificacao == "nao_verificado" -> PresencaDoTurno.NAO_VERIFICADA
    contexto.emAtraso -> PresencaDoTurno.EM_ATRASO
    contexto.aCaminhoEm != null -> PresencaDoTurno.A_CAMINHO
    else -> PresencaDoTurno.AGUARDANDO
}

/** O que a última tentativa de confirmar a presença deixou para a tela dizer. */
enum class AvisoDaConfirmacao(val mensagem: String, val erro: Boolean) {
    CONFIRMADA_AGORA(TextosTurnoDoContratante.CONFIRMADA_AGORA, false),
    JA_CONFIRMADA(TextosTurnoDoContratante.JA_CONFIRMADA, false),
    CHECKIN_PENDENTE(TextosTurnoDoContratante.ERRO_CHECKIN_PENDENTE, true),
    NAO_ENCONTRADO(TextosTurnoDoContratante.ERRO_NAO_ENCONTRADO, true),
    SEM_PERMISSAO(TextosTurnoDoContratante.ERRO_SEM_PERMISSAO, true),
    SESSAO_EXPIRADA(TextosTurnoDoContratante.ERRO_SESSAO, true),
    SEM_REDE(TextosTurnoDoContratante.ERRO_SEM_REDE, true),
    GENERICO(TextosTurnoDoContratante.ERRO_GENERICO, true),
    SEM_SESSAO(PedidoDaSessao.SEM_SESSAO, true),
}

/** O que a reabertura devolveu: a falta sempre fica registrada; `reaberta = false` é o turno que ficou descoberto. */
data class ResultadoDaReabertura(val reaberta: Boolean)

/** O que a última tentativa de reabrir a vaga deixou para a tela dizer (L2-2). */
enum class AvisoDaReabertura(val mensagem: String, val erro: Boolean) {
    REABERTA(TextosTurnoDoContratante.VAGA_REABERTA, false),
    REABERTA_DIRETA(TextosTurnoDoContratante.VAGA_REABERTA_DIRETA, false),
    FALTA_SEM_REABERTURA(TextosTurnoDoContratante.FALTA_SEM_REABERTURA, false),
    FALTA_BUSCA_ENCERRADA(TextosTurnoDoContratante.FALTA_BUSCA_ENCERRADA, false),
    ANTES_DA_TOLERANCIA(TextosTurnoDoContratante.ERRO_ANTES_DA_TOLERANCIA, true),
    CHECKIN_REGISTRADO(TextosTurnoDoContratante.ERRO_CHECKIN_REGISTRADO, true),
    SITUACAO_MUDOU(TextosTurnoDoContratante.ERRO_SITUACAO_MUDOU, true),
    SEM_PERMISSAO(TextosTurnoDoContratante.ERRO_REABRIR_SEM_PERMISSAO, true),
    SESSAO_EXPIRADA(TextosTurnoDoContratante.ERRO_SESSAO, true),
    RESULTADO_INCERTO(TextosTurnoDoContratante.ERRO_REABRIR_RESULTADO_INCERTO, true),
}

/** O que a casa lê do turno e o painel não traz. */
data class LidoDoTurnoDaCasa(val avaliacao: Boolean?, val saiu: Boolean)

data class EstadoTurnoDoContratante(
    val contexto: ContextoDoTurnoContratante,
    val enviando: Boolean = false,
    val aviso: AvisoDaConfirmacao? = null,
    /** L2-2: verdadeiro só quando quem abriu a tela entregou a chamada de reabertura; sem ela o botão não existe. */
    val reaberturaDisponivel: Boolean = false,
    /** A pergunta "Reabrir a vaga?" está na tela: reabrir conta como falta e não tem volta. */
    val pedindoReabertura: Boolean = false,
    val reabrindo: Boolean = false,
    val reabertura: ResultadoDaReabertura? = null,
    val avisoDaReabertura: AvisoDaReabertura? = null,
    /** O servidor recusou a reabertura, ou o resultado ficou incerto: o botão só volta quando o painel for relido. */
    val reaberturaRecusada: Boolean = false,
    val cancelamentoDisponivel: Boolean = false,
    val pedindoCancelamento: Boolean = false,
    /** O motivo escolhido na folha de cancelamento e o detalhe digitado: o texto que vai ao servidor sai dos dois ([MotivoDeCancelamentoDaCasa]). */
    val motivoDoCancelamento: MotivoDeCancelamentoDaCasa? = null,
    val detalhesDoCancelamento: String = "",
    val cancelando: Boolean = false,
    val cancelamentoNaFila: Boolean = false,
    val cancelamentoRecusado: Boolean = false,
    val cancelamento: ResultadoCancelamento? = null,
    val avisoDoCancelamento: String? = null,
    /** A avaliação que a casa já deu, lida do servidor (`Turno.avaliacao.resposta`, contrato 0.2.31; qualquer membro, qualquer aparelho). */
    val avaliacaoDoServidor: Boolean? = null,
    /** A avaliação da casa que ainda está na fila offline: vale até o servidor trazer a dele (o registro local do iOS). */
    val avaliacaoNaFila: Boolean? = null,
    /** O profissional já registrou a saída, ou o servidor já respondeu `presenca_confirmada` a um cancelamento desta posição. */
    val naoCancelaMais: Boolean = false,
    val agora: () -> Instant = Instant::now,
) {
    /** Com a presença confirmada ou a saída registrada o servidor recusa o cancelamento: o botão nem aparece. */
    val podeCancelar: Boolean
        get() = cancelamentoDisponivel && contexto.posicaoId != null && contexto.estadoDaPosicao == "confirmada" &&
            presenca != PresencaDoTurno.VERIFICADA && !naoCancelaMais &&
            contexto.fim?.isAfter(agora()) == true && !cancelando && !reabrindo && !enviando &&
            !cancelamentoNaFila && !cancelamentoRecusado && cancelamento == null

    /** O `motivo` de `cancelar_posicao`, ou `null` enquanto não dá para enviar (sem motivo, ou "Outro motivo" sem o detalhe). */
    val motivoCompletoDoCancelamento: String? get() = motivoDoCancelamento?.textoParaOServidor(detalhesDoCancelamento)
    /** O que a casa respondeu: o do servidor, e só sem ele o da fila. `null`: ainda não avaliou (ou o servidor não disse). */
    val respostaDaAvaliacao: Boolean? get() = avaliacaoDoServidor ?: avaliacaoNaFila
    val jaAvaliado: Boolean get() = respostaDaAvaliacao != null

    /** Tudo o que a avaliação exige, menos o fim previsto: presença verificada e posição não cancelada (iOS `elegivelParaAvaliar`). */
    private val elegivelParaAvaliar: Boolean
        get() = presenca == PresencaDoTurno.VERIFICADA && contexto.estadoDaPosicao != "cancelada" && cancelamento == null

    /**
     * `avaliar` só abre depois do fim previsto (contrato: `422 avaliacao_indisponivel` com `antes_do_fim`), como o iOS
     * (`podeAvaliar`). Sem `fim` legível, o botão fica e o servidor decide.
     */
    val podeAvaliar: Boolean get() = elegivelParaAvaliar && contexto.fim?.isAfter(agora()) != true

    /** Quando a avaliação libera (o `fim`), enquanto ele ainda está no futuro; a tela mostra "A avaliação libera às HH:mm". */
    val liberacaoDaAvaliacao: Instant?
        get() = if (elegivelParaAvaliar && !jaAvaliado) contexto.fim?.takeIf { it.isAfter(agora()) } else null
    val presenca: PresencaDoTurno get() = presencaDe(contexto)
    val podeConfirmar: Boolean get() = presenca == PresencaDoTurno.CHECKIN_MANUAL_PENDENTE && !enviando &&
        !cancelando && !cancelamentoNaFila && contexto.estadoDaPosicao != "cancelada"

    /**
     * Só o atraso do painel (15 minutos do início, sem check-in) na posição confirmada libera a reabertura, uma vez, com
     * nenhuma outra em voo e sem recusa do servidor desde a última leitura (paridade com `podeReabrir` do iOS).
     */
    val podeReabrir: Boolean
        get() = reaberturaDisponivel && contexto.posicaoId != null && contexto.estadoDaPosicao == "confirmada" &&
            presenca == PresencaDoTurno.EM_ATRASO && !reabrindo && !reaberturaRecusada && reabertura == null && !cancelando && !cancelamentoNaFila && cancelamento == null
}

/**
 * Acompanhamento do turno pela casa e confirmação do check-in manual (RF13, RF20, RN22, UC05, UC07;
 * paridade com `TelaTurnoDoContratante.swift`, sem o código de check-in da 0.2.68).
 *
 * [confirmar] é `ServicoTurnos.confirmarCheckinManual`. Só confirma quando o painel diz que há check-in
 * manual esperando, e um segundo toque com a chamada em voo não envia outra. `409 checkin_ja_confirmado`
 * não é falha: a presença já valia, e a tela passa a mostrá-la verificada. `409 checkin_pendente` diz
 * que o painel que a tela recebeu está velho: o check-in não existe, e o botão some. Nenhuma falha,
 * inclusive resposta que não é JSON, deixa o botão preso em "Confirmando…". `escopo`: mesma razão do
 * `PerfilViewModel`.
 */
class AcompanhamentoContratanteViewModel(
    contexto: ContextoDoTurnoContratante,
    private val confirmar: suspend (turnoId: String) -> Result<ResultadoRegistroDto>,
    escopo: CoroutineScope? = null,
    /**
     * L2-2: `ServicoTurnos.reabrirPorAtraso`. Nulo (o padrão, até a fiação do L2-8) esconde a reabertura. A chamada não
     * é idempotente e o contrato não tem chave de idempotência: a proteção é a pergunta, um envio por vez e nunca repetir.
     */
    private val reabrir: (suspend (posicaoId: String) -> ResultadoCancelamento)? = null,
    private val cancelar: (suspend (String, String) -> ResultadoCancelamento)? = null,
    private val relogio: () -> Instant = Instant::now,
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    private val reler: suspend (ContextoDoTurnoContratante) -> ContextoDoTurnoContratante? = { null },
    /**
     * A avaliação que a casa já deu a este turno (`meus_turnos` da casa, `Turno.avaliacao.resposta`), ou `null`. O painel da casa
     * não a traz (`PosicaoNoPainel` não tem `avaliacao`). Nulo (o padrão) não lê.
     */
    /** O turno lido pela casa: a avaliação que ela já deu e se o profissional já saiu (o painel não diz nenhum dos dois). */
    private val lerTurnoDaCasa: (suspend (turnoId: String, estabelecimentoId: String) -> LidoDoTurnoDaCasa?)? = null,
    /** Os pedidos da sessão, que não morrem com a tela. Sem ele, o pedido vive no escopo desta tela. */
    envios: EnviosDaSessao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoTurnoDoContratante(contexto, reaberturaDisponivel = reabrir != null, cancelamentoDisponivel = cancelar != null, agora = relogio))
    val estado: StateFlow<EstadoTurnoDoContratante> = _estado.asStateFlow()

    private var contaObservada = contaAtual()
    /** A conta dona da tela quando o bloqueio do cancelamento foi posto: só a releitura dessa mesma conta o libera. */
    private var contaDoBloqueio: String? = contaObservada

    /** Com o bloqueio já ativo a dona não muda (A→B→A e A→null→A continuam sendo da A); só um bloqueio novo escolhe a dona. */
    private fun donaDoBloqueio(conta: String?) { if (!_estado.value.cancelamentoRecusado) contaDoBloqueio = conta }

    private val recusasMostradas = mutableSetOf<String>()
    private var leituraDaAvaliacao: Job? = null
    private val registro = envios ?: EnviosDaSessao(escopoDeTrabalho)
    /** Um pedido por posição: com o cancelamento no ar a reabertura não sai, e vice-versa. */
    private val chave = "posicao:${contexto.posicaoId}"

    /** Uma falha ou um turno sem avaliação deixa como está: a avaliação não se desfaz, então o servidor nunca "apaga" o que já se soube. */
    private fun lerAvaliacaoDoServidor() {
        val ler = lerTurnoDaCasa ?: return
        val contexto = _estado.value.contexto
        val turnoId = contexto.turnoId ?: return
        val casa = contexto.estabelecimentoId ?: return
        if (leituraDaAvaliacao?.isActive == true) return
        leituraDaAvaliacao = escopoDeTrabalho.launch {
            val lido = try {
                ler(turnoId, casa)
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                null
            }
            if (lido != null) {
                _estado.update {
                    if (it.contexto.turnoId != turnoId) return@update it
                    it.copy(avaliacaoDoServidor = lido.avaliacao ?: it.avaliacaoDoServidor, naoCancelaMais = it.naoCancelaMais || lido.saiu)
                }
            }
        }
    }

    init {
        lerAvaliacaoDoServidor()
        // Antes da fila: o que ela e o painel disserem entra por cima do que o registro guardava.
        if (registro.de(chave) != null) acompanharPedido()
        reconciliarComAFila()
        filaDeAcoes?.let { fila -> escopoDeTrabalho.launch { fila.versao.collect { reconciliarComAFila() } } }
    }

    /**
     * O cancelamento ou a reabertura desta posição enquanto está no ar, saia de que tela sair; acabado, a tela não olha mais. Falha
     * de outra tela e saída sem desfecho releem o painel.
     */
    private fun acompanharPedido() {
        val deOutraNoAr = registro.de(chave)?.let { it.dono !== this && it.situacao == Envio.Situacao.EM_ANDAMENTO } == true
        escopoDeTrabalho.launch {
            registro.acompanhar(chave).collect { envio ->
                val deOutra = envio != null && envio.dono !== this@AcompanhamentoContratanteViewModel
                if (envio != null && deOutra) mostrar(envio)
                val saiu = envio == null && deOutraNoAr
                if (saiu) {
                    _estado.update { it.copy(cancelando = false, reabrindo = false) }
                    reconciliarComAFila()
                }
                if (saiu || (deOutra && envio?.situacao == Envio.Situacao.FALHOU)) relerAposCancelamento(contaAtual())
                if (envio?.situacao == Envio.Situacao.ACEITO) registro.esquecer(chave)
            }
        }
    }

    private fun mostrar(envio: Envio) {
        val fim = envio.dado as? EstadoTurnoDoContratante ?: return
        _estado.update { tela ->
            // O painel já diz cancelada: a falha guardada não passa por cima, mas o andamento acaba.
            if (envio.situacao == Envio.Situacao.FALHOU && tela.contexto.posicaoCancelada) {
                return@update tela.copy(cancelando = false, reabrindo = false)
            }
            tela.copy(
                cancelando = fim.cancelando,
                reabrindo = fim.reabrindo,
                cancelamento = fim.cancelamento ?: tela.cancelamento,
                reabertura = fim.reabertura ?: tela.reabertura,
                contexto = if (envio.situacao == Envio.Situacao.ACEITO) {
                    tela.contexto.copy(estadoDaPosicao = "cancelada", emAtraso = false)
                } else {
                    tela.contexto
                },
                cancelamentoRecusado = tela.cancelamentoRecusado || fim.cancelamentoRecusado,
                reaberturaRecusada = fim.reaberturaRecusada,
                avisoDoCancelamento = fim.avisoDoCancelamento,
                avisoDaReabertura = fim.avisoDaReabertura,
            )
        }
    }

    private fun reconciliarComAFila() {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual()
        if (conta != contaObservada) {
            donaDoBloqueio(contaObservada)
            contaObservada = conta
            synchronized(fila) { recusasMostradas.clear() }
            _estado.update { it.copy(cancelamentoNaFila = false, cancelando = false, pedindoCancelamento = false,
                cancelamentoRecusado = true, avisoDoCancelamento = null) }
        }
        if (conta == null) return
        var enviado = false
        var presencaNaRecusa = false
        synchronized(fila) {
            val pendente = fila.pendentes().any { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO &&
                it.alvoId == _estado.value.contexto.posicaoId && it.contaId == conta }
            val recusas = fila.recusadas().filter { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO &&
                it.turnoId == _estado.value.contexto.turnoId && it.contaId == conta }
            val recusada = recusas.isNotEmpty()
            val jaTrabalhou = recusas.any { it.presencaConfirmada }
            presencaNaRecusa = jaTrabalhou && !_estado.value.naoCancelaMais
            val turnoId = _estado.value.contexto.turnoId
            val avaliacaoPendente = turnoId?.let { id ->
                fila.pendentes().firstOrNull { it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == id && it.contaId == conta }?.resposta
            }
            val avaliacaoRecusada = turnoId != null && fila.recusadas().any {
                it.tipo == TipoAcaoPendente.AVALIACAO && it.turnoId == turnoId && it.contaId == conta
            }
            _estado.update {
                when {
                    avaliacaoPendente != null -> it.copy(avaliacaoNaFila = avaliacaoPendente)
                    avaliacaoRecusada -> it.copy(avaliacaoNaFila = null)
                    else -> it
                }
            }
            // A avaliação saiu da fila: o servidor passa a ter a dela, e é dele que a tela passa a ler.
            if (avaliacaoPendente == null && _estado.value.avaliacaoNaFila != null) lerAvaliacaoDoServidor()
            if (recusada) donaDoBloqueio(conta)
            if (!pendente) recusasMostradas.addAll(recusas.map { it.id })
            _estado.update {
                enviado = it.cancelamentoNaFila && !pendente && !recusada
                when {
                    pendente -> it.copy(cancelamentoNaFila = true, avisoDoCancelamento = TextosDoCancelamento.NA_FILA_SEM_CONEXAO)
                    recusada -> it.copy(cancelamentoNaFila = false, cancelamentoRecusado = true, naoCancelaMais = it.naoCancelaMais || jaTrabalhou,
                        avisoDoCancelamento = if (jaTrabalhou) TextosTurnoDoContratante.CANCELAR_PRESENCA_CONFIRMADA
                        else if (it.contexto.posicaoCancelada) porQueNaoCancela(it)
                        else "O cancelamento não foi aceito. Atualize a tela e tente de novo.")
                    enviado -> it.copy(cancelamentoNaFila = false, contexto = it.contexto.copy(estadoDaPosicao = "cancelada"),
                        avisoDoCancelamento = "Cancelamento enviado.")
                    else -> it
                }
            }
        }
        if (enviado || presencaNaRecusa) escopoDeTrabalho.launch { relerAposCancelamento(conta) }
    }

    /** Por que a posição não se cancela mais, para quem estava com a folha aberta ou acabou de ter o cancelamento recusado. */
    private fun porQueNaoCancela(estado: EstadoTurnoDoContratante): String? = when {
        estado.contexto.posicaoCancelada ->
            TextosTurnoDoContratante.PROFISSIONAL_DESISTIU.takeIf { estado.contexto.cancelamento?.causa == "profissional" }
        estado.presenca == PresencaDoTurno.VERIFICADA || estado.naoCancelaMais -> TextosTurnoDoContratante.CANCELAR_PRESENCA_CONFIRMADA
        estado.cancelamentoNaFila || estado.cancelamentoRecusado -> estado.avisoDoCancelamento
        else -> TextosTurnoDoContratante.NAO_CANCELA_MAIS
    }

    /** A folha aberta sobre um turno que já não se cancela fecha e diz por quê: o botão dela não teria o que fazer. */
    private fun fecharFolhaSemUso(estado: EstadoTurnoDoContratante): EstadoTurnoDoContratante =
        if (!estado.pedindoCancelamento || estado.podeCancelar) estado
        else estado.copy(pedindoCancelamento = false, motivoDoCancelamento = null, detalhesDoCancelamento = "",
            avisoDoCancelamento = porQueNaoCancela(estado))

    fun pedirCancelamento() {
        reconciliarComAFila()
        _estado.update {
            if (it.podeCancelar) it.copy(pedindoCancelamento = true, pedindoReabertura = false, motivoDoCancelamento = null, detalhesDoCancelamento = "")
            else it
        }
    }

    fun desistir() { _estado.update { it.copy(pedindoCancelamento = false, avisoDoCancelamento = null, motivoDoCancelamento = null, detalhesDoCancelamento = "") } }

    fun escolherMotivoDoCancelamento(motivo: MotivoDeCancelamentoDaCasa) {
        _estado.update { if (it.pedindoCancelamento) it.copy(motivoDoCancelamento = motivo, avisoDoCancelamento = null) else it }
    }

    fun mudarDetalhesDoCancelamento(texto: String) {
        _estado.update { if (it.pedindoCancelamento) it.copy(detalhesDoCancelamento = texto, avisoDoCancelamento = null) else it }
    }

    /** Confirma com o motivo da folha: sem motivo, ou "Outro motivo" sem o detalhe, não envia (`null`). */
    fun confirmarCancelamento(): Job? {
        val motivo = _estado.value.motivoCompletoDoCancelamento ?: return null
        return confirmarCancelamento(motivo)
    }

    fun confirmarCancelamento(motivo: String): Job? {
        reconciliarComAFila()
        val atual = _estado.value
        val chamada = cancelar ?: return null
        if (!atual.pedindoCancelamento) return null
        if (!atual.podeCancelar) {
            _estado.update(::fecharFolhaSemUso)
            return null
        }
        val texto = motivo.trim()
        if (texto.length < 3) {
            _estado.update { it.copy(avisoDoCancelamento = "Informe um motivo com pelo menos 3 caracteres.") }
            return null
        }
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes) ?: run {
            _estado.update { it.copy(avisoDoCancelamento = PedidoDaSessao.SEM_SESSAO) }
            return null
        }
        val conta = pedido.conta ?: contaAtual()
        val geracao = pedido.geracaoDaFila
        val toque = relogio()
        _estado.update { it.copy(pedindoCancelamento = false, cancelando = true, avisoDoCancelamento = null) }
        /** Fica a falha, a não ser que o painel já tenha dito que a posição foi cancelada. */
        fun falha(): Envio? = _estado.value.takeUnless { it.contexto.posicaoCancelada }?.let { Envio(Envio.Situacao.FALHOU, it) }
        val mandado = registro.enviar(chave, this, _estado.value) {
            try {
                val resultado = pedido.enviar { chamada(atual.contexto.posicaoId!!, texto) }
                if (cancelamentoDeSessaoAntiga(conta, geracao, pedido)) return@enviar null
                _estado.update { it.copy(cancelando = false, cancelamento = resultado,
                    contexto = it.contexto.copy(estadoDaPosicao = "cancelada", emAtraso = false),
                    avisoDoCancelamento = if (resultado.reaberta) "Posição cancelada. A vaga voltou a procurar profissional."
                        else "Posição cancelada. O turno ficou descoberto.") }
                val aceito = _estado.value
                relerAposCancelamento(conta)
                Envio(Envio.Situacao.ACEITO, aceito)
            } catch (erro: CancellationException) { throw erro
            } catch (erro: Exception) {
                if (disseQueNaoValeu(pedido, erro)) return@enviar null
                if (cancelamentoDeSessaoAntiga(conta, geracao, pedido)) return@enviar null
                val fila = filaDeAcoes
                if ((erro as? ErroDaApi)?.codigo == CodigoErroAPI.SEM_REDE && fila != null && conta != null) {
                    try {
                        synchronized(fila) {
                            if (disseQueNaoValeu(pedido, erro)) return@enviar null
                            if (cancelamentoDeSessaoAntiga(conta, geracao, pedido)) return@enviar null
                            if (fila.pendentes().none { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO &&
                                it.alvoId == atual.contexto.posicaoId && it.contaId == conta }) {
                                val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_POSICAO, conta, toque.toString(),
                                    turnoId = atual.contexto.turnoId, alvoId = atual.contexto.posicaoId, motivo = texto)
                                if (geracao == null || !fila.enfileirar(acao, geracao)) {
                                    _estado.update { it.copy(cancelando = false, avisoDoCancelamento = PedidoDaSessao.SEM_SESSAO) }
                                    return@enviar null
                                }
                                registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, null, atual.contexto.turnoId)
                            }
                            _estado.update { it.copy(cancelando = false, cancelamentoNaFila = true,
                                avisoDoCancelamento = TextosDoCancelamento.NA_FILA_SEM_CONEXAO) }
                        }
                        return@enviar null
                    } catch (_: IOException) { /* Sem gravação durável, não anunciar que entrou na fila. */ }
                }
                donaDoBloqueio(conta)
                val definitiva = (erro as? ErroDaApi)?.codigo?.recusaDefinitivaDeCancelamento == true
                val jaTrabalhou = (erro as? ErroDaApi)?.detalhes == "presenca_confirmada"
                _estado.update { it.copy(cancelando = false, cancelamentoRecusado = true, naoCancelaMais = it.naoCancelaMais || jaTrabalhou,
                    avisoDoCancelamento = when {
                        jaTrabalhou -> TextosTurnoDoContratante.CANCELAR_PRESENCA_CONFIRMADA
                        definitiva -> "Não foi possível cancelar a posição. Atualize a tela e tente de novo."
                        else -> "Não deu para confirmar o cancelamento. Atualize a tela para ver se a posição foi cancelada."
                    }) }
                // Resultado incerto (o servidor pode ter gravado) ou posição que mudou sem a tela saber (presença confirmada, o
                // profissional desistiu): relê o painel já, para a tela se resolver sem sair e voltar.
                val situacaoMudou = (erro as? ErroDaApi)?.codigo == CodigoErroAPI.POSICAO_NAO_CANCELAVEL
                if (!definitiva || jaTrabalhou || situacaoMudou) relerAposCancelamento(conta)
                falha()
            }
        }
        acompanharPedido()
        return mandado ?: escopoDeTrabalho.launch { }
    }

    /** A falha é por causa da sessão: a tela diz, e o botão volta a aceitar o toque. */
    private fun disseQueNaoValeu(pedido: PedidoDaSessao, erro: Exception): Boolean {
        val aviso = pedido.avisoDeSessao(erro) ?: return false
        _estado.update { it.copy(cancelando = false, avisoDoCancelamento = aviso) }
        return true
    }

    private fun cancelamentoDeSessaoAntiga(conta: String?, geracao: Long?, pedido: PedidoDaSessao): Boolean {
        if (contaAtual() == conta && filaDeAcoes?.geracao() == geracao && pedido.aindaVale()) return false
        _estado.update { it.copy(cancelando = false) }
        return true
    }

    private suspend fun relerAposCancelamento(conta: String?) {
        try {
            val contexto = reler(_estado.value.contexto) ?: return
            if (contaAtual() == conta) atualizarContexto(contexto)
        } catch (erro: CancellationException) { throw erro
        } catch (_: Exception) { /* O resultado já foi aplicado; uma falha de releitura não o desfaz. */ }
    }

    /** Incorpora o painel relido sem recriar o acompanhamento nem interromper a confirmação em voo. */
    fun atualizarContexto(contexto: ContextoDoTurnoContratante) {
        lerAvaliacaoDoServidor()
        val atualizado = _estado.updateAndGet { atual ->
            // Uma releitura iniciada antes da confirmação pode chegar depois dela.
            if (atual.contexto.turnoId == contexto.turnoId &&
                (atual.contexto.estadoDaPosicao == "cancelada" && contexto.estadoDaPosicao == "confirmada" ||
                atual.presenca == PresencaDoTurno.VERIFICADA && contexto.verificacao != "verificado")
            ) atual else {
                val novo = atual.copy(contexto = contexto, reaberturaRecusada = false,
                    pedindoReabertura = atual.pedindoReabertura && !contexto.posicaoCancelada)
                val cancelaramAgora = !atual.contexto.posicaoCancelada && contexto.posicaoCancelada
                // O aviso de uma tentativa ("Atualize a tela…") deixa de valer quando a releitura mostra a posição já cancelada.
                if (cancelaramAgora && !atual.pedindoCancelamento && atual.avisoDoCancelamento != null) {
                    novo.copy(avisoDoCancelamento = porQueNaoCancela(novo))
                } else fecharFolhaSemUso(novo)
            }
        }
        if (atualizado.contexto != contexto) return
        // O que o painel diz agora vence a falha guardada.
        if (contexto.posicaoCancelada && registro.de(chave)?.situacao == Envio.Situacao.FALHOU) {
            registro.esquecer(chave)
            _estado.update { it.copy(avisoDaReabertura = null, avisoDoCancelamento = porQueNaoCancela(it)) }
        }
        filaDeAcoes?.let { fila ->
            synchronized(fila) {
                runCatching {
                    fila.recusadas().filter { it.id in recusasMostradas &&
                        it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO && it.turnoId == contexto.turnoId &&
                        it.contaId == contaAtual() }.forEach {
                        fila.reconhecerRecusa(it.id)
                        recusasMostradas.remove(it.id)
                    }
                }.onFailure { if (it !is IOException) throw it }
            }
        }
        // A troca de conta continua bloqueando: só a conta que pôs o bloqueio o libera.
        val mesmaConta = contaAtual() == contaDoBloqueio
        _estado.update { if (it.contexto == contexto && mesmaConta) it.copy(cancelamentoRecusado = false) else it }
    }

    fun confirmarPresenca(): Job {
        val atual = _estado.value
        if (!atual.podeConfirmar) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(enviando = true, aviso = null) }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null)
        return escopoDeTrabalho.launch {
            val resultado = try {
                if (pedido == null) confirmar(atual.contexto.turnoId) else pedido.enviar { confirmar(atual.contexto.turnoId) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                // Quem chama devolve Result, mas um lançamento escapa; sem isto o botão ficaria preso.
                Result.failure(erro)
            }
            resultado
                .onSuccess { registro ->
                    _estado.update {
                        it.copy(
                            contexto = it.contexto.copy(verificacao = registro.verificacao, checkinTipo = registro.tipo),
                            enviando = false,
                            aviso = AvisoDaConfirmacao.CONFIRMADA_AGORA,
                        )
                    }
                }
                .onFailure { erro ->
                    if (pedido?.avisoDeSessao(erro) == null) {
                        aplicarFalha(erro)
                    } else {
                        _estado.update { it.copy(enviando = false, aviso = AvisoDaConfirmacao.SEM_SESSAO) }
                    }
                }
        }
    }

    /** Reabrir conta como falta e não tem volta: a tela pergunta antes. */
    fun pedirReabertura() {
        _estado.update { if (it.podeReabrir) it.copy(pedindoReabertura = true) else it }
    }

    fun desistirDaReabertura() {
        _estado.update { it.copy(pedindoReabertura = false) }
    }

    /**
     * Só reabre o que passou por [pedirReabertura] e continua em atraso no painel de agora. Devolve `null` quando não
     * envia. A pergunta fecha já no toque, e só uma reabertura anda por vez; uma reabertura feita não se repete.
     */
    fun confirmarReabertura(): Job? {
        val chamada = reabrir ?: return null
        val atual = _estado.value
        val posicaoId = atual.contexto.posicaoId
        if (!atual.pedindoReabertura || !atual.podeReabrir || posicaoId == null) {
            _estado.update { it.copy(pedindoReabertura = false) }
            return null
        }
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(pedindoReabertura = false, avisoDaReabertura = AvisoDaReabertura.SESSAO_EXPIRADA) }
            return null
        }
        _estado.update { it.copy(pedindoReabertura = false, reabrindo = true, avisoDaReabertura = null) }
        /** A sessão mudou: o pedido não valeu, e o botão volta. */
        fun semSessao(): Envio? {
            _estado.update { it.copy(reabrindo = false, avisoDaReabertura = AvisoDaReabertura.SESSAO_EXPIRADA) }
            return null
        }
        val mandado = registro.enviar(chave, this, _estado.value) {
            try {
                val cancelamento = pedido.enviar { chamada(posicaoId) }
                if (!pedido.aindaVale()) return@enviar semSessao()
                _estado.update {
                    it.copy(
                        reabrindo = false,
                        reabertura = ResultadoDaReabertura(cancelamento.reaberta),
                        contexto = it.contexto.copy(estadoDaPosicao = "cancelada"),
                        avisoDaReabertura = when {
                            !cancelamento.reaberta && it.contexto.buscaEncerrada -> AvisoDaReabertura.FALTA_BUSCA_ENCERRADA
                            !cancelamento.reaberta -> AvisoDaReabertura.FALTA_SEM_REABERTURA
                            it.contexto.ehChamadaDireta -> AvisoDaReabertura.REABERTA_DIRETA
                            else -> AvisoDaReabertura.REABERTA
                        },
                    )
                }
                Envio(Envio.Situacao.ACEITO, _estado.value)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                if (pedido.avisoDeSessao(erro) != null) return@enviar semSessao()
                // Resposta que não decodifica (HTML de portal, campo omitido) não é ErroDaApi: nunca o corpo cru (RN15). O
                // servidor pode já ter reaberto e registrado a falta, então o resultado é incerto, como na falha de rede.
                if (erro is ErroDaApi) {
                    aplicarFalhaDaReabertura(erro)
                } else {
                    _estado.update {
                        it.copy(reabrindo = false, avisoDaReabertura = AvisoDaReabertura.RESULTADO_INCERTO, reaberturaRecusada = true)
                    }
                }
                Envio(Envio.Situacao.FALHOU, _estado.value)
            }
        }
        acompanharPedido()
        return mandado ?: escopoDeTrabalho.launch { }
    }

    /**
     * As recusas do contrato escondem o botão até o painel ser relido. Falha de rede (inclusive timeout depois do envio) e
     * resposta ilegível também: o servidor pode ter reaberto e registrado a falta, que não tem volta, então o resultado é
     * incerto e nada é reenviado sozinho. O 5xx com envelope (inclusive o 502 do gateway) e o código desconhecido têm o mesmo
     * tratamento: o servidor pode ter gravado antes de falhar. Só o 401 (a chamada nem chegou a valer) deixa tentar de novo.
     */
    private fun aplicarFalhaDaReabertura(erro: ErroDaApi) {
        val (aviso, recusada) = when (erro.codigo) {
            CodigoErroAPI.REABERTURA_ANTES_DA_TOLERANCIA -> AvisoDaReabertura.ANTES_DA_TOLERANCIA to true
            CodigoErroAPI.POSICAO_NAO_CANCELAVEL ->
                (if (erro.detalhes == "checkin_registrado") AvisoDaReabertura.CHECKIN_REGISTRADO else AvisoDaReabertura.SITUACAO_MUDOU) to true
            CodigoErroAPI.SEM_PERMISSAO -> AvisoDaReabertura.SEM_PERMISSAO to true
            CodigoErroAPI.NAO_AUTENTICADO -> AvisoDaReabertura.SESSAO_EXPIRADA to false
            // Rede, resposta ilegível, 5xx e código novo: o servidor pode ter gravado antes da queda ou do 502.
            else -> AvisoDaReabertura.RESULTADO_INCERTO to true
        }
        _estado.update { it.copy(reabrindo = false, avisoDaReabertura = aviso, reaberturaRecusada = recusada) }
    }

    private fun aplicarFalha(erro: Throwable) {
        _estado.update {
            val limpo = it.copy(enviando = false)
            when ((erro as? ErroDaApi)?.codigo) {
                CodigoErroAPI.CHECKIN_JA_CONFIRMADO -> limpo.copy(
                    contexto = it.contexto.copy(verificacao = "verificado"),
                    aviso = AvisoDaConfirmacao.JA_CONFIRMADA,
                )
                CodigoErroAPI.CHECKIN_PENDENTE -> limpo.copy(
                    contexto = it.contexto.copy(checkinEm = null, checkinTipo = null, verificacao = null),
                    aviso = AvisoDaConfirmacao.CHECKIN_PENDENTE,
                )
                CodigoErroAPI.NAO_ENCONTRADO -> limpo.copy(aviso = AvisoDaConfirmacao.NAO_ENCONTRADO)
                CodigoErroAPI.SEM_PERMISSAO -> limpo.copy(aviso = AvisoDaConfirmacao.SEM_PERMISSAO)
                CodigoErroAPI.NAO_AUTENTICADO -> limpo.copy(aviso = AvisoDaConfirmacao.SESSAO_EXPIRADA)
                CodigoErroAPI.SEM_REDE -> limpo.copy(aviso = AvisoDaConfirmacao.SEM_REDE)
                else -> limpo.copy(aviso = AvisoDaConfirmacao.GENERICO)
            }
        }
    }
}

private fun lerInstante(texto: String): Instant? = runCatching { instanteDoServidor(texto) }.getOrNull()
