package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.CodigoErroAPI.*
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** O que reenvia cada tipo de ação. Quem monta o grafo injeta os envios reais; o sincronizador só decide a ordem e o destino. */
typealias EnvioDeAcao = suspend (AcaoPendente) -> Unit

/**
 * Reenvia a [FilaDeAcoes] ao voltar a rede (espelha `SincronizadorAcoes` do iOS). Um envio por vez, em ordem, sempre com a
 * mesma chave de idempotência da ação. Sem rede: a ação fica e a passada para. Recusa definitiva do servidor: sai dos
 * reenvios e vira aviso mínimo. Qualquer outro erro: a ação fica para uma nova tentativa idempotente. Ação de outra
 * conta é descartada sem enviar; sem conhecer a conta atual, nada é enviado. [contaAtual] confirma a conta no servidor.
 *
 * A conta é relida a cada passada. Antes de cada envio, a passada confere que a fila não foi limpa desde o começo dela
 * ([FilaDeAcoes.geracao]: logout, troca de conta, expiração) e que a ação ainda está pendente; limpa, a passada para sem
 * enviar mais nada, porque a lista e a conta que ela leu são de uma sessão que já saiu.
 *
 * Check-in ou check-out recusado com `fora_da_janela`: o servidor pode recusar assim também o reenvio de um registro que já
 * está gravado (check-out depois de `fim + 60 min`, contrato 0.2.83; check-in à espera de confirmação depois do fim). Só
 * nesse caso o sincronizador pergunta a [checkinJaGravado] ou a [checkoutJaGravado]; com o registro gravado, a ação sai da
 * fila como enviada (a tela mostra o registro), e não como recusada. Se o servidor
 * responder `false`, sem conferidor configurado ou sem `turnoId`, mantém a recusa. A leitura sem rede para a passada, como
 * o envio sem rede; qualquer outra falha na conferência (`ErroDaApi` de outro código ou exceção inesperada, exceto
 * `CancellationException` que propaga) mantém a ação pendente na fila (sem recusa) e a passada segue para a próxima ação,
 * perguntando de novo na próxima passada.
 */
