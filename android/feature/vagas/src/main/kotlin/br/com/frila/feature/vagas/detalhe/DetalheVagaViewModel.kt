package br.com.frila.feature.vagas.detalhe

import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import br.com.frila.feature.vagas.candidaturas.TextosCandidaturas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Detalhe de uma vaga e candidatura (RF08/RF09/RN10/RN19/RN21). `vaga` chega inteira da tela de
 * feed, que já tem o DTO carregado: a tela mostra isso na hora e, como o iOS, uma única leitura de `detalhe_vaga` por abertura
 * (feita pela pessoa; a lista não lê nada a mais) completa o que a lista não traz (responsável, observações, traje, rateio), sem piscar.
 * Se a leitura falhar, fica o que veio do feed, sem erro de tela. Aberta pelo id, quem a leu foi o `AberturaDeVagaViewModel`, e o
 * `detalhe` já vem pronto: não há segunda leitura de `detalhe_vaga`.
 *
 * Também é o único dono da consulta "tem turno?" (`meus_turnos`) e do envio da candidatura: a consulta corre em paralelo sem atrasar
 * o detalhe, espera até 3 s se a pessoa tocar em candidatar enquanto ainda está em voo, impede segundo envio quando já há turno e
 * confere `meus_turnos` antes de anunciar/navegar em recusa 409.
 *
 * `escopo`: ver nota em `br.com.frila.feature.entrada.entrada.EntradaViewModel`.
 */
