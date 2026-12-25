package br.com.frila.feature.suporte

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ItemBloqueioDto
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O que a lista mostra. `Erro` carrega a mensagem já mapeada: a tela não decide texto. */
sealed interface EstadoBloqueios {
    data object Carregando : EstadoBloqueios
    data object Vazio : EstadoBloqueios
    data class Conteudo(val itens: List<ItemBloqueioDto>) : EstadoBloqueios
    data object SemRede : EstadoBloqueios
    data class Erro(val mensagem: String) : EstadoBloqueios
}

data class EstadoTelaBloqueios(
    val estado: EstadoBloqueios = EstadoBloqueios.Carregando,
    /** A chave ([chaveDoBloqueio]) do item cujo desbloqueio está em voo. */
    val desbloqueando: String? = null,
    val mensagemErro: String? = null,
    /** CLD9Yg3e: uma recarga em curso com a lista na tela (o indicador do puxar para atualizar). A carga de abertura não conta. */
    val atualizando: Boolean = false,
    /** T13 (profissional): o estabelecimento recém-desbloqueado cuja releitura confirmou a nova lista. */
    val desbloqueadoRecente: ItemBloqueioDto? = null,
    /** Bloqueando novamente [desbloqueadoRecente] após o desbloqueio. */
    val bloqueandoDeNovo: Boolean = false,
)

/** O par (tipo, id) é o que identifica um bloqueio; o id sozinho pode se repetir entre profissional e estabelecimento. */
fun chaveDoBloqueio(item: ItemBloqueioDto): String = "${item.alvoTipo}:${item.alvoId}"

/**
 * "Pessoas e locais bloqueados" (RF26, decisão A8; paridade com `BloqueiosViewModel.swift`): lista os bloqueios que a
 * pessoa criou, desfaz um por vez e relê a lista no servidor para refletir estabelecimentos ligados às mesmas pessoas.
 * O servidor decide: cada recusa (conta suspensa, sem rede) vira uma mensagem própria, e nenhuma falha deixa a tela em
 * "carregando", "desbloqueando" ou "bloqueando". Uma recarga que falha mantém a lista atual sem afirmar desbloqueios.
 *
 * [listar], [desfazer] e [bloquear] são as chamadas de `ServicoConfianca`. `escopo`: mesma razão do `EquipeDeConfiancaViewModel`.
 */
