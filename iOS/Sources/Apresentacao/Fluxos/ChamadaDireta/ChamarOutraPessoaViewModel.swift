import Foundation
import FrilaDominio
import Observation

/// "Chamar outra pessoa" para a vaga direta que ficou sem ninguém: a chamada entra na mesma vaga (`vaga_id`), com os
/// termos dela, e leva só quem é chamado.
@MainActor @Observable
final class ChamarOutraPessoaViewModel {
    enum Estado: Equatable { case carregando, conteudo([PerfilPublico]), erro }

    private(set) var estado: Estado = .carregando
    private(set) var enviando = false
    private(set) var enviada = false
    private(set) var erro: String?
    var pedeConfirmacaoDeRecorrencia = false

    private let vaga: VagaNoPainel
    private let estabelecimentoID: UUID
    private let api: any ApiCliente
    private let prazo: Duration
    /// A chamada pode ter saído sem a resposta chegar: o reenvio à mesma pessoa repete a chave.
    private var pedidos: [UUID: PedidoChamada] = [:]
    private var aConfirmar: UUID?

    init(vaga: VagaNoPainel, estabelecimentoID: UUID, api: any ApiCliente, prazo: Duration = .seconds(15)) {
        self.vaga = vaga
        self.estabelecimentoID = estabelecimentoID
        self.api = api
        self.prazo = prazo
    }

    func carregar() async {
        estado = .carregando
        let api = api
        let estabelecimentoID = estabelecimentoID
        do {
            let equipe = try await PrazoDaAbertura.esperar(prazo) {
                try await api.equipeDeConfianca(estabelecimentoID: estabelecimentoID)
            }
            let quemSaiu = Set(vaga.posicoes.filter { $0.estado == .cancelada }.compactMap(\.profissional?.id))
            estado = .conteudo(equipe.filter { !quemSaiu.contains($0.id) && fazOServico($0) })
        } catch {
            estado = .erro
        }
    }

    /// O painel e o perfil escrevem o mesmo serviço com caixa diferente ("garçom" e "Garçom").
    private func fazOServico(_ pessoa: PerfilPublico) -> Bool {
        pessoa.funcoes.isEmpty || pessoa.funcoes.contains {
            $0.compare(vaga.vaga.funcao, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
        }
    }

    func chamar(_ profissionalID: UUID) async {
        await enviar(pedidos[profissionalID] ?? PedidoChamada(
            profissionalID: profissionalID, vagaID: vaga.vaga.id, estabelecimentoID: estabelecimentoID, chave: UUID()))
    }

    /// O aviso J7 foi lido: repete o pedido que o servidor segurou.
    func confirmarRecorrencia() async {
        guard let aConfirmar, let pedido = pedidos[aConfirmar] else { return }
        await enviar(pedido.confirmando(true))
    }

    private func enviar(_ pedido: PedidoChamada) async {
        guard !enviando, !enviada else { return }
        enviando = true
        erro = nil
        defer { enviando = false }
        pedidos[pedido.profissionalID] = pedido
        let api = api
        do {
            _ = try await PrazoDaAbertura.esperar(prazo) { try await api.chamarProfissional(pedido) }
            enviada = true
        } catch let recusa as ErroDaApi where recusa.codigo == .recorrenciaNaoConfirmada {
            aConfirmar = pedido.profissionalID
            pedeConfirmacaoDeRecorrencia = true
        } catch {
            if !ChamadaDiretaViewModel.resultadoIncerto(error) { pedidos[pedido.profissionalID] = nil }
            erro = ChamadaDiretaViewModel.mensagem(error)
        }
    }
}
