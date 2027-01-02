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

data class ResultadoTurnos(val turnos: List<TurnoDto>, val emCache: Boolean)

private val PRAZO_CACHE_TURNO: Duration = Duration.ofHours(24)

/** O turno fica no cache por até 24 h depois do fim previsto (pelo relógio do aparelho, sem rede). */
fun TurnoDto.aindaValidoNoCacheEm(instante: Instant): Boolean =
    runCatching { instanteDoServidor(vaga.fimEm).plus(PRAZO_CACHE_TURNO).isAfter(instante) }.getOrDefault(false)

/**
 * Cache local de Meus Turnos (T-008 / RNF06): fallback só para `SEM_REDE`, por conta (arquivo definido por sessão),
 * cópia vazia não responde no lugar da rede (não prova que não há turno, como no iOS),
 * expira 24 h após o fim do turno e é apagado ao sair ou trocar de conta. Não guarda contato nem nome de quem recebe.
 */
class RepositorioTurnos(
    private val arquivoCache: File?,
    private val agora: () -> Instant = Instant::now,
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
            val cache = memoria ?: lerDisco() ?: return@synchronized null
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

    suspend fun listar(): ResultadoTurnos = mutex.withLock {
        synchronized(bloqueio) { verificarValidade() }
        val turnos = try {
            buscarNaRede()
        } catch (erro: ErroDaApi) {
            if (erro.codigo != CodigoErroAPI.SEM_REDE) throw erro
            return@withLock obterCache()?.takeIf { it.turnos.isNotEmpty() } ?: throw erro
        }
        withContext(Dispatchers.IO) {
            synchronized(bloqueio) {
                verificarValidade()
                memoria = turnos.toList()
                gravarDisco(turnos)
                ResultadoTurnos(turnos, emCache = false)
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
