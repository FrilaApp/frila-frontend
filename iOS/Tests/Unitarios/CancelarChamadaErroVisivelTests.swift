import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// A recusa do "Cancelar chamada" fica na tela depois da recarga da lista (o `carregar()` zerava o `erro` logo depois
/// de gravado), com o texto do catálogo.
@Suite("Cancelar chamada com a recusa visível")
@MainActor
struct CancelarChamadaErroVisivelTests {
    /// A vaga direta do cenário `.chamadasEnviadas` com a chamada já recusada pelo profissional.
    private let vagaComChamadaRecusada = UUID(uuidString: "c1000000-0000-0000-0000-000000000003")!

    @Test("Chamada já respondida: o texto próprio continua visível depois da recarga")
    func chamadaJaRespondida() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasEnviadas)
        let vm = AcompanharChamadasViewModel(vagaID: vagaComChamadaRecusada, api: api)
        await vm.carregar()
        #expect(vm.chamadas.count == 1)
        let chamada = try #require(vm.chamadas.first)
        #expect(chamada.estado == .recusada)

        await vm.cancelar(chamadaID: chamada.id)

        #expect(vm.erro == TextosChamadaDireta.chamadaJaRespondida)
        #expect(vm.sucessoMensagem == nil)
        #expect(vm.chamadas.first?.estado == .recusada, "a lista foi relida")
    }

    @Test("Outra recusa do servidor: o texto genérico continua visível depois da recarga")
    func outraRecusa() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadasEnviadas)
        let vm = AcompanharChamadasViewModel(vagaID: vagaComChamadaRecusada, api: api)
        await vm.carregar()

        await vm.cancelar(chamadaID: UUID())

        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(vm.chamadas.count == 1, "a lista foi relida")
    }
}
