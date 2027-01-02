import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private let instante = Date(timeIntervalSince1970: 1_800_000_000)

/// A resposta padrão do dublê: a ação continua guardada.
private struct FalhaPassageira: Error {}

/// Anota o que foi mandado, com a sessão esperada, e deixa o teste agir durante o envio.
private final class ApiDaConta: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var turnosEnviados: [UUID] = []
    private var sessoesEnviadas: [SessaoDaAcao?] = []
    private var respostasEnviadas = 0
    private let noEnvio: @Sendable () async throws -> Void
    private let avaliacaoAceita: Bool

    /// Os turnos das chegadas e saídas mandadas.
    var registros: [UUID] { trava.withLock { turnosEnviados } }
    var sessoes: [SessaoDaAcao?] { trava.withLock { sessoesEnviadas } }
    var avaliacoes: Int { trava.withLock { respostasEnviadas } }

    init(
        base: ApiClienteEmMemoria = ApiClienteEmMemoria(), avaliacaoAceita: Bool = false,
        noEnvio: @escaping @Sendable () async throws -> Void = {}
    ) {
        self.noEnvio = noEnvio
        self.avaliacaoAceita = avaliacaoAceita
        super.init(base: base)
    }

    /// Entra na conta do dublê.
    func entrarDeNovo() async throws {
        try await base.entrarDemonstracao(email: "revisao@frila.app", codigo: "codigo-da-revisao")
    }

    /// Como o transporte: fora da sessão esperada, nada sai.
    private func conferir() throws {
        if let esperada = SessaoDaAcao.esperada, sessaoDaAcao() != .aberta(esperada) { throw SessaoDaAcaoRecusada() }
    }

    private func anotar(_ turnoID: UUID) throws {
        try conferir()
        trava.withLock { turnosEnviados.append(turnoID); sessoesEnviadas.append(SessaoDaAcao.esperada) }
    }

    override func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try anotar(turnoID)
        try await noEnvio()
        throw FalhaPassageira()
    }

    override func fazerCheckout(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try anotar(turnoID)
        try await noEnvio()
        throw FalhaPassageira()
    }

    override func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao {
        try conferir()
        trava.withLock { respostasEnviadas += 1 }
        try await noEnvio()
        if avaliacaoAceita { return Avaliacao(turnoID: turnoID, resposta: resposta, criadaEm: instante) }
        throw FalhaPassageira()
    }
}

/// GPS no ponto da vaga, que deixa o teste agir durante a leitura.
private struct LeitorComAcaoNaLeitura: LeitorDeLocalizacao {
    let ponto: Coordenada
    let aoLer: @Sendable () async -> Void

    func permissao() async -> PermissaoDeLocalizacao { .aoUsarPrecisa }
    func pedirPermissao() async -> PermissaoDeLocalizacao { .aoUsarPrecisa }
    func pedirPrecisaoTemporaria(chave: String) async -> PermissaoDeLocalizacao { .aoUsarPrecisa }
    func lerUmaVez(tempoLimite: Duration, precisaoSuficienteMetros: Double) async throws(ErroDeLocalizacao) -> LeituraDeLocalizacao {
        await aoLer()
        return LeituraDeLocalizacao(coordenada: ponto, precisaoHorizontalMetros: 10)
    }
}

/// Fila que não consegue gravar.
private actor FilaQueNaoGrava: FilaDeAcoes {
    struct Falha: Error {}
    func enfileirar(_ acao: AcaoPendente) throws { throw Falha() }
    func pendentes() throws -> [AcaoPendente] { [] }
    func remover(id: UUID) throws {}
    func limpar() throws {}
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {}
    func recusadas() -> [AcaoRecusada] { [] }
}

private final class Esperas: @unchecked Sendable {
    private let trava = NSLock()
    private var anotadas: [Duration] = []
    var lista: [Duration] { trava.withLock { anotadas } }
    func anotar(_ espera: Duration) { trava.withLock { anotadas.append(espera) } }
}

private final class Sinal: @unchecked Sendable {
    private let trava = NSLock()
    private var valor = false
    var marcado: Bool { trava.withLock { valor } }
    func marcar() { trava.withLock { valor = true } }
}

/// Segura o primeiro envio até o teste abrir. Os seguintes passam, para um envio a mais reprovar em vez de travar.
private actor PortaoDoPrimeiroEnvio {
    private(set) var segurou = false
    private var aberto = false
    private var continuacao: CheckedContinuation<Void, Never>?

    func passar() async {
        guard !segurou else { return }
        segurou = true
        guard !aberto else { return }
        await withCheckedContinuation { continuacao = $0 }
    }

    func abrir() {
        aberto = true
        continuacao?.resume()
        continuacao = nil
    }
}

