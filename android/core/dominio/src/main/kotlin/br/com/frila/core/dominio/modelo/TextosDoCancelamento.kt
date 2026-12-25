package br.com.frila.core.dominio.modelo

/** Textos do cancelamento que mais de uma tela usa, num só lugar (iOS: `TextosDoCancelamento.swift:48`). */
object TextosDoCancelamento {
    /** O cancelamento ficou na fila do aparelho por falta de rede: cancelar vaga, cancelar posição e o turno do contratante. */
    const val NA_FILA_SEM_CONEXAO = "Sem conexão. O cancelamento será enviado quando a internet voltar."

    /** Do Jurídico, caractere por caractere (iOS: `aCasaVeOMotivo`). Antes da lista de motivos, só para quem desiste do turno. */
    const val A_CASA_VE_O_MOTIVO =
        "A casa vê o motivo que você escolher e o que você escrever. Se for assédio, ameaça ou medo, escolha \"Imprevisto pessoal\", " +
            "não escreva detalhes e conte o caso em Denunciar."

    /** Do Jurídico, caractere por caractere (iOS: `semDadosDeSaude`). Junto do campo livre, na desistência e no cancelamento pela casa. */
    const val SEM_DADOS_DE_SAUDE = "Não escreva dados de saúde."
}
