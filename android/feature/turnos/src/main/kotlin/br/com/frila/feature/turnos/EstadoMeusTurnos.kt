package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.MotivoCancelamento
import br.com.frila.core.dominio.regra.enderecoNaoAparece
import java.time.Instant

/** Status da tela de meus turnos. */
enum class StatusMeusTurnos { CARREGANDO, SUCESSO, VAZIO, ERRO }

/** Aba selecionada: Agendados (`confirmada`) ou Histórico (`cumprida`/`cancelada`). */
enum class AbaDeTurnos { AGENDADOS, HISTORICO }

/**
 * Cancelamento do turno do profissional (`CancelamentoDoTurnoDto`, paridade com `MeuTurnoViewModel.swift:114-123`).
 * O contrato não entrega ao profissional o motivo livre escrito pela outra parte; exibe-se apenas quem cancelou e se contou falta.
 */
data class CancelamentoDoTurno(
    val causa: String,
    val falta: Boolean,
)

/** O local de um turno numa leitura: o endereço e o ponto da vaga. */
data class LocalDoTurno(val local: String?, val ponto: Coordenada?) {
    val semEndereco: Boolean get() = enderecoNaoAparece(local)
}

/** O turno da tela com o local anotado pela sessão, como veio; sem anotação, o próprio. */
internal fun ItemTurno.comOLocal(lido: LocalDoTurno?): ItemTurno =
    if (lido == null) this else copy(local = lido.local, pontoDaVaga = lido.ponto)

/** Item de turno já formatado para o cartão da lista. */
data class ItemTurno(
    val turnoId: String,
    val posicaoId: String,
    val inicio: Instant,
    val fim: Instant? = null,
    val funcaoNome: String,
    val estabelecimentoNome: String,
    val dataHorarioFormatado: String,
    val valorFormatado: String,
    val estado: String,
    /** RF15/RN11: verdadeiro só depois do fim previsto, com presença verificada e sem avaliação deste lado. */
    val podeAvaliar: Boolean = false,
    /** Resposta já registrada (RN07); `null` enquanto não avaliado. */
    val avaliacaoResposta: Boolean? = null,
    /** Comprovante de check-in emitido (RN06/RN22); `null` antes do registro. */
    val comprovante: ComprovanteCheckin? = null,
    /** O ponto da vaga (`VagaResumo.ponto`): sem ele o check-in não mede a distância e vira manual (C0-7). */
    val pontoDaVaga: Coordenada? = null,
    /** O endereço da vaga (`VagaResumo.local`), para o "Ver no mapa"; o atalho só aparece com [pontoDaVaga]. */
    val local: String? = null,
    /** C0-9: id do perfil público da casa (`Turno.contraparte`), o alvo de "Denunciar" como no iOS (`TelaMeuTurno.swift:125`). */
    val contraparteId: String? = null,
    /** L1-4: quando o check-out foi registrado (`Turno.checkout_em`); `null` enquanto não houve. */
    val checkoutEm: Instant? = null,
    /** A distância do check-out até o endereço, em metros inteiros (`Turno.checkout_distancia_m`); `null` sem localização ou antes do check-out. */
    val checkoutDistanciaM: Int? = null,
    /** L2-1 (US14): quando o profissional avisou "Estou a caminho" (`Turno.a_caminho_em`); `null` enquanto não avisou. */
    val aCaminhoEm: Instant? = null,
    /** Cil1zc0C (contrato 0.2.106): quando a posição foi confirmada (`Turno.confirmado_em`); `null` em servidor anterior. */
    val confirmadoEm: Instant? = null,
    /** A vaga do turno (`Turno.vaga.id`): é por ela que se lê o responsável do local (`detalhe_vaga`). */
    val vagaId: String = "",
    /** Quem recebe o profissional no local (`Vaga.responsavel_local`, lido do `detalhe_vaga`); `null` até a leitura, ou sem ela. */
    val quemRecebe: String? = null,
    /** As observações da casa para a vaga (`Vaga.observacoes`, lidas do mesmo `detalhe_vaga`); `null` até a leitura, ou sem elas. */
    val observacoes: String? = null,
    /** 0KN99zCH (F8): quem cancelou e se contou falta quando `estado == "cancelada"`; `null` nos demais estados. */
    val cancelamento: CancelamentoDoTurno? = null,
) {
    /** Turno sem endereço. */
    val semEndereco: Boolean
        get() = enderecoNaoAparece(local)

    /** O local que este turno traz. */
    val localDoTurno: LocalDoTurno
        get() = LocalDoTurno(local, pontoDaVaga)

    /**
     * O que o cartão do turno agendado mostra depois de "Quem recebe:": o responsável do local ou, sem ele (ainda não lido, 404, em branco),
     * o nome da casa, como o iOS (`MeuTurnoViewModel.quemRecebeExibicao`). O histórico não mostra a linha.
     */
    val quemRecebeNaTela: String?
        get() = if (estado == ESTADO_AGENDADO) quemRecebe?.takeIf { it.isNotBlank() } ?: estabelecimentoNome else null

    /** As observações da vaga no cartão do turno agendado, como o iOS (`observacoesDaVaga`): em branco ou ausente não mostra nada. */
    val observacoesNaTela: String?
        get() = if (estado == ESTADO_AGENDADO) observacoes?.trim()?.takeIf { it.isNotEmpty() } else null

    /** Quem cancelou o turno (paridade iOS `TextosDoProfissional.Turnos.causaDoCancelamento`). */
    val causaDoCancelamentoNaTela: String?
        get() = if (estado == ESTADO_CANCELADO) {
            cancelamento?.let { dados ->
                when (dados.causa) {
                    "profissional" -> "Você cancelou este turno."
                    "estabelecimento" -> "O estabelecimento cancelou este turno."
                    "reabertura_por_atraso" -> {
                        val efeito = if (dados.falta) "Isso conta como falta." else "Isso não conta como falta."
                        "O estabelecimento cancelou a sua participação neste turno por atraso. $efeito"
                    }
                    "no_show_sem_checkin" -> "O turno terminou sem check-in."
                    else -> "Cancelamento registrado."
                }
            }
        } else {
            null
        }

    /** Se o cancelamento contou como falta (paridade iOS `MeuTurnoViewModel.faltaNoCancelamento`: `reabertura_por_atraso` já diz na causa). */
    val faltaNoCancelamentoNaTela: String?
        get() = if (estado == ESTADO_CANCELADO) {
            cancelamento?.takeUnless { it.causa == "reabertura_por_atraso" }?.let {
                if (it.falta) "Este cancelamento contou como falta." else "Este cancelamento não contou como falta."
            }
        } else {
            null
        }

    private companion object {
        const val ESTADO_AGENDADO = "confirmada"
        const val ESTADO_CANCELADO = "cancelada"
    }
}

