package br.com.frila.feature.suporte

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ItemBloqueioDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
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
    /** Tentou bloquear [desbloqueadoRecente] de novo, mas a resposta ou a releitura não confirmou o bloqueio. */
    val bloqueioDeNovoEmDuvida: Boolean = false,
    /** `recursos.aceite_do_bloqueio`: a confirmação de bloquear de novo mostra a frase da regra. */
    val regraLigada: Boolean = false,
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
    /** Só com `recursos.aceite_do_bloqueio`: a confirmação mostra a frase da regra, e o bloqueio leva a versão dela. */
    private val bloquearComRegra: (suspend (alvoTipo: String, alvoId: String) -> BloqueioDto)? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoTelaBloqueios(regraLigada = bloquearComRegra != null))
    val estado: StateFlow<EstadoTelaBloqueios> = _estado.asStateFlow()

    private var carregando = false
    private var leitura = 0
    /** Número da leitura a partir da qual há dúvida na lista; só uma lista pedida depois desse número a encerra. */
    private var duvidaDesdeLeitura: Int? = null

    private suspend fun lerListaComNumero(): Pair<Int, List<ItemBloqueioDto>> {
        val numero = ++leitura
        return numero to listar()
    }

    private fun leituraAtual(numero: Int): Boolean = numero == leitura

    private fun resolverDuvidaDaLista(numero: Int) {
        val marco = duvidaDesdeLeitura ?: return
        if (numero > marco) duvidaDesdeLeitura = null
    }

    /**
     * Carga da abertura da tela: não repete se a tela já tem resposta carregada (`Conteudo` ou `Vazio`) e usa a mesma
     * guarda de [atualizar] para um giro de tela durante o desbloqueio não disparar leitura paralela.
     */
    fun carregarNaAbertura(): Job {
        val atual = _estado.value
        if (atual.estado is EstadoBloqueios.Conteudo || atual.estado is EstadoBloqueios.Vazio) {
            return escopoDeTrabalho.launch { }
        }
        return carregar()
    }

    /** Também serve de "tentar novamente". Duas cargas ao mesmo tempo, ou carga com ação em voo, viram uma. */
    fun carregar(): Job {
        val atual = _estado.value
        if (carregando || atual.desbloqueando != null || atual.bloqueandoDeNovo) {
            return escopoDeTrabalho.launch { }
        }
        carregando = true
        val itensAtuais = (atual.estado as? EstadoBloqueios.Conteudo)?.itens.orEmpty()
        _estado.update {
            it.copy(
                estado = if (itensAtuais.isEmpty() && !it.bloqueioDeNovoEmDuvida) EstadoBloqueios.Carregando else it.estado,
                mensagemErro = null,
                // Com a lista na tela (ou rebloqueio em dúvida) é uma atualização; sem ela, "Carregando" aparece.
                atualizando = itensAtuais.isNotEmpty() || it.bloqueioDeNovoEmDuvida,
            )
        }
        return escopoDeTrabalho.launch {
            var numero = 0
            try {
                val (n, itens) = lerListaComNumero()
                numero = n
                if (leituraAtual(n)) {
                    resolverDuvidaDaLista(n)
                    _estado.update { tela ->
                        val recenteContinuaFora = tela.desbloqueadoRecente?.takeIf { recente ->
                            itens.none { item -> chaveDoBloqueio(item) == chaveDoBloqueio(recente) }
                        }
                        tela.copy(
                            estado = estadoDe(itens),
                            desbloqueadoRecente = recenteContinuaFora,
                            bloqueioDeNovoEmDuvida = false,
                        )
                    }
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                if (numero == 0 || leituraAtual(numero)) {
                    falhouAoCarregar(itensAtuais, erro)
                }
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
        if (carregando || atual.desbloqueando != null || atual.bloqueandoDeNovo) return escopoDeTrabalho.launch { }
        return carregar()
    }

    /**
     * Sem efeito com outro desbloqueio em voo, com a lista sendo atualizada, com novo bloqueio em curso ou fora da lista: o segundo
     * toque não dispara outro pedido. Depois de desfazer no servidor, relê a lista para remover também os outros estabelecimentos
     * ligados às mesmas pessoas; se a releitura falhar, marca dúvida na lista inteira e não afirma bloqueios ao tentar outro alvo sem rede.
     */
    fun desbloquear(item: ItemBloqueioDto): Job {
        val atual = _estado.value
        if (carregando || atual.desbloqueando != null || atual.atualizando || atual.bloqueandoDeNovo || atual.estado !is EstadoBloqueios.Conteudo) {
            return escopoDeTrabalho.launch { }
        }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(mensagemErro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        val chave = chaveDoBloqueio(item)
        _estado.update {
            it.copy(
                desbloqueando = chave,
                mensagemErro = null,
                desbloqueadoRecente = null,
                bloqueioDeNovoEmDuvida = false,
            )
        }
        return escopoDeTrabalho.launch {
            try {
                try {
                    pedido.enviar { desfazer(item.alvoTipo, item.alvoId) }
                } catch (erro: CancellationException) {
                    throw erro
                } catch (erro: Exception) {
                    val mensagem = pedido.avisoDeSessao(erro) ?: mensagemAoDesbloquear(erro)
                    _estado.update { it.copy(desbloqueando = null, mensagemErro = mensagem) }
                    return@launch
                }
                // O servidor aceitou desfazer: nenhum item da lista velha recebe confirmação de que continua bloqueado até nova lista chegar.
                duvidaDesdeLeitura = leitura
                var numero = 0
                try {
                    val (n, restantes) = lerListaComNumero()
                    numero = n
                    if (leituraAtual(n)) {
                        val aindaPresente = restantes.any { chaveDoBloqueio(it) == chave }
                        if (aindaPresente) {
                            duvidaDesdeLeitura = n
                        } else {
                            resolverDuvidaDaLista(n)
                        }
                        _estado.update { tela ->
                            tela.copy(
                                desbloqueando = null,
                                estado = estadoDe(restantes),
                                desbloqueadoRecente = item.takeIf { !aindaPresente && it.alvoTipo == TipoDeAlvo.ESTABELECIMENTO.chave },
                                bloqueioDeNovoEmDuvida = false,
                                mensagemErro = if (aindaPresente) TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO else null,
                            )
                        }
                    }
                } catch (erro: CancellationException) {
                    throw erro
                } catch (_: Exception) {
                    if (numero == 0 || leituraAtual(numero)) {
                        _estado.update {
                            it.copy(
                                desbloqueando = null,
                                desbloqueadoRecente = null,
                                bloqueioDeNovoEmDuvida = false,
                                mensagemErro = TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO,
                            )
                        }
                    }
                }
            } finally {
                _estado.update { if (it.desbloqueando == chave) it.copy(desbloqueando = null) else it }
            }
        }
    }

    /** T13 (profissional): bloqueia de novo o estabelecimento recém-desbloqueado e relê a lista no servidor. */
    fun bloquearDeNovo(mostrouRegra: Boolean = false): Job {
        val atual = _estado.value
        val item = atual.desbloqueadoRecente ?: return escopoDeTrabalho.launch { }
        val acaoBloquear = bloquearComRegra?.takeIf { mostrouRegra } ?: bloquear ?: return escopoDeTrabalho.launch { }
        if (carregando || atual.bloqueandoDeNovo || atual.desbloqueando != null || atual.atualizando) {
            return escopoDeTrabalho.launch { }
        }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(mensagemErro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        val chave = chaveDoBloqueio(item)
        _estado.update { it.copy(bloqueandoDeNovo = true, mensagemErro = null) }
        return escopoDeTrabalho.launch {
            try {
                try {
                    pedido.enviar { acaoBloquear(item.alvoTipo, item.alvoId) }
                } catch (erro: CancellationException) {
                    throw erro
                } catch (erro: Exception) {
                    val duvida = _estado.value.bloqueioDeNovoEmDuvida
                    val (mensagem, emDuvida) = pedido.avisoDeSessao(erro)?.let { it to duvida } ?: mensagemAoBloquear(erro, duvida)
                    _estado.update {
                        it.copy(
                            bloqueandoDeNovo = false,
                            bloqueioDeNovoEmDuvida = emDuvida,
                            mensagemErro = mensagem,
                        )
                    }
                    return@launch
                }
                var numero = 0
                try {
                    val (n, itens) = lerListaComNumero()
                    numero = n
                    if (leituraAtual(n)) {
                        resolverDuvidaDaLista(n)
                        val presente = itens.any { chaveDoBloqueio(it) == chave }
                        _estado.update {
                            it.copy(
                                bloqueandoDeNovo = false,
                                desbloqueadoRecente = if (presente) null else item,
                                bloqueioDeNovoEmDuvida = !presente,
                                estado = estadoDe(itens),
                                mensagemErro = if (presente) null else TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO,
                            )
                        }
                    }
                } catch (erro: CancellationException) {
                    throw erro
                } catch (_: Exception) {
                    if (numero == 0 || leituraAtual(numero)) {
                        _estado.update {
                            it.copy(
                                bloqueandoDeNovo = false,
                                bloqueioDeNovoEmDuvida = true,
                                mensagemErro = TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO,
                            )
                        }
                    }
                }
            } finally {
                _estado.update { if (it.bloqueandoDeNovo) it.copy(bloqueandoDeNovo = false) else it }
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
                it.bloqueioDeNovoEmDuvida -> it.copy(mensagemErro = TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO)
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
     * `desbloquear`: só diz que o bloqueio continua valendo quando nada saiu do aparelho e não há dúvida ativa na lista;
     * se o pedido foi enviado e a resposta ou a releitura se perdeu, guarda a dúvida da tela e orienta a atualizar a lista.
     * `403 conta_suspensa` e recusas claras 4xx sem dúvida seguem com o aviso próprio.
     */
    private fun mensagemAoDesbloquear(erro: Exception): String {
        val api = erro as? ErroDaApi
        val temDuvida = duvidaDesdeLeitura != null
        return when {
            api != null && ehContaSuspensa(api) -> TextosBloqueios.CONTA_SUSPENSA
            nadaFoiEnviado(erro, api) ->
                if (temDuvida) TextosBloqueios.DESBLOQUEIO_NAO_CONFIRMADO else TextosBloqueios.BLOQUEIO_CONTINUA
            !temDuvida && api != null && api.codigo in RECUSAS_CLARAS -> TextosBloqueios.ERRO_DESBLOQUEAR
            else -> {
                duvidaDesdeLeitura = leitura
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
     * `bloquearDeNovo`: nada enviado quando ainda não havia dúvida = texto de hoje (`ERRO_SEM_REDE` ou recusa clara);
     * se já havia dúvida ou o pedido foi enviado com perda de resposta/releitura = `BLOQUEIO_NAO_CONFIRMADO`.
     */
    private fun mensagemAoBloquear(erro: Exception, jaEstavaEmDuvida: Boolean): Pair<String, Boolean> {
        val api = erro as? ErroDaApi
        return when {
            api != null && ehContaSuspensa(api) -> TextosBloqueios.CONTA_SUSPENSA to jaEstavaEmDuvida
            nadaFoiEnviado(erro, api) ->
                if (jaEstavaEmDuvida) TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO to true else TextosSuporte.ERRO_SEM_REDE to false
            !jaEstavaEmDuvida && api?.codigo == CodigoErroAPI.NAO_ENCONTRADO -> TextosSuporte.INDISPONIVEL to false
            !jaEstavaEmDuvida && api != null && api.codigo in RECUSAS_CLARAS -> TextosSuporte.ERRO_GENERICO to false
            else -> TextosBloqueios.BLOQUEIO_NAO_CONFIRMADO to true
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
