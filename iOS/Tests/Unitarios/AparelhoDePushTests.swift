@testable import FrilaDados
import Foundation
import FrilaDominio
import FrilaInfraestrutura
import Testing

private enum Tokens {
    /// O mesmo das fixtures `requisicao-registrar-dispositivo` e `requisicao-remover-dispositivo`.
    static let aparelho = "token-fcm-de-exemplo-0001"
    static let novo = "token-fcm-de-exemplo-0002"
}

private let outraConta = UUID(uuidString: "10000000-0000-0000-0000-0000000000ff")!

// MARK: - Dublê em memória

@Suite("Dispositivo no dublê em memória, como o backend responde (#162)")
struct DispositivoEmMemoriaTests {
    private let agora = Date(timeIntervalSince1970: 1_790_000_000)

    @Test("Registrar devolve a plataforma, a data e o vínculo, e o token passa a ser da conta")
    func registra() async throws {
        let api = ApiClienteEmMemoria(relogio: RelogioFixo(agora: agora))
        let dispositivo = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho)

        let contaID = try await api.minhaConta().id
        let vinculoID = try #require(await api.vinculoDoDispositivo(tokenFCM: Tokens.aparelho))
        #expect(dispositivo == Dispositivo(plataforma: .ios, atualizadoEm: agora, vinculoID: vinculoID))
        #expect(await api.donoDoDispositivo(tokenFCM: Tokens.aparelho) == contaID)
    }

    @Test("O vinculo_id segue o contrato 0.2.30: o mesmo no registro repetido, novo na troca de dono e depois de remover")
    func vinculo() async throws {
        let api = ApiClienteEmMemoria()
        let primeiro = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho).vinculoID
        #expect(primeiro != nil)
        #expect(try await api.registrarDispositivo(tokenFCM: Tokens.aparelho).vinculoID == primeiro)

        await api.registrarDispositivo(tokenFCM: Tokens.aparelho, deOutraConta: outraConta)
        let depoisDaTroca = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho).vinculoID
        #expect(depoisDaTroca != nil)
        #expect(depoisDaTroca != primeiro)

        try await api.removerDispositivo(tokenFCM: Tokens.aparelho)
        #expect(await api.vinculoDoDispositivo(tokenFCM: Tokens.aparelho) == nil)
        let depoisDeRemover = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho).vinculoID
        #expect(depoisDeRemover != nil)
        #expect(depoisDeRemover != depoisDaTroca)
    }

    @Test("Token em branco é campo obrigatório, e com menos de 20 caracteres, campo inválido", arguments: [
        ("   ", CodigoErroAPI.campoObrigatorio),
        ("curto-demais", CodigoErroAPI.campoInvalido),
    ])
    func recusaToken(token: String, codigo: CodigoErroAPI) async throws {
        let api = ApiClienteEmMemoria()
        do {
            _ = try await api.registrarDispositivo(tokenFCM: token)
            Issue.record("o registro devia ter sido recusado")
        } catch let erro as ErroDaApi {
            #expect(erro.codigo == codigo)
            #expect(erro.detalhes == "token_fcm")
        }
    }

    @Test("Sem conta, registrar e remover são 401")
    func semConta() async throws {
        let api = ApiClienteEmMemoria(cenario: .primeiroAcesso)
        await #expect(throws: ErroDaApi(codigo: .naoAutenticado)) { _ = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho) }
        await #expect(throws: ErroDaApi(codigo: .naoAutenticado)) { try await api.removerDispositivo(tokenFCM: Tokens.aparelho) }
    }

    @Test("Sem rede, registrar e remover falham como falta de rede")
    func semRede() async throws {
        let api = ApiClienteEmMemoria(cenario: .semRede)
        await #expect(throws: ErroDaApi(codigo: .semRede)) { _ = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho) }
        await #expect(throws: ErroDaApi(codigo: .semRede)) { try await api.removerDispositivo(tokenFCM: Tokens.aparelho) }
    }

    @Test("O token que era de outra conta passa para quem registrou: troca de conta no mesmo iPhone")
    func trocaDeDono() async throws {
        let api = ApiClienteEmMemoria()
        await api.registrarDispositivo(tokenFCM: Tokens.aparelho, deOutraConta: outraConta)

        _ = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho)

        let contaID = try await api.minhaConta().id
        #expect(await api.donoDoDispositivo(tokenFCM: Tokens.aparelho) == contaID)
    }

    @Test("Remover só tira o token da própria conta, e repetir ou mandar token curto não é erro")
    func remove() async throws {
        let api = ApiClienteEmMemoria()
        await api.registrarDispositivo(tokenFCM: Tokens.novo, deOutraConta: outraConta)
        _ = try await api.registrarDispositivo(tokenFCM: Tokens.aparelho)

        try await api.removerDispositivo(tokenFCM: Tokens.novo)
        try await api.removerDispositivo(tokenFCM: Tokens.aparelho)
        try await api.removerDispositivo(tokenFCM: Tokens.aparelho)
        try await api.removerDispositivo(tokenFCM: "curto")

        #expect(await api.donoDoDispositivo(tokenFCM: Tokens.novo) == outraConta)
        #expect(await api.donoDoDispositivo(tokenFCM: Tokens.aparelho) == nil)
    }
}

// MARK: - Contrato

