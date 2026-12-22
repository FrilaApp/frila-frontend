import Foundation
import FrilaDominio

/// Só descreve o estado que o servidor mandou. Prazo, taxa e regra de devolução não estão decididos e não aparecem aqui.
enum TextosDoPagamento {
    static let titulo = String(localized: "Pagamento", bundle: bundleApresentacao)
    static let subtituloDaEntrada = String(localized: "Veja a situação do pagamento deste turno", bundle: bundleApresentacao)
    static let fechar = String(localized: "Fechar", bundle: bundleApresentacao)
    static let atualizar = String(localized: "Atualizar", bundle: bundleApresentacao)
    static let falhou = String(localized: "Não foi possível carregar o pagamento. Confira a conexão e tente novamente.", bundle: bundleApresentacao)
    static let neutro = String(localized: "Não foi possível mostrar a situação deste pagamento agora. Toque em Atualizar para ver de novo.", bundle: bundleApresentacao)
    static let desatualizado = String(localized: "Não foi possível atualizar. O que aparece aqui pode estar desatualizado.", bundle: bundleApresentacao)
    static func ultimaLeitura(_ quando: String) -> String {
        String(format: String(localized: "Última leitura: %@", bundle: bundleApresentacao), quando)
    }

    static let diaria = String(localized: "Diária", bundle: bundleApresentacao)
    static let taxa = String(localized: "Taxa do Frila", bundle: bundleApresentacao)
    static let total = String(localized: "Total", bundle: bundleApresentacao)
    static let valorDevolvido = String(localized: "Valor devolvido", bundle: bundleApresentacao)
    static let seuValor = String(localized: "Seu valor", bundle: bundleApresentacao)

    static let copiarPix = String(localized: "Copiar código Pix", bundle: bundleApresentacao)
    static let pixCopiado = String(localized: "Código Pix copiado. Pague no app do seu banco.", bundle: bundleApresentacao)
    static let pixNoZero = String(localized: "O prazo deste Pix terminou no seu aparelho. Atualize antes de pagar.", bundle: bundleApresentacao)
    static func validade(_ tempo: String) -> String {
        String(format: String(localized: "Vale por mais %@", bundle: bundleApresentacao), tempo)
    }

    static func venceEm(_ quando: String) -> String {
        String(format: String(localized: "Vence em %@", bundle: bundleApresentacao), quando)
    }

    static func situacao(_ estado: EstadoDoPagamentoDaCasa) -> (selo: String, explicacao: String) {
        switch estado {
        case .aguardandoPagamento:
            (String(localized: "Aguardando pagamento", bundle: bundleApresentacao),
             String(localized: "Copie o código Pix e pague no app do seu banco. Depois, volte aqui para ver a confirmação.", bundle: bundleApresentacao))
        case .pago:
            (String(localized: "Pagamento confirmado", bundle: bundleApresentacao),
             String(localized: "O pagamento deste turno foi confirmado.", bundle: bundleApresentacao))
        case .vencido:
            (String(localized: "Pix vencido", bundle: bundleApresentacao),
             String(localized: "O prazo deste Pix terminou. Não pague com o código antigo.", bundle: bundleApresentacao))
        case .falha:
            (String(localized: "Pagamento não concluído", bundle: bundleApresentacao),
             String(localized: "Não foi possível concluir este pagamento.", bundle: bundleApresentacao))
        case .devolucaoEmAndamento:
            (String(localized: "Devolução em andamento", bundle: bundleApresentacao),
             String(localized: "A devolução começou e ainda não terminou.", bundle: bundleApresentacao))
        case .devolvido:
            (String(localized: "Pagamento devolvido", bundle: bundleApresentacao),
             String(localized: "A devolução deste pagamento foi concluída.", bundle: bundleApresentacao))
        }
    }

    static func situacao(_ estado: EstadoDoPagamentoDoProfissional) -> (selo: String, explicacao: String) {
        switch estado {
        case .aguardandoCasa:
            (String(localized: "Aguardando o estabelecimento", bundle: bundleApresentacao),
             String(localized: "O estabelecimento ainda não concluiu o pagamento.", bundle: bundleApresentacao))
        case .confirmadoRetido:
            (String(localized: "Confirmado e retido", bundle: bundleApresentacao),
             String(localized: "O estabelecimento pagou. O valor fica retido até ser liberado para você.", bundle: bundleApresentacao))
        case .aCaminho:
            (String(localized: "Pagamento a caminho", bundle: bundleApresentacao),
             String(localized: "O valor foi liberado e está a caminho.", bundle: bundleApresentacao))
        case .recebido:
            (String(localized: "Pagamento recebido", bundle: bundleApresentacao),
             String(localized: "O pagamento deste turno foi concluído.", bundle: bundleApresentacao))
        case .cancelado:
            (String(localized: "Pagamento cancelado", bundle: bundleApresentacao),
             String(localized: "Este pagamento foi cancelado.", bundle: bundleApresentacao))
        }
    }
}
