package br.com.frila.feature.vagas.painel

import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.dominio.modelo.MotivoDeCancelamentoDaCasa
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.AcaoRecusada
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.EventoDeTelemetria
import java.io.IOException
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.VagaCanceladaDto
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Os motivos que a casa escolhe ao cancelar: os mesmos da posição (`MotivoDeCancelamentoDaCasa`, em `:core:dominio`). */
typealias MotivoDeCancelamentoDaVaga = MotivoDeCancelamentoDaCasa

data class EstadoCancelarVaga(
    /** O que acontece se confirmar, dito antes do toque (RN12). */
    val aviso: String,
    val motivo: MotivoDeCancelamentoDaVaga? = null,
    val detalhes: String = "",
    val enviando: Boolean = false,
    val concluida: Boolean = false,
    val erro: String? = null,
    val naFila: Boolean = false,
    /** O início já passou: não há o que confirmar, e o [aviso] diz por quê. */
    val jaComecou: Boolean = false,
) {
    /** O texto que vai ao servidor: o motivo e, se houver, o detalhe depois de dois pontos. `null` enquanto não dá para enviar. */
    val motivoCompleto: String? get() = motivo?.textoParaOServidor(detalhes)

    /** O servidor não vai aceitar cancelar esta vaga: é quando vale lembrar que dá para parar de procurar. */
    val semVolta: Boolean get() = jaComecou || erro == TextosCancelarVaga.PRESENCA_CONFIRMADA || erro == TextosCancelarVaga.VAGA_JA_FECHADA

    /** Sem motivo não se cancela. Depois de uma falha dá para tentar de novo; depois de concluído ou de uma recusa sem volta, não. */
    val podeConfirmar: Boolean get() = !enviando && !concluida && !naFila && !semVolta && motivoCompleto != null
}

/**
 * Cancelar a vaga inteira (`cancelar_vaga`, RN12, UC08; paridade com o `CancelamentoViewModel` do iOS no alvo "vaga").
 * Pede o motivo, avisa o efeito antes do toque e mostra a recusa do servidor em texto do Frila. Quem decide é o
 * servidor: o aviso é só a leitura local da antecedência. Sem rede, guarda o motivo para reenviar.
 *
 * [cancelar] é `ServicoVagas.cancelarVaga`. `escopo`: mesma razão do `MinhasVagasViewModel`.
 */
