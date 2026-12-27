import FrilaDominio
import Foundation

/// O aviso do turno confirmado antes de bloquear. O tipo do alvo diz o lado: estabelecimento é o profissional
/// bloqueando; profissional é a casa. As frases são as da web (`Web/app/textos`), menos a de como cancelar, que tem a
/// versão do iPhone aprovada pelo Jurídico (pedido 50): ela cita o nome do botão e só aparece com ele na folha.
enum TextosDoAvisoDeTurno {
    static func turno(_ marcado: TurnoDePe, alvo: TipoPerfilPublico, periodo: String, daParaCancelar: Bool) -> String {
        let casa = marcado.casa ?? ""
        switch (alvo, daParaCancelar) {
        case (.estabelecimento, true):
            return String(localized: "Você tem um turno confirmado com esta casa: \(periodo). Ele continua valendo e acontece normalmente, mesmo com o bloqueio.", bundle: bundleApresentacao)
        case (.estabelecimento, false):
            return String(localized: "O seu turno com esta casa já está em andamento: \(periodo). Ele continua normalmente, mesmo com o bloqueio.", bundle: bundleApresentacao)
        case (.profissional, true):
            return String(localized: "Este profissional tem um turno confirmado na casa \(casa): \(periodo). Ele continua valendo e acontece normalmente, mesmo com o bloqueio.", bundle: bundleApresentacao)
        case (.profissional, false):
            return String(localized: "O turno deste profissional na casa \(casa) já está em andamento: \(periodo). Ele continua normalmente, mesmo com o bloqueio.", bundle: bundleApresentacao)
        }
    }

    static func maisTurnos(_ quantos: Int) -> String {
        String(localized: "Outros turnos confirmados depois desses: \(quantos).", bundle: bundleApresentacao)
    }

    static func comoCancelar(_ alvo: TipoPerfilPublico) -> String {
        switch alvo {
        case .estabelecimento:
            String(localized: "Se você não quer fazer um turno que ainda não começou, toque em \"Cancelar turno\", aqui ou na tela do turno, antes ou depois de bloquear. Com menos de 24 horas do início, conta como falta. Se for por assédio, ameaça, discriminação ou risco, peça a revisão da falta em suporte@frilabr.com.", bundle: bundleApresentacao)
        case .profissional:
            String(localized: "Se não quer um turno que ainda não começou, toque em \"Cancelar posição\", aqui ou na tela do turno, antes ou depois de bloquear. Isso cancela só o turno deste profissional. Os outros confirmados da vaga não mudam.", bundle: bundleApresentacao)
        }
    }

    /// Quando não deu para ler os turnos a tempo.
    static func talvezHajaTurno(_ alvo: TipoPerfilPublico) -> String {
        switch alvo {
        case .estabelecimento:
            String(localized: "Se houver turno confirmado com esta casa, ele continua valendo. Veja nos seus turnos.", bundle: bundleApresentacao)
        case .profissional:
            String(localized: "Se houver turno confirmado com esta pessoa, ele continua valendo. Veja nos seus turnos.", bundle: bundleApresentacao)
        }
    }
}
