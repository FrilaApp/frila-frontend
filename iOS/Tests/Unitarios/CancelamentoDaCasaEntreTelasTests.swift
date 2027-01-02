import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Segura a resposta do servidor até o teste soltar, e conta os pedidos.
private actor ServidorDoCancelamento {
    private var aberto = false
    private var esperando: [CheckedContinuation<Void, Never>] = []
    private(set) var pedidos = 0
    private var recusa: CodigoErroAPI?

    init(recusa: CodigoErroAPI?) { self.recusa = recusa }

    func responder() async throws {
        pedidos += 1
        if !aberto { await withCheckedContinuation { esperando.append($0) } }
        if let recusa { throw ErroDaApi(codigo: recusa) }
    }

    func soltar() {
        aberto = true
        esperando.forEach { $0.resume() }
        esperando = []
    }

    /// Com limite: se o pedido não sair, o teste falha em vez de ficar parado.
    func aguardarPedido() async -> Bool {
        for _ in 0..<200 where pedidos == 0 { try? await Task.sleep(for: .milliseconds(10)) }
        return pedidos > 0
    }
}

private actor Leituras {
    private var feitas = 0
    func proxima() -> Int {
        feitas += 1
        return feitas
    }
}

private final class ApiComSessao: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _sessao = SessaoDaAcao(contaID: UUID(), geracao: "primeira")
    override func sessaoDaAcao() -> LeituraDaSessao { trava.withLock { .aberta(_sessao) } }
    func trocarDeSessao() { trava.withLock { _sessao = SessaoDaAcao(contaID: UUID(), geracao: "segunda") } }
}

@MainActor
@Suite("Cancelamento da casa quando a tela troca", .timeLimit(.minutes(1)))
struct CancelamentoDaCasaEntreTelasTests {
    private struct Cena {
        let viewModel: AcompanhamentoViewModel
        let servidor: ServidorDoCancelamento
        let api: ApiComSessao
        let vaga: VagaNoPainel
        let turno: TurnoAcompanhado
    }

    private func cena(recusa: CodigoErroAPI?, semReler: Bool = false, fila: (any FilaDeAcoes)? = nil) async throws -> Cena {
        let inicio = Date.now.addingTimeInterval(48 * 3600)
        let resumo = VagaResumo(id: UUID(), funcao: "Garçom", local: "Centro", regiaoAdministrativa: "Plano Piloto",
                                periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(6 * 3600)),
                                valor: Dinheiro(centavos: 10_000))
        let turnoID = UUID()
        let posicao = PosicaoNoPainel(id: UUID(), estado: .confirmada, profissional: nil, turnoID: turnoID,
                                      verificacao: .pendente, emAtraso: false)
        let vaga = VagaNoPainel(vaga: resumo, modo: .urgencia, estado: .publicada, alertaVagaVazia: false,
                                candidatosPendentes: 0, posicoes: [posicao])
        let painel = Painel(estabelecimentoID: UUID(), vagas: [vaga], checkinsPendentes: [])
        let servidor = ServidorDoCancelamento(recusa: recusa)
        let api = ApiComSessao()
        let leituras = Leituras()
        let viewModel = AcompanhamentoViewModel(
            buscarPainel: {
                if await leituras.proxima() > 1, semReler { throw ErroDaApi(codigo: .semRede) }
                return painel
            },
            confirmar: { _ in throw ErroDaApi(codigo: .desconhecido) },
            reabrir: { _ in throw ErroDaApi(codigo: .desconhecido) },
            cancelarPosicao: { _, _ in
                try await servidor.responder()
                return ResultadoCancelamento(posicaoID: posicao.id, falta: false, reaberta: true, novaPosicaoID: UUID())
            },
            cancelarVaga: { id, _ in
                try await servidor.responder()
                return VagaCancelada(vagaID: id, estado: .cancelada, posicoesCanceladas: 1)
            },
            fila: fila, api: api, contaID: UUID(), armazenamentoAvaliacoes: ArmazenamentoAvaliacoesEmMemoria()
        )
        await viewModel.carregar()
        return Cena(viewModel: viewModel, servidor: servidor, api: api, vaga: vaga,
                    turno: try #require(viewModel.turno(turnoID: turnoID)))
    }

    private func confirmar(_ folha: CancelamentoViewModel) -> Task<Void, Never> {
        folha.motivo = .movimentoMenor
        return Task { await folha.confirmar() }
    }

