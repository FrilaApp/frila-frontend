import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private final class RelogioDosEnvios: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var _agora: Date
    init(_ agora: Date) { _agora = agora }
    var agora: Date { trava.withLock { _agora } }
    func avancar(_ segundos: TimeInterval) { trava.withLock { _agora = _agora.addingTimeInterval(segundos) } }
}

/// Segura as respostas até o teste liberar.
private actor PortaoDoEnvio {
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

/// Marca que um pedido começou, para o teste agir com ele em curso.
private final class Sinal: @unchecked Sendable {
    private let trava = NSLock()
    private var valor = false
    var marcado: Bool { trava.withLock { valor } }
    func marcar() { trava.withLock { valor = true } }
}

/// A leitura do GPS espera o teste soltar, para o turno ser relido com ela em curso.
private struct LeitorSegurado: LeitorDeLocalizacao {
    let base: LeitorDeLocalizacaoSimulado
    let portao = PortaoDoEnvio()
    let comecou = Sinal()

    init(a metros: Double, de ponto: Coordenada) {
        base = LeitorDeLocalizacaoSimulado(
            permissao: .aoUsarPrecisa, resultado: .success(LeitorDeLocalizacaoSimulado.leitura(a: metros, de: ponto))
        )
    }

    func permissao() async -> PermissaoDeLocalizacao { await base.permissao() }
    func pedirPermissao() async -> PermissaoDeLocalizacao { await base.pedirPermissao() }
    func pedirPrecisaoTemporaria(chave: String) async -> PermissaoDeLocalizacao { await base.pedirPrecisaoTemporaria(chave: chave) }
    func lerUmaVez(tempoLimite: Duration, precisaoSuficienteMetros: Double) async throws(ErroDeLocalizacao) -> LeituraDeLocalizacao {
        comecou.marcar()
        await portao.esperar()
        return try await base.lerUmaVez(tempoLimite: tempoLimite, precisaoSuficienteMetros: precisaoSuficienteMetros)
    }
}

/// O dublê do contrato com o check-in e o "a caminho" segurados no portão, anotando o que saiu do aparelho.
private final class ApiSegurada: ApiClienteEncaminhador, @unchecked Sendable {
    let portao = PortaoDoEnvio()
    private let trava = NSLock()
    private var _toques: [Date] = []
    private var _avisos = 0
    private var _semRede = false

    /// O instante de cada check-in enviado, na ordem.
    var toques: [Date] { trava.withLock { _toques } }
    var avisos: Int { trava.withLock { _avisos } }
    /// O check-in e o "a caminho" segurados voltam sem rede.
    var semRede: Bool {
        get { trava.withLock { _semRede } }
        set { trava.withLock { _semRede = newValue } }
    }

    override func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        trava.withLock { _toques.append(registradoEm) }
        await portao.esperar()
        if semRede { throw ErroDaApi(codigo: .semRede) }
        return try await base.fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }

    override func avisarACaminho(turnoID: UUID) async throws -> ResultadoACaminho {
        trava.withLock { _avisos += 1 }
        await portao.esperar()
        if semRede { throw ErroDaApi(codigo: .semRede) }
        return try await base.avisarACaminho(turnoID: turnoID)
    }
}

/// Um turno que começa em 10 minutos, com o check-in aberto, e as telas dele como o fluxo as monta.
@MainActor
private struct CenaDosEnvios {
    let api: ApiSegurada
    let turno: Turno
    let ponto: Coordenada
    let relogio: RelogioDosEnvios
    let envios = EnviosDosTurnos()

