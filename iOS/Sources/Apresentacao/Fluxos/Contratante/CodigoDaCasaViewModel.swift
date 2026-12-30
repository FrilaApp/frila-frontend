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
    /// Quando o servidor foi perguntado pela última vez, para espaçar as perguntas fora da janela.
    private var consultadoEm: ContinuousClock.Instant?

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
        consultadoEm = agora()
        defer { emVoo = false; renovando = false }
        do {
            let codigo = try await api.gerarCodigoCheckin(turnoID: turnoID)
            venceEm = agora() + .seconds(codigo.segundosRestantes)
            segundosRestantes = codigo.segundosRestantes
            estado = .mostrando(codigo: codigo.codigo)
        } catch let erro as ErroDaApi {
            let novoEstado = Self.estado(para: erro)
            if ehReleitura && novoEstado == .falhou {
                // Na releitura periódica em segundo plano, erro de rede/transitório mantém o estado da tela intacto.
                return
            }
            venceEm = nil
            estado = novoEstado
            if novoEstado == .jaVerificado {
                aoConfirmar?()
            }
        } catch {
            if ehReleitura {
                // Erro genérico/transporte na releitura em segundo plano não altera o estado da tela.
                return
            }
            venceEm = nil
            estado = .falhou
        }
    }

    /// Releitura periódica (5 s) com o código em exibição ou com o aviso "sem código para este check-in" na tela:
    /// detecta a confirmação do profissional (`checkin_ja_confirmado`) e o código novo de um segundo toque perto.
    public func verificarConfirmacao() async {
        guard !Task.isCancelled, !emVoo else { return }
        switch estado {
        case .mostrando, .semCodigoParaEsteCheckin: break
        default: return
        }
        await executarCarregamento(ehReleitura: true)
    }

    /// Fora da janela, o intervalo entre as perguntas ao servidor, e a distância da abertura, por este aparelho, em que se
    /// pergunta a cada ciclo.
    static let intervaloForaDaJanela: Duration = .seconds(60)
    static let pertoDaAbertura: TimeInterval = 5 * 60

    /// Um ciclo da releitura, com o cartão na tela: no máximo uma pergunta ao servidor. Com o código ou o aviso de chegada,
    /// é a confirmação. Fora da janela, quem decide é o relógio do servidor, e o deste aparelho pode estar errado: a
    /// pergunta se repete uma vez por minuto no dia do turno, a cada ciclo perto da abertura, e sem espera ao voltar ao app.
    public func reler(_ periodo: Periodo, agora instante: Date, voltandoAoApp: Bool = false) async {
        guard estado == .foraDaJanela else {
            await verificarConfirmacao()
            return
        }
        guard !Task.isCancelled, !emVoo, Self.ehDiaDoTurno(periodo, instante) else { return }
        let abertura = RegraDePresenca.aberturaDoCheckin(inicioPrevisto: periodo.inicio)
        let perto = abs(instante.timeIntervalSince(abertura)) <= Self.pertoDaAbertura
        if !voltandoAoApp, !perto, let consultadoEm, consultadoEm.duration(to: agora()) < Self.intervaloForaDaJanela { return }
        await executarCarregamento(ehReleitura: true)
    }

    /// Do dia em que o check-in abre ao dia em que o turno termina, no fuso de Brasília.
    private static func ehDiaDoTurno(_ periodo: Periodo, _ instante: Date) -> Bool {
        let calendario = MinhasVagasViewModel.calendarioSaoPaulo
        let primeiro = calendario.startOfDay(for: RegraDePresenca.aberturaDoCheckin(inicioPrevisto: periodo.inicio))
        let dia = calendario.startOfDay(for: instante)
        return dia >= primeiro && dia <= calendario.startOfDay(for: periodo.fim)
    }

    /// Um passo da contagem (chamado a cada segundo): recalcula o tempo restante e, no zero, solicita renovação ao servidor.
    public func passo() async {
        guard case .mostrando = estado, let venceEm else { return }
        let restante = agora().duration(to: venceEm)
        segundosRestantes = max(0, Int((restante / .seconds(1)).rounded(.up)))
        if segundosRestantes == 0, !renovando {
            renovando = true
            await carregar()
        }
    }

    public func tentarDeNovo() async {
        estado = .carregando
        await carregar()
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
