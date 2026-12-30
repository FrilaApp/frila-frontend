import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
@testable import FrilaDominio
import Testing

/// Contrato 0.2.163: `checkin_confirmado_por` no turno e na posição do painel.
@Suite("Quem confirmou a presença")
struct QuemConfirmouPresencaTests {
    private static let respostas: [(valor: String?, esperado: QuemConfirmouPresenca?)] = [
        ("estabelecimento", .estabelecimento), ("equipe_frila", .equipeFrila), ("valor_novo", nil), (nil, nil),
    ]

    /// A fixture com o check-in feito no primeiro item e o campo com o valor dado; `nil` deixa o campo de fora.
    private func comCheckin(_ nome: String, caminho: (inout [String: Any], String?) throws -> Void, por: String?) throws -> Data {
        let raiz = try JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome))
        var envelope: [String: Any] = ["raiz": raiz]
        try caminho(&envelope, por)
        return try JSONSerialization.data(withJSONObject: try #require(envelope["raiz"]))
    }

    private func preencher(_ item: inout [String: Any], por: String?) {
        item["checkin_em"] = "2026-10-09T19:40:12Z"
        item["checkin_tipo"] = "manual"
        item["checkin_confirmado_em"] = "2026-10-09T19:50:00Z"
        item["checkin_confirmado_por"] = por
    }

    @Test("O turno lê quem confirmou, e valor desconhecido ou ausente não derruba a lista", arguments: respostas)
    func turno(resposta: (valor: String?, esperado: QuemConfirmouPresenca?)) throws {
        let dados = try comCheckin("turnos", caminho: { envelope, por in
            var lista = try #require(envelope["raiz"] as? [[String: Any]])
            preencher(&lista[0], por: por)
            envelope["raiz"] = lista
        }, por: resposta.valor)
        let turnos = try ContratoAPI.decodificador().decode([ContratoAPI.TurnoDTO].self, from: dados).map { try $0.dominio() }
        #expect(turnos.first?.checkin?.confirmadaPor == resposta.esperado)
        #expect(turnos.first?.checkin?.confirmadaEm != nil)
    }

    @Test("A posição do painel lê quem confirmou", arguments: respostas)
    func painel(resposta: (valor: String?, esperado: QuemConfirmouPresenca?)) throws {
        let dados = try comCheckin("painel-com-presenca", caminho: { envelope, por in
            var painel = try #require(envelope["raiz"] as? [String: Any])
            var vagas = try #require(painel["vagas"] as? [[String: Any]])
            var posicoes = try #require(vagas[0]["posicoes"] as? [[String: Any]])
            preencher(&posicoes[0], por: por)
            vagas[0]["posicoes"] = posicoes
            painel["vagas"] = vagas
            envelope["raiz"] = painel
        }, por: resposta.valor)
        let painel = try ContratoAPI.decodificador().decode(ContratoAPI.PainelDTO.self, from: dados).dominio()
        #expect(painel.vagas.first?.posicoes.first?.checkinConfirmadoPor == resposta.esperado)
    }

    @Test("Aparelho por confirmar só vira nao_autenticado quando a resposta traz o status; por RPC o evento fica guardado")
    func codigosNovos() {
        func resposta(_ status: Int, _ codigo: String) -> ErroDaApi {
            DecodificadorErroAPI.mapear(statusCode: status, dados: Data(#"{"code":"\#(codigo)","message":"x"}"#.utf8))
        }
        let aparelho = resposta(401, "dispositivo_nao_verificado")
        #expect(aparelho.codigo == .naoAutenticado)
        #expect(aparelho.codigoOriginal == "dispositivo_nao_verificado")

        let porRpc = DecodificadorErroAPI.mapear(codigo: "dispositivo_nao_verificado", detalhes: nil)
        #expect(porRpc.codigo == .dispositivoNaoVerificado)
        #expect(RegistradorDeTelemetria.deveGuardar(depoisDe: porRpc))
        #expect(MensagemDoErroAPI.texto(resposta(403, "senha_pendente"))
                == MensagemDoErroAPI.texto(ErroDaApi(codigo: .desconhecido)))
    }

    @Test("A confirmação da equipe nunca é atribuída à casa, e o resto fica na frase neutra")
    func frases() {
        let daEquipe = "Presença confirmada pela equipe do Frila."
        #expect(TextosDoAcompanhamento.linhaDaConfirmacao(hora: "19:50", por: .equipeFrila) == daEquipe)
        #expect(TextosDoAcompanhamento.linhaDaConfirmacao(hora: nil, por: .equipeFrila) == daEquipe)
        #expect(TextosDoAcompanhamento.linhaDaConfirmacao(hora: "19:50", por: .estabelecimento) == "Check-in confirmado às 19:50.")
        #expect(TextosDoAcompanhamento.linhaDaConfirmacao(hora: "19:50", por: nil) == "Check-in confirmado às 19:50.")
        #expect(TextosDoAcompanhamento.linhaDaConfirmacao(hora: nil, por: nil) == nil)

        func checkin(_ por: QuemConfirmouPresenca?) -> Presenca {
            Presenca(instante: Date(), tipo: .manual, distanciaMetros: nil, confirmadaEm: Date(), confirmadaPor: por)
        }
        #expect(RegrasDeTelaDaPresenca.quemConfirmou(checkin(.equipeFrila)) == daEquipe)
        #expect(RegrasDeTelaDaPresenca.quemConfirmou(checkin(.estabelecimento)) == nil)
        #expect(RegrasDeTelaDaPresenca.quemConfirmou(checkin(nil)) == nil)
        #expect(RegrasDeTelaDaPresenca.quemConfirmou(nil) == nil)
    }
}
