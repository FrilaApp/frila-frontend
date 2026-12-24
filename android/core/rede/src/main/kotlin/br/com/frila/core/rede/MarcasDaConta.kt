package br.com.frila.core.rede

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * O pouco que o servidor já disse e a tela precisa lembrar depois de sair dela ou de fechar o app (iOS: `CacheDeLeituras`). Cada marca
 * é um nome e um instante, num arquivo privado fora do backup. É da conta: [limpar] roda no logout, na troca de conta e na expiração.
 * Falha de disco não vira erro para a pessoa: a marca vale na memória até o app fechar.
 */
class MarcasDaConta(private val arquivo: File?) {
    private var marcas: Map<String, Long>? = null

    /** Desde quando a casa pode gerar o código deste turno (`codigo_disponivel`), ou `null` se o servidor não liberou. */
    fun codigoLiberadoEm(turnoId: String): Instant? = ler(CODIGO + turnoId)

    fun guardarCodigoLiberado(turnoId: String, em: Instant?) = guardar(CODIGO + turnoId, em)

    /** Um pedido de exclusão da conta saiu e ninguém soube dizer se ela foi excluída. */
    var exclusaoSemConfirmacao: Boolean
        get() = ler(EXCLUSAO) != null
        set(valor) = guardar(EXCLUSAO, if (valor) Instant.now() else null)

    @Synchronized fun limpar() {
        marcas = emptyMap()
        arquivo?.let { if (it.exists() && !it.delete()) throw IOException("Não foi possível apagar as marcas da conta") }
    }

    @Synchronized private fun ler(nome: String): Instant? = todas()[nome]?.let(Instant::ofEpochSecond)

    @Synchronized private fun guardar(nome: String, em: Instant?) {
        val atual = todas()
        val novas = if (em == null) atual - nome else atual + (nome to em.epochSecond)
        if (novas == atual) return
        marcas = novas
        try { gravar(novas) } catch (_: IOException) { }
    }

    private fun todas(): Map<String, Long> = marcas ?: lerDoDisco().also { marcas = it }

    private fun lerDoDisco(): Map<String, Long> = try {
        arquivo?.takeIf { it.exists() }?.readText()?.let { Json.decodeFromString<Map<String, Long>>(it) }.orEmpty()
    } catch (_: IOException) { emptyMap() } catch (_: SerializationException) { emptyMap() }

    private fun gravar(novas: Map<String, Long>) {
        val destino = arquivo?.absoluteFile ?: return
        destino.parentFile.mkdirs()
        val temporario = File.createTempFile("marcas-", ".tmp", destino.parentFile)
        try {
            temporario.writeText(Json.encodeToString(novas))
            Files.move(temporario.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { temporario.delete() }
    }

    private companion object {
        const val CODIGO = "codigo:"
        const val EXCLUSAO = "exclusao_sem_confirmacao"
    }
}

/** Envia o check-in guardado sem rede e guarda se a casa já pode gerar o código: o prazo conta de quando o servidor recebeu, não do toque. */
suspend fun enviarCheckinDaFila(servico: ServicoTurnos, marcas: MarcasDaConta, acao: AcaoPendente, agora: () -> Instant = Instant::now) {
    val turnoId = checkNotNull(acao.turnoId)
    val resultado = servico.fazerCheckin(turnoId, acao.distanciaMetros, acao.instanteDoToque)
    marcas.guardarCodigoLiberado(turnoId, agora().takeIf { resultado.codigoDisponivel == true })
}
