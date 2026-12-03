import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// "Publicar para todos" guarda a chave: resposta perdida + novo toque reenvia a MESMA chave (o servidor devolve a
/// mesma vaga, nunca uma segunda); só uma recusa definitiva solta a chave. Paridade com o Android
/// (`chaveDaPublicacao`).
@Suite("Publicar para todos com chave estável")
@MainActor
struct PublicarParaTodosChaveEstavelTests {
    /// A vaga direta do cenário `.chamadasEnviadas` com a chamada recusada: o botão aparece.
    private let vagaComChamadaRecusada = UUID(uuidString: "c1000000-0000-0000-0000-000000000003")!

    /// Anota a chave de cada `publicarAPartirDaChamada` e devolve, em ordem, os erros dados; sem erro na fila, segue
    /// para o dublê em memória.
    private final class ApiQueAnotaAChave: ApiClienteEncaminhador, @unchecked Sendable {
        private let trava = NSLock()
        private var erros: [ErroDaApi]
        private var _chaves: [UUID] = []
        var chaves: [UUID] { trava.withLock { _chaves } }

        init(erros: [ErroDaApi]) {
            self.erros = erros
            super.init(base: ApiClienteEmMemoria(cenario: .chamadasEnviadas))
        }

        override func publicarAPartirDaChamada(vagaID: UUID, chave: UUID, modo: ModoPreenchimento?) async throws -> VagaPublicada {
            let erro: ErroDaApi? = trava.withLock {
                _chaves.append(chave)
                return erros.isEmpty ? nil : erros.removeFirst()
            }
            if let erro { throw erro }
            return try await super.publicarAPartirDaChamada(vagaID: vagaID, chave: chave, modo: modo)
        }
    }

    @Test("Resultado incerto: o segundo toque leva a mesma chave e abre uma vaga só",
          arguments: [CodigoErroAPI.semRede, .respostaInvalida, .desconhecido])
    func incertoMantemAChave(codigo: CodigoErroAPI) async throws {
        let api = ApiQueAnotaAChave(erros: [ErroDaApi(codigo: codigo)])
        let vm = AcompanharChamadasViewModel(vagaID: vagaComChamadaRecusada, api: api)
        await vm.carregar()
        #expect(vm.podePublicarParaTodos)

        await vm.publicarParaTodos()
        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(vm.podePublicarParaTodos)

        await vm.publicarParaTodos()
        #expect(vm.vagaPublicadaNovaID != nil)
        let chaves = api.chaves
        #expect(chaves.count == 2)
        #expect(Set(chaves).count == 1, "o reenvio depois da resposta perdida repete a chave")
    }

    @Test("Recusa definitiva: o segundo toque leva chave nova")
    func definitivoSoltaAChave() async throws {
        let api = ApiQueAnotaAChave(erros: [ErroDaApi(codigo: .semPermissao)])
        let vm = AcompanharChamadasViewModel(vagaID: vagaComChamadaRecusada, api: api)
        await vm.carregar()
        #expect(vm.podePublicarParaTodos)

        await vm.publicarParaTodos()
        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(vm.podePublicarParaTodos)

        await vm.publicarParaTodos()
        #expect(vm.vagaPublicadaNovaID != nil)
        let chaves = api.chaves
        #expect(chaves.count == 2)
        #expect(Set(chaves).count == 2, "depois da recusa do servidor a tentativa nasce com chave nova")
    }
}
