import FrilaDominio
import Foundation
import Observation

/// Por que a pessoa não pôde entrar na vaga.
public enum MotivoInelegivel: Hashable, Sendable {
    /// Já há turno dela no mesmo horário. O servidor não diz qual, e o app não tenta adivinhar: `meus_turnos`
    /// também traz turnos de posições canceladas e o `Turno` não tem estado.
    case turnoSobreposto
    case funcaoIncompativel
    case outro(detalhes: String?)
}

/// O que a candidatura deu. Tudo vem do código do erro e dos `details`, nunca do texto da mensagem.
public enum ResultadoDaCandidatura: Equatable, Sendable {
    case confirmada(turnoID: UUID?)
    /// Vaga de seleção (contrato 0.2.24): a candidatura foi enviada e espera a escolha da casa. Não
    /// há posição nem turno; o id é o que `retirar_candidatura` pede.
    case pendente(candidaturaID: UUID)
    /// `409 posicao_ja_preenchida`: alguém chegou antes (RN19). É resultado normal, não erro.
    case vagaPreenchida
    /// `409 vaga_encerrada`: a vaga foi cancelada, encerrada ou o início já passou.
    case vagaEncerrada
    case inelegivel(MotivoInelegivel)
    /// `422 inelegivel/perfil_suspenso` no `candidatar`.
    case contaSuspensa
    /// `404 nao_encontrado`: a vaga não existe mais ou não está visível.
    case naoEncontrada
    case falha(ErroDaApi)
    /// Outra candidatura já está sendo enviada pelo roteador (#239).
    case outraEmAndamento

    /// Confirmada ou pendente: a pessoa a encontra em Meus turnos ou em Candidaturas.
    var apareceNasListas: Bool {
        switch self {
        case .confirmada, .pendente: true
        default: false
        }
    }

    /// Só recusas recuperáveis ficam no detalhe. Todo resultado definitivo precisa de uma tela
    /// própria, mesmo que a pessoa tenha saído do detalhe enquanto a chamada terminava.
    var abreTelaPropria: Bool {
        switch self {
        case .naoEncontrada, .falha, .outraEmAndamento: false
        default: true
        }
    }
}

/// Hashable à mão para a rota de navegação: `ErroDaApi` é só Equatable no domínio.
extension ResultadoDaCandidatura: Hashable {
    public func hash(into hasher: inout Hasher) {
        switch self {
        case let .confirmada(turnoID): hasher.combine(0); hasher.combine(turnoID)
        case .vagaPreenchida: hasher.combine(1)
        case .vagaEncerrada: hasher.combine(2)
        case let .inelegivel(motivo): hasher.combine(3); hasher.combine(motivo)
        case .contaSuspensa: hasher.combine(4)
        case .naoEncontrada: hasher.combine(5)
        case let .falha(erro): hasher.combine(6); hasher.combine(erro.codigo); hasher.combine(erro.codigoOriginal); hasher.combine(erro.detalhes)
        case .outraEmAndamento: hasher.combine(7)
        case let .pendente(candidaturaID): hasher.combine(8); hasher.combine(candidaturaID)
        }
    }
}

public enum EstadoDaCandidatura: Equatable, Sendable {
    case ocioso
    case enviando
    case concluida(ResultadoDaCandidatura)
}

/// Candidatar-me (#105). Um toque por vez: enquanto uma chamada está em voo, outro toque não faz nada,
/// e o botão fica desabilitado. Não entra na fila de sessão do cliente: um 409 não encerra sessão.
@MainActor @Observable
public final class CandidaturaViewModel {
    /// A vaga como a tela a conhece; depois de confirmar, relida, para trazer o que só sai com a confirmação.
    public private(set) var vaga: Vaga
    /// `false` quando a releitura depois de confirmar falhou: o resultado não mostra o que pode estar escondido.
    public private(set) var dadosDaConfirmacaoLidos = true
    public private(set) var estado: EstadoDaCandidatura = .ocioso
    /// A candidatura pendente da conta nesta vaga de seleção. `Vaga` não diz se quem chama já se
    /// candidatou (lacuna do contrato): o view model cruza com `minhas_candidaturas` pelo id da vaga.
    public private(set) var candidaturaPendente: UUID?
    /// O turno confirmado da conta nesta vaga, que pode seguir na lista com outra posição aberta: no lugar de
    /// candidatar-se, a pessoa vai ao turno.
    public private(set) var turnoConfirmado: UUID?
    /// A conferência da candidatura pendente está em voo: até ela voltar, o botão espera.
    public private(set) var conferindo = false
    private let enviar: @Sendable (UUID) async throws -> ResultadoCandidatura
    /// Diz a sessão de quem toca. `nil` só quando quem monta a tela injeta a própria chamada.
    private let leitor: (any LeitorDaSessao)?
    private let minhasPendentes: (@Sendable () async throws -> [Candidatura])?
    private let meusTurnos: (@Sendable () async throws -> [Turno])?
    private let relerVaga: (@Sendable (UUID) async throws -> Vaga)?
    private let telemetria: RegistradorDeTelemetria?
    private var jaEmitiuEnvio = false

    public convenience init(vaga: Vaga, api: any ApiCliente, telemetria: RegistradorDeTelemetria? = nil) {
        self.init(
            vaga: vaga,
            candidatar: { try await api.candidatar(vagaID: $0) },
            minhasPendentes: { try await api.minhasCandidaturas(estado: .pendente) },
            meusTurnos: { try await api.meusTurnos() },
            relerVaga: { id in
                try await CacheDeLeituras.compartilhado.detalheDepoisDeMudar(id: id) { try await api.detalheDaVaga(id: id) }
            },
            telemetria: telemetria ?? RegistradorDeTelemetria(api: api),
            leitor: api
        )
    }

