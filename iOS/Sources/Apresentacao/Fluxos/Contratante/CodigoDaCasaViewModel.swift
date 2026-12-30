import Foundation
import FrilaDominio
import Observation

/// O código de chegada que a casa mostra (contrato 0.2.68, direção semiautomática de 10/11/2026).
/// Chama `gerar_codigo_checkin` ao abrir e de novo quando o código vence. A contagem parte de `segundos_restantes`,
/// que o servidor conta na resposta, e anda pelo relógio monotônico do aparelho (`ContinuousClock`): o relógio de
/// parede, que o usuário pode alterar manualmente, não interfere na validade. O código nunca é enviado para logs.
@MainActor @Observable
public final class CodigoDaCasaViewModel {
    public enum Estado: Equatable, Sendable {
        case carregando
        /// `409 checkin_pendente` com o check-in já feito: ele foi a mais de 50 m ou há mais de 15 min, então
        /// não há código para este check-in. Vale a confirmação manual, mas a releitura de 5 s continua: se o
        /// profissional tocar de novo a menos de 50 m, o servidor passa a devolver o código e a tela vira `.mostrando`.
        case semCodigoParaEsteCheckin
        /// Código ativo gerado pelo servidor, preservando zeros à esquerda (ex.: "049215").
        case mostrando(codigo: String)
        /// Fora da janela de check-in (`422 fora_da_janela`).
        case foraDaJanela
        /// `codigo_bloqueado` `encerrado`: o caminho do código fechou para o turno; vale a confirmação manual.
        case encerrado
        /// A presença já foi verificada (`checkin_ja_confirmado`): a tela do turno se atualiza sozinha.
        case jaVerificado
        /// A chave `checkin_por_codigo` está desligada para a casa do turno: o cartão não é exibido.
        case indisponivel
        case falhou
    }

    public let turnoID: UUID
    public private(set) var estado: Estado = .carregando
    public private(set) var segundosRestantes = 0
    /// O código venceu e outro está sendo gerado: a tela mostra transição em vez de manter um código inválido.
    public private(set) var renovando = false
    /// Single-flight guard: impede requisições concorrentes a `gerarCodigoCheckin`.
    public private(set) var emVoo = false

    private let api: any ApiCliente
    private let agora: @MainActor () -> ContinuousClock.Instant
    private let aoConfirmar: (@MainActor () -> Void)?
    private var venceEm: ContinuousClock.Instant?
    /// Quando terminou a última pergunta ao servidor, para marcar a próxima.
    private var consultadoEm: ContinuousClock.Instant?
    /// Quando o painel foi relido pela última vez a pedido do cartão.
    private var painelRelidoEm: ContinuousClock.Instant?
    /// Quem pediu a próxima pergunta antes da hora: o app (entrada na tela, volta do segundo plano, código vencido) ou a pessoa.
    private enum Adiantamento { case doApp, daPessoa }
    private var adiantamento: Adiantamento?
    /// "Tentar de novo" tocado e ainda não atendido: o botão fica desligado.
    public private(set) var pedindo = false
    /// O painel do servidor diz que a posição já não está confirmada (cumprida ou cancelada): o cartão para de perguntar e
    /// fica com o que mostrava.
    public private(set) var turnoEncerrado = false

    public init(
        turnoID: UUID,
        api: any ApiCliente,
        agora: @escaping @MainActor () -> ContinuousClock.Instant = { .now },
        aoConfirmar: (@MainActor () -> Void)? = nil
    ) {
        self.turnoID = turnoID
        self.api = api
        self.agora = agora
        self.aoConfirmar = aoConfirmar
    }

    /// Pede o código ao servidor (o mesmo se dentro da validade; um novo se o anterior estiver vencido).
    public func carregar() async {
        await executarCarregamento(ehReleitura: false)
    }

