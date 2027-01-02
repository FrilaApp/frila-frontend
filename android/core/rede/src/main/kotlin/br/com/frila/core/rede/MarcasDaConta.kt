package br.com.frila.core.rede

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * O pouco que o servidor já disse e a tela precisa lembrar depois de sair dela ou de fechar o app (iOS: `CacheDeLeituras`). Cada marca
 * é um nome e um instante, num arquivo privado fora do backup. É da conta: [limpar] roda no logout, na troca de conta e na expiração.
 * Falha de disco não vira erro para a pessoa: a marca vale na memória até o app fechar.
 */
class MarcasDaConta(private val arquivo: File?, private val agora: () -> Instant = Instant::now) {
    private var marcas: Map<String, Long>? = null
    private var geracaoAtual = 0L

    /** Muda a cada [limpar]: identifica a conta dona das marcas. */
    @Synchronized fun geracao(): Long = geracaoAtual

    /** Desde quando a casa pode gerar o código deste turno (`codigo_disponivel`), ou `null` se o servidor não liberou. */
    fun codigoLiberadoEm(turnoId: String): Instant? = ler(CODIGO + turnoId)

    fun guardarCodigoLiberado(turnoId: String, em: Instant?) = guardar(CODIGO + turnoId, em)

    /** Grava na geração [deGeracao], conferida e gravada num passo só. */
    @Synchronized fun guardarCodigoLiberado(turnoId: String, em: Instant?, deGeracao: Long?) {
        if (deGeracao == null || deGeracao == geracaoAtual) guardar(CODIGO + turnoId, em)
    }

    /**
     * Um pedido de exclusão da [conta] saiu, e ninguém soube dizer se ela foi excluída. Leva a conta no nome porque pode ser guardada
     * depois da limpeza (o `401` derruba a sessão antes da conferência): quem entrar em seguida não herda a dúvida. Vence em
     * [PRAZO_DA_DUVIDA]: o servidor termina em segundos, e depois disso o aviso certo volta a ser o da falta de internet.
     */
    fun exclusaoSemConfirmacao(conta: String): Boolean =
        ler(EXCLUSAO + conta)?.let { agora().isBefore(it.plus(PRAZO_DA_DUVIDA)) } == true

    fun guardarExclusaoSemConfirmacao(conta: String, duvida: Boolean) = guardar(EXCLUSAO + conta, if (duvida) agora() else null)

    @Synchronized fun limpar() {
        geracaoAtual++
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
        const val EXCLUSAO = "exclusao_sem_confirmacao:"
        val PRAZO_DA_DUVIDA: Duration = Duration.ofHours(24)
    }
}

/** Envia o check-in guardado sem rede e guarda se a casa já pode gerar o código: o prazo conta de quando o servidor recebeu, não do toque. */
suspend fun enviarCheckinDaFila(
    servico: ServicoTurnos, marcas: MarcasDaConta, acao: AcaoPendente, agora: () -> Instant = Instant::now,
): ResultadoRegistroDto {
    val turnoId = checkNotNull(acao.turnoId)
    val geracao = marcas.geracao()
    val resultado = servico.fazerCheckin(turnoId, acao.distanciaMetros, acao.instanteDoToque)
    marcas.guardarCodigoLiberado(turnoId, agora().takeIf { resultado.codigoDisponivel == true }, geracao)
    return resultado
}
