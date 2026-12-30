import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Observation
import Testing

private typealias ViewModel = PresencaDoTurnoViewModel

/// Relógio que o teste avança entre um toque e outro.
private final class RelogioDeToque: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var _agora: Date
    init(_ agora: Date) { _agora = agora }
    var agora: Date { trava.withLock { _agora } }
    func avancar(_ segundos: TimeInterval) { trava.withLock { _agora = _agora.addingTimeInterval(segundos) } }
}

/// Contagem que os blocos `@Sendable` dos testes podem mudar.
private final class Contador: @unchecked Sendable {
    private let trava = NSLock()
    private var _valor = 0
    var valor: Int { trava.withLock { _valor } }
    @discardableResult
    func somar() -> Int { trava.withLock { _valor += 1; return _valor } }
}

private struct RegistroEnviado: Equatable {
    let turnoID: UUID
    let distanciaMetros: Int?
    let registradoEm: Date
}

/// O dublê do contrato, com o que o teste precisa por cima: anotar o que foi enviado, cortar a rede
/// e recusar o registro.
private final class ApiDePresenca: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _semRede = false
    private var _erro: ErroDaApi?
    private var _erroNaSaida: ErroDaApi?
    private var _checkins: [RegistroEnviado] = []
    private var _checkouts: [RegistroEnviado] = []
    private var _detalhes = 0

    var semRede: Bool {
        get { trava.withLock { _semRede } }
        set { trava.withLock { _semRede = newValue } }
    }
    var erro: ErroDaApi? {
        get { trava.withLock { _erro } }
        set { trava.withLock { _erro = newValue } }
    }
    /// Só o check-out falha, com o erro dado: a chegada da mesma fila segue o resto do dublê.
    var erroNaSaida: ErroDaApi? {
        get { trava.withLock { _erroNaSaida } }
        set { trava.withLock { _erroNaSaida = newValue } }
    }
    var checkins: [RegistroEnviado] { trava.withLock { _checkins } }
    var checkouts: [RegistroEnviado] { trava.withLock { _checkouts } }
    var detalhes: Int { trava.withLock { _detalhes } }

    private func exigirRede() throws {
        if semRede { throw ErroDaApi(codigo: .semRede) }
    }

    override func detalheDaVaga(id: UUID) async throws -> Vaga {
        trava.withLock { _detalhes += 1 }
        try exigirRede()
        return try await base.detalheDaVaga(id: id)
    }

    override func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try exigirRede()
        if let erro { throw erro }
        trava.withLock { _checkins.append(RegistroEnviado(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)) }
        return try await base.fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }
    override func fazerCheckout(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try exigirRede()
        if let erroNaSaida { throw erroNaSaida }
        if let erro { throw erro }
        trava.withLock { _checkouts.append(RegistroEnviado(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)) }
        return try await base.fazerCheckout(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }
}

/// O GPS com o alerta de permissão do sistema aberto e sem resposta: `pedirPermissao` só volta quando
/// o teste fecha o alerta, e ignora o cancelamento, como a chamada do sistema.
private final class LeitorComAlertaAberto: LeitorDeLocalizacao, @unchecked Sendable {
    private let trava = NSLock()
    private var espera: CheckedContinuation<Void, Never>?
    private var _pedidos = 0

    var pedidos: Int { trava.withLock { _pedidos } }

    func permissao() async -> PermissaoDeLocalizacao { .naoDeterminada }

    func pedirPermissao() async -> PermissaoDeLocalizacao {
        await withCheckedContinuation { continuacao in
            trava.withLock {
                _pedidos += 1
                espera = continuacao
            }
        }
        return .naoDeterminada
    }

    func pedirPrecisaoTemporaria(chave: String) async -> PermissaoDeLocalizacao { .naoDeterminada }

    func lerUmaVez(tempoLimite: Duration, precisaoSuficienteMetros: Double) async throws(ErroDeLocalizacao) -> LeituraDeLocalizacao {
        throw .semSinal
    }

    /// Fecha o alerta, para a chamada pendente do teste voltar.
    func fecharAlerta() {
        let pendente = trava.withLock { () -> CheckedContinuation<Void, Never>? in
            defer { espera = nil }
            return espera
        }
        pendente?.resume()
    }
}

/// Um turno confirmado no dublê, o ponto da vaga dele e o relógio do aparelho.
private struct Cena {
    let api: ApiDePresenca
    let turno: Turno
    let ponto: Coordenada
    let relogio: RelogioDeToque
    let fila: ArmazenamentoSwiftData

    /// O instante do primeiro toque, em segundo inteiro: é a precisão que a fila guarda.
    var toque: Date { relogio.agora }

    static func montar() async throws -> Cena {
        let baseAgora = Date(timeIntervalSince1970: (Date.now.timeIntervalSince1970 - 1_800).rounded(.down))
        let relogio = RelogioDeToque(baseAgora)
        let baseApi = ApiClienteEmMemoria(relogio: relogio)
        let lista = try #require(try await baseApi.vagasAbertas().first)
        let vagaInicial = try await baseApi.detalheDaVaga(id: lista.id)
        let duracao = vagaInicial.periodo.fim.timeIntervalSince(vagaInicial.periodo.inicio)
        let inicioEmCurso = baseAgora.addingTimeInterval(10 * 60)
        let periodoEmCurso = try Periodo(inicio: inicioEmCurso, fim: inicioEmCurso.addingTimeInterval(duracao))
        let vagaEmCurso = Vaga(
            id: vagaInicial.id, estabelecimento: vagaInicial.estabelecimento, funcao: vagaInicial.funcao,
            periodo: periodoEmCurso, local: vagaInicial.local, regiaoAdministrativa: vagaInicial.regiaoAdministrativa,
            ponto: vagaInicial.ponto, distanciaKm: vagaInicial.distanciaKm, valor: vagaInicial.valor,
            posicoes: vagaInicial.posicoes, posicoesAbertas: vagaInicial.posicoesAbertas,
            inclusos: vagaInicial.inclusos, responsavelLocal: vagaInicial.responsavelLocal,
            traje: vagaInicial.traje, participaRateio: vagaInicial.participaRateio,
            observacoes: vagaInicial.observacoes, modo: vagaInicial.modo, estado: vagaInicial.estado,
            oculta: vagaInicial.oculta, publicadoEm: vagaInicial.publicadoEm,
            origem: vagaInicial.origem, vagaOrigemId: vagaInicial.vagaOrigemId
        )
        let apiMemoria = ApiClienteEmMemoria(relogio: relogio, vagas: [vagaEmCurso])
        let api = ApiDePresenca(base: apiMemoria)
        _ = try await api.candidatar(vagaID: vagaEmCurso.id)
        let turno = try #require(try await api.meusTurnos().first)
        let ponto = vagaEmCurso.ponto
        let fila = ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
        return Cena(api: api, turno: turno, ponto: ponto, relogio: relogio, fila: fila)
    }

    func leitor(
        a metros: Double = 150,
        precisao: Double = 10,
        permissao: PermissaoDeLocalizacao = .aoUsarPrecisa,
        respostaAoPedido: PermissaoDeLocalizacao = .aoUsarPrecisa,
        respostaAPrecisaoTemporaria: PermissaoDeLocalizacao = .aoUsarAproximada
    ) -> LeitorDeLocalizacaoSimulado {
        LeitorDeLocalizacaoSimulado(
            permissao: permissao,
            respostaAoPedido: respostaAoPedido,
            respostaAPrecisaoTemporaria: respostaAPrecisaoTemporaria,
            resultado: .success(LeitorDeLocalizacaoSimulado.leitura(a: metros, de: ponto, precisaoMetros: precisao))
        )
    }

    @MainActor
    func viewModel(_ leitor: LeitorDeLocalizacaoSimulado, turno outro: Turno? = nil, comPonto: Bool = true) -> ViewModel {
        ViewModel(turno: outro ?? turno, api: api, localizacao: leitor, fila: fila, relogio: relogio, pontoDaVaga: comPonto ? ponto : nil)
    }

    /// A tela reaberta depois de um check-in verificado: o check-in existe no servidor e o turno
    /// já vem de Meus turnos com ele gravado. É o ponto de partida do check-out: 4 minutos depois do início.
    @MainActor
    func comCheckinFeito(_ leitor: LeitorDeLocalizacaoSimulado) async -> ViewModel {
        let chegada = viewModel(self.leitor(a: 20))
        await chegada.iniciar(.checkin)
        let instante = relogio.agora
        relogio.avancar(14 * 60)
        let comCheckin = Turno(
            id: turno.id, posicaoID: turno.posicaoID, vaga: turno.vaga, contraparte: turno.contraparte,
            contatoVisivelAte: turno.contatoVisivelAte,
            checkin: Presenca(instante: instante, tipo: .geolocalizado, distanciaMetros: 20),
            verificacao: chegada.verificacao, valorAcordado: turno.valorAcordado, podeAvaliar: false
        )
        return viewModel(leitor, turno: comCheckin)
    }
}

@MainActor
@Suite("Check-in e check-out com localização no toque (#17)")
struct PresencaDoTurnoViewModelTests {
    // MARK: Critério 1

