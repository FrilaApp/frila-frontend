@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// Casa sem CNPJ, para quem ainda não tem o turno confirmado (contrato 0.2.131).
@MainActor
@Suite("Endereço escondido até a confirmação")
struct EnderecoEscondidoTests {
    /// A primeira vaga do exemplo do contrato, com o campo que o teste mandar.
    private func vaga(enderecoLiberado: Bool?) throws -> VagaNaLista {
        var lista = try #require(try JSONSerialization.jsonObject(with: FixturesDoContrato.dados("vagas-abertas")) as? [[String: Any]])
        if let enderecoLiberado { lista[0]["endereco_liberado"] = enderecoLiberado }
        lista[0]["distancia_km"] = 10
        let dados = try JSONSerialization.data(withJSONObject: lista)
        let lidas = try ContratoAPI.decodificador().decode([ContratoAPI.VagaNaListaDTO].self, from: dados)
        return try #require(lidas.first).dominio()
    }

    @Test("Só `false` esconde; ausente vale liberado", arguments: [(Bool?.none, false), (true, false), (false, true)])
    func leOCampo(liberado: Bool?, escondido: Bool) throws {
        #expect(try vaga(enderecoLiberado: liberado).enderecoEscondido == escondido)
    }

    @Test("Com o endereço escondido o cartão diz que a distância é até o centro da região")
    func cartaoDizOCentroDaRegiao() throws {
        let escondido = CartaoVaga(try vaga(enderecoLiberado: false)).rotuloDeAcessibilidade
        #expect(escondido.contains("até 10 km do centro da região"))
        #expect(!CartaoVaga(try vaga(enderecoLiberado: true)).rotuloDeAcessibilidade.contains("centro da região"))
    }

    private func turno(estado: EstadoPosicao?, local: String) throws -> Turno {
        let inicio = Date(timeIntervalSince1970: 1_800_000_000)
        let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: local, regiaoAdministrativa: "Plano Piloto",
                              periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(3600)),
                              valor: Dinheiro(centavos: 15_000))
        let reputacao = Reputacao(positivas: 1, total: 1, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
        return Turno(id: UUID(), posicaoID: UUID(), vaga: vaga,
                     contraparte: PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar", reputacao: reputacao),
                     contatoVisivelAte: inicio, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false,
                     estado: estado)
    }

    @Test("Turno cancelado não tem rota, com o endereço ou com o texto no lugar dele; confirmado e cumprido têm",
          arguments: [(EstadoPosicao.cancelada, false), (.confirmada, true), (.cumprida, true)],
          ["CLS 405, Asa Sul", "Endereço após a confirmação"])
    func rotaSoForaDoCancelado(caso: (EstadoPosicao, Bool), local: String) throws {
        let vm = MeuTurnoViewModel(turno: try turno(estado: caso.0, local: local), api: ApiClienteEmMemoria())
        #expect((vm.urlMapas != nil) == caso.1)
    }
}