@Suite("Contrato do dispositivo: registrar_dispositivo e remover_dispositivo")
struct ContratoDoDispositivoTests {
    @Test("Os corpos e a resposta batem com as fixtures do contrato")
    func fixtures() throws {
        #expect(try ContratoTests.objeto(ContratoAPI.RegistrarDispositivo(tokenFCM: Tokens.aparelho)) == ContratoTests.fixture("requisicao-registrar-dispositivo"))
        #expect(try ContratoTests.objeto(ContratoAPI.RemoverDispositivo(tokenFCM: Tokens.aparelho)) == ContratoTests.fixture("requisicao-remover-dispositivo"))

        let dispositivo = try FixturesDoContrato.carregar("dispositivo", como: ContratoAPI.DispositivoDTO.self).dominio()
        let atualizadoEm = try #require(ContratoAPI.instante("2026-10-10T01:22:00Z"))
        let vinculoID = try #require(UUID(uuidString: "4d2f6c1a-9b3e-4e7a-8c5d-2f1b0a9e8d7c"))
        #expect(dispositivo == Dispositivo(plataforma: .ios, atualizadoEm: atualizadoEm, vinculoID: vinculoID))
    }

    @Test("O servidor anterior à 0.2.30 não devolve vinculo_id, e a resposta continua legível")
    func semVinculo() throws {
        let dados = Data(#"{"plataforma":"ios","atualizado_em":"2026-10-10T01:22:00Z"}"#.utf8)
        let dispositivo = try ContratoAPI.decodificador().decode(ContratoAPI.DispositivoDTO.self, from: dados).dominio()
        #expect(dispositivo.vinculoID == nil)
    }

    private func cliente(_ protocolo: URLProtocol.Type) throws -> SupabaseApiCliente {
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [protocolo]
        return SupabaseApiCliente(
            url: try #require(URL(string: "https://frila-teste.supabase.co")),
            chavePublicavel: "sb_publishable_teste",
            telemetria: TelemetryNula(),
            sessaoHTTP: URLSession(configuration: configuracao)
        )
    }

    @Test("registrar_dispositivo manda o token e a plataforma ios, e lê o dispositivo")
    func registrar() async throws {
        let dispositivo = try await cliente(BackendDoDispositivo.self).registrarDispositivo(tokenFCM: Tokens.aparelho)

        #expect(dispositivo.plataforma == .ios)
        #expect(try BackendDoDispositivo.recebido(em: "registrar_dispositivo") == ContratoTests.fixture("requisicao-registrar-dispositivo"))
    }

    @Test("remover_dispositivo manda o token e aceita removido falso, que não é erro")
    func remover() async throws {
        try await cliente(BackendDoDispositivo.self).removerDispositivo(tokenFCM: Tokens.aparelho)

        #expect(try BackendDoDispositivo.recebido(em: "remover_dispositivo") == ContratoTests.fixture("requisicao-remover-dispositivo"))
    }

    @Test("O 422 do token curto chega tipado, com o campo no detalhe (contrato 0.2.26)")
    func recusa() async throws {
        do {
            _ = try await cliente(RecusaDoDispositivo.self).registrarDispositivo(tokenFCM: "curto")
            Issue.record("o registro devia ter sido recusado")
        } catch let erro as ErroDaApi {
            #expect(erro.codigo == .campoInvalido)
            #expect(erro.detalhes == "token_fcm")
        }
    }
}

/// A URLSession entrega o corpo ao URLProtocol como stream, e não em `httpBody`.
private func corpoEnviado(em request: URLRequest) -> Data? {
    if let corpo = request.httpBody { return corpo }
    guard let stream = request.httpBodyStream else { return nil }
    stream.open()
    defer { stream.close() }
    var dados = Data()
    var buffer = [UInt8](repeating: 0, count: 4_096)
    while stream.hasBytesAvailable {
        let lidos = stream.read(&buffer, maxLength: buffer.count)
        guard lidos > 0 else { break }
        dados.append(buffer, count: lidos)
    }
    return dados
}

private func responder(_ protocolo: URLProtocol, status: Int, corpo: Data) {
    guard let url = protocolo.request.url else { return }
    let resposta = HTTPURLResponse(
        url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"]
    )!
    protocolo.client?.urlProtocol(protocolo, didReceive: resposta, cacheStoragePolicy: .notAllowed)
    protocolo.client?.urlProtocol(protocolo, didLoad: corpo)
    protocolo.client?.urlProtocolDidFinishLoading(protocolo)
}

/// Responde às duas RPCs do dispositivo como o contrato descreve e guarda o corpo recebido por rota.
private final class BackendDoDispositivo: URLProtocol {
    private static let trava = NSLock()
    nonisolated(unsafe) private static var corpos: [String: Data] = [:]

    static func recebido(em rota: String) throws -> NSDictionary {
        let dados = try #require(trava.withLock { corpos[rota] })
        return try #require(JSONSerialization.jsonObject(with: dados) as? NSDictionary)
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let rota = request.url?.lastPathComponent ?? ""
        let resposta: Data? = switch rota {
        case "registrar_dispositivo": try? FixturesDoContrato.dados("dispositivo")
        case "remover_dispositivo": Data(#"{"removido":false}"#.utf8)
        default: nil
        }
        guard request.httpMethod == "POST", let resposta else {
            return responder(self, status: 500, corpo: Data("{}".utf8))
        }
        if let corpo = corpoEnviado(em: request) { Self.trava.withLock { Self.corpos[rota] = corpo } }
        responder(self, status: 200, corpo: resposta)
    }

    override func stopLoading() {}
}

private final class RecusaDoDispositivo: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let envelope = EnvelopeErroAPI(code: "campo_invalido", message: "campo_invalido", details: "token_fcm", hint: nil)
        guard let corpo = try? JSONEncoder().encode(envelope) else {
            return responder(self, status: 500, corpo: Data("{}".utf8))
        }
        responder(self, status: 422, corpo: corpo)
    }

    override func stopLoading() {}
}

// MARK: - Ciclo de vida do token