class DetalheVagaViewModel(
    vaga: VagaAbertaDto,
    private val servicoVagas: ServicoVagas,
    /** O detalhe lido por `detalhe_vaga`, quando a vaga foi aberta pelo id (link ou aviso). */
    detalhe: VagaDto? = null,
    escopo: CoroutineScope? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    /**
     * Consulta `meus_turnos` pelo id do turno confirmado da conta nesta vaga (se houver). `null` mantém comportamento
     * legado em testes sem `ServicoTurnos`.
     */
    private val buscarTurnoConfirmado: (suspend (vagaId: String) -> String?)? = null,
    /**
     * x74fh4Pv: consulta `minhas_candidaturas(estado = "pendente")` pelo id da candidatura pendente da conta nesta vaga
     * de seleção ao reabrir o detalhe (paridade com `CandidaturaViewModel.conferirCandidatura` do iOS). `null` mantém
     * comportamento legado em testes.
     */
    private val buscarCandidaturaPendente: (suspend (vagaId: String) -> String?)? = null,
    private val prazoEsperaTurnoMs: Long = PRAZO_ESPERA_TURNO_MS,
    /** A sessão de quem toca; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    /** Os pedidos da sessão, que não morrem com a tela. Sem ele, o pedido vive no escopo desta tela. */
    envios: EnviosDaSessao? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(
        EstadoDetalheVaga(
            vaga = vaga,
            detalhe = detalhe,
            situacaoTurno = if (buscarTurnoConfirmado != null) SituacaoTurnoDaVaga.CONFERINDO else SituacaoTurnoDaVaga.NAO,
        ),
    )
    val estado: StateFlow<EstadoDetalheVaga> = _estado.asStateFlow()

    private var leitura: Job? = null
    private var leituraTurno: Job? = null
    private var leituraCandidaturaPendente: Job? = null
    private var candidaturaPendenteFalhou = false
    private var retirouNestaTela = false
    private var ultimaLeituraTurnoPedida = 0
    private var ultimaLeituraTurnoAplicada = 0

    private val registro = envios ?: EnviosDaSessao(escopoDeTrabalho)
    private val chaveDaCandidatura = "candidatar:${vaga.id}"

    /**
     * O pedido de candidatura desta vaga, enquanto está no ar, saia de que tela sair; acabado, a tela não olha mais. Do pedido de outra
     * tela chegam o andamento, a mensagem e o aceite, nunca a navegação, e o fim dele relê o servidor.
     */
    private fun acompanharPedido() {
        val deOutraNoAr = registro.de(chaveDaCandidatura)
            ?.let { it.dono !== this && it.situacao == Envio.Situacao.EM_ANDAMENTO } == true
        escopoDeTrabalho.launch {
            registro.acompanhar(chaveDaCandidatura).collect { envio ->
                if (envio != null && envio.dono !== this@DetalheVagaViewModel) mostrar(envio)
                if (deOutraNoAr && (envio == null || envio.situacao == Envio.Situacao.FALHOU)) {
                    _estado.update {
                        if (it.statusCandidatura == StatusCandidatura.ENVIANDO) it.copy(statusCandidatura = StatusCandidatura.NENHUMA) else it
                    }
                    relerDoServidor()
                }
                // Mostrado o aceite, ele sai do registro: daí em diante vale o que for lido.
                if (envio?.situacao == Envio.Situacao.ACEITO) registro.esquecer(chaveDaCandidatura)
            }
        }
    }

    private fun mostrar(envio: Envio) = _estado.update { tela ->
        val fim = envio.dado as? EstadoDetalheVaga
        when {
            fim == null -> tela.copy(statusCandidatura = StatusCandidatura.ENVIANDO, mensagem = null)
            // O servidor já disse que há turno ou candidatura: a falha guardada não passa por cima.
            envio.situacao == Envio.Situacao.FALHOU && (tela.situacaoTurno == SituacaoTurnoDaVaga.SIM || tela.temCandidatura()) -> tela
            else -> tela.copy(
                statusCandidatura = fim.statusCandidatura,
                mensagem = fim.mensagem,
                candidaturaPendenteId = fim.candidaturaPendenteId,
                turnoDoAceiteId = fim.turnoDoAceiteId,
            )
        }
    }

    private fun relerDoServidor() {
        val vaga = _estado.value.vaga
        leitura?.cancel()
        leitura = completarComODetalhe(vaga.id, relendo = true)
        if (buscarTurnoConfirmado != null) {
            leituraTurno?.cancel()
            leituraTurno = conferirTurno(vaga.id)
        }
        if (buscarCandidaturaPendente != null && vaga.modo == MODO_SELECAO) {
            leituraCandidaturaPendente?.cancel()
            leituraCandidaturaPendente = conferirCandidaturaPendente(vaga.id)
        }
    }

    init {
        // Antes das leituras: o que o servidor responder entra por cima do que o registro guardava.
        if (registro.de(chaveDaCandidatura) != null) acompanharPedido()
        registrarEvento(EventoDeTelemetria.VAGA_DETALHE_ABERTO, vaga.id, null)
        if (detalhe == null) leitura = completarComODetalhe(vaga.id)
        if (buscarTurnoConfirmado != null) leituraTurno = conferirTurno(vaga.id)
        if (buscarCandidaturaPendente != null && vaga.modo == MODO_SELECAO) {
            leituraCandidaturaPendente = conferirCandidaturaPendente(vaga.id)
        }
    }

    /**
     * A internet voltou: relê `detalhe_vaga` se ainda não chegou, `meus_turnos` se ficou em `NAO_SEI` e
     * `minhas_candidaturas` se a leitura inicial falhou numa vaga de seleção.
     * Estados terminais (`SIM`, candidatura enviada/confirmada ou indisponível) ou envio em curso nunca disparam releitura.
     */
    fun relerSeFaltou() {
        val atual = _estado.value
        if (atual.statusCandidatura == StatusCandidatura.ENVIANDO || atual.temCandidatura() || atual.situacaoTurno == SituacaoTurnoDaVaga.SIM) return
        if (candidaturaPendenteFalhou && buscarCandidaturaPendente != null && atual.vaga.modo == MODO_SELECAO && !atual.indisponivel) {
            leituraCandidaturaPendente?.cancel()
            leituraCandidaturaPendente = conferirCandidaturaPendente(atual.vaga.id)
        }
        if (atual.ehTerminal()) return
        if (atual.detalhe == null && !atual.detalheIndisponivel) {
            leitura?.cancel()
            leitura = completarComODetalhe(atual.vaga.id)
        }
        if (buscarTurnoConfirmado != null && atual.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI) {
            leituraTurno?.cancel()
            _estado.update {
                if (it.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI && !it.ehTerminal() && it.statusCandidatura != StatusCandidatura.ENVIANDO) {
                    it.copy(situacaoTurno = SituacaoTurnoDaVaga.CONFERINDO)
                } else {
                    it
                }
            }
            leituraTurno = conferirTurno(atual.vaga.id)
        }
    }

    private fun conferirTurno(vagaId: String): Job {
        val numero = ++ultimaLeituraTurnoPedida
        return escopoDeTrabalho.launch {
            val (situacao, turnoId) = consultarTurnoAtual(vagaId)
            aplicarResultadoDoTurno(numero, situacao, turnoId)
        }
    }

    /**
     * x74fh4Pv: só a vaga de seleção tem candidatura pendente. Se a leitura falhar, o botão segue utilizável
     * (contrato 0.2.24: reenviar `candidatar` devolve a mesma candidatura pendente, sem duplicar).
     * Turno confirmado (`SIM`) ou ação já disparada nesta tela têm precedência.
     */
    private fun conferirCandidaturaPendente(vagaId: String): Job =
        escopoDeTrabalho.launch {
            val consultar = buscarCandidaturaPendente ?: return@launch
            val candidaturaId = try {
                candidaturaPendenteFalhou = false
                consultar(vagaId)?.takeIf { it.isNotBlank() }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                candidaturaPendenteFalhou = true
                null
            } ?: return@launch
            // O servidor tem a candidatura: uma falha guardada do envio ficou para trás.
            registro.esquecer(chaveDaCandidatura)
            _estado.update { atual ->
                val semResposta = atual.statusCandidatura == StatusCandidatura.NENHUMA || atual.statusCandidatura == StatusCandidatura.ERRO
                if (retirouNestaTela || atual.situacaoTurno == SituacaoTurnoDaVaga.SIM || !semResposta) {
                    atual
                } else {
                    atual.copy(
                        statusCandidatura = StatusCandidatura.PENDENTE,
                        candidaturaPendenteId = candidaturaId,
                        indisponivel = false,
                        mensagem = null,
                    )
                }
            }
        }

    private suspend fun consultarTurnoAtual(vagaId: String): Pair<SituacaoTurnoDaVaga, String?> {
        val consultar = buscarTurnoConfirmado ?: return SituacaoTurnoDaVaga.NAO to null
        return try {
            val turnoId = consultar(vagaId)
            if (turnoId != null) SituacaoTurnoDaVaga.SIM to turnoId else SituacaoTurnoDaVaga.NAO to null
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            SituacaoTurnoDaVaga.NAO_SEI to null
        }
    }

    private fun aplicarResultadoDoTurno(numero: Int, situacao: SituacaoTurnoDaVaga, turnoId: String?) {
        _estado.update { atual ->
            if (numero < ultimaLeituraTurnoPedida || numero < ultimaLeituraTurnoAplicada) {
                return@update atual
            }
            if (atual.situacaoTurno == SituacaoTurnoDaVaga.SIM && situacao != SituacaoTurnoDaVaga.SIM) {
                return@update atual
            }
            ultimaLeituraTurnoAplicada = numero
            // O turno confirmado supera a falha guardada de uma candidatura.
            if (situacao == SituacaoTurnoDaVaga.SIM) registro.esquecer(chaveDaCandidatura)
            when (situacao) {
                SituacaoTurnoDaVaga.SIM -> atual.copy(
                    situacaoTurno = SituacaoTurnoDaVaga.SIM,
                    turnoConfirmadoId = turnoId,
                    indisponivel = false,
                    statusCandidatura = atual.statusCandidatura.takeUnless { it == StatusCandidatura.ERRO } ?: StatusCandidatura.NENHUMA,
                    mensagem = atual.mensagem.takeUnless { atual.statusCandidatura == StatusCandidatura.ERRO },
                )
                SituacaoTurnoDaVaga.NAO -> atual.copy(
                    situacaoTurno = SituacaoTurnoDaVaga.NAO,
                    turnoConfirmadoId = null,
                    indisponivel = atual.detalheIndisponivel && !atual.temCandidatura(),
                )
                SituacaoTurnoDaVaga.NAO_SEI -> atual.copy(
                    situacaoTurno = SituacaoTurnoDaVaga.NAO_SEI,
                    turnoConfirmadoId = null,
                    indisponivel = false,
                )
                SituacaoTurnoDaVaga.CONFERINDO -> atual
            }
        }
    }

    /** Uma leitura, ao abrir pelo feed. Falhar (rede, 404, conta suspensa...) não é erro da tela: ela segue com o que a lista trouxe. */
    private fun completarComODetalhe(vagaId: String, relendo: Boolean = false): Job =
        escopoDeTrabalho.launch {
            try {
                val lido = servicoVagas.detalheVaga(vagaId)
                val aberta = lido.estado == AberturaDeVagaViewModel.ESTADO_PUBLICADA && lido.posicoesAbertas > 0
                // Só deixa de marcar como indisponível quem já tem candidatura confirmada/pendente ou turno confirmado/em dúvida.
                _estado.update {
                    if (it.detalhe == null || relendo) {
                        val detalheIndisp = !aberta
                        val marcarIndisp = detalheIndisp && !it.temCandidatura() && it.situacaoTurno == SituacaoTurnoDaVaga.NAO
                        it.copy(detalhe = lido, detalheIndisponivel = detalheIndisp, indisponivel = marcarIndisp)
                    } else {
                        it
                    }
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                // `404`: a vaga não existe mais para esta pessoa (iOS `.naoEncontrada`). Qualquer outra falha (rede, 5xx...) fica silenciosa.
                if (erro.codigo == CodigoErroAPI.NAO_ENCONTRADO) {
                    _estado.update {
                        val marcarIndisp = !it.temCandidatura() && it.situacaoTurno == SituacaoTurnoDaVaga.NAO
                        it.copy(detalheIndisponivel = true, indisponivel = marcarIndisp)
                    }
                }
            } catch (_: Exception) {
                // Fica o que veio do feed.
            }
        }

    /**
     * Uma candidatura por vez: a trava é do estado e atômica (como `ValidacaoDoCodigoViewModel.validar`), não só do botão, que só se
     * desliga depois de a tela redesenhar. Se `meus_turnos` ainda estiver conferindo, espera até 3 s com o botão ocupado; se confirmar
     * turno, mostra que já está confirmada sem enviar `candidatar`. Em recusa 409 (`posicao_ja_preenchida` / `vaga_encerrada`),
     * relê `meus_turnos` antes de anunciar ou navegar.
     */
    fun candidatar(): Job {
        var iniciou = false
        _estado.update {
            iniciou = it.statusCandidatura != StatusCandidatura.ENVIANDO &&
                it.statusCandidatura != StatusCandidatura.PENDENTE &&
                it.situacaoTurno != SituacaoTurnoDaVaga.SIM &&
                !it.detalheIndisponivel
            if (!iniciou) {
                it
            } else {
                it.copy(
                    statusCandidatura = StatusCandidatura.ENVIANDO,
                    mensagem = null,
                    navegarParaConfirmada = false,
                    turnoDoAceiteId = null,
                    ehConflitoHorario = false,
                    ehVagaPreenchida = false,
                    ehVagaEncerrada = false,
                    ehContaSuspensa = false,
                    ehFuncaoIncompativel = false,
                )
            }
        }
        if (!iniciou) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(statusCandidatura = StatusCandidatura.ERRO, mensagem = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }

        /** Fica no registro o aceite ou a falha; o que não obteve nem falhou (já havia turno) não fica. */
        fun fim(): Envio? = _estado.value.let { e ->
            when (e.statusCandidatura) {
                StatusCandidatura.CONFIRMADA, StatusCandidatura.PENDENTE -> Envio(Envio.Situacao.ACEITO, e)
                StatusCandidatura.ERRO -> Envio(Envio.Situacao.FALHOU, e)
                else -> null
            }
        }
        val mandado = registro.enviar(chaveDaCandidatura, this) {
            val turnoEmVoo = leituraTurno
            if (_estado.value.situacaoTurno == SituacaoTurnoDaVaga.CONFERINDO && turnoEmVoo != null) {
                val terminouNoPrazo = withTimeoutOrNull(prazoEsperaTurnoMs) { turnoEmVoo.join() } != null
                if (!terminouNoPrazo) {
                    turnoEmVoo.cancel()
                    _estado.update {
                        if (it.situacaoTurno == SituacaoTurnoDaVaga.CONFERINDO) {
                            it.copy(situacaoTurno = SituacaoTurnoDaVaga.NAO_SEI)
                        } else {
                            it
                        }
                    }
                }
            }
            if (_estado.value.situacaoTurno == SituacaoTurnoDaVaga.SIM || _estado.value.detalheIndisponivel) {
                _estado.update {
                    it.copy(
                        statusCandidatura = StatusCandidatura.NENHUMA,
                        indisponivel = it.detalheIndisponivel && !it.temCandidatura() && it.situacaoTurno == SituacaoTurnoDaVaga.NAO,
                        mensagem = null,
                    )
                }
                return@enviar fim()
            }
            try {
                val resultado = pedido.enviar { servicoVagas.candidatar(_estado.value.vaga.id) }
                registrarEvento(EventoDeTelemetria.CANDIDATURA_ENVIADA, _estado.value.vaga.id, resultado.turnoId)
                val confirmada = resultado.estado == "confirmada"
                _estado.update {
                    it.copy(
                        statusCandidatura = if (confirmada) StatusCandidatura.CONFIRMADA else StatusCandidatura.PENDENTE,
                        candidaturaPendenteId = if (confirmada) null else resultado.candidaturaId,
                        turnoDoAceiteId = if (confirmada) resultado.turnoId?.takeIf { it.isNotBlank() } else null,
                        // Quem acabou de conseguir (ou pedir) o turno não vê "não está mais disponível", nem se a leitura chegou antes.
                        indisponivel = false,
                        mensagem = if (confirmada) {
                            "Candidatura confirmada!"
                        } else {
                            "Candidatura enviada. Aguarde a escolha do contratante."
                        },
                        navegarParaConfirmada = confirmada,
                    )
                }
            } catch (erro: ErroDaApi) {
                val ehPreenchida = erro.codigo == CodigoErroAPI.POSICAO_JA_PREENCHIDA
                val ehEncerrada = erro.codigo == CodigoErroAPI.VAGA_ENCERRADA
                if ((ehPreenchida || ehEncerrada) && buscarTurnoConfirmado != null) {
                    val numero409 = ++ultimaLeituraTurnoPedida
                    val (situacaoApos409, turnoIdApos409) = withTimeoutOrNull(prazoEsperaTurnoMs) {
                        consultarTurnoAtual(_estado.value.vaga.id)
                    } ?: (SituacaoTurnoDaVaga.NAO_SEI to null)
                    if (situacaoApos409 == SituacaoTurnoDaVaga.SIM) {
                        ultimaLeituraTurnoAplicada = maxOf(ultimaLeituraTurnoAplicada, numero409)
                        _estado.update {
                            it.copy(
                                situacaoTurno = SituacaoTurnoDaVaga.SIM,
                                turnoConfirmadoId = turnoIdApos409,
                                statusCandidatura = StatusCandidatura.NENHUMA,
                                indisponivel = false,
                                mensagem = null,
                            )
                        }
                        return@enviar fim()
                    }
                    if (situacaoApos409 == SituacaoTurnoDaVaga.NAO_SEI) {
                        _estado.update {
                            if (it.situacaoTurno == SituacaoTurnoDaVaga.SIM) {
                                it
                            } else {
                                ultimaLeituraTurnoAplicada = maxOf(ultimaLeituraTurnoAplicada, numero409)
                                it.copy(
                                    situacaoTurno = SituacaoTurnoDaVaga.NAO_SEI,
                                    turnoConfirmadoId = null,
                                    detalheIndisponivel = true,
                                    indisponivel = false,
                                    statusCandidatura = StatusCandidatura.NENHUMA,
                                    mensagem = null,
                                    ehVagaPreenchida = false,
                                    ehVagaEncerrada = false,
                                )
                            }
                        }
                        return@enviar fim()
                    }
                    aplicarResultadoDoTurno(numero409, SituacaoTurnoDaVaga.NAO, null)
                }
                val ehConflito = erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "turno_sobreposto"
                val ehSuspensa = erro.codigo == CodigoErroAPI.CONTA_SUSPENSA ||
                    (erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhes == "conta_suspensa") ||
                    (erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "perfil_suspenso")
                val ehFuncaoIncompativel = erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "funcao_incompativel"
                _estado.update {
                    it.copy(
                        statusCandidatura = StatusCandidatura.ERRO,
                        mensagem = mensagemDeErro(erro),
                        ehConflitoHorario = ehConflito,
                        ehVagaPreenchida = ehPreenchida,
                        ehVagaEncerrada = ehEncerrada,
                        ehContaSuspensa = ehSuspensa,
                        ehFuncaoIncompativel = ehFuncaoIncompativel,
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                // Resposta que não decodifica não é ErroDaApi: sem isto a tela ficava em "enviando".
                _estado.update {
                    it.copy(statusCandidatura = StatusCandidatura.ERRO, mensagem = "Não foi possível enviar a candidatura. Tente de novo.")
                }
            }
            // A sessão mudou: o pedido não valeu, e a tela diz isso.
            if (!pedido.aindaVale()) _estado.update { it.copy(statusCandidatura = StatusCandidatura.ERRO, mensagem = PedidoDaSessao.SEM_SESSAO) }
            fim()
        }
        // Com um pedido de outra tela no ar, esta espera o fim dele; com o seu, só consome o aceite.
        acompanharPedido()
        return mandado ?: escopoDeTrabalho.launch { }
    }

    /**
     * x74fh4Pv (F4): retira a candidatura pendente desta vaga direto no detalhe (paridade com `CandidaturaViewModel.candidaturaRetirada`
     * do iOS). Volta a oferecer "Candidatar-se" em caso de sucesso; sem rede ou recusa mantém o estado pendente com a mensagem.
     */
    fun retirarCandidatura(): Job {
        var candidaturaId: String? = null
        _estado.update { atual ->
            val id = atual.candidaturaPendenteId?.takeIf { it.isNotBlank() }
            if (atual.statusCandidatura == StatusCandidatura.PENDENTE && !atual.retirandoCandidatura && id != null) {
                candidaturaId = id
                atual.copy(retirandoCandidatura = true, mensagem = null)
            } else {
                atual
            }
        }
        val id = candidaturaId ?: return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(retirandoCandidatura = false, mensagem = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        return escopoDeTrabalho.launch {
            try {
                pedido.enviar { servicoVagas.retirarCandidatura(id) }
                retirouNestaTela = true
                _estado.update {
                    it.copy(
                        statusCandidatura = StatusCandidatura.NENHUMA,
                        candidaturaPendenteId = null,
                        retirandoCandidatura = false,
                        mensagem = TextosCandidaturas.RETIRADA_MENSAGEM,
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                val mensagem = when (erro.codigo) {
                    CodigoErroAPI.SEM_REDE -> TextosCandidaturas.RETIRADA_SEM_CONEXAO
                    CodigoErroAPI.NAO_ENCONTRADO -> TextosCandidaturas.RETIRADA_NAO_ENCONTRADA
                    CodigoErroAPI.CANDIDATURA_INDISPONIVEL -> TextosCandidaturas.JA_RESPONDIDA
                    else -> TextosCandidaturas.RETIRADA_FALHA
                }
                _estado.update { it.copy(retirandoCandidatura = false, mensagem = pedido.avisoDeSessao(erro) ?: mensagem) }
            } catch (erro: Exception) {
                _estado.update { it.copy(retirandoCandidatura = false, mensagem = pedido.avisoDeSessao(erro) ?: TextosCandidaturas.RETIRADA_FALHA) }
            }
        }
    }

    /**
     * Os 6 eventos de navegação do detalhe disparam uma única vez por resultado de candidatura.
     * Cada consumo lê e limpa o evento de forma atômica no `_estado`, preservando status e mensagem
     * (em especial `statusCandidatura == StatusCandidatura.CONFIRMADA`, que mantém o botão desabilitado).
     * Sem isto, o `LaunchedEffect` da tela reentra na recomposição, na volta do destino (`popBackStack`) ou
     * na rotação com o `estado` ainda verdadeiro e empilha o destino de novo.
     */
    fun consumirNavegacaoParaConfirmada(): Boolean =
        consumirEvento({ it.navegarParaConfirmada }) { it.copy(navegarParaConfirmada = false) }

    fun consumirNavegacaoParaConflitoHorario(): Boolean =
        consumirEvento({ it.ehConflitoHorario }) { it.copy(ehConflitoHorario = false) }

    fun consumirNavegacaoParaVagaPreenchida(): Boolean =
        consumirEvento({ it.ehVagaPreenchida }) { it.copy(ehVagaPreenchida = false) }

    fun consumirNavegacaoParaVagaEncerrada(): Boolean =
        consumirEvento({ it.ehVagaEncerrada }) { it.copy(ehVagaEncerrada = false) }

    fun consumirNavegacaoParaContaSuspensa(): Boolean =
        consumirEvento({ it.ehContaSuspensa }) { it.copy(ehContaSuspensa = false) }

    fun consumirNavegacaoParaFuncaoIncompativel(): Boolean =
        consumirEvento({ it.ehFuncaoIncompativel }) { it.copy(ehFuncaoIncompativel = false) }

    private inline fun consumirEvento(
        presente: (EstadoDetalheVaga) -> Boolean,
        limpar: (EstadoDetalheVaga) -> EstadoDetalheVaga,
    ): Boolean {
        var consumiu = false
        _estado.update { atual ->
            consumiu = presente(atual)
            if (consumiu) limpar(atual) else atual
        }
        return consumiu
    }

    /**
     * Mensagens de erro de candidatura medidas em `iOS/Contrato/openapi.yaml:2199`
     * (`/rpc/candidatar`): `409 posicao_ja_preenchida`, `422 inelegivel`, `409 vaga_encerrada`.
     */
    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.POSICAO_JA_PREENCHIDA -> "Que pena, a vaga acabou de ser preenchida."
        CodigoErroAPI.VAGA_ENCERRADA -> "Esta vaga foi encerrada."
        CodigoErroAPI.CONTA_SUSPENSA -> MENSAGEM_SUSPENSAO
        CodigoErroAPI.INELEGIVEL -> when (erro.detalhes) {
            "turno_sobreposto" ->
                "Você já tem um turno confirmado que coincide com o horário desta vaga. " +
                    "Não é possível assumir dois turnos ao mesmo tempo."
            "perfil_suspenso" -> MENSAGEM_SUSPENSAO
            "funcao_incompativel" -> "Esta vaga exige uma função que não está cadastrada no seu perfil profissional."
            else -> "Você não cumpre todos os critérios necessários para se candidatar a esta vaga."
        }
        CodigoErroAPI.NAO_ENCONTRADO -> "Esta vaga não está mais disponível. Volte para a lista e escolha outra."
        CodigoErroAPI.SEM_REDE -> "Não foi possível confirmar o envio. Tente de novo quando a conexão voltar."
        else -> "Não foi possível enviar a candidatura. Tente de novo."
    }

    private companion object {
        const val MODO_SELECAO = "selecao"
        const val PRAZO_ESPERA_TURNO_MS = 3_000L
        const val MENSAGEM_SUSPENSAO =
            "Enquanto a suspensão durar, você não pode se candidatar a vagas. " +
                "O motivo e o caminho para contestar ficam na área da sua conta."
    }
}

/** Candidatura obtida: confirmada, ou pendente de seleção. `NENHUMA`, `ENVIANDO` e `ERRO` não obtiveram nada. */
private fun EstadoDetalheVaga.temCandidatura() =
    statusCandidatura == StatusCandidatura.CONFIRMADA || statusCandidatura == StatusCandidatura.PENDENTE

/** Estados que não precisam de nova leitura automática ao retomar a conexão. */
private fun EstadoDetalheVaga.ehTerminal() =
    situacaoTurno == SituacaoTurnoDaVaga.SIM ||
        (situacaoTurno == SituacaoTurnoDaVaga.NAO && detalhe != null) ||
        temCandidatura() ||
        indisponivel
