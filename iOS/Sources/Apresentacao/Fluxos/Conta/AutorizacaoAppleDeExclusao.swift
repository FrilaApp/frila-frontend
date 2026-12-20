import AuthenticationServices
import FrilaDominio
import UIKit

/// Pede à Apple um `authorization_code` novo na hora de excluir a conta (contrato 0.2.125).
@MainActor
public protocol ProvedorDeCodigoApple: AnyObject {
    /// Lança quando a pessoa cancela, o sistema falha ou o prazo estoura. O código vale uma vez.
    func solicitarCodigo() async throws -> String
}

/// A autorização nativa da Apple sem pedir nome nem e-mail: só o código interessa. Separada do
/// `AutenticadorSocialNativo`, que é o caminho de entrada e usa o `identityToken`.
@MainActor
public final class AutorizacaoAppleDeExclusao: NSObject, ProvedorDeCodigoApple {
    public typealias Executor = @MainActor (ASAuthorizationController, AutorizacaoAppleDeExclusao) -> Void

    private let prazo: Duration
    private let executor: Executor
    private var continuacao: CheckedContinuation<String, Error>?
    private var controller: ASAuthorizationController?
    private var tarefaDePrazo: Task<Void, Never>?

    public init(prazo: Duration = .seconds(120), executor: Executor? = nil) {
        self.prazo = prazo
        self.executor = executor ?? { controller, autorizacao in
            controller.delegate = autorizacao
            controller.presentationContextProvider = autorizacao
            controller.performRequests()
        }
        super.init()
    }

    public func solicitarCodigo() async throws -> String {
        // Uma por vez: nunca sobrescreve uma continuação ativa.
        guard continuacao == nil, Self.janelaEmCenaAtiva() != nil else {
            throw ErroEntradaSocial.provedorIndisponivel
        }
        let controller = ASAuthorizationController(
            authorizationRequests: [ASAuthorizationAppleIDProvider().createRequest()]
        )
        return try await withCheckedThrowingContinuation { continuacao in
            self.continuacao = continuacao
            self.controller = controller
            let prazo = prazo
            tarefaDePrazo = Task { @MainActor [weak self] in
                try? await Task.sleep(for: prazo)
                guard !Task.isCancelled else { return }
                self?.controller?.cancel()
                self?.finalizar(.failure(ErroEntradaSocial.provedorIndisponivel))
            }
            executor(controller, self)
        }
    }

    /// O `authorization_code` chega em bytes; vazio ou ilegível é o mesmo que não ter vindo.
    static func codigo(de dados: Data?) -> String? {
        guard let dados, let texto = String(data: dados, encoding: .utf8), !texto.isEmpty else { return nil }
        return texto
    }

    private func finalizar(_ resultado: Result<String, Error>) {
        guard let continuacao else { return }
        self.continuacao = nil
        controller = nil
        tarefaDePrazo?.cancel()
        tarefaDePrazo = nil
        continuacao.resume(with: resultado)
    }

    private static func janelaEmCenaAtiva() -> ASPresentationAnchor? {
        let cenas = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let cena = cenas.first { $0.activationState == .foregroundActive } ?? cenas.first
        return cena?.windows.first(where: \.isKeyWindow) ?? cena?.windows.first
    }
}

extension AutorizacaoAppleDeExclusao: ASAuthorizationControllerDelegate {
    public func authorizationController(
        controller: ASAuthorizationController,
        didCompleteWithAuthorization authorization: ASAuthorization
    ) {
        guard controller === self.controller else { return }
        let credencial = authorization.credential as? ASAuthorizationAppleIDCredential
        guard let codigo = Self.codigo(de: credencial?.authorizationCode) else {
            finalizar(.failure(ErroEntradaSocial.callbackInvalido))
            return
        }
        finalizar(.success(codigo))
    }

    public func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        guard controller === self.controller else { return }
        let cancelou = (error as? ASAuthorizationError)?.code == .canceled
        finalizar(.failure(cancelou ? ErroEntradaSocial.cancelado : ErroEntradaSocial.provedorIndisponivel))
    }
}

extension AutorizacaoAppleDeExclusao: ASAuthorizationControllerPresentationContextProviding {
    public func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        guard let janela = Self.janelaEmCenaAtiva() else {
            preconditionFailure("Autorização da Apple apresentada sem UIWindowScene ativa")
        }
        return janela
    }
}