    private func executarCarregamento(ehReleitura: Bool) async {
        guard !Task.isCancelled, !emVoo else { return }
        emVoo = true
        // Código vencido não fica na tela: a renovação que falha mostra a falha, com o botão.
        let codigoVencido = renovando
        let mantemSeFalhar = ehReleitura && !codigoVencido
        defer { emVoo = false; renovando = false; consultadoEm = agora() }
        do {
            let (api, turnoID) = (self.api, self.turnoID)
            // Com prazo: um pedido sem resposta não deixa o cartão em "carregando" nem parado.
            let codigo = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.gerarCodigoCheckin(turnoID: turnoID) }
            venceEm = agora() + .seconds(codigo.segundosRestantes)
            segundosRestantes = codigo.segundosRestantes
            estado = .mostrando(codigo: codigo.codigo)
        } catch let erro as ErroDaApi {
            // Pedido cancelado (o app saiu da frente, a tela fechou) não diz nada sobre o turno.
            guard !Task.isCancelled else { return }
            let novoEstado = Self.estado(para: erro)
            if mantemSeFalhar && novoEstado == .falhou {
                // Erro de rede/transitório mantém o estado da tela intacto.
                return
            }
            venceEm = nil
            estado = novoEstado
            if novoEstado == .jaVerificado {
                aoConfirmar?()
            }
        } catch {
            guard !Task.isCancelled, !mantemSeFalhar else { return }
            venceEm = nil
            estado = .falhou
        }
    }

    // MARK: O laço do cartão

    /// O intervalo entre as perguntas: com o código ou o aviso de chegada na tela, e perto da abertura, 5 s; sem código,
    /// uma por minuto. A abertura é a do aparelho, e só apressa: quem decide é o servidor.
    static let intervaloComCodigo: Duration = .seconds(5)
    static let intervaloSemCodigo: Duration = .seconds(60)
    static let pertoDaAbertura: TimeInterval = 5 * 60
    static let intervaloDoPainel: Duration = .seconds(60)

    /// O laço do cartão, e o único que pergunta ao servidor: uma pergunta por vez. Roda com o cartão na tela e o app
    /// ativo, e ao entrar adianta a próxima pergunta. A releitura do painel sai daqui, sem segurar o
    /// laço: painel lento ou com erro não para o cartão.
    public func acompanhar(
        _ periodo: Periodo,
        hora: @MainActor () -> Date,
        turnoAberto: @MainActor () -> Bool,
        relerPainel: @escaping @MainActor @Sendable () async -> Void,
        dormir: @Sendable () async -> Void = { try? await Task.sleep(for: .seconds(1)) }
    ) async {
        adiantar()
        await withDiscardingTaskGroup { grupo in
            while !Task.isCancelled {
                if await volta(periodo, agora: hora(), turnoAberto: turnoAberto()) {
                    grupo.addTask { await relerPainel() }
                }
                await dormir()
            }
            grupo.cancelAll()
        }
    }

    /// Uma volta do laço: conta a validade e, na hora, pergunta uma vez. Devolve `true` quando o painel deve ser relido:
    /// a resposta foi "fora da janela", que o servidor dá tanto antes de abrir quanto depois do fim.
    func volta(_ periodo: Periodo, agora instante: Date, turnoAberto: Bool) async -> Bool {
        if turnoEncerrado == turnoAberto { turnoEncerrado = !turnoAberto }
        passo()
        guard devePerguntar(periodo, instante) else { return false }
        let pedido = adiantamento
        adiantamento = nil
        await executarCarregamento(ehReleitura: estado != .carregando)
        // Cancelada no ar (o app deixou de estar ativo), a consulta não respondeu: o toque que a pediu continua valendo e
        // o minuto do painel não é gasto.
        guard !Task.isCancelled else {
            if pedido == .daPessoa { adiantamento = .daPessoa }
            pedindo = adiantamento == .daPessoa
            return false
        }
        // O toque dado com a pergunta no ar é atendido pela própria resposta se ela trouxe o código; se não, vale para a
        // volta seguinte.
        if case .mostrando = estado, adiantamento == .daPessoa { adiantamento = nil }
        pedindo = adiantamento == .daPessoa
        guard estado == .foraDaJanela, !turnoEncerrado,
              painelRelidoEm.map({ $0.duration(to: agora()) >= Self.intervaloDoPainel }) ?? true else { return false }
        painelRelidoEm = agora()
        return true
    }

    private func devePerguntar(_ periodo: Periodo, _ instante: Date) -> Bool {
        guard !emVoo else { return false }
        switch estado {
        case .carregando: return true
        case .encerrado, .jaVerificado, .indisponivel:
            adiantamento = nil
            pedindo = false
            return false
        case .mostrando, .semCodigoParaEsteCheckin, .foraDaJanela, .falhou: break
        }
        guard !turnoEncerrado else {
            adiantamento = nil
            pedindo = false
            // Vencido depois do fim: não há outro código para pedir.
            if renovando { renovando = false; estado = .foraDaJanela }
            return false
        }
        if adiantamento == .daPessoa { return true }
        guard Self.ehDiaDePerguntar(periodo, instante) else { return false }
        if adiantamento != nil { return true }
        guard let consultadoEm else { return true }
        return consultadoEm.duration(to: agora()) >= intervalo(periodo, instante)
    }

    private func intervalo(_ periodo: Periodo, _ instante: Date) -> Duration {
        switch estado {
        case .mostrando, .semCodigoParaEsteCheckin: return Self.intervaloComCodigo
        case .foraDaJanela:
            let abertura = RegraDePresenca.aberturaDoCheckin(inicioPrevisto: periodo.inicio)
            return abs(instante.timeIntervalSince(abertura)) <= Self.pertoDaAbertura ? Self.intervaloComCodigo : Self.intervaloSemCodigo
        case .carregando, .encerrado, .jaVerificado, .indisponivel, .falhou: return Self.intervaloSemCodigo
        }
    }

    /// Da véspera ao dia seguinte do turno, no fuso de Brasília e pela hora do aparelho: cobre o relógio errado nas duas
    /// pontas. Fora disso o cartão não pergunta sozinho.
    private static func ehDiaDePerguntar(_ periodo: Periodo, _ instante: Date) -> Bool {
        let calendario = MinhasVagasViewModel.calendarioSaoPaulo
        guard let vespera = calendario.date(byAdding: .day, value: -1, to: calendario.startOfDay(for: periodo.inicio)),
              let depois = calendario.date(byAdding: .day, value: 2, to: calendario.startOfDay(for: periodo.fim)) else { return true }
        return instante >= vespera && instante < depois
    }

    /// A contagem do código, um passo por volta. Vencido, outro é preciso: só adianta a próxima pergunta.
    public func passo() {
        guard case .mostrando = estado, let venceEm else { return }
        let restante = agora().duration(to: venceEm)
        segundosRestantes = max(0, Int((restante / .seconds(1)).rounded(.up)))
        if segundosRestantes == 0, !renovando {
            renovando = true
            adiantar()
        }
    }

    /// Adianta a próxima pergunta do laço, sem fazê-la.
    func adiantar() {
        if adiantamento == nil { adiantamento = .doApp }
    }

    /// "Tentar de novo": adianta a próxima pergunta. A tela não muda até a resposta.
    public func tentarDeNovo() {
        adiantamento = .daPessoa
        pedindo = true
    }

    /// Formata segundos restantes em "M:SS" (ex.: 272 segundos vira "4:32").
    nonisolated public static func formatar(segundos: Int) -> String {
        let total = max(0, segundos)
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    private static func estado(para erro: ErroDaApi) -> Estado {
        if erro.recursoDesligado { return .indisponivel }
        if erro.codigo == .checkinPendente { return .semCodigoParaEsteCheckin }
        if erro.bloqueioDoCodigo != nil { return .encerrado }
        if erro.codigo == .checkinJaConfirmado { return .jaVerificado }
        if erro.codigo == .foraDaJanela { return .foraDaJanela }
        return .falhou
    }
}