class BloqueiosViewModel(
    private val listar: suspend () -> List<ItemBloqueioDto>,
    private val desfazer: suspend (alvoTipo: String, alvoId: String) -> BloqueioDto,
    private val bloquear: (suspend (alvoTipo: String, alvoId: String) -> BloqueioDto)? = null,
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoTelaBloqueios())
    val estado: StateFlow<EstadoTelaBloqueios> = _estado.asStateFlow()

    private var carregando = false
    private var leitura = 0
    /** Chaves (`tipo:id`) cujo desbloqueio pode ter sido feito no servidor e aguarda uma leitura pedida depois da dúvida. */
    private val emDuvida = mutableMapOf<String, Int>()

    private suspend fun lerListaComNumero(): Pair<Int, List<ItemBloqueioDto>> {
        val numero = ++leitura
        return numero to listar()
    }

    /** Também serve de "tentar novamente". Duas cargas ao mesmo tempo viram uma. */
    fun carregar(): Job {
        if (carregando) return escopoDeTrabalho.launch { }
        carregando = true
        val itensAtuais = (_estado.value.estado as? EstadoBloqueios.Conteudo)?.itens.orEmpty()
        _estado.update {
            it.copy(
                estado = if (itensAtuais.isEmpty()) EstadoBloqueios.Carregando else it.estado,
                mensagemErro = null,
                // Com a lista na tela é uma atualização (o indicador do puxar); sem ela, o próprio "Carregando" aparece.
                atualizando = itensAtuais.isNotEmpty(),
            )
        }
        return escopoDeTrabalho.launch {
            try {
                val (numero, itens) = lerListaComNumero()
                emDuvida.entries.removeAll { it.value < numero }
                _estado.update { tela ->
                    val recenteContinuaFora = tela.desbloqueadoRecente?.takeIf { recente ->
                        itens.none { item -> chaveDoBloqueio(item) == chaveDoBloqueio(recente) }
                    }
                    tela.copy(
                        estado = estadoDe(itens),
                        desbloqueadoRecente = recenteContinuaFora,
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                falhouAoCarregar(itensAtuais, erro)
            } finally {
                carregando = false
                _estado.update { it.copy(atualizando = false) }
            }
        }
    }

    /**
     * Puxar para atualizar (iOS `.refreshable`). Sem efeito com um desbloqueio ou novo bloqueio em voo: a lista lida antes dele
     * traria de volta quem acabou de sair. O contrário vale em [desbloquear]: sem desbloqueio durante a recarga, pelo mesmo motivo.
     */
    fun atualizar(): Job {
        val atual = _estado.value
        if (atual.desbloqueando != null || atual.bloqueandoDeNovo) return escopoDeTrabalho.launch { }
        return carregar()
    }

    /**
     * Sem efeito com outro desbloqueio em voo, com a lista sendo atualizada, com novo bloqueio em curso ou fora da lista: o segundo
     * toque não dispara outro pedido. Depois de desfazer no servidor, relê a lista para remover também os outros estabelecimentos
     * ligados às mesmas pessoas; se a releitura falhar, não afirma o desbloqueio nem mostra o recado pós-desbloqueio.
     */
    fun desbloquear(item: ItemBloqueioDto): Job {
        val atual = _estado.value
        if (atual.desbloqueando != null || atual.atualizando || atual.bloqueandoDeNovo || atual.estado !is EstadoBloqueios.Conteudo) {
            return escopoDeTrabalho.launch { }
        }
        val chave = chaveDoBloqueio(item)
        _estado.update { it.copy(desbloqueando = chave, mensagemErro = null, desbloqueadoRecente = null) }
        return escopoDeTrabalho.launch {
            try {
                desfazer(item.alvoTipo, item.alvoId)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                val mensagem = mensagemAoDesbloquear(erro, chave)
                _estado.update { it.copy(desbloqueando = null, mensagemErro = mensagem) }
                return@launch
            }
            // O servidor aceitou desfazer: não volta a afirmar que o bloqueio continua enquanto uma lista pedida depois não confirmar.
            emDuvida[chave] = leitura
            try {
                val (numero, restantes) = lerListaComNumero()
                emDuvida.entries.removeAll { it.value < numero }
                val aindaPresente = restantes.any { chaveDoBloqueio(it) == chave }
                if (aindaPresente) {
                    emDuvida[chave] = numero
                }
                _estado.update { tela ->
                    tela.copy(
                        desbloqueando = null,
                        estado = estadoDe(restantes),
                        desbloqueadoRecente = item.takeIf { !aindaPresente && it.alvoTipo == TipoDeAlvo.ESTABELECIMENTO.chave },
                        mensagemErro = if (aindaPresente) TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO else null,
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                _estado.update {
                    it.copy(
                        desbloqueando = null,
                        desbloqueadoRecente = null,
                        mensagemErro = TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO,
                    )
                }
            }
        }
    }

    /** T13 (profissional): bloqueia de novo o estabelecimento recém-desbloqueado e relê a lista no servidor. */
    fun bloquearDeNovo(): Job {
        val atual = _estado.value
        val item = atual.desbloqueadoRecente ?: return escopoDeTrabalho.launch { }
        val acaoBloquear = bloquear ?: return escopoDeTrabalho.launch { }
        if (atual.bloqueandoDeNovo || atual.desbloqueando != null || atual.atualizando) {
            return escopoDeTrabalho.launch { }
        }
        val chave = chaveDoBloqueio(item)
        _estado.update { it.copy(bloqueandoDeNovo = true, mensagemErro = null) }
        return escopoDeTrabalho.launch {
            try {
                acaoBloquear(item.alvoTipo, item.alvoId)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                _estado.update { it.copy(bloqueandoDeNovo = false, mensagemErro = mensagemAoBloquear(erro)) }
                return@launch
            }
            try {
                val (numero, itens) = lerListaComNumero()
                emDuvida.entries.removeAll { it.value < numero }
                val presente = itens.any { chaveDoBloqueio(it) == chave }
                if (presente) {
                    emDuvida.remove(chave)
                }
                _estado.update {
                    it.copy(
                        bloqueandoDeNovo = false,
                        desbloqueadoRecente = if (presente) null else item,
                        estado = estadoDe(itens),
                        mensagemErro = if (presente) null else TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO,
                    )
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                _estado.update {
                    it.copy(
                        bloqueandoDeNovo = false,
                        mensagemErro = TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO,
                    )
                }
            }
        }
    }

    private fun estadoDe(itens: List<ItemBloqueioDto>): EstadoBloqueios =
        if (itens.isEmpty()) EstadoBloqueios.Vazio else EstadoBloqueios.Conteudo(itens)

    private fun falhouAoCarregar(itensAtuais: List<ItemBloqueioDto>, erro: Exception) {
        val api = erro as? ErroDaApi
        val mensagem = mensagemAoCarregar(erro)
        _estado.update {
            when {
                itensAtuais.isNotEmpty() -> it.copy(mensagemErro = mensagem)
                erro is IOException || api?.codigo == CodigoErroAPI.SEM_REDE -> it.copy(estado = EstadoBloqueios.SemRede)
                else -> it.copy(estado = EstadoBloqueios.Erro(mensagem))
            }
        }
    }

    private fun mensagemAoCarregar(erro: Exception): String {
        val api = erro as? ErroDaApi
        return when {
            erro is IOException || api?.codigo == CodigoErroAPI.SEM_REDE -> TextosBloqueios.SEM_REDE
            api != null && ehContaSuspensa(api) -> TextosBloqueios.CONTA_SUSPENSA
            else -> TextosBloqueios.ERRO_CARREGAR
        }
    }

    /**
     * `desbloquear`: só diz que o bloqueio continua valendo quando nada saiu do aparelho e não há dúvida de envio
     * anterior no alvo; se o pedido foi enviado e a resposta ou a releitura se perdeu, guarda a dúvida e orienta a
     * atualizar a lista. `403 conta_suspensa` e recusas claras 4xx seguem com o aviso próprio.
     */
    private fun mensagemAoDesbloquear(erro: Exception, chave: String): String {
        val api = erro as? ErroDaApi
        val jaEstavaEmDuvida = chave in emDuvida
        return when {
            api != null && ehContaSuspensa(api) -> TextosBloqueios.CONTA_SUSPENSA
            nadaFoiEnviado(erro, api) ->
                if (jaEstavaEmDuvida) TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO else TextosBloqueios.BLOQUEIO_CONTINUA
            !jaEstavaEmDuvida && api != null && api.codigo in RECUSAS_CLARAS -> TextosBloqueios.ERRO_DESBLOQUEAR
            else -> {
                emDuvida[chave] = leitura
                TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO
            }
        }
    }

    private fun nadaFoiEnviado(erro: Exception, api: ErroDaApi?): Boolean = when {
        api != null -> api.codigo == CodigoErroAPI.SEM_REDE && !api.podeTerChegado
        erro is ConnectException || erro is NoRouteToHostException || erro is UnknownHostException -> true
        erro is IOException && erro::class.simpleName == "ConnectTimeoutException" -> true
        else -> false
    }

    /**
     * `bloquearDeNovo`: nada enviado = texto de hoje (`ERRO_SEM_REDE`, ou recusa clara do servidor);
     * enviado com perda de resposta/releitura = `BLOQUEIO_NAO_CONFIRMADO` mantendo a opção de bloquear de novo.
     */
    private fun mensagemAoBloquear(erro: Exception): String {
        val api = erro as? ErroDaApi
        return when {
            api != null && ehContaSuspensa(api) -> TextosBloqueios.CONTA_SUSPENSA
            nadaFoiEnviado(erro, api) -> TextosSuporte.ERRO_SEM_REDE
            api?.codigo == CodigoErroAPI.NAO_ENCONTRADO -> TextosSuporte.INDISPONIVEL
            api != null && api.codigo in RECUSAS_CLARAS -> TextosSuporte.ERRO_GENERICO
            else -> TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO
        }
    }

    private companion object {
        val RECUSAS_CLARAS = setOf(
            CodigoErroAPI.NAO_ENCONTRADO,
            CodigoErroAPI.CAMPO_INVALIDO,
            CodigoErroAPI.CAMPO_OBRIGATORIO,
            CodigoErroAPI.SEM_PERMISSAO,
            CodigoErroAPI.PERFIL_INCOMPATIVEL,
        )
    }

    private fun ehContaSuspensa(erro: ErroDaApi): Boolean =
        erro.codigo == CodigoErroAPI.CONTA_SUSPENSA ||
            (erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhes == "conta_suspensa")
}
