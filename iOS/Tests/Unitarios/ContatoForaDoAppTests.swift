@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// Contato fora do app, Fase 2 (contrato 0.2.122): `candidatar` e `escolher_candidato` mandam
/// `contato: null`, `Turno.contato_visivel_ate` vem `null` e `contato_do_turno` recusa com
/// `410 contato_descontinuado`. Até o servidor mudar, ele ainda pode mandar o contato e o prazo como na
/// 0.2.121: nos dois casos a candidatura, a confirmação e o resumo do turno decodificam, e o app não
/// leva o contato para dentro do modelo.
@Suite("Contato fora do app: tolerância dos DTOs")
struct ContatoForaDoAppTests {
    /// O contato como o servidor anterior à Fase 2 ainda manda, com um link que não é do WhatsApp.
    private static func contatoDoServidorAntigo() -> [String: Any] { [
        "nome": "Bar do Zé", "telefone": "+5561999990000",
        "whatsapp_url": "javascript:alert(1)", "visivel_ate": "2026-09-27T06:00:00Z",
    ] }

    /// A fixture do contrato como dicionário, para tirar ou trocar um campo antes de decodificar.
    private static func variacao(_ nome: String, _ ajuste: (inout [String: Any]) -> Void) throws -> Data {
        var objeto = try #require(JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome)) as? [String: Any])
        ajuste(&objeto)
        return try JSONSerialization.data(withJSONObject: objeto)
    }

    private static func primeiroTurno(_ ajuste: (inout [String: Any]) -> Void) throws -> Data {
        var lista = try #require(JSONSerialization.jsonObject(with: FixturesDoContrato.dados("turnos")) as? [[String: Any]])
        ajuste(&lista[0])
        return try JSONSerialization.data(withJSONObject: [lista[0]])
    }

    private static func ajustarContato(_ caso: String, em objeto: inout [String: Any]) {
        switch caso {
        case "sem contato": objeto.removeValue(forKey: "contato")
        case "servidor anterior à Fase 2": objeto["contato"] = contatoDoServidorAntigo()
        case "contato malformado": objeto["contato"] = ["nome": 7, "whatsapp_url": "não é url"]
        default: break // "contato nulo": a fixture do 0.2.122 já vem assim.
        }
    }

    private static let casosDoContato = ["contato nulo", "sem contato", "servidor anterior à Fase 2", "contato malformado"]

    // MARK: candidatar

    @Test("A fixture de candidatar do 0.2.122 traz contato nulo")
    func fixtureDeCandidatarSemContato() throws {
        let objeto = try #require(JSONSerialization.jsonObject(with: FixturesDoContrato.dados("candidatura-urgencia")) as? [String: Any])
        #expect(objeto["contato"] is NSNull)
    }

    @Test("candidatar confirma com o contato nulo, ausente, ainda preenchido ou malformado", arguments: casosDoContato)
    func candidatar(caso: String) throws {
        let dados = try Self.variacao("candidatura-urgencia") { Self.ajustarContato(caso, em: &$0) }
        let resultado = try ContratoAPI.decodificador().decode(ContratoAPI.CandidaturaDTO.self, from: dados).dominio()
        #expect(resultado.estado == .confirmada)
        #expect(resultado.turnoID == UUID(uuidString: "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d"))
        #expect(resultado.posicaoID != nil)
    }

    @Test("candidatar em vaga de seleção (pendente) segue sem turno nem contato")
    func candidatarPendente() throws {
        let resultado = try ContratoAPI.decodificador().decode(
            ContratoAPI.CandidaturaDTO.self, from: FixturesDoContrato.dados("candidatura-selecao")
        ).dominio()
        #expect(resultado.estado == .pendente)
        #expect(resultado.turnoID == nil)
    }

    // MARK: escolher_candidato

