import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import SwiftUI
import Testing
import UIKit

/// O servidor do teste: responde o que estiver na fila, na ordem, e conta as leituras.
private final class FonteDeTeste: FonteDoPagamento, @unchecked Sendable {
    var casa: [Result<RespostaDoPagamentoDaCasa, any Error>] = []
    var profissional: [Result<RespostaDoPagamentoDoProfissional, any Error>] = []
    private(set) var leituras = 0

    func pagamentoDaCasa(turnoID: UUID) async throws -> RespostaDoPagamentoDaCasa {
        leituras += 1
        return try casa.removeFirst().get()
    }

    func pagamentoDoProfissional(turnoID: UUID) async throws -> RespostaDoPagamentoDoProfissional {
        leituras += 1
        return try profissional.removeFirst().get()
    }
}

@MainActor
private final class Relogio {
    var agora = Date(timeIntervalSince1970: 1_800_000_000)
    func passar(_ segundos: TimeInterval) { agora += segundos }
}

@MainActor
@Suite("Telas do pagamento: comportamento")
struct PagamentoViewModelTests {
    private let turnoID = UUID()
    private let fonte = FonteDeTeste()
    private let relogio = Relogio()
    private let semRede = URLError(.notConnectedToInternet)
    private var inicio: Date { Date(timeIntervalSince1970: 1_800_000_000) }

    private func casa(_ estado: String, em: TimeInterval? = 0, pixAte: TimeInterval? = nil, total: Int? = 22_000) -> RespostaDoPagamentoDaCasa {
        .init(estado: estado, diariaCentavos: 20_000, taxaCentavos: 2_000, totalCentavos: total,
              pix: pixAte.map { PixDoPagamento(copiaECola: "pix-\(Int($0))", expiraEm: inicio + $0) },
              atualizadoEm: em.map { inicio + $0 })
    }

    private func modelo(copiar: @escaping @MainActor (String) -> Void = { _ in }) -> PagamentoDaCasaViewModel {
        PagamentoDaCasaViewModel(turnoID: turnoID, fonte: fonte, agora: { [relogio] in relogio.agora }, escrever: copiar)
    }

    // MARK: Estados

