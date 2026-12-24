@testable import FrilaApresentacao
import SwiftUI
import Testing

@Suite("E-mail na letra grande não ganha hífen")
@MainActor
struct TextoSemHifenTests {
    private static let email = "suporte@frilabr.com"

    private func desenho(_ texto: some View) throws -> Data {
        let renderizador = ImageRenderer(content: texto.font(.system(size: 53)).frame(width: 300, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            // O hífen depende do idioma: sem isto, valeria o do simulador.
            .typesettingLanguage(Locale.Language(identifier: "pt-BR")))
        return try #require(renderizador.uiImage?.pngData())
    }

    @Test("Quebrado na linha, o endereço sai igual ao que não admite hífen")
    func semHifen() throws {
        // Com quebra permitida entre todas as letras, o sistema nunca põe hífen: é a referência.
        let referencia = try desenho(Text(verbatim: Self.email.map(String.init).joined(separator: "\u{200B}")))
        #expect(try desenho(Text(verbatim: Self.email)) != referencia, "sem o conserto, o sistema põe o hífen")
        #expect(try desenho(Text(verbatim: Self.email).semHifenNoEndereco()) == referencia)
    }
}