/// Segura uma chamada até o teste liberar, para pôr outra operação na fila atrás dela.
private actor Portao {
    private var aberto = false
    private var esperando: [CheckedContinuation<Void, Never>] = []
    private var chegou: [CheckedContinuation<Void, Never>] = []
    private var chegadas = 0

    func passar() async {
        chegadas += 1
        chegou.forEach { $0.resume() }
        chegou = []
        if aberto { return }
        await withCheckedContinuation { esperando.append($0) }
    }

    /// Volta quando alguém já está parado no portão.
    func alguemChegou() async {
        if chegadas > 0 { return }
        await withCheckedContinuation { chegou.append($0) }
    }

    func abrir() {
        aberto = true
        esperando.forEach { $0.resume() }
        esperando = []
    }
}

/// O dublê do contrato, anotando a ordem do que chega ao servidor e podendo cortar a rede.
private final class ApiDoAparelho: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _chamadas: [String] = []
    private var _semRede = false
    private var _semVinculo = false
    private var _portao: Portao?

    var chamadas: [String] { trava.withLock { _chamadas } }
    var semRede: Bool {
        get { trava.withLock { _semRede } }
        set { trava.withLock { _semRede = newValue } }
    }
    /// O servidor anterior à 0.2.30: a resposta do registro vem sem `vinculo_id`.
    var semVinculo: Bool {
        get { trava.withLock { _semVinculo } }
        set { trava.withLock { _semVinculo = newValue } }
    }
    /// Com portão, `registrarDispositivo` só responde depois de ele abrir.
    var portao: Portao? {
        get { trava.withLock { _portao } }
        set { trava.withLock { _portao = newValue } }
    }

    func anotar(_ chamada: String) { trava.withLock { _chamadas.append(chamada) } }
    func esquecerChamadas() { trava.withLock { _chamadas = [] } }
    private func exigirRede() throws { if semRede { throw ErroDaApi(codigo: .semRede) } }

    override func registrarDispositivo(tokenFCM: String) async throws -> Dispositivo {
        anotar("registrar \(tokenFCM)")
        await portao?.passar()
        try exigirRede()
        let dispositivo = try await base.registrarDispositivo(tokenFCM: tokenFCM)
        guard semVinculo else { return dispositivo }
        return Dispositivo(plataforma: dispositivo.plataforma, atualizadoEm: dispositivo.atualizadoEm)
    }

    override func removerDispositivo(tokenFCM: String) async throws {
        anotar("remover \(tokenFCM)")
        try exigirRede()
        try await base.removerDispositivo(tokenFCM: tokenFCM)
    }

    /// Como o cliente real: tira o aparelho antes de encerrar a sessão, e sem rede a remoção falha
    /// em silêncio. Não chama o `sair` do dublê, que limpa o destino guardado, global: os testes
    /// que dependem dele rodam em paralelo com estes.
    override func sair(tokenFCM: String?) async {
        anotar("sair \(tokenFCM ?? "sem token")")
        if let tokenFCM, !semRede { try? await base.removerDispositivo(tokenFCM: tokenFCM) }
    }
}

/// O canal do push anotando, na mesma lista do servidor, a ordem do que pede ao sistema.
private struct CanalAnotado: CanalDePush {
    private let api: ApiDoAparelho
    private let aoAtivar: @Sendable () async -> Void

    init(_ api: ApiDoAparelho, aoAtivar: @escaping @Sendable () async -> Void = {}) {
        self.api = api
        self.aoAtivar = aoAtivar
    }

    func ativar() async {
        api.anotar("canal: ativar")
        await aoAtivar()
    }
    func limparEntregues() async { api.anotar("canal: limpar") }
    func suspenderEntrega() async { api.anotar("canal: suspender") }
    func descartarEntregues(antesDe instante: Date) async { api.anotar("canal: descartar") }
}

private final class RelogioAjustavel: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var instante: Date
    init(_ instante: Date) { self.instante = instante }
    var agora: Date { trava.withLock { instante } }
    func avancar(_ segundos: TimeInterval) { trava.withLock { instante = instante.addingTimeInterval(segundos) } }
}

private struct ObservadorDeUmEncerramento: ObservadorDeSessao {
    func encerramentos() -> AsyncStream<Void> {
        AsyncStream { continuacao in
            continuacao.yield()
            continuacao.finish()
        }
    }
}

@Suite("Ciclo de vida do token de push neste aparelho (#162)")
struct AparelhoDePushTests {
    private let api = ApiDoAparelho()
    private let guardado = ArmazenamentoDoAparelhoEmMemoria()
    private let compartilhado = ArmazenamentoDoVinculoCompartilhadoEmMemoria()
    private let relogio = RelogioAjustavel(Date(timeIntervalSince1970: 1_790_000_000))

    private func aparelho() -> AparelhoDePush {
        AparelhoDePush(api: api, armazenamento: guardado, vinculoCompartilhado: compartilhado, relogio: relogio)
    }

    /// O vínculo como o aparelho o guarda depois do registro: o `vinculo_id` é o que o dublê deu ao
    /// token (contrato 0.2.30), e `desde` é o relógio daqui.
    private func vinculo(_ contaID: UUID, desde: Date, token: String = Tokens.aparelho) async -> VinculoDoAparelho {
        VinculoDoAparelho(contaID: contaID, desde: desde, vinculoID: await api.base.vinculoDoDispositivo(tokenFCM: token))
    }

    /// O destino guardado é global (`UserDefaults.standard`): estes testes não o limpam, para não
    /// atropelar os que dependem dele e rodam em paralelo.
    private func saida(_ aparelho: AparelhoDePush, canal: (any CanalDePush)? = nil) -> SaidaDaConta {
        SaidaDaConta(api: api, armazenamento: nil, aparelho: aparelho, canal: canal, limparDestino: {})
    }

