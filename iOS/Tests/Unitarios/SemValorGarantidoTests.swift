import Foundation
import Testing

/// O pagamento é direto entre a casa e o profissional, no valor combinado: o Frila não recebe, não repassa e não garante
/// (Termos, seção 6). Nenhuma tela pode dizer que o valor é garantido.
@Suite("Nenhum texto do app diz que o valor é garantido")
struct SemValorGarantidoTests {
    private static let raiz = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent() // Unitarios
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // iOS

    @Test("Telas e catálogos não trazem garantido, garantia, garantimos, assegurado nem protegido", arguments: ["Sources/Apresentacao", "Resources"])
    func semGarantia(pasta: String) throws {
        let arquivos = try #require(FileManager.default.enumerator(at: Self.raiz.appending(path: pasta), includingPropertiesForKeys: nil))
            .compactMap { $0 as? URL }
            .filter { ["swift", "xcstrings"].contains($0.pathExtension) }
        try #require(!arquivos.isEmpty, "a pasta \(pasta) precisa existir")

        // Só o que está entre aspas: comentário não aparece para ninguém.
        let texto = /"[^"\n]*(?:garanti(?:d[oa]s?|as?|mos)|assegurad[oa]s?|protegid[oa]s?)\b[^"\n]*"/.ignoresCase()
        for arquivo in arquivos {
            let conteudo = try String(contentsOf: arquivo, encoding: .utf8)
            let achados = conteudo.matches(of: texto).map { String($0.output) }
            #expect(achados.isEmpty, "\(arquivo.lastPathComponent): \(achados)")
        }
    }
}
