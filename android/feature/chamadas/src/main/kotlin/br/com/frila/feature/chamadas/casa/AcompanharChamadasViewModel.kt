package br.com.frila.feature.chamadas.casa

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ChamadaDto
import br.com.frila.core.rede.ChamadaResumoDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PaginaDeChamadasDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.feature.chamadas.profissional.FormatoChamada
import java.time.Duration
import java.time.Instant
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
import kotlinx.coroutines.withTimeout

data class EstadoAcompanharChamadas(
    val chamadas: List<ChamadaResumoDto> = emptyList(),
    val carregando: Boolean = false,
    /** Cancelar ou publicar em voo: nenhuma outra ação dispara. */
    val acaoEmVoo: Boolean = false,
    /** Erro de uma ação (cancelar, publicar); a falha de ler a lista é [falhaAoCarregar]. */
    val erro: String? = null,
    /**
     * rsojCnB5: a leitura da lista falhou. Com a lista vazia, a tela mostra o erro com "Tentar novamente" (e não "Nenhuma chamada
     * encontrada"); com a lista já na tela, a mantém e avisa. Limpa na próxima leitura que der certo.
     */
    val falhaAoCarregar: String? = null,
    val sucesso: String? = null,
    /** A vaga normal aberta a partir da chamada (`publicar_a_partir_da_chamada`). */
    val vagaPublicadaId: String? = null,
    /** A vaga direta já fechou ([vagaJaEncerrada], ou o servidor recusou com `409 vaga_encerrada`): não há o que publicar. */
    val vagaEncerrada: Boolean = false,
    /** vWyU8iDS (F13): a vaga como o painel a trouxe, quando disponível; permite detectar saída de quem aceitou e chamar outra pessoa. */
    val vagaNoPainel: VagaNoPainelDto? = null,
    /** Alguém aceitou a chamada e saiu (posição reaberta sem ser oferecida a outros, RN12). */
    val posicaoReaberta: Boolean = false,
    /** Quem aceitou a chamada saiu do turno (causa `profissional` ou `outro`), como `AcompanharChamadasViewModel.quemAceitouSaiu` no iOS. */
    val quemAceitouSaiu: Boolean = false,
    /** A leitura inicial de chamadas já terminou ao menos uma vez (permite publicar mesmo quando a chamada antiga saiu da página). */
    val leuAsChamadas: Boolean = false,
    /** Há ao menos 2 h até o início e há `estabelecimentoId` + vaga direta: a casa pode chamar outra pessoa da equipe. */
    val podeChamarOutraPessoa: Boolean = false,
    /** A última tentativa não leu o painel (sem casa, falhou, ou ele não trouxe a vaga): não se sabe quem está no turno. */
    val painelNaoLido: Boolean = false,
    /** A casa da vaga: a das chamadas dela ou, sem nenhuma, a de quem abriu a tela. */
    val estabelecimentoId: String? = null,
    /**
     * Uma nova chamada saiu por "Chamar outra pessoa" e a lista ainda não foi relida com sucesso:
     * bloqueia ações sobre a lista antiga enquanto a releitura está em voo ou se ela falhar.
     */
    val aguardandoReleituraAposEnvio: Boolean = false,
) {
    val temChamadaAceita: Boolean get() = chamadas.any { it.estado == ESTADO_ACEITA }

    val temChamadaAberta: Boolean get() = chamadas.any { it.estado == ESTADO_ABERTA }

    /** "Aceita" é a resposta que a chamada teve; sem o painel, a tela não diz que a pessoa continua no turno. */
    val confirmacaoNaoConferida: Boolean get() = painelNaoLido && temChamadaAceita

    /**
     * O painel mostra que quem aceitou [chamada] não está no turno: a posição caiu e ninguém a ocupa, seja qual for a causa, ou
     * quem ocupa é só outra pessoa. Sem o identificador de quem ocupa alguma posição, não se afirma que é outra. Nunca por nome.
     */
    fun quemAceitouForaDoTurno(chamada: ChamadaResumoDto): Boolean {
        val posicoes = vagaNoPainel?.posicoes ?: return false
        val noTurno = posicoes.filter { it.estado == "confirmada" || it.estado == "cumprida" }
        if (noTurno.isEmpty()) return posicoes.any { it.estado == "cancelada" && it.cancelamento != null }
        return noTurno.none { it.profissional == null || it.profissional?.id == chamada.profissionalId }
    }

    /** Sem chamada desta vaga na lista nem casa na rota, não há painel a consultar: a tela não afirma nada sobre ela. */
    val casaDesconhecida: Boolean get() = leuAsChamadas && chamadas.isEmpty() && estabelecimentoId == null

    /**
     * Todas as chamadas terminaram sem confirmação — ou quem aceitou saiu e a posição reabriu (vWyU8iDS / F13,
     * paridade com `AcompanharChamadasViewModel.swift:71-76`): a casa pode abrir a vaga para todos.
     */
    val podePublicarParaTodos: Boolean
        get() = !carregando &&
            !aguardandoReleituraAposEnvio &&
            falhaAoCarregar == null &&
            (chamadas.isNotEmpty() || (posicaoReaberta && leuAsChamadas)) &&
            (!temChamadaAceita || posicaoReaberta) &&
            vagaPublicadaId == null &&
            !acaoEmVoo &&
            !vagaEncerrada &&
            !temChamadaAberta &&
            (chamadas.all { it.estado in ESTADOS_SEM_ACEITE } || posicaoReaberta)

    /**
     * A tela com a lista oferece "Tentar novamente", um só: a última leitura da lista ou a do painel não deu certo.
     * Sem chamada nem casa, a tela inteira já é o pedido de nova leitura.
     */
    val oferecerNovaLeitura: Boolean get() = !casaDesconhecida && (falhaAoCarregar != null || painelNaoLido)

    fun rotuloDoEstado(estado: String): String = rotuloDoEstadoDaChamada(estado)

    companion object {
        const val ESTADO_ABERTA = "aberta"
        const val ESTADO_ACEITA = "aceita"
        private val ESTADOS_SEM_ACEITE = setOf("recusada", "expirada", "cancelada", "encerrada")
    }
}

