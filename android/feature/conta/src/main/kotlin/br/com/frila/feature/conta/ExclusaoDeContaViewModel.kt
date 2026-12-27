package br.com.frila.feature.conta

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ExclusaoDeContaDto
import br.com.frila.core.rede.SessaoDaExclusaoMudou
import br.com.frila.core.rede.SituacaoDaConta
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado da tela de exclusão de conta. `resultado` só existe com a resposta do servidor; [concluida] diz se a conta foi excluída. */
data class EstadoExclusaoDeConta(
    val confirmouConsequencias: Boolean = false,
    val excluindo: Boolean = false,
    val mensagemErro: String? = null,
    val resultado: ExclusaoDeContaDto? = null,
    /** A resposta se perdeu, e o Auth confirmou que a conta não existe mais: excluída, sem o resumo do servidor. */
    val excluidaSemResumo: Boolean = false,
    /** A conta foi excluída, mas o aparelho já está em outra: a tela avisa e ninguém é tirado da sessão nova. */
    val outraContaNoAparelho: Boolean = false,
    /** Os turnos futuros que a exclusão cancelaria (só do profissional; a casa vem em outro PR). Não condiciona [podeExcluir]. */
    val turnosFuturos: TurnosFuturosDaExclusao = TurnosFuturosDaExclusao.NaoConsultados,
) {
    val concluida: Boolean get() = resultado != null || excluidaSemResumo
    val podeExcluir: Boolean get() = confirmouConsequencias && !excluindo && !concluida
}

/**
 * Exclusão definitiva de conta (RF25/RN15/RNF08, UC16, LGPD art. 18, VI). O contrato de
 * `/functions/v1/excluir-conta` só aceita `confirmar: true`; não há campo de motivo, então a tela
 * não coleta um.
 *
 * [excluir] é a chamada de rede (`ServicoPerfil.excluirConta`). [aoConcluir] roda uma vez, só
 * depois do sucesso, e é onde o chamador limpa a sessão local (só a da conta excluída): nunca antes,
 * porque uma recusa (ex.: `409 administrador_unico`) deixa a conta de pé e a sessão precisa
 * continuar valendo.
 *
 * Falha não quer dizer conta de pé: a exclusão pode ter acontecido com a resposta perdida, ou por um pedido anterior (repetir
 * dá 401). Antes de dizer que falhou, a tela pergunta a [conferirConta].
 *
 * `escopo`: mesma razão do `PerfilViewModel` (teste injeta um escopo próprio).
 */
