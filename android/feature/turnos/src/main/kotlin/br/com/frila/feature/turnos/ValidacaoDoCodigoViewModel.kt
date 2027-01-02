package br.com.frila.feature.turnos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** `409 codigo_bloqueado`: `temporario` (espere) ou `encerrado` (vale a confirmação manual da casa). */
enum class BloqueioDoCodigo { TEMPORARIO, ENCERRADO }

/** O que a última tentativa de confirmar a presença pelo código deixou para a tela dizer. */
sealed interface ResultadoDaValidacao {
    data object Aguardando : ResultadoDaValidacao
    data object Enviando : ResultadoDaValidacao

    /** `422 fora_do_raio`: o servidor recusou sem contar tentativa. */
    data object ForaDoRaio : ResultadoDaValidacao

    /** Acima do raio: nada foi enviado, e a tentativa continua inteira. */
    data class ChegueMaisPerto(val distanciaMetros: Int) : ResultadoDaValidacao

    /** Sem localização (nada enviado, ou `422 sem_localizacao`): orienta a pedir a confirmação manual à casa. */
    data object SemLocalizacao : ResultadoDaValidacao

    /** Não são 6 dígitos: nada foi enviado. */
    data object FormatoInvalido : ResultadoDaValidacao

    /** Presença verificada pelo código (`tipo: codigo`). */
    data class Verificado(val registro: ResultadoRegistroDto) : ResultadoDaValidacao

    /** `409 checkin_ja_confirmado`: outra leitura ou a casa chegou antes. A presença vale. */
    data object JaVerificado : ResultadoDaValidacao

    /** `422 codigo_invalido`: um motivo só, que o app não decifra. Conta como tentativa. */
    data object Invalido : ResultadoDaValidacao

    data class Bloqueado(val bloqueio: BloqueioDoCodigo) : ResultadoDaValidacao

    /** O toque não valeu por causa da sessão: dá para tocar de novo. */
    data object SemSessao : ResultadoDaValidacao

    /** `403 sem_permissao` com `recurso_desligado`: a chave está desligada. */
    data object RecursoDesligado : ResultadoDaValidacao

    /** Sem resposta (rede ou prazo): não repete sozinho; a tentativa errada pode ter sido gravada. */
    data object RespostaPerdida : ResultadoDaValidacao

    data object Falhou : ResultadoDaValidacao
}

/**
 * O profissional digita o código da casa (`validar_codigo_checkin`, 0.2.68; paridade com
 * `ValidacaoDoCodigoViewModel.swift`). Só a distância sai do aparelho, nunca a coordenada, e o código nunca vai a log.
 *
 * - Fora do formato (6 dígitos) nada é lido nem enviado.
 * - Sem posição, ou acima de [RegraDePresenca.RAIO_DO_CODIGO_METROS], o código **não** é enviado e a tentativa
 *   não é gasta ("chegue mais perto" / "peça à casa").
 * - Nunca repete sozinho: se a resposta se perder, a tentativa errada já pode estar gravada, e repetir contaria outra
 *   e anteciparia o bloqueio (0.2.69). Um toque com outro em voo não envia nada.
 *
 * [validar] é `ServicoTurnos.validarCodigoCheckin`; [medirDistancia], a leitura no toque
 * (ex.: `MedidorDeDistancia::medir`); [aoPresencaVerificada] avisa a tela para reler o turno. Fiação: L1-7.
 */
