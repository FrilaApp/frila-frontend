import FrilaDominio

/// Pede o código de "Esqueci minha senha". A resposta é a mesma para qualquer e-mail, no texto e no tempo: a tela segue
/// depois de `tempoDeResposta`, com o pedido já respondido ou ainda no ar.
@MainActor
enum PedidoDeRecuperacao {
    static let tempoDeResposta: Duration = .milliseconds(1500)

    /// `nil` quer dizer seguir. Só volta erro que vale para o aparelho, e não para o e-mail: sem rede e o limite geral
    /// de pedidos, identificado ou não.
    static func pedir(email: String, api: any ApiCliente, tempoDeResposta: Duration) async throws -> ErroDaApi? {
        final class Resposta { var erro: ErroDaApi? }
        let resposta = Resposta()
        // Fora da tarefa da tela: seguir para o código não interrompe o pedido.
        let pedido = Task {
            do {
                try await api.solicitarCodigoDeRecuperacao(email: email)
            } catch {
                resposta.erro = error as? ErroDaApi
            }
        }
        do {
            try await Task.sleep(for: tempoDeResposta)
        } catch {
            pedido.cancel()
            throw error
        }
        return resposta.erro.flatMap { valeParaOAparelho($0) ? $0 : nil }
    }

    private static func valeParaOAparelho(_ erro: ErroDaApi) -> Bool {
        erro.codigo == .semRede || (erro.codigo == .limiteExcedido && erro.codigoOriginal != "over_email_send_rate_limit")
    }
}
