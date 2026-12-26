import Foundation
import os
import Testing
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio

/// O bloco "Para comparar" ao publicar a vaga: as palavras fixas, a duração, a validade e a leitura.
@MainActor
struct ParaCompararTests {
    private static let fonte = URL(string: "https://sindhobar.com.br/wp-content/uploads/2026/06/CCT-2026-2028.pdf")!
    private static let paragrafo = "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. Você e o profissional combinam o valor."
    private static let dezoito = Date(timeIntervalSince1970: 1_798_750_800) // 31/12/2026 18:00 em Brasília

    private func umaLinha(_ funcao: String = "garçom", dentro: Int = 17800, fora: Int = 25200, limite: Int = 7,
                       validoAte: String = "2027-04-30", funcaoID: UUID = UUID()) -> ValorParaComparar? {
        ValorParaComparar(funcaoID: funcaoID, titulo: "Para comparar: \(funcao) em serviço de bufê no DF",
                          noEstabelecimentoCentavos: dentro, foraCentavos: fora, horasLimite: limite, fonte: Self.fonte,
                          validoAte: validoAte)
    }

    private func umTexto(_ linha: ValorParaComparar, minutos: Int) -> TextoParaComparar? {
        TextoParaComparar(linha, inicio: Self.dezoito, fim: Self.dezoito.addingTimeInterval(Double(minutos) * 60))
    }

    @Test("Os dez blocos, palavra por palavra", arguments: [
        ("garçom", 17800, 25200, "178", "252"), ("garçonete", 17800, 25200, "178", "252"),
        ("chapeiro", 17800, 25200, "178", "252"), ("bartender", 17800, 25200, "178", "252"),
        ("auxiliar de cozinha", 14600, 20200, "146", "202"), ("auxiliar de bar", 14600, 20200, "146", "202"),
        ("copeiro", 14600, 20200, "146", "202"), ("churrasqueiro", 22000, 30500, "220", "305"),
        ("cozinheiro de festa", 22000, 30500, "220", "305"), ("maître", 26500, 37500, "265", "375"),
    ])
    func blocos(funcao: String, dentro: Int, fora: Int, noLocal: String, foraDele: String) throws {
        let linha = try #require(umaLinha(funcao, dentro: dentro, fora: fora))
        let texto = try #require(umTexto(linha, minutos: 5 * 60))
        #expect(texto.titulo == "Para comparar: \(funcao) em serviço de bufê no DF")
        #expect(texto.valores == "R$\u{00A0}\(noLocal) no próprio estabelecimento ou R$\u{00A0}\(foraDele) fora dele, por até 7 horas, antes dos descontos.")
        #expect(texto.paragrafo == Self.paragrafo)
        #expect(texto.turnoLongo == nil)
        #expect(texto.fonte == Self.fonte)
        #expect(TextoParaComparar.verAFonte == "Ver a fonte")
    }

    @Test("A linha do turno longo só passa do limite, sempre por extenso")
    func turnoLongo() throws {
        let linha = try #require(umaLinha())
        #expect(try #require(umTexto(linha, minutos: 7 * 60)).turnoLongo == nil)
        for (minutos, duracao) in [(421, "7 horas e 1 minuto"), (450, "7 horas e 30 minutos"), (540, "9 horas"),
                                   (735, "12 horas e 15 minutos")] {
            #expect(try #require(umTexto(linha, minutos: minutos)).turnoLongo == "Seu turno tem \(duracao). A tabela vale para até 7.")
        }
        #expect(umTexto(linha, minutos: 0) == nil, "sem turno válido não há bloco")
    }

    @Test("Dinheiro sem centavos quando é redondo, com milhar")
    func dinheiro() {
        #expect(TextoParaComparar.reais(17800) == "R$\u{00A0}178")
        #expect(TextoParaComparar.reais(17850) == "R$\u{00A0}178,50")
        #expect(TextoParaComparar.reais(125_000) == "R$\u{00A0}1.250")
        #expect(TextoParaComparar.reais(123_456_705) == "R$\u{00A0}1.234.567,05")
    }

    @Test("Vale o dia 30/04/2027 inteiro em Brasília e some na virada")
    func validade() throws {
        let linha = try #require(umaLinha())
        let formato = ISO8601DateFormatter()
        #expect(linha.vale(em: try #require(formato.date(from: "2027-04-30T23:59:00-03:00"))))
        #expect(!linha.vale(em: try #require(formato.date(from: "2027-05-01T00:00:00-03:00"))))
    }