    @Test("Casa: cada estado do servidor tem texto próprio, e só ele aparece", arguments: EstadoDoPagamentoDaCasa.allCases)
    func cadaEstadoDaCasa(estado: EstadoDoPagamentoDaCasa) async {
        fonte.casa = [.success(casa(estado.rawValue, pixAte: estado == .aguardandoPagamento ? 900 : nil))]
        let vm = modelo()
        #expect(vm.leitor.estado == .carregando)
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == estado)
        #expect((vm.pix != nil) == (estado == .aguardandoPagamento))
        let selos = Set(EstadoDoPagamentoDaCasa.allCases.map { TextosDoPagamento.situacao($0).selo })
        #expect(selos.count == EstadoDoPagamentoDaCasa.allCases.count)
    }

    @Test("Profissional: cada estado do servidor tem texto próprio", arguments: EstadoDoPagamentoDoProfissional.allCases)
    func cadaEstadoDoProfissional(estado: EstadoDoPagamentoDoProfissional) async {
        fonte.profissional = [.success(.init(estado: estado.rawValue, valorCentavos: 20_000, atualizadoEm: inicio))]
        let leitor = LeitorDoPagamento<PagamentoDoProfissional>(turnoID: turnoID, fonte: fonte)
        await leitor.carregar()
        #expect(leitor.pagamento?.estado == estado)
        #expect(leitor.pagamento?.valor.centavos == 20_000)
        let selos = Set(EstadoDoPagamentoDoProfissional.allCases.map { TextosDoPagamento.situacao($0).selo })
        #expect(selos.count == EstadoDoPagamentoDoProfissional.allCases.count)
    }

    @Test("Devolução em andamento não se apresenta como devolvida")
    func devolucaoEmAndamentoNaoEDevolvido() async {
        fonte.casa = [.success(casa("devolucao_em_andamento", em: 0)), .success(casa("devolvido", em: 1))]
        let vm = modelo()
        await vm.carregar()
        relogio.passar(86_400)
        await vm.passo()
        #expect(vm.leitor.pagamento?.estado == .devolucaoEmAndamento, "o tempo não conclui a devolução")
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .devolvido)
    }

    // MARK: Pix

    @Test("Contador no zero bloqueia copiar, pede uma leitura só e não vira vencido sozinho")
    func pixNoZero() async {
        var copiados: [String] = []
        fonte.casa = [.success(casa("aguardando_pagamento", pixAte: 10)), .failure(semRede)]
        let vm = modelo { copiados.append($0) }
        await vm.carregar()
        #expect(vm.segundosDoPix == 10)
        vm.copiarPix()
        #expect(copiados == ["pix-10"])
        #expect(vm.copiado)

        relogio.passar(10)
        vm.copiarPix()
        #expect(copiados == ["pix-10"], "o prazo é conferido no toque, antes do próximo passo do contador")
        for _ in 0 ..< 3 { await vm.passo() }
        #expect(vm.segundosDoPix == 0)
        #expect(fonte.leituras == 2, "uma leitura nova no zero, sem repetir a cada segundo")
        #expect(vm.leitor.pagamento?.estado == .aguardandoPagamento, "vencido só quando o servidor disser")
        #expect(vm.leitor.desatualizado)
    }

    @Test("Pix novo do servidor libera copiar de novo e não herda o aviso de copiado")
    func pixNovo() async {
        var copiados: [String] = []
        fonte.casa = [.success(casa("aguardando_pagamento", em: 0, pixAte: 10)), .success(casa("aguardando_pagamento", em: 10, pixAte: 600))]
        let vm = modelo { copiados.append($0) }
        await vm.carregar()
        vm.copiarPix()
        relogio.passar(10)
        await vm.passo()
        #expect(vm.segundosDoPix == 590)
        #expect(!vm.copiado)
        vm.copiarPix()
        #expect(copiados == ["pix-10", "pix-600"])
    }

    @Test("Sem Pix para pagar não há o que copiar")
    func semPix() async {
        var copiados: [String] = []
        fonte.casa = [.success(casa("aguardando_pagamento", em: 0, pixAte: 900)), .success(casa("pago", em: 1))]
        let vm = modelo { copiados.append($0) }
        await vm.carregar()
        await vm.carregar()
        vm.copiarPix()
        #expect(copiados.isEmpty)
        #expect(!vm.copiado)
    }

    // MARK: Resposta que não dá para mostrar

    @Test("Estado desconhecido ou valor ausente fica neutro, mesmo depois de um estado válido")
    func neutro() async {
        fonte.casa = [.success(casa("pago", em: 0)), .success(casa("revisao_manual", em: 1)),
                      .success(casa("pago", em: 2, total: nil)), .success(casa("pago", em: nil)),
                      .success(casa("pago", em: 1)), .success(casa("devolvido", em: 3))]
        let vm = modelo()
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .pago)
        for motivo in ["desconhecido", "sem total", "sem data"] {
            await vm.carregar()
            #expect(vm.leitor.estado == .neutro, "\(motivo)")
        }
        await vm.carregar()
        #expect(vm.leitor.estado == .neutro, "resposta mais antiga que a desconhecida não a substitui")
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .devolvido)
    }

    // MARK: Rede e ordem

    @Test("Falha de rede mantém o último estado com a hora da leitura e sem parecer atual")
    func falhaDeRede() async {
        fonte.casa = [.success(casa("pago", em: 0)), .failure(semRede), .success(casa("pago", em: 0))]
        let vm = modelo()
        await vm.carregar()
        relogio.passar(60)
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .pago)
        #expect(vm.leitor.desatualizado)
        #expect(vm.leitor.lidoEm == inicio)
        await vm.carregar()
        #expect(!vm.leitor.desatualizado)
        #expect(vm.leitor.lidoEm == inicio + 60)
    }

    @Test("Falha na primeira leitura não mostra estado nenhum, e tentar de novo recupera")
    func primeiraFalha() async {
        fonte.casa = [.failure(semRede), .failure(semRede), .success(casa("pago"))]
        let vm = modelo()
        await vm.carregar()
        await vm.carregar()
        #expect(vm.leitor.estado == .falhou)
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .pago)
    }

    @Test("Resposta mais antiga nunca substitui a mais nova")
    func respostaAntiga() async {
        fonte.casa = [.success(casa("pago", em: 10)), .success(casa("aguardando_pagamento", em: 5, pixAte: 900))]
        let vm = modelo()
        await vm.carregar()
        relogio.passar(30)
        await vm.carregar()
        #expect(vm.leitor.pagamento?.estado == .pago)
        #expect(vm.leitor.desatualizado)
        #expect(vm.leitor.lidoEm == inicio)
    }

    @Test("Sair da tela no meio da leitura não vira falha")
    func cancelamento() async {
        fonte.casa = [.failure(CancellationError())]
        let vm = modelo()
        await vm.carregar()
        #expect(vm.leitor.estado == .carregando)
        #expect(!vm.leitor.emVoo)
    }

    @Test("Uma leitura por vez")
    func umaLeituraPorVez() async {
        let (portao, abrir) = AsyncStream<Void>.makeStream()
        var pedidos = 0
        let contar: @MainActor @Sendable () -> Void = { pedidos += 1 }
        let leitor = LeitorDoPagamento<PagamentoDoProfissional> {
            await contar()
            for await _ in portao {}
            return (nil, nil)
        }
        let primeira = Task { await leitor.carregar() }
        while pedidos == 0 { await Task.yield() }
        await leitor.carregar()
        #expect(pedidos == 1)
        abrir.finish()
        await primeira.value
        #expect(leitor.estado == .neutro)
    }

    // MARK: Chave

    @Test("Chave desligada é o padrão: a entrada não ocupa espaço e nada é lido; ligada, abrir é que lê")
    func chave() {
        #expect(EnvironmentValues().fonteDoPagamento == nil)
        #expect(FonteDoPagamentoSimulada.pelosArgumentos([]) == nil)
        #expect(FonteDoPagamentoSimulada.pelosArgumentos(["-FRILA_PAGAMENTO"]) == nil)
        for lado in [EntradaDoPagamento.Lado.casa, .profissional] {
            let entrada = EntradaDoPagamento(turnoID: turnoID, lado: lado)
            let limite = CGSize(width: 390, height: 800)
            #expect(UIHostingController(rootView: entrada).sizeThatFits(in: limite).height == 0)
            #expect(UIHostingController(rootView: entrada.environment(\.fonteDoPagamento, fonte)).sizeThatFits(in: limite).height > 0)
        }
        #expect(fonte.leituras == 0)
    }

    @Test("A fonte simulada só produz o que a conferência aceita")
    func simulada() async throws {
        for estado in EstadoDoPagamentoDaCasa.allCases {
            let resposta = try await FonteDoPagamentoSimulada(estado: estado.rawValue).pagamentoDaCasa(turnoID: turnoID)
            #expect(PagamentoDaCasa(resposta)?.estado == estado)
        }
        for estado in EstadoDoPagamentoDoProfissional.allCases {
            let resposta = try await FonteDoPagamentoSimulada(estado: estado.rawValue).pagamentoDoProfissional(turnoID: turnoID)
            #expect(PagamentoDoProfissional(resposta)?.estado == estado)
        }
        let vencido = FonteDoPagamentoSimulada(estado: "pix_curto", agora: Date() - 11)
        #expect(try await PagamentoDaCasa(vencido.pagamentoDaCasa(turnoID: turnoID))?.estado == .vencido)
    }
}
