package br.com.frila.core.rede

/**
 * Contas de revisão da Google Play (`docs/android/04-seguranca-e-sessao.md` §3): permitem
 * que o time de revisão da Play Store teste o app sem acesso a caixa de e-mail real.
 */
object DemonstracaoContas {
    const val EMAIL_PROFISSIONAL = "revisao-profissional@frilabr.com"
    const val EMAIL_CONTRATANTE = "revisao-contratante@frilabr.com"

    /**
     * Lista fechada, a mesma do iPhone (`DemonstracaoContas`, em Swift). Quem decide quem entra é o servidor. As de
     * `frila.app`, domínio que não é nosso, continuam aqui para o app nunca pedir código por e-mail para elas.
     */
    private val EMAILS_DE_DEMONSTRACAO = setOf(
        EMAIL_PROFISSIONAL,
        EMAIL_CONTRATANTE,
        "revisao-profissional@frila.app",
        "revisao-contratante@frila.app",
    )

    /** O app habilita o domínio de teste só em debug; o padrão mantém apenas as contas de revisão da lista. */
    fun ehContaDeDemonstracao(email: String, permitirDominioDeTeste: Boolean = false): Boolean {
        val normalizado = email.trim().lowercase()
        return normalizado in EMAILS_DE_DEMONSTRACAO ||
            (permitirDominioDeTeste && normalizado.endsWith("@frila.test"))
    }
}