    @Test("Check-in a 150 m fica verificado, com a distância inteira e o instante do toque")
    func checkinPerto() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(a: 150.4)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)

        #expect(cena.api.checkins == [RegistroEnviado(turnoID: cena.turno.id, distanciaMetros: 150, registradoEm: cena.toque)])
        #expect(vm.checkin == .registrado(.init(instante: cena.toque, distanciaMetros: 150, manual: false)))
        #expect(vm.verificacao == .verificado)
        #expect(!vm.aguardandoConfirmacao)
        #expect(vm.etapa == .parada)
        #expect(vm.mensagemDeErro == nil)
        #expect(!vm.podeFazerCheckin)
    }

    @Test("Check-in a 350 m não é enviado: oferece o manual, que vai sem distância e fica aguardando confirmação")
    func checkinLonge() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 350))

        await vm.iniciar(.checkin)
        #expect(vm.etapa == .semGPS(.checkin, .longe(distanciaMetros: 350)))
        #expect(cena.api.checkins.isEmpty)
        #expect(vm.checkin == .naoFeito)

        cena.relogio.avancar(20)
        let toqueNoManual = cena.relogio.agora
        await vm.registrarSemGPS()

        #expect(cena.api.checkins == [RegistroEnviado(turnoID: cena.turno.id, distanciaMetros: nil, registradoEm: toqueNoManual)])
        #expect(vm.checkin == .registrado(.init(instante: toqueNoManual, distanciaMetros: nil, manual: true)))
        #expect(vm.verificacao == .pendente)
        #expect(vm.aguardandoConfirmacao)
        #expect(vm.etapa == .parada)
    }

    @Test("O limite do check-in é 200 m: 200 verifica, 201 oferece o manual", arguments: [(200.0, true), (201.0, false)])
    func limiteDeDistancia(metros: Double, verifica: Bool) async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: metros))

        await vm.iniciar(.checkin)

        #expect((vm.verificacao == .verificado) == verifica)
        #expect(cena.api.checkins.count == (verifica ? 1 : 0))
    }

    // MARK: Localização só no toque

    @Test("Abrir a tela não pede permissão nem lê o GPS; a leitura acontece uma vez, no toque, com limite de 10 s")
    func soNoToque() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .naoDeterminada)
        let vm = cena.viewModel(leitor)
        await vm.restaurarPendentes()
        #expect(await leitor.leituras == 0)
        #expect(await leitor.pedidosDePermissao == 0)

        await vm.iniciar(.checkin)
        // Primeiro a explicação; o pedido do sistema só vem com o "Continuar".
        #expect(vm.etapa == .explicando(.checkin))
        #expect(await leitor.pedidosDePermissao == 0)
        #expect(await leitor.leituras == 0)

        await vm.continuarComPermissao()
        #expect(await leitor.pedidosDePermissao == 1)
        #expect(await leitor.leituras == 1)
        #expect(await leitor.ultimoTempoLimite == .seconds(10))
        #expect(vm.verificacao == .verificado)
        // O instante é o do toque em "Fazer check-in", não o do fim da leitura.
        #expect(cena.api.checkins.first?.registradoEm == cena.toque)
    }

    @Test("Toque duplo em Fazer check-in envia um registro só")
    func toqueDuplo() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor()
        let vm = cena.viewModel(leitor)

        async let primeiro: Void = vm.iniciar(.checkin)
        async let segundo: Void = vm.iniciar(.checkin)
        _ = await (primeiro, segundo)

        #expect(cena.api.checkins.count == 1)
        #expect(await leitor.leituras == 1)
    }

    // MARK: Falhas do GPS

    @Test("Permissão negada no pedido leva a 'Localização não confirmada' sem ler a posição, e o manual funciona")
    func permissaoNegada() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .naoDeterminada, respostaAoPedido: .negada)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)
        await vm.continuarComPermissao()
        #expect(vm.etapa == .semGPS(.checkin, .permissaoNegada))
        #expect(await leitor.leituras == 0)

        await vm.registrarSemGPS()
        #expect(vm.aguardandoConfirmacao)
        #expect(cena.api.checkins.map(\.distanciaMetros) == [nil])
    }

    @Test("Alerta de permissão sem resposta: passado o prazo, cai no caminho sem GPS e o manual funciona")
    func alertaDePermissaoSemResposta() async throws {
        let cena = try await Cena.montar()
        let leitor = LeitorComAlertaAberto()
        let vm = ViewModel(
            turno: cena.turno, api: cena.api, localizacao: leitor, fila: cena.fila, relogio: cena.relogio,
            pontoDaVaga: cena.ponto, prazoDoPedidoDePermissao: .milliseconds(100)
        )
        defer { leitor.fecharAlerta() }

        await vm.iniciar(.checkin)
        #expect(vm.etapa == .explicando(.checkin))

        // O pedido tem de voltar sozinho, com o alerta ainda aberto: o limite do teste é só a trava.
        let voltou = await executarComPrazo(.seconds(5)) {
            await vm.continuarComPermissao()
            return true
        }

        #expect(voltou == true, "continuarComPermissao ficou preso no alerta do sistema")
        #expect(leitor.pedidos == 1)
        #expect(vm.etapa == .semGPS(.checkin, .permissaoNegada))
        #expect(!vm.ocupado)

        await vm.registrarSemGPS()
        #expect(vm.aguardandoConfirmacao)
        #expect(cena.api.checkins.map(\.distanciaMetros) == [nil])
    }

    @Test("Permissão já negada vai direto ao manual, sem explicação nem novo pedido")
    func permissaoJaNegada() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .negada)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)

        #expect(vm.etapa == .semGPS(.checkin, .permissaoNegada))
        #expect(await leitor.pedidosDePermissao == 0)
        #expect(await leitor.leituras == 0)
    }

    @Test("Sem sinal ou com o prazo esgotado, oferece o manual", arguments: [ErroDeLocalizacao.semSinal, .tempoEsgotado])
    func semSinal(erro: ErroDeLocalizacao) async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(LeitorDeLocalizacaoSimulado(resultado: .failure(erro)))

        await vm.iniciar(.checkin)

        #expect(vm.etapa == .semGPS(.checkin, .semSinal))
        #expect(cena.api.checkins.isEmpty)
    }

    @Test("Precisão horizontal acima de 100 m vira manual; com 100 m a leitura vale", arguments: [(100.0, true), (101.0, false)])
    func precisao(metros: Double, vale: Bool) async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150, precisao: metros))

        await vm.iniciar(.checkin)

        #expect(vm.etapa == (vale ? .parada : .semGPS(.checkin, .imprecisa)))
        #expect(cena.api.checkins.count == (vale ? 1 : 0))
    }

    @Test("Localização aproximada pede a precisa com a chave CheckIn; concedida, o check-in segue pelo GPS")
    func aproximadaConcedida() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .aoUsarAproximada, respostaAPrecisaoTemporaria: .aoUsarPrecisa)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)

        #expect(await leitor.chavesDePrecisaoTemporaria == ["CheckIn"])
        #expect(vm.verificacao == .verificado)
    }

    @Test("Localização aproximada mantida oferece o manual, sem ler a posição")
    func aproximadaMantida() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .aoUsarAproximada)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)

        #expect(await leitor.chavesDePrecisaoTemporaria == ["CheckIn"])
        #expect(vm.etapa == .semGPS(.checkin, .localizacaoAproximada))
        #expect(await leitor.leituras == 0)
    }

    @Test("Só com a aproximada, o aviso de precisão aparece antes do toque; com a precisa, não (A11)")
    func avisoDePrecisaoAntesDoToque() async throws {
        let cena = try await Cena.montar()
        let aproximada = cena.viewModel(cena.leitor(permissao: .aoUsarAproximada))
        #expect(!aproximada.pedePrecisaoAntes)
        await aproximada.atualizarPermissaoDaLocalizacao()
        #expect(aproximada.pedePrecisaoAntes)

        let precisa = cena.viewModel(cena.leitor(permissao: .aoUsarPrecisa))
        await precisa.atualizarPermissaoDaLocalizacao()
        #expect(!precisa.pedePrecisaoAntes)

        let naoDecidida = cena.viewModel(cena.leitor(permissao: .naoDeterminada))
        await naoDecidida.atualizarPermissaoDaLocalizacao()
        #expect(!naoDecidida.pedePrecisaoAntes)
    }

    @Test("O aviso de precisão some quando a precisa é concedida no toque e depois do check-out feito (A11)")
    func avisoDePrecisaoSomeComAConcessao() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .aoUsarAproximada, respostaAPrecisaoTemporaria: .aoUsarPrecisa)
        let vm = cena.viewModel(leitor)
        await vm.atualizarPermissaoDaLocalizacao()
        #expect(vm.pedePrecisaoAntes)

        await vm.iniciar(.checkin)

        #expect(vm.permissaoDaLocalizacao == .aoUsarPrecisa)
        #expect(!vm.pedePrecisaoAntes)
    }

    @Test("Se a precisa for recusada no toque, o aviso continua e o manual é oferecido (A11)")
    func avisoDePrecisaoContinuaSeRecusada() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor(permissao: .aoUsarAproximada)
        let vm = cena.viewModel(leitor)

        await vm.iniciar(.checkin)
        #expect(vm.etapa == .semGPS(.checkin, .localizacaoAproximada))
        #expect(vm.permissaoDaLocalizacao == .aoUsarAproximada)

        // Tentar de novo pede a precisa de novo, com a mesma chave.
        await vm.tentarGPSDeNovo()
        #expect(await leitor.chavesDePrecisaoTemporaria == ["CheckIn", "CheckIn"])

        vm.cancelar()
        #expect(vm.pedePrecisaoAntes)
    }

    @Test("Sem o ponto da vaga, busca o detalhe no toque; se nem ele vem, oferece o manual sem ligar o GPS")
    func pontoDaVaga() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor()
        let vm = cena.viewModel(leitor, comPonto: false)

        cena.api.semRede = true
        await vm.iniciar(.checkin)
        #expect(vm.etapa == .semGPS(.checkin, .enderecoIndisponivel))
        #expect(await leitor.leituras == 0)

        cena.api.semRede = false
        await vm.tentarGPSDeNovo()
        #expect(cena.api.detalhes == 2)
        #expect(vm.verificacao == .verificado)
        #expect(cena.api.checkins.map(\.distanciaMetros) == [150])
    }

    @Test("Definir ponto da vaga atualiza estado interno e dispensa busca do detalhe na rede")
    func definirPontoDaVagaAtualizaEstadoInterno() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor()
        let vm = cena.viewModel(leitor, comPonto: false)

        #expect(cena.api.detalhes == 0)

        // Atribui as coordenadas via método público
        vm.definir(pontoDaVaga: cena.ponto)

        // Ao iniciar, o ViewModel utiliza o ponto configurado internamente sem chamar detalheDaVaga
        await vm.iniciar(.checkin)
        #expect(cena.api.detalhes == 0)
        #expect(vm.verificacao == .verificado)
        #expect(cena.api.checkins.map(\.distanciaMetros) == [150])
    }

    @Test("Ponto configurado via definir(pontoDaVaga:) é considerado na verificação de proximidade")
    func definirPontoDaVagaConsideradoNaProximidade() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 350), comPonto: false)

        // Configura o ponto da vaga
        vm.definir(pontoDaVaga: cena.ponto)

        // Ao iniciar com leitor a 350m do ponto configurado, a proximidade é avaliada contra ele
        await vm.iniciar(.checkin)
        #expect(vm.etapa == .semGPS(.checkin, .longe(distanciaMetros: 350)))
    }

    @Test("Depois de uma falha, tentar o GPS de novo é um toque novo, com instante novo")
    func tentarDeNovo() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 350))
        await vm.iniciar(.checkin)

        cena.relogio.avancar(45)
        await vm.tentarGPSDeNovo()

        #expect(vm.etapa == .semGPS(.checkin, .longe(distanciaMetros: 350)))
        cena.relogio.avancar(5)
        await vm.registrarSemGPS()
        #expect(cena.api.checkins.first?.registradoEm == cena.relogio.agora)
    }

    // MARK: Critério 3

    @Test("Sem rede, o check-in fica pendente na fila e sobe depois com o instante do toque")
    func checkinSemRede() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        let toque = cena.toque
        cena.api.semRede = true

        await vm.iniciar(.checkin)

        #expect(vm.checkin == .naFila(.init(instante: toque, distanciaMetros: 150, manual: false)))
        #expect(vm.mensagemDeErro == nil)
        #expect(!vm.podeFazerCheckin)
        let pendentes = try await cena.fila.pendentes()
        #expect(pendentes.map(\.tipo) == [.checkin])
        #expect(pendentes.first?.turnoID == cena.turno.id)
        #expect(pendentes.first?.instanteDoToque == toque)
        #expect(pendentes.first?.distanciaMetros == 150)

        // Reabrir a tela ainda sem rede: o que está na fila aparece como pendente, sem botão novo.
        let reaberta = cena.viewModel(cena.leitor())
        await reaberta.restaurarPendentes()
        #expect(reaberta.checkin == vm.checkin)
        #expect(!reaberta.podeFazerCheckin)

        cena.relogio.avancar(40 * 60)
        cena.api.semRede = false
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()

        #expect(try await cena.fila.pendentes().isEmpty)
        #expect(cena.api.checkins == [RegistroEnviado(turnoID: cena.turno.id, distanciaMetros: 150, registradoEm: toque)])
    }

    @Test("Meu turno entrega o ponto da vaga ao carregar: sem rede no toque, a distância ainda é medida")
    func pontoVemDoMeuTurno() async throws {
        let cena = try await Cena.montar()
        let presenca = cena.viewModel(cena.leitor(a: 150), comPonto: false)
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, relogio: cena.relogio, presenca: presenca)
        await tela.carregar()
        cena.api.semRede = true

        await presenca.iniciar(.checkin)

        #expect(presenca.checkin == .naFila(.init(instante: cena.toque, distanciaMetros: 150, manual: false)))
    }

    @Test("Chegada guardada sem internet: a folha do bloqueio não oferece cancelar, mesmo antes do início")
    func chegadaGuardadaNoAvisoDoBloqueio() async throws {
        let cena = try await Cena.montar()
        let presenca = cena.viewModel(cena.leitor(a: 150))
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, relogio: cena.relogio, presenca: presenca)
        let marcado = TurnoDePe(turno: cena.turno)
        let daTela = CancelamentoDaTela.doProfissional(tela)
        #expect(marcado.temBotaoDeCancelar(pelaTela: daTela, agora: cena.relogio.agora))

        cena.api.semRede = true
        await presenca.iniciar(.checkin)

        #expect(marcado.daParaCancelar(agora: cena.relogio.agora), "para o servidor o turno nem começou")
        #expect(!marcado.temBotaoDeCancelar(pelaTela: daTela, agora: cena.relogio.agora))
        #expect(marcado.temBotaoDeCancelar(pelaTela: nil, agora: cena.relogio.agora), "fora da tela do turno, vale o servidor")
    }

    @Test("Sem rede e sem GPS, o check-in manual também entra na fila, sem distância")
    func manualSemRede() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(permissao: .negada))
        cena.api.semRede = true

        await vm.iniciar(.checkin)
        await vm.registrarSemGPS()

        #expect(vm.checkin == .naFila(.init(instante: cena.toque, distanciaMetros: nil, manual: true)))
        #expect(!vm.aguardandoConfirmacao)
        let pendentes = try await cena.fila.pendentes()
        #expect(pendentes.map(\.distanciaMetros) == [nil])
    }

    @Test("Sem rede e sem fila neste aparelho, avisa e mantém o botão")
    func semRedeSemFila() async throws {
        let cena = try await Cena.montar()
        let vm = ViewModel(turno: cena.turno, api: cena.api, localizacao: cena.leitor(), relogio: cena.relogio, pontoDaVaga: cena.ponto)
        cena.api.semRede = true

        await vm.iniciar(.checkin)

        #expect(vm.checkin == .naoFeito)
        #expect(vm.mensagemDeErro == TextosDoProfissional.Lista.semConexaoMensagem)
        #expect(vm.podeFazerCheckin)
    }

    // MARK: Critério 5

    @Test("Check-out a 150 m registra a saída com a distância e o instante do toque")
    func checkoutPerto() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 150))
        #expect(vm.podeFazerCheckout)

        await vm.iniciar(.checkout)

        #expect(cena.api.checkouts == [RegistroEnviado(turnoID: cena.turno.id, distanciaMetros: 150, registradoEm: cena.toque)])
        #expect(vm.checkout == .registrado(.init(instante: cena.toque, distanciaMetros: 150, manual: false)))
        #expect(vm.mensagemDeErro == nil)
        #expect(!vm.podeFazerCheckout)
    }

    @Test("Check-out a 350 m é aceito sem erro e sem pedir manual, com a distância medida")
    func checkoutLonge() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 350))

        await vm.iniciar(.checkout)

        #expect(vm.etapa == .parada)
        #expect(vm.mensagemDeErro == nil)
        #expect(cena.api.checkouts.map(\.distanciaMetros) == [350])
        #expect(vm.checkout == .registrado(.init(instante: cena.toque, distanciaMetros: 350, manual: false)))
        // A saída longe não desfaz a presença verificada no check-in.
        #expect(vm.verificacao == .verificado)
    }

    @Test("Sem rede, o check-out fica pendente e sobe depois com o instante do toque")
    func checkoutSemRede() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 150))
        cena.api.semRede = true

        await vm.iniciar(.checkout)

        let toque = cena.toque
        #expect(vm.checkout == .naFila(.init(instante: toque, distanciaMetros: 150, manual: false)))
        #expect(try await cena.fila.pendentes().map(\.tipo) == [.checkout])

        cena.relogio.avancar(3_600)
        cena.api.semRede = false
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()

        #expect(try await cena.fila.pendentes().isEmpty)
        #expect(cena.api.checkouts == [RegistroEnviado(turnoID: cena.turno.id, distanciaMetros: 150, registradoEm: toque)])
    }

    @Test("Check-in e check-out feitos sem rede sobem na ordem dos toques")
    func osDoisSemRede() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        cena.api.semRede = true

        await vm.iniciar(.checkin)
        cena.relogio.avancar(14 * 60)
        #expect(vm.podeFazerCheckout)
        await vm.iniciar(.checkout)

        cena.api.semRede = false
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()

        #expect(try await cena.fila.pendentes().isEmpty)
        #expect(cena.api.checkins.count == 1)
        #expect(cena.api.checkouts.count == 1)
    }

    @Test("Check-out sem GPS oferece registrar a saída sem localização, que vai sem distância")
    func checkoutSemGPS() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(LeitorDeLocalizacaoSimulado(resultado: .failure(.tempoEsgotado)))

        await vm.iniciar(.checkout)
        #expect(vm.etapa == .semGPS(.checkout, .semSinal))

        await vm.registrarSemGPS()
        #expect(cena.api.checkouts.map(\.distanciaMetros) == [nil])
        #expect(vm.checkout == .registrado(.init(instante: cena.toque, distanciaMetros: nil, manual: false)))
    }

    @Test("Antes do check-in não há check-out")
    func checkoutAntesDoCheckin() async throws {
        let cena = try await Cena.montar()
        let leitor = cena.leitor()
        let vm = cena.viewModel(leitor)
        #expect(!vm.podeFazerCheckout)

        await vm.iniciar(.checkout)

        #expect(cena.api.checkouts.isEmpty)
        #expect(await leitor.leituras == 0)
    }

    // MARK: Recusa do servidor e estado que vem do turno

    @Test("Recusa do servidor aparece como mensagem e o botão continua disponível", arguments: [
        (CodigoErroAPI.foraDaJanela, TextosDoProfissional.Presenca.foraDaJanela),
        (.registroNoFuturo, TextosDoProfissional.Presenca.relogioAdiantado),
        (.semPermissao, MensagemDoErroAPI.texto(ErroDaApi(codigo: .semPermissao))),
    ])
    func recusa(codigo: CodigoErroAPI, mensagem: String) async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor())
        cena.api.erro = ErroDaApi(codigo: codigo)

        await vm.iniciar(.checkin)

        #expect(vm.mensagemDeErro == mensagem)
        #expect(vm.checkin == .naoFeito)
        #expect(vm.podeFazerCheckin)
        #expect(try await cena.fila.pendentes().isEmpty)
    }

    @Test("O turno que já chega com check-in manual pendente abre aguardando confirmação")
    func turnoComManualPendente() async throws {
        let cena = try await Cena.montar()
        let instante = cena.toque.addingTimeInterval(-600)
        let turno = Turno(
            id: cena.turno.id, posicaoID: cena.turno.posicaoID, vaga: cena.turno.vaga, contraparte: cena.turno.contraparte,
            contatoVisivelAte: cena.turno.contatoVisivelAte,
            checkin: Presenca(instante: instante, tipo: .manual, distanciaMetros: nil),
            verificacao: .pendente, valorAcordado: cena.turno.valorAcordado, podeAvaliar: false
        )

        let vm = cena.viewModel(cena.leitor(), turno: turno)

        #expect(vm.aguardandoConfirmacao)
        #expect(!vm.podeFazerCheckin)
        cena.relogio.avancar(10 * 60)
        #expect(vm.podeFazerCheckout)
    }

    // MARK: A saída só depois do início

    @Test("Antes do início não há check-out, nem pelo toque; no início exato ele abre")
    func checkoutSoDepoisDoInicio() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 20))
        await vm.iniciar(.checkin)
        #expect(vm.verificacao == .verificado)

        cena.relogio.avancar(10 * 60 - 1)
        #expect(!vm.podeFazerCheckout)
        await vm.iniciar(.checkout)
        #expect(cena.api.checkouts.isEmpty)
        #expect(vm.checkout == .naoFeito)

        cena.relogio.avancar(1)
        #expect(cena.relogio.agora == cena.turno.vaga.periodo.inicio)
        #expect(vm.podeFazerCheckout)
        await vm.iniciar(.checkout)
        #expect(cena.api.checkouts.count == 1)
    }

    @Test("Com a tela aberta antes do início, a espera avisa a tela na hora em que o turno começa")
    func checkoutApareceSozinho() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 20))
        await vm.iniciar(.checkin)
        let avisou = Aviso()
        withObservationTracking { _ = vm.podeFazerCheckout } onChange: { avisou.marcar() }

        let relogio = cena.relogio
        let inicio = cena.turno.vaga.periodo.inicio
        let passos = Passos()
        await Task {
            await vm.acompanharORelogio(dormir: { passo in
                guard relogio.agora < inicio else { withUnsafeCurrentTask { $0?.cancel() }; return }
                passos.anotar(passo)
                relogio.avancar(passo)
            })
        }.value

        #expect(passos.todos.allSatisfy { $0 >= 1 && $0 <= 30 })
        #expect(passos.todos.reduce(0, +) == 10 * 60)
        #expect(avisou.marcado, "sem o aviso a tela não se redesenha")
        #expect(vm.podeFazerCheckout)
    }

    @Test("O check-out aparece depois do início e some se o relógio for acertado para antes dele")
    func checkoutNosDoisSentidos() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 20))
        await vm.iniciar(.checkin)

        cena.relogio.avancar(10 * 60)
        vm.conferirPrazos()
        #expect(vm.podeFazerCheckout)

        let avisou = Aviso()
        withObservationTracking { _ = vm.podeFazerCheckout } onChange: { avisou.marcar() }
        cena.relogio.avancar(-60)
        vm.conferirPrazos()

        #expect(avisou.marcado)
        #expect(!vm.podeFazerCheckout)
    }

    @Test("Recusa do check-out: antes do início tem o texto dela; as outras seguem com o geral", arguments: [
        ("antes_do_inicio", "O turno ainda não começou. Você pode fazer o check-out a partir do horário de início."),
        (nil, TextosDoProfissional.Presenca.foraDaJanela),
    ] as [(String?, String)])
    func recusaDoCheckout(detalhes: String?, mensagem: String) async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 20))
        cena.api.erro = ErroDaApi(codigo: .foraDaJanela, detalhes: detalhes)
        await vm.iniciar(.checkout)
        #expect(vm.mensagemDeErro == mensagem)
        #expect(vm.checkout == .naoFeito)
    }
}

