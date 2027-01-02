package br.com.frila.feature.vagas.painel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.AcaoRecusada
import br.com.frila.core.rede.BuscaEncerradaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ResultadoRegistroDto
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.VagaNoPainelDto
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** As seções de Minhas vagas, na ordem em que a tela as mostra (paridade com `SecaoMinhasVagas`). */
enum class SecaoMinhasVagas(val titulo: String) {
    EM_ALERTA(TextosMinhasVagas.EM_ALERTA),
    HOJE(TextosMinhasVagas.HOJE),
    PROXIMAS(TextosMinhasVagas.PROXIMAS),
    ENCERRADAS(TextosMinhasVagas.ENCERRADAS),
}

/** Por que o painel não carregou. */
enum class ErroMinhasVagas(val mensagem: String, val podeTentarDeNovo: Boolean) {
    SEM_REDE(TextosMinhasVagas.ERRO_SEM_REDE, true),
    SEM_PERMISSAO(TextosMinhasVagas.ERRO_SEM_PERMISSAO, false),
    SESSAO_EXPIRADA(TextosMinhasVagas.ERRO_SESSAO, false),
    SEM_ESTABELECIMENTO(TextosMinhasVagas.ERRO_SEM_ESTABELECIMENTO, false),
    GENERICO(TextosMinhasVagas.ERRO_GENERICO, true),
}

/** Uma posição com turno (confirmada ou cumprida): o que a tela precisa para abrir o acompanhamento dele. */
data class TurnoDoItem(val posicaoId: String, val nomeProfissional: String?)

/** Uma vaga como a lista a mostra: o painel já lido, classificado e com as contagens feitas. */
data class ItemMinhaVaga(
    val id: String,
    val funcao: String,
    val local: String,
    val regiaoAdministrativa: String = "",
    /** `null` se o servidor mandou um instante ilegível. */
    val inicio: Instant?,
    val fim: Instant?,
    val valorCentavos: Long,
    val selecao: Boolean,
    val oculta: Boolean,
    val alertaVagaVazia: Boolean,
    val candidatosPendentes: Int,
    /** Os lugares que contam (os cancelados saem). `null` quando não sobra nenhum: aí não há contagem a mostrar. */
    val totalPosicoes: Int?,
    /** O estado dito no lugar da contagem, quando [totalPosicoes] é `null`; `null` se outra frase do cartão já o diz. */
    val estadoSemLugar: String? = null,
    val confirmadas: Int,
    val posicoesAbertas: Int,
    val emAtraso: Int,
    val secao: SecaoMinhasVagas,
    val recemPublicada: Boolean,
    /** Só vaga `publicada` tem candidatos a escolher: com pendentes, ou em modo seleção (RN24). */
    val podeVerCandidatos: Boolean,
    /** Quanto falta para o início, só quando a vaga precisa de atenção. */
    val comecaEm: Duration?,
    /** As posições com turno, para "Acompanhar turno". Vazia se ninguém foi confirmado. */
    val turnos: List<TurnoDoItem> = emptyList(),
    /** A casa ainda pode cancelar a vaga inteira: nem cancelada, nem encerrada, antes do início e sem ninguém com a presença confirmada (RN12). */
    val podeCancelar: Boolean = false,
    /** A vaga nasceu de uma chamada direta (`origem = chamada_direta`): é daqui que a casa acompanha as chamadas dela (CD-RF09). */
    val chamadaDireta: Boolean = false,
    /** Vaga encerrada, cancelada ou com o fim no passado: dá para republicar com outro horário (RF05). */
    val podeRepublicar: Boolean = false,
    /** Quantas posições a seleção deixou vazias e dá para republicar em urgência (0.2.41). Zero esconde o atalho. */
    val republicavelEmUrgencia: Int = 0,
    /** A casa parou de procurar: os lugares vazios fecharam, e nenhum reabre. */
    val buscaEncerrada: Boolean = false,
    /** Ainda há lugar em oferta, pela conta do servidor (`posicoes_abertas`), e quem abriu a tela sabe parar a busca. */
    val podePararDeProcurar: Boolean = false,
    /** O turno começou, ainda não acabou, há gente nele e nenhum lugar é mais oferecido. */
    val emAndamento: Boolean = false,
    /** A frase da vaga, ou dos lugares vazios dela, que ninguém mais consegue pegar; `null` se ainda há oferta. */
    val foraDeOferta: String? = null,
)

