package br.com.frila.feature.turnos

import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoCancelamento
import br.com.frila.core.dominio.modelo.RegraCancelamentoTurno
import br.com.frila.core.dominio.modelo.TextosDoCancelamento
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.AcaoRecusada
import br.com.frila.core.rede.FilaDeAcoes
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.EventoDeTelemetria
import java.io.IOException
import java.time.Instant
import br.com.frila.core.rede.Envio
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.RepositorioTurnos
import br.com.frila.core.rede.ResultadoTurnos
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TurnoDto
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val CANCELAMENTO_NA_FILA = TextosDoCancelamento.NA_FILA_SEM_CONEXAO
/** Texto do Jurídico, caractere por caractere: a recusa não pode parecer ordem de ficar no local. */
internal const val CANCELAMENTO_PRESENCA_CONFIRMADA =
    "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. " +
        "Isso não obriga você a ficar no local. Em caso de perigo, saia e ligue 190.\n\n" +
        "Se houve um problema, toque em \"Pedir ajuda com o turno\"."
internal const val CANCELAMENTO_RECUSADO = "O cancelamento não foi aceito. Atualize a tela e tente de novo."

private val ESTADOS_AGENDADOS = setOf("confirmada")
private val ESTADOS_HISTORICO = setOf("cumprida", "cancelada")
private const val SEM_CONEXAO = "Sem conexão. Verifique sua internet e tente de novo."

/**
 * Meus turnos (RF13/RF14/RF15/RNF06): separa Agendados de Histórico pelo campo `estado` do
 * turno. RN12: o turno cancelado continua na lista (vem de `:core:rede` sem filtro) — aqui ele
 * só é roteado para a aba Histórico, nunca descartado.
 *
 * `escopo`: ver nota em `br.com.frila.feature.entrada.entrada.EntradaViewModel` sobre por que
 * testes injetam um escopo próprio em vez de depender de `viewModelScope`/`Dispatchers.Main`.
 */