/**
 * Causa da última saída quando uma vaga direta teve posição cancelada e outra posição aberta (ou reaberta) sem ninguém
 * confirmado — paridade com `VagaNoPainel.causaDaUltimaSaida` no iOS.
 */
internal fun causaDaUltimaSaida(vaga: VagaNoPainelDto): String? {
    if (vaga.vaga.origem != "chamada_direta") return null
    val temAberta = vaga.posicoes.any { it.estado == "aberta" }
    val temConfirmada = vaga.posicoes.any { it.estado == "confirmada" || it.estado == "cumprida" }
    if (!temAberta || temConfirmada) return null
    val ultimaCancelada = vaga.posicoes
        .filter { it.estado == "cancelada" && it.cancelamento != null }
        .maxByOrNull { pos -> pos.cancelamento?.canceladaEm?.let(FormatoChamada::instante) ?: Instant.MIN }
    return ultimaCancelada?.cancelamento?.causa
}

/**
 * A vaga direta já fechou pelo que a lista mostra, e `publicar_a_partir_da_chamada` responderia `409 vaga_encerrada`:
 * o turno já começou (ou passou do [limite], que é `fim - 1h` na reabertura por atraso), ou (sem nenhuma chamada aberta)
 * a última chamada a fechar expirou (`expirar_chamadas` encerra a vaga direta quando a última chamada aberta expira;
 * recusa e cancelamento não a encerram). Sem `respondida_em`, não dá para saber, e o botão fica.
 */
internal fun vagaJaEncerrada(chamadas: List<ChamadaResumoDto>, agora: Instant, limite: Instant? = null): Boolean {
    if (limite != null) {
        if (!limite.isAfter(agora)) return true
    } else if (chamadas.any { c -> FormatoChamada.instante(c.inicioEm)?.let { !it.isAfter(agora) } == true }) {
        return true
    }
    if (chamadas.any { it.estado == EstadoAcompanharChamadas.ESTADO_ABERTA }) return false
    val ultima = chamadas.maxByOrNull { c -> c.respondidaEm?.let(FormatoChamada::instante) ?: Instant.MIN } ?: return false
    return ultima.estado == "expirada" && ultima.respondidaEm?.let(FormatoChamada::instante) != null
}

/** O texto do motivo que o profissional escolheu ao recusar; nunca o código do contrato. */
fun textoDoMotivoDeRecusa(motivo: String): String = when (motivo) {
    "agenda" -> TextosChamadaCasa.MOTIVO_AGENDA
    "distancia" -> TextosChamadaCasa.MOTIVO_DISTANCIA
    "valor" -> TextosChamadaCasa.MOTIVO_VALOR
    "tipo_de_servico" -> TextosChamadaCasa.MOTIVO_TIPO_DE_SERVICO
    else -> TextosChamadaCasa.MOTIVO_OUTRO
}