/// Espera a condição, com prazo: sem ele o teste reprova em vez de ficar parado.
private func esperar(_ condicao: @Sendable () async -> Bool) async throws {
    for _ in 0..<500 {
        if await condicao() { return }
        try await Task.sleep(for: .milliseconds(10))
    }
    Issue.record("o que o teste esperava não aconteceu")
}

private func avaliacao(_ contaID: UUID) -> AcaoPendente {
    AcaoPendente(tipo: .avaliacao, turnoID: UUID(), contaID: contaID, instanteDoToque: instante, chave: UUID(), resposta: true)
}

private func armazenamento() throws -> ArmazenamentoSwiftData {
    ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
}

private func acao(_ tipo: TipoAcaoPendente, turnoID: UUID = UUID(), contaID: UUID? = nil) -> AcaoPendente {
    AcaoPendente(tipo: tipo, turnoID: turnoID, contaID: contaID, instanteDoToque: instante, chave: UUID())
}

@Suite("Cada ação pertence à sessão que a pediu")
struct ContaDaAcaoTests {
    @Test("A fila guarda com a conta da sessão")
    func guardaComAConta() async throws {
        let fila = try armazenamento()
        let api = ApiClienteEmMemoria()
        let sessao = try #require(api.sessaoDaAcao().sessao)

        let guardou = try await fila.aplicar(.guardar(acao(.checkin)), da: sessao, lendo: api)

        #expect(guardou)
        #expect(try await fila.pendentes().map(\.contaID) == [sessao.contaID])
    }

    @Test("A fila grava e conclui só na sessão aberta")
    func gravaSoNaSessaoAberta() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let anterior = try #require(api.sessaoDaAcao().sessao)
        let guardada = acao(.checkin, contaID: anterior.contaID)
        try await fila.enfileirar(guardada)
        try await api.entrarDeNovo()

        let guardou = try await fila.aplicar(.guardar(acao(.checkout)), da: anterior, lendo: api)
        let concluiu = try await fila.aplicar(.concluir(guardada), da: anterior, lendo: api)

