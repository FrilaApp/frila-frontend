package br.com.frila.feature.vagas.detalhe

import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Detalhe de uma vaga e candidatura (RF08/RF09/RN10/RN19/RN21). `vaga` chega inteira da tela de
 * feed, que já tem o DTO carregado: a tela mostra isso na hora e, como o iOS, uma única leitura de `detalhe_vaga` por abertura
 * (feita pela pessoa; a lista não lê nada a mais) completa o que a lista não traz (responsável, observações, traje, rateio), sem piscar.
 * Se a leitura falhar, fica o que veio do feed, sem erro de tela. Aberta pelo id, quem a leu foi o `AberturaDeVagaViewModel`, e o
 * `detalhe` já vem pronto: não há segunda leitura.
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
    /** `ServicoTurnos.temTurnoConfirmadoNaVaga`: a pessoa pode ter sido confirmada depois de a lista ser lida. Nulo: não confere. */
    private val temTurnoNaVaga: (suspend (vagaId: String) -> Boolean)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoDetalheVaga(vaga = vaga, detalhe = detalhe))
    val estado: StateFlow<EstadoDetalheVaga> = _estado.asStateFlow()

    private var leitura: Job? = null

    init {
        registrarEvento(EventoDeTelemetria.VAGA_DETALHE_ABERTO, vaga.id, null)
        if (detalhe == null) leitura = completarComODetalhe(vaga.id)
    }

    /** A internet voltou: se o detalhe ainda não chegou, lê de novo, no lugar da leitura que ficou presa sem ela. */
    fun relerSeFaltou() {
        if (_estado.value.detalhe != null) return
        leitura?.cancel()
        leitura = completarComODetalhe(_estado.value.vaga.id)
    }

    /** Uma leitura, ao abrir pelo feed. Falhar (rede, 404, conta suspensa...) não é erro da tela: ela segue com o que a lista trouxe. */
    private fun completarComODetalhe(vagaId: String): Job =
        escopoDeTrabalho.launch {
            val consultaTurno = temTurnoNaVaga?.let { consultar ->
                async {
                    try {
                        Result.success(consultar(vagaId))
                    } catch (erro: CancellationException) {
                        throw erro
                    } catch (erro: Exception) {
                        Result.failure(erro)
                    }
                }
            }
            try {
                val lido = servicoVagas.detalheVaga(vagaId)
                val aberta = lido.estado == AberturaDeVagaViewModel.ESTADO_PUBLICADA && lido.posicoesAbertas > 0
                if (aberta) {
                    // Vaga com posição aberta: entrega o detalhe na hora para a consulta do turno não atrasar nem travar quem só olha.
                    // Só deixa de marcar como indisponível quem já tem candidatura; o envio em voo ou já obtido segue preservado.
                    _estado.update {
                        if (it.detalhe == null) it.copy(detalhe = lido, indisponivel = false) else it
                    }
                    if (consultaTurno?.await()?.getOrNull() == true) {
                        _estado.update { it.comOTurnoJaConfirmado(lido) }
                    }
                    return@launch
                }
                // Sem lugar aberto: confere o turno antes de marcar como indisponível. Se não der para conferir, não afirma que a vaga acabou.
                val resultadoTurno = consultaTurno?.await()
                if (resultadoTurno?.isFailure == true) return@launch
                if (resultadoTurno?.getOrNull() == true) {
                    _estado.update { it.comOTurnoJaConfirmado(lido) }
                    return@launch
                }
                _estado.update {
                    if (it.detalhe == null) it.copy(detalhe = lido, indisponivel = !it.temCandidatura()) else it
                }
            } catch (erro: CancellationException) {
                consultaTurno?.cancel()
                throw erro
            } catch (erro: ErroDaApi) {
                consultaTurno?.cancel()
                // `404`: a vaga não existe mais para esta pessoa (iOS `.naoEncontrada`). Qualquer outra falha (rede, 5xx...) fica silenciosa.
                if (erro.codigo == CodigoErroAPI.NAO_ENCONTRADO) {
                    _estado.update { if (!it.temCandidatura()) it.copy(indisponivel = true) else it }
                }
            } catch (_: Exception) {
                consultaTurno?.cancel()
                // Fica o que veio do feed.
            }
        }

    /**
     * Uma candidatura por vez: a trava é do estado e atômica (como `ValidacaoDoCodigoViewModel.validar`), não só do botão, que só se
     * desliga depois de a tela redesenhar. O segundo toque com a primeira em voo não manda outra requisição, não repete o evento
     * `CANDIDATURA_ENVIADA` e não deixa o 409 `posicao_ja_preenchida` de um segundo pedido trocar a confirmada por erro. Depois de uma
     * falha o toque seguinte candidata de novo.
     */
    fun candidatar(): Job {
        var iniciou = false
        _estado.update {
            iniciou = it.statusCandidatura != StatusCandidatura.ENVIANDO
            if (!iniciou) {
                it
            } else {
                it.copy(
                    statusCandidatura = StatusCandidatura.ENVIANDO,
                    mensagem = null,
                    navegarParaConfirmada = false,
                    ehConflitoHorario = false,
                    ehVagaPreenchida = false,
                    ehVagaEncerrada = false,
                    ehContaSuspensa = false,
                    ehFuncaoIncompativel = false,
                )
            }
        }
        if (!iniciou) return escopoDeTrabalho.launch { }

        return escopoDeTrabalho.launch {
            try {
                val resultado = servicoVagas.candidatar(_estado.value.vaga.id)
                registrarEvento(EventoDeTelemetria.CANDIDATURA_ENVIADA, _estado.value.vaga.id, resultado.turnoId)
                val confirmada = resultado.estado == "confirmada"
                _estado.update {
                    val jaConfirmada = confirmada || it.turnoConfirmadoNaConsulta
                    it.copy(
                        statusCandidatura = if (jaConfirmada) StatusCandidatura.CONFIRMADA else StatusCandidatura.PENDENTE,
                        // Quem acabou de conseguir (ou pedir) o turno não vê "não está mais disponível", nem se a leitura chegou antes.
                        indisponivel = false,
                        mensagem = if (jaConfirmada) {
                            "Candidatura confirmada!"
                        } else {
                            "Candidatura enviada. Aguarde a escolha do contratante."
                        },
                        navegarParaConfirmada = jaConfirmada,
                    )
                }
            } catch (erro: ErroDaApi) {
                val ehConflito = erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "turno_sobreposto"
                val ehPreenchida = erro.codigo == CodigoErroAPI.POSICAO_JA_PREENCHIDA
                val ehEncerrada = erro.codigo == CodigoErroAPI.VAGA_ENCERRADA
                val ehSuspensa = erro.codigo == CodigoErroAPI.CONTA_SUSPENSA ||
                    (erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhes == "conta_suspensa") ||
                    (erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "perfil_suspenso")
                val ehFuncaoIncompativel = erro.codigo == CodigoErroAPI.INELEGIVEL && erro.detalhes == "funcao_incompativel"
                _estado.update {
                    if (it.turnoConfirmadoNaConsulta) {
                        it.comOTurnoJaConfirmadoPendente()
                    } else {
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
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                // Resposta que não decodifica não é ErroDaApi: sem isto a tela ficava em "enviando".
                _estado.update {
                    if (it.turnoConfirmadoNaConsulta) {
                        it.comOTurnoJaConfirmadoPendente()
                    } else {
                        it.copy(statusCandidatura = StatusCandidatura.ERRO, mensagem = "Não foi possível enviar a candidatura. Tente de novo.")
                    }
                }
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
        const val MENSAGEM_SUSPENSAO =
            "Enquanto a suspensão durar, você não pode se candidatar a vagas. " +
                "O motivo e o caminho para contestar ficam na área da sua conta."
    }
}

/**
 * O servidor diz que o turno já é desta pessoa: a tela a leva ao turno confirmado. Com candidatura desta tela no ar, guarda
 * a confirmação para resolver quando o envio terminar (uma navegação só); já obtida, só entra o detalhe.
 */
private fun EstadoDetalheVaga.comOTurnoJaConfirmado(lido: VagaDto) = when {
    statusCandidatura == StatusCandidatura.ENVIANDO || temCandidatura() ->
        copy(detalhe = lido, turnoConfirmadoNaConsulta = true)
    else ->
        copy(detalhe = lido, turnoConfirmadoNaConsulta = true).comOTurnoJaConfirmadoPendente()
}

private fun EstadoDetalheVaga.comOTurnoJaConfirmadoPendente() = copy(
    statusCandidatura = StatusCandidatura.CONFIRMADA,
    mensagem = null,
    indisponivel = false,
    navegarParaConfirmada = true,
    ehConflitoHorario = false,
    ehVagaPreenchida = false,
    ehVagaEncerrada = false,
    ehContaSuspensa = false,
    ehFuncaoIncompativel = false,
)

/** Candidatura obtida: confirmada, ou pendente de seleção. `NENHUMA`, `ENVIANDO` e `ERRO` não obtiveram nada. */
private fun EstadoDetalheVaga.temCandidatura() =
    statusCandidatura == StatusCandidatura.CONFIRMADA || statusCandidatura == StatusCandidatura.PENDENTE
