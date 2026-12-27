package br.com.frila.feature.vagas.detalhe

import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto

/** Status da candidatura nesta tela. */
enum class StatusCandidatura { NENHUMA, ENVIANDO, CONFIRMADA, PENDENTE, ERRO }

/** Resposta de `meus_turnos` dizendo se a conta já tem turno confirmado nesta vaga. */
enum class SituacaoTurnoDaVaga { CONFERINDO, SIM, NAO, NAO_SEI }

/** Estado da tela de detalhe da vaga. */
data class EstadoDetalheVaga(
    val vaga: VagaAbertaDto,
    val statusCandidatura: StatusCandidatura = StatusCandidatura.NENHUMA,
    val situacaoTurno: SituacaoTurnoDaVaga = SituacaoTurnoDaVaga.NAO,
    /** Id do turno confirmado desta conta na vaga, quando [situacaoTurno] == [SituacaoTurnoDaVaga.SIM]. */
    val turnoConfirmadoId: String? = null,
    /** Id do turno devolvido pela resposta de aceite imediato (urgência), para abrir direto o turno em "Ver meu turno". */
    val turnoDoAceiteId: String? = null,
    /** x74fh4Pv: id da candidatura pendente desta conta nesta vaga de seleção, quando encontrada ao reabrir ou após envio. */
    val candidaturaPendenteId: String? = null,
    /** x74fh4Pv: retirada da candidatura pendente em voo nesta tela. */
    val retirandoCandidatura: Boolean = false,
    val mensagem: String? = null,
    /** O detalhe lido do servidor (`detalhe_vaga`), quando a vaga foi aberta pelo id; nulo quando veio da lista. */
    val detalhe: VagaDto? = null,
    val navegarParaConfirmada: Boolean = false,
    val ehConflitoHorario: Boolean = false,
    val ehVagaPreenchida: Boolean = false,
    val ehVagaEncerrada: Boolean = false,
    val ehContaSuspensa: Boolean = false,
    /** `detalhe_vaga` respondeu `404` ou `200` sem posição aberta; só fecha a tela quando não há turno confirmado. */
    val detalheIndisponivel: Boolean = false,
    /**
     * A vaga aberta pelo feed já não está disponível: o `detalhe_vaga` respondeu `404`, ou `200` com a vaga encerrada ou preenchida,
     * e `meus_turnos` não apontou turno confirmado nem está em conferência. A tela diz isso e esconde o botão.
     */
    val indisponivel: Boolean = false,
    /** 422 `inelegivel` com `funcao_incompativel`: a tela de resultado oferece ajustar as funções (paridade iOS). */
    val ehFuncaoIncompativel: Boolean = false,
) {
    /*
     * Onde é: tudo da mesma leitura. O turno pode ter sido confirmado (ou desfeito) entre a lista e o detalhe, e misturar as duas mostraria
     * a frase do servidor como se fosse endereço. O detalhe é o mais novo; sem ele, vale a lista.
     */
    val local: String get() = detalhe?.local ?: vaga.local
    val regiaoAdministrativa: String get() = detalhe?.regiaoAdministrativa ?: vaga.regiaoAdministrativa

    /** A lista sempre traz a distância; o detalhe pode não trazer, e aí a tela não a mostra. */
    val distanciaKm: Double? get() = if (detalhe != null) detalhe.distanciaKm else vaga.distanciaKm

    /** `false`: o servidor pôs um texto no lugar do endereço, então não há mapa nem rota, e a distância vai até o centro da região. */
    val enderecoLiberado: Boolean
        get() = (if (detalhe != null) detalhe.enderecoLiberado else vaga.enderecoLiberado) != false

    /** A vaga da lista com o lugar da leitura mais nova, para a tela seguinte dizer o mesmo endereço que esta. */
    val vagaComOLugarLido: VagaAbertaDto
        get() = vaga.copy(
            local = local,
            regiaoAdministrativa = regiaoAdministrativa,
            distanciaKm = distanciaKm ?: vaga.distanciaKm,
            enderecoLiberado = enderecoLiberado,
        )

    /** Modo urgência (RN19): primeiro elegível confirma na hora. Modo seleção: fica pendente. */
    val ehModoUrgencia: Boolean
        get() = vaga.modo == "urgencia"
}

/** O aviso de uma vaga que já não está disponível (paridade com `TextosDoProfissional.Detalhe.naoEncontrada` do iOS). */
internal object TextosDaVagaIndisponivel {
    const val MENSAGEM = "Esta vaga não está mais disponível."
    const val FECHADA_TURNO_NAO_SEI =
        "Esta vaga não aceita mais candidatura. Se você já foi confirmado, o turno está em Meus turnos."
    const val VER_MEUS_TURNOS = "Ver meus turnos"
}
