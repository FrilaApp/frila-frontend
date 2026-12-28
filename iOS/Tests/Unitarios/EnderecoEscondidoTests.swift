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
}
