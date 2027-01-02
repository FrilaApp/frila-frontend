package br.com.frila.feature.chamadas.casa

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ChamadaDto
import br.com.frila.core.rede.ChamarProfissionalDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.VagaNoPainelDto
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

sealed interface EstadoListaChamarOutra {
    data object Carregando : EstadoListaChamarOutra
    data class Conteudo(val pessoas: List<PerfilPublicoDto>) : EstadoListaChamarOutra
    data object Erro : EstadoListaChamarOutra
}

data class EstadoChamarOutraPessoa(
    val lista: EstadoListaChamarOutra = EstadoListaChamarOutra.Carregando,
    val enviando: Boolean = false,
    val enviada: Boolean = false,
    val erro: String? = null,
    val pedeConfirmacaoDeRecorrencia: Boolean = false,
)

/**
 * vWyU8iDS (F13): "Chamar outra pessoa" para a vaga direta que ficou sem ninguém (paridade com
 * `ChamarOutraPessoaViewModel.swift`). A chamada entra na mesma vaga (`vaga_id`), com os termos dela,
 * e leva só quem é chamado.
 */
class ChamarOutraPessoaViewModel(
    private val vaga: VagaNoPainelDto,
    private val estabelecimentoId: String,
    private val buscarEquipe: suspend (estabelecimentoId: String) -> List<PerfilPublicoDto>,
    private val chamarProfissional: suspend (ChamarProfissionalDto) -> ChamadaDto,
    private val novaChave: () -> String = { UUID.randomUUID().toString() },
    private val prazoMs: Long = ChamadaDiretaViewModel.PRAZO_PADRAO_MS,
    escopo: CoroutineScope? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope
    private var vagaAtual: VagaNoPainelDto = vaga

    private val _estado = MutableStateFlow(EstadoChamarOutraPessoa())
    val estado: StateFlow<EstadoChamarOutraPessoa> = _estado.asStateFlow()

    /** A chamada pode ter saído sem a resposta chegar: o reenvio à mesma pessoa repete a chave. */
    private val pedidos = mutableMapOf<String, ChamarProfissionalDto>()
    private var aConfirmar: String? = null

    /** Mantém os dados da vaga atualizados entre reaberturas no mesmo ViewModel sem descartar pedidos incertos. */
    fun atualizarVaga(novaVaga: VagaNoPainelDto) {
        vagaAtual = novaVaga
    }

    fun carregar(): Job {
        _estado.update { it.copy(lista = EstadoListaChamarOutra.Carregando, erro = null) }
        return escopoDeTrabalho.launch {
            try {
                val equipe = withTimeout(prazoMs) { buscarEquipe(estabelecimentoId) }
                val quemSaiu = vagaAtual.posicoes
                    .filter { it.estado == "cancelada" }
                    .mapNotNull { it.profissional?.id }
                    .toSet()
                val filtrada = equipe.filter { it.id !in quemSaiu && fazOServico(it) }
                _estado.update { it.copy(lista = EstadoListaChamarOutra.Conteudo(filtrada)) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                _estado.update { it.copy(lista = EstadoListaChamarOutra.Erro) }
            }
        }
    }

    /** O painel e o perfil escrevem o mesmo serviço com caixa/acento diferente ("garçom" e "Garçom"). */
    private fun fazOServico(pessoa: PerfilPublicoDto): Boolean {
        val funcoes = pessoa.funcoes.orEmpty()
        if (funcoes.isEmpty()) return true
        val alvo = normalizar(vagaAtual.vaga.funcao)
        return funcoes.any { normalizar(it) == alvo }
    }

    fun chamar(profissionalId: String): Job {
        val pedido = pedidos[profissionalId] ?: ChamarProfissionalDto(
            chave = novaChave(),
            profissionalId = profissionalId,
            estabelecimentoId = estabelecimentoId,
            vagaId = vagaAtual.vaga.id,
        )
        return enviar(pedido)
    }

    /** O aviso J7 foi lido: repete o pedido que o servidor segurou com `confirmo_recorrencia = true`. */
    fun confirmarRecorrencia(): Job {
        val id = aConfirmar ?: return escopoDeTrabalho.launch { }
        val pedido = pedidos[id] ?: return escopoDeTrabalho.launch { }
        _estado.update { it.copy(pedeConfirmacaoDeRecorrencia = false) }
        return enviar(pedido.copy(confirmoRecorrencia = true))
    }

    fun dispensarRecorrencia() {
        aConfirmar = null
        _estado.update { it.copy(pedeConfirmacaoDeRecorrencia = false) }
    }

    /**
     * Consome o evento de envio concluído antes de fechar a tela, para que uma eventual reabertura
     * no mesmo dono de ViewModel (`NavBackStackEntry`) não feche imediatamente nem reutilize chave antiga.
     */
    fun consumirEnvio() {
        aConfirmar = null
        pedidos.clear()
        _estado.update { it.copy(enviada = false, erro = null, pedeConfirmacaoDeRecorrencia = false) }
    }

    private fun enviar(pedido: ChamarProfissionalDto): Job {
        val quem = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        var iniciou = false
        _estado.update { atual ->
            if (!atual.enviando && !atual.enviada) {
                iniciou = true
                atual.copy(enviando = true, erro = null)
            } else {
                atual
            }
        }
        if (!iniciou) return escopoDeTrabalho.launch { }
        val anterior = pedidos.put(pedido.profissionalId, pedido)
        return escopoDeTrabalho.launch {
            try {
                quem.enviar { withTimeout(prazoMs) { chamarProfissional(pedido) } }
                _estado.update { it.copy(enviando = false, enviada = true) }
            } catch (erro: TimeoutCancellationException) {
                _estado.update { it.copy(enviando = false, erro = TextosChamadaCasa.ERRO) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.codigo == CodigoErroAPI.RECORRENCIA_NAO_CONFIRMADA) {
                    aConfirmar = pedido.profissionalId
                    _estado.update { it.copy(enviando = false, pedeConfirmacaoDeRecorrencia = true) }
                } else {
                    if (!resultadoIncerto(erro)) pedidos.remove(pedido.profissionalId)
                    _estado.update { it.copy(enviando = false, erro = mensagemDeErroDaChamada(erro)) }
                }
            } catch (_: SessaoMudou) {
                if (anterior == null) pedidos.remove(pedido.profissionalId) else pedidos[pedido.profissionalId] = anterior
                _estado.update { it.copy(enviando = false, erro = PedidoDaSessao.SEM_SESSAO) }
            } catch (_: Exception) {
                _estado.update { it.copy(enviando = false, erro = TextosChamadaCasa.ERRO) }
            }
        }
    }

    private companion object {
        private val DIACRITICOS = Regex("\\p{InCombiningDiacriticalMarks}+")

        fun normalizar(texto: String): String =
            DIACRITICOS.replace(Normalizer.normalize(texto.trim(), Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    }
}

private fun mensagemDeErroDaChamada(erro: ErroDaApi): String = when (erro.codigo) {
    CodigoErroAPI.CHAMADA_JA_ABERTA -> TextosChamadaCasa.JA_ABERTA
    CodigoErroAPI.TRABALHO_JA_ABERTO -> TextosChamadaCasa.TRABALHO_JA_ABERTO
    CodigoErroAPI.PROFISSIONAL_INDISPONIVEL -> TextosChamadaCasa.INDISPONIVEL
    CodigoErroAPI.LIMITE_DE_CHAMADAS -> TextosChamadaCasa.LIMITE
    CodigoErroAPI.VAGA_ENCERRADA -> TextosChamadaCasa.VAGA_ENCERRADA_AO_PUBLICAR
    else -> if (recursoDesligado(erro)) TextosChamadaCasa.DESLIGADO else TextosChamadaCasa.ERRO
}
