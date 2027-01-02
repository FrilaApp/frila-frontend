import Foundation

public struct TurnoEmCache: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public let turno: Turno
    public let salvoEm: Date

    public init(id: UUID, turno: Turno, salvoEm: Date) {
        self.id = id
        self.turno = turno
        self.salvoEm = salvoEm
    }
}

/// De onde vieram os turnos: da API agora, ou do que ficou guardado da última leitura.
public enum OrigemDosTurnos: Equatable, Sendable {
    case rede
    case cache
}

public struct LeituraDeTurnos: Equatable, Sendable {
    public let turnos: [Turno]
    public let origem: OrigemDosTurnos

    public init(turnos: [Turno], origem: OrigemDosTurnos) {
        self.turnos = turnos
        self.origem = origem
    }
}

public enum TipoAcaoPendente: String, Codable, CaseIterable, Sendable {
    case checkin
    case checkout
    case avaliacao
    case publicacaoVaga
    case republicacaoVaga
    /// `cancelar_posicao` e `cancelar_vaga` entram na fila sem rede (contrato 0.2.17, RN12). O
    /// motivo vai junto; o id da posição ou da vaga fica em `alvoID`.
    case cancelamentoPosicao
    case cancelamentoVaga
}

public struct RepublicacaoVaga: Codable, Equatable, Sendable {
    public let vagaID: UUID
    public let periodo: Periodo

    public init(vagaID: UUID, periodo: Periodo) {
        self.vagaID = vagaID
        self.periodo = periodo
    }
}

public struct AcaoPendente: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public let tipo: TipoAcaoPendente
    public let turnoID: UUID?
    public let instanteDoToque: Date
    public let chave: UUID
    public let distanciaMetros: Int?
    public let resposta: Bool?
    /// Conta da sessão que criou a ação; nil nos registros legados de desenvolvimento.
    public let contaID: UUID?
    public let publicacao: PublicacaoVaga?
    public let republicacao: RepublicacaoVaga?
    /// A posição (`cancelamentoPosicao`) ou a vaga (`cancelamentoVaga`) que o cancelamento mira.
    public let alvoID: UUID?
    /// O motivo do cancelamento, já no texto que vai ao servidor (pelo menos 3 caracteres).
    public let motivo: String?
    /// Check-in e check-out: quando abre a janela em que o servidor aceita o toque. É o que permite ler uma recusa sem
    /// detalhe. `nil` nas ações guardadas antes.
    public let janelaAbreEm: Date?
    /// No check-out guardado antes de a chegada entrar: o `id` do check-in na fila de que ele depende. `nil` quando não há
    /// um só, ou nas ações guardadas antes.
    public let entradaID: UUID?

    public init(
        id: UUID = UUID(),
        tipo: TipoAcaoPendente,
        turnoID: UUID? = nil,
        contaID: UUID? = nil,
        instanteDoToque: Date,
        chave: UUID,
        distanciaMetros: Int? = nil,
        resposta: Bool? = nil,
        publicacao: PublicacaoVaga? = nil,
        republicacao: RepublicacaoVaga? = nil,
        alvoID: UUID? = nil,
        motivo: String? = nil,
        janelaAbreEm: Date? = nil,
        entradaID: UUID? = nil
    ) {
        self.id = id
        self.tipo = tipo
        self.turnoID = turnoID
        self.contaID = contaID
        self.instanteDoToque = instanteDoToque
        self.chave = chave
        self.distanciaMetros = distanciaMetros
        self.resposta = resposta
        self.publicacao = publicacao
        self.republicacao = republicacao
        self.alvoID = alvoID
        self.motivo = motivo
        self.janelaAbreEm = janelaAbreEm
        self.entradaID = entradaID
    }

    public func com(contaID: UUID) -> AcaoPendente {
        AcaoPendente(id: id, tipo: tipo, turnoID: turnoID, contaID: contaID,
                     instanteDoToque: instanteDoToque, chave: chave, distanciaMetros: distanciaMetros,
                     resposta: resposta, publicacao: publicacao, republicacao: republicacao,
                     alvoID: alvoID, motivo: motivo, janelaAbreEm: janelaAbreEm, entradaID: entradaID)
    }
}

/// O que fazer na fila depois de um toque ou de uma resposta.
public enum EfeitoNaFila: Sendable {
    /// Guarda a ação com a conta da sessão.
    case guardar(AcaoPendente)
    /// A ação foi aceita: encerra os avisos anteriores e a tira dos reenvios.
    case concluir(AcaoPendente)
    case remover(UUID)
    case recusar(AcaoPendente, CodigoErroAPI, MotivoDaRecusa?)
    /// Encerra os avisos anteriores de uma ação aceita que não estava guardada.
    case resolverRecusas(AcaoPendente)

