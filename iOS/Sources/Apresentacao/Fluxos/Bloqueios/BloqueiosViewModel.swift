import Foundation
import FrilaDominio
import Observation

/// Gerencia a listagem e o desbloqueio de usuários e estabelecimentos (decisão A8 da PO, RF26, v0.2.51).
@MainActor @Observable
public final class BloqueiosViewModel {
    public enum Estado: Equatable {
        case carregando
        case vazio
        case conteudo([ItemBloqueio])
        case offline([ItemBloqueio])
        case erro(String)
    }

    public private(set) var estado: Estado = .carregando
    public private(set) var itens: [ItemBloqueio] = []
    public private(set) var desbloqueandoID: UUID?
    public private(set) var mensagemErro: String?
    public private(set) var aviso: String?
    /// O estabelecimento que o servidor acabou de desbloquear, conferido na lista relida: é dele o recado e o
    /// "Bloquear de novo". Fica até a pessoa bloquear de novo, desbloquear outro ou ele voltar à lista.
    public private(set) var desbloqueado: ItemBloqueio?
    public private(set) var bloqueandoDeNovo = false
    /// A regra do bloqueio está ligada no servidor; falso enquanto a leitura não volta.
    public private(set) var mostraRegraDoBloqueio = false

    func lerRecursos() async {
        mostraRegraDoBloqueio = await api.recursosParaAbrir()?.aceiteDoBloqueio == true
    }

    let api: any ApiCliente
    private let bloqueiosDaSessao: BloqueiosDaSessao?
    private let cacheEquipe: CacheEquipeDeConfianca
    /// Só a leitura mais nova vale: uma resposta atrasada não traz de volta o que já saiu.
    private var leitura = 0
    /// O número da última leitura pedida quando surgiu dúvida sobre o que o servidor desbloqueou. Vale para a tela toda,
    /// e não para um alvo: desbloquear um estabelecimento pode soltar outros. Enquanto há dúvida, a tela não afirma que
    /// bloqueio nenhum continua; só uma lista pedida depois a tira.
    private var duvidaDesde: Int?

    public init(api: any ApiCliente, bloqueiosDaSessao: BloqueiosDaSessao? = nil, cacheEquipe: CacheEquipeDeConfianca = .compartilhado) {
        self.api = api
        self.bloqueiosDaSessao = bloqueiosDaSessao
        self.cacheEquipe = cacheEquipe
    }

    public func carregar() async {
        if itens.isEmpty {
            estado = .carregando
        }
        mensagemErro = nil
        aviso = nil
        leitura += 1
        let desta = leitura
        do {
            let resultado = try await api.bloqueios()
            guard desta == leitura else { return }
            mostrar(resultado, lidaEm: desta)
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            guard desta == leitura else { return }
            if !itens.isEmpty {
                estado = .offline(itens)
                aviso = TextosBloqueios.avisoOffline
            } else {
                estado = .erro(TextosBloqueios.semRede)
            }
        } catch {
            guard desta == leitura else { return }
            if !itens.isEmpty {
                mensagemErro = TextosBloqueios.erroCarregar
            } else {
                estado = .erro(TextosBloqueios.erroCarregar)
            }
        }
    }

    public func desbloquear(_ item: ItemBloqueio) async {
        guard desbloqueandoID == nil, !bloqueandoDeNovo else { return }
        desbloqueandoID = item.id
        mensagemErro = nil
        desbloqueado = nil
        defer { desbloqueandoID = nil }
        do {
            _ = try await SessaoDaAcao.$esperada.withValue(api.sessaoDaAcao().sessao) { try await api.desbloquear(item.alvo) }
        } catch where error is SessaoDaAcaoRecusada || (error as? ErroDaApi)?.nadaFoiEnviado == true {
            // Nada saiu desta vez, mas um pedido anterior pode ter chegado.
            mensagemErro = duvidaDesde == nil ? TextosBloqueios.bloqueioContinua : TextosBloqueios.desbloqueioNaoConfirmado
            return
        } catch {
            duvidaDesde = leitura
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
            return
        }
        bloqueiosDaSessao?.remover(item.alvo)
        // Desbloquear um estabelecimento pode soltar outros: quem diz o que sobrou é o servidor.
        if item.alvo.tipo == .estabelecimento {
            // O servidor disse que soltou: até a lista ser lida, a tela não volta a afirmar que o bloqueio continua.
            duvidaDesde = leitura
            await conferirDesbloqueio(de: item)
        } else {
            leitura += 1
            itens.removeAll { $0.id == item.id }
            if case .offline = estado, !itens.isEmpty {
                estado = .offline(itens)
            } else {
                estado = itens.isEmpty ? .vazio : .conteudo(itens)
            }
        }
    }

    private func conferirDesbloqueio(de item: ItemBloqueio) async {
        leitura += 1
        let desta = leitura
        let lida = try? await api.bloqueios()
        // Superada por uma atualização da pessoa: quem fala é a leitura mais nova, e esta não deixa recado.
        guard desta == leitura else { return }
        guard let lista = lida else {
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
            return
        }
        aviso = nil
        mostrar(lista, lidaEm: desta)
        if lista.contains(where: { $0.alvo == item.alvo }) {
            duvidaDesde = leitura
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
        } else {
            desbloqueado = item
        }
    }

    /// A lista que o servidor mandou. O que saiu dela sai também da sessão, que esconde vaga e perfil do bloqueado.
    private func mostrar(_ lista: [ItemBloqueio], lidaEm numero: Int) {
        // Só tira a dúvida a lista pedida depois dela.
        if let duvidaDesde, numero > duvidaDesde { self.duvidaDesde = nil }
        for saiu in itens where !lista.contains(where: { $0.alvo == saiu.alvo }) {
            bloqueiosDaSessao?.remover(saiu.alvo)
        }
        itens = lista
        estado = lista.isEmpty ? .vazio : .conteudo(lista)
        if let desbloqueado, lista.contains(where: { $0.alvo == desbloqueado.alvo }) {
            self.desbloqueado = nil
        }
    }

    /// O mesmo do primeiro bloqueio: `nil` é a confirmação de sempre; com a regra ligada, a folha.
    func folhaDeBloqueio(de item: ItemBloqueio) async -> LeituraDosTurnosDePe? {
        await lerRecursos()
        guard mostraRegraDoBloqueio else { return nil }
        return await LeituraDosTurnosDePe.ler(alvo: item.alvo, api: api)
    }

    public func bloquearDeNovo(_ item: ItemBloqueio, comAFrase: Bool = false) async {
        guard desbloqueandoID == nil, !bloqueandoDeNovo else { return }
        bloqueandoDeNovo = true
        mensagemErro = nil
        defer { bloqueandoDeNovo = false }
        do {
            _ = try await SessaoDaAcao.$esperada.withValue(api.sessaoDaAcao().sessao) {
                try await api.bloquear(item.alvo, regraDoBloqueio: comAFrase ? RegraDoBloqueio.versao : nil)
            }
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            mensagemErro = TextosDaSeguranca.semRede
            return
        } catch {
            mensagemErro = TextosDaSeguranca.erro
            return
        }
        bloqueiosDaSessao?.registrar(item.alvo)
        // B-022: o servidor tira o par bloqueado da equipe de confiança.
        cacheEquipe.limpar()
        desbloqueado = nil
        await carregar()
    }
}
