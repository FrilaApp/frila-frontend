package br.com.frila.feature.vagas.detalhe

import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto

/** Status da candidatura nesta tela. */
enum class StatusCandidatura { NENHUMA, ENVIANDO, CONFIRMADA, PENDENTE, ERRO }

/** Estado da tela de detalhe da vaga. */
data class EstadoDetalheVaga(
    val vaga: VagaAbertaDto,
    val statusCandidatura: StatusCandidatura = StatusCandidatura.NENHUMA,
    val mensagem: String? = null,
    /** O detalhe lido do servidor (`detalhe_vaga`), quando a vaga foi aberta pelo id; nulo quando veio da lista. */
    val detalhe: VagaDto? = null,
    val navegarParaConfirmada: Boolean = false,
    val ehConflitoHorario: Boolean = false,
    val ehVagaPreenchida: Boolean = false,
    val ehVagaEncerrada: Boolean = false,
    val ehContaSuspensa: Boolean = false,
    /**
     * A vaga aberta pelo feed já não está disponível: o `detalhe_vaga` respondeu `404`, ou `200` com a vaga encerrada ou preenchida. A
     * tela diz isso e esconde o botão. Falha de rede não marca (fica o que veio do feed).
     */
    val indisponivel: Boolean = false,
    /** 422 `inelegivel` com `funcao_incompativel`: a tela de resultado oferece ajustar as funções (paridade iOS). */
    val ehFuncaoIncompativel: Boolean = false,
    /** `meus_turnos` confirmou que a pessoa já tem turno nesta vaga enquanto um envio estava em voo. */
    val turnoConfirmadoNaConsulta: Boolean = false,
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
}
