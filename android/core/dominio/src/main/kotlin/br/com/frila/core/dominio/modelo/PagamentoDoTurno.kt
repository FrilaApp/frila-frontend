package br.com.frila.core.dominio.modelo

import java.time.Instant

// Pagamento do turno (paridade com `PagamentoDoTurno.swift`). Formato PROVISÓRIO: não há contrato nem rede. O servidor manda
// tudo pronto; aqui só se confere se dá para mostrar. Nada nesta camada calcula taxa, soma valores ou muda de estado sozinho.
// Pix e valores não saem em `toString`: nem em log, nem em mensagem de falha.

enum class EstadoDoPagamentoDaCasa(val codigo: String) {
    GERANDO_PIX("gerando_pix"),
    AGUARDANDO_PAGAMENTO("aguardando_pagamento"),
    PAGO("pago"),
    VENCIDO("vencido"),
    FALHA("falha"),
    EM_ANALISE("em_analise"),
    DEVOLUCAO_EM_ANDAMENTO("devolucao_em_andamento"),
    DEVOLUCAO_NAO_CONCLUIDA("devolucao_nao_concluida"),
    DEVOLVIDO("devolvido"),
    DEVOLVIDO_EM_PARTE("devolvido_em_parte"),
}

enum class EstadoDoPagamentoDoProfissional(val codigo: String) {
    AGUARDANDO_CASA("aguardando_casa"),
    CONFIRMADO_RETIDO("confirmado_retido"),
    A_CAMINHO("a_caminho"),
    RECEBIDO("recebido"),
    EM_ANALISE("em_analise"),
    DEVOLUCAO_EM_ANDAMENTO("devolucao_em_andamento"),
    CANCELADO("cancelado"),
}

data class PixDoPagamento(
    val copiaECola: String,
    /** Quanto faltava quando o servidor respondeu. É o que conta o prazo no aparelho. */
    val segundosRestantes: Int,
    /** Só para mostrar o horário: comparar com o relógio do aparelho erraria se ele estivesse errado. */
    val expiraEm: Instant,
) {
    override fun toString() = "PixDoPagamento(oculto)"
}

/** O que o servidor manda para a Casa, sem conferência: o estado vem como texto e qualquer campo pode faltar. */
data class RespostaDoPagamentoDaCasa(
    val posicaoId: String?,
    val estado: String?,
    val diariaCentavos: Long?,
    val taxaCentavos: Long?,
    val totalCentavos: Long?,
    val pix: PixDoPagamento? = null,
    val valorDevolvidoCentavos: Long? = null,
    /** Há outra cobrança desta posição, paga e em análise. */
    val outroPagamentoEmAnalise: Boolean? = false,
    val atualizadoEm: Instant?,
    /** Nome de quem recebe, como a Casa o vê: a posição ainda aberta não o traz no painel. */
    val favorecidoNome: String? = null,
) {
    override fun toString() = "RespostaDoPagamentoDaCasa(oculto)"
}

/** O que o servidor manda ao profissional. Não tem Pix, taxa nem total da Casa: o tipo não deixa a tela mostrá-los. */
data class RespostaDoPagamentoDoProfissional(
    val posicaoId: String?,
    val estado: String?,
    val valorCentavos: Long?,
    val turnoConfirmado: Boolean?,
    val atualizadoEm: Instant?,
) {
    override fun toString() = "RespostaDoPagamentoDoProfissional(oculto)"
}

