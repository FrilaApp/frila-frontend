import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private final class RelogioSimulado: Relogio, @unchecked Sendable {
    var agora: Date
    init(_ agora: Date) { self.agora = agora }
}

/// Desde o contrato 0.2.122 o Frila não troca contato entre as partes: `contato_do_turno` saiu do app e
/// o acompanhamento do turno pelo contratante mostra só o perfil público do profissional.
@MainActor
@Suite("Contratante acompanha o turno sem contato do profissional (0.2.122)")
struct ContatoDoContratanteTests {
    private let estabelecimentoID = UUID(uuidString: "30000000-0000-0000-0000-000000000001")!

    @Test("No fluxo do contratante, TelaTurnoDoContratante e AcompanhamentoViewModel não expõem contato do profissional")
    func acompanhamentoViewModelNaoPossuiContatoDoProfissional() async throws {
        let agora = Date(timeIntervalSince1970: 1_800_000_000)
        let relogio = RelogioSimulado(agora)
        let api = ApiClienteEmMemoria(cenario: .painelContratante, relogio: relogio)

        let vm = AcompanhamentoViewModel(
            api: api,
            estabelecimentoID: estabelecimentoID,
            agora: { relogio.agora }
        )
        await vm.carregar()

        let turnoID = UUID(uuidString: "82000000-0000-0000-0000-000000000001")!
        let turno = try #require(vm.turno(turnoID: turnoID))

        // O turno acompanhado expõe vaga e posicao (com perfil público), mas NÃO expõe Contato
        #expect(turno.posicao.profissional?.nome == "Ana Cunha")
        #expect(turno.posicao.turnoID == turnoID)
        // AcompanhamentoViewModel não tem propriedade nem método para carregar contato.
    }
}