/**
 * Um check-in manual esperando a confirmação da casa (`Painel.checkins_pendentes`), com o que o cartão de "Presenças a confirmar"
 * mostra e o que abre o turno (paridade com `pendentes` do `AcompanhamentoViewModel` do iOS).
 */
data class PresencaAConfirmar(
    val turnoId: String,
    val vagaId: String,
    val posicaoId: String,
    val nomeProfissional: String?,
    val funcao: String,
    val inicio: Instant?,
    val fim: Instant?,
)

/** O que a última confirmação de presença no cartão deixou para a tela dizer (mesmos textos da tela do turno da casa). */
enum class AvisoDaPresenca(val mensagem: String, val erro: Boolean) {
    CONFIRMADA(TextosMinhasVagas.PRESENCA_CONFIRMADA, false),
    SITUACAO_MUDOU(TextosMinhasVagas.SITUACAO_MUDOU, true),
    NAO_ENCONTRADO(TextosMinhasVagas.ERRO_PRESENCA_NAO_ENCONTRADO, true),
    VAGA_ENCERRADA(TextosMinhasVagas.ERRO_PRESENCA_VAGA_ENCERRADA, true),
    SEM_PERMISSAO(TextosMinhasVagas.ERRO_PRESENCA_SEM_PERMISSAO, true),
    SESSAO_EXPIRADA(TextosMinhasVagas.ERRO_SESSAO, true),
    SEM_REDE(TextosMinhasVagas.ERRO_PRESENCA_SEM_REDE, true),
    GENERICO(TextosMinhasVagas.ERRO_PRESENCA_GENERICO, true),
    SEM_SESSAO(PedidoDaSessao.SEM_SESSAO, true),
}

sealed interface ListaMinhasVagas {
    data object Carregando : ListaMinhasVagas
    data object Vazio : ListaMinhasVagas
    data class Sucesso(val itens: List<ItemMinhaVaga>) : ListaMinhasVagas {
        fun daSecao(secao: SecaoMinhasVagas): List<ItemMinhaVaga> = itens.filter { it.secao == secao }
    }
    data class Erro(val erro: ErroMinhasVagas) : ListaMinhasVagas
}

/** A pergunta "Parar de procurar?" aberta para uma vaga. */
data class PerguntaDePararDeProcurar(val vagaId: String, val enviando: Boolean = false, val erro: String? = null)

/** [semVolta]: a vaga não pode mais ser cancelada, então o cartão também não oferece cancelar de novo. */
data class RecusaDeCancelarVaga(val mensagem: String, val semVolta: Boolean)

data class EstadoMinhasVagas(
    val lista: ListaMinhasVagas = ListaMinhasVagas.Carregando,
    /** Releitura com a lista já na tela (puxar para atualizar). */
    val atualizando: Boolean = false,
    /** A última releitura falhou com vagas na tela: o que aparece pode estar velho. */
    val desatualizada: Boolean = false,
    /** Os check-ins manuais que esperam a casa, na ordem do painel; o topo da tela os mostra antes das seções. */
    val presencasAConfirmar: List<PresencaAConfirmar> = emptyList(),
    /** Turnos com a confirmação em voo: o botão deles fica desligado (trava contra o toque duplo). */
    val confirmando: Set<String> = emptySet(),
    /** Turnos que o servidor recusou desde a última leitura do painel: sem botão até o painel ser relido (como o iOS). */
    val recusadas: Set<String> = emptySet(),
    val avisoDaPresenca: AvisoDaPresenca? = null,
    /** Vagas com recusa sem volta desde a última leitura do painel: fechar o aviso não devolve o "Cancelar vaga" antes de o servidor falar. */
    val semCancelar: Set<String> = emptySet(),
    /** Cancelamentos da vaga inteira que esperaram a internet e o servidor recusou, por id da vaga: o cartão mostra o aviso até a casa dispensar. */
    val recusasDeCancelar: Map<String, RecusaDeCancelarVaga> = emptyMap(),
    val pararDeProcurar: PerguntaDePararDeProcurar? = null,
) {
    /** O botão "Confirmar presença" só existe para o pendente que o servidor não recusou desde a última leitura. */
    fun podeConfirmar(turnoId: String): Boolean =
        presencasAConfirmar.any { it.turnoId == turnoId } && turnoId !in recusadas
}

