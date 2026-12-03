import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class AcompanharChamadasViewModel {
    public let vagaID: UUID
    public private(set) var chamadas: [ChamadaResumo] = []
    public private(set) var carregando = false
    public private(set) var acaoEmVoo = false
    public private(set) var erro: String?
    public private(set) var sucessoMensagem: String?
    public private(set) var vagaPublicadaNovaID: UUID?
    /// A vaga direta já fechou (`vagaJaEncerrada`, ou o servidor recusou com `409 vaga_encerrada`): não há o que
    /// publicar. Calculada no `carregar()`, nunca no toque, para o botão nem aparecer.
    public private(set) var vagaEncerrada = false

    private let api: any ApiCliente
    private let formatador = FormatadorFrila()
    private let agora: @Sendable () -> Date
    private let novaChave: @Sendable () -> UUID
    private var encerradaPeloServidor = false
    /// A chave de "publicar para todos" nasce uma vez: se a resposta se perde, tocar de novo reenvia a mesma chave e o
    /// servidor devolve a mesma vaga, nunca uma segunda. Só uma recusa definitiva a solta (paridade com o Android).
    private var chaveDaPublicacao: UUID?

    public init(vagaID: UUID, api: any ApiCliente, agora: @escaping @Sendable () -> Date = Date.init,
                novaChave: @escaping @Sendable () -> UUID = UUID.init) {
        self.vagaID = vagaID
        self.api = api
        self.agora = agora
        self.novaChave = novaChave
    }

    public var temChamadaAceita: Bool {
        chamadas.contains { $0.estado == .aceita }
    }

    public var podePublicarParaTodos: Bool {
        guard !chamadas.isEmpty, !temChamadaAceita, vagaPublicadaNovaID == nil, !acaoEmVoo, !vagaEncerrada else { return false }
        // Se todas as chamadas foram recusadas, expiradas ou canceladas
        return chamadas.allSatisfy { $0.estado == .recusada || $0.estado == .expirada || $0.estado == .cancelada || $0.estado == .encerrada }
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        erro = nil
        defer { carregando = false }

        do {
            let todas = try await api.minhasChamadas(estado: nil, cursor: nil, limite: 20)
            chamadas = todas.filter { $0.vagaID == vagaID }
            vagaEncerrada = encerradaPeloServidor || Self.vagaJaEncerrada(chamadas, agora: agora())
        } catch let apiErro as ErroDaApi {
            if apiErro.recursoDesligado {
                erro = TextosChamadaDireta.desligado
            } else {
                erro = TextosChamadaDireta.erro
            }
        } catch {
            erro = TextosChamadaDireta.erro
        }
    }

    public func cancelar(chamadaID: UUID) async {
        guard !acaoEmVoo else { return }
        acaoEmVoo = true
        erro = nil
        sucessoMensagem = nil
        defer { acaoEmVoo = false }

        do {
            _ = try await api.cancelarChamada(id: chamadaID)
            sucessoMensagem = TextosChamadaDireta.chamadaCanceladaSucesso
            await carregar()
        } catch {
            let mensagem = (error as? ErroDaApi)?.codigo == .chamadaIndisponivel
                ? TextosChamadaDireta.chamadaJaRespondida
                : TextosChamadaDireta.erro
            // Recusada ou não, a lista é relida: o estado da chamada pode ter mudado do outro lado. O texto vem depois
            // do `carregar()`, que zera o `erro`.
            await carregar()
            erro = mensagem
        }
    }

    public func publicarParaTodos() async {
        guard podePublicarParaTodos, !acaoEmVoo else { return }
        let chave = chaveDaPublicacao ?? novaChave()
        chaveDaPublicacao = chave
        acaoEmVoo = true
        erro = nil
        sucessoMensagem = nil
        defer { acaoEmVoo = false }

        do {
            let publicada = try await api.publicarAPartirDaChamada(vagaID: vagaID, chave: chave, modo: .urgencia)
            vagaPublicadaNovaID = publicada.vagaID
            sucessoMensagem = TextosChamadaDireta.vagaPublicadaSucesso
            await carregar()
        } catch let apiErro as ErroDaApi where apiErro.codigo == .vagaEncerrada {
            chaveDaPublicacao = nil
            // Vaga direta cancelada, encerrada ou fora da janela (RN35): o botão some e a lista é relida. O texto vem
            // depois do `carregar()`, que zera o `erro`.
            encerradaPeloServidor = true
            vagaEncerrada = true
            await carregar()
            erro = TextosChamadaDireta.vagaEncerradaAoPublicar
        } catch {
            // Recusa definitiva do servidor: a próxima tentativa leva chave nova.
            if !Self.resultadoIncerto(error) { chaveDaPublicacao = nil }
            erro = TextosChamadaDireta.erro
        }
    }

    /// Sem resposta definitiva do servidor (sem rede, resposta ilegível, desconhecido, como o 5xx): a vaga pode ter sido
    /// aberta, e o reenvio repete o pedido com a mesma chave. Mesma regra da chamada direta e do Android.
    private static func resultadoIncerto(_ erro: Error) -> Bool {
        guard let api = erro as? ErroDaApi else { return true }
        return [.semRede, .respostaInvalida, .desconhecido].contains(api.codigo)
    }

    /// A vaga direta já fechou pelo que a lista mostra, e `publicar_a_partir_da_chamada` responderia
    /// `409 vaga_encerrada`: o turno já começou, ou (sem nenhuma chamada aberta) a última chamada a fechar expirou
    /// (`expirar_chamadas` encerra a vaga direta quando a última chamada aberta expira; recusa e cancelamento não a
    /// encerram). Sem `respondidaEm`, não dá para saber, e o botão fica. Paridade com o Android (#1106).
    nonisolated static func vagaJaEncerrada(_ chamadas: [ChamadaResumo], agora: Date) -> Bool {
        if chamadas.contains(where: { $0.inicioEm <= agora }) { return true }
        if chamadas.contains(where: { $0.estado == .aberta }) { return false }
        let ultima = chamadas.max { ($0.respondidaEm ?? .distantPast) < ($1.respondidaEm ?? .distantPast) }
        guard let ultima, ultima.respondidaEm != nil else { return false }
        return ultima.estado == .expirada
    }

    public func rotuloEstado(_ estado: EstadoChamada) -> String {
        switch estado {
        case .aberta: return TextosChamadaDireta.statusAberta
        case .aceita: return TextosChamadaDireta.statusAceita
        case .recusada: return TextosChamadaDireta.statusRecusada
        case .expirada: return TextosChamadaDireta.statusExpirada
        case .cancelada: return TextosChamadaDireta.statusCancelada
        case .encerrada: return TextosChamadaDireta.statusEncerrada
        }
    }
}
