package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo

/** Textos em português brasileiro (paridade com `TextosDaSeguranca.swift`). */
object TextosSuporte {
    /** Iguais a `TextosDaSeguranca.sobreAFoto` e `sobreAFotoExplicacao` do iOS (CD-RF12). */
    const val SOBRE_A_FOTO = "A denúncia é sobre a foto de perfil"
    const val SOBRE_A_FOTO_EXPLICACAO = "Marque se o problema está na foto. A Equipe Frila analisa a foto denunciada."

    const val TITULO = "Denunciar"
    const val ROTULO_VOLTAR = "Voltar"
    const val EMERGENCIA = "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)"
    /** Texto do Jurídico, caractere por caractere. Fica logo depois de [EMERGENCIA], sempre à vista, em qualquer motivo. */
    const val VIOLENCIA_CONTRA_A_MULHER =
        "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora."
    const val LIGAR_190 = "Ligar 190 — Polícia Militar"
    const val LIGAR_180 = "Ligar 180 — Central de Atendimento à Mulher"
    const val SECAO_MOTIVO = "Motivo da denúncia"
    const val SECAO_RELATO = "Relato"
    const val RELATO_DICA = "Mínimo de 10 caracteres."
    /** Igual ao de cancelar turno (iOS: `TextosDoCancelamento.motivoObrigatorio`). */
    const val MOTIVO_OBRIGATORIO = "Escolha um motivo para continuar."
    const val RELATO_MINIMO = "O relato deve conter pelo menos 10 caracteres."
    const val RELATO_VALIDO = "Mínimo de caracteres atendido"
    const val ASSOCIADA_AO_TURNO = "Esta denúncia será associada ao turno."
    const val ASSOCIADA_A_CHAMADA = "Esta denúncia será associada à chamada."
    const val ENVIAR = "Enviar denúncia"
    const val ENVIANDO = "Enviando denúncia…"
    const val ENVIADA = "Denúncia enviada"
    const val PROTOCOLO = "Número do protocolo"
    const val PRAZO = "Resposta por e-mail até"
    const val CONCLUIR = "Concluir"
    const val BLOQUEAR = "Bloquear"
    const val BLOQUEANDO = "Bloqueando…"
    const val BLOQUEADO = "Você bloqueou este perfil"
    /** `TextosDaSeguranca.voceBloqueouEstabelecimento` do iOS: a chamada recebida é sempre de um estabelecimento. */
    const val BLOQUEOU_ESTABELECIMENTO = "Você bloqueou este estabelecimento"
    /** O nome vai na descrição de acessibilidade, como o `accessibilityLabel` do iOS ("Denunciar <nome>"). */
    const val DENUNCIAR_NOME = "Denunciar %s"
    const val BLOQUEAR_NOME = "Bloquear %s"
    const val BLOQUEIO_CONFIRMAR = "Sim, bloquear"
    const val BLOQUEIO_TITULO = "Bloquear este perfil?"
    const val BLOQUEIO_EFEITO =
        "Vocês não voltam a se cruzar em notificações, listas ou candidaturas. " +
            "O bloqueio vale para todo o estabelecimento e você pode desfazer quando quiser no seu perfil."
    /** T13 (profissional, estabelecimento): texto exato de `frila-docs/design/o-que-nao-pode-sumir-das-telas.md`. */
    const val BLOQUEIO_EFEITO_ESTABELECIMENTO =
        "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. " +
            "Ele vale para a equipe de hoje do estabelecimento e, se houver, para outros estabelecimentos em que essas pessoas estejam. " +
            "Você pode desfazer quando quiser no seu perfil."

    /**
     * T13 (casa, antes de bloquear um profissional), com a regra ligada, do mesmo documento. Quem pode desfazer não se repete
     * aqui: [REGRA_DO_BLOQUEIO], sempre logo abaixo deste efeito, já o diz.
     */
    const val BLOQUEIO_EFEITO_CASA =
        "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. " +
            "O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela."

    fun efeitoBloqueio(alvoTipo: TipoDeAlvo, comRegra: Boolean): String = when {
        alvoTipo == TipoDeAlvo.ESTABELECIMENTO -> BLOQUEIO_EFEITO_ESTABELECIMENTO
        comRegra -> BLOQUEIO_EFEITO_CASA
        else -> BLOQUEIO_EFEITO
    }
    const val CANCELAR = "Cancelar"
    const val REGRA_DO_BLOQUEIO =
        "O bloqueio não cancela turno já confirmado. Ele pode alcançar outros estabelecimentos com pessoas em comum e, " +
            "no bloqueio feito por um estabelecimento, outra pessoa da equipe também pode desfazer."
    const val ACEITE_ANTES_DOS_TERMOS = "Ao bloquear, você aceita esta regra dos "
    const val TERMOS_DE_USO = "Termos de Uso"
    const val ACEITE_DEPOIS_DOS_TERMOS = " (seção 8)."
    const val INDISPONIVEL = "Perfil indisponível"
    const val ERRO_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val ERRO_DADOS = "Não foi possível enviar estes dados. Confira as informações e tente novamente."
    const val ERRO_GENERICO = "Não foi possível concluir esta ação. Tente novamente."
    const val DUVIDA_TITULO = "Não deu para confirmar"
    const val DUVIDA_DENUNCIA = "Envie de novo por esta tela, sem sair: assim a denúncia não duplica."
    const val DUVIDA_DENUNCIA_MUDOU_TITULO = "Você mudou a denúncia"
    const val DUVIDA_DENUNCIA_MUDOU =
        "Ela vai como uma denúncia nova, e a primeira continua valendo se tiver chegado."
    const val DUVIDA_BLOQUEIO =
        "Não dá para saber daqui se o bloqueio foi feito. Confira em ${TextosBloqueios.TITULO}, no seu perfil, antes de contar com ele."

    fun nome(motivo: MotivoDenuncia): String = when (motivo) {
        MotivoDenuncia.ASSEDIO -> "Assédio"
        MotivoDenuncia.DISCRIMINACAO -> "Discriminação"
        MotivoDenuncia.RISCO_SEGURANCA -> "Risco à segurança"
        MotivoDenuncia.OUTRO -> "Outro"
        MotivoDenuncia.CONTEUDO_INTIMO, MotivoDenuncia.VIOLENCIA_MULHER -> TextosDenunciaUrgente.motivo(motivo)
    }
}
