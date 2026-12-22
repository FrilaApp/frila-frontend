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
 * profissional. Variações: `prazo_encerrado` (tolerância, sem Pix), `devolvido_com_valor`, `pago_com_outro` (outra cobrança em
 * análise), `em_analise_confirmado`, `sem_pagamento`, `pix_curto` (vence em 10 s), `sem_rede` (perde a rede 10 s depois de abrir
 * o app); outro texto vira estado desconhecido.
 */
internal class FonteDoPagamentoSimulada(
    private val estado: String,
    private val agora: () -> Instant = Instant::now,
) : FonteDoPagamento {
    private val expiraEm = agora().plusSeconds(if (estado == "pix_curto" || estado == "sem_rede") 10 else 900)

    override suspend fun pagamentoDaCasa(posicaoId: String): RespostaDoPagamentoDaCasa? {
        if (!haPagamento()) return null
        val instante = agora()
        val base = when (estado) {
            "pix_curto", "sem_rede", "prazo_encerrado" -> AGUARDANDO
            "devolvido_com_valor" -> "devolvido"
            "pago_com_outro" -> "pago"
            "em_analise_confirmado" -> "em_analise"
            else -> estado
        }
        val lido = if (base == AGUARDANDO && instante >= expiraEm) "vencido" else base
        return RespostaDoPagamentoDaCasa(
            posicaoId = posicaoId,
            estado = lido,
            diariaCentavos = 20_000,
            taxaCentavos = 2_000,
            totalCentavos = 22_000,
            pix = if (lido == AGUARDANDO && estado != "prazo_encerrado") {
                PixDoPagamento("PIX-SIMULADO-NAO-PAGUE", (expiraEm.epochSecond - instante.epochSecond).toInt(), expiraEm)
            } else {
                null
            },
            valorDevolvidoCentavos = when (estado) {
                "devolvido_com_valor" -> 22_000
                "devolvido_em_parte" -> 10_000
                else -> null
            },
            outroPagamentoEmAnalise = estado == "pago_com_outro",
            atualizadoEm = instante,
            favorecidoNome = "Profissional simulado",
        )
    }

    override suspend fun pagamentoDoProfissional(posicaoId: String): RespostaDoPagamentoDoProfissional? {
        if (!haPagamento()) return null
        val lido = when (estado) {
            "sem_rede" -> "confirmado_retido"
            "em_analise_confirmado" -> "em_analise"
            else -> estado
        }
        val confirmado = estado != "aguardando_casa" && estado != "em_analise"
        return RespostaDoPagamentoDoProfissional(posicaoId, lido, 20_000, confirmado, agora())
    }

    /** De mentira: cada candidatura faz o papel da própria posição. */
    override suspend fun posicaoComPagamento(candidaturaId: String): String? = candidaturaId.takeIf { haPagamento() }

    private fun haPagamento(): Boolean {
        if (estado == "sem_rede" && agora() >= expiraEm) throw IOException("sem rede (simulada)")
        return estado != "sem_pagamento"
    }

    private companion object {
        const val AGUARDANDO = "aguardando_pagamento"
    }
}
