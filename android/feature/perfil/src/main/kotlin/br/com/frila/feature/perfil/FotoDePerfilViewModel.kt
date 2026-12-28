package br.com.frila.feature.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.MidiaDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.OffsetDateTime

/** Em que ponto está o envio da foto de perfil. */
sealed interface EtapaDaFoto {
    data object Parada : EtapaDaFoto
    /** Foto recém-escolhida aguardando ajuste de corte 1:1 antes do preparo/envio (UdW2cdnZ). */
    data class AjustandoRecorte(val referencia: String) : EtapaDaFoto
    data object Preparando : EtapaDaFoto
    data object Enviando : EtapaDaFoto

    /** Sem rosto: a tela avisa e oferece "Enviar mesmo assim" ou "Escolher outra foto". */
    data object AvisoSemRosto : EtapaDaFoto
    data class Bloqueada(val motivo: MotivoDeBloqueioLocal) : EtapaDaFoto
    data class Enviada(val midia: MidiaDto) : EtapaDaFoto
    data class Falhou(val mensagem: String) : EtapaDaFoto
}

/**
 * O que `minhas_midias` diz da foto de perfil da conta (a mais recente que não foi removida), o pedido de nova análise (1dRm7FAH)
 * e a remoção da própria foto (UdW2cdnZ).
 */
data class SituacaoDaFoto(
    val midia: MidiaDto? = null,
    /** Chave `foto_de_perfil`: desligada, não permite enviar/trocar nem pedir nova análise, mas remover a própria foto continua liberado. */
    val recursoLigado: Boolean = true,
    /** Já se pediu a nova análise desta foto: o pedido vale uma vez, e o texto passa a dizer isso. */
    val novaAnaliseJaPedida: Boolean = false,
    val pedindoNovaAnalise: Boolean = false,
    val removendo: Boolean = false,
    /** A remoção remota teve sucesso, mas a cópia local no aparelho não pôde ser apagada (UdW2cdnZ). */
    val remocaoLocalPendente: Boolean = false,
    /** A falha do último pedido, em texto da tela. */
    val aviso: String? = null,
    /** `409 midia_indisponivel` com `details: expurgada`: o arquivo já foi apagado, a nova análise não existe mais e só resta enviar outra foto. */
    val arquivoExpurgado: Boolean = false,
) {
    /** Escolher, trocar ou tentar outra foto: só com o recurso ligado e sem remoção em andamento. */
    val podeEscolherFoto: Boolean
        get() = recursoLigado && !removendo

    /** Remover a própria foto vale mesmo com a chave `foto_de_perfil` desligada (paridade iOS). */
    val podeRemover: Boolean
        get() = midia != null && !removendo

    /** Repetir somente a limpeza da cópia local pendente, inclusive com a chave `foto_de_perfil` desligada (UdW2cdnZ). */
    val podeTentarLimpezaLocalNovamente: Boolean
        get() = remocaoLocalPendente && !removendo

    /** Uma vez por foto `recusada` ou `nao_publicada`, e só se o servidor ainda deixa (`pode_pedir_nova_analise`: o arquivo existe). */
    val podePedirNovaAnalise: Boolean
        get() = recursoLigado && midia != null && midia.estado in ESTADOS_DE_NOVA_ANALISE && midia.podePedirNovaAnalise &&
            !novaAnaliseJaPedida && !pedindoNovaAnalise && !removendo && !arquivoExpurgado

    private companion object {
        val ESTADOS_DE_NOVA_ANALISE = setOf("recusada", "nao_publicada")
    }
}

/**
 * Escolher a foto, ajustar o corte, preparar, conferir no aparelho, enviar, ver a situação (`aprovada`/`ocultada`/`recusada`/`nao_publicada`/`em_analise`),
 * pedir nova análise e remover a própria foto (L1-3b, 1dRm7FAH e UdW2cdnZ).
 */
