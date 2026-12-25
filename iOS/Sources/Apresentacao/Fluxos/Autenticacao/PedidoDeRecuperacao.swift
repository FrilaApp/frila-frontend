import FrilaDominio

/// Pede o código de "Esqueci minha senha". A tela segue para o código com a frase neutra, e avisa só o que vale para
/// qualquer pessoa: sem internet, serviço fora do ar e muitos pedidos.
@MainActor
enum PedidoDeRecuperacao {
    static let tempoDeResposta: Duration = .milliseconds(1500)

    /// `nil` quer dizer seguir.
    static func pedir(email: String, api: any ApiCliente, tempoDeResposta: Duration) async throws -> ErroDaApi? {
        final class Resposta { var erro: ErroDaApi? }
        let resposta = Resposta()
        // Fora da tarefa da tela: seguir para o código não interrompe o pedido.
        let pedido = Task {
            do {
                try await api.solicitarCodigoDeRecuperacao(email: email)
            } catch {
                resposta.erro = error as? ErroDaApi ?? ErroDaApi(codigo: .desconhecido)
            }
        }
        do {
            try await Task.sleep(for: tempoDeResposta)
        } catch {
            pedido.cancel()
            throw error
        }
        return resposta.erro.flatMap { neutro($0) ? nil : $0 }
    }

    private static func neutro(_ erro: ErroDaApi) -> Bool {
        erro.codigo == .naoEncontrado || erro.codigoOriginal == "over_email_send_rate_limit"
    }
}
