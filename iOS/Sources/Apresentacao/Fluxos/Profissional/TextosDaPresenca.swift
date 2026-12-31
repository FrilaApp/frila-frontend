// Textos do check-in e do check-out (#17), na seção "Chegada" do quadro MidFi "TurnoHoje" do Fabrício.
// Continuam PROVISÓRIOS até o guia de voz (#186). Ficam num arquivo próprio, como extensão de
// `TextosDoProfissional`, para não disputar o arquivo com os outros cartões do turno.

import Foundation
import FrilaDominio

extension TextosDoProfissional {
    enum Presenca {
        static let titulo = String(localized: "Presença", bundle: bundleApresentacao)
        static let fazerCheckin = String(localized: "Fazer check-in", bundle: bundleApresentacao)
        static let fazerCheckout = String(localized: "Fazer check-out", bundle: bundleApresentacao)
        static let confirmarCheckoutTitulo = String(localized: "Fazer o check-out agora?", bundle: bundleApresentacao)
        static let confirmarCheckoutMensagem = String(localized: "Faça só quando terminar o trabalho. Depois de registrado, não dá para desfazer.", bundle: bundleApresentacao)
        static let confirmarCheckout = String(localized: "Confirmar check-out", bundle: bundleApresentacao)
        static let voltarDoCheckout = String(localized: "Voltar", bundle: bundleApresentacao)

        static let explicacaoTitulo = String(localized: "Sua localização, só neste toque", bundle: bundleApresentacao)
        static let explicacao = String(
            localized: "O Frila lê sua localização só quando você toca no botão, para medir a distância até o endereço da vaga. Só a distância é enviada: sua posição não sai do aparelho e nada é lido em segundo plano.",
            bundle: bundleApresentacao
        )
        /// Segundo parágrafo da explicação: pede a localização precisa já na pergunta do sistema (A11).
        static let explicacaoPrecisao = String(
            localized: "Quando o iPhone perguntar, escolha a localização precisa: só ela mede se você está a até 200 m do endereço.",
            bundle: bundleApresentacao
        )
        /// Aviso antes do toque, quando só a localização aproximada foi concedida (A11).
        static let avisoPrecisaoDesligada = String(
            localized: "A localização precisa está desligada para o Frila. Ela mede se você está a até 200 m do endereço. Ao tocar no botão, o iPhone vai pedir sua permissão, ou você ativa nos Ajustes.",
            bundle: bundleApresentacao
        )
        /// Aviso exibido quando o profissional abre a tela antes de 60 minutos do início (LOJA-M2).
        static let avisoCheckinAntecipado = String(
            localized: "O check-in abre 1 hora antes do início do turno.",
            bundle: bundleApresentacao
        )
        static let continuar = String(localized: "Continuar", bundle: bundleApresentacao)
        static let agoraNao = String(localized: "Agora não", bundle: bundleApresentacao)

        static let lendo = String(localized: "Lendo sua localização…", bundle: bundleApresentacao)
        static let enviando = String(localized: "Enviando…", bundle: bundleApresentacao)

        static let semGPSTitulo = String(localized: "Localização não confirmada", bundle: bundleApresentacao)
        static let motivoPermissaoNegada = String(localized: "O Frila está sem permissão para usar a localização. Você pode liberar nos Ajustes.", bundle: bundleApresentacao)
        static let motivoAproximada = String(localized: "A localização precisa está desligada para o Frila, e a aproximada não mede a distância até o endereço. Ative em Ajustes, Frila, Localização, Localização precisa.", bundle: bundleApresentacao)
        static let motivoSemSinal = String(localized: "O GPS não respondeu em 10 segundos.", bundle: bundleApresentacao)
        static let motivoImprecisa = String(localized: "O sinal do GPS está fraco demais para confirmar que você está no endereço.", bundle: bundleApresentacao)
        static func motivoLonge(_ metros: Int) -> String {
            String(localized: "O GPS indica que você está a cerca de \(metros) m do endereço da vaga.", bundle: bundleApresentacao)
        }
        static let motivoEnderecoIndisponivel = String(localized: "Não foi possível carregar o endereço da vaga para medir a distância.", bundle: bundleApresentacao)

        static let manualExplicacao = String(localized: "Você pode fazer o check-in manual. Ele fica aguardando a confirmação do contratante.", bundle: bundleApresentacao)
        static let checkinManual = String(localized: "Fazer check-in manual", bundle: bundleApresentacao)
        static let saidaSemLocalizacaoExplicacao = String(localized: "Você pode registrar a saída sem a localização.", bundle: bundleApresentacao)
        static let saidaSemLocalizacao = String(localized: "Registrar saída sem localização", bundle: bundleApresentacao)
        static let tentarGPS = String(localized: "Tentar o GPS de novo", bundle: bundleApresentacao)
        static let abrirAjustes = String(localized: "Abrir Ajustes", bundle: bundleApresentacao)

