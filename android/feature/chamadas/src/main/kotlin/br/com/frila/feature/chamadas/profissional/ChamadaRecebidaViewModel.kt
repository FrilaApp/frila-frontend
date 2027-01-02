package br.com.frila.feature.chamadas.profissional

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ChamadaDetalheDto
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ResultadoChamadaDto
import br.com.frila.core.rede.SessaoDaAcao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/** Motivos de recusa do contrato (`motivo_recusa`), na ordem da folha do iOS. */
val MOTIVOS_DE_RECUSA: List<String> = listOf("agenda", "distancia", "valor", "tipo_de_servico", "outro")

data class EstadoChamadaRecebida(
    val chamadaId: String,
    val carregando: Boolean = true,
    val respondendo: Boolean = false,
    val detalhe: ChamadaDetalheDto? = null,
    /** Só existe depois de responder; no aceite traz o turno e o que a RN36 libera (local e responsável). */
    val resultado: ResultadoChamadaDto? = null,
    /** Falha que deixa tentar de novo (rede, recurso desligado). */
    val erro: String? = null,
    /** Chamada que já não se responde (expirou, cancelada, encerrada): explica e não oferece botão. */
    val mensagemDeConcorrencia: String? = null,
    val mostrarRecusa: Boolean = false,
    val motivoSelecionado: String? = null,
) {
    /** A chamada foi aceita por este profissional: pelo resultado deste toque ou pelo detalhe de uma chamada reaberta. */
    val chamadaAceita: Boolean
        get() = resultado?.chamada?.estado == "aceita" || detalhe?.estado == "aceita"

    /** O turno do aceite, para "Ver meu turno": o do resultado deste toque ou o do detalhe. Sem aceite, nenhum. */
    val turnoAceito: String?
        get() = if (chamadaAceita) resultado?.turnoId ?: detalhe?.turnoId else null

    val podeResponder: Boolean
        get() = detalhe?.estado == "aberta" && resultado == null && mensagemDeConcorrencia == null &&
            !respondendo && !carregando
}

/**
 * Chamada recebida pelo profissional (CD-I5b; paridade com `ChamadaRecebidaViewModel.swift`): lê
 * `detalhe_chamada` e responde por `responder_chamada` (aceitar, ou recusar com motivo opcional). A recusa
 * não penaliza (RN34). O servidor decide: `409 chamada_indisponivel` (`details`: `expirada`, `cancelada`,
 * `encerrada`...), `422 inelegivel` (`funcao_incompativel`, `turno_sobreposto`), `404` (bloqueio) e
 * `403 conta_suspensa` viram cada um uma mensagem própria, e nenhuma falha deixa a tela em "respondendo".
 *
 * [detalhar] é `ServicoChamadaDireta.detalheChamada` e [responder] é `responderChamada`; [agora] é injetado
 * para o teste decidir o que é "expirada".
 */
