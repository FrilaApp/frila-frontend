package br.com.frila.feature.turnos.contratante

/** Textos do acompanhamento do turno pela casa (paridade com `TelaTurnoDoContratante.swift`). */
object TextosTurnoDoContratante {
    const val TITULO = "Turno"
    const val ROTULO_VOLTAR = "Voltar"
    /** O aviso do celular abriu o turno de outra casa da conta. */
    const val TURNO_DE_OUTRA_CASA = "Este turno é de %s, outra casa da sua conta."
    const val PROFISSIONAL = "Profissional"
    const val SEM_PROFISSIONAL = "Posição sem profissional confirmado."
    const val FUNCOES = "Funções: %s"
    /** mLr9rcAE (F7): link para o perfil público do profissional confirmado (paridade iOS `MinhasVagas.swift:1121`). */
    const val VER_PERFIL = "Ver perfil público"
    const val VER_PERFIL_DE = "Ver perfil público de %s"
    const val PEDIR_AJUDA = "Pedir ajuda com o turno"
    const val DENUNCIAR = "Denunciar"
    /** `TextosDaSeguranca.voceBloqueouProfissional` do iOS: o que a tela diz do profissional que a casa bloqueou. */
    const val VOCE_BLOQUEOU_PROFISSIONAL = "Você bloqueou este profissional"
    /** Como o iOS (`AcoesDeSeguranca.swift:46`): "Denunciar <nome>". */
    const val DENUNCIAR_ROTULO = "Denunciar %s"
    const val CHEGADA = "Chegada"
    /** Antes do fim do turno, no lugar de "Avaliar turno" (iOS `TextosDoProfissional.Avaliacao.liberaAs`). */
    const val AVALIACAO_LIBERA_AS = "A avaliação libera às %s"

    /** As quatro etapas do turno, como na tela do profissional (e o selo que repete a etapa atual). */
    const val ETAPA_CONFIRMADO = "Confirmado"
    const val ETAPA_A_CAMINHO = "A caminho"
    const val ETAPA_PRESENCA = "Presença"
    const val ETAPA_CONCLUIDO = "Concluído"
    const val SELO_PRESENCA_MARCADA = "Presença marcada"
    const val AGUARDANDO = "Aguardando o profissional chegar."
    const val A_CAMINHO = "%s está a caminho desde as %s."
    /** iOS `TelaTurnoDoContratante.swift:14` (`emAtraso`), usado em :446. */
    const val EM_ATRASO = "Passaram 15 minutos do início e não há check-in. Você pode esperar ou reabrir a vaga."
    /** A casa parou de procurar: o lugar não reabre, então a tela fala em encerrar o turno, e não em reabrir a vaga. */
    const val EM_ATRASO_SEM_REABRIR = "Passaram 15 minutos do início e não há check-in. Você pode esperar ou encerrar o turno."
    const val ENCERRAR_PERGUNTA = "Encerrar o turno?"
    const val ENCERRAR_AVISO = "Conta como falta para %s. A casa parou de procurar gente, então o lugar não reabre."
    const val ENCERRAR_TURNO = "Encerrar o turno"
    const val ENCERRANDO = "Encerrando…"
    const val FALTA_BUSCA_ENCERRADA = "Falta registrada. A casa parou de procurar gente, e o lugar não reabriu."
    const val CHECKIN_PENDENTE_COM_HORA = "%s fez o check-in às %s. Confirme a presença para ela contar."
    const val CHECKIN_PENDENTE = "%s fez o check-in. Confirme a presença para ela contar."
    const val CONFIRMAR_PRESENCA = "Confirmar presença"
    const val CONFIRMANDO = "Confirmando…"
    const val VERIFICADA = "Presença verificada"
    const val NAO_VERIFICADA = "Presença não verificada"
    /** 0KN99zCH (F8): detalhe da hora e tipo do check-in verificado (paridade iOS `TelaTurnoDoContratante.swift:39-41,63-73`). */
    const val CHECKIN_NO_LOCAL = "Check-in no local às %s."
    const val CHECKIN_MANUAL = "Check-in manual às %s."
    const val CHECKIN_GENERICO = "Check-in às %s."

    fun detalheDoCheckin(hora: String, tipo: String?): String = when (tipo) {
        "geolocalizado" -> CHECKIN_NO_LOCAL.format(hora)
        "manual" -> CHECKIN_MANUAL.format(hora)
        else -> CHECKIN_GENERICO.format(hora)
    }

