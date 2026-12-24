@testable import FrilaApresentacao
import SwiftUI
import Testing

@Suite("E-mail na letra grande não ganha hífen")
@MainActor
struct TextoSemHifenTests {
    private static let email = "suporte@frilabr.com"

    private func desenho(_ texto: some View, idioma: String) throws -> Data {
        let renderizador = ImageRenderer(content: texto.font(.system(size: 53)).frame(width: 300, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            .typesettingLanguage(Locale.Language(identifier: idioma)))
        return try #require(renderizador.uiImage?.pngData())
    }

    @Test("Quebrado na linha, o endereço sai igual ao que não admite hífen")
    func semHifen() throws {
        // Com quebra permitida entre todas as letras, o sistema nunca põe hífen: é a referência.
        let quebraLivre = Text(verbatim: Self.email.map(String.init).joined(separator: "\u{200B}"))
        // As regras de hífen de cada idioma são do sistema, e nem todo simulador traz a do português: o teste usa as que há.
        let comHifen = try ["pt-BR", "en-US", "es-ES", "de-DE", "fr-FR"].filter {
            try desenho(Text(verbatim: Self.email), idioma: $0) != desenho(quebraLivre, idioma: $0)
        }
        print("HIFEN idiomas: \(comHifen)")
        #expect(!comHifen.isEmpty, "sem o conserto, o sistema põe o hífen")
        for idioma in comHifen {
            #expect(try desenho(Text(verbatim: Self.email).semHifenNoEndereco(), idioma: idioma) == desenho(quebraLivre, idioma: idioma), "\(idioma)")
        }
    }
}
