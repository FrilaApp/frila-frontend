package br.com.frila.feature.suporte

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.AlvoBloqueado
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.foiRespostaPerdida
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EstadoBloqueioDeAlvo(
    val dialogoAberto: Boolean = false,
    val bloqueando: Boolean = false,
    val bloqueado: Boolean = false,
    val erro: String? = null,
    val respostaPerdida: Boolean = false,
    /** A frase da regra está no diálogo aberto (ou estava no que foi confirmado). */
    val regraNoDialogo: Boolean = false,
)

/**
 * O bloqueio avulso de outra parte (RF26, CD-RF12), para as telas que oferecem "Bloquear" sem passar pela denúncia: a chamada
 * recebida e o perfil público. O par [alvoTipo] + [alvoId] é o `id` do `PerfilPublico` como chegou à tela (RN10).
 * `escopo`: mesma razão do `DenunciaViewModel`.
 */
class BloqueioDeAlvoViewModel(
    val alvoTipo: TipoDeAlvo,
    private val alvoId: String,
    private val bloquear: suspend (alvoTipo: String, alvoId: String) -> BloqueioDto,
    /** O que a sessão já bloqueou (I1PonzKJ): a tela abre sabendo se este alvo já foi bloqueado. `null` ignora. */
    private val bloqueios: BloqueiosDaSessao? = null,
    escopo: CoroutineScope? = null,
    /** Só com `recursos.aceite_do_bloqueio`: a confirmação mostra a frase da regra, e o bloqueio leva a versão dela. */
    private val bloquearComRegra: (suspend (alvoTipo: String, alvoId: String) -> BloqueioDto)? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoBloqueioDeAlvo(bloqueado = bloqueios?.contem(alvoTipo, alvoId) == true))
    val estado: StateFlow<EstadoBloqueioDeAlvo> = _estado.asStateFlow()

    init {
        // O alvo pode ser bloqueado (ou desbloqueado) por outra tela enquanto esta existe, como a Denúncia aberta a partir da chamada
        // recebida: o conjunto da sessão manda, e este estado o acompanha em vez de ler só ao nascer.
        bloqueios?.let { sessao ->
            val alvo = AlvoBloqueado(alvoTipo, alvoId)
            escopoDeTrabalho.launch {
                sessao.alvos.collect { alvos -> _estado.update { it.copy(bloqueado = alvo in alvos) } }
            }
        }
    }

    fun abrirDialogo() {
        _estado.update {
            if (it.bloqueado || it.bloqueando) {
                it
            } else {
                it.copy(dialogoAberto = true, regraNoDialogo = bloquearComRegra != null, erro = null, respostaPerdida = false)
            }
        }
    }

    fun cancelar() {
        _estado.update { it.copy(dialogoAberto = false) }
    }

    /** Idempotente no servidor; aqui, sem segundo pedido se já bloqueou ou se há um em curso. */
    fun confirmar(): Job {
        val atual = _estado.value
        if (atual.bloqueado || atual.bloqueando) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(dialogoAberto = false, erro = PedidoDaSessao.SEM_SESSAO, respostaPerdida = false) }
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(dialogoAberto = false, bloqueando = true, erro = null, respostaPerdida = false) }
        return escopoDeTrabalho.launch {
            try {
                val pedir = bloquearComRegra?.takeIf { atual.regraNoDialogo } ?: bloquear
                pedido.enviar { pedir(alvoTipo.chave, alvoId) }
                _estado.update { it.copy(bloqueando = false, bloqueado = true) }
            } catch (_: TimeoutCancellationException) {
                _estado.update { it.copy(bloqueando = false, respostaPerdida = true, erro = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdida = true, erro = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdida = false, erro = mensagemDeErro(erro)) }
                }
            } catch (_: SessaoMudou) {
                _estado.update { it.copy(bloqueando = false, respostaPerdida = false, erro = PedidoDaSessao.SEM_SESSAO) }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdida = true, erro = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdida = false, erro = TextosSuporte.ERRO_SEM_REDE) }
                }
            }
        }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.SEM_REDE -> TextosSuporte.ERRO_SEM_REDE
        CodigoErroAPI.NAO_ENCONTRADO -> TextosSuporte.INDISPONIVEL
        else -> TextosSuporte.ERRO_GENERICO
    }
}
