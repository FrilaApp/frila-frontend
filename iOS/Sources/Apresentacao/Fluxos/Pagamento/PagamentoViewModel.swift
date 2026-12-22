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
    /// A última tentativa falhou: o que está na tela pode não ser o atual.
    public private(set) var desatualizado = false
    /// A hora, no aparelho, da leitura que está na tela.
    public private(set) var lidoEm: Date?
    public private(set) var emVoo = false
    /// Instantes do relógio monotônico, que não muda com o ajuste de hora e segue contando com o aparelho bloqueado.
    /// Valem o começo do pedido: a demora da rede encurta o prazo do Pix, nunca o estica.
    private(set) var ultimaTentativaEm: ContinuousClock.Instant?
    private(set) var leituraNaTelaEm: ContinuousClock.Instant?

    private let agora: @MainActor () -> Date
    private let relogio: @MainActor () -> ContinuousClock.Instant
    private let ler: Leitura
    private var maisNova: Date?
    private var lerDeNovo = false

    public init(agora: @escaping @MainActor () -> Date = { Date() },
                relogio: @escaping @MainActor () -> ContinuousClock.Instant = { .now }, ler: @escaping Leitura) {
        self.agora = agora
        self.relogio = relogio
        self.ler = ler
    }

    public var pagamento: Pagamento? {
        if case let .mostrando(pagamento) = estado { pagamento } else { nil }
    }

    /// Uma leitura por vez: pedido feito com outra em voo não abre uma segunda.
    public func carregar() async {
        guard !emVoo, !Task.isCancelled else { return }
        emVoo = true
        defer { emVoo = false }
        repeat {
            lerDeNovo = false
            await lerUmaVez()
        } while lerDeNovo && !Task.isCancelled
    }

    /// Ao voltar do segundo plano: se já havia uma leitura em voo, ela pode ser de antes do pagamento, e outra vem em seguida.
    public func retomar() async {
        if emVoo { lerDeNovo = true } else { await carregar() }
    }

    private func lerUmaVez() async {
        let tentativa = relogio()
        ultimaTentativaEm = tentativa
        do {
            let resposta = try await ler()
            aplicar(resposta.pagamento, atualizadoEm: resposta.atualizadoEm, tentativa: tentativa)
        } catch {
            // Sair da tela cancela a leitura; isso não é falha de rede.
            guard !Task.isCancelled, !(error is CancellationError) else { return }
            if case .carregando = estado { estado = .falhou } else if estado != .falhou { desatualizado = true }
        }
    }

    private func aplicar(_ pagamento: Pagamento?, atualizadoEm: Date?, tentativa: ContinuousClock.Instant) {
        // Resposta antiga que chegou depois não diz nada sobre a que está na tela: sai sem mudar nem o aviso.
        if let atualizadoEm, let maisNova, atualizadoEm < maisNova { return }
        maisNova = atualizadoEm ?? maisNova
        estado = pagamento.map(Estado.mostrando) ?? .neutro
        lidoEm = agora()
        leituraNaTelaEm = tentativa
        desatualizado = false
    }
}

public extension LeitorDoPagamento where Pagamento == PagamentoDoProfissional {
    convenience init(posicaoID: UUID, fonte: any FonteDoPagamento, agora: @escaping @MainActor () -> Date = { Date() }) {
        self.init(agora: agora) {
            let resposta = try await fonte.pagamentoDoProfissional(posicaoID: posicaoID)
            // Resposta de outra posição não é a desta tela.
            let pagamento = resposta.flatMap(PagamentoDoProfissional.init)
            return (pagamento?.posicaoID == posicaoID ? pagamento : nil, resposta?.atualizadoEm)
        }
    }
}

/// O lado da Casa: a leitura e o Pix que ela copia.
@MainActor @Observable
public final class PagamentoDaCasaViewModel {
    /// Enquanto o Pix é gerado, a tela relê sozinha. O intervalo é provisório: o contrato não o fixa.
    static let intervaloGerandoPix = Duration.seconds(3)
    public let leitor: LeitorDoPagamento<PagamentoDaCasa>
    /// Quanto falta para o Pix vencer. No zero, copiar fica bloqueado; `vencido` só o servidor diz.
    public private(set) var segundosDoPix = 0
    private var pixCopiado: String?
    private let relogio: @MainActor () -> ContinuousClock.Instant
    private let escrever: @MainActor (String) -> Void

    public init(posicaoID: UUID, fonte: any FonteDoPagamento, agora: @escaping @MainActor () -> Date = { Date() },
                relogio: @escaping @MainActor () -> ContinuousClock.Instant = { .now },
                escrever: @escaping @MainActor (String) -> Void) {
        self.relogio = relogio
        self.escrever = escrever
        leitor = LeitorDoPagamento(agora: agora, relogio: relogio) {
            let resposta = try await fonte.pagamentoDaCasa(posicaoID: posicaoID)
            let pagamento = resposta.flatMap(PagamentoDaCasa.init)
            return (pagamento?.posicaoID == posicaoID ? pagamento : nil, resposta?.atualizadoEm)
        }
    }

    public var pix: PixDoPagamento? { leitor.pagamento?.pix }
    public var copiado: Bool { pix != nil && pixCopiado == pix?.copiaECola }

    public func carregar() async {
        await leitor.carregar()
        contar()
    }

    public func retomar() async {
        await leitor.retomar()
        contar()
    }

    /// Chamado a cada segundo. No zero, pede uma leitura nova, uma vez só por vencimento.
    public func passo() async {
        contar()
        if leitor.pagamento?.estado == .gerandoPix, let ultima = leitor.ultimaTentativaEm,
           ultima.duration(to: relogio()) >= Self.intervaloGerandoPix {
            await carregar()
            return
        }
        guard let venceEm, segundosDoPix == 0, let ultima = leitor.ultimaTentativaEm, ultima < venceEm else { return }
        await carregar()
    }

    /// Confere o prazo na hora do toque, e não no último passo do contador.
    public func copiarPix() {
        contar()
        guard let pix, segundosDoPix > 0 else { return }
        escrever(pix.copiaECola)
        pixCopiado = pix.copiaECola
    }

    private var venceEm: ContinuousClock.Instant? {
        guard let pix, let leitura = leitor.leituraNaTelaEm else { return nil }
        return leitura + .seconds(pix.segundosRestantes)
    }

    private func contar() {
        segundosDoPix = venceEm.map { max(0, Int((relogio().duration(to: $0) / .seconds(1)).rounded(.up))) } ?? 0
    }
}
