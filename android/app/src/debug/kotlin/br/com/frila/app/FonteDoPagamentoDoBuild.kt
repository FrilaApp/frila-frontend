package br.com.frila.app

import android.content.Intent
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PixDoPagamento
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.RespostaDoPagamentoDoProfissional
import java.io.IOException
import java.time.Instant

/** `--es frila.pagamento <estado>` no Intent de lançamento liga o pagamento com dados de mentira. Sem ele, fica desligado. */
internal const val EXTRA_PAGAMENTO = "frila.pagamento"

internal fun fonteDoPagamentoDoBuild(intent: Intent?): FonteDoPagamento? =
    intent?.getStringExtra(EXTRA_PAGAMENTO)?.let { FonteDoPagamentoSimulada(it) }

/**
 * Pagamento de mentira, só no debug (paridade com `FonteDoPagamentoSimulada.swift`). [estado]: qualquer um da Casa ou do
 * profissional; `devolvido_com_valor` informa quanto voltou; `sem_pagamento` é turno sem pagamento; `pix_curto` vence em 10 s;
 * `sem_rede` perde a rede 10 s depois de abrir o app; qualquer outro texto vira estado desconhecido.
 */
internal class FonteDoPagamentoSimulada(
    private val estado: String,
    private val agora: () -> Instant = Instant::now,
) : FonteDoPagamento {
    private val expiraEm = agora().plusSeconds(if (estado == "pix_curto" || estado == "sem_rede") 10 else 900)

    override suspend fun pagamentoDaCasa(turnoId: String): RespostaDoPagamentoDaCasa? {
        if (!haPagamento()) return null
        val instante = agora()
        val base = when (estado) {
            "pix_curto", "sem_rede" -> AGUARDANDO
            "devolvido_com_valor" -> "devolvido"
            else -> estado
        }
        val lido = if (base == AGUARDANDO && instante >= expiraEm) "vencido" else base
        return RespostaDoPagamentoDaCasa(
            estado = lido,
            diariaCentavos = 20_000,
            taxaCentavos = 2_000,
            totalCentavos = 22_000,
            pix = if (lido == AGUARDANDO) {
                PixDoPagamento("PIX-SIMULADO-NAO-PAGUE", (expiraEm.epochSecond - instante.epochSecond).toInt(), expiraEm)
            } else {
                null
            },
            valorDevolvidoCentavos = if (estado == "devolvido_com_valor") 22_000 else null,
            atualizadoEm = instante,
        )
    }

    override suspend fun pagamentoDoProfissional(turnoId: String): RespostaDoPagamentoDoProfissional? {
        if (!haPagamento()) return null
        return RespostaDoPagamentoDoProfissional(if (estado == "sem_rede") "confirmado_retido" else estado, 20_000, agora())
    }

    private fun haPagamento(): Boolean {
        if (estado == "sem_rede" && agora() >= expiraEm) throw IOException("sem rede (simulada)")
        return estado != "sem_pagamento"
    }

    private companion object {
        const val AGUARDANDO = "aguardando_pagamento"
    }
}