    /** A posição cancelada, com os textos do iOS (`TelaTurnoDoContratante.swift`, `TextosDoAcompanhamento`). */
    const val SELO_CANCELADA = "Cancelada"
    const val CANCELAMENTO = "Cancelamento"
    const val POSICAO_CANCELADA = "Esta posição foi cancelada."
    const val CONTOU_FALTA = "Contou como falta para o profissional."
    const val NAO_CONTOU_FALTA = "Não contou como falta."
    const val MOTIVO_DO_CANCELAMENTO = "Motivo: %s"
    const val CANCELADA_EM = "Cancelada em %s."
    /** O profissional desistiu enquanto a casa cancelava: a folha fecha e a tela diz isto. */
    const val PROFISSIONAL_DESISTIU = "O profissional cancelou este turno. Você não precisa cancelar."
    const val NAO_CANCELA_MAIS = "Esta posição não pode mais ser cancelada."

    /** Causa que o app não conhece fica só com [POSICAO_CANCELADA]. */
    fun causaDoCancelamento(causa: String): String? = when (causa) {
        "profissional" -> "Cancelado pelo profissional."
        "estabelecimento" -> "Cancelado pelo estabelecimento."
        "reabertura_por_atraso" -> "Reabertura por atraso."
        "no_show_sem_checkin" -> "Turno encerrado sem check-in."
        else -> null
    }

    const val CONFIRMADA_AGORA = "Presença confirmada."
    const val JA_CONFIRMADA = "Essa presença já estava confirmada."

    const val REABRIR_VAGA = "Reabrir vaga"
    const val REABRINDO = "Reabrindo…"
    const val REABRIR_PERGUNTA = "Reabrir a vaga?"
    const val REABRIR_AVISO = "Conta como falta para %s, e a vaga volta a ser oferecida a outros profissionais."
    /** Vaga direta (`origem = chamada_direta`). Diverge do iOS `TelaTurnoDoContratante.swift:19` de propósito: sem "publicar para todos", que o Android não libera nesse estado (`AcompanharChamadasViewModel` exige nenhuma chamada aceita). Provisório até o texto final do Fabrício. */
    const val REABRIR_AVISO_DIRETA =
        "Conta como falta para %s. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa."
    const val REABRIR_CONFIRMAR = "Reabrir vaga"
    const val ESPERAR = "Esperar"
    const val VAGA_REABERTA = "Vaga reaberta. A falta foi registrada, e a posição voltou a ser oferecida."
    /** Diverge do iOS `TelaTurnoDoContratante.swift:24` de propósito (sem "publicar para todos"). */
    const val VAGA_REABERTA_DIRETA =
        "Vaga reaberta. A falta foi registrada, e a posição ficou aberta só para você chamar outra pessoa."
    const val FALTA_SEM_REABERTURA = "Falta registrada. Falta menos de 1 hora para o fim do turno, e a vaga não foi reaberta."
    const val ERRO_ANTES_DA_TOLERANCIA = "Ainda não passaram 15 minutos do início do turno."
    const val ERRO_CHECKIN_REGISTRADO = "O profissional já fez o check-in. A vaga não pode ser reaberta."
    const val ERRO_SITUACAO_MUDOU = "A situação deste turno mudou. Atualize a tela."
    /** Texto do Jurídico, caractere por caractere. */
    const val CANCELAR_PRESENCA_CONFIRMADA =
        "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. " +
            "Em caso de perigo, ligue 190.\n\n" +
            "Se houve um problema, toque em \"Pedir ajuda com o turno\"."
    const val ERRO_REABRIR_SEM_PERMISSAO = "Você não tem permissão para reabrir a vaga deste turno."
    /** TEXTO PROVISÓRIO (o final é do Fabrício): a resposta se perdeu, e o servidor pode ter reaberto a vaga e registrado a falta. */
    const val ERRO_REABRIR_RESULTADO_INCERTO = "Não deu para confirmar se a vaga foi reaberta. Atualize a tela antes de tentar de novo."

    const val ERRO_CHECKIN_PENDENTE = "O profissional ainda não fez o check-in. Não há presença para confirmar."
    const val ERRO_NAO_ENCONTRADO = "Não encontramos este turno."
    const val ERRO_SEM_PERMISSAO = "Você não tem permissão para confirmar a presença neste turno."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    const val ERRO_SEM_REDE = "Sem conexão. A confirmação não foi enviada. Tente de novo quando a internet voltar."
    const val ERRO_GENERICO = "Não foi possível confirmar a presença. Tente novamente."
}
