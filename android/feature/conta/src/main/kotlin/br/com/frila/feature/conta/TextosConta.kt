package br.com.frila.feature.conta

/** Textos normativos em português brasileiro (paridade com `TextosExclusaoDeConta.swift` e `TextosContaSuspensa.swift`). */
object TextosExclusaoDeConta {
    // Texto exato aprovado pelo Jurídico (pedidos 18 e 19).
    const val TITULO = "Excluir conta"
    const val ROTULO_VOLTAR = "Voltar"
    const val AVISO = "Atenção: a exclusão da sua conta é permanente e não poderá ser desfeita."
    const val SECAO_O_QUE_ACONTECE = "O que acontece ao excluir sua conta:"
    const val CONSEQUENCIA_ANONIMIZACAO =
        "Seu acesso e seu e-mail são apagados na hora, e seu nome vira \"Conta encerrada\". Depois de 15 dias, na rotina " +
            "diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns " +
            "registros ficam: veja a seção 6 da Política de Privacidade."
    const val CONSEQUENCIA_TURNOS =
        "Os turnos futuros do profissional são cancelados, sem contar como falta. Para quem contrata, as vagas " +
            "abertas e os turnos futuros são cancelados quando a conta é a única com acesso ao estabelecimento. Turnos em " +
            "andamento seguem até o fim."
    const val TITULO_TURNOS_FUTUROS = "Turnos futuros vinculados à conta"
    const val CARREGANDO_TURNOS = "Verificando turnos futuros…"

    const val SEM_TURNOS_FUTUROS = "Nenhum turno futuro encontrado na consulta."

    /** A consulta da casa olha os próximos 12 meses do painel (paridade com `listaLimitada` do iOS). */
    const val LISTA_LIMITADA =
        "A lista pode estar incompleta: consultamos os próximos 12 meses dos estabelecimentos. " +
            "Você pode continuar com a exclusão."
    const val LISTA_TURNOS_INDISPONIVEL =
        "A lista de turnos está indisponível ou desatualizada. Você pode continuar com a exclusão."
    const val TENTAR_NOVAMENTE_TURNOS = "Tentar novamente"
    const val CONSEQUENCIA_PRAZO =
        "As cópias de segurança são cifradas. Seus dados saem do armazenamento externo em 14 dias e, do computador da " +
            "equipe, quando as cópias que ainda os têm forem trocadas pelas mais novas."
    const val CONFIRMACAO_CHECK =
        "Estou ciente das consequências e confirmo a exclusão definitiva da minha conta"
    const val BOTAO_EXCLUIR = "Excluir minha conta definitivamente"
    const val EXCLUINDO = "Excluindo conta…"
    const val DIALOGO_TITULO = "Excluir conta definitivamente?"
    const val DIALOGO_MENSAGEM =
        "Esta ação é irreversível. O que é apagado, o que fica e o cancelamento de turnos seguem as condições " +
            "informadas antes desta confirmação."
    const val DIALOGO_CONFIRMAR = "Sim, excluir minha conta"
    const val CANCELAR = "Cancelar"
    const val CONCLUIDA_TITULO = "Conta excluída"
    const val CONCLUIDA_VOLTAR = "Voltar para a entrada"
    const val ERRO_ADMIN_UNICO =
        "Você é o único administrador de um estabelecimento com outros membros. Torne outra pessoa administradora ou " +
            "retire os outros membros e tente de novo. Se não conseguir, escreva para suporte@frilabr.com."
    const val ERRO_SEM_REDE =
        "A conta não foi excluída por falta de conexão. Verifique sua internet e tente novamente."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    /** A resposta se perdeu e a conferência também falhou (o texto da web, `conta-dados.ts`, no jeito do app). */
    const val NAO_CONFIRMADA =
        "Não deu para confirmar se a sua conta foi excluída. Espere um minuto e tente de novo: se ela já tiver sido excluída, " +
            "aparece \"Conta excluída\"."
    /** Excluída, mas a resposta com o resumo se perdeu. */
    const val CONCLUIDA_SEM_RESUMO =
        "Sua conta foi excluída. Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de " +
            "Privacidade."
    const val SESSAO_MUDOU =
        "A conta deste aparelho mudou ou a sessão terminou. Nada foi excluído. Entre na conta que quer excluir e tente de novo."
    const val EXCLUIDA_COM_OUTRA_CONTA = "A conta foi excluída. O aparelho já está em outra conta, e nada dela foi apagado."
    const val ERRO_GENERICO = "Não foi possível concluir a exclusão da conta. Tente novamente."

    /** Os turnos só entram quando algum foi cancelado, como na web. */
    fun concluidaResumo(turnosCancelados: Int): String =
        (if (turnosCancelados > 0) "Turnos cancelados: $turnosCancelados. " else "") + "Seu acesso foi apagado. " +
            "Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade."
}

