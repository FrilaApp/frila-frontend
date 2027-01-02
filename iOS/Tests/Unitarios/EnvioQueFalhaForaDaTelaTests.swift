import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Segura as respostas até o teste liberar.
private actor PortaoDaResposta {
    private var aberto = false
    private var esperando: [CheckedContinuation<Void, Never>] = []

    func esperar() async {
        guard !aberto else { return }
        await withCheckedContinuation { esperando.append($0) }
    }

    func abrir() {
        aberto = true
        esperando.forEach { $0.resume() }
        esperando = []
    }
}

/// A ajuda e a avaliação esperam o portão; com `falha`, é o que voltam.
private final class ApiDosEnvios: ApiClienteEncaminhador, @unchecked Sendable {
    let portao = PortaoDaResposta()
    private let trava = NSLock()
    private var _falha: ErroDaApi? = ErroDaApi(codigo: .desconhecido)
    private var _chaves: [UUID] = []
    private var _avaliacoes = 0

    var falha: ErroDaApi? {
        get { trava.withLock { _falha } }
        set { trava.withLock { _falha = newValue } }
    }
    var chaves: [UUID] { trava.withLock { _chaves } }
    var pedidos: Int { trava.withLock { _chaves.count + _avaliacoes } }

    override func abrirSuporte(turnoID: UUID, categoria: CategoriaSuporte, chave: UUID) async throws -> Protocolo {
        trava.withLock { _chaves.append(chave) }
        await portao.esperar()
        if let falha { throw falha }
        return Protocolo(ocorrenciaID: UUID(), tipo: .suporte, criadaEm: .now,
                         prazoRespostaAte: DataCivil.deSaoPaulo(.now, somandoDias: 7)!)
    }

    override func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao {
        trava.withLock { _avaliacoes += 1 }
        await portao.esperar()
        if let falha { throw falha }
        return Avaliacao(turnoID: turnoID, resposta: resposta, criadaEm: .now)
    }

    /// Com limite: se o pedido não sair, o teste falha em vez de ficar parado.
    func aguardarPedido() async -> Bool {
        for _ in 0..<200 where pedidos == 0 { try? await Task.sleep(for: .milliseconds(10)) }
        return pedidos > 0
    }
}

@MainActor
private final class EmailsAbertos {
    var total = 0
}

@MainActor
@Suite("Ajuda e avaliação que falham depois de a tela sair", .timeLimit(.minutes(1)))
struct EnvioQueFalhaForaDaTelaTests {
    private let envios = EnviosDosTurnos()
    private let api = ApiDosEnvios()
    private let armazenamento = ArmazenamentoAvaliacoesEmMemoria()

