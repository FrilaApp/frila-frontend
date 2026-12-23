import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class EntradaComSenhaViewModel {
    private let api: any ApiCliente
    private let provedorSocial: any ProvedorUIAutenticacaoSocial
    public var email: String
    public var senha: String = ""
    public var carregando: Bool = false
    public var erro: String?
    public var documentoAtivo: Bool

    /// Identifica a tentativa corrente para que uma chamada cancelada ou atrasada nunca sobrescreva
    /// o estado nem entregue um destino obsoleto para uma tentativa posterior.
    private var tentativaAtual: UUID?

    /// O nome que a Apple entregou nesta entrada, só em memória, para preencher o cadastro. Não vai ao servidor
    /// por aqui: a pessoa vê, pode mudar e manda no próprio cadastro.
    private var nomeDaApple: (email: String, nome: String)?

    /// Só para a mesma conta. Sem e-mail não há como saber de quem é o nome: não sugere.
    public func nomeSugerido(para email: String) -> String? {
        let procurado = Self.normalizar(email)
        guard !procurado.isEmpty, let nomeDaApple, Self.normalizar(nomeDaApple.email) == procurado else { return nil }
        return nomeDaApple.nome
    }

    private static func normalizar(_ email: String) -> String {
        email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    public init(
        api: any ApiCliente,
        emailInicial: String = "",
        provedorSocial: (any ProvedorUIAutenticacaoSocial)? = nil,
        documentoAtivo: Bool = false
    ) {
        self.api = api
        self.email = emailInicial
        self.provedorSocial = provedorSocial ?? AutenticadorSocialNativo()
        self.documentoAtivo = documentoAtivo
    }

    /// Apple e Google aparecem sempre juntos (diretriz 4.8 da App Store), somente quando habilitados no build.
    public var mostrarLoginSocial: Bool {
        api.suportaLoginSocial
    }

    public var emailNormalizado: String {
        Self.normalizar(email)
    }

    public var emailValido: Bool {
        let limpo = emailNormalizado
        guard limpo.contains("@") else { return false }
        let partes = limpo.split(separator: "@")
        guard partes.count == 2, !partes[0].isEmpty, partes[1].contains(".") else { return false }
        return true
    }

    public var entradaEhEmail: Bool { emailNormalizado.contains("@") }
    public var identificadorParaCodigo: String { documentoAtivo && !entradaEhEmail ? "" : email }

    private var documentoDeLoginTemFormato: Bool {
        let escalares = email.unicodeScalars
        var normalizados: [UInt32] = []
        for escalar in escalares {
            switch escalar.value {
            case 32, 45, 46, 47: continue
            case 48...57, 65...90: normalizados.append(escalar.value)
            case 97...122: normalizados.append(escalar.value - 32)
            default: return false
            }
        }
        guard normalizados.count == 11 || normalizados.count == 14 else { return false }
        if normalizados.count == 11 { return normalizados.allSatisfy { (48...57).contains($0) } }
        return normalizados.prefix(12).allSatisfy { (48...57).contains($0) || (65...90).contains($0) }
            && normalizados.suffix(2).allSatisfy { (48...57).contains($0) }
    }

    public func cancelarTentativaAtual() {
        tentativaAtual = nil
        carregando = false
    }

    public func entrar() async -> DestinoCodigo? {
        guard !carregando else { return nil }
        let limpo = email.trimmingCharacters(in: .whitespacesAndNewlines)
        let ehEmail = emailValido
        guard ehEmail || (documentoAtivo && documentoDeLoginTemFormato) else {
            erro = String(localized: documentoAtivo ? "Informe um CPF, CNPJ ou e-mail válido." : "Informe um e-mail válido.", bundle: bundleApresentacao)
            return nil
        }
        guard !senha.isEmpty else {
            erro = String(localized: "Digite sua senha para entrar.", bundle: bundleApresentacao)
            return nil
        }
        if ehEmail, DemonstracaoContas.ehEmailDeDemonstracao(emailNormalizado) {
            erro = String(localized: "Esta conta entra apenas com código por e-mail.", bundle: bundleApresentacao)
            return nil
        }

        let tentativa = UUID()
        tentativaAtual = tentativa
        carregando = true
        erro = nil
        let senhaEnviada = senha

        defer {
            if tentativaAtual == tentativa {
                carregando = false
            }
        }

        let resultado: ResultadoEntradaComSenha
        do {
            resultado = try await api.entrarComSenha(identificador: ehEmail ? emailNormalizado : limpo, senha: senhaEnviada)
        } catch is CancellationError {
            return nil
        } catch let erroApi as ErroDaApi {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            tratarErroDeEntrada(erroApi, avisoDocumento: !ehEmail)
            return nil
        } catch {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            let texto = String(localized: "Não foi possível entrar agora. Tente novamente.", bundle: bundleApresentacao)
            erro = ehEmail ? texto : comAvisoDeDocumento(texto)
            return nil
        }

        guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }

        switch resultado {
        case let .desafioOTP(desafioID, _, reenviarEmSegundos):
            senha = ""
            return .desafioOTP(email: ehEmail ? emailNormalizado : "", desafioID: desafioID, reenviarEmSegundos: reenviarEmSegundos)
        case let .autenticado(precisaDefinirSenha):
            do {
                let destino = try await DestinoDaConta.avaliar(api: api, emailParaCadastro: ehEmail ? emailNormalizado : "")
                guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
                senha = ""
                let proximo: DestinoCodigo
                switch destino {
                case let .cadastro(emailCad):
                    proximo = .cadastro(email: emailCad ?? (ehEmail ? emailNormalizado : ""))
                case .profissional:
                    DestinoGuardado.salvar(.profissional)
                    proximo = .destino(.profissional)
                case .funcoesEHorarios:
                    DestinoGuardado.salvar(.funcoesEHorarios)
                    proximo = .destino(.funcoesEHorarios)
                case .contratante:
                    DestinoGuardado.salvar(.contratante)
                    proximo = .destino(.contratante)
                case let .contaSuspensa(situacao):
                    proximo = .destino(.contaSuspensa(situacao))
                case .definirSenhaObrigatoria:
                    proximo = .cadastro(email: ehEmail ? emailNormalizado : "")
                }
                return precisaDefinirSenha ? .definirSenha(proximo) : proximo
            } catch is CancellationError {
                return nil
            } catch let erroApi as ErroDaApi {
                guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
                erro = MensagemDoErroAPI.texto(erroApi)
                return nil
            } catch {
                guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
                erro = String(localized: "Não foi possível entrar agora. Tente novamente.", bundle: bundleApresentacao)
                return nil
            }
        }
    }

    public func entrarComApple() async -> DestinoCodigo? {
        guard !carregando, api.suportaLoginSocial else { return nil }
        let tentativa = UUID()
        tentativaAtual = tentativa
        carregando = true
        erro = nil

        defer {
            if tentativaAtual == tentativa {
                carregando = false
            }
        }

        do {
            let nonceBruto = try SegurancaOAuthSocial.gerarNonceBruto()
            let nonceSha256 = SegurancaOAuthSocial.sha256Hex(nonceBruto)
            let credencial = try await provedorSocial.solicitarApple(nonceSha256: nonceSha256)
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }

            let resultado = try await api.entrarComApple(idToken: credencial.idToken, nonce: nonceBruto)
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }

            let emailResolvido = resultado.email ?? credencial.email ?? ""
            // A Apple só manda o nome na primeira autorização: uma nova tentativa sem ele não apaga o recebido.
            if let nome = credencial.nome {
                nomeDaApple = (emailResolvido, nome)
            }
            return await resolverDestinoAposSocial(
                email: emailResolvido,
                precisaDefinirSenha: resultado.precisaDefinirSenha,
                tentativa: tentativa
            )
        } catch is CancellationError {
            return nil
        } catch let erroSocial as ErroEntradaSocial {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            tratarErroSocial(erroSocial)
            return nil
        } catch {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            erro = String(localized: "Não foi possível entrar agora. Tente novamente.", bundle: bundleApresentacao)
            return nil
        }
    }

    public func entrarComGoogle() async -> DestinoCodigo? {
        guard !carregando, api.suportaLoginSocial else { return nil }
        let tentativa = UUID()
        tentativaAtual = tentativa
        carregando = true
        erro = nil

        defer {
            if tentativaAtual == tentativa {
                carregando = false
            }
        }

        do {
            let resultado = if let cliente = api.clienteGoogleDireto {
                try await concluirGoogleDireto(cliente: cliente, tentativa: tentativa)
            } else {
                try await concluirGooglePeloSupabase(tentativa: tentativa)
            }
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }

            return await resolverDestinoAposSocial(
                email: resultado.email ?? "",
                precisaDefinirSenha: resultado.precisaDefinirSenha,
                tentativa: tentativa
            )
        } catch is CancellationError {
            return nil
        } catch let erroSocial as ErroEntradaSocial {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            tratarErroSocial(erroSocial)
            return nil
        } catch {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            erro = String(localized: "Não foi possível entrar agora. Tente novamente.", bundle: bundleApresentacao)
            return nil
        }
    }

    /// O app fala direto com o Google; o endereço do Supabase não aparece para a pessoa.
    private func concluirGoogleDireto(cliente: ClienteGoogleIOS, tentativa: UUID) async throws -> ResultadoEntradaSocial {
        let transacao = try TransacaoGoogleDireta(cliente: cliente)
        let volta = try await provedorSocial.abrirSessaoWebOAuth(
            url: transacao.urlDeAutorizacao,
            esquemaCallback: cliente.esquemaDeVolta
        )
        try conferirTentativa(tentativa)
        return try await api.entrarComGoogleDireto(codigo: transacao.codigo(daVolta: volta), transacao: transacao)
    }

    private func concluirGooglePeloSupabase(tentativa: UUID) async throws -> ResultadoEntradaSocial {
        let verifier = try SegurancaOAuthSocial.gerarVerifierPKCE()
        let challenge = SegurancaOAuthSocial.desafioPKCES256(verifier)
        let txLocal = try SegurancaOAuthSocial.gerarState()
        var redirectComps = URLComponents(url: SegurancaOAuthSocial.urlCallbackPadrao, resolvingAgainstBaseURL: false)
        redirectComps?.queryItems = [URLQueryItem(name: "tx", value: txLocal)]
        let redirectTo = redirectComps?.url ?? SegurancaOAuthSocial.urlCallbackPadrao

        let inicio = try await api.iniciarLoginSocialPKCE(
            provedor: .google,
            redirectTo: redirectTo,
            codeChallenge: challenge
        )
        try conferirTentativa(tentativa)

        let callbackURL = try await provedorSocial.abrirSessaoWebOAuth(
            url: inicio.urlAutorizacao,
            esquemaCallback: SegurancaOAuthSocial.esquemaCallbackPadrao
        )
        try conferirTentativa(tentativa)

        let codigo = try SegurancaOAuthSocial.extrairCodigoDoCallback(
            url: callbackURL,
            esquemaEsperado: SegurancaOAuthSocial.esquemaCallbackPadrao,
            stateEsperado: txLocal
        ).get()

        return try await api.concluirLoginSocialPKCE(
            provedor: .google,
            transacaoID: inicio.transacaoID,
            codigo: codigo,
            verifier: verifier
        )
    }

    private func conferirTentativa(_ tentativa: UUID) throws {
        guard tentativaAtual == tentativa, !Task.isCancelled else { throw CancellationError() }
    }

    private func resolverDestinoAposSocial(
        email: String,
        precisaDefinirSenha: Bool,
        tentativa: UUID
    ) async -> DestinoCodigo? {
        do {
            let estadoAuth = try? await api.estadoAutenticacao()
            let exigeSenha = precisaDefinirSenha || (estadoAuth?.precisaDefinirSenha ?? false)
            let destino = try await DestinoDaConta.avaliar(api: api, emailParaCadastro: email)
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            senha = ""
            switch destino {
            case let .cadastro(emailCad):
                let proximo = DestinoCodigo.cadastro(email: emailCad ?? email)
                return exigeSenha ? .definirSenha(proximo) : proximo
            case .profissional:
                DestinoGuardado.salvar(.profissional)
                let proximo = DestinoCodigo.destino(.profissional)
                return exigeSenha ? .definirSenha(proximo) : proximo
            case .funcoesEHorarios:
                DestinoGuardado.salvar(.funcoesEHorarios)
                let proximo = DestinoCodigo.destino(.funcoesEHorarios)
                return exigeSenha ? .definirSenha(proximo) : proximo
            case .contratante:
                DestinoGuardado.salvar(.contratante)
                let proximo = DestinoCodigo.destino(.contratante)
                return exigeSenha ? .definirSenha(proximo) : proximo
            case let .contaSuspensa(situacao):
                return .destino(.contaSuspensa(situacao))
            case .definirSenhaObrigatoria:
                return .definirSenha(.destino(.profissional))
            }
        } catch is CancellationError {
            return nil
        } catch let erroApi as ErroDaApi {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            erro = MensagemDoErroAPI.texto(erroApi)
            return nil
        } catch {
            guard tentativaAtual == tentativa, !Task.isCancelled else { return nil }
            erro = String(localized: "Não foi possível entrar agora. Tente novamente.", bundle: bundleApresentacao)
            return nil
        }
    }

    private func tratarErroSocial(_ erroSocial: ErroEntradaSocial) {
        switch erroSocial {
        case .cancelado:
            erro = nil
        case .conflitoDeIdentidade:
            erro = String(
                localized: "Esta conta social não pôde ser vinculada automaticamente. Entre com seu e-mail e senha.",
                bundle: bundleApresentacao
            )
        case .limiteExcedido:
            erro = String(
                localized: "Muitas tentativas. Aguarde um minuto e tente novamente.",
                bundle: bundleApresentacao
            )
        case .rede:
            erro = String(
                localized: "Sem conexão no momento. Tente novamente em instantes.",
                bundle: bundleApresentacao
            )
        case .callbackInvalido, .tokenRecusadoNoAparelho, .provedorIndisponivel:
            erro = String(
                localized: "Não foi possível concluir a entrada agora. Tente novamente ou use e-mail e senha.",
                bundle: bundleApresentacao
            )
        }
    }

    /// A mensagem sai do código do erro, como no login por e-mail. No login por documento o aviso fixo do contrato
    /// (0.2.124: "em toda falha de login por documento") é ACRESCENTADO, como no Android e na Web, e não no lugar:
    /// o 401 segue idêntico para documento inexistente, senha errada e empate (anti-enumeração), e 429, sem rede e
    /// 5xx continuam dizendo o que são.
    private func tratarErroDeEntrada(_ erroApi: ErroDaApi, avisoDocumento: Bool = false) {
        let texto: String
        if erroApi.codigo == .naoAutenticado {
            texto = String(localized: "E-mail ou senha incorretos. Confira os dados ou toque em \"Esqueci minha senha\".", bundle: bundleApresentacao)
        } else {
            texto = MensagemDoErroAPI.texto(erroApi)
        }
        erro = avisoDocumento ? comAvisoDeDocumento(texto) : texto
    }

    private func comAvisoDeDocumento(_ texto: String) -> String {
        let aviso = String(localized: "Se mais de uma conta usa este documento, entre com o e-mail.", bundle: bundleApresentacao)
        return texto + " " + aviso
    }
}