    @Test("A falha da posição fica no turno e no detalhe da vaga, depois de um aviso, até a casa fechar")
    func falhaDaPosicao() async throws {
        let cena = try await cena(recusa: .posicaoNaoCancelavel)
        let folha = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        let envio = confirmar(folha)
        #expect(await cena.servidor.aguardarPedido())
        cena.viewModel.telaAberta(depoisDe: 1)

        await cena.servidor.soltar()
        await envio.value

        let vagaID = cena.vaga.vaga.id
        let posicaoID = cena.turno.posicao.id
        #expect(cena.viewModel.cancelamentosComFalha(vaga: vagaID, posicao: posicaoID).map(\.id) == [folha.id])
        #expect(cena.viewModel.cancelamentosComFalha(vaga: vagaID, posicao: nil).map(\.id) == [folha.id])
        #expect(cena.viewModel.cancelamentosComFalha(vaga: UUID(), posicao: UUID()).isEmpty)
        #expect(cena.viewModel.cancelamentosComFalha(vaga: nil, posicao: nil).isEmpty)
        cena.viewModel.telaAberta(depoisDe: 2)
        #expect(cena.viewModel.criarCancelamento(de: cena.turno) === folha, "o mesmo pedido, com o que foi escrito")

        cena.viewModel.dispensarCancelamento(folha.alvo.id)
        #expect(cena.viewModel.cancelamentosComFalha(vaga: vagaID, posicao: nil).isEmpty)
        #expect(cena.viewModel.criarCancelamento(de: cena.turno) !== folha)
    }

    @Test("A falha do cancelamento da vaga fica no detalhe dela")
    func falhaDaVaga() async throws {
        let cena = try await cena(recusa: .vagaEncerrada)
        let folha = try #require(cena.viewModel.criarCancelamento(da: cena.vaga))
        let envio = confirmar(folha)
        #expect(await cena.servidor.aguardarPedido())
        await cena.servidor.soltar()
        await envio.value

        #expect(cena.viewModel.cancelamentosComFalha(vaga: cena.vaga.vaga.id, posicao: nil).map(\.id) == [folha.id])
    }

    @Test("Com o cancelamento em andamento, voltar reabre o mesmo pedido")
    func emAndamento() async throws {
        let cena = try await cena(recusa: nil)
        let folha = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        let envio = confirmar(folha)
        #expect(await cena.servidor.aguardarPedido())

        let mesma = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        #expect(mesma === folha)
        let repetido = confirmar(mesma)
        await cena.servidor.soltar()
        await envio.value
        await repetido.value

        #expect(await cena.servidor.pedidos == 1)
    }

    @Test("Aceito o cancelamento e sem o painel relido, a posição continua cancelada")
    func aceiteSemReleitura() async throws {
        let cena = try await cena(recusa: nil, semReler: true)
        let folha = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        await cena.servidor.soltar()
        await confirmar(folha).value
        await cena.viewModel.releituraAposCancelamento?.value

        let turnoID = try #require(cena.turno.posicao.turnoID)
        let depois = try #require(cena.viewModel.turno(turnoID: turnoID))
        #expect(depois.posicao.estado == .cancelada)
        #expect(!cena.viewModel.podeCancelar(depois))
    }

    @Test("Na fila não fica guardado: recusado o envio, há um pedido novo")
    func naFilaNaoSeGuarda() async throws {
        let fila = FilaComRecusaDeCancelamento()
        let cena = try await cena(recusa: .semRede, fila: fila)
        let folha = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        await cena.servidor.soltar()
        await confirmar(folha).value
        #expect(folha.estado == .concluido(.naFila))
        #expect(cena.viewModel.criarCancelamento(de: cena.turno) == nil)

        let acao = try #require(try await fila.pendentes().first)
        try await fila.recusar(acao, codigo: .posicaoNaoCancelavel)
        await cena.viewModel.carregarDaFila()

        let nova = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        #expect(nova !== folha)
        #expect(nova.estado == .pronto)
        #expect(cena.viewModel.cancelamentosComFalha(vaga: cena.vaga.vaga.id, posicao: nil).isEmpty)
    }

    @Test("A resposta vale só para a sessão que pediu, no êxito e na falha",
          arguments: [nil, CodigoErroAPI.posicaoNaoCancelavel])
    func outraSessao(recusa: CodigoErroAPI?) async throws {
        let cena = try await cena(recusa: recusa)
        let folha = try #require(cena.viewModel.criarCancelamento(de: cena.turno))
        let envio = confirmar(folha)
        #expect(await cena.servidor.aguardarPedido())
        cena.api.trocarDeSessao()

        await cena.servidor.soltar()
        await envio.value

        #expect(cena.viewModel.resultado == nil)
        #expect(cena.viewModel.cancelamentosComFalha(vaga: cena.vaga.vaga.id, posicao: nil).isEmpty)
        #expect(folha.estado == .pronto)
    }
}
