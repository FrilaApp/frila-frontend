import Foundation

/// O servidor grava uma marca no lugar do dado que saiu: conta excluída, moderação ou fim do prazo de guarda. A marca não é
/// texto para a tela: só aqui ela é reconhecida, com as mesmas frases do Android e da web. A frase não diz de quem era a conta,
/// que pode ser só a de quem publicou a vaga.
enum DadoRemovido {
    private static let porExclusao = "[removido por exclusão de conta]"
    /// A moderação só grava a dela em quem recebe: traje e observações ela apaga, e no endereço não mexe.
    private static let pelaModeracao = "[removido pela moderação]"
    /// Vai no endereço e em quem recebe; dos textos livres não sobra nada.
    private static let peloPrazo = "Expurgado (LGPD)"

    /// Não há endereço para abrir no mapa, nem texto livre para mostrar.
    static func foiRemovido(_ texto: String?) -> Bool {
        let limpo = texto?.trimmingCharacters(in: .whitespacesAndNewlines)
        return limpo == porExclusao || limpo == peloPrazo
    }

    static func endereco(_ local: String) -> String {
        switch local.trimmingCharacters(in: .whitespacesAndNewlines) {
        case porExclusao: String(localized: "Endereço removido, por exclusão de conta", bundle: bundleApresentacao)
        case peloPrazo: String(localized: "Endereço removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        default: local
        }
    }

    static func nome(_ nome: String) -> String {
        switch nome.trimmingCharacters(in: .whitespacesAndNewlines) {
        case porExclusao: String(localized: "Nome removido, por exclusão de conta", bundle: bundleApresentacao)
        case pelaModeracao: String(localized: "Nome removido pela moderação", bundle: bundleApresentacao)
        case peloPrazo: String(localized: "Nome removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        default: nome
        }
    }

    /// Para o que some da tela quando foi removido (traje, observações).
    static func semMarca(_ texto: String?) -> String? { foiRemovido(texto) ? nil : texto }
}