@MainActor
private final class TelaDaPresenca {
    var presenca: PresencaDoTurnoViewModel?
}

/// Um leitor que faz algo enquanto a tela espera a posição.
private struct LeitorComPausa: LeitorDeLocalizacao {
    let base: LeitorDeLocalizacaoSimulado
    let durante: @MainActor @Sendable () -> Void

    func permissao() async -> PermissaoDeLocalizacao { await base.permissao() }
    func pedirPermissao() async -> PermissaoDeLocalizacao { await base.pedirPermissao() }
    func pedirPrecisaoTemporaria(chave: String) async -> PermissaoDeLocalizacao { await base.pedirPrecisaoTemporaria(chave: chave) }
    func lerUmaVez(tempoLimite: Duration, precisaoSuficienteMetros: Double) async throws(ErroDeLocalizacao) -> LeituraDeLocalizacao {
        await durante()
        return try await base.lerUmaVez(tempoLimite: tempoLimite, precisaoSuficienteMetros: precisaoSuficienteMetros)
    }
}

private final class Aviso: @unchecked Sendable {
    private let trava = NSLock()
    private var valor = false
    var marcado: Bool { trava.withLock { valor } }
    func marcar() { trava.withLock { valor = true } }
}

private final class Passos: @unchecked Sendable {
    private let trava = NSLock()
    private var valores: [TimeInterval] = []
    var todos: [TimeInterval] { trava.withLock { valores } }
    func anotar(_ passo: TimeInterval) { trava.withLock { valores.append(passo) } }
}

