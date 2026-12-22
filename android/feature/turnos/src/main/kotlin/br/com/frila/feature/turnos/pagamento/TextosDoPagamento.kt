package br.com.frila.feature.turnos.pagamento

import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional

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
    const val OUTRO_EM_ANALISE_COM_PIX =
        "Um pagamento anterior desta vaga está em análise e não confirma o turno. Só este Pix confirma."
    const val OUTRO_EM_ANALISE_SEM_PIX = "Outro pagamento desta vaga está em análise. Não pague de novo."
    const val TURNO_NAO_CONFIRMADO = "O turno ainda não está confirmado."
    const val PRAZO_DO_PIX_ENCERRADO = "O prazo deste Pix terminou. Não pague com o código antigo."
    const val DEVOLVIDO_EM_PARTE = "%s voltaram para a Casa."
    const val ULTIMA_LEITURA = "Última leitura: %s"
    const val VALIDADE = "Vale por mais %s"
    const val VENCE_EM = "Vence em %s"

    class Situacao(val selo: String, val explicacao: String)

    /** Só com um Pix que ainda dá para pagar a Casa ouve que é ele que confirma; em qualquer outro caso, não pague de novo. */
    fun outroEmAnalise(atual: PagamentoDaCasa, prazoEncerrado: Boolean): String =
        if (atual.estado == EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO && atual.pix != null && !prazoEncerrado) {
            OUTRO_EM_ANALISE_COM_PIX
        } else {
            OUTRO_EM_ANALISE_SEM_PIX
        }

    /** Com o prazo encerrado (tolerância ou contador no zero), a explicação deixa de mandar copiar. */
    fun situacao(pagamento: PagamentoDaCasa, prazoEncerrado: Boolean): Situacao {
        val situacao = situacao(pagamento.estado, pagamento.valorDevolvido)
        return if (pagamento.estado == EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO && prazoEncerrado) {
            Situacao(situacao.selo, PRAZO_DO_PIX_ENCERRADO)
        } else {
            situacao
        }
    }

    fun situacao(estado: EstadoDoPagamentoDaCasa, devolvido: Dinheiro?) = when (estado) {
        EstadoDoPagamentoDaCasa.GERANDO_PIX -> Situacao("Gerando o Pix", "Isso leva alguns segundos.")
        EstadoDoPagamentoDaCasa.EM_ANALISE -> Situacao(
            "Pagamento em análise",
            "Estamos conferindo este pagamento. Não pague de novo.",
        )
        EstadoDoPagamentoDaCasa.DEVOLUCAO_NAO_CONCLUIDA -> Situacao(
            "Devolução não concluída",
            "Estamos verificando. Você não precisa pagar nem pedir de novo.",
        )
        // A conferência do domínio garante o valor neste estado.
        EstadoDoPagamentoDaCasa.DEVOLVIDO_EM_PARTE -> Situacao(
            "Devolvido em parte",
            DEVOLVIDO_EM_PARTE.format(devolvido?.formatado().orEmpty()),
        )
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
            PRAZO_DO_PIX_ENCERRADO,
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

    fun situacao(pagamento: PagamentoDoProfissional): Situacao {
        val situacao = situacao(pagamento.estado)
        val somaAviso = !pagamento.turnoConfirmado &&
            (pagamento.estado == EstadoDoPagamentoDoProfissional.AGUARDANDO_CASA ||
                pagamento.estado == EstadoDoPagamentoDoProfissional.EM_ANALISE)
        return if (somaAviso) Situacao(situacao.selo, "${situacao.explicacao} $TURNO_NAO_CONFIRMADO") else situacao
    }

    private fun situacao(estado: EstadoDoPagamentoDoProfissional) = when (estado) {
        EstadoDoPagamentoDoProfissional.EM_ANALISE -> Situacao(
            "Pagamento em análise",
            "Estamos conferindo o pagamento da Casa.",
        )
        EstadoDoPagamentoDoProfissional.DEVOLUCAO_EM_ANDAMENTO -> Situacao(
            "Devolução em andamento",
            "O valor está voltando para a Casa.",
        )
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