/**
 * Minhas vagas do contratante: o painel do estabelecimento na janela de 365 dias para trás e para a
 * frente, em seções (RF20, RN24, UC07; paridade com `MinhasVagasViewModel` de `MinhasVagas.swift`).
 *
 * As seções são decididas aqui, como no iOS: vaga encerrada, cancelada ou com o fim no passado vai para
 * Encerradas; senão, com posição aberta na janela crítica, para Precisa de atenção; senão, Hoje se o
 * início ou o fim cai no dia de hoje em Brasília; senão Próximas se ainda não começou. A classificação
 * vale para o relógio do momento da leitura; puxar para atualizar a refaz. O painel de outro
 * estabelecimento (id diferente do pedido) é recusado, e nenhuma falha, inclusive resposta que não é
 * JSON, deixa a tela em "Carregando".
 *
 * [buscarPainel] é `ServicoVagas.painelEstabelecimento`. `escopo`: mesma razão do `PerfilViewModel`.
 */
class MinhasVagasViewModel(
    val estabelecimentoId: String,
    val nomeEstabelecimento: String? = null,
    private val vagaRecemPublicadaId: String? = null,
    private val buscarPainel: suspend (estabelecimentoId: String, de: Instant, ate: Instant) -> Result<PainelDto>,
    /** `ServicoTurnos.confirmarCheckinManual`. Nulo: o cartão de "Presenças a confirmar" não oferece confirmar. */
    private val confirmarCheckin: (suspend (turnoId: String) -> Result<ResultadoRegistroDto>)? = null,
    private val relogio: () -> Instant = Instant::now,
    private val zona: ZoneId = FUSO_DO_PAINEL,
    escopo: CoroutineScope? = null,
    /** A fila das ações sem internet, de onde vem a recusa do cancelamento da vaga. Nula: a lista não mostra recusa. */
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** `ServicoVagas.pararDeProcurar`. Nulo (a chave desligada): a lista não oferece parar de procurar. */
    private val pararDeProcurar: (suspend (vagaId: String) -> BuscaEncerradaDto)? = null,
    /** Os pedidos da sessão: o que a casa mandou por outra tela muda o painel quando termina. */
    private val envios: EnviosDaSessao? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoMinhasVagas())
    val estado: StateFlow<EstadoMinhasVagas> = _estado.asStateFlow()

    private var leitura: Job? = null

    init {
        filaDeAcoes?.let { fila -> escopoDeTrabalho.launch { fila.versao.collect { lerRecusasDeCancelar(fila) } } }
        envios?.let { registro -> escopoDeTrabalho.launch { relerQuandoOPedidoTerminar(registro) } }
    }

    /** Cancelar a vaga ou a posição terminou, saia de que tela sair: o painel à vista relê. */
    private suspend fun relerQuandoOPedidoTerminar(registro: EnviosDaSessao) {
        var noAr = emptySet<String>()
        registro.envios.collect { todos ->
            val agora = todos.filter { (chave, envio) ->
                envio.situacao == Envio.Situacao.EM_ANDAMENTO && (chave.startsWith("cancelar-vaga:") || chave.startsWith("posicao:"))
            }.keys
            if ((noAr - agora).isNotEmpty()) atualizarEmSilencio()
            noAr = agora
        }
    }

    private fun recusasDaConta(fila: FilaDeAcoes): List<AcaoRecusada> {
        val conta = contaAtual() ?: return emptyList()
        return fila.recusadas().filter { it.tipo == TipoAcaoPendente.CANCELAMENTO_VAGA && it.contaId == conta }
    }

    private fun lerRecusasDeCancelar(fila: FilaDeAcoes) {
        val recusas = recusasDaConta(fila).mapNotNull { r ->
            r.vagaId?.let {
                it to RecusaDeCancelarVaga(
                    mensagem = textoDaRecusaDeCancelarVaga(r),
                    semVolta = r.presencaConfirmada || r.codigo == CodigoErroAPI.VAGA_ENCERRADA,
                )
            }
        }.toMap()
        var recusaNova = false
        _estado.update {
            recusaNova = recusas.keys.any { vaga -> vaga !in it.recusasDeCancelar }
            it.copy(recusasDeCancelar = recusas, semCancelar = it.semCancelar + recusas.filterValues { r -> r.semVolta }.keys)
        }
        // A vaga mudou no servidor enquanto o pedido esperava a internet: relê, como nos turnos do profissional.
        if (recusaNova) relerDepoisDaRecusa()
    }

    /** A primeira carga não é cancelada (a tela ficaria em "Carregando"): espera por ela, que pode ter saído antes da mudança, e lê de novo. */
    private fun relerDepoisDaRecusa() {
        val lista = _estado.value.lista
        if (lista is ListaMinhasVagas.Sucesso || lista == ListaMinhasVagas.Vazio) {
            relerSemALeituraEmVoo()
        } else {
            leitura?.takeIf { it.isActive }?.let { carga -> escopoDeTrabalho.launch { carga.join(); atualizarEmSilencio() } }
        }
    }

    /** Fecha o aviso da recusa no cartão da vaga. A ação não volta aos reenvios. */
    fun dispensarRecusaDeCancelar(vagaId: String) {
        val fila = filaDeAcoes ?: return
        // A memória muda antes do disco: se a gravação falhar, o aviso some do mesmo jeito.
        runCatching { recusasDaConta(fila).filter { it.vagaId == vagaId }.forEach { fila.reconhecerRecusa(it.id) } }
    }

    /** Primeira leitura e "Tentar de novo". Sem efeito se já há uma leitura em voo. */
    fun carregar(): Job = iniciarLeitura()

    /** Puxar para atualizar: mantém as vagas na tela e mostra o indicador. */
    fun atualizar(): Job = iniciarLeitura()

    /**
     * Releitura automática (volta do segundo plano, push): troca as vagas sem indicador, e uma falha deixa a lista como está, sem
     * erro e sem marcá-la como desatualizada. Sem efeito com outra leitura em voo.
     */
    fun atualizarEmSilencio(): Job {
        leitura?.takeIf { it.isActive }?.let { return it }
        // Só com a lista na tela (como o iOS): em Carregando disputaria a carga e em Erro tiraria a tela do erro sem ser pedido. Com
        // outra leitura em voo a de cima devolve a própria, e por isso o estado não muda entre o começo e o fim desta.
        if (_estado.value.lista !is ListaMinhasVagas.Sucesso && _estado.value.lista != ListaMinhasVagas.Vazio) {
            return escopoDeTrabalho.launch { }
        }
        return escopoDeTrabalho.launch { ler(silencioso = true) }.also { leitura = it }
    }

    private fun iniciarLeitura(): Job {
        leitura?.takeIf { it.isActive }?.let { return it }
        _estado.update {
            when (it.lista) {
                is ListaMinhasVagas.Sucesso, ListaMinhasVagas.Vazio -> it.copy(atualizando = true)
                else -> it.copy(lista = ListaMinhasVagas.Carregando)
            }
        }
        return escopoDeTrabalho.launch { ler() }.also { leitura = it }
    }

    private suspend fun ler(silencioso: Boolean = false) {
        val agora = relogio()
        val resultado = try {
            val hoje = agora.atZone(zona)
            buscarPainel(estabelecimentoId, hoje.minusDays(JANELA_EM_DIAS).toInstant(), hoje.plusDays(JANELA_EM_DIAS).toInstant())
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            // Quem chama devolve Result, mas um lançamento escapa; sem isto a tela ficaria em "Carregando".
            Result.failure(erro)
        }
        // Uma leitura cancelada (a confirmação pede outra) não aplica o painel velho, mesmo que o `buscarPainel` não tenha parado.
        currentCoroutineContext().ensureActive()
        resultado
            .onSuccess { painel -> aplicar(painel, agora) }
            .onFailure { erro -> if (!silencioso) falhar(erro) }
    }

    private fun aplicar(painel: PainelDto, agora: Instant) {
        if (painel.estabelecimentoId != estabelecimentoId) {
            falhar(erro = null, tipo = ErroMinhasVagas.SEM_ESTABELECIMENTO)
            return
        }
        val itens = painel.vagas
            .map { it.paraItem(agora) }
            .sortedWith(
                compareBy<ItemMinhaVaga>({ !it.recemPublicada }, { it.secao }, { !it.jaTerminou(agora) })
                    // Entre as que já terminaram, a mais recente primeiro: é dali que a casa avalia. O resto, pela ordem em que começa.
                    .thenByDescending { if (it.jaTerminou(agora)) it.fim else null }
                    .thenBy(nullsLast()) { it.inicio },
            )
        _estado.update {
            it.copy(
                lista = if (itens.isEmpty()) ListaMinhasVagas.Vazio else ListaMinhasVagas.Sucesso(itens),
                atualizando = false,
                desatualizada = false,
                presencasAConfirmar = presencasAConfirmar(painel),
                recusadas = emptySet(),
                semCancelar = emptySet(),
            )
        }
    }

    /** Cada turno de `checkins_pendentes` com a vaga e a posição dele no painel; um id que o painel não traz fica de fora. */
    private fun presencasAConfirmar(painel: PainelDto): List<PresencaAConfirmar> =
        painel.checkinsPendentes.distinct().mapNotNull { turnoId ->
            painel.vagas.firstNotNullOfOrNull { vagaNoPainel ->
                vagaNoPainel.posicoes.firstOrNull { it.turnoId == turnoId }?.let { posicao ->
                    PresencaAConfirmar(
                        turnoId = turnoId,
                        vagaId = vagaNoPainel.vaga.id,
                        posicaoId = posicao.id,
                        nomeProfissional = posicao.profissional?.nome,
                        funcao = vagaNoPainel.vaga.funcao,
                        inicio = lerInstante(vagaNoPainel.vaga.inicioEm),
                        fim = lerInstante(vagaNoPainel.vaga.fimEm),
                    )
                }
            }
        }

    /** Ainda há quem confirme pelo cartão (o caminho do servidor está ligado). */
    val confirmaPeloCartao: Boolean get() = confirmarCheckin != null

    /**
     * "Confirmar presença" no cartão de "Presenças a confirmar" (`confirmar_checkin_manual`, RN22; paridade com
     * `confirmarPresenca` do `AcompanhamentoViewModel` do iOS). Um toque por turno: com a confirmação em voo, ou depois de
     * uma recusa do servidor desde a última leitura, não envia. Confirmada, o cartão sai na hora e o painel é relido.
     * `409 checkin_ja_confirmado` ou `checkin_pendente` quer dizer que o painel estava velho: o botão some e o painel é
     * relido. Qualquer outra falha deixa o botão para tentar de novo (confirmar duas vezes só devolve o 409). Como no iOS, o
     * `Job` só termina depois da releitura.
     */
    fun confirmarPresenca(turnoId: String): Job {
        val confirmar = confirmarCheckin
        if (confirmar == null) return escopoDeTrabalho.launch { }
        // A guarda e a marca "em voo" na mesma troca de estado: dois toques seguidos não passam os dois (como `candidatar`).
        var aceita = false
        _estado.update {
            aceita = it.podeConfirmar(turnoId) && turnoId !in it.confirmando
            if (aceita) it.copy(confirmando = it.confirmando + turnoId, avisoDaPresenca = null) else it
        }
        if (!aceita) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null)
        return escopoDeTrabalho.launch {
            val resultado = try {
                if (pedido == null) confirmar(turnoId) else pedido.enviar { confirmar(turnoId) }
            } catch (erro: CancellationException) {
                _estado.update { it.copy(confirmando = it.confirmando - turnoId) }
                throw erro
            } catch (erro: Exception) {
                Result.failure(erro)
            }
            resultado
                .onSuccess {
                    _estado.update {
                        it.copy(
                            confirmando = it.confirmando - turnoId,
                            presencasAConfirmar = it.presencasAConfirmar.filterNot { presenca -> presenca.turnoId == turnoId },
                            avisoDaPresenca = AvisoDaPresenca.CONFIRMADA,
                        )
                    }
                    relerSemALeituraEmVoo().join()
                }
                .onFailure { erro ->
                    val codigo = (erro as? ErroDaApi)?.codigo
                    val situacaoMudou = codigo == CodigoErroAPI.CHECKIN_JA_CONFIRMADO || codigo == CodigoErroAPI.CHECKIN_PENDENTE
                    _estado.update {
                        it.copy(
                            confirmando = it.confirmando - turnoId,
                            recusadas = if (situacaoMudou) it.recusadas + turnoId else it.recusadas,
                            avisoDaPresenca = when {
                                pedido?.avisoDeSessao(erro) != null -> AvisoDaPresenca.SEM_SESSAO
                                situacaoMudou -> AvisoDaPresenca.SITUACAO_MUDOU
                                codigo == CodigoErroAPI.NAO_ENCONTRADO -> AvisoDaPresenca.NAO_ENCONTRADO
                                codigo == CodigoErroAPI.VAGA_ENCERRADA -> AvisoDaPresenca.VAGA_ENCERRADA
                                codigo == CodigoErroAPI.SEM_PERMISSAO -> AvisoDaPresenca.SEM_PERMISSAO
                                codigo == CodigoErroAPI.NAO_AUTENTICADO -> AvisoDaPresenca.SESSAO_EXPIRADA
                                codigo == CodigoErroAPI.SEM_REDE -> AvisoDaPresenca.SEM_REDE
                                else -> AvisoDaPresenca.GENERICO
                            },
                        )
                    }
                    if (situacaoMudou) relerSemALeituraEmVoo().join()
                }
        }
    }

    /** Parar de procurar não tem volta: a tela pergunta antes. Sem efeito se a vaga não tem lugar em oferta. */
    fun perguntarSeParaDeProcurar(vagaId: String) = _estado.update { atual ->
        val pode = (atual.lista as? ListaMinhasVagas.Sucesso)?.itens?.any { it.id == vagaId && it.podePararDeProcurar } == true
        if (pode && atual.pararDeProcurar?.enviando != true) atual.copy(pararDeProcurar = PerguntaDePararDeProcurar(vagaId)) else atual
    }

    fun desistirDePararDeProcurar() = _estado.update { if (it.pararDeProcurar?.enviando == true) it else it.copy(pararDeProcurar = null) }

    /**
     * Manda a busca parar e relê o painel. `null` sem pergunta aberta ou com um envio em voo. Uma falha fica escrita na pergunta, e
     * tentar de novo não faz mal: o servidor devolve a hora da primeira vez.
     */
    fun confirmarPararDeProcurar(): Job? {
        val parar = pararDeProcurar ?: return null
        val vagaId = _estado.value.pararDeProcurar?.takeUnless { it.enviando }?.vagaId ?: return null
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(pararDeProcurar = PerguntaDePararDeProcurar(vagaId, erro = PedidoDaSessao.SEM_SESSAO)) }
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(pararDeProcurar = PerguntaDePararDeProcurar(vagaId, enviando = true)) }
        return escopoDeTrabalho.launch {
            val erro = try {
                pedido.enviar { parar(vagaId) }
                null
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                erro
            }
            _estado.update {
                if (erro == null) {
                    it.copy(pararDeProcurar = null, lista = it.lista.comABuscaEncerrada(vagaId))
                } else {
                    it.copy(pararDeProcurar = PerguntaDePararDeProcurar(vagaId, erro = pedido.avisoDeSessao(erro) ?: mensagemDaFalhaAoParar(erro)))
                }
            }
            // A vaga já tinha acabado, ou acabou de fechar os lugares: o painel na tela ficou velho.
            if (erro == null || (erro as? ErroDaApi)?.codigo == CodigoErroAPI.VAGA_ENCERRADA) relerSemALeituraEmVoo().join()
        }
    }

    /** Já mostra o resultado, sem esperar a releitura do painel (que pode falhar). */
    private fun ListaMinhasVagas.comABuscaEncerrada(vagaId: String): ListaMinhasVagas =
        if (this !is ListaMinhasVagas.Sucesso) {
            this
        } else {
            copy(itens = itens.map { if (it.id == vagaId) it.copy(buscaEncerrada = true, podePararDeProcurar = false, posicoesAbertas = 0) else it })
        }

    private fun mensagemDaFalhaAoParar(erro: Exception): String {
        val daApi = erro as? ErroDaApi ?: return TextosPararDeProcurar.INDISPONIVEL
        return when (daApi.codigo) {
            CodigoErroAPI.VAGA_ENCERRADA -> TextosPararDeProcurar.JA_ACABOU
            CodigoErroAPI.NAO_ENCONTRADO -> TextosPararDeProcurar.NAO_ENCONTRADA
            CodigoErroAPI.PERFIL_INCOMPATIVEL -> TextosPararDeProcurar.PERFIL_INCOMPATIVEL
            CodigoErroAPI.CONTA_SUSPENSA -> TextosPararDeProcurar.CONTA_SUSPENSA
            CodigoErroAPI.SEM_PERMISSAO ->
                if (daApi.detalhes == "conta_suspensa") TextosPararDeProcurar.CONTA_SUSPENSA else TextosPararDeProcurar.SEM_PERMISSAO
            CodigoErroAPI.NAO_AUTENTICADO -> TextosPararDeProcurar.SESSAO_EXPIRADA
            CodigoErroAPI.SEM_REDE -> TextosPararDeProcurar.SEM_REDE
            else -> TextosPararDeProcurar.INDISPONIVEL
        }
    }

    /**
     * Relê o painel depois de uma confirmação ou de uma recusa. Uma leitura que já estava em voo começou antes e traria o
     * pendente de volta: é cancelada e dá lugar a esta (o `geracao` do iOS). Falhar aqui deixa a lista como está.
     */
    private fun relerSemALeituraEmVoo(): Job {
        leitura?.cancel()
        _estado.update { it.copy(atualizando = false) }
        return escopoDeTrabalho.launch { ler(silencioso = true) }.also { leitura = it }
    }

    private fun falhar(erro: Throwable?, tipo: ErroMinhasVagas = tipoDoErro(erro)) {
        _estado.update {
            when (it.lista) {
                // Com vagas na tela, a falha não as apaga: avisa que podem estar velhas.
                is ListaMinhasVagas.Sucesso, ListaMinhasVagas.Vazio -> it.copy(atualizando = false, desatualizada = true)
                else -> it.copy(lista = ListaMinhasVagas.Erro(tipo), atualizando = false)
            }
        }
    }

    private fun tipoDoErro(erro: Throwable?): ErroMinhasVagas = when ((erro as? ErroDaApi)?.codigo) {
        CodigoErroAPI.SEM_REDE -> ErroMinhasVagas.SEM_REDE
        CodigoErroAPI.SEM_PERMISSAO -> ErroMinhasVagas.SEM_PERMISSAO
        CodigoErroAPI.NAO_AUTENTICADO -> ErroMinhasVagas.SESSAO_EXPIRADA
        else -> ErroMinhasVagas.GENERICO
    }

    private fun VagaNoPainelDto.paraItem(agora: Instant): ItemMinhaVaga {
        val inicio = lerInstante(vaga.inicioEm)
        val fim = lerInstante(vaga.fimEm)
        val ocupadas = posicoes.count { it.estado == POSICAO_CONFIRMADA || it.estado == POSICAO_CUMPRIDA }
        val total = posicoes.count { it.estado != POSICAO_CANCELADA }
        val fora = foraDeOferta(inicio, fim, ocupadas, agora)
        // Pedir atenção para um lugar que ninguém consegue pegar não ajuda; e a vaga sem ninguém e sem oferta acabou.
        val alerta = alertaVagaVazia && !fora && buscaEncerradaEm == null
        val secao = if (fora && ocupadas == 0) SecaoMinhasVagas.ENCERRADAS else classificarVaga(estado, inicio, fim, alerta, agora, zona)
        return ItemMinhaVaga(
            id = vaga.id,
            funcao = vaga.funcao,
            local = vaga.local,
            regiaoAdministrativa = vaga.regiaoAdministrativa,
            inicio = inicio,
            fim = fim,
            valorCentavos = vaga.valorCentavos,
            selecao = modo == MODO_SELECAO,
            oculta = oculta,
            alertaVagaVazia = alerta,
            candidatosPendentes = candidatosPendentes,
            // O lugar cancelado sai da conta: o reaberto viria duas vezes, e quem parou de procurar fechou os vazios ("1 de 1").
            // Sem nenhum que reste (vaga cancelada, ou parou sem ninguém), não há contagem: o cartão diz o estado.
            totalPosicoes = total.takeIf { it > 0 },
            estadoSemLugar = when {
                total > 0 -> null
                estado == VAGA_CANCELADA -> TextosMinhasVagas.VAGA_CANCELADA
                estado == VAGA_ENCERRADA && buscaEncerradaEm == null -> TextosMinhasVagas.VAGA_ENCERRADA
                else -> null
            },
            confirmadas = ocupadas,
            posicoesAbertas = posicoes.count { it.estado == POSICAO_ABERTA },
            emAtraso = posicoes.count { it.emAtraso },
            secao = secao,
            recemPublicada = vaga.id == vagaRecemPublicadaId,
            podeVerCandidatos = estado == VAGA_PUBLICADA && (candidatosPendentes > 0 || modo == MODO_SELECAO),
            comecaEm = if (secao == SecaoMinhasVagas.EM_ALERTA && inicio != null) Duration.between(agora, inicio) else null,
            turnos = posicoes
                .filter { it.turnoId != null && (it.estado == POSICAO_CONFIRMADA || it.estado == POSICAO_CUMPRIDA || it.estado == POSICAO_CANCELADA) }
                .map { TurnoDoItem(posicaoId = it.id, nomeProfissional = it.profissional?.nome) },
            podeCancelar = estado != VAGA_CANCELADA && estado != VAGA_ENCERRADA && inicio != null && inicio.isAfter(agora) &&
                posicoes.none { it.verificacao == PRESENCA_VERIFICADA || it.estado == POSICAO_CUMPRIDA },
            chamadaDireta = vaga.origem == ORIGEM_CHAMADA_DIRETA,
            podeRepublicar = inicio != null && fim != null &&
                (estado == VAGA_ENCERRADA || estado == VAGA_CANCELADA || !fim.isAfter(agora)),
            republicavelEmUrgencia = (republicavelEmUrgencia ?: 0).coerceAtLeast(0),
            emAndamento = (estado == VAGA_PREENCHIDA || fora) && ocupadas > 0 && inicio != null && fim != null &&
                !agora.isBefore(inicio) && agora.isBefore(fim),
            foraDeOferta = fraseForaDeOferta(fora, ocupadas, total),
            buscaEncerrada = buscaEncerradaEm != null && estado != VAGA_CANCELADA,
            podePararDeProcurar = pararDeProcurar != null && buscaEncerradaEm == null && (posicoesAbertas ?: 0) > 0,
        )
    }

    companion object {
        val FUSO_DO_PAINEL: ZoneId = ZoneId.of("America/Sao_Paulo")
        const val JANELA_EM_DIAS = 365L
        private const val MODO_SELECAO = "selecao"
        private const val ORIGEM_CHAMADA_DIRETA = "chamada_direta"
        private const val VAGA_PUBLICADA = "publicada"
        private const val VAGA_PREENCHIDA = "preenchida"
        private const val VAGA_ENCERRADA = "encerrada"
        private const val VAGA_CANCELADA = "cancelada"
        private const val POSICAO_ABERTA = "aberta"
        private const val POSICAO_CONFIRMADA = "confirmada"
        private const val POSICAO_CUMPRIDA = "cumprida"
        private const val POSICAO_CANCELADA = "cancelada"
        private const val PRESENCA_VERIFICADA = "verificado"
    }
}