/** A recusa do "Estou a caminho" de um turno (L2-1). */
data class ErroDoACaminho(val turnoId: String, val mensagem: String)

/** Estado do diálogo RN12 enquanto o profissional decide e envia o cancelamento. */
data class EstadoCancelamentoTurno(
    val turno: ItemTurno,
    val contaComoFalta: Boolean,
    val motivoSelecionado: MotivoCancelamento? = null,
    val detalhes: String = "",
    val enviando: Boolean = false,
    val mensagemErro: String? = null,
    val naFila: Boolean = false,
    /** O servidor recusou porque a presença já foi confirmada: não há o que confirmar, nem falta a avisar. */
    val semVolta: Boolean = false,
) {
    val motivoCompleto: String? get() = motivoSelecionado?.textoParaOServidor(detalhes)

    /** Sem motivo não se desiste: é ele que a casa lê. */
    val podeConfirmar: Boolean get() = !enviando && !naFila && !semVolta && motivoCompleto != null
}

/** RF16: tamanho de cada fatia da paginação progressiva do histórico. */
const val TAMANHO_PAGINA_HISTORICO = 10

/** T-008: texto do aviso de dado guardado, idêntico ao iPhone (`TextosDoProfissional.Turnos.avisoCache`). */
const val AVISO_CACHE_MEUS_TURNOS = "Modo offline: exibindo dados salvos anteriormente."

/** [semVolta]: a presença já foi confirmada, então o cartão também não oferece cancelar de novo. */
data class RecusaDeCancelarTurno(val mensagem: String, val semVolta: Boolean)

/** Estado da tela de meus turnos: listas já separadas por aba, prontas para a `LazyColumn`. */
data class EstadoMeusTurnos(
    val status: StatusMeusTurnos = StatusMeusTurnos.CARREGANDO,
    val abaSelecionada: AbaDeTurnos = AbaDeTurnos.AGENDADOS,
    val agendados: List<ItemTurno> = emptyList(),
    /** O local que a sessão anotou de cada turno. */
    val locais: Map<String, LocalDoTurno> = emptyMap(),
    /** RF16: histórico completo vindo da API, já ordenado (mais recente primeiro); nunca exibido
     * de uma vez — a UI lê sempre [historicoPaginado]. */
    val historicoCompleto: List<ItemTurno> = emptyList(),
    /** Quantas fatias de [TAMANHO_PAGINA_HISTORICO] já foram liberadas para a UI. */
    val paginaHistorico: Int = 1,
    /** Verdadeiro enquanto [carregarMaisHistorico][MeusTurnosViewModel.carregarMaisHistorico] prepara a próxima fatia. */
    val carregandoMaisHistorico: Boolean = false,
    /** Verdadeiro durante o pull-to-refresh (`PullToRefreshBox.isRefreshing`). */
    val atualizando: Boolean = false,
    /** T-008: verdadeiro quando os turnos exibidos vieram do cache local (sem rede). */
    val emCache: Boolean = false,
    /** Turnos que vieram na última leitura e não viraram item, com a aba onde cada um faltaria. */
    val naoLidos: Map<String, AbaDeTurnos> = emptyMap(),
    val mensagemErro: String? = null,
    val cancelamento: EstadoCancelamentoTurno? = null,
    val mensagemFeedback: String? = null,
    /** L2-1: o `turnoId` cujo "Estou a caminho" está em voo (um envio por vez); `null` sem envio. */
    val avisandoACaminho: String? = null,
    /** L2-1: a recusa do último "Estou a caminho", já em texto do Frila, com o turno a que se refere. */
    val erroACaminho: ErroDoACaminho? = null,
    /** Cancelamentos que esperaram a internet e o servidor recusou, por `turnoId`: o cartão do turno mostra o aviso até a pessoa dispensar. */
    val recusasDeCancelar: Map<String, RecusaDeCancelarTurno> = emptyMap(),
) {
    /** Fatia do histórico já liberada para a UI (RF16: paginação progressiva de 10 em 10). */
    val historicoPaginado: List<ItemTurno>
        get() = historicoCompleto.take(paginaHistorico * TAMANHO_PAGINA_HISTORICO)

    /** Verdadeiro enquanto existir mais histórico completo do que o já paginado. */
    val temMaisHistorico: Boolean
        get() = historicoPaginado.size < historicoCompleto.size

    /** A lista que a aba atualmente selecionada deve mostrar. */
    val itensDaAbaAtual: List<ItemTurno>
        get() = if (abaSelecionada == AbaDeTurnos.AGENDADOS) agendados else historicoPaginado
}
