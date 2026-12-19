import Foundation
import FrilaDominio
import Observation

/// "Chamadas recebidas" do profissional (CD-RF08): o caminho até uma chamada direta para quem perdeu o aviso.
/// Lê `minhas_chamadas` por cursor; as abertas vêm primeiro e, entre elas e entre as outras, a mais nova antes.
@MainActor @Observable
public final class ChamadasRecebidasViewModel {
    public enum Estado: Equatable, Sendable {
        case carregando
        case conteudo
        case vazio
        case semRede
        /// A chamada direta foi desligada no servidor (`recurso_desligado`): não há o que tentar de novo.
        case desligado
        case erro
    }

    /// O máximo que `minhas_chamadas` devolve por página.
    static let porPagina = 20

    public private(set) var estado: Estado = .carregando
    public private(set) var chamadas: [ChamadaResumo] = []
    /// A releitura falhou com a lista na tela: o que aparece pode estar velho.
    public private(set) var desatualizada = false
    public private(set) var carregandoMais = false
    public private(set) var falhouAoCarregarMais = false
    public var temMais: Bool { proximoCursor != nil }

    private let buscar: @Sendable (String?) async throws -> PaginaChamadas
    private let agora: @Sendable () -> Date
    private var proximoCursor: String?
    private var paginasLidas = 1
    /// Cada leitura completa abre uma geração: a resposta de uma geração antiga é descartada.
    private var geracao = 0

    public init(buscar: @escaping @Sendable (String?) async throws -> PaginaChamadas,
                agora: @escaping @Sendable () -> Date = Date.init) {
        self.buscar = buscar
        self.agora = agora
    }

    public convenience init(api: any ApiCliente, agora: @escaping @Sendable () -> Date = Date.init) {
        let porPagina = Self.porPagina
        self.init(buscar: { try await api.paginaDeMinhasChamadas(estado: nil, cursor: $0, limite: porPagina) }, agora: agora)
    }

    /// A aberta cujo prazo já passou, e que o servidor ainda não expirou, já não pode ser respondida.
    public func estadoExibido(_ chamada: ChamadaResumo) -> EstadoChamada {
        chamada.estado == .aberta && agora() >= chamada.expiraEm ? .expirada : chamada.estado
    }

    /// A primeira leitura, a volta de uma resposta e o puxar para atualizar. Com a lista na tela, relê sem
    /// apagá-la e traz as mesmas páginas já abertas, para quem rolou não perder o lugar.
    public func carregar() async {
        geracao += 1
        let minha = geracao
        let tinhaLista = estado == .conteudo
        if !tinhaLista { estado = .carregando }
        carregandoMais = false
        do {
            var lidas: [ChamadaResumo] = []
            var cursor: String?
            var paginas = 0
            repeat {
                let pagina = try await buscar(cursor)
                lidas += pagina.itens
                cursor = pagina.proximoCursor
                paginas += 1
            } while cursor != nil && paginas < paginasLidas
            guard minha == geracao else { return }
            chamadas = ordenar(lidas)
            proximoCursor = cursor
            paginasLidas = paginas
            desatualizada = false
            falhouAoCarregarMais = false
            estado = chamadas.isEmpty && cursor == nil ? .vazio : .conteudo
        } catch {
            // Cancelada porque a tela saiu não é falha: ao voltar, ela lê de novo.
            guard minha == geracao, !Task.isCancelled else { return }
            if (error as? ErroDaApi)?.recursoDesligado == true {
                chamadas = []
                estado = .desligado
            } else if tinhaLista {
                desatualizada = true
            } else {
                estado = (error as? ErroDaApi)?.codigo == .semRede ? .semRede : .erro
            }
        }
    }

    public func carregarMais() async {
        guard estado == .conteudo, !carregandoMais, let cursor = proximoCursor else { return }
        let minha = geracao
        carregandoMais = true
        falhouAoCarregarMais = false
        do {
            let pagina = try await buscar(cursor)
            guard minha == geracao else { return }
            let conhecidas = Set(chamadas.map(\.id))
            chamadas = ordenar(chamadas + pagina.itens.filter { !conhecidas.contains($0.id) })
            proximoCursor = pagina.proximoCursor
            paginasLidas += 1
            carregandoMais = false
        } catch {
            guard minha == geracao else { return }
            carregandoMais = false
            guard !Task.isCancelled else { return }
            // O cursor que o servidor não aceita mais (virou o dia, por exemplo): a lista recomeça.
            if (error as? ErroDaApi)?.codigo == .cursorInvalido {
                paginasLidas = 1
                await carregar()
            } else {
                falhouAoCarregarMais = true
            }
        }
    }

    private func ordenar(_ lista: [ChamadaResumo]) -> [ChamadaResumo] {
        lista.sorted {
            let primeiraAberta = estadoExibido($0) == .aberta
            let segundaAberta = estadoExibido($1) == .aberta
            if primeiraAberta != segundaAberta { return primeiraAberta }
            return $0.criadaEm > $1.criadaEm
        }
    }
}
