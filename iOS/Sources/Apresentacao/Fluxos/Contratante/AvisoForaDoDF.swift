import SwiftUI

/// Textos do aviso de cobertura do Frila no Distrito Federal.
enum TextosDeCobertura {
    /// Cadastro do estabelecimento: fora do DF o cadastro fica bloqueado enquanto atendemos apenas o DF.
    static let estabelecimento = String(
        localized: "Este endereço fica fora do Distrito Federal. Por enquanto, o Frila atende apenas o Distrito Federal, então não é possível concluir o cadastro fora do DF.",
        bundle: bundleApresentacao
    )
    /// Cadastro do estabelecimento: sem UF confiável dentro do retângulo folgado (fail-closed).
    static let coberturaNaoConfirmada = String(
        localized: "Não foi possível confirmar se este endereço fica no Distrito Federal. Busque o endereço pela lista ou tente novamente com conexão.",
        bundle: bundleApresentacao
    )
    /// Ponto base do profissional: o endereço fica fora do DF, mas pode ser salvo.
    static let profissional = String(
        localized: "Este endereço fica fora do Distrito Federal. Você pode salvar, mas por enquanto o foco e a cobertura do Frila são só do Distrito Federal.",
        bundle: bundleApresentacao
    )
}

/// Aviso de cobertura: endereço fora do Distrito Federal (bloqueia cadastro de estabelecimento; informativo no ponto base).
struct AvisoForaDoDF: View {
    let texto: String
    let identificador: String

    var body: some View {
        AvisoFrila(verbatim: texto, tom: .alerta)
            .accessibilityIdentifier(identificador)
    }
}