@Suite("Permissão de localização do app (#17)")
struct PermissaoDeLocalizacaoDoAppTests {
    private static let raiz = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent()
        .deletingLastPathComponent()
        .deletingLastPathComponent()

    private static let chavesDeSempre = ["NSLocationAlwaysAndWhenInUseUsageDescription", "NSLocationAlwaysUsageDescription"]

    @Test("O pedido de localização cita os três usos: check-in, código da casa e check-out")
    func pedidoCitaTodosOsUsos() throws {
        let chave = "NSLocationWhenInUseUsageDescription"
        let base = try #require(Bundle.main.infoDictionary?[chave] as? String)
        // O texto traduzido (InfoPlist.xcstrings) é o que o iPhone mostra; sem tradução, vale o do Info.plist.
        let mostrado = try #require(Bundle.main.object(forInfoDictionaryKey: chave) as? String)
        for texto in [base, mostrado] {
            for uso in ["check-in", "código da casa", "check-out"] {
                #expect(texto.contains(uso), "falta \(uso) em: \(texto)")
            }
        }
    }

    @Test("O Info.plist do app instalado declara só a permissão 'ao usar', com a chave CheckIn, e nunca a 'sempre'")
    func infoPlistDoApp() throws {
        let info = try #require(Bundle.main.infoDictionary)
        try #require(Bundle.main.bundleIdentifier?.hasPrefix("com.frila") == true, "o teste precisa rodar dentro do app")

        #expect((info["NSLocationWhenInUseUsageDescription"] as? String)?.isEmpty == false)
        let temporaria = try #require(info["NSLocationTemporaryUsageDescriptionDictionary"] as? [String: String])
        #expect(temporaria[RegraDePresenca.chaveDaPrecisaoTemporaria]?.isEmpty == false)
        for chave in Self.chavesDeSempre {
            #expect(info[chave] == nil, "\(chave) não pode existir: a localização é lida só no toque")
        }
        #expect((info["UIBackgroundModes"] as? [String] ?? []).contains("location") == false)
    }

    @Test("Nem o plist parcial nem o project.yml declaram a permissão 'sempre'")
    func fontesDoPlist() throws {
        for arquivo in ["Sources/App/Info.plist", "project.yml", "Resources/InfoPlist.xcstrings"] {
            let texto = try String(contentsOf: Self.raiz.appending(path: arquivo), encoding: .utf8)
            #expect(!texto.contains("NSLocationAlways"), "\(arquivo) declara a permissão 'sempre'")
        }
    }

    @Test("O código não pede a permissão 'sempre' nem lê a localização em segundo plano")
    func codigoSemSegundoPlano() throws {
        let proibidos = ["requestAlwaysAuthorization", "allowsBackgroundLocationUpdates", "startMonitoringSignificantLocationChanges", "startMonitoring(for"]
        let fontes = Self.raiz.appending(path: "Sources")
        let enumerador = try #require(FileManager.default.enumerator(at: fontes, includingPropertiesForKeys: nil))
        var comGerenciador: [String] = []
        var achados: [String] = []
        for url in enumerador.compactMap({ $0 as? URL }) where url.pathExtension == "swift" {
            let texto = try String(contentsOf: url, encoding: .utf8)
            if texto.contains("CLLocationManager(") { comGerenciador.append(url.lastPathComponent) }
            for proibido in proibidos where texto.contains(proibido) { achados.append("\(url.lastPathComponent): \(proibido)") }
        }
        #expect(comGerenciador == ["LeitorDeLocalizacaoDoSistema.swift"], "só o leitor do sistema lê a posição do aparelho")
        #expect(achados.isEmpty, "localização fora do toque em \(achados)")
    }
}

