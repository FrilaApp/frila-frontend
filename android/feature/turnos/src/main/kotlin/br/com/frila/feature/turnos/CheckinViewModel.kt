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
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TipoAcaoPendente
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, o cartão não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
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

    /** Quem este cartão é em [registros], e o que ele já viu dos outros cartões do turno. */
    private val dono = Any()
    private var tentativasVistas = registros?.doTurno(turnoId)?.tentativas.orEmpty()
    private var chegadaVista: ChegadaDoTurno? = null
    private var versaoVista = versaoDoLocal()
    /** A versão do local no toque que abriu o pedido de permissão. */
    private var versaoDoToque = 0
    private var saidaVista: SaidaDoTurno? = null

    init {
        if (registros != null) {
            escopoDeTrabalho.launch {
                registros.turnos.map { it[turnoId] ?: RegistrosDoTurno() }.distinctUntilChanged().collect { acompanharOsOutrosCartoes(it) }
            }
        }
        if (filaDeAcoes != null) {
            reconciliarComAFila()
            escopoDeTrabalho.launch { filaDeAcoes.versao.collect { reconciliarComAFila() } }
        }
    }

    /** O local que vale agora: a anotação da sessão, como veio, ou, sem ela, o do cartão. */
    private fun localAgora(daTela: LocalDoTurno?): LocalDoTurno =
        registros?.doTurno(turnoId)?.local ?: LocalDoTurno(daTela?.local, daTela?.ponto ?: coordenadaDaVaga)

    /** Quem espera guarda a versão no toque: se ela mudou, a tentativa acabou e nada sai. */
    private fun versaoDoLocal(): Int = registros?.doTurno(turnoId)?.versaoDoLocal ?: 0

    /** Turno sem endereço. */
    private fun limparAvisosDoTurno() {
        permissaoParaANovaChegada = false
        _estado.update {
            it.copy(
                explicarLocalizacao = false,
                pedirPermissao = false,
                dialogoDefensivo = null,
                distanciaLonge = null,
                dialogoDefensivoCheckout = null,
                avisoDaNovaChegada = it.avisoDaNovaChegada?.takeUnless { aviso -> aviso.deLocalizacao },
            )
        }
    }

    /**
     * RN06/RN22: antes de tocar no GPS, confere permissão e se a localização do sistema está
     * ativa. Sem permissão, o 1º toque pede ao sistema ([EstadoCheckin.pedirPermissao]); só depois da
     * recusa aparece o diálogo defensivo que leva às Configurações. GPS desligado ou leitura imprecisa
     * também viram diálogo (nunca a API direto): o profissional decide entre resolver a pendência,
     * tentar de novo ou seguir no modo manual pela ação [prosseguirCheckinManual].
     */
    fun fazerCheckin(doCartao: LocalDoTurno? = null): Job {
        val quem = quemPede() ?: return recusarSemSessao(AcaoDePresenca.CHEGADA)
        if (!comecarRegistro()) return escopoDeTrabalho.launch { }
        registrarEvento(EventoDeTelemetria.CHECKIN_TENTADO, null, turnoId)
        reconhecerRecusas(TipoAcaoPendente.CHECKIN)
        val toque = instanteAtual()
        val versao = versaoDoLocal().also { versaoDoToque = it }
        return escopoDeTrabalho.launch {
            if (localAgora(doCartao).semEndereco) {
                registrarChegada(toque, quem)
                return@launch
            }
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
                if (versaoDoLocal() != versao) {
                    _estado.update { it.copy(status = StatusCheckin.OCIOSO) }
                    return@launch
                }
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
                val distanciaMetros = calcularDistanciaMetros(coordenadaAtual, localAgora(doCartao).ponto)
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
                registrarCheckin(distanciaMetros, toque, quem)
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                falhaDoRegistro(erro, quem)
            }
        }.soltandoNoFim(AcaoDePresenca.CHEGADA)
    }

    /**
     * L1-4 / PPauT5Ll: check-out (RF13/RN11/RN22). Lê a localização só no toque e manda só a distância.
     * Sem permissão, GPS desligado, sem sinal ou leitura imprecisa (quando há coordenada da vaga para medir),
     * diz o motivo e pergunta antes ([EstadoCheckin.dialogoDefensivoCheckout]) entre tentar de novo ou confirmar
     * saída sem localização ([prosseguirCheckoutSemLocalizacao]), sem mexer no estado do check-in.
     * Um toque com outro em voo, ou depois de feito, não envia nada.
     */
    fun fazerCheckout(doCartao: LocalDoTurno? = null): Job {
        val quem = quemPede() ?: return recusarSemSessao(AcaoDePresenca.SAIDA)
        if (!comecarCheckout()) return escopoDeTrabalho.launch { }
        reconhecerRecusas(TipoAcaoPendente.CHECKOUT)
        val toque = instanteAtual()
        val versao = versaoDoLocal()
        return escopoDeTrabalho.launch {
            val antes = localAgora(doCartao)
            if (antes.ponto != null && !antes.semEndereco) {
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
                if (versaoDoLocal() != versao) {
                    _estado.update { it.copy(checkout = StatusCheckout.OCIOSO) }
                    return@launch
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
                registrarCheckout(calcularDistanciaMetros(leitura.coordenada, localAgora(doCartao).ponto), toque, quem)
            } else {
                registrarCheckout(distanciaMetros = null, toque = toque, quem = quem)
            }
        }.soltandoNoFim(AcaoDePresenca.SAIDA)
    }

    /** PPauT5Ll: a pessoa confirmou registrar a saída sem localização depois do aviso. */
    fun prosseguirCheckoutSemLocalizacao(): Job {
        val quem = quemPede() ?: return recusarSemSessao(AcaoDePresenca.SAIDA)
        if (!comecarCheckout()) return escopoDeTrabalho.launch { }
        reconhecerRecusas(TipoAcaoPendente.CHECKOUT)
        val toque = instanteAtual()
        return escopoDeTrabalho.launch {
            registrarCheckout(distanciaMetros = null, toque = toque, quem = quem)
        }.soltandoNoFim(AcaoDePresenca.SAIDA)
    }

    /** Fecha o diálogo defensivo do check-out sem registrar nada. */
    fun dispensarDialogoDefensivoCheckout() {
        _estado.update { it.copy(dialogoDefensivoCheckout = null, checkout = StatusCheckout.OCIOSO) }
    }

    private fun comecarCheckout(): Boolean {
        // Em andamento noutro cartão, na fila ou já feita: nada sai daqui, e o cartão mostra o que se sabe.
        if (!pegar(AcaoDePresenca.SAIDA)) {
            mostrarOQueJaExiste(AcaoDePresenca.SAIDA)
            return false
        }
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
        if (!iniciou) soltar(AcaoDePresenca.SAIDA)
        return iniciou
    }

    private suspend fun registrarCheckout(distanciaMetros: Int?, toque: Instant, quem: QuemPede) {
        try {
            if (checkinDestaContaNaFila() && guardarCheckoutNaFila(distanciaMetros, toque, quem, pedirEnvio = true)) return
            quem.pedido.enviar {
                servicoTurnos.fazerCheckout(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = toque.toString())
            }
            if (!quem.pedido.aindaVale()) return largar()
            registrarEvento(EventoDeTelemetria.CHECKOUT_CONCLUIDO, null, turnoId)
            val nova = SaidaDoTurno.Registrada(toque)
            val vale = registros?.saiu(turnoId, dono, nova) ?: nova
            _estado.update { it.com(vale) }
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            val codigo = (erro as? ErroDaApi)?.codigo
            val atrasDoCheckin = codigo == CodigoErroAPI.CHECKIN_PENDENTE && checkinDestaContaNaFila()
            if ((codigo == CodigoErroAPI.SEM_REDE || atrasDoCheckin) &&
                guardarCheckoutNaFila(distanciaMetros, toque, quem, pedirEnvio = atrasDoCheckin)
            ) return
            // Também a resposta que não é JSON: sem isto o botão ficaria preso em "Registrando…" (R2 da A-001).
            val mensagem = quem.pedido.avisoDeSessao(erro) ?: mensagemDeErroDoCheckout(erro)
            _estado.update { it.copy(checkout = StatusCheckout.ERRO, mensagemErroCheckout = mensagem) }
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
    private fun guardarCheckoutNaFila(distanciaMetros: Int?, toque: Instant, quem: QuemPede, pedirEnvio: Boolean): Boolean {
        val registro = guardarNaFila(TipoAcaoPendente.CHECKOUT, distanciaMetros, toque, quem) ?: return false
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
    fun respostaDaPermissao(concedida: Boolean, doCartao: LocalDoTurno? = null): Job {
        permissaoJaPedida = true
        _estado.update { it.copy(pedirPermissao = false) }
        if (versaoDoLocal() != versaoDoToque) {
            permissaoParaANovaChegada = false
            return escopoDeTrabalho.launch { }
        }
        if (permissaoParaANovaChegada) {
            permissaoParaANovaChegada = false
            return registrarChegadaDeNovo(doCartao)
        }
        if (concedida) return fazerCheckin(doCartao)
        _estado.update { it.copy(status = StatusCheckin.OCIOSO, dialogoDefensivo = DialogoDefensivoLocalizacao.PERMISSAO_NEGADA) }
        return escopoDeTrabalho.launch { }
    }

    /**
     * Ação do diálogo defensivo: o profissional opta por seguir sem GPS. Pula a leitura de
     * coordenada e envia `distancia_m` nulo direto — o backend degrada para `manual`/`pendente`
     * (RN06), igual ao caminho de falha silenciosa de [obterCoordenadaAtual].
     */
    fun prosseguirCheckinManual(): Job {
        val quem = quemPede() ?: return recusarSemSessao(AcaoDePresenca.CHEGADA)
        if (!comecarRegistro()) return escopoDeTrabalho.launch { }
        val toque = instanteAtual()
        return escopoDeTrabalho.launch { registrarChegada(toque, quem) }.soltandoNoFim(AcaoDePresenca.CHEGADA)
    }

    private suspend fun registrarChegada(toque: Instant, quem: QuemPede) {
        try {
            registrarCheckin(distanciaMetros = null, toque = toque, quem = quem)
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            falhaDoRegistro(erro, quem)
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
    fun registrarChegadaDeNovo(doCartao: LocalDoTurno? = null): Job {
        val quem = quemPede() ?: run {
            avisarNovaChegada(PedidoDaSessao.SEM_SESSAO)
            return escopoDeTrabalho.launch { }
        }
        // Só com a presença pendente: outro cartão pode já a ter confirmado (o código da casa), ou a ter na fila.
        if (!pegar(AcaoDePresenca.CHEGADA, deNovo = true)) {
            mostrarOQueJaExiste(AcaoDePresenca.CHEGADA)
            return escopoDeTrabalho.launch { }
        }
        var comecou = false
        _estado.update {
            comecou = !it.registrandoDeNovo && it.status != StatusCheckin.REGISTRANDO && it.status != StatusCheckin.NA_FILA
            if (comecou) it.copy(registrandoDeNovo = true, avisoDaNovaChegada = null) else it
        }
        if (!comecou) {
            soltar(AcaoDePresenca.CHEGADA)
            return escopoDeTrabalho.launch { }
        }
        val toque = instanteAtual()
        val versao = versaoDoLocal().also { versaoDoToque = it }
        return escopoDeTrabalho.launch {
            val antes = localAgora(doCartao)
            if (!antes.semEndereco && !provedorDeLocalizacao.temPermissaoDeLocalizacao() && !permissaoJaPedida) {
                permissaoParaANovaChegada = true
                _estado.update { it.copy(registrandoDeNovo = false, explicarLocalizacao = true) }
                return@launch
            }
            try {
                if (antes.semEndereco) {
                    enviarNovaChegada(distanciaMetros = null, toque = toque, quem = quem)
                    return@launch
                }
                val distancia = MedidorDeDistancia(provedorDeLocalizacao, antes.ponto).medir()
                if (versaoDoLocal() != versao) {
                    _estado.update { it.copy(registrandoDeNovo = false) }
                    return@launch
                }
                when (val decisao = RegraDePresenca.decisaoDoEnvioDoCodigo(distancia)) {
                    RegraDePresenca.DecisaoDoEnvioDoCodigo.SemLocalizacao -> avisarNovaChegada(TextosCheckin.NOVA_CHEGADA_SEM_LOCALIZACAO, deLocalizacao = true)
                    is RegraDePresenca.DecisaoDoEnvioDoCodigo.ChegueMaisPerto ->
                        avisarNovaChegada(TextosCheckin.NOVA_CHEGADA_LONGE.format(metrosPorExtenso(decisao.distanciaMetros)), deLocalizacao = true)
                    RegraDePresenca.DecisaoDoEnvioDoCodigo.Liberado -> enviarNovaChegada(checkNotNull(distancia), toque, quem)
                }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                val daApi = (erro as? ErroDaApi)?.let(::mensagemDeErro)
                avisarNovaChegada(quem.pedido.avisoDeSessao(erro) ?: daApi ?: MENSAGEM_ERRO_CHECKIN)
            }
        }.soltandoNoFim(AcaoDePresenca.CHEGADA)
    }

    private suspend fun enviarNovaChegada(distanciaMetros: Int?, toque: Instant, quem: QuemPede) {
        val resultado = quem.pedido.enviar {
            servicoTurnos.fazerCheckin(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = toque.toString())
        }
        if (!quem.pedido.aindaVale()) return largar()
        val tipo = mapearTipoVerificacaoCheckin(verificacao = resultado.verificacao, checkinTipo = resultado.tipo)
        val liberado = resultado.codigoDisponivel == true
        val liberadoEm = guardarCodigoLiberado(liberado, quem)
        // O servidor mantém a hora da primeira chegada: é a que vale no comprovante.
        val hora = runCatching { instanteDoServidor(resultado.registradoEm) }.getOrDefault(toque)
        val comprovante = GeradorComprovanteCheckin.gerar(turnoId, hora, tipo)
        // Com o código aceito enquanto a resposta não vinha, é a confirmação que continua valendo.
        val nova = ChegadaDoTurno.Registrada(comprovante, liberadoEm, toque)
        val vale = registros?.chegou(turnoId, AcaoDePresenca.CHEGADA, dono, nova) ?: nova
        _estado.update {
            it.com(vale, deOutroCartao = vale != nova).copy(
                registrandoDeNovo = false,
                avisoDaNovaChegada = AvisoDaNovaChegada(
                    if (resultado.codigoExigido == true && !liberado) TextosCheckin.NOVA_CHEGADA_SEM_CODIGO else TextosCheckin.NOVA_CHEGADA_REGISTRADA,
                    ehErro = false,
                ),
            )
        }
    }

    private fun avisarNovaChegada(texto: String, deLocalizacao: Boolean = false) {
        val aviso = AvisoDaNovaChegada(texto, ehErro = true, deLocalizacao = deLocalizacao)
        _estado.update { it.copy(registrandoDeNovo = false, avisoDaNovaChegada = aviso) }
    }

    /**
     * Passa a `REGISTRANDO` e devolve `true`, ou devolve `false` sem mudar nada se o toque já está na fila ou com outro em
     * voo: um toque duplo mandaria dois `fazer_checkin`. A conferência e a troca vão no mesmo `update`, como no [fazerCheckout].
     */
    private fun comecarRegistro(): Boolean {
        // Em andamento noutro cartão, na fila ou já feita: nada sai daqui, e o cartão mostra o que se sabe.
        if (!pegar(AcaoDePresenca.CHEGADA)) {
            mostrarOQueJaExiste(AcaoDePresenca.CHEGADA)
            return false
        }
        var comecou = false
        _estado.update {
            comecou = it.status != StatusCheckin.NA_FILA && it.status != StatusCheckin.REGISTRANDO
            if (comecou) {
                it.copy(status = StatusCheckin.REGISTRANDO, mensagemErro = null, dialogoDefensivo = null, avisoCheckin = null)
            } else {
                it
            }
        }
        if (!comecou) soltar(AcaoDePresenca.CHEGADA)
        return comecou
    }

    /** `onDismissRequest` do diálogo defensivo: fecha sem registrar nada. */
    fun dispensarDialogoDefensivo() {
        _estado.update { it.copy(dialogoDefensivo = null, status = StatusCheckin.OCIOSO) }
    }

    private suspend fun registrarCheckin(distanciaMetros: Int?, toque: Instant, quem: QuemPede) {
        val agora = toque

        val resultado = try {
            quem.pedido.enviar {
                servicoTurnos.fazerCheckin(turnoId = turnoId, distanciaMetros = distanciaMetros, registradoEm = agora.toString())
            }
        } catch (erro: ErroDaApi) {
            if (erro.codigo == CodigoErroAPI.SEM_REDE) {
                guardarNaFila(TipoAcaoPendente.CHECKIN, distanciaMetros, agora, quem)?.let { registro ->
                    _estado.update { it.copy(status = StatusCheckin.NA_FILA, checkinNaFila = registro, mensagemErro = null) }
                    // O reenvio pode ter levado a ação entre guardar e mostrar: relê para não ficar preso em "na fila".
                    reconciliarComAFila()
                    return
                }
            }
            throw erro
        }
        if (!quem.pedido.aindaVale()) return largar()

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

        val liberadoEm = guardarCodigoLiberado(resultado.codigoDisponivel == true, quem)
        val nova = ChegadaDoTurno.Registrada(comprovante, liberadoEm, toque)
        val vale = registros?.chegou(turnoId, AcaoDePresenca.CHEGADA, dono, nova) ?: nova
        _estado.update { it.com(vale, deOutroCartao = vale != nova) }
    }

    /** O retrato de um toque: a sessão e a geração da fila e das marcas, colhidos antes de qualquer espera. */
    private class QuemPede(val pedido: PedidoDaSessao, val marcas: Long?)

    private fun quemPede(): QuemPede? {
        val geracaoDasMarcas = marcas?.geracao()
        return PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes)?.let { QuemPede(it, geracaoDasMarcas) }
    }

    /** O toque sai sabendo de quem é; até lá o cartão avisa, e o botão segue à mão. */
    private fun recusarSemSessao(acao: AcaoDePresenca): Job {
        _estado.update {
            when {
                acao == AcaoDePresenca.SAIDA && (it.checkout == StatusCheckout.OCIOSO || it.checkout == StatusCheckout.ERRO) ->
                    it.copy(checkout = StatusCheckout.ERRO, mensagemErroCheckout = PedidoDaSessao.SEM_SESSAO, dialogoDefensivoCheckout = null)
                acao == AcaoDePresenca.CHEGADA && (it.status == StatusCheckin.OCIOSO || it.status == StatusCheckin.ERRO) ->
                    it.copy(status = StatusCheckin.ERRO, mensagemErro = PedidoDaSessao.SEM_SESSAO, dialogoDefensivo = null)
                else -> it
            }
        }
        return escopoDeTrabalho.launch { }
    }

    /** O registro aceito vale na sessão do toque: fora dela, o cartão só deixa de registrar. */
    private fun largar() {
        _estado.update {
            it.copy(
                status = if (it.status == StatusCheckin.REGISTRANDO) StatusCheckin.OCIOSO else it.status,
                checkout = if (it.checkout == StatusCheckout.REGISTRANDO) StatusCheckout.OCIOSO else it.checkout,
                registrandoDeNovo = false,
            )
        }
    }

    private fun pegar(acao: AcaoDePresenca, deNovo: Boolean = false): Boolean =
        registros?.pegar(turnoId, acao, dono, deNovo) { estaNaFila(acao) } ?: true

    /** A fila do aparelho já guarda este registro, desta conta? */
    private fun estaNaFila(acao: AcaoDePresenca): Boolean {
        val fila = filaDeAcoes ?: return false
        val conta = contaAtual() ?: return false
        val tipo = if (acao == AcaoDePresenca.SAIDA) TipoAcaoPendente.CHECKOUT else TipoAcaoPendente.CHECKIN
        return runCatching { fila.pendentes().any { it.tipo == tipo && it.turnoId == turnoId && it.contaId == conta } }.getOrDefault(false)
    }

    /** O toque não saiu daqui: o cartão mostra o que o servidor disse e o que está na fila. */
    private fun mostrarOQueJaExiste(acao: AcaoDePresenca) {
        val turno = registros?.doTurno(turnoId) ?: return
        if (acao == AcaoDePresenca.SAIDA) turno.saida?.let(::mostrarSaida) else turno.chegada?.let(::mostrarChegada)
        reconciliarComAFila()
    }

    private fun soltar(acao: AcaoDePresenca) {
        registros?.soltar(turnoId, acao, dono)
    }

    /** Solta no fim do trabalho, qualquer que seja: aceito, recusado, com diálogo à espera da pessoa ou cancelado. */
    private fun Job.soltandoNoFim(acao: AcaoDePresenca): Job = also { invokeOnCompletion { soltar(acao) } }

    /** O que os outros cartões deste turno estão fazendo, ou acabaram de registrar. */
    private fun acompanharOsOutrosCartoes(turno: RegistrosDoTurno) {
        val comecadas = turno.tentativas.filter { (acao, tentativa) -> tentativa != tentativasVistas[acao] && tentativa.dono !== dono }.keys
        tentativasVistas = turno.tentativas
        if (AcaoDePresenca.CHEGADA in comecadas) permissaoParaANovaChegada = false
        // Mudou entre com e sem endereço, mesmo que já tenha voltado: o que estava aberto sai, sem enviar nada.
        if (turno.versaoDoLocal != versaoVista) {
            versaoVista = turno.versaoDoLocal
            limparAvisosDoTurno()
        }
        _estado.update {
            it.copy(
                chegadaEmOutroCartao = turno.emAndamento[AcaoDePresenca.CHEGADA].let { quem -> quem != null && quem !== dono },
                saidaEmOutroCartao = turno.emAndamento[AcaoDePresenca.SAIDA].let { quem -> quem != null && quem !== dono },
                // Outra tentativa começou: o diálogo que este cartão guardava é de antes dela.
                dialogoDefensivo = it.dialogoDefensivo.takeUnless { AcaoDePresenca.CHEGADA in comecadas },
                explicarLocalizacao = it.explicarLocalizacao && AcaoDePresenca.CHEGADA !in comecadas,
                dialogoDefensivoCheckout = it.dialogoDefensivoCheckout.takeUnless { AcaoDePresenca.SAIDA in comecadas },
            )
        }
        turno.chegada?.takeIf { it != chegadaVista }?.let(::mostrarChegada)
        chegadaVista = turno.chegada
        turno.saida?.takeIf { it != saidaVista }?.let(::mostrarSaida)
        saidaVista = turno.saida
    }

    /**
     * Mostra a chegada que o servidor disse. Com este cartão à espera da fila nada muda aqui: quem resolve é a releitura dele,
     * que conta o evento e abre o comprovante.
     */
    private fun mostrarChegada(vale: ChegadaDoTurno) {
        _estado.update {
            val daqui = it.etapaDaChegada()
            val esperaAReleitura = it.status == StatusCheckin.NA_FILA
            if (esperaAReleitura || (daqui != null && vale.etapa < daqui)) {
                it
            } else {
                // O mesmo comprovante já na tela continua sendo de quem era: o deste cartão ainda se abre sozinho.
                val mesmo = vale is ChegadaDoTurno.Registrada && vale.comprovante == it.comprovante
                it.com(vale, deOutroCartao = if (mesmo) it.comprovanteDeOutroCartao else true)
            }
        }
    }

    private fun mostrarSaida(vale: SaidaDoTurno) {
        _estado.update {
            // A saída que este cartão espera na fila quem resolve é a releitura dela, que conta o evento.
            if (it.checkout == StatusCheckout.NA_FILA) it else it.com(vale)
        }
    }

    private fun EstadoCheckin.etapaDaChegada(): Etapa? = comprovante?.let { ChegadaDoTurno.Registrada(it, null, Instant.EPOCH).etapa }

    private fun EstadoCheckin.com(chegada: ChegadaDoTurno, deOutroCartao: Boolean): EstadoCheckin = when (chegada) {
        is ChegadaDoTurno.Registrada -> copy(
            status = statusDoCheckin(chegada.comprovante.tipoVerificacao), comprovante = chegada.comprovante,
            comprovanteDeOutroCartao = deOutroCartao, checkinNaFila = null,
            // Uma leitura dos turnos não fala do código: sem ele, vale o que o aparelho guardou do último envio.
            codigoLiberadoEm = chegada.codigoLiberadoEm ?: marcas?.codigoLiberadoEm(turnoId),
            mensagemErro = null, avisoCheckin = null, dialogoDefensivo = null,
        )
    }

    private fun EstadoCheckin.com(saida: SaidaDoTurno): EstadoCheckin = when (saida) {
        is SaidaDoTurno.Registrada -> copy(
            checkout = StatusCheckout.FEITO, checkoutEm = saida.em, checkoutNaFila = null, mensagemErroCheckout = null,
            avisoCheckout = null, dialogoDefensivoCheckout = null,
        )
    }

    private fun guardarCodigoLiberado(liberado: Boolean, quem: QuemPede): Instant? =
        instanteAtual().takeIf { liberado }.also { marcas?.guardarCodigoLiberado(turnoId, it, quem.marcas) }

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
    private fun guardarNaFila(tipo: TipoAcaoPendente, distanciaMetros: Int?, toque: Instant, quem: QuemPede): RegistroNaFila? {
        val fila = filaDeAcoes ?: return null
        val geracao = quem.pedido.geracaoDaFila ?: return null
        val conta = quem.pedido.conta ?: contaAtual() ?: return null
        if (!quem.pedido.aindaVale()) return null
        val acao = try {
            fila.pendentes().firstOrNull { it.tipo == tipo && it.turnoId == turnoId && it.contaId == conta }
                ?: AcaoPendente(tipo, conta, toque.toString(), turnoId = turnoId, distanciaMetros = distanciaMetros)
                    .also { if (!fila.enfileirar(it, geracao)) return null }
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
        // A recusa de um envio não vale sobre a chegada que o servidor já disse ter.
        val recusouEntrada = recusadas.any { it.tipo == TipoAcaoPendente.CHECKIN } && registros?.doTurno(turnoId)?.chegada == null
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
        val desde = registros?.geracao()
        escopoDeTrabalho.launch {
            val doServidor = try {
                servicoTurnos.listarMeusTurnos().firstOrNull { it.id == turnoId }?.paraItem()?.comprovante
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                null
            }
            // A releitura vale na sessão em que foi pedida.
            if (registros?.geracao() != desde) return@launch largar()
            if (!checkinConcluidoEmitido) {
                checkinConcluidoEmitido = true
                registrarEvento(EventoDeTelemetria.CHECKIN_CONCLUIDO, null, turnoId)
            }
            // Quem enviou foi a fila, e ela guardou se a casa já pode gerar o código.
            val liberadoEm = marcas?.codigoLiberadoEm(turnoId)
            // Sem resposta da leitura vale o que a fila já contou; sem isso, o mais prudente. Nenhum dos dois passa por cima
            // de algo mais novo, como um código aceito enquanto a leitura não vinha.
            val conhecida = doServidor?.let { ChegadaDoTurno.Registrada(it, liberadoEm, toque) }
                ?: registros?.doTurno(turnoId)?.chegada as? ChegadaDoTurno.Registrada
                ?: ChegadaDoTurno.Registrada(
                    GeradorComprovanteCheckin.gerar(turnoId, toque, TipoVerificacaoCheckin.MANUAL_PENDENTE), liberadoEm, toque,
                )
            val vale = registros?.chegadaLida(turnoId, conhecida, desde) ?: conhecida
            _estado.update { it.com(vale, deOutroCartao = false) }
        }
    }

    /**
     * Também a resposta que não é JSON (não é `ErroDaApi`): sem isto o status ficava em `REGISTRANDO` e, com a guarda do
     * toque duplo, nenhum toque seguinte tentaria de novo. Como no [fazerCheckout] (R2 da A-001).
     */
    private fun falhaDoRegistro(erro: Exception, quem: QuemPede) {
        val mensagem = quem.pedido.avisoDeSessao(erro) ?: (erro as? ErroDaApi)?.let(::mensagemDeErro) ?: MENSAGEM_ERRO_CHECKIN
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
