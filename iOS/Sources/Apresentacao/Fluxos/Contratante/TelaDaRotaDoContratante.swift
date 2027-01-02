import SwiftUI

extension View {
    /// A tela de uma rota da casa, com a identidade da vaga ou do turno. O toque num aviso troca a rota no mesmo lugar da
    /// pilha; sem a identidade, o SwiftUI reaproveita a tela, e com ela as folhas abertas, os candidatos carregados e as
    /// escolhas da anterior.
    func telaDaRota(_ id: UUID, _ acompanhamento: AcompanhamentoViewModel) -> some View {
        modifier(TelaAbertaPelaRota(acompanhamento: acompanhamento)).id(id)
    }
}

/// A pergunta de reabrir e a falha de uma ação moram no acompanhamento, que é de todas as telas: a identidade não as
/// alcança, e elas saem quando se monta uma tela depois de um aviso.
private struct TelaAbertaPelaRota: ViewModifier {
    @Environment(RoteadorDoContratante.self) private var roteador: RoteadorDoContratante?
    let acompanhamento: AcompanhamentoViewModel
    /// Uma vez por identidade: voltar à mesma tela, ou a lista recarregar nela, não apaga nada.
    @State private var avisou = false

    func body(content: Content) -> some View {
        content.onAppear {
            guard !avisou else { return }
            avisou = true
            acompanhamento.telaAberta(depoisDe: roteador?.avisosAbertos ?? 0)
        }
    }
}
