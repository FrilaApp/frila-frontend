package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import java.time.Instant

/** Status do check-in presencial de um turno (RF13/RN06/RN22). */
/** `NA_FILA`: sem rede, o toque ficou guardado no aparelho e sai quando a rede voltar (A6.2). */
enum class StatusCheckin { OCIOSO, REGISTRANDO, VERIFICADO, MANUAL_PENDENTE, ERRO, NA_FILA }

/**
 * Diálogo defensivo exibido antes de tentar o check-in geolocalizado (RN06/RN22): o profissional
 * decide entre resolver a pendência (abrir configurações) ou seguir direto no modo manual.
 */
enum class DialogoDefensivoLocalizacao {
    PERMISSAO_NEGADA,
    GPS_DESLIGADO,
    /** O GPS não respondeu no prazo (como o `.semGPS(.semSinal)` do iOS). */
    SEM_SINAL,
    /** A leitura veio com erro acima de 100 m: não prova presença (como o `.semGPS(.imprecisa)` do iOS). */
    LEITURA_IMPRECISA,
    /** O GPS mediu mais de 200 m até o endereço (o `.semGPS(.longe)` do iOS); os metros vão em [EstadoCheckin.distanciaLonge]. */
    LONGE_DO_LOCAL,
}

/** Status do check-out de um turno (RF13/RN11/RN22): sem localização pergunta antes de enviar `distancia_m` nulo (PPauT5Ll). */
enum class StatusCheckout { OCIOSO, REGISTRANDO, FEITO, ERRO, NA_FILA }

/** Estado da ação de check-in de um turno específico. */
data class EstadoCheckin(
    val status: StatusCheckin = StatusCheckin.OCIOSO,
    /** L1-4: o check-out feito neste aparelho; o que o servidor já tinha vem em `ItemTurno.checkoutEm`. */
    val checkout: StatusCheckout = StatusCheckout.OCIOSO,
    val mensagemErroCheckout: String? = null,
    /** A hora do toque do check-out já aceito, até o turno relido do servidor trazer a dele. */
    val checkoutEm: Instant? = null,
    val mensagemErro: String? = null,
    val comprovante: ComprovanteCheckin? = null,
    val dialogoDefensivo: DialogoDefensivoLocalizacao? = null,
    /** PPauT5Ll: pergunta antes de enviar o check-out sem localização (separado do check-in). */
    val dialogoDefensivoCheckout: DialogoDefensivoLocalizacao? = null,
    /** Explica o uso da localização antes do pedido do sistema, só quando a permissão ainda não foi dada. */
    val explicarLocalizacao: Boolean = false,
    /** C0-7: a tela abre o pedido de permissão do sistema (o diálogo das Configurações só vem depois da recusa). */
    val pedirPermissao: Boolean = false,
    /** A6.2: o que ficou na fila, para a tela dizer o horário do toque (`status`/`checkout` valem `NA_FILA`). */
    val checkinNaFila: RegistroNaFila? = null,
    val checkoutNaFila: RegistroNaFila? = null,
    /** A6.2: o servidor recusou de vez o que estava na fila; o envio não se repete até um novo toque. */
    val avisoCheckin: String? = null,
    val avisoCheckout: String? = null,
    /** Metros até o endereço, só com [DialogoDefensivoLocalizacao.LONGE_DO_LOCAL] aberto. */
    val distanciaLonge: Int? = null,
    /** Registrar a chegada de novo, com o check-in ainda pendente: em voo, e o que dizer junto ao botão. */
    val registrandoDeNovo: Boolean = false,
    val avisoDaNovaChegada: AvisoDaNovaChegada? = null,
    /** Quando o servidor disse que a casa pode gerar o código (`codigo_disponivel`). Vale [RegraDePresenca.VALIDADE_DA_CHEGADA]. */
    val codigoLiberadoEm: Instant? = null,
    /** Outro cartão do mesmo turno está registrando a chegada, ou a saída. */
    val chegadaEmOutroCartao: Boolean = false,
    val saidaEmOutroCartao: Boolean = false,
    /** O [comprovante] veio de outro cartão: este não o abre sozinho. */
    val comprovanteDeOutroCartao: Boolean = false,
) {
    /** Com o código da casa liberado, a tela oferece um caminho só: digitá-lo. Vencida a chegada, registrar de novo volta. */
    fun codigoLiberado(agora: Instant): Boolean =
        codigoLiberadoEm != null && agora.isBefore(codigoLiberadoEm.plus(RegraDePresenca.VALIDADE_DA_CHEGADA))

    /**
     * O que o cartão mostra, juntando o turno lido do servidor. A presença pode ter sido confirmada depois do check-in feito
     * aqui (código aceito, ou a casa confirmou): o turno relido já vem verificado, e é ele que vale, não o "pendente" que este
     * aparelho guardou. A falha antiga sai quando o turno já traz a chegada. E o registro em andamento noutro cartão do mesmo
     * turno aparece aqui como em andamento.
     */
    internal fun comOServidor(turno: ItemTurno): EstadoCheckin {
        val tipo = turno.comprovante?.tipoVerificacao
        val verificado = tipo == TipoVerificacaoCheckin.GEOLOCALIZADO || tipo == TipoVerificacaoCheckin.MANUAL_CONFIRMADO
        var visto = if (verificado && (status == StatusCheckin.MANUAL_PENDENTE || comprovanteDeOutroCartao)) {
            copy(status = StatusCheckin.OCIOSO, comprovante = null)
        } else {
            this
        }
        if (turno.comprovante != null && visto.status == StatusCheckin.ERRO) {
            visto = visto.copy(status = StatusCheckin.OCIOSO, mensagemErro = null)
        }
        if (chegadaEmOutroCartao) {
            val chegada = visto.comprovante ?: turno.comprovante
            if (chegada?.tipoVerificacao == TipoVerificacaoCheckin.MANUAL_PENDENTE) {
                visto = visto.copy(registrandoDeNovo = true)
            } else if (chegada == null && (visto.status == StatusCheckin.OCIOSO || visto.status == StatusCheckin.ERRO)) {
                visto = visto.copy(status = StatusCheckin.REGISTRANDO)
            }
        }
        if (saidaEmOutroCartao && turno.checkoutEm == null &&
            (visto.checkout == StatusCheckout.OCIOSO || visto.checkout == StatusCheckout.ERRO)
        ) {
            visto = visto.copy(checkout = StatusCheckout.REGISTRANDO)
        }
        return visto
    }
}

/**
 * A hora da saída registrada neste turno: a do servidor ou a do check-out que ele acabou de aceitar. `null` enquanto não há
 * saída registrada: a que está na fila, a recusada e a com erro não contam.
 */
internal fun horaDaSaida(turno: ItemTurno, estado: EstadoCheckin?): Instant? =
    turno.checkoutEm ?: estado?.takeIf { it.checkout == StatusCheckout.FEITO }?.checkoutEm

data class AvisoDaNovaChegada(val texto: String, val ehErro: Boolean, val deLocalizacao: Boolean = false)
