import Foundation
import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private let idDeTeste = "123456-abc123.apps.googleusercontent.com"
private let esquemaDeTeste = "com.googleusercontent.apps.123456-abc123"
private let agoraDeTeste = Date(timeIntervalSince1970: 1_800_000_000)

private func novaTransacao() throws -> TransacaoGoogleDireta {
    try TransacaoGoogleDireta(cliente: #require(ClienteGoogleIOS(id: idDeTeste)))
}

/// Token sintético, com assinatura de mentira: quem confere assinatura é o servidor.
private func tokenSintetico(_ transacao: TransacaoGoogleDireta, trocando trocas: [String: Any] = [:], sem ausente: String? = nil, agora: Date = agoraDeTeste) throws -> String {
    var conteudo: [String: Any] = [
        "iss": "https://accounts.google.com",
        "aud": idDeTeste,
        "azp": idDeTeste,
        "exp": Int(agora.timeIntervalSince1970) + 3600,
        "nonce": SegurancaOAuthSocial.sha256Hex(transacao.nonce),
        "email": "ana@frila.test",
    ]
    for (chave, valor) in trocas { conteudo[chave] = valor }
    if let ausente { conteudo[ausente] = nil }
    let base64 = try JSONSerialization.data(withJSONObject: conteudo).base64EncodedString()
        .replacing("+", with: "-").replacing("/", with: "_").replacing("=", with: "")
    return "eyJhbGciOiJSUzI1NiJ9.\(base64).assinatura"
}

@Suite("Entrada direta com o Google: pedido, volta e token")
struct TransacaoGoogleDiretaTests {
    @Test("O cliente só vale no formato do Google e dá o esquema invertido")
    func cliente() throws {
        let cliente = try #require(ClienteGoogleIOS(id: idDeTeste))
        #expect(cliente.esquemaDeVolta == esquemaDeTeste)
        #expect(cliente.urlDeVolta.absoluteString == "\(esquemaDeTeste):/oauth2redirect")
    }

    @Test("Valor vazio, não resolvido ou estranho não liga a entrada direta", arguments: [
        "", "$(FRILA_GOOGLE_CLIENT_ID_IOS)", ".apps.googleusercontent.com", "123456-abc123",
        "123/abc.apps.googleusercontent.com", "123 456.apps.googleusercontent.com",
    ])
    func clienteInvalido(id: String) {
        #expect(ClienteGoogleIOS(id: id) == nil)
        #expect(SupabaseApiCliente.clienteGoogleDireto(infoDictionary: ["FRILA_GOOGLE_CLIENT_ID_IOS": id]) == nil)
    }

    @Test("O app lê o cliente do Info.plist; sem a chave, não há entrada direta")
    func clienteDoInfoPlist() {
        #expect(SupabaseApiCliente.clienteGoogleDireto(infoDictionary: [:]) == nil)
        #expect(SupabaseApiCliente.clienteGoogleDireto(infoDictionary: ["FRILA_GOOGLE_CLIENT_ID_IOS": idDeTeste])?.id == idDeTeste)
    }

    @Test("O pedido vai ao Google só com openid e email, PKCE e o resumo do nonce")
    func pedido() throws {
        let transacao = try novaTransacao()
        let url = transacao.urlDeAutorizacao
        let itens = try #require(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        let campos = Dictionary(uniqueKeysWithValues: itens.map { ($0.name, $0.value ?? "") })

        #expect(url.host() == "accounts.google.com")
        #expect(campos == [
            "client_id": idDeTeste,
            "redirect_uri": "\(esquemaDeTeste):/oauth2redirect",
            "response_type": "code",
            "scope": "openid email",
            "state": transacao.state,
            "nonce": SegurancaOAuthSocial.sha256Hex(transacao.nonce),
            "code_challenge": SegurancaOAuthSocial.desafioPKCES256(transacao.verifier),
            "code_challenge_method": "S256",
            "prompt": "select_account",
        ])
        // O original do nonce e o verificador não saem do app nesta etapa.
        #expect(!url.absoluteString.contains(transacao.nonce))
        #expect(!url.absoluteString.contains(transacao.verifier))
        #expect(!url.absoluteString.contains("supabase"))
    }

    @Test("Cada tentativa tem state, nonce e verificador novos")
    func valoresNovos() throws {
        let (a, b) = (try novaTransacao(), try novaTransacao())
        #expect(Set([a.state, a.nonce, a.verifier, b.state, b.nonce, b.verifier]).count == 6)
    }

    @Test("Sem sorteio seguro do sistema, a tentativa não começa")
    func semSorteio() throws {
        let cliente = try #require(ClienteGoogleIOS(id: idDeTeste))
        #expect(throws: ErroEntradaSocial.provedorIndisponivel) {
            try TransacaoGoogleDireta(cliente: cliente, provedorBytes: { _ in nil })
        }
    }

    @Test("A volta certa entrega o código, já sem escape")
    func voltaCerta() throws {
        let transacao = try novaTransacao()
        let volta = try #require(URL(string: "\(esquemaDeTeste):/oauth2redirect?state=\(transacao.state)&code=4%2F0AbC-_x&scope=email%20openid"))
        #expect(try transacao.codigo(daVolta: volta) == "4/0AbC-_x")
    }

    @Test("Volta que não é deste pedido é recusada", arguments: [
        "\(esquemaDeTeste):/oauth2redirect?state=outro&code=4/0AbC",
        "\(esquemaDeTeste):/oauth2redirect?code=4/0AbC",
        "\(esquemaDeTeste):/oauth2redirect",
        "\(esquemaDeTeste):/oauth2redirect?state=STATE",
        "\(esquemaDeTeste):/oauth2redirect?state=STATE&state=STATE&code=4/0AbC",
        "\(esquemaDeTeste):/oauth2redirect?state=STATE&code=4/0AbC&code=4/0Outro",
        "\(esquemaDeTeste):/oauth2redirect?state=STATE&code=4%0A0AbC",
        "\(esquemaDeTeste):/outro?state=STATE&code=4/0AbC",
        "\(esquemaDeTeste)://site/oauth2redirect?state=STATE&code=4/0AbC",
        "frila-auth:/oauth2redirect?state=STATE&code=4/0AbC",
        // Cancelamento forjado, sem o state certo, também não passa.
        "\(esquemaDeTeste):/oauth2redirect?error=access_denied&state=outro",
    ])
    func voltaErrada(modelo: String) throws {
        let transacao = try novaTransacao()
        let volta = try #require(URL(string: modelo.replacing("STATE", with: transacao.state)))
        #expect(throws: ErroEntradaSocial.callbackInvalido) { try transacao.codigo(daVolta: volta) }
    }

    @Test("Recusar no Google é cancelar; outro erro do Google é indisponível", arguments: [
        ("access_denied", ErroEntradaSocial.cancelado), ("server_error", .provedorIndisponivel),
    ])
    func erroDoGoogle(codigo: String, esperado: ErroEntradaSocial) throws {
        let transacao = try novaTransacao()
        let volta = try #require(URL(string: "\(esquemaDeTeste):/oauth2redirect?error=\(codigo)&state=\(transacao.state)"))
        #expect(throws: esperado) { try transacao.codigo(daVolta: volta) }
    }

    @Test("O token certo passa, nas duas formas do emissor e sem azp")
    func tokenCerto() throws {
        let transacao = try novaTransacao()
        #expect(try transacao.aceita(idToken: tokenSintetico(transacao), agora: agoraDeTeste))
        #expect(try transacao.aceita(idToken: tokenSintetico(transacao, trocando: ["iss": "accounts.google.com"]), agora: agoraDeTeste))
        #expect(try transacao.aceita(idToken: tokenSintetico(transacao, sem: "azp"), agora: agoraDeTeste))
    }

    @Test("Emissor, destinatário, validade ou nonce errado: recusado", arguments: ["iss", "aud", "azp", "exp", "nonce"])
    func tokenErrado(campo: String) throws {
        let transacao = try novaTransacao()
        let errados: [String: Any] = [
            "iss": "https://accounts.google.com.exemplo.test",
            "aud": "999-outro.apps.googleusercontent.com",
            "azp": "999-outro.apps.googleusercontent.com",
            // Vencido há mais que a folga do relógio.
            "exp": Int(agoraDeTeste.timeIntervalSince1970 - TransacaoGoogleDireta.folgaDoRelogio),
            // O original, em vez do resumo.
            "nonce": transacao.nonce,
        ]
        let errado = try #require(errados[campo])
        #expect(try !transacao.aceita(idToken: tokenSintetico(transacao, trocando: [campo: errado]), agora: agoraDeTeste))
        if campo != "azp" {
            #expect(try !transacao.aceita(idToken: tokenSintetico(transacao, sem: campo), agora: agoraDeTeste))
        }
    }

    @Test("Relógio do aparelho adiantado até 5 minutos: o token ainda vale; além disso, não")
    func relogioAdiantado() throws {
        let transacao = try novaTransacao()
        // Token emitido agora, com validade de 1 h, num aparelho com o relógio adiantado.
        let token = try tokenSintetico(transacao)
        let exp = agoraDeTeste.addingTimeInterval(3600)
        #expect(transacao.aceita(idToken: token, agora: exp.addingTimeInterval(4 * 60 + 59)))
        #expect(!transacao.aceita(idToken: token, agora: exp.addingTimeInterval(5 * 60)))
    }

    @Test("Token de outra tentativa, ou que nem é token, é recusado")
    func tokenAlheio() throws {
        let transacao = try novaTransacao()
        #expect(try !transacao.aceita(idToken: tokenSintetico(novaTransacao()), agora: agoraDeTeste))
        for lixo in ["", "a.b", "a.b.c", "a..c", "a.b.c.d", String(repeating: "a", count: 9000)] {
            #expect(!transacao.aceita(idToken: lixo, agora: agoraDeTeste))
        }
    }
}

