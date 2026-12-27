package br.com.frila.feature.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.DataCivil
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.CriteriosDeNotificacaoDto
import br.com.frila.core.rede.EquipeDeConfiancaCriterioDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto
import br.com.frila.core.rede.ProtocoloDto
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Protocolo de contestação exibido na tela "Por que recebo vagas" (RF27). */
data class ProtocoloExibido(
    val numero: String,
    val enviadoEm: String,
    val prazoRespostaAte: String,
)

/** Sem função, grade nem equipe: nenhuma vaga chega por notificação (regra de tela). */
val CriteriosDeNotificacaoDto.semCriterios: Boolean
    get() = funcoes.isEmpty() && disponibilidades.isEmpty() && equipesDeConfianca.isEmpty()

/** Estados da tela "Por que recebo vagas" (RF27, paridade com o iOS). */
sealed interface EstadoPorQueReceboVagas {
    data object Carregando : EstadoPorQueReceboVagas
    data object Vazio : EstadoPorQueReceboVagas
    data object SemRede : EstadoPorQueReceboVagas
    data class Erro(val mensagem: String? = null) : EstadoPorQueReceboVagas
    data class Conteudo(
        val criterios: CriteriosDeNotificacaoDto,
        val protocolo: ProtocoloExibido? = null,
        val contestacaoJaAberta: Boolean = false,
        val saindoDaEquipeId: String? = null,
        val avisoDaEquipe: String? = null,
        val erroDaEquipe: String? = null,
    ) : EstadoPorQueReceboVagas
}

/**
 * ViewModel de "Por que recebo vagas" (RF27, Item #34 da Paridade):
 * Mostra os critérios reais que o servidor devolve (`criterios_de_notificacao`: função, grade, distância, equipes),
 * permite sair da equipe de confiança (`sair_da_equipe`) e mostra o status de contestação do despacho.
 */
