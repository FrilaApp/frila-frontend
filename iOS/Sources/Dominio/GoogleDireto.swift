import Foundation

/// Cliente do tipo iOS no Google. É identificador público e não tem segredo.
public struct ClienteGoogleIOS: Sendable, Equatable {
    private static let sufixo = ".apps.googleusercontent.com"

    public let id: String
    /// O identificador ao contrário, como o Google exige do cliente iOS.
    public let esquemaDeVolta: String
    public let urlDeVolta: URL

    /// `nil` quando o valor não tem o formato do Google (vazio ou variável de build não resolvida).
    public init?(id: String) {
        guard id.hasSuffix(Self.sufixo) else { return nil }
        let nome = id.dropLast(Self.sufixo.count)
        let permitidos = Set("abcdefghijklmnopqrstuvwxyz0123456789-")
        guard !nome.isEmpty, nome.allSatisfy(permitidos.contains) else { return nil }
        let esquema = "com.googleusercontent.apps.\(nome)"
        guard let url = URL(string: "\(esquema):/oauth2redirect") else { return nil }
        self.id = id
        esquemaDeVolta = esquema
        urlDeVolta = url
    }
}

/// Uma tentativa de entrar com o Google sem passar pelo endereço do Supabase. Cada tentativa cria a sua, com `state`,
/// `nonce` e verificador novos, e ela só vive em memória.
///
/// - `state` prende a volta a este pedido; o verificador (PKCE) prende o código a este aparelho.
/// - `nonce` prende o token a este pedido: o Google recebe o SHA-256 em hexadecimal e a `autenticar-social`, o original.
/// - Aqui se confere `iss`, `aud`, `azp`, `exp` e `nonce`. A ASSINATURA quem confere é o Supabase: nada do que está no
///   token vale antes disso.
public struct TransacaoGoogleDireta: Sendable {
    public let cliente: ClienteGoogleIOS
    public let state: String
    public let nonce: String
    public let verifier: String

    public init(
        cliente: ClienteGoogleIOS,
        provedorBytes: SegurancaOAuthSocial.ProvedorBytesAleatorios = SegurancaOAuthSocial.provedorBytesSistema
    ) throws {
        self.cliente = cliente
        state = try SegurancaOAuthSocial.gerarState(provedorBytes: provedorBytes)
        nonce = try SegurancaOAuthSocial.gerarNonceBruto(provedorBytes: provedorBytes)
        verifier = try SegurancaOAuthSocial.gerarVerifierPKCE(provedorBytes: provedorBytes)
    }

    public var urlDeAutorizacao: URL {
        URL(string: "https://accounts.google.com/o/oauth2/v2/auth")!.appending(queryItems: [
            URLQueryItem(name: "client_id", value: cliente.id),
            URLQueryItem(name: "redirect_uri", value: cliente.urlDeVolta.absoluteString),
            URLQueryItem(name: "response_type", value: "code"),
            // Sem `profile`: o Google não manda nome nem foto.
            URLQueryItem(name: "scope", value: "openid email"),
            URLQueryItem(name: "state", value: state),
            URLQueryItem(name: "nonce", value: SegurancaOAuthSocial.sha256Hex(nonce)),
            URLQueryItem(name: "code_challenge", value: SegurancaOAuthSocial.desafioPKCES256(verifier)),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            // Sem isto o navegador reentra na última conta sem perguntar.
            URLQueryItem(name: "prompt", value: "select_account"),
        ])
    }

    /// O código de autorização, se a volta for mesmo deste pedido. O `state` é conferido antes de tudo, até do erro.
    public func codigo(daVolta volta: URL) throws(ErroEntradaSocial) -> String {
        guard volta.scheme?.lowercased() == cliente.esquemaDeVolta,
              volta.host() == nil,
              volta.path() == cliente.urlDeVolta.path(),
              let itens = URLComponents(url: volta, resolvingAgainstBaseURL: false)?.queryItems
        else { throw .callbackInvalido }

        // Parâmetro repetido é ambíguo: não vale.
        func valor(_ nome: String) -> String? {
            let achados = itens.filter { $0.name == nome }
            return achados.count == 1 ? achados[0].value : nil
        }

        guard valor("state") == state else { throw .callbackInvalido }
        if itens.contains(where: { $0.name == "error" }) {
            throw valor("error") == "access_denied" ? .cancelado : .provedorIndisponivel
        }
        guard let codigo = valor("code"),
              (4...512).contains(codigo.count),
              codigo.unicodeScalars.allSatisfy({ (0x21...0x7E).contains($0.value) })
        else { throw .callbackInvalido }
        return codigo
    }

    /// Folga para relógio de aparelho um pouco adiantado. O servidor confere `exp` de novo, no relógio dele.
    public static let folgaDoRelogio: TimeInterval = 5 * 60

    /// O conteúdo do token é mesmo para nós, para este pedido e ainda vale?
    public func aceita(idToken: String, agora: Date = .now) -> Bool {
        let partes = idToken.split(separator: ".", omittingEmptySubsequences: false)
        guard idToken.utf8.count <= 8192, partes.count == 3, partes.allSatisfy({ !$0.isEmpty }),
              let dados = Data(base64URL: partes[1]),
              let conteudo = try? JSONDecoder().decode(ConteudoDoIdToken.self, from: dados)
        else { return false }
        // O Google documenta as duas formas do emissor.
        return ["https://accounts.google.com", "accounts.google.com"].contains(conteudo.iss)
            && conteudo.aud == cliente.id
            && (conteudo.azp == nil || conteudo.azp == cliente.id)
            && conteudo.exp + Self.folgaDoRelogio > agora.timeIntervalSince1970
            && conteudo.nonce == SegurancaOAuthSocial.sha256Hex(nonce)
    }
}

/// Só o que se confere. O e-mail fica de fora de propósito: quem diz de quem é a conta é o servidor.
private struct ConteudoDoIdToken: Decodable {
    let iss: String
    let aud: String
    let azp: String?
    let exp: Double
    let nonce: String
}

private extension Data {
    init?(base64URL texto: Substring) {
        let comum = texto.replacing("-", with: "+").replacing("_", with: "/")
        self.init(base64Encoded: comum + String(repeating: "=", count: (4 - comum.count % 4) % 4))
    }
}