@Suite("Entrada direta com o Google: tela", .serialized)
@MainActor
struct EntradaGoogleDiretaViewModelTests {
    @Test("Com o cliente no build, abre o Google direto e não pede nada ao Supabase antes")
    func direto() async throws {
        let api = ApiGoogleDireto()
        let ui = NavegadorDeMentira { url, esquema in
            #expect(url.host() == "accounts.google.com")
            #expect(esquema == esquemaDeTeste)
            return try voltaDoGoogle(para: url)
        }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)

        #expect(await vm.entrarComGoogle() == .cadastro(email: "ana@frila.test"))
        #expect(api.codigos == ["cod-google-1"])
        #expect(!api.passouPeloSupabase)
        #expect(vm.erro == nil)
        #expect(!vm.carregando)
    }

    @Test("Cada toque no botão usa state e nonce novos")
    func tentativasNovas() async throws {
        let api = ApiGoogleDireto()
        let ui = NavegadorDeMentira { url, _ in try voltaDoGoogle(para: url) }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)
        _ = await vm.entrarComGoogle()
        _ = await vm.entrarComGoogle()
        #expect(api.transacoes.count == 2)
        #expect(Set(api.transacoes.flatMap { [$0.state, $0.nonce, $0.verifier] }).count == 6)
    }

    @Test("Fechar a janela ou recusar no Google volta à tela sem erro", arguments: [true, false])
    func cancelar(fechouAJanela: Bool) async {
        let api = ApiGoogleDireto()
        let ui = NavegadorDeMentira { url, _ in
            if fechouAJanela { throw ErroEntradaSocial.cancelado }
            return try voltaDoGoogle(para: url, resposta: "error=access_denied")
        }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)
        #expect(await vm.entrarComGoogle() == nil)
        #expect(vm.erro == nil)
        #expect(!vm.carregando)
        #expect(api.codigos.isEmpty)
    }

    @Test("Quem saiu da tela com o Google aberto não entra depois: o código que volta não é trocado")
    func tentativaAbandonada() async {
        let api = ApiGoogleDireto()
        var sair: () -> Void = {}
        let ui = NavegadorDeMentira { url, _ in
            sair()
            return try voltaDoGoogle(para: url)
        }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)
        sair = { vm.cancelarTentativaAtual() }
        #expect(await vm.entrarComGoogle() == nil)
        #expect(api.codigos.isEmpty)
        #expect(vm.erro == nil)
    }

    @Test("Volta com state de outro pedido mostra a mensagem de hoje e não troca o código")
    func stateErrado() async {
        let api = ApiGoogleDireto()
        let ui = NavegadorDeMentira { _, esquema in
            try #require(URL(string: "\(esquema):/oauth2redirect?state=forjado&code=cod-forjado"))
        }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)
        #expect(await vm.entrarComGoogle() == nil)
        #expect(vm.erro == "Não foi possível concluir a entrada agora. Tente novamente ou use e-mail e senha.")
        #expect(api.codigos.isEmpty)
    }

    @Test("Token recusado no aparelho mostra a mesma mensagem de hoje")
    func tokenRecusadoNaTela() async throws {
        let api = ApiGoogleDireto()
        api.falha = .tokenRecusadoNoAparelho
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: NavegadorDeMentira { url, _ in try voltaDoGoogle(para: url) })
        #expect(await vm.entrarComGoogle() == nil)
        #expect(vm.erro == "Não foi possível concluir a entrada agora. Tente novamente ou use e-mail e senha.")
    }

    @Test("Com o login social desligado, o cliente no build não mostra nem abre nada")
    func desligado() async {
        let api = ApiGoogleDireto()
        api.ligado = false
        let ui = NavegadorDeMentira { _, _ in throw ErroEntradaSocial.provedorIndisponivel }
        let vm = EntradaComSenhaViewModel(api: api, provedorSocial: ui)
        #expect(!vm.mostrarLoginSocial)
        #expect(await vm.entrarComGoogle() == nil)
        #expect(ui.aberturas == 0)
    }
}