/** Em Encerradas há também as canceladas de dias que ainda não chegaram. */
private fun ItemMinhaVaga.jaTerminou(agora: Instant): Boolean = secao == SecaoMinhasVagas.ENCERRADAS && fim != null && !fim.isAfter(agora)

private fun lerInstante(texto: String): Instant? = runCatching { instanteDoServidor(texto) }.getOrNull()

/**
 * Em que seção a vaga fica, no relógio [agora] (`MinhasVagasViewModel.classificar` do iOS). Instante
 * ilegível não tem o que mostrar como atual: vai para Encerradas.
 */
internal fun classificarVaga(
    estado: String,
    inicio: Instant?,
    fim: Instant?,
    alertaVagaVazia: Boolean,
    agora: Instant,
    zona: ZoneId,
): SecaoMinhasVagas {
    if (inicio == null || fim == null) return SecaoMinhasVagas.ENCERRADAS
    if (estado == "encerrada" || estado == "cancelada" || !fim.isAfter(agora)) return SecaoMinhasVagas.ENCERRADAS
    if (alertaVagaVazia) return SecaoMinhasVagas.EM_ALERTA
    val hoje = agora.atZone(zona).toLocalDate()
    if (inicio.atZone(zona).toLocalDate() == hoje || fim.atZone(zona).toLocalDate() == hoje) return SecaoMinhasVagas.HOJE
    if (inicio.isAfter(agora)) return SecaoMinhasVagas.PROXIMAS
    return SecaoMinhasVagas.ENCERRADAS
}