/** O rótulo do estado da chamada, o mesmo na lista da casa e na do profissional. */
internal fun rotuloDoEstadoDaChamada(estado: String): String = when (estado) {
    "aberta" -> TextosChamadaCasa.STATUS_ABERTA
    "aceita" -> TextosChamadaCasa.STATUS_ACEITA
    "recusada" -> TextosChamadaCasa.STATUS_RECUSADA
    "expirada" -> TextosChamadaCasa.STATUS_EXPIRADA
    "cancelada" -> TextosChamadaCasa.STATUS_CANCELADA
    "encerrada" -> TextosChamadaCasa.STATUS_ENCERRADA
    else -> estado
}

/**
 * Acompanhar as chamadas de uma vaga direta, cancelar uma aberta e "publicar para todos" (paridade com
 * `AcompanharChamadasViewModel.swift`, CD-RF09).
 *
 * [listar] é `ServicoChamadaDireta.minhasChamadas` (estado, cursor, limite); a lista é de todas as chamadas da
 * casa, então o ViewModel segue o cursor até achar o fim (no máximo [PAGINAS_MAXIMAS] páginas) e fica só com as
 * de [vagaId]. [cancelarChamada] e [publicarAPartirDaChamada] são as de mesmo nome do serviço (modo `urgencia`).
 *
 * A `chave` de "publicar para todos" nasce uma vez por vaga: se a resposta se perde, tocar de novo reenvia a
 * mesma chave e o servidor devolve a mesma vaga, nunca uma segunda.
 */