class FotoDePerfilViewModel(
    private val prepararJpeg: suspend (String) -> ByteArray,
    private val enviar: suspend (jpeg: ByteArray, enviarMesmoAssim: Boolean) -> SaidaDoEnvioDaFoto,
    /** `ServicoMidia.minhasMidias`. */
    private val listarMidias: suspend () -> List<MidiaDto> = { emptyList() },
    /** `ServicoMidia.pedirNovaAnaliseMidia`. */
    private val pedirNovaAnaliseMidia: suspend (midiaId: String) -> MidiaDto = { throw IllegalStateException("não ligado") },
    /** `ServicoMidia.removerMidia` (UdW2cdnZ): apaga a própria foto mesmo com `foto_de_perfil` desligada. */
    private val removerMidia: suspend (midiaId: String) -> MidiaDto = { throw IllegalStateException("não ligado") },
    /** UdW2cdnZ / oAUGSAg3: apaga também eventual avatar local salvo em `filesDir` ao remover a foto; devolve `false` se a limpeza falhar. */
    private val aoRemoverFotoLocal: suspend () -> Boolean = { true },
    /** Preparo com recorte 1:1; quando omitido, delega para [prepararJpeg]. */
    private val prepararJpegComRecorte: (suspend (String, RecorteQuadradoDaFoto) -> ByteArray)? = null,
    recursoLigado: Boolean = true,
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope
    private val _situacao = MutableStateFlow(SituacaoDaFoto(recursoLigado = recursoLigado))
    val situacao: StateFlow<SituacaoDaFoto> = _situacao.asStateFlow()

    /**
     * Lê `minhas_midias` e fica com a foto de perfil mais recente da conta (sem a removida e sem a da casa). Se a leitura falha a tela
     * segue como sempre, sem foto: enviar continua possível.
     */
    fun carregar(): Job = escopoDeTrabalho.launch {
        val midias = try {
            listarMidias()
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            return@launch
        }
        _situacao.update { it.comMidia(fotoDaConta(midias)) }
    }

    /**
     * Pede a nova análise da foto `recusada` ou `nao_publicada` (uma vez; o 200 a leva a `em_analise`). Um pedido por vez. Falhando, mostra
     * o aviso e relê as mídias (o servidor pode ter mudado o estado), como o iOS.
     */
    fun pedirNovaAnalise(): Job {
        val anterior = _situacao.getAndUpdate { if (it.podePedirNovaAnalise && !ocupada()) it.copy(pedindoNovaAnalise = true, aviso = null) else it }
        val midia = anterior.midia
        if (midia == null || !anterior.podePedirNovaAnalise || ocupada()) return escopoDeTrabalho.launch { }
        return escopoDeTrabalho.launch {
            try {
                val nova = pedirNovaAnaliseMidia(midia.id)
                _situacao.update { it.copy(midia = if (nova.id == it.midia?.id) nova else it.midia, novaAnaliseJaPedida = true) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                // O arquivo apagado (`409 midia_indisponivel`, `details: expurgada`, contrato 0.2.54): não há o que reanalisar, só enviar outra foto.
                val expurgada = erro is ErroDaApi && erro.codigo == CodigoErroAPI.MIDIA_INDISPONIVEL && erro.detalhes == "expurgada"
                _situacao.update { it.copy(aviso = mensagemDaFalha(erro), arquivoExpurgado = expurgada) }
                val midias = try { listarMidias() } catch (cancelado: CancellationException) { throw cancelado } catch (_: Exception) { null }
                if (midias != null) _situacao.update { it.comMidia(fotoDaConta(midias)) }
            } finally {
                _situacao.update { it.copy(pedindoNovaAnalise = false) }
            }
        }
    }

    /**
     * Remove a foto atual via `ServicoMidia.removerMidia`, inclusive com a chave `foto_de_perfil` desligada (UdW2cdnZ).
     * Um pedido por vez; se falhar, mostra o aviso e mantém a foto atual.
     */
    fun remover(): Job {
        val ocupadoNoEnvio = ocupadaNoEnvio()
        val anterior = _situacao.getAndUpdate { if (it.podeRemover && !ocupadoNoEnvio) it.copy(removendo = true, aviso = null) else it }
        val midia = anterior.midia
        if (midia == null || !anterior.podeRemover || ocupadoNoEnvio) return escopoDeTrabalho.launch { }
        return escopoDeTrabalho.launch {
            try {
                removerMidia(midia.id)
                val limpezaLocalOk = try {
                    aoRemoverFotoLocal()
                } catch (cancelado: CancellationException) {
                    throw cancelado
                } catch (_: Exception) {
                    false
                }
                val midias = try { listarMidias() } catch (cancelado: CancellationException) { throw cancelado } catch (_: Exception) { null }
                val restante = if (midias != null) fotoDaConta(midias) else null
                _situacao.update {
                    it.copy(
                        midia = restante,
                        novaAnaliseJaPedida = false,
                        arquivoExpurgado = false,
                        remocaoLocalPendente = !limpezaLocalOk,
                        aviso = if (limpezaLocalOk) null else TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE,
                    )
                }
                jpegAtual = null
                descartarReferenciaTemporaria()
                _etapa.value = EtapaDaFoto.Parada
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                _situacao.update { it.copy(aviso = mensagemDaFalha(erro)) }
            } finally {
                _situacao.update { it.copy(removendo = false) }
            }
        }
    }

    /**
     * Repete somente a limpeza da cópia local no aparelho enquanto [SituacaoDaFoto.remocaoLocalPendente] estiver ativa,
     * inclusive com a chave `foto_de_perfil` desligada (UdW2cdnZ / oAUGSAg3).
     * Não reativa upload/troca e não repete [removerMidia].
     */
    fun tentarLimparFotoLocalNovamente(): Job {
        val ocupadoNoEnvio = ocupadaNoEnvio()
        val anterior = _situacao.getAndUpdate {
            if (it.podeTentarLimpezaLocalNovamente && !ocupadoNoEnvio) it.copy(removendo = true) else it
        }
        if (!anterior.podeTentarLimpezaLocalNovamente || ocupadoNoEnvio) return escopoDeTrabalho.launch { }
        return escopoDeTrabalho.launch {
            try {
                val limpezaLocalOk = try {
                    aoRemoverFotoLocal()
                } catch (cancelado: CancellationException) {
                    throw cancelado
                } catch (_: Exception) {
                    false
                }
                _situacao.update {
                    it.copy(
                        remocaoLocalPendente = !limpezaLocalOk,
                        aviso = if (limpezaLocalOk) null else TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE,
                    )
                }
            } finally {
                _situacao.update { it.copy(removendo = false) }
            }
        }
    }

    /** Atualiza se a chave `foto_de_perfil` está ligada (permite refletir mudanças de configuração sem recriar o ViewModel). */
    fun definirRecursoLigado(ligado: Boolean) {
        _situacao.update { it.copy(recursoLigado = ligado) }
        if (!ligado && _etapa.value is EtapaDaFoto.AjustandoRecorte) {
            descartarReferenciaTemporaria()
            _etapa.value = EtapaDaFoto.Parada
        }
    }

    /** Outra foto (outro id) começa sem o que valia para a anterior. */
    private fun SituacaoDaFoto.comMidia(nova: MidiaDto?): SituacaoDaFoto =
        copy(midia = nova, arquivoExpurgado = arquivoExpurgado && nova?.id == midia?.id)

    private fun fotoDaConta(midias: List<MidiaDto>): MidiaDto? = midias
        .filter { it.tipo == "foto_perfil" && it.estabelecimentoId == null && it.estado != "removida" }
        .maxByOrNull { instanteDaMidia(it.enviadaEm) }

    private fun instanteDaMidia(texto: String?): Instant =
        texto?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: Instant.MIN

    private val _etapa = MutableStateFlow<EtapaDaFoto>(EtapaDaFoto.Parada)
    val etapa: StateFlow<EtapaDaFoto> = _etapa.asStateFlow()

    /** O JPEG da última foto preparada: o "enviar mesmo assim" e o "tentar de novo" mandam o mesmo, sem escolher nem preparar de novo. */
    private var jpegAtual: ByteArray? = null

    /** Limpeza de arquivo temporário de câmera vinculado à referência em ajuste/preparo (fsidGZJ9 / privacidade). */
    private var aoEncerrarReferenciaAtual: (() -> Unit)? = null

    private fun descartarReferenciaTemporaria() {
        val acao = aoEncerrarReferenciaAtual
        aoEncerrarReferenciaAtual = null
        runCatching { acao?.invoke() }
    }

    override fun onCleared() {
        descartarReferenciaTemporaria()
        super.onCleared()
    }

    private fun ocupadaNoEnvio(): Boolean =
        _etapa.value == EtapaDaFoto.Preparando || _etapa.value == EtapaDaFoto.Enviando

    private fun ocupada(): Boolean = ocupadaNoEnvio() || _situacao.value.removendo

    /**
     * Abre a etapa de ajuste do corte 1:1 para a foto recém-escolhida (UdW2cdnZ / fsidGZJ9).
     * [aoEncerrarReferencia] (ex.: apagar JPEG temporário da câmera) é executado assim que o arquivo é consumido no preparo,
     * no cancelamento do recorte, ao desligar a chave ou ao encerrar o ViewModel.
     */
    fun selecionarParaRecorte(
        referencia: String,
        aoEncerrarReferencia: (() -> Unit)? = null,
    ) {
        if (ocupada()) {
            runCatching { aoEncerrarReferencia?.invoke() }
            return
        }
        if (!_situacao.value.recursoLigado) {
            runCatching { aoEncerrarReferencia?.invoke() }
            recusarUploadComRecursoDesligado()
            return
        }
        descartarReferenciaTemporaria()
        aoEncerrarReferenciaAtual = aoEncerrarReferencia
        jpegAtual = null
        _situacao.update { it.copy(aviso = null) }
        _etapa.value = EtapaDaFoto.AjustandoRecorte(referencia)
    }

    /** Confirma o recorte escolhido na tela "Ajustar a foto" e segue para preparo, conferência local e envio. */
    fun confirmarRecorte(recorte: RecorteQuadradoDaFoto) {
        val atual = _etapa.value as? EtapaDaFoto.AjustandoRecorte ?: return
        val limpeza = aoEncerrarReferenciaAtual
        aoEncerrarReferenciaAtual = null
        escolher(atual.referencia, recorte, aoConcluirPreparo = limpeza)
    }

    /** Cancela o ajuste de corte, apaga eventual temporário da câmera e volta para a situação atual da foto. */
    fun cancelarRecorte() {
        if (_etapa.value !is EtapaDaFoto.AjustandoRecorte) return
        descartarReferenciaTemporaria()
        _etapa.value = EtapaDaFoto.Parada
    }

    /** A foto escolhida (referência em texto, como a do seletor de fotos do sistema), com recorte 1:1 opcional. */
    fun escolher(
        referencia: String,
        recorte: RecorteQuadradoDaFoto = RecorteQuadradoDaFoto.CENTRALIZADO,
        aoConcluirPreparo: (() -> Unit)? = null,
    ) {
        if (ocupada()) {
            runCatching { aoConcluirPreparo?.invoke() }
            return
        }
        if (!_situacao.value.recursoLigado) {
            runCatching { aoConcluirPreparo?.invoke() }
            recusarUploadComRecursoDesligado()
            return
        }
        descartarReferenciaTemporaria()
        aoEncerrarReferenciaAtual = aoConcluirPreparo
        jpegAtual = null
        _etapa.value = EtapaDaFoto.Preparando
        escopoDeTrabalho.launch {
            val jpeg = try {
                prepararJpegComRecorte?.invoke(referencia, recorte) ?: prepararJpeg(referencia)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                _etapa.value = EtapaDaFoto.Falhou(TextosDaFotoDePerfil.ERRO_IMAGEM_INVALIDA)
                return@launch
            } finally {
                descartarReferenciaTemporaria()
            }
            jpegAtual = jpeg
            despachar(jpeg, enviarMesmoAssim = false)
        }
    }

    /** Só vale no aviso de "sem rosto": manda a mesma foto, sem escolher de novo (bloqueado se a chave foi desligada). */
    fun enviarMesmoAssim() {
        val jpeg = jpegAtual
        if (_etapa.value != EtapaDaFoto.AvisoSemRosto || jpeg == null) return
        if (!_situacao.value.recursoLigado) {
            recusarUploadComRecursoDesligado()
            return
        }
        _etapa.value = EtapaDaFoto.Enviando
        escopoDeTrabalho.launch { despachar(jpeg, enviarMesmoAssim = true) }
    }

    /** Só vale depois de uma falha: tenta de novo a mesma foto (bloqueado se a chave foi desligada). */
    fun tentarDeNovo() {
        if (_etapa.value !is EtapaDaFoto.Falhou) return
        if (!_situacao.value.recursoLigado) {
            recusarUploadComRecursoDesligado()
            return
        }
        val jpeg = jpegAtual
        if (jpeg == null) {
            _etapa.value = EtapaDaFoto.Parada
            return
        }
        _etapa.value = EtapaDaFoto.Enviando
        escopoDeTrabalho.launch { despachar(jpeg, enviarMesmoAssim = false) }
    }

    /** Descarta a foto e volta ao começo. */
    fun escolherOutra() {
        if (ocupada()) return
        jpegAtual = null
        descartarReferenciaTemporaria()
        _etapa.value = EtapaDaFoto.Parada
    }

    private fun recusarUploadComRecursoDesligado() {
        jpegAtual = null
        descartarReferenciaTemporaria()
        _situacao.update { it.copy(aviso = TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO) }
        _etapa.value = EtapaDaFoto.Parada
    }

    private suspend fun despachar(jpeg: ByteArray, enviarMesmoAssim: Boolean) {
        if (!_situacao.value.recursoLigado) {
            recusarUploadComRecursoDesligado()
            return
        }
        _etapa.value = EtapaDaFoto.Enviando
        _etapa.value = when (val saida = enviar(jpeg, enviarMesmoAssim)) {
            is SaidaDoEnvioDaFoto.Enviada -> EtapaDaFoto.Enviada(saida.midia)
            SaidaDoEnvioDaFoto.AvisoSemRosto -> EtapaDaFoto.AvisoSemRosto
            is SaidaDoEnvioDaFoto.Bloqueada -> EtapaDaFoto.Bloqueada(saida.motivo)
            is SaidaDoEnvioDaFoto.Falhou -> EtapaDaFoto.Falhou(mensagemDaFalha(saida.erro))
        }
    }

    companion object {
        /** O que a tela diz de um erro do envio (paridade com `TextosFotoDePerfil.aviso` do iOS). Nada do erro cru vai à tela nem a log. */
        fun mensagemDaFalha(erro: Throwable): String {
            if (erro !is ErroDaApi) return TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA
            val chave = "${erro.codigoOriginal} ${erro.detalhes.orEmpty()}".lowercase()
            return when {
                erro.codigo == CodigoErroAPI.SEM_REDE -> TextosDaFotoDePerfil.ERRO_SEM_REDE
                // O par do backend (`403 sem_permissao` + `details: recurso_desligado`): o mesmo details em outro code não vale.
                erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhesComoCodigo == CodigoErroAPI.RECURSO_DESLIGADO -> TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO
                erro.codigo == CodigoErroAPI.CONTA_SUSPENSA || "conta_suspensa" in chave -> TextosDaFotoDePerfil.ERRO_CONTA_SUSPENSA
                erro.codigo == CodigoErroAPI.MIDIA_INVALIDA -> TextosDaFotoDePerfil.ERRO_RECUSADA_PELO_SERVIDOR
                erro.codigo == CodigoErroAPI.MIDIA_INDISPONIVEL && erro.detalhes == "expurgada" -> TextosDaFotoDePerfil.ERRO_EXPURGADA
                else -> TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA
            }
        }
    }
}
