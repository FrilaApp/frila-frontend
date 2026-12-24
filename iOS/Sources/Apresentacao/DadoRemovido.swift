import Foundation

/// Quando o endereço ou o nome de quem recebe deixa de existir, o servidor grava uma marca no lugar. A marca não é texto para
/// a tela: só aqui ela é reconhecida, por comparação exata. A frase da exclusão não diz de quem era a conta, que pode ser só
/// a de quem publicou a vaga.
enum DadoRemovido: String, CaseIterable {
    case exclusaoDeConta = "[removido por exclusão de conta]"
    /// A moderação só grava a dela em quem recebe.
    case moderacao = "[removido pela moderação]"
    case fimDoPrazo = "Expurgado (LGPD)"

    private init?(marca texto: String?) {
        guard let texto else { return nil }
        self.init(rawValue: texto.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    static func semEndereco(_ local: String) -> Bool { endereco(local) != local }

    static func endereco(_ local: String) -> String {
        switch DadoRemovido(marca: local) {
        case .exclusaoDeConta: String(localized: "Endereço removido, por exclusão de conta", bundle: bundleApresentacao)
        case .fimDoPrazo: String(localized: "Endereço removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        case .moderacao, nil: local
        }
    }

    static func nome(_ nome: String) -> String {
        switch DadoRemovido(marca: nome) {
        case .exclusaoDeConta: String(localized: "Nome removido, por exclusão de conta", bundle: bundleApresentacao)
        case .moderacao: String(localized: "Nome removido pela moderação", bundle: bundleApresentacao)
        case .fimDoPrazo: String(localized: "Nome removido pelo fim do prazo de guarda", bundle: bundleApresentacao)
        case nil: nome
        }
    }

    /// Para o que some da tela quando foi removido (traje, observações).
    static func semMarca(_ texto: String?) -> String? { DadoRemovido(marca: texto) == nil ? texto : nil }
}