class CancelarVagaViewModel(
    val vagaId: String,
    private val inicioDaVaga: Instant?,
    private val cancelar: suspend (vagaId: String, motivo: String) -> VagaCanceladaDto,
    private val relogio: () -> Instant = Instant::now,
    escopo: CoroutineScope? = null,
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    /** Os pedidos da sessão, que não morrem com a tela. Sem ele, o pedido vive no escopo desta tela. */
    envios: EnviosDaSessao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(estadoInicial())
    val estado: StateFlow<EstadoCancelarVaga> = _estado.asStateFlow()

    private fun estadoInicial(): EstadoCancelarVaga {
        val agora = relogio()
        return EstadoCancelarVaga(aviso = avisoDoCancelamento(inicioDaVaga, agora), jaComecou = vagaJaComecou(inicioDaVaga, agora))
    }

    private var contaObservada = contaAtual()
    private val registro = envios ?: EnviosDaSessao(escopoDeTrabalho)
    private val chave = "cancelar-vaga:$vagaId"
    init {
        // Antes da fila: o que ela disser entra por cima do que o registro guardava.
        if (registro.de(chave) != null) acompanharPedido()
        reconciliarComAFila()
        filaDeAcoes?.let { fila -> escopoDeTrabalho.launch { fila.versao.collect { reconciliarComAFila() } } }
    }

    /** O pedido desta vaga enquanto está no ar, saia de que tela sair; acabado, a tela não olha mais. */
    private fun acompanharPedido() {
        val deOutraNoAr = registro.de(chave)?.let { it.dono !== this && it.situacao == Envio.Situacao.EM_ANDAMENTO } == true
        escopoDeTrabalho.launch {
            registro.acompanhar(chave).collect { envio ->
                if (envio != null && envio.dono !== this@CancelarVagaViewModel) mostrar(envio)
                if (envio == null && deOutraNoAr) {
                    _estado.update { it.copy(enviando = false) }
                    reconciliarComAFila()
                }
                // Mostrado o aceite, ele sai do registro.
                if (envio?.situacao == Envio.Situacao.ACEITO) registro.esquecer(chave)
            }
        }
    }

    private fun mostrar(envio: Envio) {
        val fim = envio.dado as? EstadoCancelarVaga ?: return
        _estado.update {
            it.copy(motivo = fim.motivo, detalhes = fim.detalhes, enviando = fim.enviando, concluida = fim.concluida, erro = fim.erro)
        }
    }

    private fun reconciliarComAFila() {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual()
        if (conta != contaObservada) {
            contaObservada = conta
            _estado.update { estadoInicial() }
        }
        if (conta == null) return
        synchronized(fila) {
            val pendente = fila.pendentes().any { it.tipo == TipoAcaoPendente.CANCELAMENTO_VAGA && it.alvoId == vagaId && it.contaId == conta }
            val recusa = fila.recusadas().lastOrNull { it.tipo == TipoAcaoPendente.CANCELAMENTO_VAGA && it.vagaId == vagaId && it.contaId == conta }
            val recusada = recusa != null
            val motivoDaRecusa = recusa?.let(::textoDaRecusaDeCancelarVaga)
            _estado.update { e -> when {
                pendente -> e.copy(naFila = true, enviando = false, erro = TextosCancelarVaga.NA_FILA)
                recusada && e.naFila -> estadoInicial().copy(erro = motivoDaRecusa)
                recusada -> e.copy(erro = motivoDaRecusa)
                e.naFila -> e.copy(naFila = false, concluida = true, erro = null)
                else -> e
            } }
        }
    }

    private fun guardarNaFila(motivo: String, toque: Instant, conta: String?, pedido: PedidoDaSessao): Boolean {
        val fila = filaDeAcoes ?: return false
        val geracao = pedido.geracaoDaFila ?: return false
        if (conta == null || contaAtual() != conta || !pedido.aindaVale()) return false
        return try {
            synchronized(fila) {
                val existe = fila.pendentes().any { it.tipo == TipoAcaoPendente.CANCELAMENTO_VAGA && it.alvoId == vagaId && it.contaId == conta }
                if (!existe) {
                    val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_VAGA, conta, toque.toString(), alvoId = vagaId, motivo = motivo)
                    if (!fila.enfileirar(acao, geracao)) return false
                    registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, vagaId, null)
                }
                _estado.update { it.copy(naFila = true, enviando = false, erro = TextosCancelarVaga.NA_FILA) }
            }
            true
        } catch (_: IOException) { false }
    }

    val motivos: List<MotivoDeCancelamentoDaVaga> = MotivoDeCancelamentoDaVaga.entries

    fun escolherMotivo(motivo: MotivoDeCancelamentoDaVaga) = _estado.update { if (it.naFila || it.semVolta) it else it.copy(motivo = motivo, erro = null) }

    fun mudarDetalhes(texto: String) = _estado.update { if (it.naFila || it.semVolta) it else it.copy(detalhes = texto, erro = null) }

    /** Envia o cancelamento. `null` se não há o que enviar (sem motivo, já enviando ou já concluído). */
    fun confirmar(): Job? {
        reconciliarComAFila()
        val atual = _estado.value
        val motivo = atual.motivoCompleto
        if (!atual.podeConfirmar || motivo == null) return null
        val toque = relogio()
        // A vaga pode começar com a tela aberta: o que vale é a hora do toque.
        if (vagaJaComecou(inicioDaVaga, toque)) {
            _estado.update { estadoInicial() }
            return null
        }
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO) }
            return null
        }
        val conta = pedido.conta ?: contaAtual()
        filaDeAcoes?.let { fila -> runCatching { fila.recusadas().filter {
            it.tipo == TipoAcaoPendente.CANCELAMENTO_VAGA && it.vagaId == vagaId && it.contaId == conta
        }.forEach { fila.reconhecerRecusa(it.id) } } }
        _estado.update { it.copy(enviando = true, erro = null) }
        val mandado = registro.enviar(chave, this, _estado.value) {
            try {
                pedido.enviar { cancelar(vagaId, motivo) }
                // A resposta vale na sessão do toque.
                if (!pedido.aindaVale()) {
                    _estado.update { estadoInicial() }
                    return@enviar null
                }
                _estado.update { it.copy(enviando = false, concluida = true) }
                Envio(Envio.Situacao.ACEITO, _estado.value)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                if (erro is ErroDaApi && erro.codigo == CodigoErroAPI.SEM_REDE && guardarNaFila(motivo, toque, conta, pedido)) {
                    return@enviar null
                }
                val aviso = pedido.avisoDeSessao(erro)
                _estado.update { it.copy(enviando = false, erro = aviso ?: mensagemDaFalha(erro)) }
                Envio(Envio.Situacao.FALHOU, _estado.value)
            }
        }
        acompanharPedido()
        return mandado ?: escopoDeTrabalho.launch { }
    }

    private fun mensagemDaFalha(erro: Exception): String {
        val daApi = erro as? ErroDaApi ?: return TextosCancelarVaga.FALHA_GENERICA
        val sobreOMotivo = daApi.detalhes == "motivo"
        return when (daApi.codigo) {
            CodigoErroAPI.VAGA_ENCERRADA -> TextosCancelarVaga.VAGA_JA_FECHADA
            CodigoErroAPI.POSICAO_NAO_CANCELAVEL ->
                if (daApi.detalhes == "presenca_confirmada") TextosCancelarVaga.PRESENCA_CONFIRMADA else TextosCancelarVaga.FALHA_GENERICA
            CodigoErroAPI.CAMPO_INVALIDO -> if (sobreOMotivo) TextosCancelarVaga.MOTIVO_RECUSADO else TextosCancelarVaga.FALHA_GENERICA
            CodigoErroAPI.CAMPO_OBRIGATORIO -> if (sobreOMotivo) TextosCancelarVaga.DETALHES_OBRIGATORIOS else TextosCancelarVaga.FALHA_GENERICA
            CodigoErroAPI.SEM_REDE -> TextosCancelarVaga.SEM_REDE
            CodigoErroAPI.NAO_AUTENTICADO -> TextosCancelarVaga.SESSAO_EXPIRADA
            CodigoErroAPI.SEM_PERMISSAO, CodigoErroAPI.PERFIL_INCOMPATIVEL -> TextosCancelarVaga.CONTA_NAO_PODE
            else -> TextosCancelarVaga.FALHA_GENERICA
        }
    }
}