    private func turnoConcluido() throws -> Turno {
        let fim = Date.now.addingTimeInterval(-3_600)
        let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar do Lago", regiaoAdministrativa: "Plano Piloto",
                              periodo: try Periodo(inicio: fim.addingTimeInterval(-4 * 3_600), fim: fim),
                              valor: Dinheiro(centavos: 15_000))
        let reputacao = Reputacao(positivas: 1, total: 1, taxaComparecimento: nil, turnosConsiderados: 1, turnosRealizados: 1)
        return Turno(id: UUID(), posicaoID: UUID(), vaga: vaga,
                     contraparte: PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar do Lago", reputacao: reputacao),
                     verificacao: .verificado, valorAcordado: vaga.valor, podeAvaliar: true)
    }

    private func abrirTela(_ turno: Turno, conta: UUID) -> MeuTurnoViewModel {
        let tela = MeuTurnoViewModel(turno: turno, api: api, contaID: conta, armazenamentoAvaliacoes: armazenamento)
        envios.adotar(tela)
        tela.retomarEnvios()
        return tela
    }

    private func contaDaSessao() async throws -> UUID { try await api.minhaConta().id }

    private func enviar(_ ajuda: SuporteTurnoViewModel, _ emails: EmailsAbertos) -> Task<Void, Never> {
        Task { await ajuda.registrarEEnviar(abridorURL: { _ in emails.total += 1 }) }
    }

    @Test("Pega: a ajuda que falha depois de a tela sair não é dita no turno, e o relato se perde")
    func ajudaQueFalhaForaDaTela() async throws {
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        var primeira: MeuTurnoViewModel? = abrirTela(turno, conta: conta)
        let ajuda = try #require(primeira?.criarAjuda())
        ajuda.folhaApareceu()
        ajuda.relato = "Relato sintético"
        let envio = enviar(ajuda, EmailsAbertos())
        #expect(await api.aguardarPedido())
        ajuda.folhaSumiu()
        primeira = nil

        await api.portao.abrir()
        await envio.value
        let volta = abrirTela(turno, conta: conta)

        #expect(volta.falhaDaAjuda == TextosDoSuporte.erroAoRegistrarChamado)
        let reaberta = volta.criarAjuda()
        #expect(reaberta === ajuda, "o mesmo pedido, com o relato e a chave")

        // O reenvio, mesmo com o texto mudado, vai com a mesma chave: não abre um segundo chamado.
        reaberta.folhaApareceu()
        reaberta.relato = "Outro relato sintético"
        await reaberta.registrarEEnviar(abridorURL: { _ in })
        #expect(api.chaves.count == 2)
        #expect(Set(api.chaves).count == 1)

        volta.envioDeAjuda?.dispensarFalha()
        #expect(volta.falhaDaAjuda == nil)
    }

    @Test("Pega: sem resposta, trocar o motivo seguir com a chave do anterior e ficar registrado com o motivo antigo")
    func outroMotivoSemResposta() async throws {
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let ajuda = abrirTela(turno, conta: conta).criarAjuda()
        ajuda.relato = "Relato sintético"
        await ajuda.registrarEEnviar(abridorURL: { _ in })

        ajuda.motivo = .riscoSeguranca
        await ajuda.registrarEEnviar(abridorURL: { _ in })

        #expect(api.chaves.count == 2)
        #expect(Set(api.chaves).count == 2)
    }

    @Test("Guarda: sem resposta, o mesmo motivo repete a chave, mesmo depois de passar por outro")
    func mesmoMotivoSemResposta() async throws {
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let ajuda = abrirTela(turno, conta: conta).criarAjuda()
        ajuda.relato = "Relato sintético"
        for motivo in [MotivoSuporteTurno.atrasoOuImprevisto, .riscoSeguranca, .atrasoOuImprevisto, .atrasoOuImprevisto] {
            ajuda.motivo = motivo
            await ajuda.registrarEEnviar(abridorURL: { _ in })
        }

        let chaves = api.chaves
        #expect(chaves.count == 4)
        #expect(chaves.first == chaves.last)
        #expect(chaves[2] == chaves[3])
        #expect(chaves[0] == chaves[2])
    }

    @Test("Pega: a ajuda aceita com a folha fechada abrir o e-mail sozinha, ou o protocolo sumir ao reabrir")
    func ajudaAceitaComAFolhaFechada() async throws {
        api.falha = nil
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let primeira = abrirTela(turno, conta: conta)
        let ajuda = primeira.criarAjuda()
        let emails = EmailsAbertos()
        ajuda.folhaApareceu()
        ajuda.relato = "Relato sintético"
        let envio = enviar(ajuda, emails)
        #expect(await api.aguardarPedido())
        ajuda.folhaSumiu()

        await api.portao.abrir()
        await envio.value

        #expect(emails.total == 0)
        #expect(!ajuda.falhaAoAbrirEmail)
        #expect(!ajuda.mostrandoCompositorNativo)
        let volta = abrirTela(turno, conta: conta)
        #expect(volta.falhaDaAjuda == nil)
        #expect(volta.criarAjuda() === ajuda)
        #expect(ajuda.protocolo != nil)
    }

    @Test("Pega: com a folha ainda aberta, o mesmo motivo abrir outro chamado, ou outro motivo não abrir")
    func motivoDepoisDeAceita() async throws {
        api.falha = nil
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let tela = abrirTela(turno, conta: conta)
        let ajuda = tela.criarAjuda()
        ajuda.relato = "Relato sintético"
        await ajuda.registrarEEnviar(abridorURL: { _ in })

        let reaberta = tela.criarAjuda()
        await reaberta.registrarEEnviar(abridorURL: { _ in })
        #expect(api.chaves.count == 1)

        reaberta.motivo = .riscoSeguranca
        await reaberta.registrarEEnviar(abridorURL: { _ in })
        #expect(api.chaves.count == 2)
        #expect(Set(api.chaves).count == 2)
    }

    @Test("Pega: depois de aceita e vista, uma segunda ocorrência com o mesmo motivo não abrir chamado novo")
    func segundaOcorrencia() async throws {
        api.falha = nil
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let tela = abrirTela(turno, conta: conta)
        let primeira = tela.criarAjuda()
        primeira.folhaApareceu()
        primeira.relato = "Relato sintético"
        await primeira.registrarEEnviar(abridorURL: { _ in })
        primeira.folhaSumiu()

        let segunda = tela.criarAjuda()
        #expect(segunda !== primeira)
        segunda.relato = "Outro relato sintético"
        await segunda.registrarEEnviar(abridorURL: { _ in })

        #expect(api.chaves.count == 2)
        #expect(Set(api.chaves).count == 2)
        #expect(abrirTela(turno, conta: conta).criarAjuda() === segunda, "a segunda ainda não foi vista saindo de cena")
    }

    @Test("Pega: Fechar o aviso, com a resposta perdida, jogar fora o relato e a chave")
    func fecharOAviso() async throws {
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let tela = abrirTela(turno, conta: conta)
        let ajuda = tela.criarAjuda()
        ajuda.folhaApareceu()
        ajuda.relato = "Relato sintético"
        await ajuda.registrarEEnviar(abridorURL: { _ in })
        ajuda.folhaSumiu()

        tela.envioDeAjuda?.dispensarFalha()

        #expect(tela.falhaDaAjuda == nil)
        let reaberta = abrirTela(turno, conta: conta).criarAjuda()
        #expect(reaberta === ajuda)
        #expect(reaberta.relato == "Relato sintético")
        reaberta.folhaApareceu()
        await reaberta.registrarEEnviar(abridorURL: { _ in })
        #expect(api.chaves.count == 2)
        #expect(Set(api.chaves).count == 1)
    }

    @Test("Pega: aceita com a folha fechada, o turno não dizer que o relato ainda não foi")
    func aceitaSemEmail() async throws {
        api.falha = nil
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        var primeira: MeuTurnoViewModel? = abrirTela(turno, conta: conta)
        let ajuda = try #require(primeira?.criarAjuda())
        ajuda.folhaApareceu()
        ajuda.relato = "Relato sintético"
        let envio = enviar(ajuda, EmailsAbertos())
        #expect(await api.aguardarPedido())
        ajuda.folhaSumiu()
        primeira = nil
        await api.portao.abrir()
        await envio.value

        let volta = abrirTela(turno, conta: conta)
        #expect(volta.faltaOEmailDaAjuda)
        #expect(volta.falhaDaAjuda == nil)
        let reaberta = volta.criarAjuda()
        #expect(reaberta === ajuda)
        reaberta.folhaApareceu()
        reaberta.folhaSumiu()
        #expect(!volta.faltaOEmailDaAjuda)
        #expect(volta.criarAjuda() !== ajuda)
    }

    @Test("Pega: na casa, aceita com a folha fechada, o turno não dizer que o relato ainda não foi")
    func aceitaSemEmailNaCasa() async throws {
        api.falha = nil
        let conta = try await contaDaSessao()
        let vm = casa(conta: conta)
        let turno = try turnoDaCasa()
        let ajuda = vm.criarAjuda(de: turno, api: api)
        ajuda.folhaApareceu()
        ajuda.relato = "Relato sintético"
        let envio = enviar(ajuda, EmailsAbertos())
        #expect(await api.aguardarPedido())
        ajuda.folhaSumiu()
        await api.portao.abrir()
        await envio.value

        #expect(vm.faltaOEmailDaAjuda(turno))
    }

    @Test("Pega: a avaliação que falha depois de a tela sair não é dita no turno")
    func avaliacaoQueFalhaForaDaTela() async throws {
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        var primeira: MeuTurnoViewModel? = abrirTela(turno, conta: conta)
        let avaliacao = try #require(primeira?.criarAvaliacaoViewModel())
        avaliacao.resposta = true
        let envio = Task { await avaliacao.salvar() }
        #expect(await api.aguardarPedido())
        primeira = nil

        await api.portao.abrir()
        _ = await envio.value
        let volta = abrirTela(turno, conta: conta)

        #expect(volta.falhaDaAvaliacao != nil)
        #expect(volta.criarAvaliacaoViewModel() === avaliacao)
        #expect(avaliacao.resposta == true)
        avaliacao.dispensarFalha()
        #expect(volta.falhaDaAvaliacao == nil)
    }

    @Test("Guarda: o turno lido já avaliado não mostra a falha que ficou")
    func turnoLidoAvaliadoVence() async throws {
        await api.portao.abrir()
        let turno = try turnoConcluido()
        let conta = try await contaDaSessao()
        let avaliacao = try #require(abrirTela(turno, conta: conta).criarAvaliacaoViewModel())
        avaliacao.resposta = true
        _ = await avaliacao.salvar()

        let lido = turno.com(avaliacao: Avaliacao(turnoID: turno.id, resposta: true, criadaEm: .now))

        #expect(abrirTela(lido, conta: conta).falhaDaAvaliacao == nil)
    }

    private func casa(conta: UUID) -> AcompanhamentoViewModel {
        let painel = Painel(estabelecimentoID: UUID(), vagas: [], checkinsPendentes: [])
        return AcompanhamentoViewModel(
            buscarPainel: { painel },
            confirmar: { _ in throw ErroDaApi(codigo: .desconhecido) },
            reabrir: { _ in throw ErroDaApi(codigo: .desconhecido) },
            agora: { .now },
            api: api,
            contaID: conta,
            armazenamentoAvaliacoes: armazenamento
        )
    }

    private func turnoDaCasa() throws -> TurnoAcompanhado {
        let turno = try turnoConcluido()
        let posicao = PosicaoNoPainel(id: UUID(), estado: .cumprida, profissional: nil, turnoID: UUID(),
                                      verificacao: .verificado, emAtraso: false)
        return TurnoAcompanhado(vaga: turno.vaga, posicao: posicao)
    }

    @Test("Pega: na casa, a ajuda que falha depois de a pessoa sair do turno não é dita, e o relato se perde")
    func ajudaDaCasa() async throws {
        await api.portao.abrir()
        let conta = try await contaDaSessao()
        let vm = casa(conta: conta)
        let turno = try turnoDaCasa()
        let ajuda = vm.criarAjuda(de: turno, api: api)
        ajuda.relato = "Relato sintético"
        await ajuda.registrarEEnviar(abridorURL: { _ in })

        #expect(vm.falhaDaAjuda(turno) == TextosDoSuporte.erroAoRegistrarChamado)
        #expect(vm.criarAjuda(de: turno, api: api) === ajuda)
    }

    @Test("Pega: na casa, a avaliação que falha não é dita na tela do turno")
    func avaliacaoDaCasa() async throws {
        await api.portao.abrir()
        let conta = try await contaDaSessao()
        let vm = casa(conta: conta)
        let turno = try turnoDaCasa()
        let avaliacao = try #require(vm.criarAvaliacaoViewModel(para: turno, api: api))
        avaliacao.resposta = true
        _ = await avaliacao.salvar()

        #expect(vm.falhaDaAvaliacao(turno) != nil)
        avaliacao.dispensarFalha()
        #expect(vm.falhaDaAvaliacao(turno) == nil)
    }
}