class PorQueReceboVagasViewModel(
    private val carregarCriterios: suspend () -> CriteriosDeNotificacaoDto,
    private val sairDaEquipe: suspend (String) -> Unit = {
        throw ErroDaApi(CodigoErroAPI.RESPOSTA_INVALIDA, "resposta_invalida", null, "Serviço de equipe indisponível")
    },
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow<EstadoPorQueReceboVagas>(EstadoPorQueReceboVagas.Carregando)
    val estado: StateFlow<EstadoPorQueReceboVagas> = _estado.asStateFlow()

    /** As casas de que a pessoa saiu, na ordem: uma leitura que começou antes de uma saída ainda as traz. */
    private val saidas = mutableListOf<String>()

    /** Estado da operação de saída no ViewModel (sobrevive a remount/reload enquanto `estado` passa por `Carregando`). */
    private var equipeSaindoId: String? = null
    private var avisoDaEquipeAtual: String? = null
    private var erroDaEquipeAtual: String? = null

    fun carregar(): Job {
        if (equipeSaindoId == null) {
            avisoDaEquipeAtual = null
            erroDaEquipeAtual = null
        }
        _estado.value = EstadoPorQueReceboVagas.Carregando
        return escopoDeTrabalho.launch {
            try {
                lerCriterios()
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                val erroApi = erro as? ErroDaApi
                _estado.value = when (erroApi?.codigo) {
                    CodigoErroAPI.SEM_REDE -> EstadoPorQueReceboVagas.SemRede
                    CodigoErroAPI.NAO_ENCONTRADO -> EstadoPorQueReceboVagas.Vazio
                    // Como o iOS (`.erro` sem mensagem): o título fixo da tela explica; o `details` da recusa (ex.:
                    // `conta_suspensa`) e a mensagem técnica nunca vão para a tela.
                    else -> EstadoPorQueReceboVagas.Erro()
                }
            }
        }
    }

    /**
     * `sair_da_equipe`, depois da confirmação na tela. Enquanto houver uma saída em andamento,
     * nenhum outro "Sair" responde — mesmo após remount ou reload da tela.
     */
    fun sairDaEquipe(equipe: EquipeDeConfiancaCriterioDto): Job {
        if (equipeSaindoId != null) return Job().apply { complete() }
        val atual = _estado.value as? EstadoPorQueReceboVagas.Conteudo
            ?: return Job().apply { complete() }

        equipeSaindoId = equipe.estabelecimentoId
        avisoDaEquipeAtual = null
        erroDaEquipeAtual = null
        _estado.value = atual.copy(
            saindoDaEquipeId = equipe.estabelecimentoId,
            avisoDaEquipe = null,
            erroDaEquipe = null,
        )

        return escopoDeTrabalho.launch {
            try {
                sairDaEquipe.invoke(equipe.estabelecimentoId)
                tirar(equipe.estabelecimentoId, aviso = MENSAGEM_SAIU_DA_EQUIPE)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.codigo == CodigoErroAPI.CAMPO_INVALIDO && erro.detalhes == "estabelecimento_id") {
                    // Já não estava na equipe: a casa sai da tela e os critérios são relidos, sem apagar o que há.
                    tirar(equipe.estabelecimentoId, aviso = MENSAGEM_NAO_ESTA_NA_EQUIPE)
                    try {
                        lerCriterios()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // Mantém a tela atual e o aviso se a releitura falhar.
                    }
                } else {
                    registrarErroAoSair(mensagemAoSair(erro))
                }
            } catch (erro: Exception) {
                registrarErroAoSair(mensagemAoSair(erro))
            } finally {
                if (equipeSaindoId == equipe.estabelecimentoId) {
                    equipeSaindoId = null
                    val corrente = _estado.value
                    if (corrente is EstadoPorQueReceboVagas.Conteudo && corrente.saindoDaEquipeId == equipe.estabelecimentoId) {
                        _estado.value = corrente.copy(saindoDaEquipeId = null)
                    }
                }
            }
        }
    }

    /** Lê os critérios e tira deles as casas de que a pessoa saiu enquanto a resposta não chegava. */
    private suspend fun lerCriterios() {
        val saidasAntes = saidas.size
        val lidos = carregarCriterios()
        val filtrados = sem(saidas.drop(saidasAntes).toSet(), lidos)
        aplicar(filtrados)
    }

    private fun tirar(estabelecimentoId: String, aviso: String) {
        saidas.add(estabelecimentoId)
        avisoDaEquipeAtual = aviso
        erroDaEquipeAtual = null
        val atual = _estado.value as? EstadoPorQueReceboVagas.Conteudo ?: return
        aplicar(sem(setOf(estabelecimentoId), atual.criterios))
    }

    private fun aplicar(criterios: CriteriosDeNotificacaoDto) {
        if (criterios.semCriterios) {
            _estado.value = EstadoPorQueReceboVagas.Vazio
        } else {
            val atual = _estado.value as? EstadoPorQueReceboVagas.Conteudo
            val protocolo = criterios.contestacao?.paraExibicao() ?: atual?.protocolo
            val contestacaoJaAberta = protocolo != null || (atual?.contestacaoJaAberta == true)
            _estado.value = EstadoPorQueReceboVagas.Conteudo(
                criterios = criterios,
                protocolo = protocolo,
                contestacaoJaAberta = contestacaoJaAberta,
                saindoDaEquipeId = equipeSaindoId,
                avisoDaEquipe = avisoDaEquipeAtual,
                erroDaEquipe = erroDaEquipeAtual,
            )
        }
    }

    private fun registrarErroAoSair(mensagem: String) {
        avisoDaEquipeAtual = null
        erroDaEquipeAtual = mensagem
        val atual = _estado.value as? EstadoPorQueReceboVagas.Conteudo ?: return
        _estado.value = atual.copy(
            saindoDaEquipeId = null,
            avisoDaEquipe = null,
            erroDaEquipe = mensagem,
        )
    }

    companion object {
        private val FORMATO_DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))

        internal const val MENSAGEM_SAIU_DA_EQUIPE = "Você saiu da equipe de confiança."
        internal const val MENSAGEM_NAO_ESTA_NA_EQUIPE = "Você não faz parte da equipe desta casa."
        internal const val MENSAGEM_SAIR_CONTA_SUSPENSA = "Sua conta está suspensa. Enquanto a suspensão durar, a equipe não muda."
        internal const val MENSAGEM_SAIR_SO_PROFISSIONAL = "Só profissionais saem da equipe de confiança."
        internal const val MENSAGEM_SAIR_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
        internal const val MENSAGEM_ERRO_AO_SAIR = "Não foi possível sair da equipe. Tente novamente."

        private fun sem(casas: Set<String>, criterios: CriteriosDeNotificacaoDto): CriteriosDeNotificacaoDto {
            if (casas.isEmpty()) return criterios
            return criterios.copy(
                equipesDeConfianca = criterios.equipesDeConfianca.filterNot { it.estabelecimentoId in casas },
            )
        }

        internal fun mensagemAoSair(erro: Exception): String {
            val erroApi = erro as? ErroDaApi ?: return MENSAGEM_ERRO_AO_SAIR
            return when {
                erroApi.codigo == CodigoErroAPI.CONTA_SUSPENSA -> MENSAGEM_SAIR_CONTA_SUSPENSA
                erroApi.codigo == CodigoErroAPI.SEM_PERMISSAO && erroApi.detalhes == "conta_suspensa" -> MENSAGEM_SAIR_CONTA_SUSPENSA
                erroApi.codigo == CodigoErroAPI.SEM_PERMISSAO -> MENSAGEM_SAIR_SO_PROFISSIONAL
                erroApi.codigo == CodigoErroAPI.SEM_REDE -> MENSAGEM_SAIR_SEM_REDE
                else -> MENSAGEM_ERRO_AO_SAIR
            }
        }

        internal fun ProtocoloDto.paraExibicao(): ProtocoloExibido {
            val num = ocorrenciaId.replace("-", "").take(8).uppercase()
            val dataEnvio = formatarDiaDeEnvio(criadaEm)
            val dataPrazo = formatarDataIso(prazoRespostaAte)
            return ProtocoloExibido(
                numero = num,
                enviadoEm = dataEnvio,
                prazoRespostaAte = dataPrazo,
            )
        }

        /**
         * O dia do envio é o dia de Brasília do instante (como o iOS e a Contestação): um envio às 23:30 em SP chega como
         * 02:30Z do dia seguinte, e cortar o texto nos 10 primeiros caracteres mostraria esse dia. Texto que não é um
         * instante cai no corte antigo.
         */
        private fun formatarDiaDeEnvio(iso: String): String =
            runCatching { instanteDoServidor(iso).atZone(DataCivil.FUSO_BRASILIA).format(FORMATO_DATA_BR) }
                .getOrElse { formatarDataIso(iso) }

        private fun formatarDataIso(iso: String): String {
            return runCatching {
                val parteData = iso.take(10)
                LocalDate.parse(parteData).format(FORMATO_DATA_BR)
            }.getOrDefault(iso)
        }

        fun descricaoJanela(janela: JanelaDeDisponibilidadeDto): String {
            val dia = nomeDoDiaSemana(janela.diaSemana)
            val base = "${janela.inicio} às ${janela.fim}"
            return if (janela.atravessaMeiaNoite()) {
                "$dia: $base (até o dia seguinte)"
            } else {
                "$dia: $base"
            }
        }

        fun descricaoDistancia(km: Double): String {
            return if (km % 1.0 == 0.0) {
                km.toInt().toString()
            } else {
                String.format(Locale.forLanguageTag("pt-BR"), "%.1f", km)
            }
        }
    }
}
