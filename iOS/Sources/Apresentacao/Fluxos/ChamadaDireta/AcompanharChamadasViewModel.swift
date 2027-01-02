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

    /// A vaga como o painel a trouxe: diz se quem aceitou saiu. `nil` quando a tela abre só com o id (resumo do envio).
    public private(set) var vaga: VagaNoPainel?
    let estabelecimentoID: UUID?
    private let api: any ApiCliente
    private let formatador = FormatadorFrila()
    private let agora: @Sendable () -> Date
    private let novaChave: @Sendable () -> UUID
    private var encerradaPeloServidor = false
    /// A chamada de quem saiu pode ter ficado fora da página lida: com a leitura feita, o painel basta para publicar.
    private var leuAsChamadas = false
    /// A chave de "publicar para todos" nasce uma vez: se a resposta se perde, tocar de novo reenvia a mesma chave e o
    /// servidor devolve a mesma vaga, nunca uma segunda. Só uma recusa definitiva a solta (paridade com o Android).
    private var chaveDaPublicacao: UUID?

    public init(vagaID: UUID, vaga: VagaNoPainel? = nil, estabelecimentoID: UUID? = nil, api: any ApiCliente,
                agora: @escaping @Sendable () -> Date = Date.init,
                novaChave: @escaping @Sendable () -> UUID = UUID.init,
                prazoDoPainel: Duration = PrazoDaAbertura.padrao) {
        self.vagaID = vagaID
        self.vaga = vaga
        self.estabelecimentoID = estabelecimentoID
        self.api = api
        self.agora = agora
        self.novaChave = novaChave
    }

    public var temChamadaAceita: Bool {
        chamadas.contains { $0.estado == .aceita }
    }

    public var temChamadaAberta: Bool { chamadas.contains { $0.estado == .aberta } }

    public var confirmacaoNaoConferida: Bool { false }
    public var posicaoSemNinguem: Bool { false }
    public func tentarDeNovo() async { await carregar() }

    /// Alguém ocupou a vaga e saiu: a posição reabriu sem ser oferecida a ninguém (RN12), e a chamada continua `aceita`.
    public var posicaoReaberta: Bool { vaga?.soPorChamada == true && vaga?.causaDaUltimaSaida != nil }

    var quemAceitouSaiu: Bool {
        posicaoReaberta && [.profissional, .outro].contains(vaga?.causaDaUltimaSaida)
    }

    /// As mesmas 2 h do servidor: com menos, só "Publicar para todos".
    public var podeChamarOutraPessoa: Bool {
        guard let vaga, vaga.soPorChamada, estabelecimentoID != nil else { return false }
        return podePublicarParaTodos
            && vaga.vaga.periodo.inicio.timeIntervalSince(agora()) >= ChamadaDiretaViewModel.antecedenciaMinima
    }

    func atualizar(vaga: VagaNoPainel) { self.vaga = vaga }

    /// A chamada nova saiu por "Chamar outra pessoa": relê a lista para a vaga passar a esperar a resposta.
    func chamadaEnviada() async {
        await carregar()
        if erro == nil { sucessoMensagem = TextosChamadaDireta.sucesso }
    }

    public var podePublicarParaTodos: Bool {
        guard !chamadas.isEmpty || (posicaoReaberta && leuAsChamadas), !temChamadaAceita || posicaoReaberta,
              vagaPublicadaNovaID == nil, !acaoEmVoo, !vagaEncerrada else { return false }
        // Nenhuma chamada espera resposta: recusadas, expiradas, canceladas ou de quem saiu.
        return !temChamadaAberta
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        erro = nil
        defer { carregando = false }

        do {
            let todas = try await api.minhasChamadas(estado: nil, cursor: nil, limite: 20)
            chamadas = todas.filter { $0.vagaID == vagaID }
            leuAsChamadas = true
            vagaEncerrada = encerradaPeloServidor || Self.vagaJaEncerrada(chamadas, limite: limiteParaPublicar, agora: agora())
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

    /// Publica-se até o início; a posição reaberta por atraso, até 1 h antes do fim (contrato 0.2.56).
    private var limiteParaPublicar: Date? {
        guard let vaga else { return nil }
        return posicaoReaberta && vaga.causaDaUltimaSaida == .reaberturaPorAtraso
            ? vaga.vaga.periodo.fim.addingTimeInterval(-3600) : vaga.vaga.periodo.inicio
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
    /// `limite` é o prazo que o painel dá; sem ele, vale o início que veio na chamada.
    nonisolated static func vagaJaEncerrada(_ chamadas: [ChamadaResumo], limite: Date? = nil, agora: Date) -> Bool {
        if limite.map({ $0 <= agora }) ?? chamadas.contains(where: { $0.inicioEm <= agora }) { return true }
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
