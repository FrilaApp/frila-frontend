@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// D27: quando uma conta é excluída, o servidor troca o endereço e quem recebe por uma marca. A tela diz isso em palavras.
@Suite("Endereço e nome removidos por exclusão de conta")
@MainActor
struct DadoRemovidoTests {
    private let marca = "[removido por exclusão de conta]"

    @Test("Só a marca exata vira frase; o resto passa como veio")
    func comparacaoExata() {
        #expect(DadoRemovido.endereco(marca) == "Endereço removido, por exclusão de conta")
        #expect(DadoRemovido.endereco(" \(marca)\n") == "Endereço removido, por exclusão de conta")
        #expect(DadoRemovido.nome(marca) == "Nome removido, por exclusão de conta")
        #expect(DadoRemovido.semMarca(marca) == nil)
        #expect(DadoRemovido.semMarca(nil) == nil)
        for texto in ["CLS 405, Asa Sul", "Rua [removido por exclusão de conta] 10", "", "removido por exclusão de conta"] {
            #expect(DadoRemovido.endereco(texto) == texto)
            #expect(DadoRemovido.nome(texto) == texto)
            #expect(DadoRemovido.semMarca(texto) == texto)
        }
    }

    private func turno(local: String) throws -> Turno {
        let inicio = Date.now.addingTimeInterval(3600)
        let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: local, regiaoAdministrativa: "Plano Piloto",
                              periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(3600)), valor: Dinheiro(centavos: 15000))
        let reputacao = Reputacao(positivas: 10, total: 10, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
        return Turno(id: UUID(), posicaoID: UUID(), vaga: vaga,
                     contraparte: PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar da Quadra", reputacao: reputacao),
                     contatoVisivelAte: inicio, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false, contato: nil)
    }

    @Test("O turno sem endereço não oferece mapa, e o pedido de ajuda leva a frase")
    func turnoSemEndereco() throws {
        let removido = try turno(local: marca)
        let api = ApiClienteEmMemoria()
        #expect(MeuTurnoViewModel(turno: removido, api: api).urlMapas == nil)
        #expect(ContextoSuporteTurno(turno: removido).endereco == "Endereço removido, por exclusão de conta")
        let normal = try turno(local: "CLS 405")
        #expect(MeuTurnoViewModel(turno: normal, api: api).urlMapas != nil)
        #expect(ContextoSuporteTurno(turno: normal).endereco == "CLS 405")
    }
}
