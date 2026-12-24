package br.com.frila.app

/**
 * O `frila://` de fora que chega com o app já aberto (`onNewIntent`). Na abertura a frio quem segue o link é o próprio
 * grafo; com o app aberto ninguém segue se a navegação não for pedida.
 *
 * A `MainActivity` é exportada (qualquer app manda um `frila://`), então o link não passa por cima de tela de bloqueio
 * nem leva quem não entrou, ou quem não é profissional, às telas do profissional.
 */
internal fun podeSeguirLinkComAppAberto(papel: PapelDaRaiz?, padraoAtual: String?): Boolean =
    papel == PapelDaRaiz.Profissional && padraoAtual !in ROTAS_QUE_O_LINK_NAO_COBRE

private val ROTAS_QUE_O_LINK_NAO_COBRE = GuardaBiometrico.ROTAS_SEM_GATE + setOf(
    Rotas.ABERTURA,
    Rotas.ATUALIZACAO_OBRIGATORIA,
    Rotas.CONTA_SUSPENSA,
    Rotas.EXCLUSAO_DE_CONTA,
    Rotas.CRIAR_PERFIL,
)
