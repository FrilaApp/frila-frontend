package br.com.frila.feature.suporte

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.DenunciarDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ProtocoloDto
import br.com.frila.core.rede.foiRespostaPerdida
import java.time.LocalDate
import java.time.format.DateTimeFormatter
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

/**
 * O relato mínimo vale no contrato: `relato` com menos de 10 caracteres recebe `422 campo_invalido`. O servidor conta caracteres
 * (`char_length` depois de `btrim`), não unidades UTF-16: um emoji vale 1.
 */
const val RELATO_MINIMO_CARACTERES = 10

data class EstadoDenuncia(
    /** Nulo até a pessoa escolher: um motivo já marcado sairia errado de quem não reparou nele. */
    val motivo: MotivoDenuncia? = null,
    val relato: String = "",
    /** CD-RF12: a denúncia é sobre a foto de perfil que a tela mostrou (`midia_id`), não sobre o perfil. */
    val sobreAFoto: Boolean = false,
    val enviando: Boolean = false,
    val protocolo: ProtocoloDto? = null,
    val erroDenuncia: String? = null,
    val respostaPerdidaDenuncia: Boolean = false,
    val dialogoBloqueioAberto: Boolean = false,
    val bloqueando: Boolean = false,
    val bloqueado: Boolean = false,
    val erroBloqueio: String? = null,
    val respostaPerdidaBloqueio: Boolean = false,
) {
    val relatoValido: Boolean get() = relato.trim().let { it.codePointCount(0, it.length) } >= RELATO_MINIMO_CARACTERES
    val podeEnviar: Boolean get() = motivo != null && relatoValido && !enviando && protocolo == null
}

/**
 * Denúncia e bloqueio de outra parte (RF26, UC17). O par [alvoTipo] + [alvoId] é o `id` do
 * `PerfilPublico` como chegou à tela, nunca o id de conta (RN10). [turnoId] e [chamadaId] são
 * opcionais e só associam a denúncia a um turno ou a uma chamada direta (contrato 0.2.71: a
 * chamada precisa envolver as duas partes, senão `422 campo_invalido` com `details: chamada_id`).
 *
 * [fotoId] é o `foto_id` do perfil, quando o servidor mandou a foto: só então a tela oferece denunciar a foto, e o
 * `midia_id` só vai no corpo com essa opção ligada (como o iOS, `SegurancaViewModel`).
 *
 * A `chave` de idempotência é gerada uma vez por conteúdo: repetir o envio depois de perder a
 * resposta reutiliza a chave e não abre uma segunda ocorrência; editar motivo, relato ou a opção da
 * foto inicia outra denúncia, e uma chave nunca serve a dois corpos diferentes.
 *
 * `escopo`: mesma razão do `PerfilViewModel` (teste injeta um escopo próprio).
 */