        #expect(api.sessaoDaAcao().sessao?.contaID == anterior.contaID)
        #expect(!guardou)
        #expect(!concluiu)
        #expect(try await fila.pendentes() == [guardada])
    }

    @Test("Sem sessão, nada é mandado nem concluído")
    func semSessaoNadaSai() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(acao(.checkin, contaID: conta))
        await api.sair(tokenFCM: nil)

        await SincronizadorAcoes(fila: fila, api: api).sincronizar()

        #expect(api.sessaoDaAcao() == .semSessao)
        #expect(api.registros.isEmpty)
        #expect(try await fila.pendentes().count == 1)
    }

    @Test("O que a fila guarda pertence à conta")
    func filaPertenceAConta() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let anterior = try #require(api.sessaoDaAcao().sessao)
        try await fila.enfileirar(acao(.checkin, contaID: anterior.contaID))
        try await api.entrarDeNovo()

        await SincronizadorAcoes(fila: fila, api: api, intervalos: []).sincronizar()

        #expect(api.registros.count == 1)
        #expect(api.sessoes == [api.sessaoDaAcao().sessao])
        #expect(api.sessoes != [anterior])
    }

    @Test("Sem conta anotada, só a presença de um turno da conta é enviada",
          arguments: [TipoAcaoPendente.checkin, .checkout])
    func semContaSegueSoOTurnoDaConta(tipo: TipoAcaoPendente) async throws {
        let fila = try armazenamento()
        let api = ApiDaConta(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoLonge))
        let turno = try #require(try await api.meusTurnos().first { !$0.cancelado })
        try await fila.enfileirar(acao(tipo, turnoID: turno.id))
        try await fila.enfileirar(acao(tipo))
        try await fila.enfileirar(AcaoPendente(tipo: .cancelamentoPosicao, turnoID: turno.id, instanteDoToque: instante,
                                              chave: UUID(), alvoID: turno.posicaoID, motivo: "Imprevisto pessoal"))

        await SincronizadorAcoes(fila: fila, api: api, intervalos: []).sincronizar()

        #expect(api.registros == [turno.id])
        #expect(try await fila.pendentes().count == 3)
        #expect(try await fila.pendentes().allSatisfy { $0.contaID == nil })
    }

    @Test("Cada passagem do reenvio vale para uma sessão")
    func passagemDeUmaSessao() async throws {
        let fila = try armazenamento()
        let base = ApiClienteEmMemoria()
        let api = ApiDaConta(base: base) { await base.sair(tokenFCM: nil) }
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(acao(.checkin, contaID: conta))
        try await fila.enfileirar(acao(.checkin, contaID: conta))

        await SincronizadorAcoes(fila: fila, api: api, intervalos: []).sincronizar()

        #expect(api.registros.count == 1)
        #expect(try await fila.pendentes().count == 2)
    }

    @Test("O efeito da resposta pertence à sessão do pedido")
    func efeitoDaResposta() async throws {
        let fila = try armazenamento()
        let base = ApiClienteEmMemoria()
        let api = ApiDaConta(base: base, avaliacaoAceita: true) {
            try await base.entrarDemonstracao(email: "revisao@frila.app", codigo: "codigo-da-revisao")
        }
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(AcaoPendente(tipo: .avaliacao, turnoID: UUID(), contaID: conta,
                                              instanteDoToque: instante, chave: UUID(), resposta: true))

        await SincronizadorAcoes(fila: fila, api: api, intervalos: []).sincronizar()

        #expect(api.avaliacoes == 1)
        #expect(try await fila.pendentes().count == 1)
    }

    @Test("Falha passageira tem nova tentativa com espera crescente, até o fim da lista")
    func novaTentativa() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(acao(.checkin, contaID: conta))
        let esperas = Esperas()
        let sincronizador = SincronizadorAcoes(fila: fila, api: api, intervalos: [.seconds(1), .seconds(2)],
                                               dormir: { esperas.anotar($0) })

        await sincronizador.sincronizar()
        try await esperar {
            let parado = await sincronizador.parado
            return parado && api.registros.count >= 3
        }

        #expect(api.registros.count == 3)
        #expect(esperas.lista == [.seconds(1), .seconds(2)])
    }

    @Test("Encerrar cancela a nova tentativa agendada")
    func encerrarCancela() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(acao(.checkin, contaID: conta))
        let cancelada = Sinal()
        let sincronizador = SincronizadorAcoes(fila: fila, api: api, dormir: { _ in
            do {
                try await Task.sleep(for: .seconds(3_600))
            } catch {
                cancelada.marcar()
                throw error
            }
        })

        await sincronizador.sincronizar()
        await sincronizador.encerrar()
        try await esperar { cancelada.marcado }

        #expect(api.registros.count == 1)
    }

    @Test("Um pedido durante a passagem espera a vez: nada sai em dobro, e o que entrou no meio sai depois")
    func umaPassagemPorVez() async throws {
        let fila = try armazenamento()
        let portao = PortaoDoPrimeiroEnvio()
        let api = ApiDaConta(avaliacaoAceita: true) { await portao.passar() }
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(avaliacao(conta))
        let sincronizador = SincronizadorAcoes(fila: fila, api: api, intervalos: [])

        let primeira = Task { await sincronizador.sincronizar() }
        try await esperar { await portao.segurou }
        try await fila.enfileirar(avaliacao(conta))
        let segunda = Task { await sincronizador.sincronizar() }
        try await esperar { await sincronizador.rodarDeNovo }
        await portao.abrir()
        await primeira.value
        await segunda.value

        #expect(api.avaliacoes == 2)
        #expect(try await fila.pendentes().isEmpty)
    }

    @Test("Encerrar para a passagem em andamento antes do envio seguinte, e ela não agenda nada", arguments: [false, true])
    func encerrarDuranteAPassagem(falhaPassageira: Bool) async throws {
        let fila = try armazenamento()
        let portao = PortaoDoPrimeiroEnvio()
        let api = ApiDaConta(avaliacaoAceita: true) {
            await portao.passar()
            if falhaPassageira { throw ErroDaApi(codigo: .semRede) }
        }
        let conta = try await api.minhaConta().id
        try await fila.enfileirar(avaliacao(conta))
        try await fila.enfileirar(avaliacao(conta))
        let sincronizador = SincronizadorAcoes(fila: fila, api: api, dormir: { _ in try await Task.sleep(for: .seconds(3_600)) })

        let passagem = Task { await sincronizador.sincronizar() }
        try await esperar { await portao.segurou }
        await sincronizador.encerrar()
        await portao.abrir()
        await passagem.value

        #expect(api.avaliacoes == 1)
        #expect(await sincronizador.parado)
        #expect(try await fila.pendentes().count == (falhaPassageira ? 2 : 1))
    }

    @Test("A chegada sai só na sessão em que foi pedida")
    @MainActor
    func chegadaNaSessaoPedida() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoPerto))
        let modelo = try await presenca(api: api, fila: fila) {
            try? await api.entrarDeNovo()
        }
        let anterior = api.sessaoDaAcao().sessao

        await modelo.iniciar(.checkin)

        #expect(api.sessaoDaAcao().sessao != anterior)
        #expect(api.registros.isEmpty)
        #expect(modelo.mensagemDeErro == TextosDoProfissional.Presenca.falhaAoEnviar)
        #expect(try await fila.pendentes().isEmpty)
    }

    @Test("A chegada pertence à sessão que a pediu", arguments: [false, true])
    @MainActor
    func chegadaDaSessaoQuePediu(mudaNoEnvio: Bool) async throws {
        let fila = try armazenamento()
        let base = ApiClienteEmMemoria(cenario: .turnoConfirmadoPerto)
        // Muda antes do envio, e nada sai; ou com o pedido no ar, que volta sem rede, e nada é guardado.
        let api = ApiDaConta(base: base) {
            guard mudaNoEnvio else { return }
            await base.sair(tokenFCM: nil)
            throw ErroDaApi(codigo: .semRede)
        }
        let modelo = try await presenca(api: api, fila: fila) {
            if !mudaNoEnvio { await base.sair(tokenFCM: nil) }
        }

        await modelo.iniciar(.checkin)

        #expect(api.registros.count == (mudaNoEnvio ? 1 : 0))
        #expect(modelo.mensagemDeErro == (mudaNoEnvio ? TextosDoProfissional.Presenca.falhaAoGuardar
                                                      : TextosDoProfissional.Presenca.falhaAoEnviar))
        #expect(try await fila.pendentes().isEmpty)
    }

    @Test("Sem sessão no toque, a chegada falha sem mandar nem guardar")
    @MainActor
    func chegadaSemSessao() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoPerto))
        let modelo = try await presenca(api: api, fila: fila) {}
        await api.sair(tokenFCM: nil)

        await modelo.iniciar(.checkin)

        #expect(api.registros.isEmpty)
        #expect(modelo.checkin == .naoFeito)
        #expect(modelo.mensagemDeErro == TextosDoProfissional.Presenca.falhaAoEnviar)
        #expect(try await fila.pendentes().isEmpty)
    }

    @Test("Sem rede, a chegada é guardada na sessão em que foi pedida", arguments: [true, false])
    @MainActor
    func chegadaSemRede(mesmaSessao: Bool) async throws {
        let fila = try armazenamento()
        let base = ApiClienteEmMemoria(cenario: .turnoConfirmadoPerto)
        let api = ApiDaConta(base: base) {
            if !mesmaSessao { await base.sair(tokenFCM: nil) }
            throw ErroDaApi(codigo: .semRede)
        }
        let conta = try await api.minhaConta().id
        let modelo = try await presenca(api: api, fila: fila) {}

        await modelo.iniciar(.checkin)

        let contas: [UUID?] = mesmaSessao ? [conta] : []
        let mensagem: String? = mesmaSessao ? nil : TextosDoProfissional.Presenca.falhaAoGuardar
        #expect(try await fila.pendentes().map(\.contaID) == contas)
        #expect((modelo.checkin == .naoFeito) == !mesmaSessao)
        #expect(modelo.mensagemDeErro == mensagem)
    }

    @Test("Dois toques no registro manual mandam um pedido só")
    @MainActor
    func doisToquesNoManual() async throws {
        let fila = try armazenamento()
        let portao = PortaoDoPrimeiroEnvio()
        let api = ApiDaConta(base: ApiClienteEmMemoria(cenario: .turnoConfirmadoPerto)) { await portao.passar() }
        let turno = try #require(try await api.meusTurnos().first { !$0.cancelado })
        let ponto = try Coordenada(latitude: -15.7942, longitude: -47.8822)
        let modelo = PresencaDoTurnoViewModel(turno: turno, api: api, localizacao: LeitorDeLocalizacaoSimulado(resultado: .failure(.semSinal)),
                                              fila: fila, pontoDaVaga: ponto, isentoDaJanela: true)
        await modelo.iniciar(.checkin)

        let primeiro = Task { await modelo.registrarSemGPS() }
        try await esperar { await portao.segurou }
        await modelo.registrarSemGPS()
        await portao.abrir()
        await primeiro.value

        #expect(api.registros.count == 1)
    }

    @Test("Sem rede, o cancelamento é guardado na sessão em que foi pedido", arguments: [true, false])
    @MainActor
    func cancelamentoSemRede(mesmaSessao: Bool) async throws {
        let fila = try armazenamento()
        let api = ApiClienteEmMemoria()
        let conta = try await api.minhaConta().id
        let folha = try cancelamento(fila: fila, leitor: api) { _ in
            if !mesmaSessao { await api.sair(tokenFCM: nil) }
            throw ErroDaApi(codigo: .semRede)
        }

        await folha.confirmar()

        let estado: EstadoDoCancelamento = mesmaSessao ? .concluido(.naFila) : .falha(TextosDoCancelamento.falhaAoGuardar)
        let contas: [UUID?] = mesmaSessao ? [conta] : []
        #expect(folha.estado == estado)
        #expect(try await fila.pendentes().map(\.contaID) == contas)
    }

    @Test("Sem sessão no toque, o cancelamento falha sem ser pedido, e dá para tentar de novo")
    @MainActor
    func cancelamentoSemSessao() async throws {
        let api = ApiClienteEmMemoria()
        await api.sair(tokenFCM: nil)
        let folha = try cancelamento(fila: try armazenamento(), leitor: api) { _ in
            Issue.record("sem sessão, o cancelamento não é pedido")
            throw FalhaPassageira()
        }

        await folha.confirmar()

        #expect(folha.estado == .falha(TextosDoCancelamento.falhaGenerica))
        #expect(folha.podeConfirmar)
    }

    @Test("Sem conseguir gravar, o cancelamento sem rede é uma falha")
    @MainActor
    func cancelamentoSemGravar() async throws {
        let folha = try cancelamento(fila: FilaQueNaoGrava(), leitor: ApiClienteEmMemoria()) { _ in
            throw ErroDaApi(codigo: .semRede)
        }

        await folha.confirmar()

        #expect(folha.estado == .falha(TextosDoCancelamento.falhaAoGuardar))
    }

    @Test("A avaliação pertence à conta da tela")
    @MainActor
    func avaliacaoDaContaDaTela() async throws {
        let fila = try armazenamento()
        let api = ApiDaConta()
        let modelo = AvaliacaoTurnoViewModel(turnoID: UUID(), contaID: UUID(), api: api, fila: fila,
                                             armazenamento: ArmazenamentoAvaliacoesEmMemoria())
        modelo.resposta = true

        let salvou = await modelo.salvar()

        #expect(!salvou)
        #expect(api.avaliacoes == 0)
        #expect(try await fila.pendentes().isEmpty)
    }

    @Test("Sem rede, a avaliação é guardada na sessão em que foi dada")
    @MainActor
    func avaliacaoSemRede() async throws {
        let fila = try armazenamento()
        let base = ApiClienteEmMemoria()
        let api = ApiDaConta(base: base) {
            await base.sair(tokenFCM: nil)
            throw ErroDaApi(codigo: .semRede)
        }
        let conta = try await api.minhaConta().id
        let modelo = AvaliacaoTurnoViewModel(turnoID: UUID(), contaID: conta, api: api, fila: fila,
                                             armazenamento: ArmazenamentoAvaliacoesEmMemoria())
        modelo.resposta = true

        let salvou = await modelo.salvar()

        #expect(!salvou)
        #expect(api.avaliacoes == 1)
        #expect(!modelo.enfileiradoOffline)
        #expect(try await fila.pendentes().isEmpty)
    }

    /// A tela de um turno confirmado, com o GPS no ponto da vaga e sem esperar a janela.
    @MainActor
    private func presenca(api: ApiDaConta, fila: ArmazenamentoSwiftData,
                          aoLer: @escaping @Sendable () async -> Void) async throws -> PresencaDoTurnoViewModel {
        let turno = try #require(try await api.meusTurnos().first { !$0.cancelado })
        let ponto = try Coordenada(latitude: -15.7942, longitude: -47.8822)
        return PresencaDoTurnoViewModel(turno: turno, api: api, localizacao: LeitorComAcaoNaLeitura(ponto: ponto, aoLer: aoLer),
                                        fila: fila, pontoDaVaga: ponto, isentoDaJanela: true)
    }

    @MainActor
    private func cancelamento(
        fila: any FilaDeAcoes, leitor: any LeitorDaSessao,
        executar: @escaping @Sendable (String) async throws -> DesfechoDoCancelamento
    ) throws -> CancelamentoViewModel {
        let folha = CancelamentoViewModel(
            lado: .profissional, alvo: .posicao(id: UUID(), turnoID: UUID()),
            periodo: try Periodo(inicio: instante, fim: instante.addingTimeInterval(4 * 3_600)), fila: fila, leitor: leitor,
            executar: executar
        )
        folha.motivo = .imprevistoPessoal
        return folha
    }
}