class MeusTurnosViewModel(
    private val servicoTurnos: ServicoTurnos,
    private val relogio: Clock = Clock.systemUTC(),
    escopo: CoroutineScope? = null,
    private val filaDeAcoes: FilaDeAcoes? = null,
    private val contaAtual: () -> String? = { null },
    /** A sessão de quem toca, lida da credencial; o app sempre a informa. Nula, a tela não exige sessão. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    /** Uma linha que não virou item (início ilegível, campo ausente) fica de fora da tela; recebe o id do turno, só para o log. */
    private val registrarLinhaDescartada: (turnoId: String) -> Unit = {},
    /** O responsável do local de cada vaga agendada, lido por `detalhe_vaga` e guardado na sessão. Sem ele, nada é lido. */
    private val quemRecebeDasVagas: QuemRecebeDasVagas? = null,
    /** T-008: cache offline de turnos por conta (só sem rede, expira 24 h após o fim, apaga ao sair/trocar). */
    private val repositorioTurnos: RepositorioTurnos? = null,
    /** Os pedidos da sessão, que não morrem com a tela. Sem ele, o pedido vive no escopo desta tela. */
    envios: EnviosDaSessao? = null,
    /** O que a sessão leu de cada turno. */
    private val registros: RegistrosEmAndamento? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoMeusTurnos())
    val estado: StateFlow<EstadoMeusTurnos> = _estado.asStateFlow()

    private var contaObservada = contaAtual()
    private val registro = envios ?: EnviosDaSessao(escopoDeTrabalho)

    @Volatile private var telaAVista = true

    fun aTelaAbriu() {
        telaAVista = true
    }

    /** Coberta por outra tela, uma recusa nova não relê a lista: a tela relê quando volta. */
    fun aTelaSaiu() {
        telaAVista = false
    }

    init {
        registros?.let { sessao ->
            escopoDeTrabalho.launch {
                sessao.turnos.collect { turnos ->
                    val locais = turnos.mapNotNull { (id, turno) -> turno.local?.let { id to it } }.toMap()
                    _estado.update { it.copy(locais = locais) }
                }
            }
        }
        repositorioTurnos?.observarInvalidacao {
            // Carregando, e não vazio: a tela que ainda estiver aberta não anuncia que não há turno.
            _estado.update { EstadoMeusTurnos() }
        }
        val vistos = mutableSetOf<Envio>()
        var anteriores = emptyMap<String, Envio>()
        escopoDeTrabalho.launch {
            registro.envios.collect { todos ->
                val antes = anteriores
                anteriores = todos
                (antes - todos.keys).forEach { (chave, envio) -> if (chave.startsWith(CANCELAR)) saiu(chave, envio) }
                todos.forEach { (chave, envio) ->
                    if (chave.startsWith(CANCELAR) && vistos.add(envio)) mostrar(chave, envio, antes[chave])
                }
            }
        }
        filaDeAcoes?.let { fila ->
            escopoDeTrabalho.launch {
                fila.versao.collect {
                    reconciliarComAFila()
                    mostrarOQueASessaoSabe()
                }
            }
        }
    }

    /** Um envio guardado que o servidor aceitou muda a lista da sessão sem leitura nenhuma: a tela à vista mostra o que ela sabe. */
    private suspend fun mostrarOQueASessaoSabe() {
        if (!comListaNaTela()) return
        val turnos = repositorioTurnos?.jaSabidos() ?: return
        // A linha ruim já foi registrada pela leitura que a trouxe: a fila muda muitas vezes com a mesma lista.
        val semRegistrar: (String) -> Unit = {}
        val agendados = agendadosDe(turnos, semRegistrar)
        val historicoCompleto = itensDe(turnos, ESTADOS_HISTORICO, semRegistrar)
        _estado.update {
            if (!it.comListaNaTela()) return@update it
            it.copy(
                status = if (turnos.isEmpty()) StatusMeusTurnos.VAZIO else StatusMeusTurnos.SUCESSO,
                naoLidos = naoLidos(turnos, agendados + historicoCompleto),
                agendados = agendados,
                historicoCompleto = historicoCompleto,
            )
        }
    }

    private fun reconciliarComAFila() {
        val fila = filaDeAcoes ?: return
        val conta = contaAtual()
        if (conta != contaObservada) {
            contaObservada = conta
            _estado.update { it.copy(cancelamento = null, mensagemFeedback = null, recusasDeCancelar = emptyMap()) }
        }
        if (conta == null) return
        var recusaNova = false
        synchronized(fila) {
            val recusas = fila.recusadas()
                .filter { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO && it.contaId == conta }
                .mapNotNull { r -> r.turnoId?.let { it to RecusaDeCancelarTurno(textoDaRecusa(r), semVolta = r.presencaConfirmada) } }
                .toMap()
            _estado.update { anterior ->
                recusaNova = recusas.keys.any { it !in anterior.recusasDeCancelar }
                val e = anterior.copy(recusasDeCancelar = recusas + falhasNoCartao())
                val c = e.cancelamento ?: return@update e
                val pendente = fila.pendentes().any { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO && it.alvoId == c.turno.posicaoId && it.contaId == conta }
                val recusa = recusas[c.turno.turnoId]
                val motivo = recusa?.mensagem
                val recusada = recusa != null
                val semVolta = recusa?.semVolta == true
                when {
                    pendente -> e.copy(cancelamento = c.copy(naFila = true, enviando = false, mensagemErro = CANCELAMENTO_NA_FILA))
                    recusada && c.naFila -> e.copy(cancelamento = EstadoCancelamentoTurno(c.turno, c.contaComoFalta, mensagemErro = motivo, semVolta = semVolta))
                    recusada -> e.copy(cancelamento = c.copy(mensagemErro = motivo, semVolta = semVolta))
                    c.naFila -> e.copy(cancelamento = null, mensagemFeedback = "Cancelamento enviado.")
                    else -> e
                }
            }
        }
        // O turno mudou no servidor enquanto o pedido esperava a internet: relê, como na recusa direta, para o cartão mostrar a chegada.
        if (recusaNova && telaAVista) atualizarSemPiscar()
    }

    private fun textoDaRecusa(recusa: AcaoRecusada): String =
        if (recusa.presencaConfirmada) CANCELAMENTO_PRESENCA_CONFIRMADA else CANCELAMENTO_RECUSADO

    /** Fecha o aviso da recusa no cartão do turno. A ação não volta aos reenvios. */
    fun dispensarRecusaDeCancelar(turnoId: String) {
        registro.esquecer(CANCELAR + turnoId)
        _estado.update { it.copy(recusasDeCancelar = it.recusasDeCancelar - turnoId) }
        reconhecerRecusas(turnoId, contaAtual())
    }

    /** As falhas que o registro guarda, para o cartão de quem saiu da tela antes da resposta. */
    private fun falhasNoCartao(): Map<String, RecusaDeCancelarTurno> = registro.envios.value.values
        .filter { it.situacao == Envio.Situacao.FALHOU }.mapNotNull { it.dado as? EstadoCancelamentoTurno }
        .associate { it.turno.turnoId to RecusaDeCancelarTurno(it.mensagemErro.orEmpty(), it.semVolta) }

    /** O que o registro diz de um cancelamento: a folha aberta dele o mostra; fechada, a falha vai ao cartão. */
    private fun mostrar(chave: String, envio: Envio, antes: Envio?) {
        if (envio.dono !== this) {
            aplicar(envio)
            // O pedido de outra tela falhou com esta olhando: o que o servidor tem agora vale mais que a falha.
            if (antes?.situacao == Envio.Situacao.EM_ANDAMENTO && envio.situacao == Envio.Situacao.FALHOU) atualizarSemPiscar()
        }
        // Mostrado o aceite, ele sai do registro: daí em diante vale o que for lido.
        if (envio.situacao == Envio.Situacao.ACEITO) registro.esquecer(chave)
    }

    /** O pedido de outra tela acabou sem nada a guardar (foi para a fila, ou o turno lido já mudou): a folha sai do "Enviando" e relê. */
    private fun saiu(chave: String, envio: Envio) {
        if (envio.dono === this || envio.situacao != Envio.Situacao.EM_ANDAMENTO) return
        val turnoId = chave.removePrefix(CANCELAR)
        _estado.update { e ->
            val folha = e.cancelamento?.takeIf { it.turno.turnoId == turnoId && it.enviando } ?: return@update e
            e.copy(cancelamento = folha.copy(enviando = false))
        }
        reconciliarComAFila()
        atualizarSemPiscar()
    }

    private fun aplicar(envio: Envio) = _estado.update { e ->
        when (val dado = envio.dado) {
            is CancelamentoAceito -> e.comCancelado(dado)
            is EstadoCancelamentoTurno -> when {
                e.cancelamento?.turno?.turnoId == dado.turno.turnoId -> e.copy(cancelamento = dado)
                envio.situacao == Envio.Situacao.FALHOU -> e.copy(recusasDeCancelar = e.recusasDeCancelar + falhasNoCartao())
                else -> e
            }
            else -> e
        }
    }

    private fun EstadoMeusTurnos.comCancelado(aceito: CancelamentoAceito): EstadoMeusTurnos {
        val cancelado = aceito.turno.copy(estado = "cancelada")
        return copy(
            agendados = agendados.filterNot { it.turnoId == cancelado.turnoId },
            historicoCompleto = listOf(cancelado) + historicoCompleto.filterNot { it.turnoId == cancelado.turnoId },
            cancelamento = cancelamento?.takeUnless { it.turno.turnoId == cancelado.turnoId },
            mensagemFeedback = if (aceito.falta) {
                "Turno cancelado e registrado como falta."
            } else {
                "Turno cancelado sem penalidade de reputação."
            },
        )
    }

    private fun reconhecerRecusas(turnoId: String, conta: String?) {
        val fila = filaDeAcoes ?: return
        // A memória muda antes do disco: se a gravação falhar, o aviso some do mesmo jeito.
        runCatching {
            fila.recusadas().filter { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO && it.turnoId == turnoId && it.contaId == conta }
                .forEach { fila.reconhecerRecusa(it.id) }
        }
    }

    private fun guardarNaFila(
        c: EstadoCancelamentoTurno, motivo: String, toque: Instant, conta: String?, pedido: PedidoDaSessao,
    ): Boolean {
        val fila = filaDeAcoes ?: return false
        val geracao = pedido.geracaoDaFila ?: return false
        if (conta == null || contaAtual() != conta || !pedido.aindaVale()) return false
        return try {
            synchronized(fila) {
                val existe = fila.pendentes().any { it.tipo == TipoAcaoPendente.CANCELAMENTO_POSICAO && it.alvoId == c.turno.posicaoId && it.contaId == conta }
                if (!existe) {
                    val acao = AcaoPendente(TipoAcaoPendente.CANCELAMENTO_POSICAO, conta, toque.toString(),
                        turnoId = c.turno.turnoId, alvoId = c.turno.posicaoId, motivo = motivo)
                    if (!fila.enfileirar(acao, geracao)) return false
                    registrarEvento(EventoDeTelemetria.ACAO_ENFILEIRADA_OFFLINE, null, c.turno.turnoId)
                }
                _estado.update { it.copy(cancelamento = it.cancelamento?.copy(naFila = true, enviando = false, mensagemErro = CANCELAMENTO_NA_FILA)) }
            }
            true
        } catch (_: IOException) { false }
    }

    private suspend fun lerTurnos(): ResultadoTurnos =
        (repositorioTurnos?.listar() ?: ResultadoTurnos(servicoTurnos.listarMeusTurnos(), emCache = false)).also { lido ->
            // O turno lido já diz cancelado: o que o registro guardava dele, e o aviso de falha na tela, saíram de cena.
            lido.turnos.filter { it.estado == "cancelada" }.forEach { turno ->
                val falhou = registro.de(CANCELAR + turno.id)?.situacao == Envio.Situacao.FALHOU
                registro.esquecer(CANCELAR + turno.id)
                if (falhou) {
                    _estado.update {
                        it.copy(
                            recusasDeCancelar = it.recusasDeCancelar - turno.id,
                            cancelamento = it.cancelamento?.takeUnless { folha -> folha.turno.turnoId == turno.id },
                        )
                    }
                }
            }
        }

    fun carregar(): Job {
        _estado.update { it.copy(status = StatusMeusTurnos.CARREGANDO, mensagemErro = null) }
        return escopoDeTrabalho.launch {
            try {
                val resultado = lerTurnos()
                val turnos = resultado.turnos
                val agendados = agendadosDe(turnos)
                val historicoCompleto = itensDe(turnos, ESTADOS_HISTORICO)

                _estado.update {
                    it.copy(
                        status = if (turnos.isEmpty()) StatusMeusTurnos.VAZIO else StatusMeusTurnos.SUCESSO,
                        naoLidos = naoLidos(turnos, agendados + historicoCompleto),
                        agendados = agendados,
                        historicoCompleto = historicoCompleto,
                        paginaHistorico = 1,
                        emCache = resultado.emCache,
                        mensagemErro = SEM_CONEXAO.takeIf { resultado.semRede },
                    )
                }
                if (resultado.lidaAgora()) {
                    completarQuemRecebe(agendados) // depois de a lista aparecer: o detalhe não atrasa a tela
                }
            } catch (erro: ErroDaApi) {
                _estado.update { it.copy(status = StatusMeusTurnos.ERRO, mensagemErro = mensagemDeErro(erro)) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                // Resposta que não decodifica (campo que o servidor omitiu, HTML de portal) não é ErroDaApi:
                // sem isto a tela ficava em "carregando" e a exceção subia crua.
                _estado.update {
                    it.copy(
                        status = StatusMeusTurnos.ERRO,
                        mensagemErro = TextosMeusTurnos.FALHA_AO_CARREGAR,
                    )
                }
            }
        }
    }

    fun tentarNovamente(): Job = carregar()

    /** Toda mudança que o servidor aceitou vale para a lista da sessão, e não só para o que esta tela mostra. */
    private suspend fun aceitarNaSessao(daGeracao: Long?, turnoId: String, mudar: (TurnoDto) -> TurnoDto) {
        if (daGeracao != null) repositorioTurnos?.aceitar(daGeracao, turnoId, mudar)
    }

    /**
     * Os itens dos turnos nos [estados]. Uma linha que não mapeia (início ilegível, campo ausente) é descartada e registrada, e as outras
     * seguem: antes um único turno ruim lançava e derrubava a tela inteira em ERRO. Mesmo critério de `MinhasCandidaturasViewModel`.
     */
    private fun itensDe(
        turnos: List<TurnoDto>,
        estados: Set<String>,
        registrar: (turnoId: String) -> Unit = registrarLinhaDescartada,
    ): List<ItemTurno> =
        turnos.filter { it.estado in estados }.mapNotNull { dto ->
            runCatching { dto.paraItem() }.getOrElse { erro ->
                if (erro is CancellationException) throw erro
                registrar(dto.id)
                null
            }
        }

    /** Os agendados, já com o responsável que o cache da sessão conhece (sem rede): a releitura não faz o nome piscar nem voltar à casa. */
    private fun agendadosDe(turnos: List<TurnoDto>, registrar: (turnoId: String) -> Unit = registrarLinhaDescartada): List<ItemTurno> {
        val cache = quemRecebeDasVagas
        return itensDe(turnos, ESTADOS_AGENDADOS, registrar).map { item ->
            val lido = cache?.noCache(item.vagaId)
            item.copy(quemRecebe = item.quemRecebe ?: lido?.valor, observacoes = item.observacoes ?: lido?.observacoes)
        }
    }

    /**
     * Lê o responsável do local e as observações das vagas agendadas que o cache ainda não conhece, em paralelo, e o põe nos itens quando chega. SÓ os
     * agendados: o histórico não mostra o dado e não paga a leitura. Falha nenhuma sobe daqui (a tela cai no nome da casa).
     */
    private suspend fun completarQuemRecebe(agendados: List<ItemTurno>) {
        val cache = quemRecebeDasVagas ?: return
        val faltam = agendados.filter { it.vagaId.isNotEmpty() && cache.noCache(it.vagaId) == null }.map { it.vagaId }.distinct()
        if (faltam.isEmpty()) return
        val lidos = coroutineScope { faltam.map { id -> async { id to cache.de(id) } }.awaitAll() }
            .filter { (_, lido) -> lido != null && (lido.valor != null || lido.observacoes != null) }.toMap()
        if (lidos.isEmpty()) return
        _estado.update { e ->
            e.copy(agendados = e.agendados.map { item -> lidos[item.vagaId]?.let { item.copy(quemRecebe = it?.valor, observacoes = it?.observacoes) } ?: item })
        }
    }

    /** Lida da rede agora, e não a lista que a sessão já tinha nem a cópia do aparelho. */
    private fun ResultadoTurnos.lidaAgora() = !emCache && !semRede

    /** Os turnos da resposta que não viraram item (linha ilegível ou estado que o app não conhece), com a aba onde faltariam. */
    private fun naoLidos(turnos: List<TurnoDto>, itens: List<ItemTurno>): Map<String, AbaDeTurnos> {
        val lidos = itens.mapTo(HashSet()) { it.turnoId }
        return turnos.filterNot { it.id in lidos }
            .associate { it.id to if (it.estado in ESTADOS_HISTORICO) AbaDeTurnos.HISTORICO else AbaDeTurnos.AGENDADOS }
    }

    private fun comListaNaTela(): Boolean = _estado.value.comListaNaTela()

    private fun EstadoMeusTurnos.comListaNaTela() = status == StatusMeusTurnos.SUCESSO || status == StatusMeusTurnos.VAZIO

    /**
     * Relê os turnos sem trocar a lista pelo esqueleto de carregamento: a tela que espera o `fim` previsto para liberar a avaliação
     * (#672) não pode piscar nem perder o que mostra. Uma falha deixa a lista como está. Só com a lista na tela (SUCESSO ou VAZIO), como o
     * iOS: em CARREGANDO disputaria a carga, e em ERRO tiraria a tela do erro sem limpar a mensagem.
     */
    fun atualizarSemPiscar(): Job = escopoDeTrabalho.launch {
        if (!comListaNaTela()) return@launch
        try {
            val resultado = lerTurnos()
            val turnos = resultado.turnos
            val agendados = agendadosDe(turnos)
            val historicoCompleto = itensDe(turnos, ESTADOS_HISTORICO)
            _estado.update {
                // A carga ou um erro pode ter começado durante a leitura: quem manda na tela agora não é esta releitura.
                if (!it.comListaNaTela()) return@update it
                it.copy(
                    status = if (turnos.isEmpty()) StatusMeusTurnos.VAZIO else StatusMeusTurnos.SUCESSO,
                    naoLidos = naoLidos(turnos, agendados + historicoCompleto),
                    // Sem rede a releitura que a pessoa não pediu não tira nem põe aviso.
                    mensagemErro = if (resultado.semRede) it.mensagemErro else null,
                    agendados = agendados,
                    historicoCompleto = historicoCompleto,
                    emCache = resultado.emCache,
                )
            }
            if (resultado.lidaAgora()) {
                completarQuemRecebe(agendados)
            }
        } catch (erro: CancellationException) {
            throw erro
        } catch (_: Exception) {
            // Segue com o que já está na tela.
        }
    }

    /**
     * RF16: libera a próxima fatia de [TAMANHO_PAGINA_HISTORICO] itens do histórico já carregado
     * em memória (o backend não tem `limit`/`offset`, MEDIDO em `20260924220000_meus_turnos.sql`
     * — a paginação aqui é só sobre o que já chegou). Guard clause evita trabalho duplicado
     * quando a lista já terminou ou uma página já está a caminho — o gatilho de scroll pode
     * disparar várias vezes antes da UI recompor.
     */
    fun carregarMaisHistorico(): Job? {
        val atual = _estado.value
        if (!atual.temMaisHistorico || atual.carregandoMaisHistorico) return null

        _estado.update { it.copy(carregandoMaisHistorico = true) }
        return escopoDeTrabalho.launch {
            _estado.update { it.copy(paginaHistorico = it.paginaHistorico + 1, carregandoMaisHistorico = false) }
        }
    }

    /**
     * Pull-to-refresh (RF16): busca a lista de novo na rede e reseta a paginação do histórico
     * para a primeira página — o mesmo comportamento de abrir a tela do zero.
     */
    fun atualizar(): Job {
        _estado.update { it.copy(atualizando = true, mensagemErro = null) }
        return escopoDeTrabalho.launch {
            try {
                val resultado = lerTurnos()
                val turnos = resultado.turnos
                val agendados = agendadosDe(turnos)
                val historicoCompleto = itensDe(turnos, ESTADOS_HISTORICO)

                _estado.update {
                    it.copy(
                        status = if (turnos.isEmpty()) StatusMeusTurnos.VAZIO else StatusMeusTurnos.SUCESSO,
                        naoLidos = naoLidos(turnos, agendados + historicoCompleto),
                        agendados = agendados,
                        historicoCompleto = historicoCompleto,
                        paginaHistorico = 1,
                        emCache = resultado.emCache,
                        mensagemErro = SEM_CONEXAO.takeIf { resultado.semRede },
                    )
                }
                if (resultado.lidaAgora()) {
                    completarQuemRecebe(agendados)
                }
            } catch (erro: ErroDaApi) {
                _estado.update { it.copy(mensagemErro = mensagemDeErro(erro)) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                _estado.update { it.copy(mensagemErro = "Não foi possível atualizar seus turnos. Tente de novo em instantes.") }
            } finally {
                _estado.update { it.copy(atualizando = false) }
            }
        }
    }

    fun aoSelecionarAba(aba: AbaDeTurnos) {
        _estado.update { it.copy(abaSelecionada = aba) }
    }

    fun abrirCancelamento(turno: ItemTurno) {
        // Quem volta ao turno vê o andamento ou a falha do pedido que já saiu.
        val doRegistro = registro.de(CANCELAR + turno.turnoId)?.dado as? EstadoCancelamentoTurno
        _estado.update {
            it.copy(
                cancelamento = doRegistro ?: EstadoCancelamentoTurno(
                    turno = turno,
                    contaComoFalta = RegraCancelamentoTurno.contaComoFalta(turno.inicio, relogio.instant()),
                ),
            )
        }
        reconciliarComAFila()
    }

    fun selecionarMotivo(motivo: MotivoCancelamento) {
        _estado.update { atual ->
            val cancelamento = atual.cancelamento?.takeUnless { it.naFila } ?: return@update atual
            atual.copy(
                cancelamento = cancelamento.copy(
                    motivoSelecionado = motivo,
                    mensagemErro = null,
                ),
            )
        }
    }

    fun atualizarDetalhes(texto: String) {
        _estado.update { atual ->
            val cancelamento = atual.cancelamento?.takeUnless { it.naFila } ?: return@update atual
            atual.copy(cancelamento = cancelamento.copy(detalhes = texto, mensagemErro = null))
        }
    }

    fun fecharCancelamento() {
        // Fechar a folha é ter visto o que ela dizia.
        _estado.value.cancelamento?.takeUnless { it.enviando }?.turno?.turnoId?.let { turnoId ->
            registro.esquecer(CANCELAR + turnoId)
            _estado.update { it.copy(recusasDeCancelar = it.recusasDeCancelar - turnoId) }
        }
        _estado.update { atual ->
            if (atual.cancelamento?.enviando == true) atual else atual.copy(cancelamento = null)
        }
    }

    fun confirmarCancelamento(): Job? {
        reconciliarComAFila()
        val cancelamento = _estado.value.cancelamento ?: return null
        val motivo = cancelamento.motivoCompleto
        if (!cancelamento.podeConfirmar || motivo == null) return null
        // Colhido no toque, antes de qualquer espera: o pedido sai sabendo de quem é.
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, filaDeAcoes) ?: run {
            _estado.update { it.copy(cancelamento = cancelamento.copy(mensagemErro = PedidoDaSessao.SEM_SESSAO)) }
            return null
        }
        val toque = relogio.instant()
        val conta = pedido.conta ?: contaAtual()
        reconhecerRecusas(cancelamento.turno.turnoId, conta)
        val emVoo = cancelamento.copy(enviando = true, mensagemErro = null)
        _estado.update { it.copy(cancelamento = emVoo, recusasDeCancelar = it.recusasDeCancelar - emVoo.turno.turnoId) }

        val sessaoDoPedido = repositorioTurnos?.geracaoDaSessao()
        return registro.enviar(CANCELAR + cancelamento.turno.turnoId, this, emVoo) {
            fun falhou(mensagem: String, semVolta: Boolean = false): Envio {
                val falha = emVoo.copy(enviando = false, mensagemErro = mensagem, semVolta = semVolta)
                _estado.update { it.copy(cancelamento = it.cancelamento?.copy(enviando = false, mensagemErro = mensagem, semVolta = semVolta)) }
                return Envio(Envio.Situacao.FALHOU, falha)
            }
            try {
                val resultado = pedido.enviar { servicoTurnos.cancelarPosicao(cancelamento.turno.posicaoId, motivo) }
                // O aceite do servidor entra primeiro na lista, que confere a própria geração.
                aceitarNaSessao(sessaoDoPedido, cancelamento.turno.turnoId) { it.copy(estado = "cancelada") }
                // A resposta vale na sessão do toque.
                if (!pedido.aindaVale()) {
                    _estado.update { it.copy(cancelamento = null) }
                    return@enviar null
                }
                val aceito = CancelamentoAceito(cancelamento.turno, resultado.falta)
                _estado.update { it.comCancelado(aceito) }
                Envio(Envio.Situacao.ACEITO, aceito)
            } catch (erro: ErroDaApi) {
                if (erro.codigo == CodigoErroAPI.SEM_REDE && guardarNaFila(cancelamento, motivo, toque, conta, pedido)) return@enviar null
                val aviso = pedido.avisoDeSessao(erro)
                val fim = falhou(aviso ?: mensagemDeErroCancelamento(erro), semVolta = aviso == null && erro.detalhes == "presenca_confirmada")
                // O turno mudou no servidor: relê para o cartão atrás do aviso não oferecer o cancelamento de novo.
                if (aviso == null && erro.codigo == CodigoErroAPI.POSICAO_NAO_CANCELAVEL) atualizarSemPiscar().join()
                fim
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                falhou(pedido.avisoDeSessao(erro) ?: "Não foi possível cancelar o turno. Tente novamente.")
            }
        }
    }

    /**
     * L2-1 (US14, RF12): "Estou a caminho" — `avisar_a_caminho`, idempotente no servidor. Só dentro da janela e sem aviso
     * nem check-in ([podeAvisarACaminho]); um envio por vez. Devolve `null` quando não envia. A recusa vira texto do Frila
     * em [EstadoMeusTurnos.erroACaminho], e nenhuma falha deixa o botão em "avisando".
     */
    fun avisarACaminho(turno: ItemTurno): Job? {
        val atual = _estado.value
        if (atual.avisandoACaminho != null || !podeAvisarACaminho(turno, relogio.instant())) return null
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erroACaminho = ErroDoACaminho(turno.turnoId, PedidoDaSessao.SEM_SESSAO)) }
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(avisandoACaminho = turno.turnoId, erroACaminho = null) }

        val sessaoDoPedido = repositorioTurnos?.geracaoDaSessao()
        return escopoDeTrabalho.launch {
            try {
                val resultado = pedido.enviar { servicoTurnos.avisarACaminho(turno.turnoId) }
                aceitarNaSessao(sessaoDoPedido, turno.turnoId) { it.copy(aCaminhoEm = resultado.aCaminhoEm) }
                val quando = instanteDoServidor(resultado.aCaminhoEm)
                _estado.update { tela ->
                    tela.copy(
                        avisandoACaminho = null,
                        agendados = tela.agendados.map { if (it.turnoId == turno.turnoId) it.copy(aCaminhoEm = quando) else it },
                    )
                }
            } catch (erro: ErroDaApi) {
                val mensagem = pedido.avisoDeSessao(erro) ?: mensagemDeErroACaminho(erro)
                _estado.update { it.copy(avisandoACaminho = null, erroACaminho = ErroDoACaminho(turno.turnoId, mensagem)) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: Exception) {
                // Resposta que não decodifica (HTML de portal, campo omitido) não é ErroDaApi: nunca o corpo cru (RN15).
                val mensagem = pedido.avisoDeSessao(erro) ?: TextosACaminho.ERRO_GENERICO
                _estado.update { it.copy(avisandoACaminho = null, erroACaminho = ErroDoACaminho(turno.turnoId, mensagem)) }
            }
        }
    }

    fun consumirFeedback() {
        _estado.update { it.copy(mensagemFeedback = null) }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo.name) {
        "SEM_REDE" -> SEM_CONEXAO
        else -> TextosMeusTurnos.FALHA_AO_CARREGAR
    }

    /** `avisar_a_caminho`: `422 a_caminho_fora_da_janela`, `403` (conta suspensa vem em `details`) e sem rede têm texto próprio. */
    private fun mensagemDeErroACaminho(erro: ErroDaApi): String = when {
        erro.codigo == CodigoErroAPI.A_CAMINHO_FORA_DA_JANELA -> TextosACaminho.ERRO_FORA_DA_JANELA
        erro.codigo == CodigoErroAPI.SEM_REDE -> TextosACaminho.ERRO_SEM_REDE
        erro.codigo == CodigoErroAPI.CONTA_SUSPENSA ||
            (erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhes == "conta_suspensa") -> TextosACaminho.ERRO_CONTA_SUSPENSA
        else -> TextosACaminho.ERRO_GENERICO
    }

    private fun mensagemDeErroCancelamento(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.POSICAO_NAO_CANCELAVEL ->
            if (erro.detalhes == "presenca_confirmada") {
                CANCELAMENTO_PRESENCA_CONFIRMADA
            } else {
                "Este turno não pode mais ser cancelado. Volte para ver como ele está."
            }
        CodigoErroAPI.CAMPO_INVALIDO, CodigoErroAPI.CAMPO_OBRIGATORIO ->
            "O motivo não foi aceito. Revise o texto e tente novamente."
        CodigoErroAPI.SEM_REDE -> "Sem conexão. O cancelamento não foi enviado."
        else -> "Não foi possível cancelar o turno. Tente novamente."
    }
}

private const val CANCELAR = "cancelar-turno:"

/** O cancelamento que o servidor aceitou, como o registro o guarda. */
private class CancelamentoAceito(val turno: ItemTurno, val falta: Boolean)
