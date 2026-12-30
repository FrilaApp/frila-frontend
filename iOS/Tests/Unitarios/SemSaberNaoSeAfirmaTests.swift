import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Meus turnos que devolve, em ordem, o que o teste mandar; a última resposta se repete.
private final class TurnosEmFila: TurnoRepositorio, @unchecked Sendable {
    private let trava = NSLock()
    private var respostas: [Result<LeituraDeTurnos, ErroDaApi>]

    init(_ respostas: [Result<LeituraDeTurnos, ErroDaApi>]) { self.respostas = respostas }

    func ler() async throws -> LeituraDeTurnos {
        try trava.withLock { respostas.count > 1 ? respostas.removeFirst() : respostas[0] }.get()
    }

    func meusTurnos() async throws -> [Turno] { try await ler().turnos }
}

/// Monitor que responde os estados dados e encerra.
struct RedeDeTeste: MonitorDeConexao {
    let valores: [Bool]

    init(_ valores: Bool...) { self.valores = valores }

    func estados() -> AsyncStream<Bool> {
        AsyncStream { continuacao in
            valores.forEach { continuacao.yield($0) }
            continuacao.finish()
        }
    }
}

private let copiaVazia: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [], origem: .cache))
private let servidorSemTurnos: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [], origem: .rede))

private func umTurno() async throws -> Turno {
    let api = ApiClienteEmMemoria()
    let vaga = try #require(try await api.vagasAbertas().first)
    _ = try await api.candidatar(vagaID: vaga.id)
    return try #require(try await api.meusTurnos().first)
}

private var semConexao: String { MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede)) }

@Suite("Sem saber não se afirma: o turno do aviso")
struct TurnoDoAvisoSemLeituraTests {
    @Test("Turno que não está na cópia do aparelho não vira não encontrado")
    func copiaNaoNega() async {
        let copia = TurnosEmFila([copiaVazia])
        #expect(await BuscaDoTurnoDoAviso.procurar(UUID(), em: copia) == .semConexao)
        #expect(await BuscaDoTurnoDoAviso.procurar(UUID(), em: copia, faltaRede: { false }) == .falha,
                "com rede, o servidor é que não respondeu")
    }

    @Test("A cópia serve para achar, e só o servidor autoriza dizer que não há")
    func achaNaCopiaENegaPeloServidor() async throws {
        let turno = try await umTurno()
        let copia = TurnosEmFila([.success(LeituraDeTurnos(turnos: [turno], origem: .cache))])
        #expect(await BuscaDoTurnoDoAviso.procurar(turno.id, em: copia) == .achou(turno))
        #expect(await BuscaDoTurnoDoAviso.procurar(UUID(), em: TurnosEmFila([servidorSemTurnos])) == .naoEncontrado)
    }

    @Test("A volta da rede troca o que não se sabia pelo que a leitura disser, e só isso")
    func redeDeVolta() {
        #expect(BuscaDoTurnoDoAviso.semConexao.comARedeDeVolta(.falha) == .falha)
        #expect(BuscaDoTurnoDoAviso.falha.comARedeDeVolta(.naoEncontrado) == .naoEncontrado)
        #expect(BuscaDoTurnoDoAviso.naoEncontrado.comARedeDeVolta(.falha) == .naoEncontrado)
        #expect(BuscaDoTurnoDoAviso.carregando.comARedeDeVolta(.falha) == .carregando)
    }
}

