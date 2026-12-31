package br.com.frila.app

import android.content.Intent
import br.com.frila.feature.equipe.casa.extrairTokenDoConvite

/**
 * O `frila://` de fora que chega com o app já aberto (`onNewIntent`). Na abertura a frio quem segue o link é o próprio
 * grafo; com o app aberto ninguém segue se a navegação não for pedida.
 *
 * A `MainActivity` é exportada (qualquer app manda um `frila://`), então o link não passa por cima de tela de bloqueio
 * nem leva quem não entrou, ou quem não é profissional, às telas do profissional.
 */
internal fun podeSeguirLinkComAppAberto(papel: PapelDaRaiz?, padraoAtual: String?): Boolean =
    papel == PapelDaRaiz.Profissional && padraoAtual !in ROTAS_QUE_O_LINK_NAO_COBRE

/**
 * Valida e normaliza um intent `ACTION_VIEW` de link HTTPS de convite (`NUapsI9J`).
 * Aceita apenas esquema `https`, path estrito `/app/convite`, sem query string, host oficial
 * (`frilabr.com`, e `frila-web-dev.frilabr.workers.dev` apenas em debug) e fragmento de 64 hex.
 * Nunca loga o link nem o token.
 */
internal fun extrairLinkDeConviteDoIntent(
    intent: Intent?,
    permitirHostDev: Boolean = BuildConfig.DEBUG,
): String? {
    if (intent?.action != Intent.ACTION_VIEW) return null
    val uri = intent.data ?: return null
    val raw = intent.dataString?.trim() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (uri.path != "/app/convite") return null
    if (uri.encodedQuery != null) return null
    val host = uri.host?.lowercase() ?: return null
    val hostPermitido = host == "frilabr.com" || (permitirHostDev && host == "frila-web-dev.frilabr.workers.dev")
    if (!hostPermitido) return null
    val token = extrairTokenDoConvite(raw) ?: return null
    return "https://$host/app/convite#$token"
}

/**
 * Inutiliza o dado de convite no [Intent] após leitura/consumo/descarte para que recriação da
 * `MainActivity` ou troca de conta nunca restaure o token a partir do `Intent` original.
 * Copia apenas a lista explícita de extras internos necessários (flags de abertura), sem copiar
 * extras arbitrários do intent externo.
 */
internal fun inutilizarIntentDeConvite(
    intent: Intent?,
    permitirHostDev: Boolean = BuildConfig.DEBUG,
): Intent? {
    if (intent == null || extrairLinkDeConviteDoIntent(intent, permitirHostDev) == null) return null
    return Intent(Intent.ACTION_MAIN).apply {
        intent.component?.let { component = it }
        intent.`package`?.let { setPackage(it) }
        if (intent.hasExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA)) {
            putExtra(
                PoliticaDaAbertura.EXTRA_PULAR_ABERTURA,
                intent.getBooleanExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, false),
            )
        }
        if (intent.hasExtra(PoliticaDaAbertura.EXTRA_ABERTURA_NO_TEMPO)) {
            putExtra(
                PoliticaDaAbertura.EXTRA_ABERTURA_NO_TEMPO,
                intent.getFloatExtra(PoliticaDaAbertura.EXTRA_ABERTURA_NO_TEMPO, -1f),
            )
        }
    }
}

/**
 * Enquanto a pessoa ainda está entrando no app (cold start deslogado no fluxo de autenticação,
 * etapas autenticadas intermediárias do mesmo login como definir senha, consentimento ou cadastro
 * inicial, desbloqueio biométrico ou tela de abertura), o convite aguarda em memória para ser
 * retomado logo após sessão e perfil habilitados. Rotas terminais/bloqueadas descartam imediatamente
 * e logout/troca de conta limpa a pendência em `sairPara`.
 */
internal fun deveAguardarAutenticacaoParaConvite(padraoAtual: String?, autenticado: Boolean): Boolean =
    padraoAtual == null || padraoAtual in ROTAS_DE_AGUARDO_DO_CONVITE

private val ROTAS_DE_AGUARDO_DO_CONVITE = setOf(
    Rotas.ABERTURA,
    Rotas.DESBLOQUEIO,
    Rotas.ENTRADA,
    Rotas.CRIAR_CONTA,
    Rotas.RECUPERAR_SENHA,
    Rotas.CODIGO,
    Rotas.DEFINIR_SENHA,
    Rotas.CONSENTIMENTO_FALHAS,
    Rotas.CADASTRO,
)

/**
 * Decide se um link HTTPS de convite pode abrir a tela "Tenho um convite": exige sessão autenticada,
 * conta contratante (com casa ou ainda sem casa) e rota atual fora de telas de entrada/abertura/bloqueio.
 * Profissional, deslogado ou bloqueado nunca atravessa a guarda.
 */
internal fun podeAbrirConvitePorLink(
    papel: PapelDaRaiz?,
    contaContratante: Boolean,
    padraoAtual: String?,
    autenticado: Boolean,
): Boolean {
    if (!autenticado || padraoAtual == null || padraoAtual in ROTAS_QUE_O_LINK_NAO_COBRE) return false
    if (papel == PapelDaRaiz.Profissional) return false
    return papel is PapelDaRaiz.Contratante || contaContratante
}

private val ROTAS_QUE_O_LINK_NAO_COBRE = GuardaBiometrico.ROTAS_SEM_GATE + setOf(
    Rotas.ABERTURA,
    Rotas.ATUALIZACAO_OBRIGATORIA,
    Rotas.CONTA_SUSPENSA,
    Rotas.EXCLUSAO_DE_CONTA,
    Rotas.CRIAR_PERFIL,
)