class AcompanharChamadasViewModel(
    private val vagaId: String,
    private val listar: suspend (estado: String?, cursor: String?, limite: Int?) -> PaginaDeChamadasDto,
    private val cancelarChamada: suspend (chamadaId: String) -> ChamadaDto,
    private val publicarAPartirDaChamada: suspend (vagaId: String, chave: String, modo: String?) -> VagaPublicadaDto,
    private val novaChave: () -> String = { UUID.randomUUID().toString() },
    private val prazoMs: Long = ChamadaDiretaViewModel.PRAZO_PADRAO_MS,
    private val relogio: () -> Instant = Instant::now,
    escopo: CoroutineScope? = null,
    /** A casa parou de procurar gente para a vaga: não há o que publicar para todos. */
    private val buscaEncerrada: Boolean = false,
    /** A casa de quem abriu a tela, quando a rota a traz. A das chamadas da vaga vale mais. */
    private val estabelecimentoId: String? = null,
    /** vWyU8iDS (F13): lê a vaga no painel da casa dela para detectar saída de quem aceitou e termos da vaga. */
    private val buscarVagaNoPainel: (suspend (estabelecimentoId: String) -> VagaNoPainelDto?)? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoAcompanharChamadas())
    val estado: StateFlow<EstadoAcompanharChamadas> = _estado.asStateFlow()

    private var chaveDaPublicacao: String? = null
    private var encerradaPeloServidor = buscaEncerrada

    /** Também serve de "tentar novamente". Duas cargas ao mesmo tempo viram uma. */
    fun carregar(): Job {
        if (_estado.value.carregando) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(carregando = true, erro = null) }
        return escopoDeTrabalho.launch { recarregar() }
    }

    /**
     * vWyU8iDS (F13): chamada nova saiu por "Chamar outra pessoa": invalida imediatamente as ações da lista antiga
     * até a releitura terminar com sucesso (em falha, mantém a tela em estado seguro sem reutilizar a lista antiga).
     */
    fun chamadaEnviada(): Job {
        _estado.update {
            it.copy(
                carregando = true,
                aguardandoReleituraAposEnvio = true,
                podeChamarOutraPessoa = false,
                erro = null,
                falhaAoCarregar = null,
                sucesso = null,
            )
        }
        return escopoDeTrabalho.launch {
            recarregar()
            if (_estado.value.falhaAoCarregar == null) {
                _estado.update { it.copy(sucesso = TextosChamadaCasa.SUCESSO) }
            }
        }
    }

    private suspend fun recarregar() {
        try {
            val todas = withTimeout(prazoMs) { lerTodasAsPaginas() }
            val daVaga = todas.filter { c -> c.vagaId == vagaId }
            // Aberta por um aviso, a rota não traz a casa, e a da vaga pode não ser a que está em uso.
            val casa = daVaga.firstOrNull()?.estabelecimentoId ?: estabelecimentoId
            val vagaPainel = casa?.let { lerVagaNoPainel(it) }
            val causaSaida = vagaPainel?.let(::causaDaUltimaSaida)
            val reaberta = causaSaida != null
            val aceitouESaiu = reaberta && causaSaida in setOf("profissional", "outro")
            val agora = relogio()
            val inicioVaga = vagaPainel?.vaga?.inicioEm?.let(FormatoChamada::instante)
                ?: daVaga.firstOrNull()?.inicioEm?.let(FormatoChamada::instante)
            val fimVaga = vagaPainel?.vaga?.fimEm?.let(FormatoChamada::instante)
            val limite = if (reaberta && causaSaida == "reabertura_por_atraso" && fimVaga != null) {
                fimVaga.minus(Duration.ofHours(1))
            } else {
                inicioVaga
            }
            val encerrada = encerradaPeloServidor ||
                vagaPainel?.buscaEncerradaEm != null ||
                vagaJaEncerrada(daVaga, agora, limite = limite)
            _estado.update { atual ->
                val proximo = atual.copy(
                    carregando = false,
                    aguardandoReleituraAposEnvio = false,
                    falhaAoCarregar = null,
                    chamadas = daVaga,
                    vagaEncerrada = encerrada,
                    vagaNoPainel = vagaPainel,
                    painelNaoLido = buscarVagaNoPainel != null && vagaPainel == null,
                    estabelecimentoId = casa,
                    posicaoReaberta = reaberta,
                    quemAceitouSaiu = aceitouESaiu,
                    leuAsChamadas = true,
                )
                val podeChamar = proximo.podePublicarParaTodos &&
                    casa != null &&
                    vagaPainel?.vaga?.origem == "chamada_direta" &&
                    inicioVaga != null &&
                    !Duration.between(agora, inicioVaga).minus(ANTECEDENCIA_MINIMA_CHAMAR_OUTRA).isNegative
                proximo.copy(podeChamarOutraPessoa = podeChamar)
            }
        } catch (erro: TimeoutCancellationException) {
            falhouAoCarregar(TextosChamadaCasa.ERRO)
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: ErroDaApi) {
            falhouAoCarregar(mensagemAoCarregar(erro))
        } catch (_: Exception) {
            falhouAoCarregar(TextosChamadaCasa.ERRO)
        }
    }

    /** `null` quando o painel não pôde ser lido a tempo, ou não trouxe a vaga. A lista de chamadas segue valendo. */
    private suspend fun lerVagaNoPainel(estabelecimentoId: String): VagaNoPainelDto? = try {
        buscarVagaNoPainel?.let { ler -> withTimeout(prazoMs) { ler(estabelecimentoId) } }
    } catch (_: TimeoutCancellationException) {
        null
    } catch (erro: CancellationException) {
        throw erro
    } catch (_: Exception) {
        null
    }

    /**
     * Sem a lista, o painel nem foi perguntado: o que ele disse antes (confirmação ou saída) não vale como leitura de
     * agora, e as ações que chamam gente ficam suspensas até uma releitura dar certo.
     */
    private fun falhouAoCarregar(mensagem: String) {
        _estado.update {
            it.copy(
                carregando = false,
                falhaAoCarregar = mensagem,
                painelNaoLido = buscarVagaNoPainel != null,
                posicaoReaberta = false,
                quemAceitouSaiu = false,
                podeChamarOutraPessoa = false,
            )
        }
    }

    private suspend fun lerTodasAsPaginas(): List<ChamadaResumoDto> {
        val itens = mutableListOf<ChamadaResumoDto>()
        var cursor: String? = null
        repeat(PAGINAS_MAXIMAS) {
            val pagina = listar(null, cursor, TAMANHO_DA_PAGINA)
            itens += pagina.itens
            cursor = pagina.proximoCursor ?: return itens
        }
        return itens
    }

    private fun mensagemAoCarregar(erro: ErroDaApi): String =
        if (recursoDesligado(erro)) TextosChamadaCasa.DESLIGADO else TextosChamadaCasa.ERRO

    /** Só chamada `aberta` cancela. Sem efeito com outra ação em voo. */
    fun cancelar(chamadaId: String): Job {
        val atual = _estado.value
        if (atual.acaoEmVoo || atual.chamadas.none { it.id == chamadaId && it.estado == EstadoAcompanharChamadas.ESTADO_ABERTA }) {
            return escopoDeTrabalho.launch { }
        }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO, sucesso = null) }
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(acaoEmVoo = true, erro = null, sucesso = null) }
        return escopoDeTrabalho.launch {
            try {
                pedido.enviar { withTimeout(prazoMs) { cancelarChamada(chamadaId) } }
                _estado.update { it.copy(acaoEmVoo = false, sucesso = TextosChamadaCasa.CHAMADA_CANCELADA_SUCESSO) }
            } catch (erro: TimeoutCancellationException) {
                _estado.update { it.copy(acaoEmVoo = false, erro = TextosChamadaCasa.ERRO) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                val mensagem = if (erro.codigo == CodigoErroAPI.CHAMADA_INDISPONIVEL) {
                    TextosChamadaCasa.CHAMADA_JA_RESPONDIDA
                } else {
                    TextosChamadaCasa.ERRO
                }
                _estado.update { it.copy(acaoEmVoo = false, erro = mensagem) }
            } catch (_: SessaoMudou) {
                _estado.update { it.copy(acaoEmVoo = false, erro = PedidoDaSessao.SEM_SESSAO) }
                return@launch
            } catch (_: Exception) {
                _estado.update { it.copy(acaoEmVoo = false, erro = TextosChamadaCasa.ERRO) }
            }
            // Recusada ou não, a lista é relida: o estado da chamada pode ter mudado do outro lado.
            recarregar()
        }
    }

    /** "Publicar para todos": só quando [EstadoAcompanharChamadas.podePublicarParaTodos]. */
    fun publicarParaTodos(): Job {
        if (!_estado.value.podePublicarParaTodos) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO, sucesso = null) }
            return escopoDeTrabalho.launch { }
        }
        val chave = chaveDaPublicacao ?: novaChave().also { chaveDaPublicacao = it }
        _estado.update { it.copy(acaoEmVoo = true, erro = null, sucesso = null) }
        return escopoDeTrabalho.launch {
            try {
                val publicada = pedido.enviar { withTimeout(prazoMs) { publicarAPartirDaChamada(vagaId, chave, "urgencia") } }
                _estado.update {
                    it.copy(acaoEmVoo = false, vagaPublicadaId = publicada.vagaId, sucesso = TextosChamadaCasa.VAGA_PUBLICADA_SUCESSO)
                }
                recarregar()
            } catch (erro: TimeoutCancellationException) {
                _estado.update { it.copy(acaoEmVoo = false, erro = TextosChamadaCasa.ERRO) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                // Recusa do servidor é definitiva: a próxima tentativa leva chave nova.
                if (!resultadoIncerto(erro)) chaveDaPublicacao = null
                if (erro.codigo == CodigoErroAPI.VAGA_ENCERRADA) {
                    // Vaga direta cancelada, encerrada ou preenchida, ou fora da janela (RN35): o botão some e a lista é
                    // relida, porque as chamadas podem ter mudado do outro lado.
                    encerradaPeloServidor = true
                    _estado.update { it.copy(acaoEmVoo = false, vagaEncerrada = true, erro = TextosChamadaCasa.VAGA_ENCERRADA_AO_PUBLICAR) }
                    recarregar()
                } else {
                    val mensagem = when (erro.codigo) {
                        CodigoErroAPI.CAMPO_OBRIGATORIO, CodigoErroAPI.CAMPO_INVALIDO ->
                            if (erro.detalhes == "local" || erro.detalhes == "responsavel_local") {
                                TextosChamadaCasa.SEM_ENDERECO_OU_RESPONSAVEL
                            } else {
                                TextosChamadaCasa.ERRO
                            }
                        else -> TextosChamadaCasa.ERRO
                    }
                    _estado.update { it.copy(acaoEmVoo = false, erro = mensagem) }
                }
            } catch (_: SessaoMudou) {
                _estado.update { it.copy(acaoEmVoo = false, erro = PedidoDaSessao.SEM_SESSAO) }
            } catch (_: Exception) {
                _estado.update { it.copy(acaoEmVoo = false, erro = TextosChamadaCasa.ERRO) }
            }
        }
    }

    companion object {
        const val TAMANHO_DA_PAGINA = 20
        const val PAGINAS_MAXIMAS = 10
        /** As mesmas 2 h do servidor (`ChamadaDiretaViewModel.antecedenciaMinima` no iOS): com menos, só "Publicar para todos". */
        internal val ANTECEDENCIA_MINIMA_CHAMAR_OUTRA: Duration = Duration.ofHours(2)
    }
}
