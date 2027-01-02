#if DEBUG
import Foundation
import FrilaDominio

/// Só em Debug: o que os dublês do esquema Local fazem pelos testes de tela que trocam de tela com um pedido em curso.
/// Quem combina os caminhos é o teste, pelos argumentos do lançamento.
enum ProvaDeTela {
    static func argumento(_ nome: String) -> String? {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: nome), argumentos.indices.contains(indice + 1) else { return nil }
        return argumentos[indice + 1]
    }

    /// Acrescenta `pedido id` a `registro` (`-FRILA_REGISTRO_DE_PEDIDOS <arquivo>`).
    static func anotar(_ pedido: String, _ id: UUID, em registro: String) {
        let linha = Data("\(pedido) \(id.uuidString.lowercased())\n".utf8)
        if !FileManager.default.fileExists(atPath: registro) {
            FileManager.default.createFile(atPath: registro, contents: nil)
        }
        if let arquivo = FileHandle(forWritingAtPath: registro) {
            _ = try? arquivo.seekToEnd()
            try? arquivo.write(contentsOf: linha)
            try? arquivo.close()
        }
    }

    /// Segura a resposta até o teste criar o arquivo de `-FRILA_LIBERAR_COM <caminho>`. Nunca responde sozinha: sem o
    /// arquivo no prazo é erro, e o cancelamento da tarefa sobe.
    static func aguardarLiberacao() async throws {
        guard let liberacao = argumento("-FRILA_LIBERAR_COM") else { throw ErroDaApi(codigo: .desconhecido) }
        for _ in 0..<1_200 {
            if FileManager.default.fileExists(atPath: liberacao) { return }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw ErroDaApi(codigo: .desconhecido)
    }
}
#endif
