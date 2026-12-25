package br.com.frila.feature.vagas.detalhe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.EstadoCandidatura
import br.com.frila.core.rede.CandidaturaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Textos de abrir uma vaga pelo id (link ou aviso). */
object TextosAberturaDeVaga {
    const val CARREGANDO = "Carregando a vaga."
    const val ERRO_TITULO = "Não foi possível abrir a vaga."
    const val TENTAR_DE_NOVO = "Tentar de novo"
    const val ERRO_GENERICO = "Não foi possível carregar a vaga. Tente novamente."
    const val SEM_REDE = "Sem conexão. Tente novamente quando a internet voltar."
    const val SESSAO_EXPIRADA = "Sua sessão expirou. Entre novamente para continuar."
    const val CONTA_NAO_PODE = "Sua conta não pode realizar esta ação."
    const val DETALHES = "Mais sobre a vaga"
    const val POSICOES_ABERTAS = "Posições abertas"
    const val POSICOES_DE = "%d de %d"
    const val INCLUSO = "O que está incluso"
    const val REFEICAO = "Refeição"
    const val TRANSPORTE = "Transporte"
    const val MATERIAL = "Material"
    const val PRECISA_LEVAR = "Precisa levar"
    const val NAO_PRECISA_LEVAR = "Não precisa levar"
    const val QUEM_RECEBE = "Quem recebe"
    const val RATEIO = "Rateio dos 10%"
    const val SIM = "Sim"
    const val NAO = "Não"
    const val TRAJE = "Traje"
    const val OBSERVACOES = "Observações"
}

sealed interface EstadoAberturaDeVaga {
    data object Carregando : EstadoAberturaDeVaga

    /** A vaga aceita candidatura: `publicada` e com posição aberta, como o servidor diz (nunca pelo relógio do aparelho). */
    data class Aberta(val vaga: VagaDto) : EstadoAberturaDeVaga

    /** O turno já é desta pessoa: a vaga não aceita mais ninguém, mas quem a abriu não a perdeu. */
    data class JaConfirmada(val vaga: VagaDto) : EstadoAberturaDeVaga

    /** Não dá mais para pegar: preenchida, encerrada, cancelada ou não encontrada (`404`). */
    data class Indisponivel(
        val motivo: MotivoIndisponibilidadeVaga,
        val modo: ModoPreenchimentoVaga? = null,
        val vagaCancelada: Boolean = false,
        /** xdvUylw7: a candidatura da conta nesta vaga, quando ela explica mais do que o estado da vaga (só a recusada). */
        val candidatura: EstadoCandidatura? = null,
        /** xdvUylw7: a candidatura da conta expirou (o enum do domínio não tem `expirada`; a tela a recebe à parte). */
        val candidaturaExpirada: Boolean = false,
    ) : EstadoAberturaDeVaga

    data class Falha(val mensagem: String, val podeTentarDeNovo: Boolean) : EstadoAberturaDeVaga
}

/**
 * Abre uma vaga só com o id, lendo `detalhe_vaga` do servidor (UC03): é o caminho do link `frila://` e do toque num
 * aviso, quando a vaga não está na lista já carregada. Paridade com `DetalheVagaViewModel` e
 * `IndisponibilidadeDaVaga` do iOS: `404` é vaga não encontrada, e só há candidatura com `publicada` e posição aberta.
 *
 * [buscarDetalhe] é `ServicoVagas.detalheVaga`. [buscarMinhasCandidaturas] é `ServicoVagas.minhasCandidaturas`: com a vaga
 * indisponível, a candidatura recusada ou expirada da conta explica mais do que o estado da vaga (os avisos `candidatura_recusada`
 * e `selecao_encerrada` abrem esta tela), como `BuscaDaVagaDoAviso` do iOS (`DestinosDoAviso.swift:40-51`). Se a leitura falhar,
 * vale o que o servidor disse da vaga. `escopo`: ver nota em `DetalheVagaViewModel`.
 */