    private func conta() async throws -> UUID { try await api.minhaConta().id }
    private func dono(_ token: String) async -> UUID? { await api.base.donoDoDispositivo(tokenFCM: token) }

    @Test("Sem token do FCM não há o que registrar, e nada vai ao servidor")
    func semToken() async throws {
        let registro = await aparelho().registrar(para: try await conta())

        #expect(registro == .semToken)
        #expect(api.chamadas.isEmpty)
        #expect(guardado.ler() == nil)
    }

    @Test("O token que chega antes da entrada fica guardado, e a entrada o registra para a conta")
    func tokenAntesDaEntrada() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()

        #expect(await aparelho.receber(token: Tokens.aparelho) == .semConta)
        #expect(api.chamadas.isEmpty)

        let registro = await aparelho.registrar(para: contaID)
        let vinculo = await vinculo(contaID, desde: relogio.agora)
        #expect(vinculo.vinculoID != nil)
        #expect(registro == .registrado(vinculo))
        #expect(await dono(Tokens.aparelho) == contaID)
        #expect(await aparelho.vinculo() == vinculo)
        #expect(guardado.ler() == AparelhoGuardado(token: Tokens.aparelho, vinculo: vinculo))
        // O App Group recebe só o vinculo_id, para a extensão de notificação (#253).
        #expect(compartilhado.ler() == vinculo.vinculoID)
    }

    @Test("O token que chega depois da entrada é registrado na hora para quem entrou")
    func tokenDepoisDaEntrada() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        #expect(await aparelho.registrar(para: contaID) == .semToken)

        let registro = await aparelho.receber(token: Tokens.aparelho)

        #expect(registro == .registrado(await vinculo(contaID, desde: relogio.agora)))
        #expect(await dono(Tokens.aparelho) == contaID)
    }

    @Test("A cada abertura o registro é reenviado, e o aparelho continua da conta desde a primeira vez")
    func reabertura() async throws {
        let contaID = try await conta()
        let desde = relogio.agora
        let primeira = aparelho()
        await primeira.receber(token: Tokens.aparelho)
        await primeira.registrar(para: contaID)

        // Outra abertura do app: instância nova, o mesmo guardado, e o FCM entrega o mesmo token.
        relogio.avancar(86_400)
        let segunda = aparelho()
        let vinculo = await vinculo(contaID, desde: desde)
        #expect(await segunda.vinculo() == vinculo)
        // O registro repetido pela mesma conta devolve o mesmo vinculo_id (contrato 0.2.30).
        #expect(await segunda.registrar(para: contaID) == .registrado(vinculo))
        #expect(await segunda.receber(token: Tokens.aparelho) == .registrado(vinculo))

        #expect(api.chamadas == ["registrar \(Tokens.aparelho)", "registrar \(Tokens.aparelho)"])
    }

    @Test("Reinstalação do app: com armazenamento limpo e novo token, o aparelho registra para a conta e atualiza o dono")
    func reinstalacaoComNovoToken() async throws {
        let contaID = try await conta()
        let primeira = aparelho()
        await primeira.receber(token: Tokens.aparelho)
        let registroInicial = await primeira.registrar(para: contaID)
        let vinculoInicial = await vinculo(contaID, desde: relogio.agora)
        #expect(registroInicial == .registrado(vinculoInicial))
        #expect(await dono(Tokens.aparelho) == contaID)
        #expect(api.chamadas == ["registrar \(Tokens.aparelho)"])

        // Simulação de reinstalação: novo AparelhoDePush inicializado com armazenamento em memória limpo.
        relogio.avancar(86_400)
        let guardadoAposReinstalacao = ArmazenamentoDoAparelhoEmMemoria()
        let compartilhadoAposReinstalacao = ArmazenamentoDoVinculoCompartilhadoEmMemoria()
        let reinstalado = AparelhoDePush(
            api: api,
            armazenamento: guardadoAposReinstalacao,
            vinculoCompartilhado: compartilhadoAposReinstalacao,
            relogio: relogio
        )

        // Chegada de novo token do FCM após reinstalação e chamada de registrar.
        #expect(await reinstalado.receber(token: Tokens.novo) == .semConta)
        let registro = await reinstalado.registrar(para: contaID)

        let vinculoNovo = await vinculo(contaID, desde: relogio.agora, token: Tokens.novo)
        #expect(registro == .registrado(vinculoNovo))
        #expect(await reinstalado.vinculo() == vinculoNovo)
        #expect(await dono(Tokens.novo) == contaID)
        #expect(guardadoAposReinstalacao.ler() == AparelhoGuardado(token: Tokens.novo, vinculo: vinculoNovo))
        #expect(compartilhadoAposReinstalacao.ler() == vinculoNovo.vinculoID)
        #expect(api.chamadas.contains("registrar \(Tokens.novo)"))
    }

    @Test("Sair da conta manda o token guardado, e não nil: o aparelho sai do servidor antes de a sessão acabar")
    func saida() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)

        await saida(aparelho).sair()

        #expect(api.chamadas.last == "sair \(Tokens.aparelho)")
        #expect(await dono(Tokens.aparelho) == nil)
        #expect(await aparelho.vinculo() == nil)
        // O token é do aparelho: fica guardado para a próxima conta que entrar, com a conta de quem saiu.
        #expect(guardado.ler() == AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: contaID))
        // Sem vínculo, o App Group fica vazio: a extensão trata o push com vinculo_id como de outra conta.
        #expect(compartilhado.ler() == nil)
    }

    @Test("Troca de conta no mesmo iPhone: quem entra vira a dona do token, com um vínculo que começa na entrada")
    func trocaDeConta() async throws {
        // A conta anterior saiu sem rede: o servidor ainda acha que o aparelho é dela.
        let antes = relogio.agora
        await api.base.registrarDispositivo(tokenFCM: Tokens.aparelho, deOutraConta: outraConta)
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil))
        relogio.avancar(600)

        let aparelho = aparelho()
        let contaID = try await conta()
        let registro = await aparelho.registrar(para: contaID)

        #expect(registro == .registrado(await vinculo(contaID, desde: antes.addingTimeInterval(600))))
        #expect(await dono(Tokens.aparelho) == contaID)
    }

    @Test("O vínculo guardado de outra conta nunca é herdado: o da conta que entra começa do zero")
    func vinculoDeOutraConta() async throws {
        let antigo = VinculoDoAparelho(contaID: outraConta, desde: relogio.agora)
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: antigo))
        relogio.avancar(60)
        let aparelho = aparelho()
        let contaID = try await conta()

        api.semRede = true
        #expect(await aparelho.registrar(para: contaID) == .falhou(ErroDaApi(codigo: .semRede)))
        // Sem a confirmação do servidor, o aparelho ainda não é de quem entrou.
        #expect(await aparelho.vinculo() == antigo)

        api.semRede = false
        // Troca de conta: o vínculo de quem entra só vale depois da carência.
        let desde = relogio.agora.addingTimeInterval(VinculoDoAparelho.carenciaNaTrocaDeConta)
        #expect(await aparelho.registrar(para: contaID) == .registrado(await vinculo(contaID, desde: desde)))
    }

    @Test("Sair sem rede não segura a saída: o aparelho deixa de ser da conta aqui, e a próxima entrada toma o token")
    func saidaSemRede() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)

        api.semRede = true
        await saida(aparelho).sair()

        #expect(api.chamadas.last == "sair \(Tokens.aparelho)")
        #expect(await aparelho.vinculo() == nil)
        // Limite conhecido: sem rede, o servidor continua com o token até outra conta entrar.
        #expect(await dono(Tokens.aparelho) == contaID)
    }

    // MARK: A entrega do sistema na saída e na entrada seguinte (revisão do #70)

    @Test("Sair sem rede suspende a entrega no aparelho antes de falar com o servidor, e limpa a central")
    func saidaSemRedeSuspendeAEntrega() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        let canal = CanalAnotado(api)
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.ligar(para: contaID, canal: canal)
        api.esquecerChamadas()

        api.semRede = true
        await saida(aparelho, canal: canal).sair()

        // A suspensão vem antes da rede, que pode demorar ou falhar, e de novo depois dela.
        #expect(api.chamadas == ["canal: suspender", "sair \(Tokens.aparelho)", "canal: suspender", "canal: limpar"])
        // O servidor ainda acha que o aparelho é da conta: a tentativa de remoção não confirma nada.
        #expect(await dono(Tokens.aparelho) == contaID)
        #expect(guardado.ler() == AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: contaID))
    }

    @Test("Sessão encerrada sem a pessoa pedir também suspende a entrega e limpa a central")
    func encerramentoSuspendeAEntrega() async throws {
        let aparelho = aparelho()
        let canal = CanalAnotado(api)
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.ligar(para: try await conta(), canal: canal)
        api.esquecerChamadas()

        await saida(aparelho, canal: canal).acompanharEncerramentos(de: ObservadorDeUmEncerramento())

        #expect(api.chamadas == ["canal: suspender", "canal: limpar"])
        #expect(await aparelho.vinculo() == nil)
    }

    @Test("Depois de uma saída, quem entra só volta a receber do sistema quando o servidor confirma o token para ela")
    func reativacaoDepoisDoServidor() async throws {
        // A conta anterior saiu sem rede: o servidor ainda acha que o aparelho é dela.
        await api.base.registrarDispositivo(tokenFCM: Tokens.aparelho, deOutraConta: outraConta)
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: outraConta))
        let aparelho = aparelho()
        let contaID = try await conta()
        let canal = CanalAnotado(api)

        api.semRede = true
        #expect(await aparelho.ligar(para: contaID, canal: canal) == .falhou(ErroDaApi(codigo: .semRede)))
        // O servidor não confirmou: o token ainda é de quem saiu, e o sistema continua sem entregar.
        #expect(api.chamadas == ["registrar \(Tokens.aparelho)"])
        #expect(await dono(Tokens.aparelho) == outraConta)

        api.semRede = false
        api.esquecerChamadas()
        let desde = relogio.agora.addingTimeInterval(VinculoDoAparelho.carenciaNaTrocaDeConta)
        #expect(await aparelho.ligar(para: contaID, canal: canal) == .registrado(await vinculo(contaID, desde: desde)))
        #expect(api.chamadas == ["registrar \(Tokens.aparelho)", "canal: ativar"])
        #expect(await dono(Tokens.aparelho) == contaID)
    }

    @Test("O aparelho que já é da conta pede o registro ao sistema a cada abertura, mesmo sem rede")
    func aberturaDaMesmaConta() async throws {
        let contaID = try await conta()
        let vinculo = VinculoDoAparelho(contaID: contaID, desde: relogio.agora)
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: vinculo))
        let canal = CanalAnotado(api)

        api.semRede = true
        #expect(await aparelho().ligar(para: contaID, canal: canal) == .falhou(ErroDaApi(codigo: .semRede)))

        #expect(api.chamadas == ["canal: ativar", "registrar \(Tokens.aparelho)"])
    }

    @Test("Na primeira entrada ainda não há token: ativar é o que o traz, e ele é registrado para quem entrou")
    func primeiraEntrada() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        let canal = CanalAnotado(api) { await aparelho.receber(token: Tokens.aparelho) }

        #expect(await aparelho.ligar(para: contaID, canal: canal) == .semToken)

        #expect(api.chamadas == ["canal: ativar", "registrar \(Tokens.aparelho)"])
        // Sem conta anterior não há carência.
        let esperado = await vinculo(contaID, desde: relogio.agora)
        #expect(await aparelho.vinculo() == esperado)
    }

    @Test("Troca de conta depois de uma saída: o vínculo de quem entra só vale depois da carência")
    func carenciaNaTrocaDeConta() async throws {
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: VinculoDoAparelho(contaID: outraConta, desde: relogio.agora)))
        let aparelho = aparelho()
        await saida(aparelho).sair()
        #expect(guardado.ler() == AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: outraConta))
        relogio.avancar(600)

        let contaID = try await conta()
        let desde = relogio.agora.addingTimeInterval(VinculoDoAparelho.carenciaNaTrocaDeConta)
        #expect(await aparelho.registrar(para: contaID) == .registrado(await vinculo(contaID, desde: desde)))
        // Com o vínculo novo, a conta anterior não precisa mais ficar guardada.
        #expect(guardado.ler()?.contaAnterior == nil)
    }

    @Test("A mesma conta que sai e volta não tem carência: o aviso a caminho era dela")
    func mesmaContaVoltaSemCarencia() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)
        await saida(aparelho).sair()
        relogio.avancar(600)

        #expect(await aparelho.registrar(para: contaID) == .registrado(await vinculo(contaID, desde: relogio.agora)))
    }

    // MARK: A sessão que acaba com o pedido ao sistema em voo, e o descarte da central

    @Test("Sessão encerrada enquanto a entrega era reativada depois do registro: a entrega é suspensa de novo")
    func encerramentoDuranteAReativacao() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        // O 401 chega entre a conferência da conta e o registro no sistema.
        let canal = CanalAnotado(api) { await aparelho.desvincular() }

        #expect(await aparelho.ligar(para: contaID, canal: canal) == .registrado(await vinculo(contaID, desde: relogio.agora)))

        #expect(api.chamadas == ["registrar \(Tokens.aparelho)", "canal: ativar", "canal: suspender"])
        #expect(await aparelho.vinculo() == nil)
    }

    @Test("Sessão encerrada enquanto o aparelho que já era da conta pedia o registro ao sistema: a entrega é suspensa de novo")
    func encerramentoDuranteAAbertura() async throws {
        let contaID = try await conta()
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: VinculoDoAparelho(contaID: contaID, desde: relogio.agora)))
        let aparelho = aparelho()
        let canal = CanalAnotado(api) { await aparelho.desvincular() }

        await aparelho.ligar(para: contaID, canal: canal)

        #expect(Array(api.chamadas.prefix(2)) == ["canal: ativar", "canal: suspender"])
    }

    @Test("Na carência, o que chegou antes do vínculo sai da central na hora e de novo quando ela acaba")
    func descarteNaCarencia() async throws {
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: outraConta))
        let aparelho = aparelho()
        await aparelho.registrar(para: try await conta())
        api.esquecerChamadas()
        let anotador = api

        await aparelho.descartarAvisosDeAntesDoVinculo(canal: CanalAnotado(api)) { espera in
            anotador.anotar("esperar \(Int(espera))")
            return true
        }

        let carencia = Int(VinculoDoAparelho.carenciaNaTrocaDeConta)
        #expect(api.chamadas == ["canal: descartar", "esperar \(carencia)", "canal: descartar"])
    }

    @Test("O descarte de avisos anteriores ao vínculo passa a data limite exata (desde) ao canal")
    func descartePassaDataLimiteExata() async throws {
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: outraConta))
        let aparelho = aparelho()
        let contaID = try await conta()
        let registro = await aparelho.registrar(para: contaID)
        guard case let .registrado(vinculo) = registro else {
            Issue.record("Deveria registrar vínculo")
            return
        }

        final class CanalEspiaoData: CanalDePush, @unchecked Sendable {
            private let trava = NSLock()
            private var datas: [Date] = []
            func ativar() async {}
            func limparEntregues() async {}
            func suspenderEntrega() async {}
            func descartarEntregues(antesDe instante: Date) async {
                trava.withLock { datas.append(instante) }
            }
            var descartes: [Date] { trava.withLock { datas } }
        }

        let canal = CanalEspiaoData()
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal) { _ in true }

        #expect(canal.descartes.count == 2)
        #expect(canal.descartes.first == vinculo.desde)
        #expect(canal.descartes.last == vinculo.desde)
    }

    @Test("Quem saiu durante a carência, ou a espera cancelada, não descarta de novo; sem carência não há espera")
    func descarteSemSegundaVez() async throws {
        let contaID = try await conta()
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil, contaAnterior: outraConta))
        let aparelho = aparelho()
        let canal = CanalAnotado(api)
        let anotador = api

        // Sem vínculo não há o que descartar.
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal) { _ in true }
        #expect(api.chamadas.isEmpty)

        await aparelho.registrar(para: contaID)
        api.esquecerChamadas()
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal) { _ in false }
        #expect(api.chamadas == ["canal: descartar"])

        api.esquecerChamadas()
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal) { _ in
            await aparelho.desvincular()
            return true
        }
        #expect(api.chamadas == ["canal: descartar"])

        // A mesma conta volta sem carência, e o vínculo já vale: um descarte só, sem espera.
        await aparelho.registrar(para: contaID)
        api.esquecerChamadas()
        await aparelho.descartarAvisosDeAntesDoVinculo(canal: canal) { _ in
            anotador.anotar("esperar")
            return true
        }
        #expect(api.chamadas == ["canal: descartar"])
    }

    @Test("Token trocado pelo FCM com alguém dentro: o antigo sai, o novo entra e o vínculo continua")
    func tokenTrocado() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        let desde = relogio.agora
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)
        relogio.avancar(3_600)

        let registro = await aparelho.receber(token: Tokens.novo)

        // O `desde` continua; o vinculo_id é o do token novo, que o servidor acabou de dar.
        let vinculo = await vinculo(contaID, desde: desde, token: Tokens.novo)
        #expect(registro == .registrado(vinculo))
        #expect(compartilhado.ler() == vinculo.vinculoID)
        #expect(api.chamadas.suffix(2) == ["remover \(Tokens.aparelho)", "registrar \(Tokens.novo)"])
        #expect(await dono(Tokens.aparelho) == nil)
        #expect(await dono(Tokens.novo) == contaID)
        #expect(guardado.ler()?.token == Tokens.novo)
    }

    @Test("Token trocado sem ninguém dentro só é guardado")
    func tokenTrocadoSemConta() async throws {
        guardado.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil))

        #expect(await aparelho().receber(token: Tokens.novo) == .semConta)
        #expect(api.chamadas.isEmpty)
        #expect(guardado.ler() == AparelhoGuardado(token: Tokens.novo, vinculo: nil))
    }

    @Test("Sessão encerrada sem a pessoa pedir desfaz o vínculo sem chamar o servidor, que já não aceitaria")
    func encerramento() async throws {
        let aparelho = aparelho()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: try await conta())
        let antes = api.chamadas

        await saida(aparelho).acompanharEncerramentos(de: ObservadorDeUmEncerramento())

        #expect(await aparelho.vinculo() == nil)
        #expect(api.chamadas == antes)
        // Depois do encerramento, um token novo não é registrado para a conta que caiu.
        #expect(await aparelho.receber(token: Tokens.novo) == .semConta)
    }

    @Test("Quem acompanha o vínculo fica sabendo do registro e da saída, e não é avisado do que não mudou")
    func mudancasDoVinculo() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        var mudancas = await aparelho.mudancasDoVinculo().makeAsyncIterator()

        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)
        await aparelho.registrar(para: contaID)
        await aparelho.desvincular()
        await aparelho.registrar(para: contaID)

        let vinculo = await vinculo(contaID, desde: relogio.agora)
        #expect(await mudancas.next() == .some(vinculo))
        #expect(await mudancas.next() == .some(nil))
        #expect(await mudancas.next() == .some(vinculo))
    }

    @Test("Sem a permissão de notificação, o token sai do servidor e não volta enquanto ela não vier")
    func semPermissao() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)

        await aparelho.suspender()

        #expect(api.chamadas.last == "remover \(Tokens.aparelho)")
        #expect(await dono(Tokens.aparelho) == nil)
        #expect(await aparelho.vinculo() == nil)
        #expect(compartilhado.ler() == nil)
        // O FCM troca o token com a conta dentro e sem permissão: nada é registrado.
        #expect(await aparelho.receber(token: Tokens.novo) == .semConta)
        #expect(await dono(Tokens.novo) == nil)

        // A permissão veio: o registro volta, com um vínculo que começa agora.
        relogio.avancar(120)
        #expect(await aparelho.registrar(para: contaID) == .registrado(await vinculo(contaID, desde: relogio.agora, token: Tokens.novo)))
        #expect(await dono(Tokens.novo) == contaID)
    }

    // MARK: O vinculo_id no App Group, para a extensão de notificação (#253)

    @Test("Sessão encerrada sem a pessoa pedir apaga o vinculo_id do App Group junto com o vínculo")
    func encerramentoApagaOCompartilhado() async throws {
        let aparelho = aparelho()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: try await conta())
        #expect(compartilhado.ler() != nil)

        await aparelho.desvincular()

        #expect(compartilhado.ler() == nil)
    }

    @Test("O servidor anterior à 0.2.30 não devolve vinculo_id: o vínculo fica sem ele e o App Group vazio")
    func servidorSemVinculo() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        compartilhado.guardar(UUID())
        api.semVinculo = true
        await aparelho.receber(token: Tokens.aparelho)

        #expect(await aparelho.registrar(para: contaID) == .registrado(VinculoDoAparelho(contaID: contaID, desde: relogio.agora)))
        // O que estava lá, de uma versão anterior do app ou de outro servidor, sai: sem conferência por vínculo.
        #expect(compartilhado.ler() == nil)
    }

    @Test("Sem permissão e sem vínculo não há o que tirar: nada vai ao servidor")
    func semPermissaoESemVinculo() async throws {
        let aparelho = aparelho()
        await aparelho.receber(token: Tokens.aparelho)

        await aparelho.suspender()

        #expect(api.chamadas.isEmpty)
    }

    @Test("Sem permissão e sem rede, o vínculo fica até a remoção dar certo")
    func semPermissaoESemRede() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)
        let vinculo = await aparelho.vinculo()

        api.semRede = true
        await aparelho.suspender()
        #expect(await aparelho.vinculo() == vinculo)

        api.semRede = false
        await aparelho.suspender()
        #expect(await aparelho.vinculo() == nil)
        #expect(await dono(Tokens.aparelho) == nil)
    }

    @Test("Excluir a conta desfaz o vínculo do aparelho, e a exclusão recusada não desfaz")
    func exclusao() async throws {
        struct Porta: ExclusaoDeContaPorta {
            let erro: ErroDaApi?
            let travaDeExclusao = TravaDeExclusaoDeConta()
            func contaDaSessao() async -> UUID? { UUID() }
            func temIdentidadeApple() async -> Bool { false }
            func encerrarSessao(de conta: UUID) async {}
            func excluirConta(conta: UUID, codigoDaApple: String?) async throws -> ExclusaoDeConta {
                if let erro { throw erro }
                return ExclusaoDeConta(perfilRemovidoEm: .now, dadosApagadosAte: try DataCivil("2026-10-17"), turnosCancelados: 0)
            }
        }
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        await aparelho.registrar(para: contaID)
        let vinculo = await aparelho.vinculo()

        await #expect(throws: ErroDaApi(codigo: .administradorUnico)) {
            try await saida(aparelho).excluir(porta: Porta(erro: ErroDaApi(codigo: .administradorUnico)))
        }
        #expect(await aparelho.vinculo() == vinculo)

        // No servidor, é a própria exclusão que apaga os aparelhos da conta
        // (frila-backend, `20260929160000_excluir_conta_autor.sql`).
        try await saida(aparelho).excluir(porta: Porta(erro: nil))
        #expect(await aparelho.vinculo() == nil)
        #expect(await aparelho.receber(token: Tokens.novo) == .semConta)
    }

    @Test("Saída pedida com um registro em voo espera o registro e só então tira o token: ele não fica com quem saiu")
    func saidaComRegistroEmVoo() async throws {
        let aparelho = aparelho()
        let contaID = try await conta()
        await aparelho.receber(token: Tokens.aparelho)
        let portao = Portao()
        api.portao = portao

        async let registro = aparelho.registrar(para: contaID)
        await portao.alguemChegou()
        async let saida: Void = saida(aparelho).sair()
        await portao.abrir()
        _ = await (registro, saida)

        #expect(api.chamadas == ["registrar \(Tokens.aparelho)", "sair \(Tokens.aparelho)"])
        #expect(await dono(Tokens.aparelho) == nil)
        #expect(await aparelho.vinculo() == nil)
    }

    @Test("Caracterização: múltiplas rotações rápidas de token do FCM concorrentes com trocas de conta preservam a ordem e o token final")
    func rotacoesRapidasConcorrentesComTrocaDeConta() async throws {
        let aparelho = aparelho()
        let contaA = try await conta()
        let contaB = outraConta

        // Inicializa com token base e conta A
        await aparelho.receber(token: "token-fcm-inicial-0000")
        await aparelho.registrar(para: contaA)

        // Sequência de tokens do FCM simulando rotações rápidas sucessivas
        let tokensRotacao = (1...10).map { "token-fcm-rotacao-\(String(format: "%04d", $0))" }
        let ultimoToken = tokensRotacao.last!

        // Dispara simultaneamente rotações do FCM e trocas de conta intercaladas
        await withTaskGroup(of: Void.self) { grupo in
            grupo.addTask {
                for token in tokensRotacao {
                    _ = await aparelho.receber(token: token)
                }
            }
            grupo.addTask {
                for _ in 1...5 {
                    _ = await aparelho.registrar(para: contaB)
                    _ = await aparelho.registrar(para: contaA)
                }
            }
        }

        // Assegura que o estado final no armazenamento reflete estritamente o último token emitido
        let guardadoFinal = guardado.ler()
        #expect(guardadoFinal?.token == ultimoToken)

        // O aparelho permanece vinculado à conta ativa final sem inconsistência de concorrência
        let vinculoFinal = await aparelho.vinculo()
        #expect(vinculoFinal?.contaID == contaA)
        #expect(await dono(ultimoToken) == contaA)
    }
}

