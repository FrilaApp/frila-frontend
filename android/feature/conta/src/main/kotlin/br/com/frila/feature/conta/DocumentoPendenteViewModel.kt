package br.com.frila.feature.conta

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.ValidadorCpf
import br.com.frila.core.rede.DocumentoLogin
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoConta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class EstadoDocumentoPendente(
    val documento: String = "",
    val profissional: Boolean? = null,
    val carregando: Boolean = true,
    val enviando: Boolean = false,
    val erro: String? = null,
    val concluido: Boolean = false,
    val suspensa: Boolean = false,
    val semConta: Boolean = false,
    val semSessao: Boolean = false,
)

class DocumentoPendenteViewModel(
    private val conta: ServicoConta,
    escopo: CoroutineScope? = null,
) : ViewModel() {
    private val trabalho = escopo ?: viewModelScope
    private val _estado = MutableStateFlow(EstadoDocumentoPendente())
    val estado = _estado.asStateFlow()

    private var carregamento: kotlinx.coroutines.Job? = null
    init { carregar() }

    fun carregar(): kotlinx.coroutines.Job {
        carregamento?.takeIf { it.isActive }?.let { return it }
        return trabalho.launch {
            _estado.update { it.copy(carregando = true, erro = null) }
            try {
                val usuario = withTimeout(8_000) { conta.minhaConta() }
                _estado.update { it.copy(carregando = false, profissional = usuario.perfil == "profissional",
                    suspensa = usuario.estado == "suspensa", concluido = usuario.faltaDocumento == false) }
            } catch (erro: Exception) { tratar(erro) }
        }.also { carregamento = it }
    }

    fun mudarDocumento(valor: String) {
        if (!_estado.value.enviando) _estado.update { it.copy(documento = DocumentoLogin.normalizar(valor), erro = null) }
    }

    fun salvar() = if (_estado.value.enviando || _estado.value.carregando || _estado.value.profissional == null) null else {
        val atual = _estado.value
        val valido = DocumentoLogin.formatoValido(atual.documento, somenteCpf = atual.profissional == true) &&
            (atual.profissional != true || ValidadorCpf.ehValido(atual.documento))
        if (!valido) {
            _estado.update { it.copy(erro = "Confira o documento informado.") }; null
        } else {
            _estado.update { it.copy(enviando = true, erro = null) }
            trabalho.launch {
                try {
                    val resposta = withTimeout(8_000) { conta.informarDocumento(atual.documento) }
                    _estado.update { it.copy(enviando = false, concluido = resposta.faltaDocumento == false,
                        documento = if (resposta.faltaDocumento == false) "" else it.documento,
                        erro = if (resposta.faltaDocumento == false) null else INDISPONIVEL) }
                } catch (erro: Exception) { tratar(erro) }
            }
        }
    }

    private fun tratar(erro: Exception) {
        if (erro is CancellationException && erro !is TimeoutCancellationException) throw erro
        val api = erro as? ErroDaApi
        _estado.update { it.copy(carregando = false, enviando = false,
            suspensa = api?.codigo == CodigoErroAPI.SEM_PERMISSAO && api.detalhes == "conta_suspensa",
            semSessao = api?.codigo == CodigoErroAPI.NAO_AUTENTICADO,
            semConta = api?.codigo == CodigoErroAPI.NAO_ENCONTRADO,
            erro = when (api?.codigo) {
                CodigoErroAPI.DOCUMENTO_JA_EM_USO ->
                    if (it.profissional == true) EM_USO_PROFISSIONAL else EM_USO_CONTRATANTE
                CodigoErroAPI.DOCUMENTO_JA_INFORMADO -> "Você já informou um documento. Atualize para continuar."
                CodigoErroAPI.DOCUMENTO_INVALIDO -> "Confira o documento informado."
                CodigoErroAPI.PERFIL_INCOMPATIVEL -> "Este perfil não pode informar documento pessoal."
                else -> INDISPONIVEL
            }) }
    }

    companion object {
        // Mesmo endereço do `EnderecosOficiais` (feature:perfil), que esta feature não enxerga.
        private const val EMAIL_SUPORTE = "suporte@frilabr.com"
        const val EM_USO_PROFISSIONAL = "Este documento já está em uso. Se acha que é engano, fale com $EMAIL_SUPORTE."
        const val EM_USO_CONTRATANTE = "Este documento já está em uso. Se você foi convidado para uma casa, " +
            "informe o seu CPF pessoal. Se acha que é engano, fale com $EMAIL_SUPORTE."
        const val APOIO_PROFISSIONAL = "Para continuar usando sua conta, informe seu documento."
        const val APOIO_CONTRATANTE = "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. " +
            "Se foi convidado para uma casa, use o seu CPF."
        const val INDISPONIVEL = "Não foi possível salvar o documento. Tente de novo em instantes."
    }
}
