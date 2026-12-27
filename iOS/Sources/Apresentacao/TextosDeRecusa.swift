import Foundation
import FrilaDominio

/// Frase única para o texto que o servidor recusa (Jurídico): a mesma nos três apps, sem dizer qual regra recusou.
enum TextosDeRecusa {
    /// Perfil e vaga.
    static let publicar = String(localized: "Este texto não pode ser publicado. Se tiver telefone, e-mail, link ou Pix, tire e tente de novo. Se você acha que é um engano, escreva para suporte@frilabr.com, e uma pessoa da equipe confere.", bundle: bundleApresentacao)
    /// Recado da chamada e motivo do cancelamento.
    static let enviar = String(localized: "Este texto não pode ser enviado. Se tiver telefone, e-mail, link ou Pix, tire e tente de novo. Se você acha que é um engano, escreva para suporte@frilabr.com, e uma pessoa da equipe confere.", bundle: bundleApresentacao)

    /// A recusa em um campo de texto da chamada; `nil` para os outros erros.
    static func daChamada(_ erro: Error) -> String? {
        guard let api = erro as? ErroDaApi, api.codigo == .campoInvalido else { return nil }
        return switch api.detalhes {
        case "recado": enviar
        case "responsavel_local": publicar
        default: nil
        }
    }
}
