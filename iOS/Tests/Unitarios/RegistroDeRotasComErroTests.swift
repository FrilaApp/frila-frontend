import Foundation
import os
import Testing
@testable import FrilaDados

/// Responde a qualquer pedido com o status do host (`status-404.invalid`), sem rede.
private final class RespostaComStatus: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        let status = Int(request.url?.host()?.dropFirst("status-".count).prefix(3) ?? "") ?? 200
        let resposta = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: resposta, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data("corpo-secreto".utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

@Suite("Registro das rotas com erro (#1435)")
struct RegistroDeRotasComErroTests {
    @Test func aLinhaTemSoMetodoCaminhoEStatus() {
        let url = URL(string: "https://x.invalid/rest/v1/rpc/detalhe_vaga?vaga_id=40000000-0000-0000-0000-000000000001&apikey=abc")!
        #expect(RegistroDeRotasComErro.linha(metodo: "GET", url: url, status: 404) == "GET /rest/v1/rpc/detalhe_vaga 404")
        #expect(RegistroDeRotasComErro.linha(metodo: "GET", url: url, status: 200) == nil)
        #expect(RegistroDeRotasComErro.linha(metodo: "GET", url: url, status: 399) == nil)
    }

    @Test func idArquivoEEmailSaemDoCaminho() {
        let url = URL(string: "https://x.invalid/storage/v1/object/fotos/7e3d9c1a-1111-2222-3333-444455556666/Maria.jpg/a@b.com/12345")!
        #expect(RegistroDeRotasComErro.linha(metodo: "PUT", url: url, status: 403) == "PUT /storage/v1/object/fotos/:x/:x/:x/:x 403")
        let minusculo = URL(string: "https://x.invalid/a/abcdef01-1111-2222-3333-444455556666")!
        #expect(RegistroDeRotasComErro.linha(metodo: "GET", url: minusculo, status: 500) == "GET /a/:x 500")
    }

    @Test func aSessaoRegistraSoARespostaComErro() async throws {
        let linhas = OSAllocatedUnfairLock(initialState: [String]())
        let configuracao = URLSessionConfiguration.ephemeral
        configuracao.protocolClasses = [RespostaComStatus.self]
        let delegado = RegistroDeRotasComErro { linha in linhas.withLock { $0.append(linha) } }
        let sessao = URLSession(configuration: configuracao, delegate: delegado, delegateQueue: nil)
        defer { sessao.finishTasksAndInvalidate() }

        for host in ["status-200.invalid", "status-404.invalid"] {
            var pedido = URLRequest(url: URL(string: "https://\(host)/rest/v1/rpc/detalhe_vaga")!)
            pedido.httpMethod = "POST"
            pedido.setValue("Bearer segredo", forHTTPHeaderField: "Authorization")
            _ = try await sessao.data(for: pedido)
        }
        // As métricas chegam na fila do delegate, que pode terminar depois do `data(for:)`.
        for _ in 0 ..< 100 where linhas.withLock({ $0.isEmpty }) { try await Task.sleep(for: .milliseconds(20)) }

        #expect(linhas.withLock { $0 } == ["POST /rest/v1/rpc/detalhe_vaga 404"])
    }

    @Test func aSessaoDoAppEmDesenvolvimentoLevaORegistro() {
        #expect(SupabaseApiCliente.sessaoComPrazo().delegate is RegistroDeRotasComErro)
    }

    /// Prod e Beta não compilam com `DEBUG`, e tudo que registra está dentro de `#if DEBUG`.
    @Test func prodEBetaNaoRegistram() throws {
        let ios = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        for nome in ["Shared", "Prod", "Beta"] {
            let texto = try String(contentsOf: ios.appending(path: "Configurations/\(nome).xcconfig"), encoding: .utf8)
            let condicoes = texto.split(separator: "\n").filter { $0.hasPrefix("SWIFT_ACTIVE_COMPILATION_CONDITIONS") }
            #expect(!condicoes.contains { $0.contains("DEBUG") }, "\(nome).xcconfig não pode definir DEBUG")
        }
        let fonte = try String(contentsOf: ios.appending(path: "Sources/Dados/RegistroDeRotasComErro.swift"), encoding: .utf8)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        #expect(fonte.hasPrefix("#if DEBUG") && fonte.hasSuffix("#endif") && !fonte.contains("#else"))
    }
}