    public init(
        vaga: Vaga,
        candidatar: @escaping @Sendable (UUID) async throws -> ResultadoCandidatura,
        minhasPendentes: (@Sendable () async throws -> [Candidatura])? = nil,
        meusTurnos: (@Sendable () async throws -> [Turno])? = nil,
        relerVaga: (@Sendable (UUID) async throws -> Vaga)? = nil,
        telemetria: RegistradorDeTelemetria? = nil,
        leitor: (any LeitorDaSessao)? = nil
    ) {
        self.leitor = leitor
        self.vaga = vaga
        self.enviar = candidatar
        self.minhasPendentes = minhasPendentes
        self.meusTurnos = meusTurnos
        self.relerVaga = relerVaga
        self.telemetria = telemetria
    }

    public var enviando: Bool { estado == .enviando }

    /// Na vaga de urgência não segura o botão: é só para quem já está confirmado não ver "Aceitar turno" de novo.
    public func conferirTurno() async {
        guard let meusTurnos, turnoConfirmado == nil else { return }
        let turnos = try? await PrazoDaAbertura.esperar(PrazoDaAbertura.padrao) { try await meusTurnos() }
        guard estado == .ocioso else { return }
        turnoConfirmado = turnos?.first { $0.vaga.id == vaga.id && !$0.cancelado }?.id
    }

    /// Só a vaga de seleção tem candidatura pendente. Se a leitura falha, o botão volta: candidatar-se
    /// de novo devolve a mesma candidatura pendente, sem criar outra (contrato 0.2.24).
    public func conferirCandidatura() async {
        guard vaga.modo == .selecao, let minhasPendentes, !conferindo else { return await conferirTurno() }
        conferindo = true
        defer { conferindo = false }
        await conferirTurno()
        guard turnoConfirmado == nil else { return }
        guard let pendentes = try? await minhasPendentes() else { return }
        // Uma candidatura enviada ou retirada enquanto a leitura estava em voo vale mais do que ela.
        guard estado == .ocioso, !retirouAgora else { return }
        candidaturaPendente = pendentes.first { $0.vaga.id == vaga.id }?.id
    }

    /// A pessoa retirou a candidatura pendente: o detalhe volta a oferecer Candidatar-me.
    public func candidaturaRetirada() {
        guard !enviando else { return }
        candidaturaPendente = nil
        retirouAgora = true
        jaEmitiuEnvio = false
        estado = .ocioso
    }

    /// A retirada aconteceu nesta tela: a leitura que saiu antes dela não traz a candidatura de volta.
    private var retirouAgora = false

    public func candidatar() async {
        // A troca para `enviando` acontece no MainActor antes do primeiro await: um segundo toque que
        // chegue enquanto a chamada está em voo já vê `enviando` e para aqui.
        guard !enviando else { return }
        estado = .enviando
        let resultado: ResultadoDaCandidatura
        do {
            let resposta = try await SessaoDaAcao.$esperada.withValue(leitor?.sessaoDaAcao().sessao) { try await enviar(vaga.id) }
            if (resposta.estado == .confirmada || resposta.estado == .pendente), !jaEmitiuEnvio {
                jaEmitiuEnvio = true
                await telemetria?.registrar(.candidaturaEnviada, vagaID: vaga.id)
            }
            resultado = Self.resultado(resposta)
        } catch let erro as ErroDaApi {
            resultado = Self.mapear(erro)
        } catch {
            resultado = .falha(ErroDaApi(codigo: .desconhecido, codigoOriginal: String(reflecting: type(of: error))))
        }
        if case let .pendente(candidaturaID) = resultado {
            candidaturaPendente = candidaturaID
            retirouAgora = false
        }
        if case .confirmada = resultado { await relerDepoisDeConfirmar() }
        estado = .concluida(resultado)
    }

    /// O endereço e quem recebe podem chegar escondidos antes da confirmação: relê antes de mostrar o resultado.
    private func relerDepoisDeConfirmar() async {
        guard let relerVaga else { return }
        let id = vaga.id
        if let atual = try? await PrazoDaAbertura.esperar(PrazoDaAbertura.padrao, { try await relerVaga(id) }) {
            vaga = atual
        } else {
            dadosDaConfirmacaoLidos = false
        }
    }

    /// Depois de um resultado que fica no detalhe (não encontrada, falha ou outra em andamento), deixa tentar de novo.
    public func recomecar() {
        guard !enviando else { return }
        estado = .ocioso
    }

    /// Chamado pelo roteador quando um toque é ignorado porque outra candidatura já está em voo (#239).
    public func indicarOutroEnvioEmAndamento() {
        guard !enviando else { return }
        estado = .concluida(.outraEmAndamento)
    }

    static func resultado(_ resposta: ResultadoCandidatura) -> ResultadoDaCandidatura {
        switch resposta.estado {
        case .confirmada:
            .confirmada(turnoID: resposta.turnoID)
        case .pendente:
            .pendente(candidaturaID: resposta.candidaturaID)
        }
    }

    static func mapear(_ erro: ErroDaApi) -> ResultadoDaCandidatura {
        switch (erro.codigo, erro.detalhes) {
        case (.posicaoJaPreenchida, _): return .vagaPreenchida
        case (.vagaEncerrada, _): return .vagaEncerrada
        case (.inelegivel, "turno_sobreposto"): return .inelegivel(.turnoSobreposto)
        case (.inelegivel, "perfil_suspenso"): return .contaSuspensa
        case (.inelegivel, "funcao_incompativel"): return .inelegivel(.funcaoIncompativel)
        case let (.inelegivel, detalhes): return .inelegivel(.outro(detalhes: detalhes))
        case (.naoEncontrado, _): return .naoEncontrada
        default: return .falha(erro)
        }
    }
}