@Suite("Textos da presença no catálogo pt-BR (#17)")
struct TextosDaPresencaTests {
    @Test("Todo texto do check-in e do check-out existe no catálogo, com tradução")
    func noCatalogo() throws {
        let raiz = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let dados = try Data(contentsOf: raiz.appending(path: "Resources/Localizable.xcstrings"))
        let catalogo = try #require(try JSONSerialization.jsonObject(with: dados) as? [String: Any])
        let chaves = Set(try #require(catalogo["strings"] as? [String: Any]).keys)

        typealias Textos = TextosDoProfissional.Presenca
        let fixos = [
            Textos.titulo, Textos.fazerCheckin, Textos.fazerCheckout, Textos.explicacaoTitulo, Textos.explicacao,
            Textos.explicacaoPrecisao, Textos.avisoPrecisaoDesligada, Textos.avisoCheckinAntecipado,
            Textos.continuar, Textos.agoraNao, Textos.lendo, Textos.enviando, Textos.semGPSTitulo,
            Textos.motivoPermissaoNegada, Textos.motivoAproximada, Textos.motivoSemSinal, Textos.motivoImprecisa,
            Textos.motivoEnderecoIndisponivel, Textos.manualExplicacao, Textos.checkinManual,
            Textos.saidaSemLocalizacaoExplicacao, Textos.saidaSemLocalizacao, Textos.tentarGPS, Textos.abrirAjustes,
            Textos.foraDaJanela, Textos.checkoutAntesDoInicio, Textos.relogioAdiantado, Textos.falhaAoGuardar, Textos.falhaAoEnviar,
            Textos.naoVerificadaAviso,
        ]
        let interpolados = [
            "O GPS indica que você está a cerca de %lld m do endereço da vaga.",
            "Check-in verificado às %@.",
            "Check-in verificado às %@, a %lld m do endereço.",
            "Check-in manual feito às %@. Aguardando confirmação do contratante.",
            "Check-in manual feito às %@. Aguardando a confirmação da casa, que pode confirmar até 24 horas depois do fim do turno.",
            "Check-in manual feito às %@. A casa não confirmou em até 24 horas depois do fim do turno.",
            "Check-in feito às %@, sem verificação.",
            "Sem conexão. O check-in manual das %@ está guardado neste aparelho e será enviado quando a internet voltar, com esse horário. Depois ele aguarda a confirmação do contratante.",
            "Sem conexão. O check-in das %@ está guardado neste aparelho e será enviado quando a internet voltar, com esse horário.",
            "Check-out registrado às %@.",
            "Check-out registrado às %@, a %lld m do endereço.",
            "Sem conexão. O check-out das %@ está guardado neste aparelho e será enviado quando a internet voltar, com esse horário.",
        ]
        let faltantes = (fixos + interpolados).filter { !chaves.contains($0) }
        #expect(faltantes.isEmpty, "textos da presença fora do catálogo: \(faltantes)")

        // As funções com interpolação montam o texto a partir do mesmo padrão do catálogo.
        #expect(Textos.checkinVerificado("17:58", metros: 150) == "Check-in verificado às 17:58, a 150 m do endereço.")
        #expect(Textos.checkoutRegistrado("23:02", metros: nil) == "Check-out registrado às 23:02.")
        #expect(Textos.motivoLonge(350) == "O GPS indica que você está a cerca de 350 m do endereço da vaga.")
        #expect(Textos.checkinAguardando("14:30") == "Check-in manual feito às 14:30. Aguardando a confirmação da casa, que pode confirmar até 24 horas depois do fim do turno.")
        #expect(Textos.checkinNaoConfirmado("14:30") == "Check-in manual feito às 14:30. A casa não confirmou em até 24 horas depois do fim do turno.")
    }

    // MARK: LOJA-M2 (Janela de 60 min de Check-in)

    @Test("Check-in a 61 minutos antes do início do turno está desabilitado e marca checkinAntecipadoDemais")
    @MainActor
    func checkinAntecipadoDemais() async throws {
        let cena = try await Cena.montar()
        let inicio = cena.turno.vaga.periodo.inicio
        let relogioAntecipado = RelogioDeToque(inicio.addingTimeInterval(-61 * 60))
        let vm = PresencaDoTurnoViewModel(
            turno: cena.turno,
            api: cena.api,
            localizacao: cena.leitor(),
            fila: cena.fila,
            relogio: relogioAntecipado,
            pontoDaVaga: cena.ponto
        )

        #expect(!vm.podeFazerCheckin)
        #expect(vm.checkinAntecipadoDemais)

        await vm.iniciar(.checkin)
        #expect(vm.etapa == .parada)
        #expect(cena.api.checkins.isEmpty)
    }

    @Test("Check-in a exatamente 60 minutos antes do início do turno é permitido")
    @MainActor
    func checkinExatamente60MinutosAntes() async throws {
        let cena = try await Cena.montar()
        let inicio = cena.turno.vaga.periodo.inicio
        let relogioExato = RelogioDeToque(inicio.addingTimeInterval(-60 * 60))
        let vm = PresencaDoTurnoViewModel(
            turno: cena.turno,
            api: cena.api,
            localizacao: cena.leitor(),
            fila: cena.fila,
            relogio: relogioExato,
            pontoDaVaga: cena.ponto
        )

        #expect(vm.podeFazerCheckin)
        #expect(!vm.checkinAntecipadoDemais)

        await vm.iniciar(.checkin)
        #expect(vm.checkin != .naoFeito)
    }

    @Test("Check-in após o término do turno não é permitido e não é considerado antecipado")
    @MainActor
    func checkinAposTerminoDoTurno() async throws {
        let cena = try await Cena.montar()
        let fim = cena.turno.vaga.periodo.fim
        let relogioTardio = RelogioDeToque(fim.addingTimeInterval(1))
        let vm = PresencaDoTurnoViewModel(
            turno: cena.turno,
            api: cena.api,
            localizacao: cena.leitor(),
            fila: cena.fila,
            relogio: relogioTardio,
            pontoDaVaga: cena.ponto
        )

        #expect(!vm.podeFazerCheckin)
        #expect(!vm.checkinAntecipadoDemais)

        await vm.iniciar(.checkin)
        #expect(vm.etapa == .parada)
        #expect(cena.api.checkins.isEmpty)
    }

    @Test("Check-out aparece até 60 min depois do fim previsto e some depois (a janela do servidor)")
    @MainActor
    func checkoutSomeDepoisDeFimMaisUmaHora() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 50))
        #expect(vm.podeFazerCheckout)

        let fim = cena.turno.vaga.periodo.fim
        // Fim + 30 min: dentro da janela.
        cena.relogio.avancar(fim.addingTimeInterval(1800).timeIntervalSince(cena.relogio.agora))
        #expect(vm.podeFazerCheckout)

        // Fim + 60 min exatos: ainda vale.
        cena.relogio.avancar(fim.addingTimeInterval(3600).timeIntervalSince(cena.relogio.agora))
        #expect(vm.podeFazerCheckout)

        // Um segundo depois: o servidor recusaria (fora_da_janela), então o botão sai.
        cena.relogio.avancar(1)
        #expect(!vm.podeFazerCheckout)
    }

    @Test("Conta de demonstração (revisão da Apple) fica isenta da janela: o check-out aparece depois de fim + 60 min")
    @MainActor
    func contaDeDemonstracaoSemJanelaDoCheckout() async throws {
        let cena = try await Cena.montar()
        let comum = await cena.comCheckinFeito(cena.leitor(a: 50))
        let demo = ViewModel(
            turno: comum.turno, api: cena.api, localizacao: cena.leitor(a: 50), fila: cena.fila, relogio: cena.relogio,
            pontoDaVaga: cena.ponto, isentoDaJanela: true
        )
        let fim = cena.turno.vaga.periodo.fim
        cena.relogio.avancar(fim.addingTimeInterval(3 * 3600).timeIntervalSince(cena.relogio.agora))

        #expect(!comum.podeFazerCheckout)
        #expect(demo.podeFazerCheckout)

        // A tela também pode avisar depois de abrir, quando a conta chega.
        comum.definir(isentoDaJanela: true)
        #expect(comum.podeFazerCheckout)
        comum.definir(isentoDaJanela: false)
        #expect(!comum.podeFazerCheckout)
    }

    @Test("Conta de demonstração faz check-in e check-out num turno dias à frente; a conta comum espera a hora", arguments: [2, 14])
    @MainActor
    func contaDeDemonstracaoSemJanelaDoCheckin(diasAntes: Int) async throws {
        let cena = try await Cena.montar()
        func nova(isenta: Bool) -> ViewModel {
            ViewModel(turno: cena.turno, api: cena.api, localizacao: cena.leitor(a: 50), fila: cena.fila, relogio: cena.relogio,
                      pontoDaVaga: cena.ponto, isentoDaJanela: isenta)
        }
        let comum = nova(isenta: false), demo = nova(isenta: true)
        cena.relogio.avancar(cena.turno.vaga.periodo.inicio.addingTimeInterval(Double(-diasAntes) * 86_400).timeIntervalSince(cena.relogio.agora))

        #expect(!comum.podeFazerCheckin)
        #expect(comum.checkinAntecipadoDemais)
        await comum.iniciar(.checkin)
        #expect(comum.checkin == .naoFeito)

        #expect(demo.podeFazerCheckin)
        #expect(!demo.checkinAntecipadoDemais)

        // A tela também pode avisar depois de abrir, quando a conta chega.
        comum.definir(isentoDaJanela: true)
        #expect(comum.podeFazerCheckin)
        #expect(!comum.checkinAntecipadoDemais)
        comum.definir(isentoDaJanela: false)
        #expect(!comum.podeFazerCheckin)

        // O toque de verdade chega ao fim: a chegada fica registrada e a saída aparece em seguida.
        await demo.iniciar(.checkin)
        guard case .registrado = demo.checkin else {
            Issue.record("a chegada devia ficar registrada: \(demo.checkin) \(demo.mensagemDeErro ?? "")")
            return
        }
        #expect(!demo.podeFazerCheckin)
        #expect(demo.podeFazerCheckout)
    }
}

