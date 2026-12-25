import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class RecuperacaoSenhaViewModel {
    public enum ResultadoEnvio: Equatable, Sendable {
        case avancarParaCodigo(email: String)
        case estadoNeutro
    }

    private let api: any ApiCliente
    public var email: String
    public var carregando: Bool = false
    public var erro: String?
    public var mensagemNeutra: String?

    /// Garante que um retorno tardio ou cancelado nunca sobrescreva o estado nem avance a navegação
    /// após a pessoa sair da tela ou iniciar outra tentativa.
    private var tentativaAtual: UUID?

    /// O teste usa um menor.
    @ObservationIgnored var tempoDeResposta = PedidoDeRecuperacao.tempoDeResposta

    public init(api: any ApiCliente, emailInicial: String = "") {
        self.api = api
        self.email = emailInicial
    }

    public var emailNormalizado: String {
        email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    public var emailValido: Bool {
        let limpo = emailNormalizado
        guard limpo.contains("@") else { return false }
        let partes = limpo.split(separator: "@")
        guard partes.count == 2, !partes[0].isEmpty, partes[1].contains(".") else { return false }
        return true
    }

    public func cancelarTentativaAtual() {
        tentativaAtual = nil
        carregando = false
    }

    public func solicitarRecuperacao() async -> ResultadoEnvio? {
        guard !carregando else { return nil }
        let limpo = emailNormalizado
        guard emailValido else {
            erro = String(localized: "Informe um e-mail válido.", bundle: bundleApresentacao)
            mensagemNeutra = nil
            return nil
        }

        // Sem fallback de demonstração na recuperação de senha.
        if DemonstracaoContas.ehEmailDeDemonstracao(limpo) {
            erro = String(localized: "Esta conta entra apenas com código por e-mail.", bundle: bundleApresentacao)
            mensagemNeutra = nil
            return nil
        }

        let tentativa = UUID()
        tentativaAtual = tentativa
        carregando = true
        erro = nil
        mensagemNeutra = nil

        defer {
            if tentativaAtual == tentativa {
                carregando = false
            }
        }

        do {
            let erroDoAparelho = try await PedidoDeRecuperacao.pedir(email: limpo, api: api, tempoDeResposta: tempoDeResposta)
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            if let erroDoAparelho {
                erro = MensagemDoErroAPI.texto(erroDoAparelho)
                return nil
            }
            return .avancarParaCodigo(email: limpo)
        } catch {
            return nil
        }
    }
}