@Suite("O guardado do aparelho no Keychain")
struct ArmazenamentoDoAparelhoNoKeychainTests {
    @Test("Guarda e lê o token e o vínculo, e a segunda gravação substitui a primeira")
    func idaEVolta() throws {
        let servico = "com.frila.org.app.push.teste.\(UUID().uuidString)"
        let armazenamento = ArmazenamentoDoAparelhoNoKeychain(servico: servico)
        defer { try? ArmazenamentoKeychain(servico: servico).remover(conta: "aparelho") }
        #expect(armazenamento.ler() == nil)

        armazenamento.guardar(AparelhoGuardado(token: Tokens.aparelho, vinculo: nil))
        let vinculo = VinculoDoAparelho(contaID: outraConta, desde: Date(timeIntervalSince1970: 1_790_000_000), vinculoID: UUID())
        armazenamento.guardar(AparelhoGuardado(token: Tokens.novo, vinculo: vinculo))

        #expect(armazenamento.ler() == AparelhoGuardado(token: Tokens.novo, vinculo: vinculo))

        armazenamento.guardar(AparelhoGuardado(token: Tokens.novo, vinculo: nil, contaAnterior: outraConta))
        #expect(armazenamento.ler() == AparelhoGuardado(token: Tokens.novo, vinculo: nil, contaAnterior: outraConta))
    }

    @Test("O guardado de antes da conta anterior existir continua legível")
    func formatoAntigo() throws {
        let antigo = Data(#"{"token":"token-fcm-de-exemplo-0001"}"#.utf8)
        #expect(try JSONDecoder().decode(AparelhoGuardado.self, from: antigo) == AparelhoGuardado(token: Tokens.aparelho))
    }

    @Test("O vínculo guardado antes do vinculo_id existir continua legível, sem ele")
    func vinculoSemID() throws {
        let antigo = Data(#"{"token":"token-fcm-de-exemplo-0001","vinculo":{"contaID":"10000000-0000-0000-0000-0000000000FF","desde":0}}"#.utf8)
        let guardado = try JSONDecoder().decode(AparelhoGuardado.self, from: antigo)
        #expect(guardado.vinculo == VinculoDoAparelho(contaID: outraConta, desde: Date(timeIntervalSinceReferenceDate: 0)))
    }
}
