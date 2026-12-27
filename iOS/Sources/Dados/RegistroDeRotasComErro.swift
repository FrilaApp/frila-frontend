#if DEBUG
import Foundation
import os

/// Só nos builds de desenvolvimento (Local e Dev): diz no log qual rota respondeu 400 ou mais (#1435).
/// Sai método, caminho e status. Nunca cabeçalho, corpo nem query; do caminho só ficam os segmentos com
/// cara de nome de rota, e id, nome de arquivo ou e-mail viram `:x`.
final class RegistroDeRotasComErro: NSObject, URLSessionTaskDelegate, Sendable {
    private static let log = Logger(subsystem: "com.frila.org.app", category: "rede")
    private let registrar: @Sendable (String) -> Void

    init(registrar: @escaping @Sendable (String) -> Void = { linha in
        RegistroDeRotasComErro.log.error("\(linha, privacy: .public)")
    }) {
        self.registrar = registrar
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didFinishCollecting metrics: URLSessionTaskMetrics) {
        guard let pedido = task.originalRequest, let url = pedido.url,
              let status = (task.response as? HTTPURLResponse)?.statusCode,
              let linha = Self.linha(metodo: pedido.httpMethod ?? "GET", url: url, status: status) else { return }
        registrar(linha)
    }

    static func linha(metodo: String, url: URL, status: Int) -> String? {
        guard status >= 400 else { return nil }
        let caminho = url.path.split(separator: "/").map { segmento -> String in
            let texto = String(segmento)
            let nomeDeRota = texto.wholeMatch(of: /[a-z][a-z0-9_-]{0,39}/) != nil && UUID(uuidString: texto) == nil
            return nomeDeRota ? texto : ":x"
        }
        return "\(metodo) /\(caminho.joined(separator: "/")) \(status)"
    }
}
#endif
