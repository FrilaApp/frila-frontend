import SwiftUI

/// O aviso de que as regiões mudaram em outro aparelho, com o que está salvo. `escolher` é falso quando a pessoa não
/// mexeu nelas: não há o que manter.
public struct ConflitoDeRegioes: Equatable, Sendable {
    public let mensagem: String
    public let salvo: String
    public let escolher: Bool
}

enum TextosDoConflito {
    static let servicosMudaram = String(localized: "Seus serviços mudaram em outro aparelho. Nada foi salvo.", bundle: bundleApresentacao)
    static let regioesMudaramNadaSalvo = String(localized: "Suas regiões mudaram em outro aparelho. Nada foi salvo.", bundle: bundleApresentacao)
    static let regioesMudaramSemSalvar = String(localized: "Suas regiões mudaram em outro aparelho. Elas não foram salvas.", bundle: bundleApresentacao)
    static let usarOSalvo = String(localized: "Usar o que está salvo", bundle: bundleApresentacao)
    static let manterONaTela = String(localized: "Manter o que está na tela", bundle: bundleApresentacao)
    static let outrosDetalhes = String(localized: "Há diferenças em detalhes que não aparecem aqui.", bundle: bundleApresentacao)
    static let nenhumServico = String(localized: "nenhum serviço", bundle: bundleApresentacao)
    static let nenhumaRegiao = String(localized: "nenhuma região", bundle: bundleApresentacao)
    static let todoODF = String(localized: "todo o DF", bundle: bundleApresentacao)
    static func salvoAgora(_ resumo: String) -> String {
        String(localized: "Salvo agora: \(resumo)", bundle: bundleApresentacao)
    }
}

/// O aviso de conflito e as duas escolhas. Sem `usar` e `manter`, só o aviso.
struct AvisoDeConflito: View {
    let mensagem: String
    let salvo: String
    var usar: (@MainActor () -> Void)?
    var manter: (@MainActor () -> Void)?

    /// Onde a rolagem para para mostrar o aviso.
    static let ancora = "conflito-de-edicao"

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            AvisoFrila(verbatim: "\(mensagem) \(salvo)", tom: .alerta)
                .accessibilityIdentifier("conflito-de-edicao")
            if let usar, let manter {
                BotaoSecundario(verbatim: TextosDoConflito.usarOSalvo) { usar() }
                    .accessibilityIdentifier("usar-o-salvo")
                BotaoSecundario(verbatim: TextosDoConflito.manterONaTela) { manter() }
                    .accessibilityIdentifier("manter-o-da-tela")
            }
        }
        .id(Self.ancora)
    }
}