    @Test("Linha incompleta não vira bloco")
    func incompleta() {
        #expect(umaLinha(dentro: 0) == nil)
        #expect(umaLinha(fora: -1) == nil)
        #expect(umaLinha(limite: 0) == nil)
        #expect(umaLinha(limite: 24) != nil)
        #expect(umaLinha(limite: 25) == nil)
        #expect(umaLinha(limite: .max) == nil, "um limite enorme estouraria a conta em minutos")
        #expect(umaLinha(validoAte: "2027-02-30") == nil)
        #expect(umaLinha(validoAte: "") == nil)
        #expect(ValorParaComparar(funcaoID: UUID(), titulo: "  ", noEstabelecimentoCentavos: 1, foraCentavos: 1, horasLimite: 7,
                                  fonte: Self.fonte, validoAte: "2027-04-30") == nil)
        #expect(ValorParaComparar(funcaoID: UUID(), titulo: "Título", noEstabelecimentoCentavos: 1, foraCentavos: 1,
                                  horasLimite: 7, fonte: URL(string: "http://exemplo.test/a.pdf")!, validoAte: "2027-04-30") == nil)
        #expect(ValorParaComparar(funcaoID: UUID(), titulo: "Título", noEstabelecimentoCentavos: 1, foraCentavos: 1,
                                  horasLimite: 7, fonte: URL(string: "https:///a.pdf")!, validoAte: "2027-04-30") == nil,
                "endereço sem servidor não abre")
    }

    @Test("A linha do servidor decodifica pelos nomes do contrato; a incompleta é recusada")
    func decodificacao() throws {
        func dto(_ dentro: Int) throws -> ContratoAPI.ValorParaCompararDTO {
            let json = """
            {"funcao_id":"7b0f3c52-2f5e-4a57-9a35-000000000001","titulo":"Para comparar: copeiro em serviço de bufê no DF",
             "valor_no_estabelecimento_centavos":\(dentro),"valor_fora_centavos":20200,"horas_limite":7,
             "fonte_url":"https://sindhobar.com.br/a.pdf","valido_ate":"2027-04-30"}
            """
            return try JSONDecoder().decode(ContratoAPI.ValorParaCompararDTO.self, from: Data(json.utf8))
        }
        #expect(try dto(14600).dominio().noEstabelecimentoCentavos == 14600)
        #expect(throws: (any Error).self) { try dto(0).dominio() }
    }

    @Test("Desligado, a tabela nem é pedida; ligado, é lida uma vez por abertura")
    func leitura() async {
        let desligado = LeituraQueConta(base: ApiClienteEmMemoria())
        let semRecurso = LeituraParaComparar(api: desligado)
        await semRecurso.carregar()
        #expect(semRecurso.tabela.isEmpty)
        #expect(await desligado.contador.vezes == 0)

        let ligado = LeituraQueConta(base: ApiClienteEmMemoria(paraCompararLigado: true))
        let comRecurso = LeituraParaComparar(api: ligado)
        await comRecurso.carregar()
        await comRecurso.carregar()
        #expect(!comRecurso.tabela.isEmpty)
        #expect(await ligado.contador.vezes == 1)
        #expect(comRecurso.linha(da: comRecurso.tabela.first?.funcaoID) != nil)
        #expect(comRecurso.linha(da: UUID()) == nil)
        #expect(comRecurso.linha(da: nil) == nil)
    }

    @Test("Voltar antes de a leitura cancelada terminar lê de novo, e a antiga não escreve por cima")
    func voltaAntesDoFimDaCancelada() async throws {
        let nova = try #require(umaLinha())
        let antiga = try #require(umaLinha("copeiro"))
        let porta = Porta()
        let pedidos = OSAllocatedUnfairLock(initialState: 0)
        let leitura = LeituraParaComparar {
            let pedido = pedidos.withLock { $0 += 1; return $0 }
            guard pedido == 1 else { return [nova] }
            // Não olha o cancelamento: termina depois, e ainda com uma resposta.
            await porta.esperar()
            return [antiga]
        }
        let primeira = Task { await leitura.carregar() }
        await porta.alguemChegou()
        primeira.cancel()
        await leitura.carregar()
        #expect(leitura.tabela == [nova])
        await porta.abrir()
        await primeira.value
        #expect(leitura.tabela == [nova])
    }

    @Test("Cancelamento entregue como erro da API não conta como leitura feita")
    func cancelamentoComoErroDaApi() async throws {
        let linha = try #require(umaLinha())
        // Quem chega primeiro ao grupo do prazo é o escalonador; a repetição garante que o erro da API chegue em alguma.
        for _ in 0..<50 {
            let tarefa = OSAllocatedUnfairLock<Task<Void, Never>?>(initialState: nil)
            let pedidos = OSAllocatedUnfairLock(initialState: 0)
            let leitura = LeituraParaComparar {
                let pedido = pedidos.withLock { $0 += 1; return $0 }
                guard pedido == 1 else { return [linha] }
                tarefa.withLock { $0?.cancel() }
                throw ErroDaApi(codigo: .desconhecido, codigoOriginal: "cancelado")
            }
            let primeira = Task { await leitura.carregar() }
            tarefa.withLock { $0 = primeira }
            await primeira.value
            await leitura.carregar()
            try #require(leitura.tabela == [linha])
        }
    }

    @Test("Erro na leitura deixa a tela como sem o recurso")
    func erro() async {
        let leitura = LeituraParaComparar { throw ErroDaApi(codigo: .respostaInvalida) }
        await leitura.carregar()
        #expect(leitura.tabela.isEmpty)
    }
}

/// Segura uma leitura até o teste mandar seguir.
private actor Porta {
    private var aberta = false
    private var chegou = false
    private var parada: CheckedContinuation<Void, Never>?
    private var aviso: CheckedContinuation<Void, Never>?

    func esperar() async {
        chegou = true
        aviso?.resume()
        aviso = nil
        if !aberta { await withCheckedContinuation { parada = $0 } }
    }

    func alguemChegou() async {
        if !chegou { await withCheckedContinuation { aviso = $0 } }
    }

    func abrir() {
        aberta = true
        parada?.resume()
        parada = nil
    }
}

private actor Contador {
    private(set) var vezes = 0
    func contar() { vezes += 1 }
}

private final class LeituraQueConta: ApiClienteEncaminhador, @unchecked Sendable {
    let contador = Contador()
    override func valoresParaComparar() async throws -> [ValorParaComparar] {
        await contador.contar()
        return try await super.valoresParaComparar()
    }
}