class DenunciaViewModel(
    val alvoTipo: TipoDeAlvo,
    private val alvoId: String,
    private val denunciar: suspend (DenunciarDto) -> ProtocoloDto,
    private val bloquear: suspend (alvoTipo: String, alvoId: String) -> BloqueioDto,
    private val turnoId: String? = null,
    private val chamadaId: String? = null,
    private val fotoId: String? = null,
    private val gerarChave: () -> String = { UUID.randomUUID().toString() },
    /** O que a sessão já bloqueou (I1PonzKJ): a tela abre sabendo se este alvo já foi bloqueado. `null` ignora (testes antigos). */
    private val bloqueios: BloqueiosDaSessao? = null,
    escopo: CoroutineScope? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoDenuncia(bloqueado = bloqueios?.contem(alvoTipo, alvoId) == true))
    val estado: StateFlow<EstadoDenuncia> = _estado.asStateFlow()

    /** Corpo e chave do último envio; a chave só é reaproveitada se o corpo for o mesmo. */
    private var tentativa: DenunciarDto? = null

    val associadaAoTurno: Boolean get() = turnoId != null
    val associadaAChamada: Boolean get() = chamadaId != null

    /** Só há foto para denunciar quando o perfil a trouxe. */
    val podeDenunciarFoto: Boolean get() = fotoId != null

    fun escolherMotivo(motivo: MotivoDenuncia) {
        _estado.update {
            if (it.enviando || it.protocolo != null) it else it.copy(motivo = motivo, erroDenuncia = null, respostaPerdidaDenuncia = false)
        }
    }

    fun marcarSobreAFoto(sobreAFoto: Boolean) {
        _estado.update {
            if (it.enviando || it.protocolo != null || fotoId == null) it else it.copy(sobreAFoto = sobreAFoto, erroDenuncia = null, respostaPerdidaDenuncia = false)
        }
    }

    fun editarRelato(relato: String) {
        _estado.update {
            if (it.enviando || it.protocolo != null) it else it.copy(relato = relato, erroDenuncia = null, respostaPerdidaDenuncia = false)
        }
    }

    fun enviarDenuncia(): Job {
        val atual = _estado.value
        if (atual.enviando || atual.protocolo != null) return escopoDeTrabalho.launch { }
        if (atual.motivo == null) {
            _estado.update { it.copy(erroDenuncia = TextosSuporte.MOTIVO_OBRIGATORIO, respostaPerdidaDenuncia = false) }
            return escopoDeTrabalho.launch { }
        }
        if (!atual.relatoValido) {
            _estado.update { it.copy(erroDenuncia = TextosSuporte.RELATO_MINIMO, respostaPerdidaDenuncia = false) }
            return escopoDeTrabalho.launch { }
        }
        val corpo = corpoDe(atual, atual.motivo)
        _estado.update { it.copy(enviando = true, erroDenuncia = null, respostaPerdidaDenuncia = false) }
        return escopoDeTrabalho.launch {
            try {
                val protocolo = denunciar(corpo)
                _estado.update { it.copy(enviando = false, protocolo = protocolo) }
            } catch (_: TimeoutCancellationException) {
                _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, erroDenuncia = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, erroDenuncia = null) }
                } else {
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = false, erroDenuncia = mensagemDeErro(erro)) }
                }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, erroDenuncia = null) }
                } else {
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = false, erroDenuncia = TextosSuporte.ERRO_SEM_REDE) }
                }
            }
        }
    }

    private fun corpoDe(atual: EstadoDenuncia, motivo: MotivoDenuncia): DenunciarDto {
        val relato = atual.relato.trim()
        val midiaId = if (atual.sobreAFoto) fotoId else null
        val anterior = tentativa
        val mesmoCorpo = anterior != null && anterior.motivo == motivo.chave && anterior.relato == relato &&
            anterior.midiaId == midiaId
        val chave = if (anterior != null && mesmoCorpo) {
            anterior.chave
        } else {
            gerarChave()
        }
        return DenunciarDto(
            alvoTipo = alvoTipo.chave,
            alvoId = alvoId,
            turnoId = turnoId,
            motivo = motivo.chave,
            relato = relato,
            chave = chave,
            chamadaId = chamadaId,
            midiaId = midiaId,
        ).also { tentativa = it }
    }

    fun abrirDialogoBloqueio() {
        _estado.update {
            if (it.bloqueado || it.bloqueando) it else it.copy(dialogoBloqueioAberto = true, erroBloqueio = null, respostaPerdidaBloqueio = false)
        }
    }

    fun cancelarBloqueio() {
        _estado.update { it.copy(dialogoBloqueioAberto = false) }
    }

    /** Idempotente no servidor; aqui, sem segundo pedido se já bloqueou ou se há um em curso. */
    fun confirmarBloqueio(): Job {
        val atual = _estado.value
        if (atual.bloqueado || atual.bloqueando) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(dialogoBloqueioAberto = false, bloqueando = true, erroBloqueio = null, respostaPerdidaBloqueio = false) }
        return escopoDeTrabalho.launch {
            try {
                bloquear(alvoTipo.chave, alvoId)
                _estado.update { it.copy(bloqueando = false, bloqueado = true) }
            } catch (_: TimeoutCancellationException) {
                _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = false, erroBloqueio = mensagemDeErro(erro)) }
                }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = false, erroBloqueio = TextosSuporte.ERRO_SEM_REDE) }
                }
            }
        }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.SEM_REDE -> TextosSuporte.ERRO_SEM_REDE
        CodigoErroAPI.CAMPO_OBRIGATORIO, CodigoErroAPI.CAMPO_INVALIDO ->
            if (erro.detalhes == "relato") TextosSuporte.RELATO_MINIMO else TextosSuporte.ERRO_DADOS
        CodigoErroAPI.NAO_ENCONTRADO -> TextosSuporte.INDISPONIVEL
        else -> TextosSuporte.ERRO_GENERICO
    }
}

/** Protocolo curto (contrato `Protocolo`): 8 primeiros hexadecimais de `ocorrencia_id`, sem hifens, em maiúsculas. */
val ProtocoloDto.protocoloCurto: String
    get() = ocorrenciaId.replace("-", "").take(8).uppercase()

/** `prazo_resposta_ate` chega como data (`2026-11-17`); mostra `17/11/2026` e cai no texto cru se vier outro formato. */
fun formatarPrazo(prazo: String): String =
    runCatching { LocalDate.parse(prazo.take(10)).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }
        .getOrDefault(prazo)