class AberturaDeVagaViewModel(
    val vagaId: String,
    private val buscarDetalhe: suspend (vagaId: String) -> VagaDto,
    private val buscarMinhasCandidaturas: (suspend () -> List<CandidaturaDto>)? = null,
    escopo: CoroutineScope? = null,
    /** `ServicoTurnos.temTurnoConfirmadoNaVaga`, só com a vaga indisponível. Falhar é falha da abertura, com "Tentar de novo". */
    private val temTurnoNaVaga: (suspend (vagaId: String) -> Boolean)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow<EstadoAberturaDeVaga>(EstadoAberturaDeVaga.Carregando)
    val estado: StateFlow<EstadoAberturaDeVaga> = _estado.asStateFlow()

    private var leitura: Job? = null

    /** Primeira leitura e "Tentar de novo". Sem efeito se já há uma leitura em voo. */
    fun carregar(): Job {
        leitura?.takeIf { it.isActive }?.let { return it }
        _estado.value = EstadoAberturaDeVaga.Carregando
        return escopoDeTrabalho.launch {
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
            val vaga = try {
                buscarDetalhe(vagaId)
            } catch (erro: CancellationException) {
                consultaTurno?.cancel()
                throw erro
            } catch (erro: Exception) {
                consultaTurno?.cancel()
                val falha = falhaDe(erro)
                _estado.value = if (falha is EstadoAberturaDeVaga.Indisponivel) comACandidaturaDaConta(falha) else falha
                return@launch
            }
            val situacao = situacaoDa(vaga)
            if (situacao is EstadoAberturaDeVaga.Aberta) {
                // Vaga ainda aberta: mostra a tela assim que o detalhe chega para a consulta de turno não atrasar quem só olha.
                if (consultaTurno == null) {
                    _estado.value = situacao
                    return@launch
                }
                if (!consultaTurno.isCompleted) {
                    _estado.value = situacao
                }
                val temTurno = consultaTurno.await().getOrNull() == true
                _estado.value = if (temTurno) EstadoAberturaDeVaga.JaConfirmada(vaga) else situacao
                return@launch
            }
            val resultadoTurno = consultaTurno?.await()
            val lido = when {
                resultadoTurno?.isFailure == true ->
                    falhaDe(resultadoTurno.exceptionOrNull() as? Exception ?: Exception())
                resultadoTurno?.getOrNull() == true -> EstadoAberturaDeVaga.JaConfirmada(vaga)
                else -> situacao
            }
            // A candidatura entra antes de a tela sair do "carregando": assim ela não mostra "Vaga preenchida" e troca de texto.
            _estado.value = if (lido is EstadoAberturaDeVaga.Indisponivel) comACandidaturaDaConta(lido) else lido
        }.also { leitura = it }
    }

    /** A recusada e a expirada mudam o texto; as outras (pendente, aceita, retirada), a leitura que falha e a conta sem candidatura não. */
    private suspend fun comACandidaturaDaConta(indisponivel: EstadoAberturaDeVaga.Indisponivel): EstadoAberturaDeVaga.Indisponivel {
        val buscar = buscarMinhasCandidaturas ?: return indisponivel
        val estadoDaMinha = try {
            buscar().firstOrNull { it.vaga.id == vagaId }?.estado
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            null
        }
        return when (estadoDaMinha) {
            CANDIDATURA_RECUSADA -> indisponivel.copy(candidatura = EstadoCandidatura.RECUSADA)
            CANDIDATURA_EXPIRADA -> indisponivel.copy(candidaturaExpirada = true)
            else -> indisponivel
        }
    }

    private fun situacaoDa(vaga: VagaDto): EstadoAberturaDeVaga {
        if (vaga.estado == ESTADO_PUBLICADA && vaga.posicoesAbertas > 0) return EstadoAberturaDeVaga.Aberta(vaga)
        return EstadoAberturaDeVaga.Indisponivel(
            motivo = if (vaga.estado == ESTADO_PREENCHIDA) MotivoIndisponibilidadeVaga.PREENCHIDA else MotivoIndisponibilidadeVaga.ENCERRADA,
            modo = if (vaga.modo == MODO_SELECAO) ModoPreenchimentoVaga.SELECAO else ModoPreenchimentoVaga.URGENCIA,
            vagaCancelada = vaga.estado == ESTADO_CANCELADA,
        )
    }

    private fun falhaDe(erro: Exception): EstadoAberturaDeVaga = when ((erro as? ErroDaApi)?.codigo) {
        CodigoErroAPI.NAO_ENCONTRADO -> EstadoAberturaDeVaga.Indisponivel(MotivoIndisponibilidadeVaga.NAO_ENCONTRADA)
        CodigoErroAPI.SEM_REDE -> EstadoAberturaDeVaga.Falha(TextosAberturaDeVaga.SEM_REDE, podeTentarDeNovo = true)
        CodigoErroAPI.NAO_AUTENTICADO -> EstadoAberturaDeVaga.Falha(TextosAberturaDeVaga.SESSAO_EXPIRADA, podeTentarDeNovo = false)
        CodigoErroAPI.PERFIL_INCOMPATIVEL, CodigoErroAPI.SEM_PERMISSAO, CodigoErroAPI.CONTA_SUSPENSA ->
            EstadoAberturaDeVaga.Falha(TextosAberturaDeVaga.CONTA_NAO_PODE, podeTentarDeNovo = false)
        else -> EstadoAberturaDeVaga.Falha(TextosAberturaDeVaga.ERRO_GENERICO, podeTentarDeNovo = true)
    }

    internal companion object {
        const val ESTADO_PUBLICADA = "publicada"
        const val ESTADO_PREENCHIDA = "preenchida"
        const val ESTADO_CANCELADA = "cancelada"
        const val MODO_SELECAO = "selecao"
        const val CANDIDATURA_RECUSADA = "recusada"
        const val CANDIDATURA_EXPIRADA = "expirada"
    }
}

/**
 * A vaga lida por `detalhe_vaga` no formato que a tela de detalhe e a candidatura já usam (`VagaNaLista`). A distância
 * pode não vir no detalhe (o contrato a deixa nula): vai `0.0` aqui e a tela a esconde quando recebe o detalhe sem ela.
 */
fun VagaDto.paraVagaAberta(): VagaAbertaDto = VagaAbertaDto(
    id = id,
    funcao = funcao,
    estabelecimento = estabelecimento,
    inicioEm = inicioEm,
    fimEm = fimEm,
    local = local,
    regiaoAdministrativa = regiaoAdministrativa,
    distanciaKm = distanciaKm ?: 0.0,
    valorCentavos = valorCentavos,
    posicoesAbertas = posicoesAbertas,
    inclusos = inclusos,
    modo = modo,
    enderecoLiberado = enderecoLiberado,
)
