package br.com.frila.feature.suporte

/** Textos de "Pessoas e locais bloqueados" (RF26, decisão A8; paridade com `TextosBloqueios.swift`). */
object TextosBloqueios {
    const val TITULO = "Pessoas e locais bloqueados"
    const val ROTULO_VOLTAR = "Voltar"
    const val EXPLICACAO =
        "Pessoas e estabelecimentos que você bloqueou. Ao desbloquear, vocês voltam a se cruzar em vagas, " +
            "notificações e candidaturas."
    /** T13 (profissional, lista não vazia). */
    const val EXPLICACAO_ESTABELECIMENTO =
        "Se você bloqueou um estabelecimento, outros em que as mesmas pessoas estejam também podem aparecer aqui. " +
            "Desbloquear um pode desbloquear os outros."
    const val CARREGANDO = "Carregando os bloqueios…"
    const val VAZIO_TITULO = "Nenhum bloqueio ativo"
    const val VAZIO_MENSAGEM = "Quando você bloquear uma pessoa ou um estabelecimento, eles aparecerão aqui."
    const val DESBLOQUEAR = "Desbloquear"
    const val DESBLOQUEANDO = "Desbloqueando…"
    const val MANTER_BLOQUEIO = "Manter bloqueio"
    const val BLOQUEANDO_DE_NOVO = "Bloqueando…"
    const val CONFIRMAR_DESBLOQUEIO = "Desbloquear este perfil?"
    const val CANCELAR = "Cancelar"
    const val TENTAR_NOVAMENTE = "Tentar novamente"
    const val TIPO_PROFISSIONAL = "Profissional"
    const val TIPO_ESTABELECIMENTO = "Estabelecimento"

    const val SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val CONTA_SUSPENSA = "Sua conta está suspensa. Enquanto a suspensão durar, os bloqueios não mudam."
    const val ERRO_CARREGAR = "Não foi possível carregar os bloqueios. Tente novamente."
    const val ERRO_DESBLOQUEAR = "Não foi possível desfazer o bloqueio. Tente novamente."
    const val BLOQUEIO_CONTINUA =
        "O bloqueio continua valendo. Não deu para desbloquear agora. Tente de novo em instantes."
    const val DESBLOQUEIO_NAO_CONFIRMADO =
        "Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir."
    const val BLOQUEIO_NAO_CONFIRMADO =
        "Não deu para confirmar se o bloqueio foi feito. Atualize a lista para conferir."
    const val ATUALIZAR_A_LISTA = "Atualizar a lista"

    fun efeitoDesbloqueio(nome: String): String =
        "Ao desbloquear $nome, vocês voltam a se cruzar em notificações, listas e candidaturas."

    /** T13 (profissional, confirmação de desbloqueio). */
    fun efeitoDesbloqueioEstabelecimento(nome: String): String =
        "Ao desbloquear $nome, vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. " +
            "Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. " +
            "Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio."

    /** T13 (profissional, pós-desbloqueio). */
    fun recadoDesbloqueado(nome: String): String =
        "$nome foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto."

    /** T13 (profissional): texto neutro quando o rebloqueio aguarda confirmação na lista. */
    fun recadoBloqueioEmDuvida(nome: String): String =
        "Se quiser garantir, envie novamente o bloqueio de $nome."

    fun rotuloBloquearDeNovo(nome: String): String = "Bloquear $nome de novo"

    fun rotuloDesbloquear(nome: String): String = "$DESBLOQUEAR $nome"

    fun rotuloDoTipo(alvoTipo: String): String = if (alvoTipo == "estabelecimento") TIPO_ESTABELECIMENTO else TIPO_PROFISSIONAL
}
