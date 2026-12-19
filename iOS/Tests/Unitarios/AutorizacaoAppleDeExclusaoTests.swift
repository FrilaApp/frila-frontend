import AuthenticationServices
@testable import FrilaApresentacao
import FrilaDominio
import Testing

/// O que o simulador não dá para provar com um `ASAuthorizationAppleIDCredential` de verdade fica na
/// função que lê os bytes do código; o resto passa pelos callbacks reais do delegate.
@MainActor
@Suite("Autorização da Apple na exclusão de conta")
struct AutorizacaoAppleDeExclusaoTests {
    @Test("Cancelar na Apple lança cancelado")
    func cancelado() async {
        let autorizacao = AutorizacaoAppleDeExclusao { controller, delegate in
            delegate.authorizationController(controller: controller, didCompleteWithError: ASAuthorizationError(.canceled))
        }
        await #expect(throws: ErroEntradaSocial.cancelado) { try await autorizacao.solicitarCodigo() }
    }

    @Test("Falha na Apple lança indisponível, e a próxima tentativa começa do zero")
    func falhaENovaTentativa() async {
        var pedidos = 0
        let autorizacao = AutorizacaoAppleDeExclusao { controller, delegate in
            pedidos += 1
            delegate.authorizationController(controller: controller, didCompleteWithError: ASAuthorizationError(.failed))
        }
        await #expect(throws: ErroEntradaSocial.provedorIndisponivel) { try await autorizacao.solicitarCodigo() }
        await #expect(throws: ErroEntradaSocial.provedorIndisponivel) { try await autorizacao.solicitarCodigo() }
        #expect(pedidos == 2)
    }

    @Test("Apple que não responde estoura o prazo")
    func prazo() async {
        let autorizacao = AutorizacaoAppleDeExclusao(prazo: .milliseconds(50)) { _, _ in }
        await #expect(throws: ErroEntradaSocial.provedorIndisponivel) { try await autorizacao.solicitarCodigo() }
    }

    @Test("O pedido não leva nome nem e-mail")
    func semEscopos() async {
        var escopos: [ASAuthorization.Scope]?
        let autorizacao = AutorizacaoAppleDeExclusao { controller, delegate in
            escopos = (controller.authorizationRequests.first as? ASAuthorizationAppleIDRequest)?.requestedScopes
            delegate.authorizationController(controller: controller, didCompleteWithError: ASAuthorizationError(.canceled))
        }
        _ = try? await autorizacao.solicitarCodigo()
        #expect((escopos ?? []).isEmpty)
    }

    @Test("Código ausente, vazio ou ilegível não vale")
    func leituraDoCodigo() {
        #expect(AutorizacaoAppleDeExclusao.codigo(de: nil) == nil)
        #expect(AutorizacaoAppleDeExclusao.codigo(de: Data()) == nil)
        #expect(AutorizacaoAppleDeExclusao.codigo(de: Data([0xFF, 0xFE])) == nil)
        #expect(AutorizacaoAppleDeExclusao.codigo(de: Data("codigo".utf8)) == "codigo")
    }
}