class PagamentoDaCasa private constructor(
    val posicaoId: String,
    val estado: EstadoDoPagamentoDaCasa,
    val diaria: Dinheiro,
    val taxa: Dinheiro,
    val total: Dinheiro,
    /** Só existe em `AGUARDANDO_PAGAMENTO`. Lá, nulo é prazo encerrado, na tolerância: não há o que copiar. */
    val pix: PixDoPagamento?,
    /** O que o servidor informou, sem comparar com o total. Em `DEVOLVIDO` pode faltar; em `DEVOLVIDO_EM_PARTE`, não. */
    val valorDevolvido: Dinheiro?,
    val outroPagamentoEmAnalise: Boolean,
) {
    override fun toString() = "PagamentoDaCasa(oculto)"

    companion object {
        /** Nulo quando a resposta não dá para mostrar com segurança: estado desconhecido, campo ausente ou incoerente. */
        fun de(resposta: RespostaDoPagamentoDaCasa): PagamentoDaCasa? {
            val posicaoId = resposta.posicaoId ?: return null
            val estado = EstadoDoPagamentoDaCasa.entries.firstOrNull { it.codigo == resposta.estado } ?: return null
            val outroEmAnalise = resposta.outroPagamentoEmAnalise ?: return null
            val diaria = resposta.diariaCentavos?.takeIf { it > 0 } ?: return null
            val taxa = resposta.taxaCentavos?.takeIf { it >= 0 } ?: return null
            val total = resposta.totalCentavos?.takeIf { it >= diaria && it >= taxa } ?: return null
            if (resposta.atualizadoEm == null) return null
            if (resposta.pix != null && estado != EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO) return null
            if (resposta.pix != null && (resposta.pix.segundosRestantes < 0 || resposta.pix.copiaECola.isBlank())) return null
            if (resposta.valorDevolvidoCentavos != null && resposta.valorDevolvidoCentavos <= 0) return null
            if (estado == EstadoDoPagamentoDaCasa.DEVOLVIDO_EM_PARTE && resposta.valorDevolvidoCentavos == null) return null
            return PagamentoDaCasa(
                posicaoId = posicaoId,
                estado = estado,
                diaria = Dinheiro(diaria),
                taxa = Dinheiro(taxa),
                total = Dinheiro(total),
                pix = resposta.pix,
                valorDevolvido = resposta.valorDevolvidoCentavos
                    ?.takeIf { estado == EstadoDoPagamentoDaCasa.DEVOLVIDO || estado == EstadoDoPagamentoDaCasa.DEVOLVIDO_EM_PARTE }
                    ?.let(::Dinheiro),
                outroPagamentoEmAnalise = outroEmAnalise,
            )
        }
    }
}

class PagamentoDoProfissional private constructor(
    val posicaoId: String,
    val estado: EstadoDoPagamentoDoProfissional,
    val valor: Dinheiro,
    val turnoConfirmado: Boolean,
) {
    override fun toString() = "PagamentoDoProfissional(oculto)"

    companion object {
        fun de(resposta: RespostaDoPagamentoDoProfissional): PagamentoDoProfissional? {
            val posicaoId = resposta.posicaoId ?: return null
            val estado = EstadoDoPagamentoDoProfissional.entries.firstOrNull { it.codigo == resposta.estado } ?: return null
            val turnoConfirmado = resposta.turnoConfirmado ?: return null
            val valor = resposta.valorCentavos?.takeIf { it > 0 } ?: return null
            if (resposta.atualizadoEm == null) return null
            return PagamentoDoProfissional(posicaoId, estado, Dinheiro(valor), turnoConfirmado)
        }
    }
}

/**
 * De onde as telas leem o pagamento. Hoje só existe a implementação simulada; a real espera o contrato aprovado. Falha de rede
 * é exceção. A chave é a posição, porque a cobrança nasce antes do turno; resposta nula é posição sem pagamento.
 */
interface FonteDoPagamento {
    suspend fun pagamentoDaCasa(posicaoId: String): RespostaDoPagamentoDaCasa?
    suspend fun pagamentoDoProfissional(posicaoId: String): RespostaDoPagamentoDoProfissional?

    /** A posição da cobrança de uma candidatura sem turno (`Candidatura.pagamento` no rascunho). Nulo sem cobrança. */
    suspend fun posicaoComPagamento(candidaturaId: String): String?
}
