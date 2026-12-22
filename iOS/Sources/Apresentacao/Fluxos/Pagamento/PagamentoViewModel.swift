import Foundation
import FrilaDominio
import Observation

/// Lê o pagamento de um lado do turno. Só o servidor muda o estado: aqui se decide apenas o que dá para mostrar.
@MainActor @Observable
public final class LeitorDoPagamento<Pagamento: Equatable & Sendable> {
    public enum Estado: Equatable {
        case carregando
        /// Nenhuma leitura deu certo ainda.
        case falhou
        /// O servidor respondeu algo que esta versão não sabe mostrar com segurança.
        case neutro
        case mostrando(Pagamento)
    }

    /// `pagamento` nulo é resposta que não passou na conferência; a data dela ainda conta para a ordem.
    public typealias Leitura = @Sendable () async throws -> (pagamento: Pagamento?, atualizadoEm: Date?)

    public private(set) var estado: Estado = .carregando
    /// A última tentativa não trouxe nada mais novo: o que está na tela pode não ser o atual.
    public private(set) var desatualizado = false
    /// A hora, no aparelho, da leitura que está na tela.
    public private(set) var lidoEm: Date?
    public private(set) var emVoo = false
    private(set) var ultimaTentativaEm: Date?

    private let agora: @MainActor () -> Date
    private let ler: Leitura
    private var maisNova: Date?

    public init(agora: @escaping @MainActor () -> Date = { Date() }, ler: @escaping Leitura) {
        self.agora = agora
        self.ler = ler
    }

    public var pagamento: Pagamento? {
        if case let .mostrando(pagamento) = estado { pagamento } else { nil }
    }

    /// Uma leitura por vez: pedido feito com outra em voo não abre uma segunda.
    public func carregar() async {
        guard !emVoo, !Task.isCancelled else { return }
        emVoo = true
        ultimaTentativaEm = agora()
        defer { emVoo = false }
        do {
            let resposta = try await ler()
            aplicar(resposta.pagamento, atualizadoEm: resposta.atualizadoEm)
        } catch {
            // Sair da tela cancela a leitura; isso não é falha de rede.
            guard !Task.isCancelled, !(error is CancellationError) else { return }
            if case .carregando = estado { estado = .falhou } else if estado != .falhou { desatualizado = true }
        }
    }

    private func aplicar(_ pagamento: Pagamento?, atualizadoEm: Date?) {
        if let atualizadoEm, let maisNova, atualizadoEm < maisNova {
            desatualizado = true
            return
        }
        maisNova = atualizadoEm ?? maisNova
        estado = pagamento.map(Estado.mostrando) ?? .neutro
        lidoEm = agora()
        desatualizado = false
    }
}

public extension LeitorDoPagamento where Pagamento == PagamentoDoProfissional {
    convenience init(turnoID: UUID, fonte: any FonteDoPagamento, agora: @escaping @MainActor () -> Date = { Date() }) {
        self.init(agora: agora) {
            let resposta = try await fonte.pagamentoDoProfissional(turnoID: turnoID)
            return (PagamentoDoProfissional(resposta), resposta.atualizadoEm)
        }
    }
}

/// O lado da Casa: a leitura e o Pix que ela copia.
@MainActor @Observable
public final class PagamentoDaCasaViewModel {
    public let leitor: LeitorDoPagamento<PagamentoDaCasa>
    /// Quanto falta para o Pix vencer. No zero, copiar fica bloqueado; `vencido` só o servidor diz.
    public private(set) var segundosDoPix = 0
    private var pixCopiado: PixDoPagamento?
    private let agora: @MainActor () -> Date
    private let escrever: @MainActor (String) -> Void

    public init(turnoID: UUID, fonte: any FonteDoPagamento, agora: @escaping @MainActor () -> Date = { Date() },
                escrever: @escaping @MainActor (String) -> Void) {
        self.agora = agora
        self.escrever = escrever
        leitor = LeitorDoPagamento(agora: agora) {
            let resposta = try await fonte.pagamentoDaCasa(turnoID: turnoID)
            return (PagamentoDaCasa(resposta), resposta.atualizadoEm)
        }
    }

    public var pix: PixDoPagamento? { leitor.pagamento?.pix }
    public var copiado: Bool { pix != nil && pixCopiado == pix }

    public func carregar() async {
        await leitor.carregar()
        contar()
    }

    /// Chamado a cada segundo. No zero, pede uma leitura nova, uma vez só por vencimento.
    public func passo() async {
        contar()
        guard let pix, segundosDoPix == 0, let ultima = leitor.ultimaTentativaEm, ultima < pix.expiraEm else { return }
        await carregar()
    }

    /// Confere o prazo na hora do toque, e não no último passo do contador.
    public func copiarPix() {
        contar()
        guard let pix, segundosDoPix > 0 else { return }
        escrever(pix.copiaECola)
        pixCopiado = pix
    }

    private func contar() {
        segundosDoPix = pix.map { max(0, Int($0.expiraEm.timeIntervalSince(agora()).rounded(.up))) } ?? 0
    }
}
