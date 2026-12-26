package br.com.frila.feature.turnos

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Textos do check-out e da confirmação por código do profissional (tela provisória; o iOS ainda espera o desenho). */
object TextosCheckoutECodigo {
    const val BOTAO_CHECKOUT = "Fazer check-out"
    const val CONFIRMAR_CHECKOUT_TITULO = "Fazer o check-out agora?"
    const val CONFIRMAR_CHECKOUT_MENSAGEM = "Faça só quando terminar o trabalho. Depois de registrado, não dá para desfazer."
    const val CONFIRMAR_CHECKOUT = "Confirmar check-out"
    const val CONFIRMAR_CHECKOUT_VOLTAR = "Voltar"
    const val CHECKOUT_REGISTRANDO = "Registrando o check-out…"
    /** Quando ainda não se sabe a hora do check-out (feito agora neste aparelho, antes de a lista voltar do servidor). */
    const val CHECKOUT_FEITO = "Check-out registrado"
    private const val CHECKOUT_REGISTRADO_ASSIM = "Check-out registrado às %s."
    private const val CHECKOUT_REGISTRADO_COM_DISTANCIA = "Check-out registrado às %s, a %d m do endereço."
    private val FORMATO_HORA_DO_CHECKOUT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("America/Sao_Paulo"))

    /** "Check-out registrado às HH:mm, a N m do endereço." (iOS `TextosDaPresenca.checkoutRegistrado`); sem a distância, só a hora. */
    fun checkoutRegistrado(instante: Instant, metros: Int?): String {
        val hora = FORMATO_HORA_DO_CHECKOUT.format(instante)
        return if (metros == null) CHECKOUT_REGISTRADO_ASSIM.format(hora) else CHECKOUT_REGISTRADO_COM_DISTANCIA.format(hora, metros)
    }
    const val BOTAO_CHECKOUT_TENTAR_DE_NOVO = "Tentar o check-out de novo"
    // PPauT5Ll: diálogo de saída sem localização (paridade iOS TextosDaPresenca.swift:40-54).
    const val CHECKOUT_SEM_GPS_TITULO = "Localização não confirmada"
    const val CHECKOUT_SEM_GPS_PERMISSAO =
        "O Frila está sem permissão para usar a localização. Você pode liberar nas configurações e tentar de novo, ou registrar a saída sem a localização."
    const val CHECKOUT_SEM_GPS_DESLIGADO =
        "A localização do seu aparelho está desativada. Ative-a e tente de novo, ou registre a saída sem a localização."
    const val CHECKOUT_SEM_GPS_SEM_SINAL =
        "O GPS não respondeu em 10 segundos. Você pode tentar de novo ou registrar a saída sem a localização."
    const val CHECKOUT_SEM_GPS_IMPRECISA =
        "O sinal do GPS está fraco demais para confirmar sua localização. Você pode tentar de novo ou registrar a saída sem a localização."
    const val BOTAO_CHECKOUT_TENTAR_GPS_DE_NOVO = "Tentar de novo"
    const val BOTAO_CHECKOUT_SEM_LOCALIZACAO = "Registrar saída sem localização"
    const val CHECKOUT_ERRO_PADRAO = "Não foi possível registrar o check-out. Tente de novo."
    const val CHECKOUT_FORA_DA_JANELA = "Fora do horário permitido para o check-out deste turno."
    /** `fora_da_janela` com `antes_do_inicio` (a mesma ideia da web, `saida_antes_do_inicio`). */
    const val CHECKOUT_ANTES_DO_INICIO = "O turno ainda não começou. Você pode fazer o check-out a partir do horário de início."
    const val CHECKOUT_SEM_CHECKIN = "Faça o check-in antes do check-out."
    const val CHECKOUT_HORARIO_ERRADO = "O horário do aparelho está incorreto. Ajuste e tente de novo."
    const val CHECKOUT_SEM_REDE = "Sem conexão. Verifique sua internet e tente de novo."
    const val CHECKOUT_NAO_ENCONTRADO = "Não encontramos este turno."

    // 401 e 403 no check-in e no check-out: o mesmo texto do iOS (MensagemDoErroAPI.texto).
    const val SESSAO_EXPIRADA = "Sua sessão expirou. Entre novamente para continuar."
    const val SEM_PERMISSAO = "Sua conta não pode realizar esta ação."

    const val CODIGO_ROTULO = "Código de 6 números"
    const val CODIGO_EXPLICACAO = "Peça o código à casa e digite os 6 números abaixo para confirmar a sua presença."
    const val BOTAO_CONFIRMAR_CODIGO = "Confirmar presença"
    const val CODIGO_ENVIANDO = "Conferindo o código…"
    const val CODIGO_VERIFICADO = "Presença confirmada pelo código."
    const val CODIGO_JA_VERIFICADO = "A presença já estava confirmada."
    const val CODIGO_INVALIDO = "Esse código não vale. Confira com a casa e digite de novo."
    const val CODIGO_BLOQUEADO_TEMPORARIO = "Você errou várias vezes. Espere alguns minutos ou peça à casa para confirmar a sua chegada."
    const val CODIGO_BLOQUEADO_ENCERRADO = "O código não vale mais neste turno. Peça à casa para confirmar a sua chegada."
    const val CODIGO_FORA_DO_RAIO = "Você ainda está longe do local. Aproxime-se e tente de novo."
    const val CODIGO_CHEGUE_MAIS_PERTO = "Você está a %d m do local. Chegue mais perto e tente de novo: o código não foi enviado."
    const val CODIGO_SEM_LOCALIZACAO = "Não conseguimos sua localização. Peça ao responsável da casa que confirme sua chegada."
    const val CODIGO_FORMATO_INVALIDO = "O código tem 6 números."
    const val CODIGO_RECURSO_DESLIGADO = "A leitura do código não está disponível agora. Peça à casa para confirmar a sua chegada."
    const val CODIGO_RESPOSTA_PERDIDA =
        "Não deu para saber se o código foi aceito. Veja se a sua presença já aparece como verificada; se não, digite de novo."
    const val CODIGO_FALHOU = "Não foi possível confirmar o código. Tente de novo."
}