@Suite("Entrada direta com o Google: rede", .serialized)
struct EntradaGoogleDiretaRedeTests {
    private func cliente() -> SupabaseApiCliente {
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [RedeDeMentira.self]
        return SupabaseApiCliente(
            url: URL(string: "https://dev.frila.test")!,
            chavePublicavel: "anon-test-key",
            telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao),
            armazenamentoDaSessao: ArmazenamentoDeSessaoEmMemoria()
        )
    }

    @Test("Troca o código sem segredo e entrega o id_token com o nonce original à autenticar-social")
    func caminhoInteiro() async throws {
        let transacao = try novaTransacao()
        let idToken = try tokenSintetico(transacao, agora: .now)
        RedeDeMentira.preparar { req in
            switch req.url?.host() {
            case "oauth2.googleapis.com":
                return (200, #"{"access_token":"nao-usar","refresh_token":"nao-usar","id_token":"\#(idToken)"}"#)
            default:
                if req.url?.path() == "/functions/v1/autenticar-social" { return (409, #"{"code":"conflito_identidade"}"#) }
                return (500, "{}")
            }
        }
        // A conclusão (sessão e destino) é a mesma da Apple e do fluxo pkce, já coberta em LoginSocialTests.
        await #expect(throws: ErroEntradaSocial.conflitoDeIdentidade) {
            try await cliente().entrarComGoogleDireto(codigo: "4/0A+b c", transacao: transacao)
        }

        let pedidos = RedeDeMentira.pedidos
        try #require(pedidos.count == 2)
        #expect(pedidos[0].url == "https://oauth2.googleapis.com/token")
        #expect(pedidos[0].corpo == [
            "client_id=\(idDeTeste)",
            "code=4%2F0A%2Bb%20c",
            "code_verifier=\(transacao.verifier)",
            "grant_type=authorization_code",
            "redirect_uri=\(esquemaDeTeste)%3A%2Foauth2redirect",
        ].joined(separator: "&"))

        #expect(pedidos[1].url == "https://dev.frila.test/functions/v1/autenticar-social")
        let envio = try #require(try JSONSerialization.jsonObject(with: Data(pedidos[1].corpo.utf8)) as? [String: String])
        #expect(envio == [
            "provedor": "google", "fluxo": "id_token", "plataforma": "ios", "id_token": idToken, "nonce": transacao.nonce,
        ])
    }

    @Test("Token que não é deste pedido não chega ao servidor")
    func tokenRecusado() async throws {
        let transacao = try novaTransacao()
        let alheio = try tokenSintetico(novaTransacao(), agora: .now)
        RedeDeMentira.preparar { _ in (200, #"{"id_token":"\#(alheio)"}"#) }
        await #expect(throws: ErroEntradaSocial.tokenRecusadoNoAparelho) {
            try await cliente().entrarComGoogleDireto(codigo: "cod-1234", transacao: transacao)
        }
        #expect(RedeDeMentira.pedidos.map(\.url) == ["https://oauth2.googleapis.com/token"])
    }

    @Test("Google recusa, responde sem token ou a rede cai: erro conhecido, sem chamar o servidor", arguments: [
        (400, #"{"error":"invalid_grant"}"#, ErroEntradaSocial.provedorIndisponivel),
        (200, #"{"access_token":"x"}"#, .provedorIndisponivel),
        (nil, "", .rede),
    ] as [(Int?, String, ErroEntradaSocial)])
    func falhaNaTroca(status: Int?, corpo: String, esperado: ErroEntradaSocial) async throws {
        let transacao = try novaTransacao()
        RedeDeMentira.preparar { _ in
            guard let status else { throw URLError(.notConnectedToInternet) }
            return (status, corpo)
        }
        await #expect(throws: esperado) {
            try await cliente().entrarComGoogleDireto(codigo: "cod-1234", transacao: transacao)
        }
        #expect(RedeDeMentira.pedidos.count == 1)
    }
}

private func voltaDoGoogle(para pedido: URL, resposta: String = "code=cod-google-1") throws -> URL {
    let itens = URLComponents(url: pedido, resolvingAgainstBaseURL: false)?.queryItems
    let state = try #require(itens?.first { $0.name == "state" }?.value)
    return try #require(URL(string: "\(esquemaDeTeste):/oauth2redirect?state=\(state)&\(resposta)"))
}

@MainActor
private final class NavegadorDeMentira: ProvedorUIAutenticacaoSocial {
    private let responder: (URL, String) throws -> URL
    private(set) var aberturas = 0

    init(responder: @escaping (URL, String) throws -> URL) {
        self.responder = responder
    }

    func solicitarApple(nonceSha256: String) async throws -> CredencialAppleNativa {
        throw ErroEntradaSocial.provedorIndisponivel
    }

    func abrirSessaoWebOAuth(url: URL, esquemaCallback: String) async throws -> URL {
        aberturas += 1
        return try responder(url, esquemaCallback)
    }
}

private final class ApiGoogleDireto: ApiClienteEncaminhador, @unchecked Sendable {
    var ligado = true
    var falha: ErroEntradaSocial?
    private(set) var codigos: [String] = []
    private(set) var transacoes: [TransacaoGoogleDireta] = []
    private(set) var passouPeloSupabase = false

    init() {
        // Primeiro acesso: o destino é o cadastro, que não grava nada no UserDefaults que outras suítes leem.
        super.init(base: ApiClienteEmMemoria(cenario: .primeiroAcesso, sessaoAtivaInicial: false))
    }

    override var suportaLoginSocial: Bool { ligado }
    override var clienteGoogleDireto: ClienteGoogleIOS? { ClienteGoogleIOS(id: idDeTeste) }

    override func entrarComGoogleDireto(codigo: String, transacao: TransacaoGoogleDireta) async throws -> ResultadoEntradaSocial {
        codigos.append(codigo)
        transacoes.append(transacao)
        if let falha { throw falha }
        return ResultadoEntradaSocial(provedor: .google, email: "ana@frila.test")
    }

    override func iniciarLoginSocialPKCE(provedor: ProvedorSocial, redirectTo: URL, codeChallenge: String) async throws -> InicioOAuthPKCE {
        passouPeloSupabase = true
        throw ErroEntradaSocial.provedorIndisponivel
    }
}

private final class RedeDeMentira: URLProtocol {
    struct Pedido { let url: String; let corpo: String }
    nonisolated(unsafe) private static var responder: ((URLRequest) throws -> (Int, String))?
    nonisolated(unsafe) private(set) static var pedidos: [Pedido] = []

    static func preparar(_ responder: @escaping (URLRequest) throws -> (Int, String)) {
        pedidos = []
        self.responder = responder
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        Self.pedidos.append(Pedido(url: request.url?.absoluteString ?? "", corpo: Self.corpo(de: request)))
        do {
            guard let responder = Self.responder, let url = request.url else { throw URLError(.badURL) }
            let (status, corpo) = try responder(request)
            guard let resposta = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil) else {
                throw URLError(.badServerResponse)
            }
            client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(corpo.utf8))
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    private static func corpo(de pedido: URLRequest) -> String {
        guard let entrada = pedido.httpBodyStream else { return String(decoding: pedido.httpBody ?? Data(), as: UTF8.self) }
        entrada.open()
        defer { entrada.close() }
        var dados = Data()
        var bloco = [UInt8](repeating: 0, count: 4096)
        while case let lidos = entrada.read(&bloco, maxLength: bloco.count), lidos > 0 { dados.append(bloco, count: lidos) }
        return String(decoding: dados, as: UTF8.self)
    }
}