class ValidacaoDoCodigoViewModel(
    private val turnoId: String,
    private val validar: suspend (turnoId: String, codigo: String, distanciaMetros: Int?) -> Result<ResultadoRegistroDto>,
    private val medirDistancia: suspend (lugar: LocalDoTurno?) -> Int? = { null },
    private val aoPresencaVerificada: (() -> Unit)? = null,
    escopo: CoroutineScope? = null,
    /** Um envio de código por turno, valendo para todos os cartões dele; `null` = cartão sozinho. */
    private val registros: RegistrosEmAndamento? = null,
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, o campo não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow<ResultadoDaValidacao>(ResultadoDaValidacao.Aguardando)
    val estado: StateFlow<ResultadoDaValidacao> = _estado.asStateFlow()

    private val dono = Any()
    private val _emOutroCartao = MutableStateFlow(outroEstaConferindo())
    /** Outro cartão do mesmo turno está conferindo o código. */
    val emOutroCartao: StateFlow<Boolean> = _emOutroCartao.asStateFlow()

    init {
        if (registros != null) {
            var versaoVista = versaoDoLocal()
            escopoDeTrabalho.launch {
                registros.turnos.collect {
                    _emOutroCartao.value = outroEstaConferindo()
                    if (versaoDoLocal() != versaoVista) {
                        versaoVista = versaoDoLocal()
                        limparAvisoDoTurno()
                    }
                }
            }
        }
    }

    /** O local que vale agora: a anotação da sessão, como veio, ou, sem ela, o do cartão. */
    private fun localAgora(daTela: LocalDoTurno?): LocalDoTurno? = registros?.doTurno(turnoId)?.local ?: daTela

    private fun versaoDoLocal(): Int = registros?.doTurno(turnoId)?.versaoDoLocal ?: 0

    /** Turno sem endereço. */
    private fun limparAvisoDoTurno() = _estado.update {
        when (it) {
            is ResultadoDaValidacao.ChegueMaisPerto, ResultadoDaValidacao.ForaDoRaio, ResultadoDaValidacao.SemLocalizacao ->
                ResultadoDaValidacao.Aguardando
            else -> it
        }
    }

    private fun outroEstaConferindo(): Boolean {
        val quem = registros?.doTurno(turnoId)?.emAndamento?.get(AcaoDePresenca.CODIGO)
        return quem != null && quem !== dono
    }

    fun validar(codigo: String, doCartao: LocalDoTurno? = null): Job {
        if (_estado.value == ResultadoDaValidacao.Enviando) return escopoDeTrabalho.launch { }
        if (!RegraDePresenca.formatoDoCodigoValido(codigo)) {
            _estado.value = ResultadoDaValidacao.FormatoInvalido
            return escopoDeTrabalho.launch { }
        }
        // Colhido no toque, antes de qualquer espera: o código sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.value = ResultadoDaValidacao.SemSessao
            return escopoDeTrabalho.launch { }
        }
        if (registros != null && !registros.pegar(turnoId, AcaoDePresenca.CODIGO, dono)) {
            // Confirmada noutro cartão: nada a enviar, e a tela relê o turno.
            if (registros.doTurno(turnoId).chegada?.etapa == Etapa.CONFIRMADA) {
                _estado.value = ResultadoDaValidacao.JaVerificado
                aoPresencaVerificada?.invoke()
            }
            return escopoDeTrabalho.launch { }
        }
        var iniciou = false
        _estado.update {
            iniciou = it != ResultadoDaValidacao.Enviando
            ResultadoDaValidacao.Enviando
        }
        if (!iniciou) return escopoDeTrabalho.launch { }
        val versao = versaoDoLocal()
        return escopoDeTrabalho.launch {
            val antes = localAgora(doCartao)
            if (antes?.semEndereco == true) {
                enviar(codigo, null, pedido, doCartao)
                return@launch
            }
            val distancia = try {
                medirDistancia(antes)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                null
            }
            if (versaoDoLocal() != versao) {
                _estado.value = ResultadoDaValidacao.Aguardando
                return@launch
            }
            when (val decisao = RegraDePresenca.decisaoDoEnvioDoCodigo(distancia)) {
                RegraDePresenca.DecisaoDoEnvioDoCodigo.SemLocalizacao -> _estado.value = ResultadoDaValidacao.SemLocalizacao
                is RegraDePresenca.DecisaoDoEnvioDoCodigo.ChegueMaisPerto ->
                    _estado.value = ResultadoDaValidacao.ChegueMaisPerto(decisao.distanciaMetros)
                RegraDePresenca.DecisaoDoEnvioDoCodigo.Liberado -> enviar(codigo, distancia, pedido, doCartao)
            }
        }.also { trabalho -> trabalho.invokeOnCompletion { registros?.soltar(turnoId, AcaoDePresenca.CODIGO, dono) } }
    }

    /** A presença que o código confirmou, para o cartão de presença dos outros cartões do turno. */
    private fun contarAosOutrosCartoes(registro: ResultadoRegistroDto) {
        if (registros == null || registro.verificacao != "verificado") return
        val hora = runCatching { instanteDoServidor(registro.registradoEm) }.getOrNull() ?: return
        // Como a lista do servidor diz de um turno confirmado pelo código.
        val tipo = mapearTipoVerificacaoCheckin(registro.verificacao, registro.tipo, checkinConfirmadoEm = registro.registradoEm)
        val comprovante = GeradorComprovanteCheckin.gerar(turnoId, hora, tipo)
        registros.chegou(turnoId, AcaoDePresenca.CODIGO, dono, ChegadaDoTurno.Registrada(comprovante, codigoLiberadoEm = null, pedidoEm = hora))
    }

    private suspend fun enviar(codigo: String, distanciaMetros: Int?, pedido: PedidoDaSessao, doCartao: LocalDoTurno?) {
        val resultado = try {
            pedido.enviar { validar(turnoId, codigo, distanciaMetros) }
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            // `validar` devolve Result, mas um lançamento escapa; sem isto o botão ficaria preso em "Conferindo o código…".
            Result.failure(erro)
        }
        if (resultado.exceptionOrNull()?.let(pedido::avisoDeSessao) != null) {
            _estado.value = ResultadoDaValidacao.SemSessao
            return
        }
        // O código aceito vale na sessão do toque.
        if (!pedido.aindaVale()) {
            _estado.value = ResultadoDaValidacao.Aguardando
            return
        }
        resultado
            .onSuccess { registro ->
                contarAosOutrosCartoes(registro)
                _estado.value = ResultadoDaValidacao.Verificado(registro)
                aoPresencaVerificada?.invoke()
            }
            .onFailure { erro ->
                var novo = resultadoPara(erro)
                // Turno sem endereço: a recusa de distância que chega depois vira a falha comum.
                val deDistancia = novo == ResultadoDaValidacao.ForaDoRaio || novo == ResultadoDaValidacao.SemLocalizacao
                if (deDistancia && localAgora(doCartao)?.semEndereco == true) novo = ResultadoDaValidacao.Falhou
                _estado.value = novo
                if (novo == ResultadoDaValidacao.JaVerificado) {
                    registros?.jaConfirmada(turnoId, dono)
                    aoPresencaVerificada?.invoke()
                }
            }
    }

    internal companion object {
        private const val TEMPORARIO = "temporario"

        fun resultadoPara(erro: Throwable): ResultadoDaValidacao {
            if (erro is SessaoMudou) return ResultadoDaValidacao.SemSessao
            val api = erro as? ErroDaApi ?: return ResultadoDaValidacao.RespostaPerdida
            val recursoDesligado = api.codigo == CodigoErroAPI.RECURSO_DESLIGADO ||
                (api.codigo == CodigoErroAPI.SEM_PERMISSAO && api.detalhesComoCodigo == CodigoErroAPI.RECURSO_DESLIGADO)
            return when {
                recursoDesligado -> ResultadoDaValidacao.RecursoDesligado
                api.codigo == CodigoErroAPI.FORA_DO_RAIO -> ResultadoDaValidacao.ForaDoRaio
                api.codigo == CodigoErroAPI.SEM_LOCALIZACAO -> ResultadoDaValidacao.SemLocalizacao
                api.codigo == CodigoErroAPI.CODIGO_INVALIDO -> ResultadoDaValidacao.Invalido
                // Sem `details` conhecido vale o mais restritivo, para o app não prometer tentativa que o servidor não dá.
                api.codigo == CodigoErroAPI.CODIGO_BLOQUEADO -> ResultadoDaValidacao.Bloqueado(
                    if (api.detalhes == TEMPORARIO) BloqueioDoCodigo.TEMPORARIO else BloqueioDoCodigo.ENCERRADO,
                )
                api.codigo == CodigoErroAPI.CHECKIN_JA_CONFIRMADO -> ResultadoDaValidacao.JaVerificado
                api.codigo == CodigoErroAPI.CAMPO_INVALIDO -> ResultadoDaValidacao.FormatoInvalido
                api.codigo == CodigoErroAPI.SEM_REDE -> ResultadoDaValidacao.RespostaPerdida
                else -> ResultadoDaValidacao.Falhou
            }
        }
    }
}