class SincronizadorDeAcoes(
    private val fila: FilaDeAcoes,
    private val contaAtual: suspend () -> String,
    private val envios: Map<TipoAcaoPendente, EnvioDeAcao>,
    /** O turno já tem o check-out gravado no servidor (`meus_turnos`)? Sem ela, a recusa vale como antes. */
    private val checkoutJaGravado: (suspend (turnoId: String) -> Boolean)? = null,
    /** O mesmo para o check-in. */
    private val checkinJaGravado: (suspend (turnoId: String) -> Boolean)? = null,
    /** Avisa, ANTES de a ação sair da fila, que o registro dela já está no servidor, ou que ela foi recusada de vez. */
    private val aoConfirmarGravada: (AcaoPendente) -> Unit = {},
    private val aoRecusar: (AcaoPendente) -> Unit = {},
) {
    private val passada = Mutex()

    /** Sincroniza a cada vez que o monitor passa a CONECTADO (inclusive o estado inicial). */
    fun observar(monitor: MonitorDeConectividade, escopo: CoroutineScope): Job = escopo.launch {
        monitor.status.collect { if (it == StatusConectividade.CONECTADO) sincronizar() }
    }

    suspend fun sincronizar() = passada.withLock {
        val geracao = fila.geracao()
        if (fila.pendentes().isEmpty()) return@withLock
        val conta = try { contaAtual() } catch (erro: Exception) {
            if (erro is CancellationException) throw erro
            return@withLock
        }
        for (acao in fila.pendentes()) {
            if (fila.geracao() != geracao) return@withLock
            if (fila.pendentes().none { it.id == acao.id }) continue
            if (acao.contaId != conta) { guardando { fila.remover(acao.id) }; continue }
            val envio = envios[acao.tipo] ?: continue
            try {
                envio(acao)
                // A ação aceita sai da fila mesmo se o disco falhar ao encerrar os avisos: reenviar duplicaria o envio.
                guardando { fila.resolverRecusas(acao) }
                fila.remover(acao.id)
            } catch (erro: ErroDaApi) {
                when {
                    erro.codigo == SEM_REDE -> return@withLock
                    acao.tipo == TipoAcaoPendente.AVALIACAO && erro.codigo == AVALIACAO_JA_REGISTRADA ->
                        guardando { fila.remover(acao.id) }
                    (acao.tipo == TipoAcaoPendente.CHECKIN || acao.tipo == TipoAcaoPendente.CHECKOUT) && erro.codigo == FORA_DA_JANELA ->
                        when (conferirRegistro(acao)) {
                            Conferencia.SEM_REDE -> return@withLock
                            Conferencia.GRAVADO -> { guardando { fila.resolverRecusas(acao) }; guardando { fila.remover(acao.id) } }
                            Conferencia.NAO_GRAVADO ->
                                guardando { fila.recusar(acao, erro.codigo, antesDoInicio = erro.detalhes == "antes_do_inicio") }
                            Conferencia.FALHA_TRANSITORIA -> Unit
                        }
                    recusaDefinitiva(erro.codigo, acao) ->
                        guardando { fila.recusar(acao, erro.codigo, presencaConfirmada = erro.detalhes == "presenca_confirmada") }
                }
            } catch (erro: Exception) {
                if (erro is CancellationException) throw erro
                // Disco falhou depois do envio, ação malformada ou erro inesperado: a ação segue na fila.
            }
        }
    }

    private inline fun guardando(bloco: () -> Unit) = try { bloco() } catch (_: IOException) { }

    private enum class Conferencia {
        GRAVADO,
        NAO_GRAVADO,
        SEM_REDE,
        FALHA_TRANSITORIA,
    }

    /**
     * Consulta o conferidor do tipo da ação quando o registro de presença falha com `fora_da_janela`:
     * - [Conferencia.GRAVADO]: servidor confirmou o registro gravado (resolve e remove da fila).
     * - [Conferencia.NAO_GRAVADO]: servidor respondeu `false`, sem conferidor configurado ou ação sem `turnoId` (recusa).
     * - [Conferencia.SEM_REDE]: leitura falhou por falta de rede (para a passada).
     * - [Conferencia.FALHA_TRANSITORIA]: outro `ErroDaApi` ou exceção inesperada (mantém na fila sem recusar e segue a passada).
     */
    private suspend fun conferirRegistro(acao: AcaoPendente): Conferencia {
        val conferir = (if (acao.tipo == TipoAcaoPendente.CHECKIN) checkinJaGravado else checkoutJaGravado)
            ?: return Conferencia.NAO_GRAVADO
        val turno = acao.turnoId ?: return Conferencia.NAO_GRAVADO
        return try {
            if (conferir(turno)) Conferencia.GRAVADO else Conferencia.NAO_GRAVADO
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: ErroDaApi) {
            if (erro.codigo == SEM_REDE) Conferencia.SEM_REDE else Conferencia.FALHA_TRANSITORIA
        } catch (_: Exception) {
            Conferencia.FALHA_TRANSITORIA
        }
    }

    private fun recusaDefinitiva(codigo: CodigoErroAPI, acao: AcaoPendente): Boolean = when (acao.tipo) {
        TipoAcaoPendente.CHECKIN, TipoAcaoPendente.CHECKOUT ->
            if (acao.tipo == TipoAcaoPendente.CHECKOUT && codigo == CHECKIN_PENDENTE) {
                // O check-in pode ter falhado por rede nesta passagem; não descarta a saída dele.
                fila.pendentes().none { it.tipo == TipoAcaoPendente.CHECKIN && it.turnoId == acao.turnoId }
            } else {
                codigo in setOf(SEM_PERMISSAO, CONTA_SUSPENSA, NAO_ENCONTRADO, VAGA_ENCERRADA, CAMPO_OBRIGATORIO,
                    CAMPO_INVALIDO, FORA_DA_JANELA, REGISTRO_NO_FUTURO)
            }
        TipoAcaoPendente.AVALIACAO -> codigo in setOf(SEM_PERMISSAO, CONTA_SUSPENSA, AVALIACAO_INDISPONIVEL, CAMPO_OBRIGATORIO)
        TipoAcaoPendente.PUBLICACAO_VAGA -> codigo.recusaDefinitivaDePublicacao
        TipoAcaoPendente.REPUBLICACAO_VAGA -> codigo.recusaDefinitivaDePublicacao || codigo == VAGA_OCULTA
        TipoAcaoPendente.CANCELAMENTO_POSICAO, TipoAcaoPendente.CANCELAMENTO_VAGA -> codigo.recusaDefinitivaDeCancelamento
    }
}