    static func montar() async throws -> CenaDosEnvios {
        let agora = Date(timeIntervalSince1970: (Date.now.timeIntervalSince1970 - 1_800).rounded(.down))
        let relogio = RelogioDosEnvios(agora)
        let exemplo = ApiClienteEmMemoria(relogio: relogio)
        let lista = try #require(try await exemplo.vagasAbertas().first)
        let vaga = try await exemplo.detalheDaVaga(id: lista.id)
        let inicio = agora.addingTimeInterval(10 * 60)
        let periodo = try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(vaga.periodo.fim.timeIntervalSince(vaga.periodo.inicio)))
        let emCurso = Vaga(
            id: vaga.id, estabelecimento: vaga.estabelecimento, funcao: vaga.funcao,
            periodo: periodo, local: vaga.local, regiaoAdministrativa: vaga.regiaoAdministrativa,
            ponto: vaga.ponto, distanciaKm: vaga.distanciaKm, valor: vaga.valor,
            posicoes: vaga.posicoes, posicoesAbertas: vaga.posicoesAbertas,
            inclusos: vaga.inclusos, responsavelLocal: vaga.responsavelLocal,
            traje: vaga.traje, participaRateio: vaga.participaRateio,
            observacoes: vaga.observacoes, modo: vaga.modo, estado: vaga.estado,
            oculta: vaga.oculta, publicadoEm: vaga.publicadoEm,
            origem: vaga.origem, vagaOrigemId: vaga.vagaOrigemId
        )
        let api = ApiSegurada(base: ApiClienteEmMemoria(relogio: relogio, vagas: [emCurso]))
        _ = try await api.candidatar(vagaID: emCurso.id)
        let turno = try #require(try await api.meusTurnos().first)
        return CenaDosEnvios(api: api, turno: turno, ponto: emCurso.ponto, relogio: relogio)
    }

    /// Uma tela do turno: modelo novo com o turno recém-lido, e o envio que a sessão guarda dele.
    func tela(
        _ lido: Turno? = nil, metros: Double = 150, permissao: PermissaoDeLocalizacao = .aoUsarPrecisa,
        leitor: (any LeitorDeLocalizacao)? = nil, fila: (any FilaDeAcoes)? = nil, codigoLigado: Bool = false
    ) -> MeuTurnoViewModel {
        let turno = lido ?? self.turno
        let presenca = envios.presenca(turnoID: turno.id) {
            PresencaDoTurnoViewModel(
                turno: turno, api: api,
                localizacao: leitor ?? LeitorDeLocalizacaoSimulado(
                    permissao: permissao,
                    resultado: .success(LeitorDeLocalizacaoSimulado.leitura(a: metros, de: ponto))
                ),
                fila: fila, relogio: relogio, pontoDaVaga: ponto,
                recursos: { RecursosDoApp(checkinPorCodigo: codigoLigado) }
            )
        }
        let tela = MeuTurnoViewModel(turno: turno, api: api, relogio: relogio, presenca: presenca)
        envios.adotar(tela)
        tela.retomarEnvios()
        return tela
    }

    func turnoRelido() async throws -> Turno {
        let turnos = try await api.meusTurnos()
        return try #require(turnos.first(where: { $0.id == turno.id }))
    }

    /// A chegada registrada por outro aparelho: sem distância, fica pendente.
    func chegadaEmOutroAparelho(distanciaMetros: Int?) async throws {
        _ = try await api.base.fazerCheckin(turnoID: turno.id, distanciaMetros: distanciaMetros, registradoEm: relogio.agora)
    }

    func fila() throws -> ArmazenamentoSwiftData {
        ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
    }

    /// Espera o pedido sair, com prazo: sem ele o teste reprova em vez de ficar parado.
    func esperar(_ saiu: () -> Bool) async throws {
        for _ in 0..<500 {
            if saiu() { return }
            try await Task.sleep(for: .milliseconds(10))
        }
        Issue.record("o pedido não saiu")
    }
}