    /// O efeito com a conta da sessão anotada. `nil` quando a ação é de outra conta.
    public func na(_ sessao: SessaoDaAcao) -> EfeitoNaFila? {
        let propria: (AcaoPendente) -> AcaoPendente? = { acao in
            guard let conta = acao.contaID else { return acao.com(contaID: sessao.contaID) }
            return conta == sessao.contaID ? acao : nil
        }
        switch self {
        case let .guardar(acao): return propria(acao).map { Self.guardar($0) }
        case let .concluir(acao): return propria(acao).map { Self.concluir($0) }
        case let .resolverRecusas(acao): return propria(acao).map { Self.resolverRecusas($0) }
        // A recusa vale para o registro como está guardado.
        case .remover, .recusar: return self
        }
    }
}

public protocol CacheLocal: Sendable {
    func salvar(sessao: SessaoUsuario) async throws
    func sessao() async throws -> SessaoUsuario?
    func salvar(turnos: [Turno], em instante: Date) async throws
    /// A época do cache: muda a cada `limpar()`. Quem vai guardar o resultado de uma leitura anota a época ANTES de
    /// ler e grava com `salvar(turnos:em:seAindaNaEpoca:)`: a resposta que chega depois de uma limpeza (a conta saiu,
    /// outra entrou) não pode repovoar o cache da conta seguinte.
    func epoca() async -> UInt64
    /// Guarda os turnos só se o cache ainda estiver na época em que a leitura começou. Devolve `false`, sem gravar
    /// nada, quando houve uma limpeza no meio. A conferência e a gravação são uma operação só.
    @discardableResult
    func salvar(turnos: [Turno], em instante: Date, seAindaNaEpoca epoca: UInt64) async throws -> Bool
    func turnosValidos(em instante: Date) async throws -> [Turno]
    func salvar(contato: Contato, doTurno turnoID: UUID) async throws
    func contato(doTurno turnoID: UUID, em instante: Date) async throws -> Contato?
    func removerContato(doTurno turnoID: UUID) async throws
    func salvar(funcoes: [Funcao]) async throws
    func funcoes() async throws -> [Funcao]
    func limpar() async throws
    func possuiDadosLocais() async -> Bool
}

public extension CacheLocal {
    func possuiDadosLocais() async -> Bool {
        if let funcoes = try? await self.funcoes(), !funcoes.isEmpty { return true }
        if let fila = self as? any FilaDeAcoes {
            if let pendentes = try? await fila.pendentes(), !pendentes.isEmpty { return true }
            if let recusadas = try? await fila.recusadas(), !recusadas.isEmpty { return true }
        }
        return false
    }
}

public protocol FilaDeAcoes: Sendable {
    func enfileirar(_ acao: AcaoPendente) async throws
    /// Aplica o efeito só se `sessao` ainda for a aberta, na mesma operação que grava. `false`: nada foi gravado.
    func aplicar(_ efeito: EfeitoNaFila, da sessao: SessaoDaAcao, lendo leitor: any LeitorDaSessao) async throws -> Bool
    func pendentes() async throws -> [AcaoPendente]
    func remover(id: UUID) async throws
    /// Guarda o aviso e tira a ação dos reenvios na mesma gravação.
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws
    /// O mesmo, guardando o motivo que veio na resposta.
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI, motivo: MotivoDaRecusa?) async throws
    func recusadas() async throws -> [AcaoRecusada]
    /// A reconciliação precisa saber da recusa mesmo depois de fechar o aviso.
    func recusadas(incluirReconhecidas: Bool) async throws -> [AcaoRecusada]
    /// Uma tentativa aceita encerra os avisos anteriores da mesma operação e conta.
    func resolverRecusas(_ acao: AcaoPendente) async throws
    /// Fecha somente o aviso; o ID continua impedido de voltar aos reenvios.
    func reconhecerRecusa(id: UUID) async throws
    func limpar() async throws
}

