import Foundation
import FrilaDominio

/// O servidor grava uma marca no lugar do dado que saiu: conta excluída, moderação ou fim do prazo de guarda. A marca não é
/// texto para a tela: aqui ela vira as mesmas frases do Android e da web. A frase não diz de quem era a conta, que pode ser só
/// a de quem publicou a vaga.
enum DadoRemovido {
    /// Não há endereço para abrir no mapa, nem texto livre para mostrar. A moderação só grava a marca dela em quem recebe:
    /// traje e observações ela apaga, e no endereço não mexe.
    static func foiRemovido(_ texto: String?) -> Bool {
        switch MarcaDeDadoRemovido(texto) {
        case .porExclusao, .peloPrazo: true
        case .pelaModeracao, nil: false
        }
    }

    static func endereco(_ local: String) -> String {
        switch MarcaDeDadoRemovido(local) {
        case .porExclusao: String(localized: "Endereço removido, por exclusão de conta", bundle: bundleApresentacao)
        case .peloPrazo: String(localized: "Endereço removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        case .pelaModeracao, nil: local
        }
    }

    static func nome(_ nome: String) -> String {
        switch MarcaDeDadoRemovido(nome) {
        case .porExclusao: String(localized: "Nome removido, por exclusão de conta", bundle: bundleApresentacao)
        case .pelaModeracao: String(localized: "Nome removido pela moderação", bundle: bundleApresentacao)
        case .peloPrazo: String(localized: "Nome removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        case nil: nome
        }
    }

    /// Para o que some da tela quando foi removido (traje, observações).
    static func semMarca(_ texto: String?) -> String? { foiRemovido(texto) ? nil : texto }
}