internal fun vagaJaComecou(inicio: Instant?, agora: Instant): Boolean = inicio != null && !inicio.isAfter(agora)

/** O que dizer do cancelamento que esperou a internet e o servidor recusou. Um texto só para a tela de cancelar e para o cartão da vaga. */
internal fun textoDaRecusaDeCancelarVaga(recusa: AcaoRecusada): String = when {
    recusa.presencaConfirmada -> TextosCancelarVaga.PRESENCA_CONFIRMADA
    recusa.codigo == CodigoErroAPI.VAGA_ENCERRADA -> TextosCancelarVaga.VAGA_JA_FECHADA
    else -> TextosCancelarVaga.RECUSADA
}

/**
 * "Faltam 5 h para o início." mais o efeito de cancelar a vaga inteira. Horas inteiras para baixo; abaixo de uma
 * hora, "menos de 1 h"; depois do início, que a vaga não pode mais ser cancelada. Sem início
 * legível, só o efeito.
 */
internal fun avisoDoCancelamento(inicio: Instant?, agora: Instant): String {
    if (inicio == null) return TextosCancelarVaga.EFEITO
    val antecedencia = Duration.between(agora, inicio)
    if (vagaJaComecou(inicio, agora)) return TextosCancelarVaga.VAGA_JA_FECHADA
    val tempo = if (antecedencia < Duration.ofHours(1)) TextosCancelarVaga.MENOS_DE_UMA_HORA else TextosCancelarVaga.HORAS.format(antecedencia.toHours())
    return "${TextosCancelarVaga.FALTAM_PARA_O_INICIO.format(tempo)} ${TextosCancelarVaga.EFEITO}"
}