public extension FilaDeAcoes {
    // Dublês: a conferência e a gravação em passos separados bastam.
    func aplicar(_ efeito: EfeitoNaFila, da sessao: SessaoDaAcao, lendo leitor: any LeitorDaSessao) async throws -> Bool {
        guard leitor.sessaoDaAcao() == .aberta(sessao), let efeito = efeito.na(sessao) else { return false }
        try await aplicarSemSessao(efeito)
        return true
    }
    /// Para a tela: com leitor, vale só na sessão do toque, e sem ela nada é gravado. Sem leitor (quem injeta a própria
    /// chamada não tem credencial a conferir), vale direto.
    func aplicar(_ efeito: EfeitoNaFila, sessao: SessaoDaAcao?, leitor: (any LeitorDaSessao)?) async throws -> Bool {
        if let leitor {
            guard let sessao else { return false }
            return try await aplicar(efeito, da: sessao, lendo: leitor)
        }
        try await aplicarSemSessao(efeito)
        return true
    }
    private func aplicarSemSessao(_ efeito: EfeitoNaFila) async throws {
        switch efeito {
        case let .guardar(acao): try await enfileirar(acao)
        case let .concluir(acao):
            try await resolverRecusas(acao)
            try await remover(id: acao.id)
        case let .remover(id): try await remover(id: id)
        case let .recusar(acao, codigo, motivo): try await recusar(acao, codigo: codigo, motivo: motivo)
        case let .resolverRecusas(acao): try await resolverRecusas(acao)
        }
    }
    // Dublês que não guardam o motivo.
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI, motivo: MotivoDaRecusa?) async throws {
        try await recusar(acao, codigo: codigo)
    }
    func recusadas(incluirReconhecidas: Bool) async throws -> [AcaoRecusada] { try await recusadas() }
    // Filas sem persistência de avisos (dublês) não têm recusas a resolver.
    func resolverRecusas(_ acao: AcaoPendente) async throws {}
    func reconhecerRecusa(id: UUID) async throws { throw ErroDaApi(codigo: .respostaInvalida) }
}

/// Se o aparelho tem conexão agora. O primeiro valor é o estado atual; os seguintes, cada mudança.
public protocol MonitorDeConexao: Sendable {
    func estados() -> AsyncStream<Bool>
}

/// Por que o servidor recusou um registro de presença por fora da janela, lido da resposta na hora em que ela chega. Só
/// há motivo quando a resposta permite afirmá-lo; o resto fica sem motivo e mostra o aviso genérico.
public enum MotivoDaRecusa: String, Codable, Equatable, Sendable {
    /// Passou o limite.
    case prazo
    /// `fora_da_janela` com `antes_do_inicio` no check-out (contrato 0.2.130).
    case antesDoInicio
    /// O check-out recusado porque falta o check-in (`checkin_pendente`), com o check-in guardado recusado pelo prazo.
    case chegadaForaDoPrazo

    public init?(acao: AcaoPendente, erro: ErroDaApi) {
        guard acao.tipo == .checkin || acao.tipo == .checkout, erro.codigo == .foraDaJanela else { return nil }
        switch erro.detalhes {
        case "antes_do_inicio" where acao.tipo == .checkout:
            self = .antesDoInicio
        case nil:
            // Sem detalhe, a mesma recusa serve a um toque feito antes de a janela abrir. Com o toque já dentro dela (ou
            // depois), o que resta é ter passado do limite.
            guard let abertura = acao.janelaAbreEm, acao.instanteDoToque >= abertura else { return nil }
            self = .prazo
        default:
            return nil
        }
    }
}

/// Registro mínimo da recusa: não guarda o formulário, a localização nem os detalhes do servidor.
public struct AcaoRecusada: Codable, Equatable, Identifiable, Sendable {
    public let id: UUID
    public let tipo: TipoAcaoPendente
    public let turnoID: UUID?
    public let vagaID: UUID?
    public let estabelecimentoID: UUID?
    public let contaID: UUID?
    public let codigo: CodigoErroAPI
    /// Ausente no JSON anterior e nas recusas sem motivo conhecido: vale o aviso genérico.
    public let motivo: MotivoDaRecusa?
    /// Ausente no JSON anterior: o aviso ainda deve aparecer.
    public private(set) var avisoReconhecido: Bool?

    public init(acao: AcaoPendente, codigo: CodigoErroAPI, motivo: MotivoDaRecusa? = nil) {
        id = acao.id
        tipo = acao.tipo
        turnoID = acao.turnoID
        vagaID = acao.tipo == .cancelamentoVaga ? acao.alvoID : acao.republicacao?.vagaID
        estabelecimentoID = acao.publicacao?.estabelecimentoID
        contaID = acao.contaID
        self.codigo = codigo
        self.motivo = motivo
    }

    public func comAvisoReconhecido() -> AcaoRecusada {
        var reconhecida = self
        reconhecida.avisoReconhecido = true
        return reconhecida
    }

    public func corresponde(a acao: AcaoPendente) -> Bool {
        tipo == acao.tipo && turnoID == acao.turnoID && vagaID == (acao.tipo == .cancelamentoVaga ? acao.alvoID : acao.republicacao?.vagaID)
            && estabelecimentoID == acao.publicacao?.estabelecimentoID
            && (contaID == nil || contaID == acao.contaID)
    }
}

public extension Notification.Name {
    static let filaDeAcoesAtualizada = Notification.Name("frila.filaDeAcoesAtualizada")
}
