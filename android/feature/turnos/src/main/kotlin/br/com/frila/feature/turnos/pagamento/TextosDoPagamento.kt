package br.com.frila.feature.turnos.pagamento

import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional

/**
 * Os mesmos textos do iOS (`TextosDoPagamento.swift`). Só descrevem o estado que o servidor mandou: prazo, taxa e regra de
 * devolução não estão decididos e não aparecem aqui.
 */
object TextosDoPagamento {
    const val TITULO = "Pagamento"
    const val SUBTITULO_DA_ENTRADA = "Veja a situação do pagamento deste turno"
    const val ATUALIZAR = "Atualizar"
    const val FALHOU = "Não foi possível carregar o pagamento. Confira a conexão e tente novamente."
    const val NEUTRO = "Não foi possível mostrar a situação deste pagamento agora. Toque em Atualizar para ver de novo."
    const val DESATUALIZADO = "Não foi possível atualizar. O que aparece aqui pode estar desatualizado."
    const val DIARIA = "Diária"
    const val TAXA = "Taxa do Frila"
    const val TOTAL = "Total"
    const val VALOR_DEVOLVIDO = "Valor devolvido"
    const val SEU_VALOR = "Seu valor"
    const val COPIAR_PIX = "Copiar código Pix"
    const val PIX_COPIADO = "Código Pix copiado. Pague no app do seu banco."
    const val PIX_NO_ZERO = "O prazo deste Pix terminou no seu aparelho. Atualize antes de pagar."
    const val ULTIMA_LEITURA = "Última leitura: %s"
    const val VALIDADE = "Vale por mais %s"
    const val VENCE_EM = "Vence em %s"

    class Situacao(val selo: String, val explicacao: String)

    fun situacao(estado: EstadoDoPagamentoDaCasa) = when (estado) {
        EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO -> Situacao(
            "Aguardando pagamento",
            "Copie o código Pix e pague no app do seu banco. Depois, volte aqui para ver a confirmação.",
        )
        EstadoDoPagamentoDaCasa.PAGO -> Situacao(
            "Pagamento confirmado",
            "O pagamento deste turno foi confirmado.",
        )
        EstadoDoPagamentoDaCasa.VENCIDO -> Situacao(
            "Pix vencido",
            "O prazo deste Pix terminou. Não pague com o código antigo.",
        )
        EstadoDoPagamentoDaCasa.FALHA -> Situacao(
            "Pagamento não concluído",
            "Não foi possível concluir este pagamento.",
        )
        EstadoDoPagamentoDaCasa.DEVOLUCAO_EM_ANDAMENTO -> Situacao(
            "Devolução em andamento",
            "A devolução começou e ainda não terminou.",
        )
        EstadoDoPagamentoDaCasa.DEVOLVIDO -> Situacao(
            "Pagamento devolvido",
            "A devolução deste pagamento foi concluída.",
        )
    }

    fun situacao(estado: EstadoDoPagamentoDoProfissional) = when (estado) {
        EstadoDoPagamentoDoProfissional.AGUARDANDO_CASA -> Situacao(
            "Aguardando o estabelecimento",
            "O estabelecimento ainda não concluiu o pagamento.",
        )
        EstadoDoPagamentoDoProfissional.CONFIRMADO_RETIDO -> Situacao(
            "Confirmado e retido",
            "O estabelecimento pagou. O valor fica retido até ser liberado para você.",
        )
        EstadoDoPagamentoDoProfissional.A_CAMINHO -> Situacao(
            "Pagamento a caminho",
            "O valor foi liberado e está a caminho.",
        )
        EstadoDoPagamentoDoProfissional.RECEBIDO -> Situacao(
            "Pagamento recebido",
            "O pagamento deste turno foi concluído.",
        )
        EstadoDoPagamentoDoProfissional.CANCELADO -> Situacao(
            "Pagamento cancelado",
            "Este pagamento foi cancelado.",
        )
    }
}
