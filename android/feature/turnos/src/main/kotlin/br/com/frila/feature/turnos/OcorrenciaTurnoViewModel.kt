package br.com.frila.feature.turnos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoOcorrencia
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoTurnos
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
import java.util.UUID

/**
 * Chamado de ocorrência do turno (RF12/RF23/RN15, UC14): o profissional escolhe um motivo
 * normativo, escreve um relato e opcionalmente anexa uma foto — só o motivo (`categoria`) vai
 * à RPC `abrir_suporte`; o relato e a foto nunca são enviados a nenhuma RPC/armazenamento do
 * Frila, e seguem só pelo e-mail que a tela abre depois do protocolo (fora deste ViewModel).
 *
 * `geradorDeChave`: gera a chave de idempotência do chamado na primeira tentativa; a mesma chave
 * vai em toda nova tentativa depois de erro, até dar certo (ver `chaveDaTentativa`). Depois do
 * sucesso, [enviar] não faz nada: o chamado já foi aberto (como o iOS, que só chama com `protocolo == nil`).
 *
 * `escopo`: ver nota em `br.com.frila.feature.entrada.entrada.EntradaViewModel` sobre por que
 * testes injetam um escopo próprio em vez de depender de `viewModelScope`/`Dispatchers.Main`.
 */
class OcorrenciaTurnoViewModel(
    internal val turnoId: String,
    private val servicoTurnos: ServicoTurnos,
    private val geradorDeChave: () -> String = { UUID.randomUUID().toString() },
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoOcorrencia())

    /**
     * Chave de idempotência por categoria (`motivo.categoria`) e conjunto das categorias cujo último envio terminou em
     * dúvida: repetir o mesmo motivo reaproveita a chave e mantém a promessa de não duplicar; trocar o motivo avisa que a
     * tentativa anterior pode ter chegado e que esta abre outra; voltar retoma a chave e a promessa daquele motivo.
     * Recusa clara do servidor ou sucesso remove o motivo do mapa/conjunto.
     */
    private val chavesPorCategoria = mutableMapOf<String, String>()
    private val categoriasIncertas = mutableSetOf<String>()
    val estado: StateFlow<EstadoOcorrencia> = _estado.asStateFlow()

    fun selecionarMotivo(motivo: MotivoOcorrencia) {
        _estado.update { atual ->
            if (atual.status == StatusOcorrencia.ENVIANDO || atual.status == StatusOcorrencia.SUCESSO) {
                return@update atual
            }
            val temIncertoNesteMotivo = motivo.categoria in categoriasIncertas
            atual.copy(
                motivo = motivo,
                status = if (temIncertoNesteMotivo) StatusOcorrencia.RESPOSTA_PERDIDA else StatusOcorrencia.OCIOSO,
                mudouAposDuvida = !temIncertoNesteMotivo && categoriasIncertas.isNotEmpty(),
                mensagemErro = null,
            )
        }
    }

    fun atualizarRelato(relato: String) {
        _estado.update { it.copy(relato = relato.take(TextosOcorrencia.LIMITE_DO_RELATO)) }
    }

    fun anexarFoto(uri: String?) {
        _estado.update { it.copy(anexoUri = uri) }
    }

    /**
     * `null` sem motivo selecionado (o botão fica desabilitado na tela), com um envio em voo ou depois do sucesso: nesses
     * dois casos não sai outro pedido, porque um segundo `abrir_suporte` com chave nova abriria outro chamado.
     */
    fun enviar(): Job? {
        val motivo = _estado.value.motivo ?: return null
        var comecou = false
        _estado.update {
            comecou = it.status != StatusOcorrencia.ENVIANDO && it.status != StatusOcorrencia.SUCESSO
            if (comecou) it.copy(status = StatusOcorrencia.ENVIANDO, mensagemErro = null, mudouAposDuvida = false) else it
        }
        if (!comecou) return null
        val categoria = motivo.categoria
        val chave = chavesPorCategoria.getOrPut(categoria) { geradorDeChave() }
        return escopoDeTrabalho.launch {
            try {
                val protocolo = servicoTurnos.abrirSuporte(
                    turnoId = turnoId,
                    categoria = categoria,
                    chave = chave,
                )
                chavesPorCategoria.clear()
                categoriasIncertas.clear()
                _estado.update { it.copy(status = StatusOcorrencia.SUCESSO, protocolo = protocolo, mudouAposDuvida = false) }
            } catch (_: TimeoutCancellationException) {
                categoriasIncertas += categoria
                _estado.update { it.copy(status = StatusOcorrencia.RESPOSTA_PERDIDA, mensagemErro = null, mudouAposDuvida = false) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    categoriasIncertas += categoria
                    _estado.update { it.copy(status = StatusOcorrencia.RESPOSTA_PERDIDA, mensagemErro = null, mudouAposDuvida = false) }
                } else {
                    if (erro.codigo != CodigoErroAPI.SEM_REDE) {
                        chavesPorCategoria.remove(categoria)
                        categoriasIncertas.remove(categoria)
                    }
                    _estado.update { it.copy(status = StatusOcorrencia.ERRO, mensagemErro = mensagemDeErro(erro), mudouAposDuvida = false) }
                }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    categoriasIncertas += categoria
                    _estado.update { it.copy(status = StatusOcorrencia.RESPOSTA_PERDIDA, mensagemErro = null, mudouAposDuvida = false) }
                } else {
                    _estado.update {
                        it.copy(
                            status = StatusOcorrencia.ERRO,
                            mensagemErro = "Sem conexão. Verifique sua internet e tente de novo.",
                            mudouAposDuvida = false,
                        )
                    }
                }
            }
        }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when {
        // Contrato: `403 sem_permissao` com `details: conta_suspensa`; o código `conta_suspensa` no topo também vale.
        erro.codigo == CodigoErroAPI.CONTA_SUSPENSA ||
            (erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhesComoCodigo == CodigoErroAPI.CONTA_SUSPENSA) ->
            TextosOcorrencia.CONTA_SUSPENSA
        else -> mensagemDoCodigo(erro)
    }

    private fun mensagemDoCodigo(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.LIMITE_EXCEDIDO -> "Limite diário de chamados atingido. Tente de novo amanhã."
        CodigoErroAPI.NAO_ENCONTRADO -> "Não encontramos este turno."
        CodigoErroAPI.SEM_PERMISSAO -> "Você não tem permissão para abrir este chamado."
        CodigoErroAPI.SEM_REDE -> "Sem conexão. Verifique sua internet e tente de novo."
        else -> "Não foi possível abrir o chamado. Tente de novo."
    }
}
