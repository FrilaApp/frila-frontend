package br.com.frila.feature.entrada.recuperacao

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.DemonstracaoContas
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.feature.entrada.entrada.MENSAGEM_LIMITE_DE_CODIGOS
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val PADRAO_EMAIL_RECUPERACAO = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

/** Estado da tela de recuperação de senha / migração única de conta legada OTP-only. */
data class EstadoRecuperacaoSenha(
    val email: String = "",
    val carregando: Boolean = false,
    val erro: String? = null,
    val avancarParaCodigo: Boolean = false,
)

/**
 * Fluxo recovery-only (`create_user: false`) para:
 * 1) redefinir senha esquecida;
 * 2) migrar conta legada OTP-only para senha preservando o mesmo `auth.uid`.
 *
 * Regras de segurança:
 * - Nunca cria usuário novo (`solicitarOtpRecuperacao` envia `create_user: false`).
 * - A resposta é a mesma para qualquer e-mail: avança para a tela do código, que traz o texto neutro "Se houver uma
 *   conta com este e-mail, enviamos um código". Nunca cria conta nem avança para cadastro.
 * - Responde sempre em [TEMPO_DA_RESPOSTA_MS]. Só vira aviso o que não chegou ao Auth (sem rede, servidor fora) e o limite geral de
 *   pedidos, e só se chegou até esse tempo.
 * - Sem fallback de demonstração.
 * - Protegido contra retorno tardio/cancelamento via [tentativaAtual].
 */
class RecuperacaoSenhaViewModel(
    private val servicoAutenticacao: ServicoAutenticacao,
    escopo: CoroutineScope? = null,
    private val permitirDominioDeTeste: Boolean = false,
    emailInicial: String = "",
    private val aguardarResposta: suspend (Job) -> Unit = { delay(TEMPO_DA_RESPOSTA_MS) },
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope
    private val _estado = MutableStateFlow(EstadoRecuperacaoSenha(email = emailInicial))
    val estado: StateFlow<EstadoRecuperacaoSenha> = _estado.asStateFlow()

    private val sequenciaDeTentativa = AtomicLong(0L)
    private var tentativaAtual: Long = 0L
    private var pedido: Job? = null

    fun aoMudarEmail(novoEmail: String) {
        _estado.update { it.copy(email = novoEmail, erro = null) }
    }

    fun aoNavegarParaCodigo() {
        _estado.update { it.copy(avancarParaCodigo = false) }
    }

    fun cancelarTentativaAtual() {
        tentativaAtual = sequenciaDeTentativa.incrementAndGet()
        pedido?.cancel()
        pedido = null
        _estado.update { it.copy(carregando = false) }
    }

    fun solicitarRecuperacao(): Job? {
        pedido?.takeIf { it.isActive }?.let { return it }
        val email = _estado.value.email.trim().lowercase()

        if (!PADRAO_EMAIL_RECUPERACAO.matches(email)) {
            _estado.update { it.copy(erro = "Informe um e-mail válido.") }
            return null
        }
        // Sem fallback de demonstração na recuperação.
        if (DemonstracaoContas.ehContaDeDemonstracao(email, permitirDominioDeTeste)) {
            _estado.update { it.copy(erro = "Esta conta usa apenas o modo demonstração.") }
            return null
        }

        val idTentativa = sequenciaDeTentativa.incrementAndGet()
        tentativaAtual = idTentativa
        _estado.update { it.copy(email = email, carregando = true, erro = null) }

        return escopoDeTrabalho.launch {
            try {
                val falha = escopoDeTrabalho.falhaNoTempoDaResposta(aguardarResposta) { servicoAutenticacao.solicitarOtpRecuperacao(email) }
                if (tentativaAtual != idTentativa) return@launch
                _estado.update { it.copy(carregando = false, erro = falha?.let(::mensagemDeErro), avancarParaCodigo = falha == null) }
            } catch (cancelado: CancellationException) {
                if (tentativaAtual == idTentativa) {
                    _estado.update { it.copy(carregando = false) }
                }
                throw cancelado
            }
        }.also { pedido = it }
    }

    private fun mensagemDeErro(erro: Exception): String = when ((erro as? ErroDaApi)?.codigo) {
        CodigoErroAPI.SEM_REDE -> "Sem conexão. Verifique sua internet e tente de novo."
        CodigoErroAPI.LIMITE_EXCEDIDO -> MENSAGEM_LIMITE_DE_CODIGOS
        else -> "Não foi possível enviar o código. Tente de novo em instantes."
    }
}
