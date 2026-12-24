import Foundation

/// Quando uma conta é excluída, o servidor grava uma marca no lugar do endereço e de quem recebe. A marca não é texto para
/// a tela: só aqui ela é reconhecida. A frase não diz de quem era a conta, que pode ser só a de quem publicou a vaga.
enum DadoRemovido {
    private static let marca = "[removido por exclusão de conta]"

    static func foiRemovido(_ texto: String?) -> Bool {
        texto?.trimmingCharacters(in: .whitespacesAndNewlines) == marca
    }

    static func endereco(_ local: String) -> String {
        foiRemovido(local) ? String(localized: "Endereço removido, por exclusão de conta", bundle: bundleApresentacao) : local
    }

    static func nome(_ nome: String) -> String {
        foiRemovido(nome) ? String(localized: "Nome removido, por exclusão de conta", bundle: bundleApresentacao) : nome
    }

    /// Para o que some da tela quando foi removido (traje, observações).
    static func semMarca(_ texto: String?) -> String? { foiRemovido(texto) ? nil : texto }
}
