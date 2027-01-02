package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.instanteDoServidor
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** [semRede]: a lista é a que a sessão já tinha lido da rede, e a leitura de agora não saiu. */
data class ResultadoTurnos(val turnos: List<TurnoDto>, val emCache: Boolean, val semRede: Boolean = false)

/**
 * Os turnos que a sessão leu da rede, comuns a todos os repositórios dela: cada tela tem o seu, e o que uma leu vale para as
 * outras. Guarda duas coisas: a última leitura, com o momento em que foi pedida, e as correções que o servidor aceitou, cada
 * uma com o momento do aceite (um contador só para os dois). Uma leitura entra quando foi pedida depois da guardada; o aceite
 * nunca descarta leitura. Vale a leitura com as correções aceitas depois do pedido dela. Só em memória; [limpar] a esvazia ao
 * sair ou trocar de conta.
 */
class ListaDeTurnosDaSessao {
    private class Correcao(val momento: Long, val turnoId: String, val mudar: (TurnoDto) -> TurnoDto)

    private var momentos = 0L
    private var pedidoDaLeitura = 0L
    private var leitura: List<TurnoDto>? = null
    private val correcoes = mutableListOf<Correcao>()
    private var geracaoAtual = 0L

    /** Muda a cada [limpar]: identifica a sessão. Colhida antes de um pedido, para o aceite dele não entrar na seguinte. */
    @Synchronized fun geracao(): Long = geracaoAtual

    /** Chamado antes de pedir à rede. */
    @Synchronized fun pedir(): Long = ++momentos

    /** Entra o que a leitura [pedido] trouxe, e volta a lista que vale. */
    @Synchronized fun entrar(pedido: Long, lidos: List<TurnoDto>): List<TurnoDto> {
        if (pedido > pedidoDaLeitura) {
            pedidoDaLeitura = pedido
            leitura = lidos.toList()
            // Pedida depois do aceite, a leitura já traz o que o servidor aceitou.
            correcoes.removeAll { it.momento < pedido }
        }
        return atual() ?: lidos
    }

    /** A lista que vale; nula sem leitura da rede na sessão. */
    @Synchronized fun atual(): List<TurnoDto>? = leitura?.let(::corrigida)

    /** [turnos] com as correções guardadas; serve para mostrar a cópia do aparelho, que não vira a lista da sessão. */
    @Synchronized fun corrigida(turnos: List<TurnoDto>): List<TurnoDto> = turnos.map { lido ->
        correcoes.fold(lido) { turno, correcao -> if (correcao.turnoId == turno.id) correcao.mudar(turno) else turno }
    }

    /** Guarda o que o servidor aceitou no turno [turnoId]. Falso quando a sessão já é outra. */
    @Synchronized fun corrigir(daGeracao: Long, turnoId: String, mudar: (TurnoDto) -> TurnoDto): Boolean {
        if (daGeracao != geracaoAtual) return false
        correcoes.add(Correcao(++momentos, turnoId, mudar))
        return true
    }

    /** O que foi pedido ou aceito antes daqui não entra mais. */
    @Synchronized fun limpar() {
        geracaoAtual++
        pedidoDaLeitura = momentos
        leitura = null
        correcoes.clear()
    }
}

private val PRAZO_CACHE_TURNO: Duration = Duration.ofHours(24)

/** O turno fica no cache por até 24 h depois do fim previsto (pelo relógio do aparelho, sem rede). */
fun TurnoDto.aindaValidoNoCacheEm(instante: Instant): Boolean =
    runCatching { instanteDoServidor(vaga.fimEm).plus(PRAZO_CACHE_TURNO).isAfter(instante) }.getOrDefault(false)

/**
 * Cache local de Meus Turnos (T-008 / RNF06): sem rede vale a lista que a [ListaDeTurnosDaSessao] tem; sem nenhuma, a
 * cópia em arquivo. O arquivo é o fallback só para `SEM_REDE`, por conta (definido por sessão),
 * cópia vazia não responde no lugar da rede (não prova que não há turno, como no iOS),
 * expira 24 h após o fim do turno e é apagado ao sair ou trocar de conta. Não guarda contato nem nome de quem recebe.
 */
