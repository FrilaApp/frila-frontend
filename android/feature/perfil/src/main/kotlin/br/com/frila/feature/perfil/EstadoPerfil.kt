package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.UsuarioDto

/** Status da tela de perfil. */
enum class StatusPerfil { CARREGANDO, SUCESSO, ERRO }

/** Status do fluxo de exclusão de conta (RF25/RN15/RNF08, UC16). */

/**
 * Status do upload/compressão do avatar de perfil (RF03/RNF04). Sem `ENVIANDO`: não há endpoint
 * remoto de avatar no contrato atual (MEDIDO em openapi.yaml/Dtos.kt — ver nota em
 * [CompressorDeFotoPerfil]), então não existe uma etapa de envio de rede a representar aqui.
 */
enum class StatusFotoPerfil { OCIOSO, COMPRIMINDO, SUCESSO, ERRO }

/**
 * Resumo de remunerações acordadas (RF16): soma dos valores de [TurnoDto.valorAcordadoCentavos]
 * dos turnos `cumprida` (concluído) e `confirmada` (pendente) do profissional. Turnos `cancelada`
 * nunca entram nesta soma. O Frila não é parte do pagamento (RN09 / Zero Escrow) — este resumo é
 * só a leitura dos valores combinados diretamente entre profissional e estabelecimento, nunca um
 * saldo, carteira ou extrato de uma conta mantida pelo app.
 */
data class ResumoFinanceiroPerfil(
    val totalConcluidoCentavos: Long,
    val totalPendenteCentavos: Long,
    val turnosCumpridosQtd: Int,
    val turnosAgendadosQtd: Int,
) {
    val totalGeralCentavos: Long get() = totalConcluidoCentavos + totalPendenteCentavos

    val totalConcluidoFormatado: String get() = Dinheiro(totalConcluidoCentavos).formatado()
    val totalPendenteFormatado: String get() = Dinheiro(totalPendenteCentavos).formatado()
    val totalGeralFormatado: String get() = Dinheiro(totalGeralCentavos).formatado()

    val temHistorico: Boolean get() = (turnosCumpridosQtd + turnosAgendadosQtd) > 0

    companion object {
        val VAZIO = ResumoFinanceiroPerfil(
            totalConcluidoCentavos = 0,
            totalPendenteCentavos = 0,
            turnosCumpridosQtd = 0,
            turnosAgendadosQtd = 0,
        )
    }
}

/** Estado da tela de perfil do profissional (RF02/RF03/RF16/RF25). */
data class EstadoPerfil(
    val status: StatusPerfil = StatusPerfil.CARREGANDO,
    /** `minha_conta`: diz quem é a conta. A casa não tem perfil profissional e o perfil dela é a conta. */
    val conta: UsuarioDto? = null,
    val perfil: PerfilProfissionalDto? = null,
    val mensagemErro: String? = null,
    /** 404 em `meu_perfil_profissional`: profissional cadastrado ainda sem perfil/ponto base. */
    val perfilNaoEncontrado: Boolean = false,
    /** "Sair de todos os dispositivos" em voo (iOS: `revogandoDispositivos`): trava a ação e o segundo toque. */
    val revogandoDispositivos: Boolean = false,
    /** A falha do pedido, mostrada junto da ação com o perfil carregado ou não (iOS: `erroAoRevogar`). Não é o `mensagemErro` do carregamento. */
    val erroAoRevogar: String? = null,
    val resumoFinanceiro: ResumoFinanceiroPerfil? = null,
    /** RF16/RNF10: turnos usados para montar o extrato em PDF (mesma lista de [resumoFinanceiro]). */
    val turnosExtrato: List<TurnoDto> = emptyList(),
    val bio: String = "",
    val bioEmEdicao: String = "",
    val estaEditandoBio: Boolean = false,
    val especialidadesDisponiveis: List<String> = ESPECIALIDADES_PADRAO,
    val especialidadesSelecionadas: Set<String> = emptySet(),
    /** RF03/RNF04: caminho absoluto do avatar já comprimido e persistido em `filesDir`. */
    val fotoLocalPath: String? = null,
    val statusFoto: StatusFotoPerfil = StatusFotoPerfil.OCIOSO,
    val mensagemErroFoto: String? = null,
    /** RN15: desbloqueio rápido por biometria/credencial, lido de `ArmazenamentoDeSessao`. */
    val biometriaAtivada: Boolean = false,
    /** RF06: preferências locais de notificação por canal, padrão todas ativadas. */
    val notificacaoUrgenciaAtivada: Boolean = true,
    val notificacaoTurnosAtivada: Boolean = true,
    val notificacaoSistemaAtivada: Boolean = true,
) {
    val caracteresRestantesBio: Int
        get() = LIMITE_MAXIMO_BIO - bioEmEdicao.length

    /** Conta de casa (contratante): o perfil mostra a conta e os atalhos da casa, nunca o perfil profissional. */
    val ehContratante: Boolean
        get() = conta?.perfil == PERFIL_CONTRATANTE

    /** Só `profissional` conta: papel ausente (a conta não chegou) ou desconhecido não é profissional. */
    val ehProfissional: Boolean
        get() = conta?.perfil == PERFIL_PROFISSIONAL

    companion object {
        const val LIMITE_MAXIMO_BIO = 280

        /** Valor de `perfil` em `minha_conta` para a conta de casa (o mesmo que `DestinoDaConta` lê). */
        const val PERFIL_CONTRATANTE = "contratante"
        const val PERFIL_PROFISSIONAL = "profissional"

        val ESPECIALIDADES_PADRAO: List<String> = listOf(
            "Coquetelaria clássica",
            "Barista e cafés especiais",
            "Vinhos e sommellerie",
            "Parrilla e churrasco",
            "Eventos corporativos",
            "Casamentos e celebrações",
            "Buffet volante",
            "Confeitaria e sobremesas",
            "Cozinha quente",
            "Cozinha internacional",
        )
    }
}
