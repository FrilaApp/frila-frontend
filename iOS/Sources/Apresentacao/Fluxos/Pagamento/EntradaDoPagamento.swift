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
    /// Onde há várias linhas, diz de quem é cada uma. O leitor de tela lê título e nome juntos.
    var nome: String? = nil
    @Environment(\.fonteDoPagamento) private var fonte
    @State private var aberta = false

    var body: some View {
        if let fonte {
            FrilaGrupoDeLinhas {
                FrilaLinhaDeOpcao(icone: "creditcard", titulo: TextosDoPagamento.titulo,
                                  subtitulo: nome ?? TextosDoPagamento.subtituloDaEntrada, remate: .navega) { aberta = true }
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

/// A linha de uma posição ou candidatura que tem pagamento, e de quem ele é.
struct LinhaComPagamento: Equatable, Sendable {
    let posicaoID: UUID
    var nome: String? = nil
}

/// O que o servidor já respondeu, guardado enquanto a tela está aberta: a linha que reaparece não pergunta de novo.
/// Esquece na volta do segundo plano e quando a lista é relida.
@MainActor @Observable
final class MemoriaDoPagamento {
    private var respostas: [UUID: LinhaComPagamento?] = [:]
    private var lidas: [UUID: Int] = [:]
    private var emVoo: [UUID: Int] = [:]
    private(set) var versao = 0

    func linha(_ chave: UUID) -> LinhaComPagamento? { respostas[chave] ?? nil }

    /// Uma pergunta por chave. A falha não é resposta: não muda a linha, e a próxima aparição pergunta de novo.
    func perguntar(_ chave: UUID, ler: () async throws -> LinhaComPagamento?) async {
        let pedida = versao
        guard lidas[chave] != pedida, emVoo[chave] != pedida else { return }
        emVoo[chave] = pedida
        defer { if emVoo[chave] == pedida { emVoo[chave] = nil } }
        do {
            let resposta = try await ler()
            guard pedida == versao else { return }
            respostas[chave] = resposta
            lidas[chave] = pedida
        } catch {}
    }

    /// As linhas na tela ficam até a nova resposta chegar.
    func esquecer() { versao += 1 }
}

extension FonteDoPagamento {
    func linhaDaPosicao(_ posicaoID: UUID) async throws -> LinhaComPagamento? {
        try await pagamentoDaCasa(posicaoID: posicaoID).map { LinhaComPagamento(posicaoID: posicaoID, nome: $0.favorecidoNome) }
    }

    func linhaDaCandidatura(_ candidaturaID: UUID) async throws -> LinhaComPagamento? {
        try await posicaoComPagamento(candidaturaID: candidaturaID).map { LinhaComPagamento(posicaoID: $0) }
    }
}

private struct PerguntaNaLista: ViewModifier {
    let chave: UUID
    let memoria: MemoriaDoPagamento
    let ler: @Sendable (any FonteDoPagamento) async throws -> LinhaComPagamento?
    @Environment(\.fonteDoPagamento) private var fonte
    @Environment(\.scenePhase) private var fase

    func body(content: Content) -> some View {
        content
            .task(id: fase == .active ? memoria.versao : -1) {
                guard fase == .active, let fonte else { return }
                await memoria.perguntar(chave) { try await ler(fonte) }
            }
    }
}

private struct EsquecimentoDoPagamento<Lista: Equatable>: ViewModifier {
    let memoria: MemoriaDoPagamento
    let lista: Lista
    @Environment(\.scenePhase) private var fase

    func body(content: Content) -> some View {
        content
            .onChange(of: lista) { memoria.esquecer() }
            .onChange(of: fase) { antes, depois in
                if depois == .active, antes != .active { memoria.esquecer() }
            }
    }
}

extension View {
    /// Na tela da lista: a memória deixa de valer quando ela é relida e na volta do segundo plano.
    func esquecendoPagamento(_ memoria: MemoriaDoPagamento, ao lista: some Equatable) -> some View {
        modifier(EsquecimentoDoPagamento(memoria: memoria, lista: lista))
    }
}

/// A entrada da Casa numa posição sem botão de turno: a cobrança nasce antes dele. Diz de quem é o pagamento.
struct PagamentoDaPosicaoSemTurno: View {
    let posicaoID: UUID
    /// Como a vaga já mostra a pessoa; na posição aberta não há, e vale o nome que veio com o pagamento.
    let nomeNaVaga: String?
    var ocultarNome = false
    let memoria: MemoriaDoPagamento

    var body: some View {
        VStack(spacing: 0) {
            if let linha = memoria.linha(posicaoID) {
                EntradaDoPagamento(posicaoID: posicaoID, lado: .casa, nome: ocultarNome ? nil : nomeNaVaga ?? linha.nome)
            }
        }
        .modifier(PerguntaNaLista(chave: posicaoID, memoria: memoria) { try await $0.linhaDaPosicao(posicaoID) })
    }
}

/// A entrada do profissional na candidatura, antes do turno. Só aparece depois de a cobrança dele existir.
struct PagamentoDaCandidatura: View {
    let candidaturaID: UUID
    let memoria: MemoriaDoPagamento

    var body: some View {
        VStack(spacing: 0) {
            if let linha = memoria.linha(candidaturaID) {
                EntradaDoPagamento(posicaoID: linha.posicaoID, lado: .profissional)
            }
        }
        .modifier(PerguntaNaLista(chave: candidaturaID, memoria: memoria) { try await $0.linhaDaCandidatura(candidaturaID) })
    }
}