class ChamadaRecebidaViewModel(
    private val chamadaId: String,
    private val detalhar: suspend (chamadaId: String) -> ChamadaDetalheDto,
    private val responder: suspend (chamadaId: String, resposta: String, motivoRecusa: String?) -> ResultadoChamadaDto,
    private val agora: () -> Instant = { Instant.now() },
    escopo: CoroutineScope? = null,
    /** A sessão de quem toca; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    /** Os pedidos da sessão, que não morrem com a tela. Sem ele, o pedido vive no escopo desta tela. */
    envios: EnviosDaSessao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoChamadaRecebida(chamadaId = chamadaId))
    val estado: StateFlow<EstadoChamadaRecebida> = _estado.asStateFlow()

    private var carregandoAgora = false

    private val registro = envios ?: EnviosDaSessao(escopoDeTrabalho)
    private val chave = "responder-chamada:$chamadaId"
    /** A falha de um pedido que saiu de uma tela anterior: a leitura desta não a apaga. */
    private var falhaAoVoltar = registro.de(chave)?.takeIf { it.situacao == Envio.Situacao.FALHOU }?.dado as? EstadoChamadaRecebida

    init {
        if (registro.de(chave) != null) acompanharPedido()
    }

    /**
     * O pedido de resposta desta chamada, enquanto está no ar, saia de que tela sair; acabado, a tela não olha mais. Do pedido de outra
     * tela chegam o andamento, a mensagem e o aceite, e o fim dele relê o servidor.
     */
    private fun acompanharPedido() {
        val deOutraNoAr = registro.de(chave)?.let { it.dono !== this && it.situacao == Envio.Situacao.EM_ANDAMENTO } == true
        escopoDeTrabalho.launch {
            registro.acompanhar(chave).collect { envio ->
                if (envio != null && envio.dono !== this@ChamadaRecebidaViewModel) mostrar(envio)
                if (deOutraNoAr && (envio == null || envio.situacao == Envio.Situacao.FALHOU)) {
                    _estado.update { it.copy(respondendo = false) }
                    carregar()
                }
                // Mostrado o aceite, ele sai do registro: daí em diante vale o que for lido.
                if (envio?.situacao == Envio.Situacao.ACEITO) registro.esquecer(chave)
            }
        }
    }

    private fun mostrar(envio: Envio) = _estado.update { tela ->
        val fim = envio.dado as? EstadoChamadaRecebida
        if (fim == null) {
            tela.copy(respondendo = envio.situacao == Envio.Situacao.EM_ANDAMENTO, erro = null)
        } else {
            if (envio.situacao == Envio.Situacao.FALHOU) falhaAoVoltar = fim
            // O que o servidor já disse a esta tela, e que não é mais "aberta", vence o que o envio guardou.
            val jaRespondida = tela.detalhe?.takeIf { it.estado != "aberta" }
            tela.copy(
                respondendo = false,
                mostrarRecusa = tela.mostrarRecusa && fim.mostrarRecusa,
                resultado = fim.resultado ?: tela.resultado,
                detalhe = jaRespondida ?: fim.detalhe ?: tela.detalhe,
                erro = fim.erro.takeIf { jaRespondida == null },
                mensagemDeConcorrencia = fim.mensagemDeConcorrencia ?: tela.mensagemDeConcorrencia,
            )
        }
    }

    /** Também serve de "tentar novamente". Duas cargas ao mesmo tempo viram uma. */
    fun carregar(): Job {
        if (carregandoAgora) return escopoDeTrabalho.launch { }
        carregandoAgora = true
        _estado.update { it.copy(carregando = true, erro = null) }
        return escopoDeTrabalho.launch {
            try {
                val detalhe = detalhar(chamadaId)
                if (detalhe.estado != "aberta") registro.esquecer(chave)
                val falha = falhaAoVoltar?.takeIf { detalhe.estado == "aberta" }
                _estado.update {
                    it.copy(carregando = false, detalhe = detalhe, mensagemDeConcorrencia = concorrenciaDe(detalhe), erro = falha?.erro)
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                _estado.update { tela ->
                    // 404 com a chamada já na tela (RF26, ex.: a casa foi bloqueada pela Denúncia e a volta recarrega): o servidor a tirou do
                    // alcance e recusaria a resposta. Mantém o que a pessoa lia, mas desliga Aceitar e Recusar e explica. Sem detalhe
                    // (primeira carga) e nas outras falhas (rede, desligado, suspensa) nada se sabe da chamada: segue o erro de sempre.
                    if (erro.codigo == CodigoErroAPI.NAO_ENCONTRADO && tela.detalhe != null) {
                        tela.copy(
                            carregando = false,
                            erro = null,
                            mensagemDeConcorrencia = TextosChamadaProfissional.INDISPONIVEL,
                            mostrarRecusa = false,
                        )
                    } else {
                        tela.copy(carregando = false, erro = mensagemAoCarregar(erro))
                    }
                }
            } catch (_: Exception) {
                _estado.update { it.copy(carregando = false, erro = TextosChamadaProfissional.ERRO) }
            } finally {
                carregandoAgora = false
            }
        }
    }

    fun abrirRecusa() = _estado.update { if (it.podeResponder) it.copy(mostrarRecusa = true) else it }

    fun fecharRecusa() = _estado.update { it.copy(mostrarRecusa = false) }

    fun escolherMotivo(motivo: String?) = _estado.update { it.copy(motivoSelecionado = motivo) }

    fun aceitar(): Job = responderCom("aceitar", motivo = null)

    fun recusar(): Job = responderCom("recusar", motivo = _estado.value.motivoSelecionado)

    private fun responderCom(resposta: String, motivo: String?): Job {
        val atual = _estado.value
        val detalhe = atual.detalhe
        // Depois de um erro sem resposta o aceite pode ter gravado: o relógio do aparelho não decide, o servidor sim.
        if (detalhe != null && detalhe.estado == "aberta" && jaExpirou(detalhe) && atual.erro == null) {
            _estado.update { it.copy(mensagemDeConcorrencia = TextosChamadaProfissional.CHAMADA_EXPIRADA, mostrarRecusa = false) }
            return escopoDeTrabalho.launch { }
        }
        if (!atual.podeResponder) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        falhaAoVoltar = null
        _estado.update { it.copy(respondendo = true, erro = null) }
        val mandado = registro.enviar(chave, this) {
            try {
                val resultado = pedido.enviar { responder(chamadaId, resposta, motivo) }
                _estado.update { tela ->
                    tela.copy(
                        respondendo = false,
                        mostrarRecusa = false,
                        resultado = resultado,
                        detalhe = tela.detalhe?.depoisDeResponder(resultado, motivo),
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                depoisDoErro(erro, fecharRecusa = true)
            } catch (erro: Exception) {
                val aviso = pedido.avisoDeSessao(erro)
                if (aviso == null) depoisDoErro(null, fecharRecusa = false) else _estado.update { it.copy(respondendo = false, erro = aviso) }
            }
            val fim = _estado.value
            Envio(if (fim.chamadaAceita || fim.resultado != null) Envio.Situacao.ACEITO else Envio.Situacao.FALHOU, fim)
        }
        acompanharPedido()
        return mandado ?: escopoDeTrabalho.launch { }
    }

    /**
     * Rede, 409 e falhas sem resposta deixam o resultado incerto: o aceite pode ter gravado sem a resposta chegar. Antes de mostrar
     * qualquer aviso o servidor é conferido (`detalhe_chamada`), e o estado dele vale: aceita vira a tela de aceita, e expirada,
     * cancelada ou encerrada vira o aviso certo. Se a chamada segue aberta (a resposta nunca chegou lá) ou a conferência falha, vale
     * a mensagem do erro, e tentar de novo continua possível. Recusas definitivas (inelegível, desligado, suspensa, bloqueio) não conferem.
     */
    private suspend fun depoisDoErro(erro: ErroDaApi?, fecharRecusa: Boolean) {
        val conferido = if (erro == null || erro.deixaOResultadoIncerto()) conferirNoServidor() else null
        _estado.update { atual ->
            val tela = atual.copy(respondendo = false, mostrarRecusa = atual.mostrarRecusa && !fecharRecusa)
            when {
                // O estado final vale, e a folha de recusa não fica aberta sobre ele (já não há o que responder).
                conferido != null && (conferido.estado != "aberta" || jaExpirou(conferido)) ->
                    tela.copy(detalhe = conferido, mensagemDeConcorrencia = concorrenciaDe(conferido), erro = null, mostrarRecusa = false)
                erro != null -> aplicarErroAoResponder(tela.copy(detalhe = conferido ?: tela.detalhe), erro)
                else -> tela.copy(detalhe = conferido ?: tela.detalhe, erro = TextosChamadaProfissional.ERRO)
            }
        }
    }

    private suspend fun conferirNoServidor(): ChamadaDetalheDto? = try {
        detalhar(chamadaId)
    } catch (cancelado: CancellationException) {
        throw cancelado
    } catch (_: Exception) {
        null
    }

    private fun ErroDaApi.deixaOResultadoIncerto(): Boolean =
        !(codigo == CodigoErroAPI.INELEGIVEL || codigo == CodigoErroAPI.FUNCAO_INCOMPATIVEL || recursoDesligado || contaSuspensa ||
            codigo == CodigoErroAPI.NAO_ENCONTRADO)

    private fun jaExpirou(detalhe: ChamadaDetalheDto): Boolean =
        FormatoChamada.instante(detalhe.expiraEm)?.let { !agora().isBefore(it) } == true

    private fun concorrenciaDe(detalhe: ChamadaDetalheDto): String? = when {
        detalhe.estado == "encerrada" -> TextosChamadaProfissional.CHAMADA_ENCERRADA
        detalhe.estado == "recusada" -> TextosChamadaProfissional.CHAMADA_RECUSADA
        detalhe.estado == "expirada" || (detalhe.estado == "aberta" && jaExpirou(detalhe)) ->
            TextosChamadaProfissional.CHAMADA_EXPIRADA
        detalhe.estado == "cancelada" -> TextosChamadaProfissional.CHAMADA_CANCELADA
        else -> null
    }

    private fun ChamadaDetalheDto.depoisDeResponder(resultado: ResultadoChamadaDto, motivo: String?): ChamadaDetalheDto =
        copy(
            estado = resultado.chamada.estado,
            motivoRecusa = motivo.takeIf { resultado.chamada.estado == "recusada" },
            respondidaEm = resultado.chamada.respondidaEm,
            local = resultado.local,
            ponto = resultado.ponto,
            responsavelLocal = resultado.responsavelLocal,
            turnoId = resultado.turnoId,
        )

    private fun mensagemAoCarregar(erro: ErroDaApi): String = when {
        erro.recursoDesligado -> TextosChamadaProfissional.DESLIGADO
        erro.codigo == CodigoErroAPI.SEM_REDE -> TextosChamadaProfissional.ERRO
        erro.codigo == CodigoErroAPI.NAO_ENCONTRADO -> TextosChamadaProfissional.INDISPONIVEL
        erro.contaSuspensa -> TextosChamadaProfissional.CONTA_SUSPENSA
        else -> TextosChamadaProfissional.ERRO
    }

    private fun aplicarErroAoResponder(tela: EstadoChamadaRecebida, erro: ErroDaApi): EstadoChamadaRecebida = when {
        erro.codigo == CodigoErroAPI.CHAMADA_INDISPONIVEL || erro.codigo == CodigoErroAPI.POSICAO_JA_PREENCHIDA ||
            erro.codigo == CodigoErroAPI.VAGA_ENCERRADA -> tela.copy(
            mensagemDeConcorrencia = when (erro.detalhes) {
                "expirada" -> TextosChamadaProfissional.CHAMADA_EXPIRADA
                "cancelada" -> TextosChamadaProfissional.CHAMADA_CANCELADA
                else -> TextosChamadaProfissional.CHAMADA_ENCERRADA
            },
        )
        erro.codigo == CodigoErroAPI.INELEGIVEL || erro.codigo == CodigoErroAPI.FUNCAO_INCOMPATIVEL -> tela.copy(
            erro = if (erro.detalhes == "turno_sobreposto") {
                TextosChamadaProfissional.INELEGIVEL_TURNO_SOBREPOSTO
            } else {
                TextosChamadaProfissional.INELEGIVEL_FUNCAO
            },
        )
        erro.recursoDesligado -> tela.copy(erro = TextosChamadaProfissional.DESLIGADO)
        erro.contaSuspensa -> tela.copy(erro = TextosChamadaProfissional.CONTA_SUSPENSA)
        // Bloqueio entre as partes: o servidor devolve 404 e a chamada some do alcance (RF26). Como no 404 ao recarregar (#1243), as
        // respostas desligam e a tela explica, mantendo o detalhe: com só o erro, Aceitar e Recusar seguiam na tela e o servidor recusaria
        // de novo (SC5jtZfS).
        erro.codigo == CodigoErroAPI.NAO_ENCONTRADO ->
            tela.copy(erro = null, mensagemDeConcorrencia = TextosChamadaProfissional.INDISPONIVEL, mostrarRecusa = false)
        else -> tela.copy(erro = TextosChamadaProfissional.ERRO)
    }
}