    @Test("escolher_candidato confirma com o contato nulo, ausente, ainda preenchido ou malformado", arguments: casosDoContato)
    func escolherCandidato(caso: String) throws {
        let dados = try Self.variacao("resultado-confirmacao") { Self.ajustarContato(caso, em: &$0) }
        let confirmacao = try ContratoAPI.decodificador().decode(ContratoAPI.ResultadoConfirmacaoDTO.self, from: dados).dominio()
        #expect(confirmacao.turnoID == UUID(uuidString: "60000000-0000-0000-0000-000000000002"))
        #expect(confirmacao.posicaoID == UUID(uuidString: "50000000-0000-0000-0000-000000000002"))
    }

    // MARK: resumo do turno (meus_turnos)

    @Test("meus_turnos do 0.2.122 traz contato_visivel_ate nulo: o turno segue, sem prazo e sem contato")
    func turnoDaFixtureSemPrazo() throws {
        let turno = try #require(try FixturesDoContrato.carregar("turnos", como: [ContratoAPI.TurnoDTO].self).first).dominio()
        #expect(turno.contatoVisivelAte == nil)
        #expect(turno.contato == nil)
        #expect(turno.vaga.funcao == "Garçom")
        #expect(turno.checkin != nil)
    }

    @Test("O turno decodifica sem contato_visivel_ate, com uma data do servidor anterior e com valor ilegível")
    func turnoComPrazoAusenteAntigoOuIlegivel() throws {
        for ajuste: (inout [String: Any]) -> Void in [
            { $0.removeValue(forKey: "contato_visivel_ate") },
            { $0["contato_visivel_ate"] = "2026-10-17T01:00:00Z" },
            { $0["contato_visivel_ate"] = "não é data" },
        ] {
            let dados = try Self.primeiroTurno(ajuste)
            let turno = try #require(try ContratoAPI.decodificador().decode([ContratoAPI.TurnoDTO].self, from: dados).first).dominio()
            #expect(turno.vaga.funcao == "Garçom")
            #expect(turno.contato == nil)
            #expect(turno.checkin != nil)
        }
    }

    // MARK: contato_do_turno

    @Test("410 contato_descontinuado vira o código próprio, e não desconhecido")
    func contatoDescontinuado() throws {
        let corpo = Data(#"{"code":"contato_descontinuado","message":"contato_descontinuado","details":null,"hint":null}"#.utf8)
        let erro = DecodificadorErroAPI.mapear(statusCode: 410, dados: corpo)
        #expect(erro.codigo == .contatoDescontinuado)
        #expect(erro.codigoOriginal == "contato_descontinuado")
    }

    // MARK: o app, de ponta a ponta

    @Test("No dublê, candidatar em urgência e ser escolhido dão turno sem contato e sem prazo")
    func dubleSemContato() async throws {
        let urgencia = ApiClienteEmMemoria()
        let naLista = try #require(try await urgencia.vagasAbertas().first)
        let candidatura = try await urgencia.candidatar(vagaID: naLista.id)
        let turnoID = try #require(candidatura.turnoID)
        let turno = try #require(try await urgencia.meusTurnos().first { $0.id == turnoID })
        #expect(turno.contato == nil)
        #expect(turno.contatoVisivelAte == nil)

        let escolhida = ApiClienteEmMemoria(cenario: .candidaturaEscolhida)
        let turnos = try await escolhida.meusTurnos()
        #expect(!turnos.isEmpty)
        #expect(turnos.allSatisfy { $0.contato == nil && $0.contatoVisivelAte == nil })
    }

    @Test("Candidatar e confirmar seguem funcionando: o view model recebe o turno e nada de contato")
    @MainActor
    func viewModelConfirma() async throws {
        let api = ApiClienteEmMemoria()
        let naLista = try #require(try await api.vagasAbertas().first)
        let vaga = try await api.detalheDaVaga(id: naLista.id)
        let turnoID = UUID()
        let vm = CandidaturaViewModel(
            vaga: vaga,
            candidatar: { _ in ResultadoCandidatura(estado: .confirmada, candidaturaID: UUID(), posicaoID: UUID(), turnoID: turnoID) }
        )
        await vm.candidatar()
        #expect(vm.estado == .concluida(.confirmada(turnoID: turnoID)))
    }
}
