import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
@testable import FrilaDominio
import Testing

/// Contrato 0.2.163: `checkin_confirmado_por` no turno e na posição do painel.
@Suite("Quem confirmou a presença")
struct QuemConfirmouPresencaTests {
    /// O campo como chega na resposta: de fora, `null` escrito ou um texto.
    enum CampoNaResposta: Sendable { case ausente, nulo, texto(String) }

    private static let respostas: [(campo: CampoNaResposta, esperado: QuemConfirmouPresenca?)] = [
        (.texto("estabelecimento"), .estabelecimento), (.texto("equipe_frila"), .equipeFrila),
        (.texto("valor_novo"), nil), (.nulo, nil), (.ausente, nil),
    ]

    /// A fixture com o check-in feito no primeiro item e o campo como foi pedido.
    private func comCheckin(_ nome: String, caminho: (inout [String: Any], CampoNaResposta) throws -> Void,
                            por: CampoNaResposta) throws -> Data {
        let raiz = try JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome))
        var envelope: [String: Any] = ["raiz": raiz]
        try caminho(&envelope, por)
        return try JSONSerialization.data(withJSONObject: try #require(envelope["raiz"]))
    }

    private func preencher(_ item: inout [String: Any], por: CampoNaResposta) {
        item["checkin_em"] = "2026-10-09T19:40:12Z"
        item["checkin_tipo"] = "manual"
        item["checkin_confirmado_em"] = "2026-10-09T19:50:00Z"
        switch por {
        case .ausente: item["checkin_confirmado_por"] = nil
        case .nulo: item["checkin_confirmado_por"] = NSNull()
        case .texto(let valor): item["checkin_confirmado_por"] = valor
        }
    }

    @Test("O turno lê quem confirmou, e valor desconhecido ou ausente não derruba a lista", arguments: respostas)
    func turno(resposta: (campo: CampoNaResposta, esperado: QuemConfirmouPresenca?)) throws {
        let dados = try comCheckin("turnos", caminho: { envelope, por in
            var lista = try #require(envelope["raiz"] as? [[String: Any]])
            preencher(&lista[0], por: por)
            envelope["raiz"] = lista
        }, por: resposta.campo)
        let turnos = try ContratoAPI.decodificador().decode([ContratoAPI.TurnoDTO].self, from: dados).map { try $0.dominio() }
        #expect(turnos.first?.checkin?.confirmadaPor == resposta.esperado)
        #expect(turnos.first?.checkin?.confirmadaEm != nil)
    }

    @Test("A posição do painel lê quem confirmou", arguments: respostas)
    func painel(resposta: (campo: CampoNaResposta, esperado: QuemConfirmouPresenca?)) throws {
        let dados = try comCheckin("painel-com-presenca", caminho: { envelope, por in
            var painel = try #require(envelope["raiz"] as? [String: Any])
            var vagas = try #require(painel["vagas"] as? [[String: Any]])
            var posicoes = try #require(vagas[0]["posicoes"] as? [[String: Any]])
            preencher(&posicoes[0], por: por)
            vagas[0]["posicoes"] = posicoes
            painel["vagas"] = vagas
            envelope["raiz"] = painel
        }, por: resposta.campo)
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
