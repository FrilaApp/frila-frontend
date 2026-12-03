import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// #797: "Publicar para todos" não aparece quando a vaga direta já encerrou, e o `409 vaga_encerrada` ao publicar
/// vira o texto próprio, sem o botão. Paridade com o Android (#1106, `vagaJaEncerrada`). O relógio do ViewModel é
/// injetado: o "agora" de cada teste é fixo em relação ao início do turno.
@Suite("Publicar para todos com a vaga direta já encerrada (#797)")
@MainActor
struct PublicarParaTodosVagaEncerradaTests {
    private let profissionalID = UUID(uuidString: "80000000-0000-0000-0000-000000000001")!
    private let inicio = Date(timeIntervalSince1970: 1_900_000_000)

    private struct Montagem {
        let api: ApiClienteEmMemoria
        let vagaID: UUID
    }

    /// Uma vaga direta da casa do cenário com as chamadas dadas (estado e `respondidaEm`).
    private func montar(estadoDaVaga: EstadoVaga = .publicada,
                        chamadas: [(EstadoChamada, Date?)]) async throws -> Montagem {
        let api = ApiClienteEmMemoria(cenario: .chamadasEnviadas)
        // Casa, função e valor emprestados de uma chamada do cenário; a vaga e as chamadas do teste são novas.
        let base = try #require(try await api.minhasChamadas(estado: nil, cursor: nil, limite: nil).first)
        let vaga = Vaga(
            id: UUID(), estabelecimento: base.outraParte, funcao: base.funcao,
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600)),
            local: "Rua Sintética 1", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.79, longitude: -47.88), valor: Dinheiro(centavos: base.valorCentavos),
            posicoes: 1, posicoesAbertas: 1,
            inclusos: Inclusos(refeicao: false, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Responsável Sintético",
            modo: .urgencia, estado: estadoDaVaga, publicadoEm: inicio.addingTimeInterval(-48 * 3600),
            origem: .chamadaDireta
        )
        for (indice, (estado, respondidaEm)) in chamadas.enumerated() {
            let chamada = Chamada(
                id: UUID(), vagaID: vaga.id, profissionalID: profissionalID,
                estabelecimentoID: base.estabelecimentoID, estado: estado,
                expiraEm: inicio.addingTimeInterval(-6 * 3600), respondidaEm: respondidaEm,
                criadaEm: inicio.addingTimeInterval(-24 * 3600 + Double(indice))
            )
            await api.configurarChamadaSimulada(chamada, vaga: vaga)
        }
        return Montagem(api: api, vagaID: vaga.id)
    }

    private func modelo(_ montagem: Montagem, agora: Date) -> AcompanharChamadasViewModel {
        AcompanharChamadasViewModel(vagaID: montagem.vagaID, api: montagem.api, agora: { agora })
    }

    @Test("Turno já começou: sem botão, mesmo com todas as chamadas recusadas")
    func turnoJaComecou() async throws {
        let montagem = try await montar(chamadas: [(.recusada, inicio.addingTimeInterval(-10 * 3600))])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(60))
        await vm.carregar()

        #expect(vm.chamadas.count == 1)
        #expect(vm.vagaEncerrada)
        #expect(!vm.podePublicarParaTodos)
    }

    @Test("A última chamada a fechar expirou e nenhuma está aberta: sem botão")
    func ultimaExpirada() async throws {
        let montagem = try await montar(chamadas: [
            (.recusada, inicio.addingTimeInterval(-10 * 3600)),
            (.expirada, inicio.addingTimeInterval(-6 * 3600)),
        ])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(-3600))
        await vm.carregar()

        #expect(vm.chamadas.count == 2)
        #expect(vm.vagaEncerrada)
        #expect(!vm.podePublicarParaTodos)
    }

    @Test("A última chamada a fechar foi recusada ou cancelada: o botão fica",
          arguments: [EstadoChamada.recusada, .cancelada])
    func ultimaRecusadaOuCancelada(estado: EstadoChamada) async throws {
        let montagem = try await montar(chamadas: [
            (.expirada, inicio.addingTimeInterval(-10 * 3600)),
            (estado, inicio.addingTimeInterval(-6 * 3600)),
        ])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(-3600))
        await vm.carregar()

        #expect(vm.chamadas.count == 2)
        #expect(!vm.vagaEncerrada)
        #expect(vm.podePublicarParaTodos)
    }

    @Test("Sem respondida_em não dá para saber: o botão fica")
    func semRespondidaEm() async throws {
        let montagem = try await montar(chamadas: [(.expirada, nil)])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(-3600))
        await vm.carregar()

        #expect(vm.chamadas.count == 1)
        #expect(!vm.vagaEncerrada)
        #expect(vm.podePublicarParaTodos)
    }

    @Test("409 vaga_encerrada ao publicar: o botão some, o texto próprio aparece e a recarga não traz o botão de volta")
    func vagaEncerradaAoPublicar() async throws {
        // A lista não mostra o fechamento (chamada recusada, turno no futuro); só o servidor sabe.
        let montagem = try await montar(estadoDaVaga: .encerrada,
                                        chamadas: [(.recusada, inicio.addingTimeInterval(-10 * 3600))])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(-3600))
        await vm.carregar()
        #expect(vm.podePublicarParaTodos)

        await vm.publicarParaTodos()

        #expect(vm.erro == TextosChamadaDireta.vagaEncerradaAoPublicar)
        #expect(vm.vagaPublicadaNovaID == nil)
        #expect(vm.vagaEncerrada)
        #expect(!vm.podePublicarParaTodos)

        await vm.carregar()
        #expect(!vm.podePublicarParaTodos, "a recusa do servidor vale para as recargas seguintes")
    }

    @Test("Outro erro ao publicar: texto genérico e o botão segue")
    func outroErroAoPublicar() async throws {
        let montagem = try await montar(chamadas: [(.recusada, inicio.addingTimeInterval(-10 * 3600))])
        let vm = modelo(montagem, agora: inicio.addingTimeInterval(-3600))
        await vm.carregar()
        #expect(vm.podePublicarParaTodos)

        await montagem.api.definirRedeCaida(true)
        await vm.publicarParaTodos()

        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(vm.vagaPublicadaNovaID == nil)
        #expect(!vm.vagaEncerrada)
        #expect(vm.podePublicarParaTodos)
    }
}
