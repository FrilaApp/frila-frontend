package br.com.frila.core.dominio.modelo

import java.time.Instant

// Pagamento do turno (paridade com `PagamentoDoTurno.swift`). Formato PROVISÓRIO: não há contrato nem rede. O servidor manda
// tudo pronto; aqui só se confere se dá para mostrar. Nada nesta camada calcula taxa, soma valores ou muda de estado sozinho.
// Pix e valores não saem em `toString`: nem em log, nem em mensagem de falha.

enum class EstadoDoPagamentoDaCasa(val codigo: String) {
    AGUARDANDO_PAGAMENTO("aguardando_pagamento"),
    PAGO("pago"),
    VENCIDO("vencido"),
    FALHA("falha"),
    DEVOLUCAO_EM_ANDAMENTO("devolucao_em_andamento"),
    DEVOLVIDO("devolvido"),
}

enum class EstadoDoPagamentoDoProfissional(val codigo: String) {
    AGUARDANDO_CASA("aguardando_casa"),
    CONFIRMADO_RETIDO("confirmado_retido"),
    A_CAMINHO("a_caminho"),
    RECEBIDO("recebido"),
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
    val estado: String?,
    val diariaCentavos: Long?,
    val taxaCentavos: Long?,
    val totalCentavos: Long?,
    val pix: PixDoPagamento? = null,
    val valorDevolvidoCentavos: Long? = null,
    val atualizadoEm: Instant?,
) {
    override fun toString() = "RespostaDoPagamentoDaCasa(oculto)"
}

/** O que o servidor manda ao profissional. Não tem Pix, taxa nem total da Casa: o tipo não deixa a tela mostrá-los. */
data class RespostaDoPagamentoDoProfissional(
    val estado: String?,
    val valorCentavos: Long?,
    val atualizadoEm: Instant?,
) {
    override fun toString() = "RespostaDoPagamentoDoProfissional(oculto)"
}

class PagamentoDaCasa private constructor(
    val estado: EstadoDoPagamentoDaCasa,
    val diaria: Dinheiro,
    val taxa: Dinheiro,
    val total: Dinheiro,
    /** Presente em `AGUARDANDO_PAGAMENTO`, e só nele. */
    val pix: PixDoPagamento?,
    /** O que o servidor informou, sem comparar com o total. Só existe em `DEVOLVIDO`, e mesmo lá pode faltar. */
    val valorDevolvido: Dinheiro?,
) {
    override fun toString() = "PagamentoDaCasa(oculto)"

    companion object {
        /** Nulo quando a resposta não dá para mostrar com segurança: estado desconhecido, campo ausente ou incoerente. */
        fun de(resposta: RespostaDoPagamentoDaCasa): PagamentoDaCasa? {
            val estado = EstadoDoPagamentoDaCasa.entries.firstOrNull { it.codigo == resposta.estado } ?: return null
            val diaria = resposta.diariaCentavos?.takeIf { it > 0 } ?: return null
            val taxa = resposta.taxaCentavos?.takeIf { it >= 0 } ?: return null
            val total = resposta.totalCentavos?.takeIf { it >= diaria && it >= taxa } ?: return null
            if (resposta.atualizadoEm == null) return null
            if ((resposta.pix != null) != (estado == EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO)) return null
            if (resposta.pix != null && (resposta.pix.segundosRestantes < 0 || resposta.pix.copiaECola.isBlank())) return null
            if (resposta.valorDevolvidoCentavos != null && resposta.valorDevolvidoCentavos <= 0) return null
            return PagamentoDaCasa(
                estado = estado,
                diaria = Dinheiro(diaria),
                taxa = Dinheiro(taxa),
                total = Dinheiro(total),
                pix = resposta.pix,
                valorDevolvido = resposta.valorDevolvidoCentavos
                    ?.takeIf { estado == EstadoDoPagamentoDaCasa.DEVOLVIDO }
                    ?.let(::Dinheiro),
            )
        }
    }
}

class PagamentoDoProfissional private constructor(
    val estado: EstadoDoPagamentoDoProfissional,
    val valor: Dinheiro,
) {
    override fun toString() = "PagamentoDoProfissional(oculto)"

    companion object {
        fun de(resposta: RespostaDoPagamentoDoProfissional): PagamentoDoProfissional? {
            val estado = EstadoDoPagamentoDoProfissional.entries.firstOrNull { it.codigo == resposta.estado } ?: return null
            val valor = resposta.valorCentavos?.takeIf { it > 0 } ?: return null
            if (resposta.atualizadoEm == null) return null
            return PagamentoDoProfissional(estado, Dinheiro(valor))
        }
    }
}

/**
 * De onde as telas leem o pagamento. Hoje só existe a implementação simulada; a real espera o contrato aprovado. Falha de rede
 * é exceção; resposta nula é turno sem pagamento: em quais momentos ele existe é o servidor que decide.
 */
interface FonteDoPagamento {
    suspend fun pagamentoDaCasa(turnoId: String): RespostaDoPagamentoDaCasa?
    suspend fun pagamentoDoProfissional(turnoId: String): RespostaDoPagamentoDoProfissional?
}