        static func checkinVerificado(_ hora: String, metros: Int?) -> String {
            guard let metros else { return String(localized: "Check-in verificado às \(hora).", bundle: bundleApresentacao) }
            return String(localized: "Check-in verificado às \(hora), a \(metros) m do endereço.", bundle: bundleApresentacao)
        }
        static let confirmadaPelaEquipe = String(localized: "Presença confirmada pela equipe do Frila.", bundle: bundleApresentacao)
        static func checkinAguardando(_ hora: String) -> String {
            String(localized: "Check-in manual feito às \(hora). Aguardando a confirmação da casa, que pode confirmar até 24 horas depois do fim do turno.", bundle: bundleApresentacao)
        }
        static func checkinSemVerificacao(_ hora: String) -> String {
            String(localized: "Check-in feito às \(hora), sem verificação.", bundle: bundleApresentacao)
        }
        /// 0.2.62 (`turno_nao_verificado`): o turno terminou sem a presença confirmada.
        static func checkinNaoConfirmado(_ hora: String) -> String {
            String(localized: "Check-in manual feito às \(hora). A casa não confirmou em até 24 horas depois do fim do turno.", bundle: bundleApresentacao)
        }
        static let naoVerificadaAviso = String(localized: "Presença não verificada. O prazo para a casa confirmar a sua presença terminou e ficou registrado como não verificado. Se algo não bate, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
        static func checkinNaFila(_ hora: String, manual: Bool) -> String {
            manual
                ? String(localized: "Sem conexão. O check-in manual das \(hora) está guardado neste aparelho e será enviado quando a internet voltar, com esse horário. Depois ele aguarda a confirmação do contratante.", bundle: bundleApresentacao)
                : String(localized: "Sem conexão. O check-in das \(hora) está guardado neste aparelho e será enviado quando a internet voltar, com esse horário.", bundle: bundleApresentacao)
        }
        static func checkoutRegistrado(_ hora: String, metros: Int?) -> String {
            guard let metros else { return String(localized: "Check-out registrado às \(hora).", bundle: bundleApresentacao) }
            return String(localized: "Check-out registrado às \(hora), a \(metros) m do endereço.", bundle: bundleApresentacao)
        }
        static func checkoutNaFila(_ hora: String) -> String {
            String(localized: "Sem conexão. O check-out das \(hora) está guardado neste aparelho e será enviado quando a internet voltar, com esse horário.", bundle: bundleApresentacao)
        }

        /// O registro guardado e o limite até o qual ele precisa **chegar** ao Frila (abrir o app no último instante pode ser
        /// tarde). Sem limite (conta de demonstração ou renovação da chegada), o texto sem prazo. O limite vai no fuso do
        /// turno (São Paulo), com o dia quando cai em outro que não o do toque. `manual` só muda o check-in.
        static func guardado(_ registro: PresencaDoTurnoViewModel.Registro, toque: Date, limite: Date?, encerrado: Bool,
                             manual: Bool = false) -> String {
            let formatador = FormatadorFrila()
            let hora = formatador.hora(toque)
            guard let limite else {
                return registro == .checkin ? checkinNaFila(hora, manual: manual) : checkoutNaFila(hora)
            }
            let ate = formatador.hora(limite)
            let dia = formatador.mesmoDia(toque, limite) ? nil : formatador.diaEMes(limite)
            return switch (registro, encerrado) {
            case (.checkin, false): manual ? chegadaManualAte(hora, ate, dia) : chegadaAte(hora, ate, dia)
            case (.checkin, true): chegadaEncerrada(hora, ate, dia)
            case (.checkout, false): saidaAte(hora, ate, dia)
            case (.checkout, true): saidaEncerrada(hora, ate, dia)
            }
        }

        private static func chegadaAte(_ hora: String, _ ate: String, _ dia: String?) -> String {
            guard let dia else {
                return String(localized: "Sem conexão. O check-in das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate). Abra o app com internet antes disso.", bundle: bundleApresentacao)
            }
            return String(localized: "Sem conexão. O check-in das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate) de \(dia). Abra o app com internet antes disso.", bundle: bundleApresentacao)
        }

        private static func chegadaManualAte(_ hora: String, _ ate: String, _ dia: String?) -> String {
            guard let dia else {
                return String(localized: "Sem conexão. O check-in manual das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate). Abra o app com internet antes disso. Depois ele aguarda a confirmação do contratante.", bundle: bundleApresentacao)
            }
            return String(localized: "Sem conexão. O check-in manual das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate) de \(dia). Abra o app com internet antes disso. Depois ele aguarda a confirmação do contratante.", bundle: bundleApresentacao)
        }

        private static func chegadaEncerrada(_ hora: String, _ ate: String, _ dia: String?) -> String {
            guard let dia else {
                return String(localized: "O prazo para enviar o check-in das \(hora) terminou às \(ate). Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
            }
            return String(localized: "O prazo para enviar o check-in das \(hora) terminou às \(ate) de \(dia). Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
        }

        private static func saidaAte(_ hora: String, _ ate: String, _ dia: String?) -> String {
            guard let dia else {
                return String(localized: "Sem conexão. O check-out das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate). Abra o app com internet antes disso.", bundle: bundleApresentacao)
            }
            return String(localized: "Sem conexão. O check-out das \(hora) está guardado neste aparelho e precisa chegar ao Frila até as \(ate) de \(dia). Abra o app com internet antes disso.", bundle: bundleApresentacao)
        }

        private static func saidaEncerrada(_ hora: String, _ ate: String, _ dia: String?) -> String {
            guard let dia else {
                return String(localized: "O prazo para enviar o check-out das \(hora) terminou às \(ate). Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
            }
            return String(localized: "O prazo para enviar o check-out das \(hora) terminou às \(ate) de \(dia). Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
        }

        /// O servidor recusou o registro guardado porque o limite passou.
        static let checkinRecusadoPeloPrazo = String(localized: "O check-in guardado neste aparelho não foi registrado porque o prazo para enviar terminou. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
        /// O servidor recusou o check-out guardado porque o check-in dele não chegou a tempo.
        static let checkoutSemChegadaNoPrazo = String(localized: "O check-out guardado neste aparelho não foi registrado porque o check-in não chegou a tempo. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)
        static let checkoutRecusadoPeloPrazo = String(localized: "O check-out guardado neste aparelho não foi registrado porque o prazo para enviar terminou. Se precisar, fale com o Frila em Ajuda no turno.", bundle: bundleApresentacao)

        static let foraDaJanela = String(localized: "O registro só pode ser feito de 60 minutos antes do início até o fim previsto do turno.", bundle: bundleApresentacao)
        /// `fora_da_janela` com `antes_do_inicio` no check-out (0.2.130). O mesmo texto do Android.
        static let checkoutAntesDoInicio = String(localized: "O turno ainda não começou. Você pode fazer o check-out a partir do horário de início.", bundle: bundleApresentacao)
        static let relogioAdiantado = String(localized: "O relógio do aparelho parece adiantado. Ajuste a data e a hora e tente de novo.", bundle: bundleApresentacao)
        static let falhaAoGuardar = String(localized: "Sem conexão, e não foi possível guardar o registro neste aparelho. Tente de novo.", bundle: bundleApresentacao)
        static let falhaAoEnviar = String(localized: "Não foi possível enviar o registro. Tente de novo.", bundle: bundleApresentacao)
    }
}

// Textos provisórios para validação pelo Cauê.
enum TextosDaFila {
    static func texto(_ recusa: AcaoRecusada) -> String {
        if recusa.tipo == .cancelamentoPosicao || recusa.tipo == .cancelamentoVaga {
            return TextosDoCancelamento.falha(ErroDaApi(codigo: recusa.codigo))
        }
        return texto(recusa.tipo)
    }

    static func texto(_ tipo: TipoAcaoPendente) -> String {
        switch tipo {
        case .checkin:
            String(localized: "O check-in guardado neste aparelho não foi registrado. Esse envio não será repetido.", bundle: bundleApresentacao)
        case .checkout:
            String(localized: "O check-out guardado neste aparelho não foi registrado. Esse envio não será repetido.", bundle: bundleApresentacao)
        case .publicacaoVaga:
            String(localized: "A publicação guardada neste aparelho não foi registrada. Esse envio não será repetido.", bundle: bundleApresentacao)
        case .republicacaoVaga:
            String(localized: "A republicação guardada neste aparelho não foi registrada. Esse envio não será repetido.", bundle: bundleApresentacao)
        case .avaliacao:
            String(localized: "A avaliação guardada neste aparelho não foi registrada. Você pode tentar novamente quando a avaliação estiver disponível.", bundle: bundleApresentacao)
        case .cancelamentoPosicao, .cancelamentoVaga:
            TextosDoCancelamento.falhaGenerica
        }
    }
}

extension TextosDoProfissional.Turnos {
    /// Título do Meu turno quando o turno terminou como não verificado (0.2.62).
    static let naoVerificadoTitulo = String(localized: "Turno não verificado", bundle: bundleApresentacao)
}
