import Foundation
import FrilaDominio
import Testing
@testable import FrilaApresentacao
@testable import FrilaDados

private final class RelogioDeTeste: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var _agora: Date
    init(_ agora: Date) { _agora = agora }
    var agora: Date { trava.withLock { _agora } }
    func avancar(para instante: Date) { trava.withLock { _agora = instante } }
}

/// "Parar de procurar" (contrato 0.2.138): a casa fecha os lugares vazios, quem aceitou continua, e nada reabre depois.
@MainActor
@Suite struct PararDeProcurarTests {
    private static let hora: TimeInterval = 3_600
    private static let agora = Date(timeIntervalSince1970: 1_800_000_000)

    private struct Cena {
        let api: ApiClienteEmMemoria
        let relogio: RelogioDeTeste
        let tela: AcompanhamentoViewModel
        let vagaID: UUID
        let posicaoID: UUID?

        @MainActor var vaga: VagaNoPainel? { tela.vaga(id: vagaID) }
        @MainActor func turno() throws -> TurnoAcompanhado {
            let vaga = try #require(vaga)
            return TurnoAcompanhado(vaga: vaga.vaga, posicao: try #require(vaga.posicoes.first { $0.id == posicaoID }))
        }
    }

    private func montar(comAlguem: Bool = true, cenario: ApiClienteEmMemoria.Cenario = .contratante) async throws -> Cena {
        let relogio = RelogioDeTeste(Self.agora)
        let api = ApiClienteEmMemoria(cenario: cenario, relogio: relogio)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let funcao = try #require(try await api.funcoes().first)
        let inicio = Self.agora.addingTimeInterval(30 * Self.hora)
        let vagaID = try await api.publicarVaga(PublicacaoVaga(
            estabelecimentoID: casa.id, funcaoID: funcao.id, periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * Self.hora)),
            local: "CLS 405, Asa Sul, Brasília - DF", regiaoAdministrativa: "Plano Piloto", ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997),
            valor: Dinheiro(centavos: 12000), posicoes: 2, inclusos: Inclusos(refeicao: true, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", chave: UUID()
        )).vagaID
        let posicaoID = comAlguem ? try await api.candidatar(vagaID: vagaID).posicaoID : nil
        let tela = AcompanhamentoViewModel(api: api, estabelecimentoID: casa.id, agora: { relogio.agora })
        await tela.carregar()
        return Cena(api: api, relogio: relogio, tela: tela, vagaID: vagaID, posicaoID: posicaoID)
    }

    @Test("Fecha o lugar vazio, mantém quem aceitou e não oferece parar de novo")
    func fechaOsLugaresVazios() async throws {
        let cena = try await montar()
        #expect(cena.vaga?.podePararDeProcurar == true)
        #expect(await cena.tela.pararDeProcurar(cena.vagaID) == nil)
        let vaga = try #require(cena.vaga)
        #expect(vaga.buscaEncerrada && !vaga.podePararDeProcurar)
        #expect(vaga.estado == .preenchida)
        #expect(vaga.posicoes.filter { $0.estado == .confirmada }.map(\.id) == [cena.posicaoID])
        #expect(vaga.posicoes.filter { $0.estado == .cancelada }.count == 1)
        let estado = TextosMinhasVagas.estadoDoDetalhe(vaga)
        #expect(estado.0 == "Vaga preenchida")
        #expect(estado.1 == "A casa parou de procurar gente para esta vaga.")
    }

    @Test("Sem ninguém confirmado, a vaga se encerra")
    func semNinguem() async throws {
        let cena = try await montar(comAlguem: false)
        #expect(await cena.tela.pararDeProcurar(cena.vagaID) == nil)
        #expect(cena.vaga?.estado == .encerrada)
        #expect(TextosMinhasVagas.estadoDoDetalhe(try #require(cena.vaga)).1 == "A casa parou de procurar gente para esta vaga.")
    }

    @Test("Repetir devolve a hora da primeira vez")
    func repetir() async throws {
        let cena = try await montar()
        let primeira = try await cena.api.pararDeProcurar(vagaID: cena.vagaID)
        cena.relogio.avancar(para: Self.agora.addingTimeInterval(60))
        #expect(try await cena.api.pararDeProcurar(vagaID: cena.vagaID) == primeira)
    }

    @Test("A vaga que já acabou diz isso, e a tela relê")
    func vagaQueAcabou() async throws {
        let cena = try await montar()
        _ = try await cena.api.cancelarVaga(id: cena.vagaID, motivo: "Evento adiado")
        let erro = try #require(await cena.tela.pararDeProcurar(cena.vagaID))
        #expect(TextosDoAcompanhamento.falhaAoParar(erro) == "Esta vaga já acabou.")
        #expect(cena.vaga?.estado == .cancelada)
    }

    @Test("O servidor anterior não manda o número: o botão não aparece, e parar não chama nada")
    func servidorAnterior() async throws {
        let cena = try await montar(cenario: .servidorAntigo)
        let vaga = try #require(cena.vaga)
        #expect(vaga.posicoesEmOferta == nil && !vaga.podePararDeProcurar)
        #expect(await cena.tela.pararDeProcurar(cena.vagaID) == nil)
        #expect(cena.vaga?.buscaEncerrada == false)
    }

    @Test("Com a chave desligada, como na versão da loja, a tela não oferece nem chama parar, mesmo com o número do servidor")
    func chaveDesligada() async throws {
        #expect(AcompanhamentoViewModel.pararLigadoNestaVersao, "a versão de teste vem ligada")
        let cena = try await montar()
        let painel = try #require(cena.tela.painel)
        let api = cena.api
        let agora = Self.agora
        let loja = AcompanhamentoViewModel(
            buscarPainel: { painel }, confirmar: { try await api.confirmarCheckinManual(turnoID: $0) },
            reabrir: { try await api.reabrirPorAtraso(posicaoID: $0) }, pararBusca: { try await api.pararDeProcurar(vagaID: $0) },
            agora: { agora }, pararLigado: false
        )
        await loja.carregar()
        let vaga = try #require(loja.vaga(id: cena.vagaID))
        #expect(vaga.podePararDeProcurar)
        #expect(!loja.podePararDeProcurar(vaga))
        #expect(await loja.pararDeProcurar(cena.vagaID) == nil)
        await cena.tela.carregar()
        #expect(cena.vaga?.buscaEncerrada == false)
    }

    @Test("Depois do início, o lugar vazio comum não está em oferta: sem botão, e a tela não promete a lista")
    func depoisDoInicio() async throws {
        let cena = try await montar()
        cena.relogio.avancar(para: Self.agora.addingTimeInterval(31 * Self.hora))
        await cena.tela.carregar()
        let vaga = try #require(cena.vaga)
        #expect(vaga.posicoesEmOferta == 0 && !vaga.podePararDeProcurar)
        #expect(TextosMinhasVagas.estadoDoDetalhe(vaga).1 == "Os lugares vazios não estão mais sendo oferecidos.")
    }

    @Test("Cancelar quem aceitou, com a busca encerrada: a folha e o aviso dizem que o lugar não reabre")
    func cancelarComABuscaEncerrada() async throws {
        let cena = try await montar()
        _ = await cena.tela.pararDeProcurar(cena.vagaID)
        let folha = try #require(cena.tela.criarCancelamento(de: try cena.turno()))
        #expect(folha.aviso.hasSuffix("O turno desta pessoa é cancelado, e ela recebe um aviso. Não conta como falta. A casa parou de procurar gente, então o lugar não reabre. Os outros confirmados da vaga não mudam."))
        folha.motivo = .movimentoMenor
        await folha.confirmar()
        #expect(cena.tela.resultado == .posicaoCanceladaSemBusca)
        #expect(cena.vaga?.posicoes.contains { $0.estado == .aberta } == false)
    }

    @Test("A falta com a busca encerrada não promete outra pessoa, nem antes nem depois")
    func faltaComABuscaEncerrada() async throws {
        let cena = try await montar()
        _ = await cena.tela.pararDeProcurar(cena.vagaID)
        cena.relogio.avancar(para: Self.agora.addingTimeInterval(30 * Self.hora + 20 * 60))
        await cena.tela.carregar()
        cena.tela.pedirReabertura(try cena.turno())
        let pedido = try #require(cena.tela.reaberturaEmConfirmacao)
        #expect(TextosDoAcompanhamento.avisoDeReabertura(pedido, buscaEncerrada: cena.tela.buscaEncerrada(pedido)).hasSuffix(". A casa parou de procurar gente, então o lugar não reabre."))
        await cena.tela.confirmarReabertura()?.value
        #expect(cena.tela.resultado == .lugarNaoReabriu(falta: true, buscaEncerrada: true))
        #expect(TextosDoAcompanhamento.resultado(.lugarNaoReabriu(falta: true, buscaEncerrada: true)) == "Falta registrada. A casa parou de procurar gente, e o lugar não reabriu.")
        #expect(TextosDoAcompanhamento.resultado(.lugarNaoReabriu(falta: false, buscaEncerrada: true)) == "Turno encerrado. Não conta como falta para o profissional. A casa parou de procurar gente, e o lugar não reabriu.")
        #expect(TextosDoAcompanhamento.resultado(.lugarNaoReabriu(falta: true, buscaEncerrada: false)) == "Falta registrada. O lugar não reabriu.")
        #expect(TextosDoAcompanhamento.resultado(.lugarNaoReabriu(falta: false, buscaEncerrada: false)) == "Turno encerrado. Não conta como falta para o profissional. O lugar não reabriu.")
    }

    @Test("O painel guardado por uma versão anterior ainda se lê")
    func painelAntigo() throws {
        let vaga = VagaNoPainel(
            vaga: VagaResumo(id: UUID(), funcao: "Garçom", local: "CLS 405", regiaoAdministrativa: "Plano Piloto",
                             periodo: try Periodo(inicio: Self.agora, fim: Self.agora.addingTimeInterval(Self.hora)), valor: Dinheiro(centavos: 12000)),
            modo: .urgencia, estado: .publicada, alertaVagaVazia: false, candidatosPendentes: 0, posicoes: [])
        let lida = try JSONDecoder().decode(VagaNoPainel.self, from: JSONEncoder().encode(vaga))
        #expect(lida.posicoesEmOferta == nil && lida.buscaEncerradaEm == nil)
    }
}
