package br.com.frila.feature.turnos

import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.GeradorComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TipoAcaoPendente
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Check-in presencial de um turno (RF13/RN06/RN22, UC05). A localização é lida **só no toque**
 * (nunca em segundo plano) e só a distância calculada no aparelho é enviada ao backend — a
 * coordenada em si nunca sai do app (RN22, minimização LGPD).
 *
 * RN06, com a chave `checkin_por_codigo` desligada: a até 200 m, o backend confirma o check-in
 * `geolocalizado`/`verificado` na hora. Com a chave ligada (global, contrato 0.2.78), o toque nunca
 * verifica sozinho pelo GPS: fica `manual`, com a presença `pendente`, e a confirmação vem pelo
 * código (`fazer_checkin` no `iOS/Contrato/openapi.yaml`). Sem localização (sem permissão, GPS
 * impreciso, sem sinal) ou acima de 200 m, também vira `manual` pendente até o contratante
 * confirmar. Nunca é tratado como erro: o profissional sempre consegue registrar o toque.
 *
 * `coordenadaDaVaga` é o ponto da vaga (`VagaResumo.ponto`, que `/rpc/meus_turnos` traz para o
 * turno confirmado), repassado pela navegação desde o C0-7. Se vier nulo, o check-in segue o
 * caminho "sem localização": `distancia_m` nulo, check-in manual pendente.
 *
 * A6.2: sem rede (`SEM_REDE`), o toque vai para a [FilaDeAcoes] com o instante do toque e a distância medida, e o estado
 * vira `NA_FILA`; o `SincronizadorDeAcoes` envia quando a rede voltar. Um segundo toque no mesmo registro não enfileira de
 * novo, nem um segundo toque com o primeiro em voo. A tela reabre ou a fila muda: o estado é relido da fila (enviado, ainda
 * na fila ou recusado de vez).
 *
 * `escopo`: ver nota em `br.com.frila.feature.entrada.entrada.EntradaViewModel` sobre por que
 * testes injetam um escopo próprio em vez de depender de `viewModelScope`/`Dispatchers.Main`.
 */