class RepositorioTurnos(
    private val arquivoCache: File?,
    private val agora: () -> Instant = Instant::now,
    private val sessao: ListaDeTurnosDaSessao = ListaDeTurnosDaSessao(),
    private val buscarNaRede: suspend () -> List<TurnoDto>,
) {
    private val mutex = Mutex()
    private val bloqueio = Any()
    private var invalidado = false
    private var memoria: List<TurnoDto>? = null
    private var aoInvalidar: (() -> Unit)? = null

    fun observarInvalidacao(acao: () -> Unit) = synchronized(bloqueio) {
        if (invalidado) acao() else aoInvalidar = acao
    }

    fun invalidar() = synchronized(bloqueio) {
        invalidado = true
        memoria = null
        aoInvalidar?.invoke()
        aoInvalidar = null
        arquivoCache?.let { if (it.exists() && !it.delete()) throw IOException("Não foi possível apagar o cache de turnos") }
    }

    suspend fun obterCache(): ResultadoTurnos? = withContext(Dispatchers.IO) {
        synchronized(bloqueio) {
            if (invalidado) return@synchronized null
            val cache = (memoria ?: lerDisco())?.let(sessao::corrigida) ?: return@synchronized null
            val validos = cache.filter { it.aindaValidoNoCacheEm(agora()) }
            if (validos.size < cache.size) {
                if (validos.isEmpty()) {
                    memoria = null
                    apagarDiscoSilencioso()
                    return@synchronized null
                }
                gravarDisco(validos)
            }
            memoria = validos
            ResultadoTurnos(validos, emCache = true)
        }
    }

    /**
     * O que a sessão já sabe dos turnos, sem ir à rede: a lista lida, com o que o servidor aceitou ou, sem leitura nela, a
     * cópia do aparelho. Nulo quando não há nada, ou o repositório é de uma sessão encerrada.
     */
    suspend fun jaSabidos(): List<TurnoDto>? {
        val copia = if (sessao.atual() == null) obterCache()?.turnos else null
        return synchronized(bloqueio) { if (invalidado) null else sessao.atual() ?: copia }
    }

    /** A sessão de antes de um pedido que muda um turno, para entregar a [aceitar]. */
    fun geracaoDaSessao(): Long = sessao.geracao()

    /**
     * O servidor aceitou uma mudança num turno: a correção entra na sessão e o que vale vai para o arquivo, num passo só. Uma
     * leitura pedida antes continua entrando, já com a correção. [daGeracao] é a [geracaoDaSessao] de antes do pedido.
     */
    suspend fun aceitar(daGeracao: Long, turnoId: String, mudar: (TurnoDto) -> TurnoDto) {
        withContext(Dispatchers.IO) {
            synchronized(bloqueio) {
                if (invalidado) return@synchronized
                synchronized(sessao) {
                    if (!sessao.corrigir(daGeracao, turnoId, mudar)) return@synchronized
                    val vale = sessao.atual() ?: (memoria ?: lerDisco())?.let(sessao::corrigida) ?: return@synchronized
                    memoria = vale
                    gravarDisco(vale)
                }
            }
        }
    }

    suspend fun listar(): ResultadoTurnos = mutex.withLock {
        synchronized(bloqueio) { verificarValidade() }
        val pedido = sessao.pedir()
        val turnos = try {
            buscarNaRede()
        } catch (erro: ErroDaApi) {
            if (erro.codigo != CodigoErroAPI.SEM_REDE) throw erro
            synchronized(bloqueio) { verificarValidade() }
            sessao.atual()?.let { return@withLock ResultadoTurnos(it, emCache = false, semRede = true) }
            return@withLock obterCache()?.takeIf { it.turnos.isNotEmpty() } ?: throw erro
        }
        withContext(Dispatchers.IO) {
            synchronized(bloqueio) {
                verificarValidade()
                // Num passo só com o arquivo: outro repositório da sessão não grava uma lista mais velha por cima.
                synchronized(sessao) {
                    val vale = sessao.entrar(pedido, turnos)
                    memoria = vale
                    gravarDisco(vale)
                    ResultadoTurnos(vale, emCache = false)
                }
            }
        }
    }

    private fun verificarValidade() {
        if (invalidado) throw CancellationException("Cache descartado ao encerrar a sessão")
    }

    private fun lerDisco(): List<TurnoDto>? = try {
        arquivoCache?.let { Json.decodeFromString<List<TurnoDto>>(it.readText()) }
    } catch (_: IOException) { null } catch (_: SerializationException) { null }

    private fun apagarDiscoSilencioso() {
        runCatching { arquivoCache?.let { if (it.exists()) it.delete() } }
    }

    private fun gravarDisco(turnos: List<TurnoDto>) {
        val arquivo = arquivoCache ?: return
        var temporario: File? = null
        try {
            val destino = arquivo.absoluteFile
            destino.parentFile.mkdirs()
            temporario = File.createTempFile("turnos-", ".tmp", destino.parentFile)
            temporario.writeText(Json.encodeToString(turnos))
            Files.move(temporario.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            // Falha de persistência não esconde resposta online; memória continua válida.
        } finally { temporario?.delete() }
    }
}