object TextosContaSuspensa {
    const val TITULO = "Conta suspensa"
    const val SUBTITULO = "Sua conta está temporariamente suspensa."
    const val AVISO_PRINCIPAL = "O acesso aos serviços do Frila está suspenso."
    const val SECAO_MOTIVO = "Informações da suspensão"
    const val MOTIVO_TITULO = "Motivo informado"
    const val DESDE_TITULO = "Suspensa desde"
    const val SECAO_SUPORTE = "Precisa de ajuda?"
    const val PRAZO_SUPORTE = "A Equipe Frila responde por e-mail em até 5 dias úteis."
    const val BOTAO_SUPORTE = "Falar com o suporte"
    const val BOTAO_EXCLUIR = "Excluir conta"
    const val BOTAO_SAIR = "Sair da conta"

    // Contestação da suspensão (paridade com `TextosContaSuspensa.swift`)
    const val CARREGANDO = "Carregando a situação da conta."
    const val PRAZO_ANALISE = "A Equipe Frila responde contestações em até 5 dias úteis."
    const val SECAO_CONTESTACAO = "Contestação"
    const val BOTAO_CONTESTAR = "Contestar suspensão"
    const val ROTULO_RELATO = "Motivos da contestação"
    const val DICA_RELATO = "Mínimo de 10 caracteres."
    /** O exemplo DENTRO do campo vazio (iOS: `promptRelato`, `TextosContaSuspensa.swift:13`). */
    const val EXEMPLO_RELATO = "Descreva seus argumentos para contestar a suspensão\u2026"
    /** No lugar da dica de 10 caracteres quando o relato já a atende (iOS: `relatoValidoAcessibilidade`, `TextosContaSuspensa.swift:16`). */
    const val RELATO_MINIMO_ATENDIDO = "Mínimo de caracteres atendido"
    const val BOTAO_ENVIAR = "Enviar contestação"
    const val ENVIANDO = "Enviando contestação…"
    const val CANCELAR = "Cancelar"
    const val EM_ANALISE = "Em análise"
    const val PROTOCOLO_TITULO = "Protocolo de contestação"
    const val PROTOCOLO_NUMERO = "Número do protocolo"
    const val PROTOCOLO_DATA = "Enviado em"
    const val PRAZO_RESPOSTA = "Previsão de resposta até"
    const val MENSAGEM_EM_ANALISE =
        "Sua contestação foi enviada e está em análise pela Equipe Frila. Você receberá uma notificação e resposta por e-mail dentro do prazo informado."
    const val MENSAGEM_APOS_PRAZO = "A resposta da Equipe Frila é enviada por e-mail. Para qualquer recurso adicional, escreva para %s."
    const val CONTESTACAO_JA_EXISTE = "Já existe uma contestação para esta suspensão."
    const val RELATO_MINIMO = "O relato deve conter pelo menos 10 caracteres."
    const val RELATO_OBRIGATORIO = "Informe o motivo da contestação antes de enviar."
    const val CONTA_REATIVADA = "Sua conta foi reativada."
    const val ERRO_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    const val ERRO_GENERICO = "Não foi possível concluir esta ação. Tente novamente."
}

/** Textos de contestar o despacho (paridade com a parte de contestação de `TextosPorQueReceboVagas.swift`). */
object TextosContestarDespacho {
    const val TITULO = "Algo não bate?"
    const val EXPLICACAO = "Se você acha que deveria ter recebido uma vaga, peça a revisão. A Equipe Frila responde por e-mail em até 5 dias úteis."
    const val ROTULO_RELATO = "O que aconteceu"
    const val DICA_RELATO = "Mínimo de 10 caracteres."
    /** O exemplo DENTRO do campo vazio (iOS: `promptRelato`, `TextosPorQueReceboVagas.swift:32`). */
    const val EXEMPLO_RELATO = "Conte qual vaga esperava receber e por quê\u2026"
    /** No lugar da dica de 10 caracteres quando o relato já a atende (iOS: `relatoValidoAcessibilidade`, `TextosPorQueReceboVagas.swift:34`). */
    const val RELATO_MINIMO_ATENDIDO = "Mínimo de caracteres atendido"
    const val BOTAO_ENVIAR = "Enviar pedido"
    const val ENVIANDO = "Enviando pedido…"
    const val VOLTAR = "Voltar"
    const val PEDIDO_ENVIADO = "Pedido de revisão enviado"
    const val PROTOCOLO_NUMERO = "Número do protocolo"
    const val PROTOCOLO_DATA = "Enviado em"
    const val PRAZO_RESPOSTA = "Previsão de resposta até"
    const val MENSAGEM_ENVIADO = "A Equipe Frila vai responder por e-mail dentro do prazo informado."
    const val CONTESTACAO_JA_ABERTA =
        "Já existe uma contestação deste despacho. A resposta da Equipe Frila vai por e-mail. Qualquer recurso adicional deve ser enviado por e-mail."
    const val RELATO_OBRIGATORIO = "Conte o que aconteceu antes de enviar."
    const val RELATO_MINIMO = "O relato deve conter pelo menos 10 caracteres."
    const val CONTA_SUSPENSA = "Sua conta está suspensa. Enquanto a suspensão durar, não é possível pedir a revisão."
    const val LIMITE_EXCEDIDO = "Muitos pedidos em pouco tempo. Aguarde antes de tentar novamente."
    const val ERRO_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    const val ERRO_ENVIAR = "Não foi possível enviar o pedido. Tente novamente."
}