@MainActor
@Suite("Prazo do registro guardado sem internet")
struct PrazoDoRegistroGuardadoTests {
    private func instante(_ texto: String) throws -> Date {
        try #require(ISO8601DateFormatter().date(from: texto))
    }

    private func texto(toque: String, limite: String, encerrado: Bool = false) throws -> String {
        TextosDoProfissional.Presenca.guardado(.checkout, toque: try instante(toque), limite: try instante(limite), encerrado: encerrado)
    }

    @Test("O servidor aceita até o limite, fim previsto + 60 min, e recusa depois dele", arguments: [(-1.0, false), (0, false), (1, true)])
    func regra(folga: TimeInterval, encerrado: Bool) throws {
        let fim = try instante("2026-12-29T23:30:00-03:00")
        let agora = try instante("2026-12-30T00:30:00-03:00").addingTimeInterval(folga)

        #expect(RegraDePresenca.prazoDoCheckoutEncerrado(fimPrevisto: fim, agora: agora) == encerrado)
    }

    @Test("No mesmo dia, o texto traz só o horário limite, antes e depois dele")
    func noMesmoDia() throws {
        #expect(try texto(toque: "2026-12-29T22:10:00-03:00", limite: "2026-12-29T23:00:00-03:00")
            == "Sem conexão. O check-out das 22:10 está guardado neste aparelho e precisa chegar ao Frila até as 23:00. Abra o app com internet antes disso.")
        #expect(try texto(toque: "2026-12-29T22:10:00-03:00", limite: "2026-12-29T23:00:00-03:00", encerrado: true)
            == "O prazo para enviar o check-out das 22:10 terminou às 23:00. Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.")
    }

    @Test("Limite depois da meia-noite traz o dia")
    func viraODia() throws {
        #expect(try texto(toque: "2026-12-29T23:50:00-03:00", limite: "2026-12-30T00:30:00-03:00")
            == "Sem conexão. O check-out das 23:50 está guardado neste aparelho e precisa chegar ao Frila até as 00:30 de 30/12. Abra o app com internet antes disso.")
        #expect(try texto(toque: "2026-12-29T23:50:00-03:00", limite: "2026-12-30T00:30:00-03:00", encerrado: true)
            .hasPrefix("O prazo para enviar o check-out das 23:50 terminou às 00:30 de 30/12."))
    }

    /// Os instantes em UTC caem em dias diferentes dos de Brasília: quem usasse o fuso do aparelho erraria os dois.
    @Test("Horário e dia são os do turno, e não os de outro fuso")
    func fusoDoTurno() throws {
        #expect(try texto(toque: "2026-12-29T23:00:00Z", limite: "2026-12-30T02:00:00Z")
            == "Sem conexão. O check-out das 20:00 está guardado neste aparelho e precisa chegar ao Frila até as 23:00. Abra o app com internet antes disso.")
        #expect(try texto(toque: "2026-12-30T02:50:00Z", limite: "2026-12-30T03:30:00Z")
            .contains("das 23:50 está guardado neste aparelho e precisa chegar ao Frila até as 00:30 de 30/12."))
    }

    /// Check-out feito sem rede, com o limite ainda por vir.
    private func comCheckoutNaFila() async throws -> (Cena, PresencaDoTurnoViewModel, Date) {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 150))
        cena.api.semRede = true
        await vm.iniciar(.checkout)
        return (cena, vm, RegraDePresenca.limiteDoCheckout(fimPrevisto: cena.turno.vaga.periodo.fim))
    }

    @Test("O prazo passa com o relógio: no limite ainda vale, um segundo depois não")
    func passaComORelogio() async throws {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        #expect(vm.limiteGuardado(.checkout) == limite)

        cena.relogio.avancar(limite.timeIntervalSince(cena.relogio.agora))
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
        cena.relogio.avancar(1)
        #expect(vm.prazoGuardadoEncerrado(.checkout))
    }

    @Test("Relógio acertado para antes do limite: o prazo volta, na releitura e na volta do segundo plano")
    func relogioAcertado() async throws {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        cena.relogio.avancar(limite.timeIntervalSince(cena.relogio.agora) + 60)
        vm.conferirPrazos()
        #expect(vm.prazoGuardadoEncerrado(.checkout))

        cena.relogio.avancar(-15 * 60)
        let mudou = Contador()
        withObservationTracking { _ = vm.prazoGuardadoEncerrado(.checkout) } onChange: { mudou.somar() }
        vm.conferirPrazos()

        #expect(mudou.valor > 0, "a releitura faz a tela recalcular")
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
    }

    @Test("Com a tela aberta, a espera continua depois do limite e percebe o relógio voltar")
    func esperaContinua() async throws {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        let relogio = cena.relogio
        let passos = Contador()
        let ateDepois = limite.timeIntervalSince(relogio.agora) + 60

        await Task {
            await vm.acompanharORelogio(dormir: { _ in
                switch passos.somar() {
                case 1: relogio.avancar(ateDepois)
                case 2: relogio.avancar(-15 * 60)
                default: withUnsafeCurrentTask { $0?.cancel() }
                }
            })
        }.value

        #expect(passos.valor == 3, "passado o limite, a espera segue relendo")
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
    }

    @Test("A espera cancelada não mexe em nada")
    func esperaCancelada() async throws {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        let relogio = cena.relogio
        let ateDepois = limite.timeIntervalSince(relogio.agora) + 60
        let mudou = Contador()
        withObservationTracking { _ = vm.prazoGuardadoEncerrado(.checkout) } onChange: { mudou.somar() }

        await Task {
            await vm.acompanharORelogio(dormir: { _ in
                relogio.avancar(ateDepois)
                withUnsafeCurrentTask { $0?.cancel() }
            })
        }.value

        #expect(mudou.valor == 0)
    }

    @Test("Sem check-out na fila, nada fica marcado para o que for guardado depois")
    func nadaMarcadoSemFila() async throws {
        let cena = try await Cena.montar()
        let vm = await cena.comCheckinFeito(cena.leitor(a: 150))
        let limite = RegraDePresenca.limiteDoCheckout(fimPrevisto: cena.turno.vaga.periodo.fim)
        let adiante = limite.timeIntervalSince(cena.relogio.agora) + 60
        cena.relogio.avancar(adiante)
        vm.conferirPrazos()
        cena.relogio.avancar(-adiante)

        cena.api.semRede = true
        await vm.iniciar(.checkout)

        #expect(vm.limiteGuardado(.checkout) == limite)
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
    }

    @Test("Aceito pelo servidor, o limite some")
    func aceito() async throws {
        let (cena, vm, _) = try await comCheckoutNaFila()

        cena.api.semRede = false
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await vm.restaurarPendentes()

        #expect(vm.limiteGuardado(.checkout) == nil)
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
        #expect(vm.checkout == .registrado(.init(instante: cena.toque, distanciaMetros: 150, manual: false)))
    }

    private static let recusaGenerica = "O check-out guardado neste aparelho não foi registrado. Esse envio não será repetido."
    private static let recusaPeloPrazo = "O check-out guardado neste aparelho não foi registrado porque o prazo para enviar terminou. Se precisar, fale com o Frila em Ajuda no turno."

    /// O check-out guardado, recusado pelo servidor no reenvio.
    private func recusado(_ erro: ErroDaApi) async throws -> (Cena, MeuTurnoViewModel, Date) {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, fila: cena.fila, relogio: cena.relogio, presenca: vm)
        cena.api.semRede = false
        cena.api.erro = erro
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await tela.carregarRecusasDaFila()
        #expect(vm.limiteGuardado(.checkout) == nil)
        return (cena, tela, limite)
    }

    /// O relógio da leitura não entra na conta: recusa lida antes do limite continua sendo a do prazo.
    @Test("Recusado pelo prazo, o aviso diz que foi o prazo, a qualquer hora em que for lido", arguments: [true, false])
    func recusadoPeloPrazo(lidoDepoisDoLimite: Bool) async throws {
        let (cena, tela, limite) = try await recusado(ErroDaApi(codigo: .foraDaJanela))
        if lidoDepoisDoLimite { cena.relogio.avancar(limite.timeIntervalSince(cena.relogio.agora) + 60) }

        let recusa = try #require(tela.recusasDaFila.first)
        #expect(recusa.motivo == .prazo)
        #expect(tela.textoDaRecusa(recusa) == Self.recusaPeloPrazo)
    }

    @Test("Recusado por antes do início, o aviso é o de sempre, mesmo lido depois do limite")
    func recusadoAntesDoInicio() async throws {
        let (cena, tela, limite) = try await recusado(ErroDaApi(codigo: .foraDaJanela, detalhes: "antes_do_inicio"))
        cena.relogio.avancar(limite.timeIntervalSince(cena.relogio.agora) + 60)

        let recusa = try #require(tela.recusasDaFila.first)
        #expect(recusa.motivo == .antesDoInicio)
        #expect(tela.textoDaRecusa(recusa) == Self.recusaGenerica)
    }

    @Test("Recusa guardada sem motivo, como as de antes, abre e mostra o aviso genérico")
    func recusaAntiga() async throws {
        let (cena, vm, limite) = try await comCheckoutNaFila()
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, fila: cena.fila, relogio: cena.relogio, presenca: vm)
        let acao = try #require(try await cena.fila.pendentes().first)
        let gravada = try JSONEncoder().encode(AcaoRecusada(acao: acao, codigo: .foraDaJanela))
        #expect(!String(decoding: gravada, as: UTF8.self).contains("motivo"), "o formato de antes não tem o campo")
        let antiga = try JSONDecoder().decode(AcaoRecusada.self, from: gravada)
        cena.relogio.avancar(limite.timeIntervalSince(cena.relogio.agora) + 60)

        #expect(antiga.motivo == nil)
        #expect(tela.textoDaRecusa(antiga) == Self.recusaGenerica)
    }

    // MARK: Check-in

    @Test("O check-in precisa chegar até o fim previsto: no instante do fim vale, um segundo depois não")
    func limiteDaChegada() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        let fim = cena.turno.vaga.periodo.fim
        #expect(vm.limiteGuardado(.checkin) == fim)

        cena.relogio.avancar(fim.timeIntervalSince(cena.relogio.agora))
        #expect(!vm.prazoGuardadoEncerrado(.checkin))
        cena.relogio.avancar(1)
        #expect(vm.prazoGuardadoEncerrado(.checkin))
    }

    @Test("O check-in guardado traz o limite, e o manual segue dizendo que aguarda a confirmação")
    func textosDaChegada() throws {
        let toque = try instante("2026-12-29T17:50:00-03:00")
        let limite = try instante("2026-12-29T23:00:00-03:00")
        typealias Textos = TextosDoProfissional.Presenca

        #expect(Textos.guardado(.checkin, toque: toque, limite: limite, encerrado: false)
            == "Sem conexão. O check-in das 17:50 está guardado neste aparelho e precisa chegar ao Frila até as 23:00. Abra o app com internet antes disso.")
        #expect(Textos.guardado(.checkin, toque: toque, limite: limite, encerrado: false, manual: true)
            == "Sem conexão. O check-in manual das 17:50 está guardado neste aparelho e precisa chegar ao Frila até as 23:00. Abra o app com internet antes disso. Depois ele aguarda a confirmação do contratante.")
        #expect(Textos.guardado(.checkin, toque: toque, limite: limite, encerrado: true)
            == "O prazo para enviar o check-in das 17:50 terminou às 23:00. Se ele não chegou ao Frila até lá, não será registrado. Se precisar, fale com o Frila em Ajuda no turno.")
        #expect(Textos.guardado(.checkin, toque: toque, limite: try instante("2026-12-30T00:30:00-03:00"), encerrado: false)
            .contains("precisa chegar ao Frila até as 00:30 de 30/12."))
    }

    @Test("Aceito pelo servidor, o limite do check-in some")
    func chegadaAceita() async throws {
        let (cena, vm) = try await comChegadaNaFila()

        cena.api.semRede = false
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await vm.restaurarPendentes()

        #expect(vm.limiteGuardado(.checkin) == nil)
        #expect(vm.limitesGuardados.isEmpty)
    }

    @Test("Com os dois guardados, o check-out tem o limite do check-in; aceito o check-in, volta ao dele")
    func osDoisGuardados() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)
        let fim = cena.turno.vaga.periodo.fim
        #expect(vm.limiteGuardado(.checkin) == fim)
        #expect(vm.limiteGuardado(.checkout) == fim)

        cena.api.semRede = false
        cena.api.erroNaSaida = ErroDaApi(codigo: .semRede)
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await vm.restaurarPendentes()

        #expect(vm.limiteGuardado(.checkin) == nil)
        #expect(vm.limiteGuardado(.checkout) == RegraDePresenca.limiteDoCheckout(fimPrevisto: fim))
    }

    @Test("Check-in recusado pelo prazo: ele diz o prazo, o check-out diz que o check-in não chegou a tempo, e nenhum promete outro limite")
    func chegadaRecusada() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, fila: cena.fila, relogio: cena.relogio, presenca: vm)
        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)

        cena.api.semRede = false
        cena.api.erro = ErroDaApi(codigo: .foraDaJanela)
        cena.api.erroNaSaida = ErroDaApi(codigo: .checkinPendente)
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await tela.carregarRecusasDaFila()

        #expect(tela.recusasDaFila.map { tela.textoDaRecusa($0) }.sorted() == [
            "O check-in guardado neste aparelho não foi registrado porque o prazo para enviar terminou. Se precisar, fale com o Frila em Ajuda no turno.",
            "O check-out guardado neste aparelho não foi registrado porque o check-in não chegou a tempo. Se precisar, fale com o Frila em Ajuda no turno.",
        ])
        #expect(vm.checkin == .naoFeito)
        #expect(vm.checkout == .naoFeito)
        #expect(vm.limitesGuardados.isEmpty)
    }

    /// Os dois guardados, recusados com os erros dados. Devolve o aviso do check-out.
    private func avisoDaSaida(chegada: ErroDaApi, saida: ErroDaApi) async throws -> (String, MotivoDaRecusa?) {
        let (cena, vm) = try await comChegadaNaFila()
        let tela = MeuTurnoViewModel(turno: cena.turno, api: cena.api, fila: cena.fila, relogio: cena.relogio, presenca: vm)
        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)

        cena.api.semRede = false
        cena.api.erro = chegada
        cena.api.erroNaSaida = saida
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await tela.carregarRecusasDaFila()

        let recusa = try #require(tela.recusasDaFila.first { $0.tipo == .checkout })
        return (tela.textoDaRecusa(recusa), recusa.motivo)
    }

    @Test("Sem as duas condições, o check-out recusado mostra o aviso genérico", arguments: [
        // O check-in não foi recusado pelo prazo (detalhe que o app não conhece).
        (ErroDaApi(codigo: .foraDaJanela, detalhes: "outro_detalhe"), ErroDaApi(codigo: .checkinPendente)),
        // O check-in foi recusado por outra razão.
        (ErroDaApi(codigo: .vagaEncerrada), ErroDaApi(codigo: .checkinPendente)),
        // A resposta do check-out não diz que falta o check-in.
        (ErroDaApi(codigo: .foraDaJanela), ErroDaApi(codigo: .semPermissao)),
    ])
    func saidaRecusadaGenerica(chegada: ErroDaApi, saida: ErroDaApi) async throws {
        let (aviso, motivo) = try await avisoDaSaida(chegada: chegada, saida: saida)

        #expect(motivo == nil)
        #expect(aviso == "O check-out guardado neste aparelho não foi registrado. Esse envio não será repetido.")
    }

    @Test("A seção de presença só aparece com algo para mostrar ou um botão")
    func secaoVazia() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        func aparece() -> Bool { RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil) }
        let inicio = cena.turno.vaga.periodo.inicio

        #expect(aparece(), "com a janela aberta há o botão de check-in")
        cena.relogio.avancar(inicio.addingTimeInterval(-2 * 60 * 60).timeIntervalSince(cena.relogio.agora))
        #expect(aparece(), "antes da janela há o aviso")
        cena.relogio.avancar(cena.turno.vaga.periodo.fim.addingTimeInterval(60).timeIntervalSince(cena.relogio.agora))
        #expect(!aparece(), "passado o fim sem registro, nada")
    }

    @Test("Relógio adiantado além do fim e depois acertado: a seção volta com o botão")
    func secaoVoltaComORelogioAcertado() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        let relogio = cena.relogio
        let adiantado = cena.turno.vaga.periodo.fim.addingTimeInterval(60 * 60).timeIntervalSince(relogio.agora)
        relogio.avancar(adiantado)
        #expect(!RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil))
        let mudou = Contador()
        withObservationTracking { _ = RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil) } onChange: { mudou.somar() }

        let passos = Contador()
        await Task {
            await vm.acompanharORelogio(dormir: { _ in
                // Uma espera para acertar o relógio; a segunda encerra, tenha a tela percebido ou não.
                if passos.somar() == 1 { relogio.avancar(-adiantado) }
                else { withUnsafeCurrentTask { $0?.cancel() } }
            })
        }.value

        #expect(mudou.valor > 0, "a tela é avisada para recalcular")

        #expect(RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil))
        #expect(vm.podeFazerCheckin)
    }

    /// O turno como Meus turnos o devolve depois de o servidor aceitar a chegada.
    private func comAChegada(_ turno: Turno, instante: Date) -> Turno {
        Turno(
            id: turno.id, posicaoID: turno.posicaoID, vaga: turno.vaga, contraparte: turno.contraparte,
            contatoVisivelAte: turno.contatoVisivelAte,
            checkin: Presenca(instante: instante, tipo: .geolocalizado, distanciaMetros: 150),
            verificacao: .verificado, valorAcordado: turno.valorAcordado, podeAvaliar: false
        )
    }

    @Test("A resposta da chegada se perdeu e o turno foi relido: a saída vale até o fim + 60 min, e o envio continua na fila",
          arguments: [false, true])
    func chegadaConfirmadaPelaLeitura(saidaJaGuardada: Bool) async throws {
        let (cena, vm) = try await comChegadaNaFila()
        let lido = comAChegada(cena.turno, instante: cena.relogio.agora)
        let fim = cena.turno.vaga.periodo.fim
        cena.relogio.avancar(14 * 60)
        if saidaJaGuardada { await vm.iniciar(.checkout) }

        vm.aplicar(turnoLido: lido)
        if !saidaJaGuardada { await vm.iniciar(.checkout) }

        #expect(vm.limiteGuardado(.checkout) == RegraDePresenca.limiteDoCheckout(fimPrevisto: fim))
        #expect(vm.limiteGuardado(.checkin) == nil)
        guard case .naFila = vm.checkin else { Issue.record("o envio pendente da chegada continua"); return }
        cena.relogio.avancar(fim.addingTimeInterval(60).timeIntervalSince(cena.relogio.agora))
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
        #expect(try await cena.fila.pendentes().count == 2)
    }

    @Test("A chegada conhecida enquanto a tela espera o GPS vale para o envio que acaba guardado")
    func chegadaConhecidaDuranteOGPS() async throws {
        let cena = try await Cena.montar()
        let lido = comAChegada(cena.turno, instante: cena.relogio.agora)
        let tela = TelaDaPresenca()
        let leitor = LeitorComPausa(base: cena.leitor(a: 150)) { tela.presenca?.aplicar(turnoLido: lido) }
        let vm = PresencaDoTurnoViewModel(
            turno: cena.turno, api: cena.api, localizacao: leitor, fila: cena.fila, relogio: cena.relogio, pontoDaVaga: cena.ponto
        )
        tela.presenca = vm
        cena.api.semRede = true

        await vm.iniciar(.checkin)

        guard case .naFila = vm.checkin else { Issue.record("o envio ficou na fila"); return }
        #expect(vm.limiteGuardado(.checkin) == nil)
    }

    /// Recusa o que está na fila com os erros dados e volta a ficar sem rede.
    private func recusarNaFila(_ cena: Cena, _ vm: PresencaDoTurnoViewModel, chegada: ErroDaApi, saida: ErroDaApi? = nil) async {
        cena.api.semRede = false
        cena.api.erro = chegada
        cena.api.erroNaSaida = saida
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await vm.restaurarPendentes()
        cena.api.semRede = true
    }

    @Test("Duas tentativas de chegada com motivos diferentes: a saída segue o motivo da tentativa de que depende")
    func duasTentativas() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        await recusarNaFila(cena, vm, chegada: ErroDaApi(codigo: .foraDaJanela))
        #expect(try await cena.fila.recusadas(incluirReconhecidas: true).map(\.motivo) == [.prazo])
        #expect(vm.checkin == .naoFeito)

        await vm.iniciar(.checkin)
        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)
        await recusarNaFila(cena, vm, chegada: ErroDaApi(codigo: .vagaEncerrada), saida: ErroDaApi(codigo: .checkinPendente))

        let saida = try #require(try await cena.fila.recusadas(incluirReconhecidas: true).first { $0.tipo == .checkout })
        #expect(saida.motivo == nil)
    }

    @Test("Saída guardada sem vínculo com a tentativa: a recusa antiga por prazo não basta")
    func saidaSemVinculo() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        await recusarNaFila(cena, vm, chegada: ErroDaApi(codigo: .foraDaJanela))
        try await cena.fila.enfileirar(AcaoPendente(
            tipo: .checkout, turnoID: cena.turno.id, instanteDoToque: cena.relogio.agora, chave: UUID(),
            distanciaMetros: 150, janelaAbreEm: cena.turno.vaga.periodo.inicio
        ))

        await recusarNaFila(cena, vm, chegada: ErroDaApi(codigo: .foraDaJanela), saida: ErroDaApi(codigo: .checkinPendente))

        let saida = try #require(try await cena.fila.recusadas(incluirReconhecidas: true).first { $0.tipo == .checkout })
        #expect(saida.motivo == nil)
    }

    @Test("Passado o fim, o check-in guardado mantém a seção; recusado, ela some")
    func secaoDepoisDaRecusa() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        cena.relogio.avancar(cena.turno.vaga.periodo.fim.addingTimeInterval(60).timeIntervalSince(cena.relogio.agora))
        #expect(RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil))

        cena.api.semRede = false
        cena.api.erro = ErroDaApi(codigo: .foraDaJanela)
        await SincronizadorAcoes(fila: cena.fila, api: cena.api).sincronizar()
        await vm.restaurarPendentes()

        #expect(!RegrasDeTelaDaPresenca.temOQueMostrar(vm, turno: nil))
    }

    @Test("Renovar a proximidade sem internet não põe prazo: a chegada já está registrada")
    func renovacaoSemPrazo() async throws {
        let cena = try await Cena.montar()
        let chegada = Presenca(instante: cena.relogio.agora, tipo: .manual, distanciaMetros: nil)
        let turno = Turno(
            id: cena.turno.id, posicaoID: cena.turno.posicaoID, vaga: cena.turno.vaga, contraparte: cena.turno.contraparte,
            contatoVisivelAte: cena.turno.contatoVisivelAte, checkin: chegada, verificacao: .pendente,
            valorAcordado: cena.turno.valorAcordado, podeAvaliar: false
        )
        let vm = PresencaDoTurnoViewModel(
            turno: turno, api: cena.api, localizacao: cena.leitor(a: 20), fila: cena.fila, relogio: cena.relogio,
            pontoDaVaga: cena.ponto, recursos: { RecursosDoApp(checkinPorCodigo: true) }
        )
        await vm.carregarRecursos()
        #expect(vm.podeRenovarChegada)
        cena.api.semRede = true
        await vm.iniciar(.checkin)

        #expect(vm.checkin != .naoFeito)
        #expect(vm.limiteGuardado(.checkin) == nil)

        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)
        #expect(vm.limiteGuardado(.checkout) == RegraDePresenca.limiteDoCheckout(fimPrevisto: turno.vaga.periodo.fim))
    }

    /// A janela abre às 12:00. Só vira prazo o que a resposta permite afirmar; o resto mostra o aviso genérico.
    @Test("Motivo da recusa: só o que a resposta permite afirmar", arguments: [
        (TipoAcaoPendente.checkin, String?.none, 60.0, MotivoDaRecusa?.some(.prazo)),
        (.checkout, nil, 60, .prazo),
        (.checkin, nil, -60, nil),                  // check-in antecipado
        (.checkout, nil, -60, nil),
        (.checkout, "antes_do_inicio", -60, .antesDoInicio),
        (.checkin, "antes_do_inicio", 60, nil),     // o contrato só traz esse detalhe no check-out
        (.checkin, "outro_detalhe", 60, nil),
        (.checkout, "outro_detalhe", 60, nil),
    ])
    func motivo(tipo: TipoAcaoPendente, detalhe: String?, segundosDaAbertura: TimeInterval, esperado: MotivoDaRecusa?) throws {
        let abertura = try instante("2026-12-29T12:00:00-03:00")
        let acao = AcaoPendente(tipo: tipo, turnoID: UUID(), instanteDoToque: abertura.addingTimeInterval(segundosDaAbertura),
                                chave: UUID(), janelaAbreEm: abertura)

        #expect(MotivoDaRecusa(acao: acao, erro: ErroDaApi(codigo: .foraDaJanela, detalhes: detalhe)) == esperado)
    }

    @Test("Ação guardada antes, sem a janela, fica sem motivo")
    func motivoDeAcaoAntiga() throws {
        let acao = AcaoPendente(tipo: .checkin, turnoID: UUID(), instanteDoToque: try instante("2026-12-29T12:30:00-03:00"), chave: UUID())

        #expect(MotivoDaRecusa(acao: acao, erro: ErroDaApi(codigo: .foraDaJanela)) == nil)
    }

    @Test("A janela do check-in guardado abre 60 minutos antes do início; a do check-out, no início")
    func janelaGuardada() async throws {
        let (cena, vm) = try await comChegadaNaFila()
        cena.relogio.avancar(14 * 60)
        await vm.iniciar(.checkout)
        let inicio = cena.turno.vaga.periodo.inicio

        let acoes = try await cena.fila.pendentes()
        #expect(acoes.first { $0.tipo == .checkin }?.janelaAbreEm == inicio.addingTimeInterval(-60 * 60))
        #expect(acoes.first { $0.tipo == .checkout }?.janelaAbreEm == inicio)
    }

    @Test("Com a tela aberta e nada na fila, a releitura traz o botão quando a janela do check-in abre")
    func janelaAbreComATelaAberta() async throws {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        let relogio = cena.relogio
        let abertura = cena.turno.vaga.periodo.inicio.addingTimeInterval(-60 * 60)
        relogio.avancar(abertura.addingTimeInterval(-10 * 60).timeIntervalSince(relogio.agora))
        #expect(!vm.podeFazerCheckin)
        let mudou = Contador()
        withObservationTracking { _ = vm.podeFazerCheckin } onChange: { mudou.somar() }
        let ateAbrir = abertura.addingTimeInterval(1).timeIntervalSince(relogio.agora)

        await Task {
            await vm.acompanharORelogio(dormir: { _ in
                if mudou.valor == 0, relogio.agora < abertura { relogio.avancar(ateAbrir) }
                else { withUnsafeCurrentTask { $0?.cancel() } }
            })
        }.value

        #expect(mudou.valor > 0, "a tela é avisada para recalcular")
        #expect(vm.podeFazerCheckin)
    }

    @Test("A conta de demonstração não tem limite a mostrar no check-in")
    func demonstracaoNaChegada() async throws {
        let (_, vm) = try await comChegadaNaFila()

        vm.definir(isentoDaJanela: true)

        #expect(vm.limiteGuardado(.checkin) == nil)
    }

    /// Check-in feito sem rede, com o limite ainda por vir.
    private func comChegadaNaFila() async throws -> (Cena, PresencaDoTurnoViewModel) {
        let cena = try await Cena.montar()
        let vm = cena.viewModel(cena.leitor(a: 150))
        cena.api.semRede = true
        await vm.iniciar(.checkin)
        return (cena, vm)
    }

    @Test("A conta de demonstração não tem limite a mostrar")
    func demonstracao() async throws {
        let (_, vm, _) = try await comCheckoutNaFila()

        vm.definir(isentoDaJanela: true)

        #expect(vm.limiteGuardado(.checkout) == nil)
        #expect(!vm.prazoGuardadoEncerrado(.checkout))
    }
}
