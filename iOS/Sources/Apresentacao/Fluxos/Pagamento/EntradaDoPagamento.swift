import FrilaDominio
import SwiftUI

private struct FonteDoPagamentoChave: EnvironmentKey {
    static let defaultValue: (any FonteDoPagamento)? = nil
}

public extension EnvironmentValues {
    /// A chave do pagamento: nula é desligada, e é o padrão. Hoje só o build de desenvolvimento põe uma fonte aqui.
    var fonteDoPagamento: (any FonteDoPagamento)? {
        get { self[FonteDoPagamentoChave.self] }
        set { self[FonteDoPagamentoChave.self] = newValue }
    }
}

enum LadoDoPagamento {
    case casa, profissional

    /// Se o servidor mandou pagamento para esta posição. Com a chave desligada não pergunta; nulo é leitura que falhou.
    func temPagamento(posicaoID: UUID, fonte: (any FonteDoPagamento)?) async -> Bool? {
        guard let fonte else { return false }
        do {
            switch self {
            case .casa: return try await fonte.pagamentoDaCasa(posicaoID: posicaoID) != nil
            case .profissional: return try await fonte.pagamentoDoProfissional(posicaoID: posicaoID) != nil
            }
        } catch {
            return nil
        }
    }
}

private struct ProcuraDoPagamento: ViewModifier {
    /// Nula enquanto o turno não carregou.
    let posicaoID: UUID?
    let lado: LadoDoPagamento
    @Binding var tem: Bool
    @Environment(\.fonteDoPagamento) private var fonte
    @Environment(\.scenePhase) private var fase

    func body(content: Content) -> some View {
        content.task(id: fase == .active ? posicaoID : nil) {
            guard fase == .active, let posicaoID else { return }
            // Falha não esconde a linha que já estava na tela.
            if let resposta = await lado.temPagamento(posicaoID: posicaoID, fonte: fonte) { tem = resposta }
        }
    }
}

extension View {
    /// Pergunta, ao abrir a tela e ao voltar para ela, se há pagamento para mostrar.
    func procurandoPagamento(posicaoID: UUID?, lado: LadoDoPagamento, tem: Binding<Bool>) -> some View {
        modifier(ProcuraDoPagamento(posicaoID: posicaoID, lado: lado, tem: tem))
    }
}

/// O único caminho para as telas do pagamento. Com a chave desligada não desenha nada, e a tela fica como é.
struct EntradaDoPagamento: View {
    let posicaoID: UUID
    let lado: LadoDoPagamento
    @Environment(\.fonteDoPagamento) private var fonte
    @State private var aberta = false

    var body: some View {
        if let fonte {
            FrilaGrupoDeLinhas {
                FrilaLinhaDeOpcao(icone: "creditcard", titulo: TextosDoPagamento.titulo,
                                  subtitulo: TextosDoPagamento.subtituloDaEntrada, remate: .navega) { aberta = true }
                    .accessibilityIdentifier("abrir-pagamento")
            }
            .sheet(isPresented: $aberta) {
                switch lado {
                case .casa: TelaPagamentoDaCasa(posicaoID: posicaoID, fonte: fonte)
                case .profissional: TelaPagamentoDoProfissional(posicaoID: posicaoID, fonte: fonte)
                }
            }
        }
    }
}

/// A entrada da Casa numa posição que ainda não tem turno: a cobrança nasce antes dele.
struct PagamentoDaPosicaoSemTurno: View {
    let posicaoID: UUID
    @State private var tem = false

    var body: some View {
        VStack(spacing: 0) {
            if tem { EntradaDoPagamento(posicaoID: posicaoID, lado: .casa) }
        }
        .procurandoPagamento(posicaoID: posicaoID, lado: .casa, tem: $tem)
    }
}

/// A entrada do profissional na candidatura, antes do turno. Só aparece depois de a cobrança dele existir.
struct PagamentoDaCandidatura: View {
    let candidaturaID: UUID
    @State private var posicaoID: UUID?
    @Environment(\.fonteDoPagamento) private var fonte
    @Environment(\.scenePhase) private var fase

    var body: some View {
        VStack(spacing: 0) {
            if let posicaoID { EntradaDoPagamento(posicaoID: posicaoID, lado: .profissional) }
        }
        .task(id: fase == .active) {
            guard fase == .active, let fonte else { return }
            // Falha não esconde a linha que já estava na tela.
            do { posicaoID = try await fonte.posicaoComPagamento(candidaturaID: candidaturaID) } catch {}
        }
    }
}
