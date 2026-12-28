import Foundation
import FrilaDominio

/// Fixtures em `Resources/Fixtures`, validadas contra o contrato pela CI e lidas pelos mesmos DTOs
/// do cliente real: se o DTO e o contrato divergirem, o dublê e os testes quebram juntos.
enum FixturesDoContrato {
    static func dados(_ nome: String) throws -> Data {
        guard let url = Bundle(for: MarcadorDoBundle.self).url(forResource: nome, withExtension: "json") else {
            throw ErroDeConversao(campo: "fixture \(nome).json")
        }
        let dados = try Data(contentsOf: url)
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FRILA_DADO_REMOVIDO") { return comDadoRemovido(dados) }
        // A moderação só troca o nome de quem recebe.
        if ProcessInfo.processInfo.arguments.contains("-FRILA_NOME_MODERADO") {
            return Data(String(decoding: dados, as: UTF8.self).replacingOccurrences(
                of: #""responsavel_local": "Marina""#, with: #""responsavel_local": "[removido pela moderação]""#).utf8)
        }
        #endif
        return dados
    }

    #if DEBUG
    /// Como o servidor responde depois que a conta de quem publicou é excluída: a marca no lugar do endereço e de quem recebe.
    private static func comDadoRemovido(_ dados: Data) -> Data {
        let marca = "[removido por exclusão de conta]"
        let texto = String(decoding: dados, as: UTF8.self)
            .replacingOccurrences(of: "CLS 405, Asa Sul, Brasília - DF", with: marca)
            .replacingOccurrences(of: #""responsavel_local": "Marina""#, with: #""responsavel_local": "\#(marca)""#)
            .replacingOccurrences(of: "Camisa preta e calça escura", with: marca)
        return Data(texto.utf8)
    }
    #endif

    /// Arquivo de exemplo que não é JSON, como o CSV e o PDF de `/exportar-turnos`. Fica fora do
    /// `validate-fixtures.py`: o contrato não descreve as colunas do relatório.
    static func arquivo(_ nome: String, extensao: String) throws -> Data {
        guard let url = Bundle(for: MarcadorDoBundle.self).url(forResource: nome, withExtension: extensao) else {
            throw ErroDeConversao(campo: "fixture \(nome).\(extensao)")
        }
        return try Data(contentsOf: url)
    }

    static func carregar<Valor: Decodable>(_ nome: String, como tipo: Valor.Type = Valor.self) throws -> Valor {
        try ContratoAPI.decodificador().decode(Valor.self, from: comObservacoesSePedido(dados(nome)))
    }

    /// Só para teste de tela: `-FRILA_COM_OBSERVACOES` põe na vaga de exemplo um texto escrito pela casa.
    private static func comObservacoesSePedido(_ dados: Data) -> Data {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FRILA_COM_OBSERVACOES") {
            return Data(String(decoding: dados, as: UTF8.self).replacingOccurrences(
                of: #""observacoes": null"#,
                with: #""observacoes": "Traga avental e abridor. O salão tem 40 mesas e o jantar é o turno mais cheio.""#
            ).utf8)
        }
        #endif
        return dados
    }

    static func todosOsErros() throws -> [EnvelopeErroAPI] {
        try carregar("erros", como: [EnvelopeErroAPI].self)
    }

    static func erros() throws -> [String: EnvelopeErroAPI] {
        let envelopes = try todosOsErros()
        return Dictionary(envelopes.map { ($0.code, $0) }, uniquingKeysWith: { primeiro, _ in primeiro })
    }
}

private final class MarcadorDoBundle {}
