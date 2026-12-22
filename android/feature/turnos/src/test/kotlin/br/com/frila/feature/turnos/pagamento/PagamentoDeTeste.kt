package br.com.frila.feature.turnos.pagamento

import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PixDoPagamento
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDoProfissional
import java.time.Instant

internal const val CODIGO_DE_TESTE = "PIX-SIMULADO-NAO-PAGUE"
internal val INICIO: Instant = Instant.parse("2026-12-22T12:00:00Z")

internal fun casa(
    estado: String?,
    em: Long? = 0,
    pixPor: Int? = null,
    codigo: String = CODIGO_DE_TESTE,
    devolvido: Long? = null,
) = RespostaDoPagamentoDaCasa(
    estado = estado,
    diariaCentavos = 20_000,
    taxaCentavos = 2_000,
    totalCentavos = 22_000,
    pix = pixPor?.let { PixDoPagamento(codigo, it, INICIO.plusSeconds(900)) },
    valorDevolvidoCentavos = devolvido,
    atualizadoEm = em?.let(INICIO::plusSeconds),
)

/** Servidor falso: [casa] e [profissional] respondem a cada leitura; lançar é falha de rede. */
internal class FonteDeTeste(
    var casa: suspend () -> RespostaDoPagamentoDaCasa? = { null },
    var profissional: suspend () -> RespostaDoPagamentoDoProfissional? = { null },
) : FonteDoPagamento {
    /** Os turnos perguntados, na ordem. */
    val pedidos = mutableListOf<String>()
    val leituras get() = pedidos.size
    override suspend fun pagamentoDaCasa(turnoId: String): RespostaDoPagamentoDaCasa? {
        pedidos += turnoId
        return casa()
    }

    override suspend fun pagamentoDoProfissional(turnoId: String): RespostaDoPagamentoDoProfissional? {
        pedidos += turnoId
        return profissional()
    }
}