@MainActor
@Suite("Sem saber não se afirma: Meus turnos")
struct MeusTurnosSemLeituraTests {
    @Test("Sem resposta do servidor e sem cópia não é nenhum turno confirmado")
    func copiaVaziaNaoEVazio() async {
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([copiaVazia]))
        await viewModel.carregar()
        #expect(viewModel.estado == .falha(semConexao))
    }

    @Test("Com rede no aparelho, a mesma falta de resposta não fala em conexão")
    func servidorQueNaoAtende() async {
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([copiaVazia]), monitor: RedeDeTeste(true))
        await viewModel.carregar()
        #expect(viewModel.estado == .falha(TextosDoProfissional.Turnos.erroAoCarregar))
    }

    @Test("Releitura sem resposta não apaga a lista que está na tela")
    func listaFica() async throws {
        let turno = try await umTurno()
        let comTurno: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .rede))
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([comTurno, copiaVazia]), monitor: RedeDeTeste(false))
        await viewModel.carregar()

        await viewModel.atualizarEmSilencio()
        #expect(viewModel.estado == .carregada(turnos: [turno], origem: .cache), "a lista fica, com o aviso")

        await viewModel.atualizar()
        #expect(viewModel.estado == .carregada(turnos: [turno], origem: .cache))
        #expect(viewModel.faltaRede)
    }

    @Test("Servidor respondendo erro ao atualizar não troca a lista boa pela tela de erro")
    func erroDoServidorNaoTiraALista() async throws {
        let turno = try await umTurno()
        let comTurno: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .rede))
        let viewModel = MeusTurnosViewModel(
            repositorio: TurnosEmFila([comTurno, .failure(ErroDaApi(codigo: .desconhecido))]), monitor: RedeDeTeste(false)
        )
        await viewModel.carregar()

        await viewModel.atualizar()
        #expect(viewModel.estado == .carregada(turnos: [turno], origem: .cache))
        #expect(!viewModel.faltaRede, "o servidor respondeu: não é falta de conexão")
    }

    @Test("A cópia do aparelho não encolhe a lista que está na tela", arguments: [false, true])
    func copiaNaoEncolhe(silenciosa: Bool) async throws {
        let turno = try await umTurno()
        let doServidor: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno, turno], origem: .rede))
        let copia: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .cache))
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([doServidor, copia]), monitor: RedeDeTeste(false))
        await viewModel.carregar()

        if silenciosa { await viewModel.atualizarEmSilencio() } else { await viewModel.atualizar() }
        #expect(viewModel.estado == .carregada(turnos: [turno, turno], origem: .cache))
        #expect(viewModel.avisoDaLista == TextosDoProfissional.Turnos.avisoCache)
    }

    @Test("Sem acesso, a lista sai da tela na hora",
          arguments: [CodigoErroAPI.naoAutenticado, .dispositivoNaoVerificado, .senhaPendente, .semPermissao, .contaSuspensa],
          [false, true])
    func semAcesso(codigo: CodigoErroAPI, silenciosa: Bool) async throws {
        let turno = try await umTurno()
        let comTurno: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .rede))
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([comTurno, .failure(ErroDaApi(codigo: codigo))]))
        await viewModel.carregar()

        if silenciosa { await viewModel.atualizarEmSilencio() } else { await viewModel.atualizar() }
        #expect(viewModel.estado == .falha(TextosDoProfissional.Turnos.erroAoCarregar))
        #expect(viewModel.turnos.isEmpty)
    }

    @Test("A rede voltou e o servidor não respondeu: a tela deixa de dizer sem conexão")
    func voltaSemServidor() async throws {
        let semLista = MeusTurnosViewModel(repositorio: TurnosEmFila([copiaVazia]), monitor: RedeDeTeste(false))
        await semLista.carregar()
        semLista.monitor = RedeDeTeste(true)
        await semLista.relerComRede()
        #expect(semLista.estado == .falha(TextosDoProfissional.Turnos.erroAoCarregar))

        let turno = try await umTurno()
        let copia: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .cache))
        let comLista = MeusTurnosViewModel(repositorio: TurnosEmFila([copia]), monitor: RedeDeTeste(false))
        await comLista.carregar()
        #expect(comLista.avisoDaLista == TextosDoProfissional.Turnos.avisoCache)
        comLista.monitor = RedeDeTeste(true)
        await comLista.relerComRede()
        #expect(comLista.avisoDaLista == TextosDoProfissional.Turnos.desatualizada)
        #expect(comLista.estado == .carregada(turnos: [turno], origem: .cache))
    }

    @Test("Com turnos na tela, o aviso não diz que não carregou")
    func avisoComLista() async throws {
        let turno = try await umTurno()
        let comTurno: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .rede))
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([comTurno, .failure(ErroDaApi(codigo: .desconhecido))]))
        await viewModel.carregar()
        #expect(viewModel.avisoDaLista == nil)

        await viewModel.atualizar()
        #expect(viewModel.avisoDaLista == TextosDoProfissional.Turnos.desatualizada)
    }

    @Test("Quando a rede volta, só a resposta do servidor troca a tela")
    func voltaDaRede() async throws {
        let turno = try await umTurno()
        let doServidor: Result<LeituraDeTurnos, ErroDaApi> = .success(LeituraDeTurnos(turnos: [turno], origem: .rede))
        let viewModel = MeusTurnosViewModel(repositorio: TurnosEmFila([copiaVazia, copiaVazia, doServidor]))
        await viewModel.carregar()

        await viewModel.relerComRede()
        #expect(viewModel.estado == .falha(semConexao), "outra cópia vazia não vira lista")

        await viewModel.relerComRede()
        #expect(viewModel.estado == .carregada(turnos: [turno], origem: .rede))
    }
}

@MainActor
@Suite("Falta de rede e volta da rede")
struct RedeDaTelaTests {
    @Test("Falta rede só quando o aparelho diz que está sem ela")
    func falta() async {
        #expect(await RedeDaTela.falta(em: nil))
        #expect(await RedeDaTela.falta(em: RedeDeTeste(false)))
        #expect(!(await RedeDaTela.falta(em: RedeDeTeste(true))))
    }

    @Test("Relê na primeira resposta com rede e a cada volta, não a cada repetição")
    func aCadaVolta() async {
        var vezes = 0
        await RedeDaTela.aCadaVolta(em: RedeDeTeste(false, true, true, false, true)) { vezes += 1 }
        #expect(vezes == 2)
        vezes = 0
        await RedeDaTela.aCadaVolta(em: RedeDeTeste(false)) { vezes += 1 }
        #expect(vezes == 0)
    }
}