class ExclusaoDeContaViewModel(
    private val excluir: suspend () -> ExclusaoDeContaDto,
    private val aoConcluir: () -> Unit = {},
    /** Lido quando o servidor aceita: há no aparelho a sessão de outra conta, que entrou com o pedido no ar. */
    private val outraContaNoAparelho: () -> Boolean = { false },
    /** Os turnos da conta (do profissional, ou das casas do contratante). `null`: a tela não consulta e mostra só o texto geral. */
    private val consultarTurnos: (suspend () -> ConsultaDeTurnosDaExclusao)? = null,
    private val relogio: () -> Instant = Instant::now,
    escopo: CoroutineScope? = null,
    /**
     * F4owLsLH: onde roda o PEDIDO de exclusão (e o [aoConcluir]). Sair da tela com o pedido em voo limpa o ViewModel e cancelaria o
     * `viewModelScope` no meio, com o servidor já tendo aceitado e a sessão sem ser limpa. O iOS roda o pedido numa `Task` não estruturada
     * (`TelaExclusaoDeConta.swift`), que não morre com a tela; aqui é um escopo de aplicação. Nulo: o mesmo escopo do ViewModel (os testes).
     */
    escopoDoPedido: CoroutineScope? = null,
    /** Wx0DhfEh: o pedido em voo, compartilhado entre as telas (o Koin entrega um só). Sem ele, cada ViewModel tem o seu. */
    private val emVoo: ExclusaoEmVoo = ExclusaoEmVoo(),
    /** A conta do pedido ainda existe? Não lança: sem certeza, `DESCONHECIDA`. */
    private val conferirConta: suspend () -> SituacaoDaConta = { SituacaoDaConta.DESCONHECIDA },
    private val esperar: suspend (milissegundos: Long) -> Unit = { delay(it) },
    /** A dúvida de um pedido anterior desta conta, guardada fora da tela. */
    duvidaGuardada: Boolean = false,
    private val guardarDuvida: (Boolean) -> Unit = {},
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope
    private val escopoDoPedido: CoroutineScope = escopoDoPedido ?: escopoDeTrabalho

    private val _estado = MutableStateFlow(EstadoExclusaoDeConta())
    val estado: StateFlow<EstadoExclusaoDeConta> = _estado.asStateFlow()

    private var leituraDosTurnos: Job? = null

    /** Um pedido desta tela saiu e ninguém soube dizer se a conta foi excluída: daí em diante, "nada foi excluído" pode ser falso. */
    @Volatile private var pedidoSemConfirmacao = duvidaGuardada

    /** Guardada também fora da tela: sair e reabrir sem internet não pode voltar a dizer que a conta não foi excluída. */
    private fun lembrarDuvida(duvida: Boolean) {
        pedidoSemConfirmacao = duvida
        guardarDuvida(duvida)
    }

    init {
        // Tela reaberta com o pedido de outra no ar: já nasce "excluindo" (botão desligado), e volta a poder pedir quando a trava solta.
        escopoDeTrabalho.launch {
            emVoo.ativa.collect { noAr -> _estado.update { if (it.excluindo == noAr) it else it.copy(excluindo = noAr) } }
        }
    }

    /**
     * Lê os turnos futuros ao abrir a tela (contrato: a exclusão cancela os turnos futuros do profissional e avisa as
     * contrapartes). Só lê e mostra: nunca exclui, e a lista indisponível não bloqueia a exclusão. Chamar de novo com a
     * leitura em voo ou já feita não lê outra vez.
     */
    fun carregarTurnos(): Job {
        val consultar = consultarTurnos ?: return escopoDeTrabalho.launch { }
        leituraDosTurnos?.let { return it }
        _estado.update { it.copy(turnosFuturos = TurnosFuturosDaExclusao.Carregando) }
        return escopoDeTrabalho.launch {
            val resultado = try {
                val agora = relogio()
                val consulta = consultar()
                TurnosFuturosDaExclusao.Lista(
                    turnos = consulta.turnos
                        .filter { turno -> turno.inicio.isAfter(agora) }
                        .sortedBy { turno -> turno.inicio },
                    limitada = consulta.limitada,
                )
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                // Qualquer falha (rede, sessão, corpo ilegível): a tela avisa e a exclusão segue liberada.
                TurnosFuturosDaExclusao.Indisponivel
            }
            _estado.update { it.copy(turnosFuturos = resultado) }
        }.also { leituraDosTurnos = it }
    }

    /** Só o toque no aviso de falha libera outra consulta. A abertura continua reaproveitando a leitura anterior. */
    fun tentarNovamenteTurnos() {
        val atual = _estado.value
        if (atual.turnosFuturos != TurnosFuturosDaExclusao.Indisponivel || atual.excluindo || atual.concluida) return
        leituraDosTurnos = null
        carregarTurnos()
    }

    fun alterarConfirmacao(confirmou: Boolean) {
        _estado.update { if (it.excluindo || it.concluida) it else it.copy(confirmouConsequencias = confirmou) }
    }

    /**
     * Sem a confirmação, com pedido em curso ou já concluído, não faz nada: o segundo toque num
     * botão lento não pode disparar um segundo pedido.
     */
    fun confirmarExclusao(): Job {
        if (!_estado.value.podeExcluir) return escopoDeTrabalho.launch { }
        // Um pedido só no ar, entre todas as telas (Wx0DhfEh): a tela reaberta não manda o segundo.
        if (!emVoo.tentar()) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(excluindo = true, mensagemErro = null) }
        // No escopo do pedido, e não no do ViewModel: com o pedido no ar, sair da tela não pode cancelá-lo (F4owLsLH).
        val pedido = escopoDoPedido.launch {
            val inicio = relogio()
            try {
                concluir(excluir())
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: SessaoDaExclusaoMudou) {
                sessaoMudou()
            } catch (erro: ErroDaApi) {
                conferirDepoisDaFalha(erro, inicio)
            } catch (_: Exception) {
                // Resposta de sucesso com corpo ilegível ou campo ausente escapa do ErroDaApi; sem isto a tela
                // ficaria em "Excluindo…" para sempre. A mensagem nunca carrega o corpo cru (RN15).
                conferirDepoisDaFalha(erro = null, inicio)
            }
        }
        // A trava solta quando o job acaba, de qualquer jeito: sucesso, recusa, exceção, cancelado no meio ou antes de começar. Sem isto, um
        // job que morresse deixaria o botão desabilitado em silêncio.
        pedido.invokeOnCompletion { emVoo.soltar() }
        return pedido
    }

    /** [resultado] nulo: excluída, mas a resposta se perdeu. */
    private fun concluir(resultado: ExclusaoDeContaDto?) {
        val outraConta = outraContaNoAparelho()
        _estado.update {
            it.copy(excluindo = false, resultado = resultado, excluidaSemResumo = resultado == null, outraContaNoAparelho = outraConta)
        }
        // A conta já não existe: uma falha ao limpar o aparelho não pode virar "não foi possível excluir".
        runCatching { aoConcluir() }
    }

    /**
     * Este pedido não saiu. Mas o anterior pode ter excluído a conta (o 401 derruba a sessão do aparelho, e a conferência falhou):
     * nesse caso confere de novo antes de dizer que nada foi excluído.
     */
    private suspend fun sessaoMudou() {
        val situacao = if (pedidoSemConfirmacao) conferirConta() else SituacaoDaConta.ATIVA
        when (situacao) {
            SituacaoDaConta.APAGADA -> concluir(resultado = null)
            SituacaoDaConta.ATIVA -> _estado.update { it.copy(excluindo = false, mensagemErro = TextosExclusaoDeConta.SESSAO_MUDOU) }
            SituacaoDaConta.DESCONHECIDA -> _estado.update { it.copy(excluindo = false, mensagemErro = TextosExclusaoDeConta.NAO_CONFIRMADA) }
        }
    }

    /** [erro] nulo: o servidor aceitou, mas a resposta veio ilegível. */
    private suspend fun conferirDepoisDaFalha(erro: ErroDaApi?, inicio: Instant) {
        val semResposta = erro == null || erro.podeTerChegado
        // Recusa clara, ou pedido que nem saiu do aparelho: a conta está de pé, não há o que conferir.
        val contaIntacta = erro?.codigo == CodigoErroAPI.ADMINISTRADOR_UNICO || (erro?.codigo == CodigoErroAPI.SEM_REDE && !semResposta)
        if (erro != null && contaIntacta) {
            // O servidor respondeu por esta conta: ela existe, e a dúvida de um pedido anterior acabou.
            if (erro.codigo == CodigoErroAPI.ADMINISTRADOR_UNICO) lembrarDuvida(false)
            // Este pedido não saiu, mas o anterior pode ter excluído a conta: "não foi excluída" não dá para afirmar.
            val mensagem = if (pedidoSemConfirmacao) TextosExclusaoDeConta.NAO_CONFIRMADA else mensagemDeErro(erro)
            _estado.update { it.copy(excluindo = false, mensagemErro = mensagem) }
            return
        }
        if (erro?.podeTerChegado == true) {
            // Conferir cedo demais diria "não foi excluída" no meio da exclusão: espera o servidor terminar.
            val falta = FIM_DA_EXCLUSAO_NO_SERVIDOR.minus(Duration.between(inicio, relogio())).toMillis()
            if (falta > 0) esperar(falta.coerceAtMost(FIM_DA_EXCLUSAO_NO_SERVIDOR.toMillis()))
        }
        val situacao = conferirConta()
        if (situacao == SituacaoDaConta.APAGADA) return concluir(resultado = null)
        lembrarDuvida(situacao == SituacaoDaConta.DESCONHECIDA)
        val mensagem = when {
            semResposta && situacao == SituacaoDaConta.DESCONHECIDA -> TextosExclusaoDeConta.NAO_CONFIRMADA
            erro == null || semResposta -> TextosExclusaoDeConta.ERRO_GENERICO
            else -> mensagemDeErro(erro)
        }
        _estado.update { it.copy(excluindo = false, mensagemErro = mensagem) }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.ADMINISTRADOR_UNICO -> TextosExclusaoDeConta.ERRO_ADMIN_UNICO
        CodigoErroAPI.SEM_REDE -> TextosExclusaoDeConta.ERRO_SEM_REDE
        CodigoErroAPI.NAO_AUTENTICADO -> TextosExclusaoDeConta.ERRO_SESSAO
        else -> TextosExclusaoDeConta.ERRO_GENERICO
    }

    private companion object {
        /**
         * O servidor termina em até 12 s: 10 s de prazo e 2 s de folga para gravar (frila-backend #775). Contamos do toque, e o
         * pedido ainda leva um tempo para chegar lá: 1,5 s a mais, como a web.
         */
        val FIM_DA_EXCLUSAO_NO_SERVIDOR: Duration = Duration.ofMillis(13_500)
    }
}