class CheckinViewModel(
    private val turnoId: String,
    private val coordenadaDaVaga: Coordenada?,
    private val servicoTurnos: ServicoTurnos,
    private val provedorDeLocalizacao: ProvedorDeLocalizacao,
    private val instanteAtual: () -> Instant = Instant::now,
    escopo: CoroutineScope? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    private val filaDeAcoes: FilaDeAcoes? = null,
    /** A conta dona do toque (o `sub` da sessão); sem ela nada é enfileirado. */
    private val contaAtual: () -> String? = { null },
    /** Pede uma passada do reenvio: o check-out guardado atrás de um check-in com rede não espera a rede cair e voltar. */
    private val pedirReenvio: () -> Unit = {},
    /** Onde fica o código liberado deste turno: a tela criada de novo, ou o app reaberto, continua sabendo. */
    private val marcas: MarcasDaConta? = null,
    /** Um registro de cada tipo por turno, valendo para todos os cartões dele; `null` = cartão sozinho. */
    private val registros: RegistrosEmAndamento? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoCheckin(codigoLiberadoEm = marcas?.codigoLiberadoEm(turnoId)))
    val estado: StateFlow<EstadoCheckin> = _estado.asStateFlow()

    /** C0-7: o pedido de permissão do sistema já foi respondido; depois dele, sem permissão, vem o diálogo das Configurações. */
    private var permissaoJaPedida = false
    /** Quem pediu a permissão foi "Registrar a chegada de novo": a resposta volta para ele, não para o check-in. */
    private var permissaoParaANovaChegada = false
    private var checkinConcluidoEmitido = false
    private var enfileiramentoEmitido = false

    init {
        if (filaDeAcoes != null) {
            reconciliarComAFila()
            escopoDeTrabalho.launch { filaDeAcoes.versao.collect { reconciliarComAFila() } }
        }
    }

    /**
     * RN06/RN22: antes de tocar no GPS, confere permissão e se a localização do sistema está
     * ativa. Sem permissão, o 1º toque pede ao sistema ([EstadoCheckin.pedirPermissao]); só depois da
     * recusa aparece o diálogo defensivo que leva às Configurações. GPS desligado ou leitura imprecisa
     * também viram diálogo (nunca a API direto): o profissional decide entre resolver a pendência,
     * tentar de novo ou seguir no modo manual pela ação [prosseguirCheckinManual].
     */
    fun fazerCheckin(): Job {
        if (!comecarRegistro()) return escopoDeTrabalho.launch { }
        registrarEvento(EventoDeTelemetria.CHECKIN_TENTADO, null, turnoId)
        reconhecerRecusas(TipoAcaoPendente.CHECKIN)
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            if (!provedorDeLocalizacao.temPermissaoDeLocalizacao()) {
                _estado.update {
                    if (permissaoJaPedida) {
                        it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.PERMISSAO_NEGADA)
                    } else {
                        it.copy(status = StatusCheckin.OCIOSO, explicarLocalizacao = true)
                    }
                }
                return@launch
            }
            if (!provedorDeLocalizacao.isGpsAtivado()) {
                _estado.update {
                    it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.GPS_DESLIGADO)
                }
                return@launch
            }

            try {
                val leitura = provedorDeLocalizacao.lerParaCheckin()
                // PPauT5Ll: GPS sem resposta não vira manual sozinho; pergunta antes (como `.semGPS(.semSinal)` no iOS).
                if (leitura == null) {
                    _estado.update {
                        it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.SEM_SINAL)
                    }
                    return@launch
                }
                // Leitura com erro acima de 100 m não prova presença. Como no iOS (`.semGPS(.imprecisa)`),
                // a tela diz o motivo e nada sai até a pessoa escolher tentar de novo ou o check-in manual.
                if (leitura.precisaoMetros > PRECISAO_MAXIMA_METROS) {
                    _estado.update {
                        it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.LEITURA_IMPRECISA)
                    }
                    return@launch
                }
                val coordenadaAtual = leitura.coordenada
                val distanciaMetros = calcularDistanciaMetros(coordenadaAtual, coordenadaDaVaga)
                // Como no iOS (`.semGPS(.longe)`): longe do endereço a presença não confirma. A tela diz a distância, e nada sai
                // até a pessoa escolher tentar de novo ou o check-in manual.
                if (distanciaMetros != null && distanciaMetros > LIMITE_METROS) {
                    _estado.update {
                        it.copy(
                            status = StatusCheckin.OCIOSO,
                            dialogoDefensivo = DialogoDefensivoLocalizacao.LONGE_DO_LOCAL,
                            distanciaLonge = distanciaMetros,
                        )
                    }
                    return@launch
                }
                registrarCheckin(distanciaMetros, toque)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                falhaDoRegistro(erro)
            }
        }
    }

    /**
     * L1-4 / PPauT5Ll: check-out (RF13/RN11/RN22). Lê a localização só no toque e manda só a distância.
     * Sem permissão, GPS desligado, sem sinal ou leitura imprecisa (quando há coordenada da vaga para medir),
     * diz o motivo e pergunta antes ([EstadoCheckin.dialogoDefensivoCheckout]) entre tentar de novo ou confirmar
     * saída sem localização ([prosseguirCheckoutSemLocalizacao]), sem mexer no estado do check-in.
     * Um toque com outro em voo, ou depois de feito, não envia nada.
     */
    fun fazerCheckout(): Job {
        if (!comecarCheckout()) return escopoDeTrabalho.launch { }
        reconhecerRecusas(TipoAcaoPendente.CHECKOUT)
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            if (coordenadaDaVaga != null) {
                val leitura = try {
                    if (!provedorDeLocalizacao.temPermissaoDeLocalizacao()) {
                        _estado.update {
                            it.copy(checkout = StatusCheckout.OCIOSO, dialogoDefensivoCheckout = DialogoDefensivoLocalizacao.PERMISSAO_NEGADA)
                        }
                        return@launch
                    }
                    if (!provedorDeLocalizacao.isGpsAtivado()) {
                        _estado.update {
                            it.copy(checkout = StatusCheckout.OCIOSO, dialogoDefensivoCheckout = DialogoDefensivoLocalizacao.GPS_DESLIGADO)
                        }
                        return@launch
                    }
                    provedorDeLocalizacao.lerParaCheckin()
                } catch (erro: CancellationException) {
                    throw erro
                } catch (_: Exception) {
                    null
                }
                if (leitura == null) {
                    _estado.update {
                        it.copy(checkout = StatusCheckout.OCIOSO, dialogoDefensivoCheckout = DialogoDefensivoLocalizacao.SEM_SINAL)
                    }
                    return@launch
                }
                if (leitura.precisaoMetros > PRECISAO_MAXIMA_METROS) {
                    _estado.update {
                        it.copy(checkout = StatusCheckout.OCIOSO, dialogoDefensivoCheckout = DialogoDefensivoLocalizacao.LEITURA_IMPRECISA)
                    }
                    return@launch
                }
                registrarCheckout(calcularDistanciaMetros(leitura.coordenada, coordenadaDaVaga), toque)
            } else {
                registrarCheckout(distanciaMetros = null, toque = toque)
            }
        }
    }

    /** PPauT5Ll: a pessoa confirmou registrar a saída sem localização depois do aviso. */
    fun prosseguirCheckoutSemLocalizacao(): Job {
        if (!comecarCheckout()) return escopoDeTrabalho.launch { }
        reconhecerRecusas(TipoAcaoPendente.CHECKOUT)
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            registrarCheckout(distanciaMetros = null, toque = toque)
        }
    }

    /** Fecha o diálogo defensivo do check-out sem registrar nada. */
    fun dispensarDialogoDefensivoCheckout() {
        _estado.update { it.copy(dialogoDefensivoCheckout = null, checkout = StatusCheckout.OCIOSO) }
    }

    private fun comecarCheckout(): Boolean {
        var iniciou = false
        _estado.update {
            iniciou = it.checkout != StatusCheckout.REGISTRANDO && it.checkout != StatusCheckout.FEITO &&
                it.checkout != StatusCheckout.NA_FILA
            if (iniciou) {
                it.copy(
                    checkout = StatusCheckout.REGISTRANDO,
                    mensagemErroCheckout = null,
                    avisoCheckout = null,
                    dialogoDefensivoCheckout = null,
                )
            } else {
                it
            }
        }
        return iniciou
    }

    private suspend fun registrarCheckout(distanciaMetros: Int?, toque: Instant) {
        try {
            if (checkinDestaContaNaFila() && guardarCheckoutNaFila(distanciaMetros, toque, pedirEnvio = true)) return
            servicoTurnos.fazerCheckout(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = toque.toString())
            registrarEvento(EventoDeTelemetria.CHECKOUT_CONCLUIDO, null, turnoId)
            _estado.update { it.copy(checkout = StatusCheckout.FEITO, checkoutEm = toque, mensagemErroCheckout = null) }
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            val codigo = (erro as? ErroDaApi)?.codigo
            val atrasDoCheckin = codigo == CodigoErroAPI.CHECKIN_PENDENTE && checkinDestaContaNaFila()
            if ((codigo == CodigoErroAPI.SEM_REDE || atrasDoCheckin) &&
                guardarCheckoutNaFila(distanciaMetros, toque, pedirEnvio = atrasDoCheckin)
            ) return
            // Também a resposta que não é JSON: sem isto o botão ficaria preso em "Registrando…" (R2 da A-001).
            _estado.update { it.copy(checkout = StatusCheckout.ERRO, mensagemErroCheckout = mensagemDeErroDoCheckout(erro)) }
        }
    }

    private fun checkinDestaContaNaFila(): Boolean {
        val fila = filaDeAcoes ?: return false
        val conta = contaAtual() ?: return false
        return try {
            fila.pendentes().any { it.tipo == TipoAcaoPendente.CHECKIN && it.turnoId == turnoId && it.contaId == conta }
        } catch (_: IOException) {
            false
        }
    }

    /** `false` se não deu para guardar (sem fila, sem conta, disco): aí segue o caminho de antes. */
    private fun guardarCheckoutNaFila(distanciaMetros: Int?, toque: Instant, pedirEnvio: Boolean): Boolean {
        val registro = guardarNaFila(TipoAcaoPendente.CHECKOUT, distanciaMetros, toque) ?: return false
        _estado.update { it.copy(checkout = StatusCheckout.NA_FILA, checkoutNaFila = registro, mensagemErroCheckout = null) }
        // O reenvio pode ter levado a ação entre guardar e mostrar: relê para não ficar preso em "na fila".
        reconciliarComAFila()
        if (pedirEnvio) pedirReenvio()
        return true
    }

    private fun mensagemDeErroDoCheckout(erro: Exception): String = when ((erro as? ErroDaApi)?.codigo) {
        CodigoErroAPI.CHECKIN_PENDENTE -> TextosCheckoutECodigo.CHECKOUT_SEM_CHECKIN
        CodigoErroAPI.FORA_DA_JANELA ->
            if ((erro as ErroDaApi).detalhes == "antes_do_inicio") {
                TextosCheckoutECodigo.CHECKOUT_ANTES_DO_INICIO
            } else {
                TextosCheckoutECodigo.CHECKOUT_FORA_DA_JANELA
            }
        CodigoErroAPI.REGISTRO_NO_FUTURO -> TextosCheckoutECodigo.CHECKOUT_HORARIO_ERRADO
        CodigoErroAPI.NAO_ENCONTRADO -> TextosCheckoutECodigo.CHECKOUT_NAO_ENCONTRADO
        CodigoErroAPI.SEM_REDE -> TextosCheckoutECodigo.CHECKOUT_SEM_REDE
        CodigoErroAPI.NAO_AUTENTICADO -> TextosCheckoutECodigo.SESSAO_EXPIRADA
        CodigoErroAPI.SEM_PERMISSAO -> TextosCheckoutECodigo.SEM_PERMISSAO
        else -> TextosCheckoutECodigo.CHECKOUT_ERRO_PADRAO
    }

    /** A pessoa leu a explicação prévia e escolheu continuar: agora a tela abre o pedido do sistema. */
    fun confirmarExplicacaoDeLocalizacao() {
        _estado.update { it.copy(explicarLocalizacao = false, pedirPermissao = true) }
    }

    /** A pessoa fechou a explicação prévia sem pedir permissão ao sistema. */
    fun dispensarExplicacaoDeLocalizacao() {
        permissaoParaANovaChegada = false
        _estado.update { it.copy(explicarLocalizacao = false) }
    }

    /** A tela abriu o pedido de permissão do sistema: não abre de novo a cada recomposição. */
    fun pedidoDePermissaoAberto() {
        _estado.update { it.copy(pedirPermissao = false) }
    }

    /**
     * Resposta do pedido de permissão do sistema. Concedida, o check-in segue pelo GPS; recusada, aparece
     * o diálogo que leva às Configurações (e o próximo toque já vai direto a ele).
     */
    fun respostaDaPermissao(concedida: Boolean): Job {
        permissaoJaPedida = true
        _estado.update { it.copy(pedirPermissao = false) }
        if (permissaoParaANovaChegada) {
            permissaoParaANovaChegada = false
            return registrarChegadaDeNovo()
        }
        if (concedida) return fazerCheckin()
        _estado.update { it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.PERMISSAO_NEGADA) }
        return escopoDeTrabalho.launch { }
    }

    /**
     * Ação do diálogo defensivo: o profissional opta por seguir sem GPS. Pula a leitura de
     * coordenada e envia `distancia_m` nulo direto — o backend degrada para `manual`/`pendente`
     * (RN06), igual ao caminho de falha silenciosa de [obterCoordenadaAtual].
     */
    fun prosseguirCheckinManual(): Job {
        if (!comecarRegistro()) return escopoDeTrabalho.launch { }
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            try {
                registrarCheckin(distanciaMetros = null, toque = toque)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                falhaDoRegistro(erro)
            }
        }
    }

    fun codigoDaCasaLiberado(): Boolean = _estado.value.codigoLiberado(instanteAtual())

    /** O servidor recusa a chegada recebida depois do fim previsto. Sem o fim, ele decide. */
    fun podeRegistrarChegadaDeNovo(fim: Instant?): Boolean = fim == null || !instanteAtual().isAfter(fim)

    /**
     * Com o check-in pendente e o código da casa ligado, refaz a proximidade: quem tocou longe, ou há mais de 15 minutos, não
     * deixa a casa gerar o código (iOS `podeRenovarChegada`; web #1498 e #1500). O servidor troca a distância guardada pela
     * nova; por isso só sai uma leitura no raio do código. Sem posição ou de longe nada é enviado, e a chegada que já valia
     * continua valendo. Também não vai para a fila: chegaria depois, quando a pessoa pode nem estar mais no local.
     */
    fun registrarChegadaDeNovo(): Job {
        var comecou = false
        _estado.update {
            comecou = !it.registrandoDeNovo && it.status != StatusCheckin.REGISTRANDO && it.status != StatusCheckin.NA_FILA
            if (comecou) it.copy(registrandoDeNovo = true, avisoDaNovaChegada = null) else it
        }
        if (!comecou) return escopoDeTrabalho.launch { }
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            if (!provedorDeLocalizacao.temPermissaoDeLocalizacao() && !permissaoJaPedida) {
                permissaoParaANovaChegada = true
                _estado.update { it.copy(registrandoDeNovo = false, explicarLocalizacao = true) }
                return@launch
            }
            try {
                val distancia = MedidorDeDistancia(provedorDeLocalizacao, coordenadaDaVaga).medir()
                when (val decisao = RegraDePresenca.decisaoDoEnvioDoCodigo(distancia)) {
                    RegraDePresenca.DecisaoDoEnvioDoCodigo.SemLocalizacao -> avisarNovaChegada(TextosCheckin.NOVA_CHEGADA_SEM_LOCALIZACAO)
                    is RegraDePresenca.DecisaoDoEnvioDoCodigo.ChegueMaisPerto ->
                        avisarNovaChegada(TextosCheckin.NOVA_CHEGADA_LONGE.format(metrosPorExtenso(decisao.distanciaMetros)))
                    RegraDePresenca.DecisaoDoEnvioDoCodigo.Liberado -> enviarNovaChegada(checkNotNull(distancia), toque)
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                avisarNovaChegada((erro as? ErroDaApi)?.let(::mensagemDeErro) ?: MENSAGEM_ERRO_CHECKIN)
            }
        }
    }

    private suspend fun enviarNovaChegada(distanciaMetros: Int, toque: Instant) {
        val resultado = servicoTurnos.fazerCheckin(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = toque.toString())
        val tipo = mapearTipoVerificacaoCheckin(verificacao = resultado.verificacao, checkinTipo = resultado.tipo)
        val liberado = resultado.codigoDisponivel == true
        val liberadoEm = guardarCodigoLiberado(liberado)
        // O servidor mantém a hora da primeira chegada: é a que vale no comprovante.
        val hora = runCatching { instanteDoServidor(resultado.registradoEm) }.getOrDefault(toque)
        _estado.update {
            it.copy(
                status = statusDoCheckin(tipo),
                comprovante = GeradorComprovanteCheckin.gerar(turnoId, hora, tipo),
                registrandoDeNovo = false,
                codigoLiberadoEm = liberadoEm,
                avisoDaNovaChegada = AvisoDaNovaChegada(
                    if (resultado.codigoExigido == true && !liberado) TextosCheckin.NOVA_CHEGADA_SEM_CODIGO else TextosCheckin.NOVA_CHEGADA_REGISTRADA,
                    ehErro = false,
                ),
            )
        }
    }

    private fun avisarNovaChegada(texto: String) {
        _estado.update { it.copy(registrandoDeNovo = false, avisoDaNovaChegada = AvisoDaNovaChegada(texto, ehErro = true)) }
    }

    /**
     * Passa a `REGISTRANDO` e devolve `true`, ou devolve `false` sem mudar nada se o toque já está na fila ou com outro em
     * voo: um toque duplo mandaria dois `fazer_checkin`. A conferência e a troca vão no mesmo `update`, como no [fazerCheckout].
     */
    private fun comecarRegistro(): Boolean {
        var comecou = false
        _estado.update {
            comecou = it.status != StatusCheckin.NA_FILA && it.status != StatusCheckin.REGISTRANDO
            if (comecou) {
                it.copy(status = StatusCheckin.REGISTRANDO, mensagemErro = null, dialogoDefensivo = null, avisoCheckin = null)
            } else {
                it
            }
        }
        return comecou
    }

    /** `onDismissRequest` do diálogo defensivo: fecha sem registrar nada. */
    fun dispensarDialogoDefensivo() {
        _estado.update { it.copy(dialogoDefensivo = null, status = StatusCheckin.OCIOSO) }
    }

    private suspend fun registrarCheckin(distanciaMetros: Int?, toque: Instant) {
        val agora = toque

        val resultado = try {
            servicoTurnos.fazerCheckin(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = agora.toString())
        } catch (erro: ErroDaApi) {
            if (erro.codigo == CodigoErroAPI.SEM_REDE) {
                guardarNaFila(TipoAcaoPendente.CHECKIN, distanciaMetros, agora)?.let { registro ->
                    _estado.update { it.copy(status = StatusCheckin.NA_FILA, checkinNaFila = registro, mensagemErro = null) }
                    return
                }
            }
            throw erro
        }

        if (!checkinConcluidoEmitido) {
            checkinConcluidoEmitido = true
            registrarEvento(EventoDeTelemetria.CHECKIN_CONCLUIDO, null, turnoId)
        }
        val tipoVerificacao = mapearTipoVerificacaoCheckin(
            verificacao = resultado.verificacao,
            checkinTipo = resultado.tipo,
        )

        val comprovante = GeradorComprovanteCheckin.gerar(
            turnoId = turnoId,
            registradoEm = agora,
            tipoVerificacao = tipoVerificacao,
        )

        val liberadoEm = guardarCodigoLiberado(resultado.codigoDisponivel == true)
        _estado.update {
            it.copy(
                status = statusDoCheckin(tipoVerificacao), comprovante = comprovante, checkinNaFila = null,
                codigoLiberadoEm = liberadoEm,
            )
        }
    }

    private fun guardarCodigoLiberado(liberado: Boolean): Instant? =
        instanteAtual().takeIf { liberado }.also { marcas?.guardarCodigoLiberado(turnoId, it) }

    private fun statusDoCheckin(tipoVerificacao: TipoVerificacaoCheckin): StatusCheckin = when (tipoVerificacao) {
        TipoVerificacaoCheckin.GEOLOCALIZADO,
        TipoVerificacaoCheckin.MANUAL_CONFIRMADO -> StatusCheckin.VERIFICADO
        TipoVerificacaoCheckin.MANUAL_PENDENTE -> StatusCheckin.MANUAL_PENDENTE
        TipoVerificacaoCheckin.NAO_VERIFICADO -> StatusCheckin.OCIOSO
    }

    /**
     * Guarda o toque na fila e devolve o que a tela mostra, ou `null` se não deu (sem fila, sem conta, disco): aí vale o
     * erro de sem conexão de antes. Já haver o mesmo registro na fila não enfileira de novo; o evento sai uma vez.
     */
    private fun guardarNaFila(tipo: TipoAcaoPendente, distanciaMetros: Int?, toque: Instant): RegistroNaFila? {
        val fila = filaDeAcoes ?: return null
        val conta = contaAtual() ?: return null
        val acao = try {
            fila.pendentes().firstOrNull { it.tipo == tipo && it.turnoId == turnoId && it.contaId == conta }
                ?: AcaoPendente(tipo, conta, toque.toString(), turnoId = turnoId, distanciaMetros = distanciaMetros)
                    .also { fila.enfileirar(it) }
        } catch (_: IOException) {
            return null
        }
        if (!enfileiramentoEmitido) {
            enfileiramentoEmitido = true
            registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, null, turnoId)
        }
        return acao.registroNaFila()
    }

    private fun AcaoPendente.registroNaFila() =
        RegistroNaFila(runCatching { instanteDoServidor(instanteDoToque) }.getOrDefault(instanteAtual()), manual = distanciaMetros == null)

    /** Quem toca de novo depois de uma recusa de vez fecha o aviso dela; o registro fica para o envio não voltar. */
    private fun reconhecerRecusas(tipo: TipoAcaoPendente) {
        val fila = filaDeAcoes ?: return
        runCatching { fila.recusadas().filter { it.tipo == tipo && it.turnoId == turnoId }.forEach { fila.reconhecerRecusa(it.id) } }
    }

    /**
     * Relê a fila (ao abrir a tela e a cada mudança dela): o que está pendente vira `NA_FILA`; o que saiu da fila foi
     * recusado de vez (aviso) ou enviado (o servidor diz o que ficou gravado). Só conta o que é desta conta e deste turno.
     */
    private fun reconciliarComAFila() {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual() ?: return
        val pendentes = fila.pendentes().filter { it.turnoId == turnoId && it.contaId == conta }
        val recusadas = fila.recusadas().filter { it.turnoId == turnoId && it.contaId == conta }
        val entrada = pendentes.firstOrNull { it.tipo == TipoAcaoPendente.CHECKIN }
        val saida = pendentes.firstOrNull { it.tipo == TipoAcaoPendente.CHECKOUT }
        val recusouEntrada = recusadas.any { it.tipo == TipoAcaoPendente.CHECKIN }
        val saidaRecusada = recusadas.lastOrNull { it.tipo == TipoAcaoPendente.CHECKOUT }
        val recusouSaida = saidaRecusada != null
        val avisoDaSaida = if (saidaRecusada?.antesDoInicio == true) {
            TextosDaFilaDePresenca.CHECKOUT_RECUSADO_ANTES_DO_INICIO
        } else {
            TextosDaFilaDePresenca.CHECKOUT_RECUSADO
        }
        var entradaEnviadaEm: Instant? = null
        var saidaEnviada = false
        _estado.update { e ->
            entradaEnviadaEm = null
            saidaEnviada = false
            var novo = e
            val livreEntrada = e.status == StatusCheckin.OCIOSO || e.status == StatusCheckin.ERRO
            when {
                entrada != null && livreEntrada ->
                    novo = novo.copy(status = StatusCheckin.NA_FILA, checkinNaFila = entrada.registroNaFila(), mensagemErro = null, avisoCheckin = null)
                entrada == null && e.status == StatusCheckin.NA_FILA && recusouEntrada ->
                    novo = novo.copy(status = StatusCheckin.OCIOSO, checkinNaFila = null, avisoCheckin = TextosDaFilaDePresenca.CHECKIN_RECUSADO)
                entrada == null && e.status == StatusCheckin.NA_FILA -> {
                    entradaEnviadaEm = e.checkinNaFila?.instante ?: instanteAtual()
                    novo = novo.copy(status = StatusCheckin.REGISTRANDO, checkinNaFila = null)
                }
                entrada == null && recusouEntrada && e.status == StatusCheckin.OCIOSO && e.comprovante == null && e.avisoCheckin == null ->
                    novo = novo.copy(avisoCheckin = TextosDaFilaDePresenca.CHECKIN_RECUSADO)
            }
            val livreSaida = e.checkout == StatusCheckout.OCIOSO || e.checkout == StatusCheckout.ERRO
            when {
                saida != null && livreSaida ->
                    novo = novo.copy(checkout = StatusCheckout.NA_FILA, checkoutNaFila = saida.registroNaFila(), mensagemErroCheckout = null, avisoCheckout = null)
                saida == null && e.checkout == StatusCheckout.NA_FILA && recusouSaida ->
                    novo = novo.copy(checkout = StatusCheckout.OCIOSO, checkoutNaFila = null, avisoCheckout = avisoDaSaida)
                saida == null && e.checkout == StatusCheckout.NA_FILA -> {
                    saidaEnviada = true
                    novo = novo.copy(checkout = StatusCheckout.FEITO, checkoutEm = e.checkoutNaFila?.instante, checkoutNaFila = null)
                }
                saida == null && recusouSaida && e.checkout == StatusCheckout.OCIOSO && e.avisoCheckout == null ->
                    novo = novo.copy(avisoCheckout = avisoDaSaida)
            }
            novo
        }
        if (saidaEnviada) registrarEvento(EventoDeTelemetria.CHECKOUT_CONCLUIDO, null, turnoId)
        entradaEnviadaEm?.let { confirmarEntradaEnviada(it) }
    }

    /** O check-in saiu da fila e o servidor o aceitou: ele diz se ficou verificado ou à espera da casa; sem resposta, o mais prudente. */
    private fun confirmarEntradaEnviada(toque: Instant) {
        escopoDeTrabalho.launch {
            val doServidor = try {
                servicoTurnos.listarMeusTurnos().firstOrNull { it.id == turnoId }?.paraItem()?.comprovante
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                null
            }
            val comprovante = doServidor ?: GeradorComprovanteCheckin.gerar(turnoId, toque, TipoVerificacaoCheckin.MANUAL_PENDENTE)
            if (!checkinConcluidoEmitido) {
                checkinConcluidoEmitido = true
                registrarEvento(EventoDeTelemetria.CHECKIN_CONCLUIDO, null, turnoId)
            }
            // Quem enviou foi a fila, e ela guardou se a casa já pode gerar o código.
            val liberadoEm = marcas?.codigoLiberadoEm(turnoId)
            _estado.update {
                it.copy(status = statusDoCheckin(comprovante.tipoVerificacao), comprovante = comprovante, codigoLiberadoEm = liberadoEm)
            }
        }
    }

    /**
     * Também a resposta que não é JSON (não é `ErroDaApi`): sem isto o status ficava em `REGISTRANDO` e, com a guarda do
     * toque duplo, nenhum toque seguinte tentaria de novo. Como no [fazerCheckout] (R2 da A-001).
     */
    private fun falhaDoRegistro(erro: Exception) {
        val mensagem = (erro as? ErroDaApi)?.let(::mensagemDeErro) ?: MENSAGEM_ERRO_CHECKIN
        _estado.update { it.copy(status = StatusCheckin.ERRO, mensagemErro = mensagem) }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.FORA_DA_JANELA -> "Fora do horário permitido para check-in deste turno."
        CodigoErroAPI.REGISTRO_NO_FUTURO -> "O horário do aparelho está incorreto. Ajuste e tente de novo."
        CodigoErroAPI.VAGA_ENCERRADA -> "Esta posição foi encerrada."
        CodigoErroAPI.SEM_REDE -> "Sem conexão. Verifique sua internet e tente de novo."
        CodigoErroAPI.NAO_AUTENTICADO -> TextosCheckoutECodigo.SESSAO_EXPIRADA
        CodigoErroAPI.SEM_PERMISSAO -> TextosCheckoutECodigo.SEM_PERMISSAO
        CodigoErroAPI.NAO_ENCONTRADO -> "Não encontramos este turno."
        else -> MENSAGEM_ERRO_CHECKIN
    }

    companion object {
        private const val MENSAGEM_ERRO_CHECKIN = "Não foi possível registrar o check-in. Tente de novo."

        /** "5.700": os metros como a tela os escreve. */
        internal fun metrosPorExtenso(metros: Int): String = NumberFormat.getIntegerInstance(Locale("pt", "BR")).format(metros)

        /** Distância em metros, arredondada; `null` se faltar qualquer uma das duas coordenadas. */
        fun calcularDistanciaMetros(atual: Coordenada?, daVaga: Coordenada?): Int? {
            if (atual == null || daVaga == null) return null
            return (atual.distanciaKmAte(daVaga) * 1000).roundToInt()
        }

        /** RN06: limite para o backend confirmar o check-in geolocalizado na hora. */
        const val LIMITE_METROS = 200

        /** Raio de erro máximo de uma leitura que vale como prova, igual ao iOS (100 m). */
        const val PRECISAO_MAXIMA_METROS = 100f
    }
}
