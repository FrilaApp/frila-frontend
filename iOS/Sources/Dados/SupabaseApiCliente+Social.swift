import Foundation
import FrilaDominio
import Supabase

extension SupabaseApiCliente {
    /// Desligado por padrão até o dono provisionar a capability `com.apple.developer.applesignin`
    /// no App ID (`com.frila.org.app`) + provisioning profile e validar DEV/Beta.
    /// Em `DEBUG` pode ser ligado explicitamente para prova local via `FRILA_LOGIN_SOCIAL_DEV=1`.
    /// Em `Release` permanece `false` por padrão, lendo `FRILA_LOGIN_SOCIAL_RELEASE` do `Info.plist`
    /// (configuração de build local, distinta de flags remotas; Prod permanece `NO`).
    public static func suportaLoginSocialEmRelease(
        infoDictionary: [String: Any] = Bundle.main.infoDictionary ?? [:]
    ) -> Bool {
        let valor = (infoDictionary["FRILA_LOGIN_SOCIAL_RELEASE"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        return valor == "yes" || valor == "true" || valor == "1"
    }

    public static func suportaLoginSocial(
        infoDictionary: [String: Any] = Bundle.main.infoDictionary ?? [:],
        environment: [String: String] = ProcessInfo.processInfo.environment
    ) -> Bool {
        #if DEBUG
        return environment["FRILA_LOGIN_SOCIAL_DEV"] == "1"
        #else
        return suportaLoginSocialEmRelease(infoDictionary: infoDictionary)
        #endif
    }

    public var suportaLoginSocial: Bool {
        Self.suportaLoginSocial()
    }

    /// Conclui Sign in with Apple nativo via Edge Function `POST /functions/v1/autenticar-social`
    /// (`fluxo: "id_token"`, contrato 0.2.117), gravando `privado.sessoes_verificadas`, renovando JWT
    /// com `dispositivo_verificado = true` e aplicando a sessão no Keychain via `cliente.auth.setSession`.
    /// Serializado na `filaDeSessao`; nunca registra token ou nonce em log.
    public func entrarComApple(idToken: String, nonce: String) async throws -> ResultadoEntradaSocial {
        let tokenLimpo = idToken.trimmingCharacters(in: .whitespacesAndNewlines)
        let nonceLimpo = nonce.trimmingCharacters(in: .whitespacesAndNewlines)
        guard tokenLimpo.count >= 16, !tokenLimpo.contains(where: \.isWhitespace),
              nonceLimpo.count >= 16
        else {
            throw ErroEntradaSocial.callbackInvalido
        }

        let payload = RequisicaoSocialIdToken(
            provedor: ProvedorSocial.apple.rawValue,
            fluxo: "id_token",
            plataforma: "ios",
            idToken: tokenLimpo,
            nonce: nonceLimpo
        )
        return try await executarConclusaoSocial(payload: payload, provedorEsperado: .apple)
    }

    /// Inicia transação OAuth PKCE server-side via `POST /functions/v1/autenticar-social`
    /// (`fluxo: "iniciar_pkce"`, contrato 0.2.117).
    public func iniciarLoginSocialPKCE(
        provedor: ProvedorSocial,
        redirectTo: URL,
        codeChallenge: String
    ) async throws -> InicioOAuthPKCE {
        guard codeChallenge.count == 43 else {
            throw ErroEntradaSocial.callbackInvalido
        }
        let payload = RequisicaoSocialIniciarPKCE(
            provedor: provedor.rawValue,
            fluxo: "iniciar_pkce",
            plataforma: "ios",
            codeChallenge: codeChallenge,
            redirectTo: redirectTo.absoluteString
        )
        do {
            let (dados, status) = try await enviarRequisicaoAutenticarSocial(payload: payload)
            guard (200...299).contains(status) else {
                throw Self.classificarErroHttpSocial(status: status, dados: dados)
            }
            let dto = try JSONDecoder().decode(RespostaInicioPKCE.self, from: dados)
            guard !dto.transacaoId.isEmpty, let url = URL(string: dto.urlAutorizacao) else {
                throw ErroEntradaSocial.provedorIndisponivel
            }
            return InicioOAuthPKCE(transacaoID: dto.transacaoId, urlAutorizacao: url)
        } catch is CancellationError {
            throw CancellationError()
        } catch let erroSocial as ErroEntradaSocial {
            throw erroSocial
        } catch is URLError {
            throw ErroEntradaSocial.rede
        } catch {
            throw ErroEntradaSocial.provedorIndisponivel
        }
    }

    /// Conclui OAuth PKCE via `POST /functions/v1/autenticar-social` (`fluxo: "pkce"`, contrato 0.2.117)
    /// com prova autoritativa em `auth.flow_state`, gravação de `privado.sessoes_verificadas` e renovação de JWT.
    public func concluirLoginSocialPKCE(
        provedor: ProvedorSocial,
        transacaoID: String,
        codigo: String,
        verifier: String
    ) async throws -> ResultadoEntradaSocial {
        guard !transacaoID.isEmpty,
              SegurancaOAuthSocial.ehVerifierPKCEValido(verifier),
              codigo.count >= 4, codigo.count <= 512,
              codigo.unicodeScalars.allSatisfy({ $0.value >= 0x21 && $0.value <= 0x7e })
        else {
            throw ErroEntradaSocial.callbackInvalido
        }

        let payload = RequisicaoSocialPKCE(
            provedor: provedor.rawValue,
            fluxo: "pkce",
            plataforma: "ios",
            transacaoId: transacaoID,
            codigo: codigo,
            codeVerifier: verifier
        )
        return try await executarConclusaoSocial(payload: payload, provedorEsperado: provedor)
    }

    /// Beta e Prod têm clientes Google próprios. Em Release, só `FRILA_LOGIN_SOCIAL_RELEASE` habilita a entrada social.
    public static func clienteGoogleDireto(
        infoDictionary: [String: Any] = Bundle.main.infoDictionary ?? [:]
    ) -> ClienteGoogleIOS? {
        (infoDictionary["FRILA_GOOGLE_CLIENT_ID_IOS"] as? String).flatMap(ClienteGoogleIOS.init(id:))
    }

    public var clienteGoogleDireto: ClienteGoogleIOS? {
        Self.clienteGoogleDireto()
    }

    /// Entrada direta com o Google: troca o código por `id_token` em `oauth2.googleapis.com` e conclui pelo mesmo fluxo
    /// `id_token` da Apple. Da resposta do Google só se lê o `id_token`; nada dela é guardado nem vai a log.
    public func entrarComGoogleDireto(
        codigo: String,
        transacao: TransacaoGoogleDireta
    ) async throws -> ResultadoEntradaSocial {
        let idToken = try await trocarCodigoComGoogle(codigo: codigo, transacao: transacao)
        guard transacao.aceita(idToken: idToken) else {
            throw ErroEntradaSocial.tokenRecusadoNoAparelho
        }
        let payload = RequisicaoSocialIdToken(
            provedor: ProvedorSocial.google.rawValue,
            fluxo: "id_token",
            plataforma: "ios",
            idToken: idToken,
            nonce: transacao.nonce
        )
        return try await executarConclusaoSocial(payload: payload, provedorEsperado: .google)
    }

    private func trocarCodigoComGoogle(codigo: String, transacao: TransacaoGoogleDireta) async throws -> String {
        var req = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!)
        req.httpMethod = "POST"
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.httpShouldHandleCookies = false
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        req.httpBody = Self.formulario([
            ("client_id", transacao.cliente.id),
            ("code", codigo),
            ("code_verifier", transacao.verifier),
            ("grant_type", "authorization_code"),
            ("redirect_uri", transacao.cliente.urlDeVolta.absoluteString),
        ])
        do {
            let (dados, resposta) = try await sessaoHTTP.data(for: req)
            // O corpo do erro do Google não é lido: ele pode repetir dados do pedido.
            guard (resposta as? HTTPURLResponse)?.statusCode == 200 else {
                throw ErroEntradaSocial.provedorIndisponivel
            }
            return try JSONDecoder().decode(RespostaDoTokenGoogle.self, from: dados).idToken
        } catch let erroSocial as ErroEntradaSocial {
            throw erroSocial
        } catch is CancellationError {
            throw CancellationError()
        } catch let erroDeRede as URLError {
            if erroDeRede.code == .cancelled { throw CancellationError() }
            throw ErroEntradaSocial.rede
        } catch {
            throw ErroEntradaSocial.provedorIndisponivel
        }
    }

    /// Só os caracteres livres da RFC 3986 passam sem escape: em formulário, um `+` solto viraria espaço.
    private static func formulario(_ campos: [(String, String)]) -> Data {
        let livres = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        let pares = campos.map { nome, valor in
            "\(nome)=\(valor.addingPercentEncoding(withAllowedCharacters: livres) ?? "")"
        }
        return Data(pares.joined(separator: "&").utf8)
    }

    private func executarConclusaoSocial<T: Encodable & Sendable>(
        payload: T,
        provedorEsperado: ProvedorSocial
    ) async throws -> ResultadoEntradaSocial {
        do {
            return try await filaDeSessao.executar { [self] in
                try Task.checkCancellation()
                let (dados, status) = try await enviarRequisicaoAutenticarSocial(payload: payload)
                guard (200...299).contains(status) else {
                    throw Self.classificarErroHttpSocial(status: status, dados: dados)
                }
                let resposta = try JSONDecoder().decode(RespostaConclusaoSocial.self, from: dados)
                guard !resposta.sessao.accessToken.isEmpty, !resposta.sessao.refreshToken.isEmpty else {
                    throw ErroEntradaSocial.provedorIndisponivel
                }
                _ = try await cliente.auth.setSession(
                    accessToken: resposta.sessao.accessToken,
                    refreshToken: resposta.sessao.refreshToken
                )
                return ResultadoEntradaSocial(
                    provedor: provedorEsperado,
                    email: resposta.sessao.user?.email,
                    nomeSugerido: nil,
                    precisaDefinirSenha: resposta.precisaDefinirSenha
                )
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch let erroSocial as ErroEntradaSocial {
            throw erroSocial
        } catch is URLError {
            throw ErroEntradaSocial.rede
        } catch {
            throw ErroEntradaSocial.provedorIndisponivel
        }
    }

    private func enviarRequisicaoAutenticarSocial<T: Encodable>(payload: T) async throws -> (Data, Int) {
        let urlEndpoint = urlBase.appendingPathComponent("functions/v1/autenticar-social")
        var req = URLRequest(url: urlEndpoint)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(chavePublicavel, forHTTPHeaderField: "apikey")
        req.setValue("Bearer \(chavePublicavel)", forHTTPHeaderField: "Authorization")
        req.httpBody = try JSONEncoder().encode(payload)

        let (dados, resposta) = try await sessaoHTTP.data(for: req)
        guard let http = resposta as? HTTPURLResponse else {
            throw ErroEntradaSocial.provedorIndisponivel
        }
        return (dados, http.statusCode)
    }

    static func classificarErroHttpSocial(status: Int, dados: Data) -> ErroEntradaSocial {
        if status == 429 { return .limiteExcedido }
        if status == 410 { return .callbackInvalido }
        if let json = try? JSONSerialization.jsonObject(with: dados) as? [String: Any] {
            let codigo = (json["code"] as? String ?? json["error_code"] as? String ?? json["error"] as? String ?? "")
            let msg = (json["msg"] as? String ?? json["error_description"] as? String ?? "")
            let combinado = "\(codigo) \(msg)".lowercased()
            if combinado.contains("conflito_identidade")
                || combinado.contains("identity_already_exists")
                || combinado.contains("manual_linking")
                || combinado.contains("email_conflict")
                || combinado.contains("already registered")
            {
                return .conflitoDeIdentidade
            }
            if combinado.contains("token_ja_usado")
                || combinado.contains("desafio_ja_usado")
                || combinado.contains("desafio_expirado")
            {
                return .callbackInvalido
            }
        }
        if status == 409 { return .conflitoDeIdentidade }
        return .provedorIndisponivel
    }
}

private struct RequisicaoSocialIniciarPKCE: Encodable, Sendable {
    let provedor: String
    let fluxo: String
    let plataforma: String
    let codeChallenge: String
    let redirectTo: String

    enum CodingKeys: String, CodingKey {
        case provedor, fluxo, plataforma
        case codeChallenge = "code_challenge"
        case redirectTo = "redirect_to"
    }
}

private struct RequisicaoSocialPKCE: Encodable, Sendable {
    let provedor: String
    let fluxo: String
    let plataforma: String
    let transacaoId: String
    let codigo: String
    let codeVerifier: String

    enum CodingKeys: String, CodingKey {
        case provedor, fluxo, plataforma
        case transacaoId = "transacao_id"
        case codigo
        case codeVerifier = "code_verifier"
    }
}

private struct RequisicaoSocialIdToken: Encodable, Sendable {
    let provedor: String
    let fluxo: String
    let plataforma: String
    let idToken: String
    let nonce: String

    enum CodingKeys: String, CodingKey {
        case provedor, fluxo, plataforma
        case idToken = "id_token"
        case nonce
    }
}

private struct RespostaDoTokenGoogle: Decodable {
    let idToken: String

    enum CodingKeys: String, CodingKey {
        case idToken = "id_token"
    }
}

private struct RespostaInicioPKCE: Decodable {
    let transacaoId: String
    let urlAutorizacao: String

    enum CodingKeys: String, CodingKey {
        case transacaoId = "transacao_id"
        case urlAutorizacao = "url_autorizacao"
    }
}

private struct RespostaConclusaoSocial: Decodable {
    struct Usuario: Decodable {
        let email: String?
    }

    struct SessaoDto: Decodable {
        let accessToken: String
        let refreshToken: String
        let user: Usuario?

        enum CodingKeys: String, CodingKey {
            case accessToken = "access_token"
            case refreshToken = "refresh_token"
            case user
        }
    }

    let sessao: SessaoDto
    let precisaDefinirSenha: Bool

    enum CodingKeys: String, CodingKey {
        case sessao
        case precisaDefinirSenha = "precisa_definir_senha"
    }
}
