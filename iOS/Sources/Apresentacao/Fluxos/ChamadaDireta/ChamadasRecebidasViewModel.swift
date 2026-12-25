import Foundation
import FrilaDominio
import Observation

/// "Chamadas recebidas" do profissional (CD-RF08): o caminho até uma chamada direta para quem perdeu o aviso.
///
/// Há uma leitura só, que sempre começa do zero: todas as abertas (o servidor pagina por data, e uma aberta antiga
/// cairia numa página seguinte) e, por baixo, tantas páginas do resto quantas a pessoa abriu. "Carregar mais" é a
/// mesma leitura com uma página a mais. Nenhum cursor é guardado entre leituras, e vale a última que começou: a
/// ultrapassada, como a cancelada, não pede mais nada ao servidor.
///
/// Há um modelo só por sessão (CD-RF08), e não um por abertura da tela: a resposta que termina depois de a pessoa
/// sair precisa alcançar a lista que ela reabrir.
@MainActor @Observable
public final class ChamadasRecebidasViewModel {
    public enum Estado: Equatable, Sendable {
        case carregando
        case conteudo
        case vazio
        case semRede
        /// A chamada direta foi desligada no servidor (`recurso_desligado`): não há o que tentar de novo.
        case desligado
        case contaSuspensa
        case erro
    }

    /// O máximo que `minhas_chamadas` devolve por página.
    static let porPagina = 20

    public private(set) var estado: Estado = .carregando
    public private(set) var chamadas: [ChamadaResumo] = []
    public private(set) var temMais = false
    /// Há uma leitura em voo.
    public private(set) var lendo = false
    /// A releitura falhou com a lista na tela: o que aparece pode estar velho.
    public private(set) var desatualizada = false
    public private(set) var falhouAoCarregarMais = false

    private let buscar: @Sendable (EstadoChamada?, String?) async throws -> PaginaChamadas
    private let agora: @Sendable () -> Date
    /// Páginas do resto que estão na tela.
    private var paginas = 1
    private var ultimaLeitura = 0

    public init(api: any ApiCliente, agora: @escaping @Sendable () -> Date = Date.init) {
        let porPagina = Self.porPagina
        buscar = { try await api.paginaDeMinhasChamadas(estado: $0, cursor: $1, limite: porPagina) }
        self.agora = agora
    }

    /// A aberta cujo prazo já passou, e que o servidor ainda não expirou, já não pode ser respondida.
    public func estadoExibido(_ chamada: ChamadaResumo) -> EstadoChamada {
        chamada.estado == .aberta && agora() >= chamada.expiraEm ? .expirada : chamada.estado
    }

    /// A primeira leitura, a volta do detalhe, o fim de uma resposta e o puxar para atualizar.
    public func carregar() async {
        await ler(paginasDoResto: paginas, pedindoMais: false)
    }

    public func carregarMais() async {
        guard estado == .conteudo, temMais, !lendo else { return }
        await ler(paginasDoResto: paginas + 1, pedindoMais: true)
    }

    private func ler(paginasDoResto: Int, pedindoMais: Bool) async {
        ultimaLeitura += 1
        let esta = ultimaLeitura
        lendo = true
        defer { if esta == ultimaLeitura { lendo = false } }
        // Com a lista, ou o vazio, na tela, relê sem apagar.
        if estado != .conteudo && estado != .vazio { estado = .carregando }
        do {
            let abertas = try await buscarPaginas(.aberta, ate: .max, leitura: esta)
            let resto = try await buscarPaginas(nil, ate: paginasDoResto, leitura: esta)
            guard esta == ultimaLeitura, !Task.isCancelled else { return }
            // O resto foi lido depois: se a chamada mudou entre os dois pedidos, vale o dele.
            var porID: [UUID: ChamadaResumo] = [:]
            for chamada in abertas.itens + resto.itens { porID[chamada.id] = chamada }
            chamadas = ordenar(Array(porID.values))
            temMais = resto.temMais
            paginas = resto.lidas
            desatualizada = false
            falhouAoCarregarMais = false
            estado = chamadas.isEmpty && !temMais ? .vazio : .conteudo
        } catch {
            // Cancelada porque a tela saiu não é falha: ao voltar, ela lê de novo.
            guard esta == ultimaLeitura, !Task.isCancelled else { return }
            tratar(error, pedindoMais: pedindoMais)
        }
    }

    private func buscarPaginas(_ filtro: EstadoChamada?, ate limite: Int, leitura: Int) async throws
        -> (itens: [ChamadaResumo], lidas: Int, temMais: Bool) {
        var itens: [ChamadaResumo] = []
        var cursor: String?
        var cursoresVistos: Set<String> = []
        var lidas = 0
        repeat {
            guard leitura == ultimaLeitura, !Task.isCancelled else { throw CancellationError() }
            let pagina = try await buscar(filtro, cursor)
            itens += pagina.itens
            cursor = pagina.proximoCursor
            lidas += 1
            // Cursor que volta não avança: sem isto o laço pediria a mesma página para sempre.
            if let cursor, !cursoresVistos.insert(cursor).inserted { throw ErroDaApi(codigo: .desconhecido) }
        } while cursor != nil && lidas < limite
        return (itens, lidas, cursor != nil)
    }

    private func tratar(_ erro: Error, pedindoMais: Bool) {
        let daApi = erro as? ErroDaApi
        if daApi?.recursoDesligado == true {
            esvaziar(.desligado)
        } else if daApi?.codigo == .contaSuspensa || daApi?.detalhes == "conta_suspensa" {
            esvaziar(.contaSuspensa)
        } else if estado == .conteudo {
            if pedindoMais { falhouAoCarregarMais = true } else { desatualizada = true }
        } else {
            estado = daApi?.codigo == .semRede ? .semRede : .erro
        }
    }

    private func esvaziar(_ novo: Estado) {
        chamadas = []
        temMais = false
        paginas = 1
        estado = novo
    }

    private func ordenar(_ lista: [ChamadaResumo]) -> [ChamadaResumo] {
        lista.sorted {
            let primeiraAberta = estadoExibido($0) == .aberta
            let segundaAberta = estadoExibido($1) == .aberta
            if primeiraAberta != segundaAberta { return primeiraAberta }
            if $0.criadaEm != $1.criadaEm { return $0.criadaEm > $1.criadaEm }
            return $0.id.uuidString < $1.id.uuidString
        }
    }
}
