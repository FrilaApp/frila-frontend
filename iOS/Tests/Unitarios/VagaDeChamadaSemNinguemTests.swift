import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// D30: quem aceitou a chamada saiu. A posição reabre sem ser oferecida a ninguém (RN12), e a casa precisa das duas saídas.
@Suite("Vaga de chamada direta sem ninguém")
@MainActor
struct VagaDeChamadaSemNinguemTests {
    private let vagaID = UUID(uuidString: "c1000000-0000-0000-0000-000000000006")!

    /// Anota os pedidos de chamada e devolve, em ordem, os erros dados.
    private final class ApiQueAnota: ApiClienteEncaminhador, @unchecked Sendable {
        private let trava = NSLock()
        private var erros: [ErroDaApi]
        private var _pedidos: [PedidoChamada] = []
        var pedidos: [PedidoChamada] { trava.withLock { _pedidos } }

        init(base: ApiClienteEmMemoria, erros: [ErroDaApi] = []) {
            self.erros = erros
            super.init(base: base)
        }

        override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
            let erro: ErroDaApi? = trava.withLock {
                _pedidos.append(pedido)
                return erros.isEmpty ? nil : erros.removeFirst()
            }
            if let erro { throw erro }
            return try await super.chamarProfissional(pedido)
        }
    }

    private func casaEVaga(_ api: any ApiCliente) async throws -> (UUID, VagaNoPainel) {
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let periodo = try Periodo(inicio: Date.now.addingTimeInterval(-86_400), fim: Date.now.addingTimeInterval(30 * 86_400))
        let painel = try await api.painelEstabelecimento(id: casa.id, periodo: periodo)
        return (casa.id, try #require(painel.vagas.first { $0.vaga.id == vagaID }))
    }

    /// A mesma vaga com outra causa e outro horário.
    private func vaga(_ vaga: VagaNoPainel, causa: CausaDoCancelamento, inicioEm: TimeInterval) throws -> VagaNoPainel {
        let inicio = Date.now.addingTimeInterval(inicioEm)
        let resumo = VagaResumo(id: vaga.vaga.id, funcao: vaga.vaga.funcao, local: vaga.vaga.local,
                                regiaoAdministrativa: vaga.vaga.regiaoAdministrativa,
                                periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(6 * 3600)),
                                valor: vaga.vaga.valor, origem: .chamadaDireta)
        let caiu = PosicaoNoPainel(id: UUID(), estado: .cancelada, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false,
                                   cancelamento: CancelamentoDaPosicao(causa: causa, falta: false, motivo: nil, canceladaEm: .now))
        let aberta = PosicaoNoPainel(id: UUID(), estado: .aberta, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false)
        return VagaNoPainel(vaga: resumo, modo: .urgencia, estado: .publicada, alertaVagaVazia: false, candidatosPendentes: 0,
                            posicoes: [caiu, aberta])
    }

    @Test("Com quem aceitou fora, a casa pode publicar para todos e chamar outra pessoa")
    func asDuasSaidas() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu)
        let (casa, vaga) = try await casaEVaga(api)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa, api: api)
        #expect(!vm.podePublicarParaTodos, "antes de ler as chamadas, pode haver uma aberta")
        await vm.carregar()
        #expect(vm.quemAceitouSaiu)
        #expect(vm.podePublicarParaTodos)
        #expect(vm.podeChamarOutraPessoa)

        await vm.publicarParaTodos()
        #expect(vm.vagaPublicadaNovaID != nil)
        #expect(!vm.podePublicarParaTodos)
    }

    @Test("Chamada aceita com a pessoa ainda na vaga não abre as saídas")
    func aceitaDeVerdade() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, api: api)
        await vm.carregar()
        #expect(vm.temChamadaAceita)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
    }

    @Test("A chamada nova vai pelo id da vaga, sem os termos, e a vaga passa a esperar a resposta")
    func chamaOutraPessoa() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu))
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        await outra.carregar()
        guard case let .conteudo(equipe) = outra.estado, let pessoa = equipe.first else {
            Issue.record("a equipe de confiança tem alguém para chamar")
            return
        }
        await outra.chamar(pessoa.id)
        #expect(outra.enviada)
        let pedido = try #require(api.pedidos.first)
        #expect(pedido.vagaID == vagaID)
        #expect(pedido.trabalho == nil)

        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa, api: api)
        await vm.chamadaEnviada()
        #expect(vm.temChamadaAberta)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
        #expect(TextosMinhasVagas.estadoDoDetalhe(vaga, esperandoResposta: true).0 == "Aguardando resposta")
    }

    @Test("Resposta perdida repete a chave; recusa definitiva solta")
    func chaveDaChamada() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu),
                              erros: [ErroDaApi(codigo: .semRede), ErroDaApi(codigo: .limiteDeChamadas), ErroDaApi(codigo: .limiteDeChamadas)])
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        let pessoa = UUID()
        for _ in 0..<3 { await outra.chamar(pessoa) }
        let chaves = api.pedidos.map(\.chave)
        #expect(chaves[0] == chaves[1])
        #expect(chaves[1] != chaves[2])
        #expect(outra.erro == TextosChamadaDireta.limite)
        #expect(!outra.enviada)
    }

    @Test("A terceira chamada em sete dias só sai depois do aviso lido, com a mesma chave")
    func recorrencia() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu), erros: [ErroDaApi(codigo: .recorrenciaNaoConfirmada)])
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        await outra.carregar()
        guard case let .conteudo(equipe) = outra.estado, let pessoa = equipe.first else {
            Issue.record("a equipe de confiança tem alguém para chamar")
            return
        }
        await outra.chamar(pessoa.id)
        #expect(outra.pedeConfirmacaoDeRecorrencia)
        #expect(!outra.enviada)
        await outra.confirmarRecorrencia()
        #expect(outra.enviada)
        #expect(api.pedidos.map(\.confirmoRecorrencia) == [false, true])
        #expect(Set(api.pedidos.map(\.chave)).count == 1)
    }

    @Test("O prazo de cada saída segue o servidor", arguments: [
        (CausaDoCancelamento.profissional, 30 * 3600.0, true, true),
        (.estabelecimento, 30 * 3600.0, true, true),
        (.profissional, 3600.0, true, false),
        (.profissional, -3600.0, false, false),
        (.reaberturaPorAtraso, -3600.0, true, false),
        (.reaberturaPorAtraso, -5.5 * 3600, false, false),
    ])
    func prazos(causa: CausaDoCancelamento, inicioEm: TimeInterval, publica: Bool, chama: Bool) async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu)
        let (casa, original) = try await casaEVaga(api)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: try vaga(original, causa: causa, inicioEm: inicioEm),
                                             estabelecimentoID: casa, api: api)
        await vm.carregar()
        #expect(vm.podePublicarParaTodos == publica)
        #expect(vm.podeChamarOutraPessoa == chama)
    }
}
