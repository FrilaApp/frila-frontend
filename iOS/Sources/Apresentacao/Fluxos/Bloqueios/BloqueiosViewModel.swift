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

    private let api: any ApiCliente
    private let bloqueiosDaSessao: BloqueiosDaSessao?
    private let cacheEquipe: CacheEquipeDeConfianca
    /// Só a leitura mais nova vale: uma resposta atrasada não traz de volta o que já saiu.
    private var leitura = 0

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
            mostrar(resultado)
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
            _ = try await api.desbloquear(item.alvo)
        } catch let erro as ErroDaApi where erro.nadaFoiEnviado {
            mensagemErro = TextosBloqueios.bloqueioContinua
            return
        } catch {
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
            return
        }
        bloqueiosDaSessao?.remover(item.alvo)
        // Desbloquear um estabelecimento pode soltar outros: quem diz o que sobrou é o servidor.
        if item.alvo.tipo == .estabelecimento {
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
        guard let lista = try? await api.bloqueios() else {
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
            return
        }
        if desta == leitura {
            aviso = nil
            mostrar(lista)
        }
        if lista.contains(where: { $0.alvo == item.alvo }) {
            mensagemErro = TextosBloqueios.desbloqueioNaoConfirmado
        } else {
            desbloqueado = item
        }
    }

    /// A lista que o servidor mandou. O que saiu dela sai também da sessão, que esconde vaga e perfil do bloqueado.
    private func mostrar(_ lista: [ItemBloqueio]) {
        for saiu in itens where !lista.contains(where: { $0.alvo == saiu.alvo }) {
            bloqueiosDaSessao?.remover(saiu.alvo)
        }
        itens = lista
        estado = lista.isEmpty ? .vazio : .conteudo(lista)
        if let desbloqueado, lista.contains(where: { $0.alvo == desbloqueado.alvo }) {
            self.desbloqueado = nil
        }
    }

    public func bloquearDeNovo(_ item: ItemBloqueio) async {
        guard desbloqueandoID == nil, !bloqueandoDeNovo else { return }
        bloqueandoDeNovo = true
        mensagemErro = nil
        defer { bloqueandoDeNovo = false }
        do {
            _ = try await api.bloquear(item.alvo)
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