@MainActor
@Suite("Um envio por turno, em qualquer tela dele")
struct EnviosDosTurnosTests {
    @Test("Dois toques em telas diferentes do mesmo turno: um check-in só, com a hora do primeiro")
    func doisToquesUmPedido() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela().presenca)
        let toque = cena.relogio.agora
        let envio = Task { await primeira.iniciar(.checkin) }
        try await cena.esperar { !cena.api.toques.isEmpty }

        cena.relogio.avancar(60)
        let segunda = cena.tela()
        let presenca = try #require(segunda.presenca)
        #expect(presenca.ocupado)
        let outro = Task { await presenca.iniciar(.checkin) }
        await cena.api.portao.abrir()
        await envio.value
        await outro.value

        #expect(cena.api.toques == [toque])
        #expect(segunda.entradaRegistrada)
    }

    @Test("Volta ao turno com a chegada já registrada em outro aparelho: sem a falha antiga e sem outro registro")
    func chegadaDeOutroAparelho() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela(metros: 350).presenca)
        await primeira.iniciar(.checkin)
        #expect(primeira.etapa == .semGPS(.checkin, .longe(distanciaMetros: 350)))

        _ = try await cena.api.base.fazerCheckin(turnoID: cena.turno.id, distanciaMetros: 20, registradoEm: cena.relogio.agora)
        let lido = try await cena.turnoRelido()
        let volta = cena.tela(lido)
        let presenca = try #require(volta.presenca)

        #expect(presenca.etapa == .parada)
        #expect(!presenca.podeFazerCheckin)
        #expect(volta.entradaRegistrada)
        // Portão aberto: um envio a mais reprova em vez de ficar parado.
        await cena.api.portao.abrir()
        await presenca.registrarSemGPS()
        #expect(cena.api.toques.isEmpty)
    }

    @Test("Volta ao turno cancelado: sem presença nem falha")
    func turnoCancelado() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela(metros: 350).presenca)
        await primeira.iniciar(.checkin)

        _ = try await cena.api.base.cancelarPosicao(id: cena.turno.posicaoID, motivo: "Imprevisto pessoal")
        let lido = try await cena.turnoRelido()
        let volta = cena.tela(lido)

        #expect(volta.cancelado)
        let semPresenca = volta.presenca == nil
        #expect(semPresenca)
    }

    @Test("Volta ao turno com a falha ainda válida: ela continua, e o registro manual vale uma vez")
    func falhaAindaValida() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela(metros: 350).presenca)
        await primeira.iniciar(.checkin)

        let lido = try await cena.turnoRelido()
        let volta = cena.tela(lido)
        let presenca = try #require(volta.presenca)
        #expect(presenca.etapa == .semGPS(.checkin, .longe(distanciaMetros: 350)))

        cena.relogio.avancar(30)
        let toque = cena.relogio.agora
        await cena.api.portao.abrir()
        await presenca.registrarSemGPS()
        #expect(cena.api.toques == [toque])
    }

    @Test("Uma leitura antiga do turno não desfaz a chegada que o aparelho já registrou")
    func leituraAntigaNaoDesfaz() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela().presenca)
        await cena.api.portao.abrir()
        await primeira.iniciar(.checkin)

        let volta = cena.tela(cena.turno)
        let presenca = try #require(volta.presenca)

        #expect(volta.entradaRegistrada)
        #expect(!presenca.podeFazerCheckin)
        #expect(presenca.verificacao == .verificado)
    }

    @Test("Duas telas do mesmo turno avisam que estão a caminho uma vez só")
    func umAvisoACaminho() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = cena.tela()
        let aviso = Task { await primeira.avisarACaminho() }
        try await cena.esperar { cena.api.avisos > 0 }

        let segunda = cena.tela()
        #expect(segunda.avisandoACaminho)
        let outro = Task { await segunda.avisarACaminho() }
        await cena.api.portao.abrir()
        await aviso.value
        await outro.value

        #expect(cena.api.avisos == 1)
        #expect(segunda.aCaminhoEm != nil)
    }

    @Test("Explicação aberta: a chegada feita em outro aparelho a tira, e Continuar não manda nada")
    func explicacaoSuperada() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela(permissao: .naoDeterminada).presenca)
        await primeira.iniciar(.checkin)
        #expect(primeira.etapa == .explicando(.checkin))

        try await cena.chegadaEmOutroAparelho(distanciaMetros: 20)
        _ = cena.tela(try await cena.turnoRelido())
        #expect(primeira.etapa == .parada)
        await cena.api.portao.abrir()
        await primeira.continuarComPermissao()

        #expect(cena.api.toques.isEmpty)
    }

    @Test("GPS que responde depois de a chegada entrar por outro aparelho: nada sai", arguments: [20, Int?.none])
    func gpsSuperado(distanciaDoOutro: Int?) async throws {
        let cena = try await CenaDosEnvios.montar()
        let leitor = LeitorSegurado(a: 150, de: cena.ponto)
        let primeira = try #require(cena.tela(leitor: leitor, codigoLigado: true).presenca)
        let envio = Task { await primeira.iniciar(.checkin) }
        try await cena.esperar { leitor.comecou.marcado }

        // Pendente no outro aparelho, a primeira chegada deste não vira renovação.
        try await cena.chegadaEmOutroAparelho(distanciaMetros: distanciaDoOutro)
        _ = cena.tela(try await cena.turnoRelido())
        await cena.api.portao.abrir()
        await leitor.portao.abrir()
        await envio.value

        #expect(cena.api.toques.isEmpty)
        #expect(primeira.etapa == .parada)
        #expect(primeira.mensagemDeErro == nil)
    }

    @Test("Pedido já enviado, superado e que volta sem rede, não é guardado para reenvio")
    func semRedeSuperado() async throws {
        let cena = try await CenaDosEnvios.montar()
        let fila = try cena.fila()
        cena.api.semRede = true
        let primeira = try #require(cena.tela(fila: fila).presenca)
        let envio = Task { await primeira.iniciar(.checkin) }
        try await cena.esperar { !cena.api.toques.isEmpty }

        try await cena.chegadaEmOutroAparelho(distanciaMetros: 20)
        _ = cena.tela(try await cena.turnoRelido())
        await cena.api.portao.abrir()
        await envio.value

        #expect(try await fila.pendentes().isEmpty)
        #expect(primeira.mensagemDeErro == nil)
        #expect(primeira.verificacao == .verificado)
    }

    @Test("Volta ao turno com o GPS em curso e nada novo: o toque segue, com a hora dele")
    func toqueValidoSegue() async throws {
        let cena = try await CenaDosEnvios.montar()
        let leitor = LeitorSegurado(a: 150, de: cena.ponto)
        let primeira = try #require(cena.tela(leitor: leitor).presenca)
        let toque = cena.relogio.agora
        let envio = Task { await primeira.iniciar(.checkin) }
        try await cena.esperar { leitor.comecou.marcado }

        cena.relogio.avancar(60)
        _ = cena.tela(try await cena.turnoRelido())
        await cena.api.portao.abrir()
        await leitor.portao.abrir()
        await envio.value

        #expect(cena.api.toques == [toque])
    }

    @Test("Renovação em curso, retomada com a chegada ainda pendente, é enviada")
    func renovacaoSegue() async throws {
        let cena = try await CenaDosEnvios.montar()
        try await cena.chegadaEmOutroAparelho(distanciaMetros: nil)
        let lido = try await cena.turnoRelido()
        let leitor = LeitorSegurado(a: 20, de: cena.ponto)
        let primeira = try #require(cena.tela(lido, leitor: leitor, codigoLigado: true).presenca)
        await primeira.carregarRecursos()
        try #require(primeira.podeRenovarChegada)
        let envio = Task { await primeira.iniciar(.checkin) }
        try await cena.esperar { leitor.comecou.marcado }

        _ = cena.tela(lido)
        await cena.api.portao.abrir()
        await leitor.portao.abrir()
        await envio.value

        #expect(cena.api.toques.count == 1)
    }

    @Test("Uma leitura mais antiga que chega depois não desfaz a verificação nem o registro")
    func respostasForaDeOrdem() async throws {
        let cena = try await CenaDosEnvios.montar()
        let primeira = try #require(cena.tela().presenca)
        try await cena.chegadaEmOutroAparelho(distanciaMetros: 20)
        let nova = try await cena.turnoRelido()
        let antiga = Turno(
            id: cena.turno.id, posicaoID: cena.turno.posicaoID, vaga: cena.turno.vaga, contraparte: cena.turno.contraparte,
            contatoVisivelAte: cena.turno.contatoVisivelAte,
            checkin: Presenca(instante: cena.relogio.agora.addingTimeInterval(-60), tipo: .manual, distanciaMetros: nil),
            verificacao: .pendente, valorAcordado: cena.turno.valorAcordado, podeAvaliar: false
        )

        primeira.aplicar(turnoLido: nova)
        let registrado = primeira.checkin
        primeira.aplicar(turnoLido: antiga)

        #expect(primeira.verificacao == .verificado)
        #expect(primeira.checkin == registrado)
    }

    @Test("Explicação deixada para trás: na volta ela sai, e o toque novo leva a hora dele")
    func explicacaoAbandonada() async throws {
        let cena = try await CenaDosEnvios.montar()
        await cena.api.portao.abrir()
        let primeira = try #require(cena.tela(permissao: .naoDeterminada).presenca)
        await primeira.iniciar(.checkin)
        try #require(primeira.etapa == .explicando(.checkin))

        cena.relogio.avancar(2 * 60 * 60)
        let presenca = try #require(cena.tela(try await cena.turnoRelido()).presenca)
        #expect(presenca.etapa == .parada)
        await primeira.continuarComPermissao()
        #expect(cena.api.toques.isEmpty)

        let toque = cena.relogio.agora
        await presenca.iniciar(.checkin)
        await presenca.continuarComPermissao()
        #expect(cena.api.toques == [toque])
    }

    @Test("Explicação na tela parada: o registro leva a hora do toque em Continuar")
    func continuarLevaAHoraDele() async throws {
        let cena = try await CenaDosEnvios.montar()
        await cena.api.portao.abrir()
        let presenca = try #require(cena.tela(permissao: .naoDeterminada).presenca)
        await presenca.iniciar(.checkin)

        cena.relogio.avancar(2 * 60 * 60)
        let toque = cena.relogio.agora
        await presenca.continuarComPermissao()

        #expect(cena.api.toques == [toque])
    }

    @Test("Continuar depois de a janela fechar não manda nada e diz por quê")
    func continuarForaDaJanela() async throws {
        let cena = try await CenaDosEnvios.montar()
        await cena.api.portao.abrir()
        let presenca = try #require(cena.tela(permissao: .naoDeterminada).presenca)
        await presenca.iniciar(.checkin)

        cena.relogio.avancar(cena.turno.vaga.periodo.fim.addingTimeInterval(60).timeIntervalSince(cena.relogio.agora))
        await presenca.continuarComPermissao()

        #expect(cena.api.toques.isEmpty)
        #expect(presenca.etapa == .parada)
        #expect(presenca.mensagemDeErro == TextosDoProfissional.Presenca.foraDaJanela)
    }

    @Test("A falha do aviso a caminho continua depois da janela, com o motivo e sem nova tentativa")
    func falhaDoACaminhoDepoisDaJanela() async throws {
        let cena = try await CenaDosEnvios.montar()
        cena.api.semRede = true
        await cena.api.portao.abrir()
        let tela = cena.tela()
        await tela.avisarACaminho()
        try #require(tela.mensagemErroACaminho == TextosDoProfissional.Turnos.erroACaminhoSemRede)

        cena.relogio.avancar(30 * 60)

        #expect(tela.mensagemErroACaminho == TextosDoProfissional.Turnos.erroACaminhoForaDaJanela)
        #expect(!tela.podeTentarAvisarDeNovo)
    }
}
