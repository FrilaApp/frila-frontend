import Foundation
import FrilaDominio
import OSLog
import SwiftData

@Model
public final class TurnoPersistido {
    @Attribute(.unique) public var id: UUID
    public var conteudo: Data
    public var fim: Date
    public var contatoVisivelAte: Date?
    public var salvoEm: Date

    public init(id: UUID, conteudo: Data, fim: Date, contatoVisivelAte: Date?, salvoEm: Date) {
        self.id = id
        self.conteudo = conteudo
        self.fim = fim
        self.contatoVisivelAte = contatoVisivelAte
        self.salvoEm = salvoEm
    }
}

@Model
public final class FuncaoPersistida {
    @Attribute(.unique) public var id: UUID
    public var conteudo: Data
    public init(id: UUID, conteudo: Data) { self.id = id; self.conteudo = conteudo }
}

@Model
public final class SessaoPersistida {
    @Attribute(.unique) public var chave: String
    public var conteudo: Data

    public init(conteudo: Data) {
        chave = "sessao-atual"
        self.conteudo = conteudo
    }
}

@Model
public final class AcaoPendentePersistida {
    @Attribute(.unique) public var id: UUID
    public var tipo: String
    public var conteudo: Data
    public var instanteDoToque: Date

    public init(id: UUID, tipo: String, conteudo: Data, instanteDoToque: Date) {
        self.id = id
        self.tipo = tipo
        self.conteudo = conteudo
        self.instanteDoToque = instanteDoToque
    }
}

@Model
public final class AcaoRecusadaPersistida {
    @Attribute(.unique) public var id: UUID
    public var conteudo: Data

    public init(id: UUID, conteudo: Data) { self.id = id; self.conteudo = conteudo }
}

@Model
public final class ContatoDoTurnoPersistido {
    @Attribute(.unique) public var turnoID: UUID
    public var conteudo: Data

    public init(turnoID: UUID, conteudo: Data) { self.turnoID = turnoID; self.conteudo = conteudo }
}

@Model
public final class EventoDeTelemetriaPersistido {
    @Attribute(.unique) public var id: UUID
    public var conteudo: Data
    public var guardadoEm: Date

    public init(id: UUID, conteudo: Data, guardadoEm: Date) {
        self.id = id
        self.conteudo = conteudo
        self.guardadoEm = guardadoEm
    }
}

/// Os modelos que guardam um valor do domínio como JSON em `conteudo`.
protocol RegistroComConteudo: PersistentModel {
    var conteudo: Data { get }
}

extension TurnoPersistido: RegistroComConteudo {}
extension FuncaoPersistida: RegistroComConteudo {}
extension SessaoPersistida: RegistroComConteudo {}
extension AcaoPendentePersistida: RegistroComConteudo {}
extension AcaoRecusadaPersistida: RegistroComConteudo {}
extension ContatoDoTurnoPersistido: RegistroComConteudo {}
extension EventoDeTelemetriaPersistido: RegistroComConteudo {}

public enum EsquemaFrilaV1: VersionedSchema {
    public static var versionIdentifier: Schema.Version { Schema.Version(1, 0, 0) }
    public static var models: [any PersistentModel.Type] {
        [TurnoPersistido.self, FuncaoPersistida.self, SessaoPersistida.self, AcaoPendentePersistida.self]
    }
}

public enum EsquemaFrilaV2: VersionedSchema {
    public static var versionIdentifier: Schema.Version { Schema.Version(2, 0, 0) }
    public static var models: [any PersistentModel.Type] {
        EsquemaFrilaV1.models + [AcaoRecusadaPersistida.self]
    }
}

public enum MigracaoFrila: SchemaMigrationPlan {
    public static var schemas: [any VersionedSchema.Type] { [EsquemaFrilaV1.self, EsquemaFrilaV2.self, EsquemaFrilaV3.self, EsquemaFrilaV4.self] }
    public static var stages: [MigrationStage] {
        [.lightweight(fromVersion: EsquemaFrilaV1.self, toVersion: EsquemaFrilaV2.self),
         .lightweight(fromVersion: EsquemaFrilaV2.self, toVersion: EsquemaFrilaV3.self),
         .lightweight(fromVersion: EsquemaFrilaV3.self, toVersion: EsquemaFrilaV4.self)]
    }
}

public enum EsquemaFrilaV3: VersionedSchema {
    public static var versionIdentifier: Schema.Version { Schema.Version(3, 0, 0) }
    public static var models: [any PersistentModel.Type] {
        EsquemaFrilaV2.models + [ContatoDoTurnoPersistido.self]
    }
}

public enum EsquemaFrilaV4: VersionedSchema {
    public static var versionIdentifier: Schema.Version { Schema.Version(4, 0, 0) }
    public static var models: [any PersistentModel.Type] {
        EsquemaFrilaV3.models + [EventoDeTelemetriaPersistido.self]
    }
}

public enum PersistenciaFrila {
    public static func criarContainer(emMemoria: Bool = false) throws -> ModelContainer {
        let esquema = Schema(versionedSchema: EsquemaFrilaV4.self)
        let configuracao: ModelConfiguration
        if emMemoria {
            configuracao = ModelConfiguration(schema: esquema, isStoredInMemoryOnly: true)
        } else {
            let suporte = try FileManager.default.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            let diretorio = suporte.appending(path: "Frila", directoryHint: .isDirectory)
            try FileManager.default.createDirectory(at: diretorio, withIntermediateDirectories: true)
            var valores = URLResourceValues()
            valores.isExcludedFromBackup = true
            var diretorioMutavel = diretorio
            try diretorioMutavel.setResourceValues(valores)
            try FileManager.default.setAttributes(
                [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
                ofItemAtPath: diretorio.path(percentEncoded: false)
            )
            configuracao = ModelConfiguration("Frila", schema: esquema, url: diretorio.appending(path: "Frila.store"))
        }
        return try ModelContainer(for: esquema, migrationPlan: MigracaoFrila.self, configurations: [configuracao])
    }
}

@ModelActor
public actor ArmazenamentoSwiftData: CacheLocal, FilaDeAcoes, FilaDeTelemetria {
    private var reenviandoTelemetria = false
    /// Muda a cada `limpar()`. Fica só na memória: uma resposta em voo não atravessa o fim do processo.
    private var epocaAtual: UInt64 = 0
    #if DEBUG
    /// Só para teste: a gravação falha, como o banco falharia.
    private var falhaAoGravar: (any Error)?
    func falharAoGravar(_ erro: (any Error)?) { falhaAoGravar = erro }
    #endif

    /// O que repor nos registros já carregados se a gravação em andamento falhar.
    private var reposicoes: [() -> Void] = []

    /// O caminho das gravações: muda e grava. Se falhar, desfaz o que ficou no contexto e devolve a falha.
    private func gravando(_ mudanca: () throws -> Void) throws {
        reposicoes = []
        defer { reposicoes = [] }
        do {
            try mudanca()
            #if DEBUG
            if let falhaAoGravar { throw falhaAoGravar }
            #endif
            try modelContext.save()
        } catch {
            modelContext.rollback()
            // O registro já carregado pode conservar o valor mudado depois do desfazer.
            // Da última mudança para a primeira: o mesmo registro pode ter mudado mais de uma vez.
            reposicoes.reversed().forEach { $0() }
            throw error
        }
    }

    /// Muda um campo de um registro já guardado, lembrando o valor de antes.
    private func mudar<Registro: AnyObject, Valor>(
        _ registro: Registro, _ campo: ReferenceWritableKeyPath<Registro, Valor>, para novo: Valor
    ) {
        let anterior = registro[keyPath: campo]
        reposicoes.append { registro[keyPath: campo] = anterior }
        registro[keyPath: campo] = novo
    }

    private func apagar<Modelo: PersistentModel>(_ descritor: FetchDescriptor<Modelo>) throws {
        try modelContext.fetch(descritor).forEach(modelContext.delete)
    }

    // MARK: Limpeza que não terminou

    /// Num banco só em memória nada sobrevive ao processo, e a marca fica no ator.
    private var devidaNaMemoria = false

    /// Há uma limpeza por concluir. A marca fica fora do banco, para valer mesmo que ele não grave e depois de o app
    /// reabrir, e é só um verdadeiro ou falso.
    private var limpezaDevida: Bool {
        get { chaveDaLimpeza.map { UserDefaults.standard.bool(forKey: $0) } ?? devidaNaMemoria }
        set {
            guard let chaveDaLimpeza else {
                devidaNaMemoria = newValue
                return
            }
            UserDefaults.standard.set(newValue, forKey: chaveDaLimpeza)
        }
    }

    private var chaveDaLimpeza: String? {
        guard let banco = modelContainer.configurations.first, !banco.isStoredInMemoryOnly else { return nil }
        return "frila.limpezaDevida.\(banco.url.lastPathComponent)"
    }

    /// A limpeza que não terminou é concluída antes do próximo uso. Quem grava chama esta: sem ela, nada entra.
    private func concluirLimpeza() throws {
        guard limpezaDevida else { return }
        try gravando {
            try apagar(FetchDescriptor<TurnoPersistido>())
            try apagar(FetchDescriptor<FuncaoPersistida>())
            try apagar(FetchDescriptor<SessaoPersistida>())
            try apagar(FetchDescriptor<AcaoPendentePersistida>())
            try apagar(FetchDescriptor<AcaoRecusadaPersistida>())
            try apagar(FetchDescriptor<ContatoDoTurnoPersistido>())
            try apagar(FetchDescriptor<EventoDeTelemetriaPersistido>())
        }
        limpezaDevida = false
    }

    /// Quem lê chama esta: enquanto a limpeza não der, é como não haver dados.
    @discardableResult
    private func limpezaEmDia() -> Bool {
        do {
            try concluirLimpeza()
            return true
        } catch {
            Self.log.error("[cache] limpeza por concluir tipo=\(String(reflecting: type(of: error)), privacy: .public)")
            return false
        }
    }

    public func salvar(sessao: SessaoUsuario) throws {
        try concluirLimpeza()
        let dados = try JSONEncoder().encode(sessao)
        let chave = "sessao-atual"
        let descritor = FetchDescriptor<SessaoPersistida>(predicate: #Predicate { $0.chave == chave })
        try gravando {
            if let existente = try modelContext.fetch(descritor).first {
                mudar(existente, \.conteudo, para: dados)
            } else {
                modelContext.insert(SessaoPersistida(conteudo: dados))
            }
        }
    }

    public func sessao() throws -> SessaoUsuario? {
        guard limpezaEmDia() else { return nil }
        guard let registro = try modelContext.fetch(FetchDescriptor<SessaoPersistida>()).first else { return nil }
        let sessoes: [SessaoUsuario] = try legiveis([registro], JSONDecoder(), origem: "sessao")
        return sessoes.first
    }

    public func salvar(turnos: [Turno], em instante: Date) throws {
        try concluirLimpeza()
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        try gravando {
            for lido in turnos {
                // O contato não é guardado no aparelho (contato fora do app): o turno entra sem ele.
                let turno = lido.com(contato: nil)
                let id = turno.id
                let descritor = FetchDescriptor<TurnoPersistido>(predicate: #Predicate { $0.id == id })
                if let existente = try modelContext.fetch(descritor).first {
                    mudar(existente, \.conteudo, para: try encoder.encode(turno))
                    mudar(existente, \.fim, para: turno.vaga.periodo.fim)
                    mudar(existente, \.contatoVisivelAte, para: turno.contatoVisivelAte)
                    mudar(existente, \.salvoEm, para: instante)
                } else {
                    modelContext.insert(TurnoPersistido(
                        id: turno.id,
                        conteudo: try encoder.encode(turno),
                        fim: turno.vaga.periodo.fim,
                        contatoVisivelAte: turno.contatoVisivelAte,
                        salvoEm: instante
                    ))
                }
            }
        }
    }

    public func epoca() -> UInt64 {
        epocaAtual
    }

    /// Dentro do ator, a conferência da época e a gravação não se intercalam com o `limpar()`.
    @discardableResult
    public func salvar(turnos: [Turno], em instante: Date, seAindaNaEpoca epoca: UInt64) throws -> Bool {
        guard epoca == epocaAtual else {
            Self.log.info("[cache] turnos de uma leitura anterior à limpeza descartados")
            return false
        }
        try salvar(turnos: turnos, em: instante)
        return true
    }

    public func turnosValidos(em instante: Date) throws -> [Turno] {
        guard limpezaEmDia() else { return [] }
        let limite = instante.addingTimeInterval(-24 * 60 * 60)
        let todos = try modelContext.fetch(FetchDescriptor<TurnoPersistido>())
        let vencidos = todos.filter { $0.fim <= limite }
        // Contatos guardados por versões anteriores saem do aparelho na primeira leitura: o app não os lê mais.
        let contatosGuardados = try modelContext.fetch(FetchDescriptor<ContatoDoTurnoPersistido>())

        if !vencidos.isEmpty || !contatosGuardados.isEmpty {
            try gravando {
                vencidos.forEach(modelContext.delete)
                contatosGuardados.forEach(modelContext.delete)
            }
        }

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let turnos: [Turno] = try legiveis(todos.filter { $0.fim > limite }, decoder, origem: "turnos")
        return turnos.map { $0.com(contato: nil) }
    }

    public func salvar(contato: Contato, doTurno turnoID: UUID) throws {
        try concluirLimpeza()
        // Conserva também as frações de segundo do prazo recebido do servidor.
        let dados = try JSONEncoder().encode(contato)
        let descritor = FetchDescriptor<ContatoDoTurnoPersistido>(predicate: #Predicate { $0.turnoID == turnoID })
        try gravando {
            if let existente = try modelContext.fetch(descritor).first {
                mudar(existente, \.conteudo, para: dados)
            } else {
                modelContext.insert(ContatoDoTurnoPersistido(turnoID: turnoID, conteudo: dados))
            }
        }
    }

    public func contato(doTurno turnoID: UUID, em instante: Date) throws -> Contato? {
        guard limpezaEmDia() else { return nil }
        let descritor = FetchDescriptor<ContatoDoTurnoPersistido>(predicate: #Predicate { $0.turnoID == turnoID })
        guard let registro = try modelContext.fetch(descritor).first else { return nil }
        let contatos: [Contato] = try legiveis([registro], JSONDecoder(), origem: "contato")
        guard let contato = contatos.first else { return nil }
        guard contato.estaVisivel(em: instante) else {
            try gravando { modelContext.delete(registro) }
            return nil
        }
        return contato
    }

    public func removerContato(doTurno turnoID: UUID) throws {
        try concluirLimpeza()
        try gravando { try apagar(FetchDescriptor<ContatoDoTurnoPersistido>(predicate: #Predicate { $0.turnoID == turnoID })) }
    }

    public func salvar(funcoes: [Funcao]) throws {
        try concluirLimpeza()
        let encoder = JSONEncoder()
        try gravando {
            for funcao in funcoes {
                let id = funcao.id
                let descritor = FetchDescriptor<FuncaoPersistida>(predicate: #Predicate { $0.id == id })
                if let existente = try modelContext.fetch(descritor).first {
                    mudar(existente, \.conteudo, para: try encoder.encode(funcao))
                } else {
                    modelContext.insert(FuncaoPersistida(id: id, conteudo: try encoder.encode(funcao)))
                }
            }
        }
    }

    public func funcoes() throws -> [Funcao] {
        guard limpezaEmDia() else { return [] }
        return try legiveis(try modelContext.fetch(FetchDescriptor<FuncaoPersistida>()), JSONDecoder(), origem: "funcoes")
    }

    /// A conferência da sessão e a gravação são uma operação só do ator.
    public func aplicar(_ efeito: EfeitoNaFila, da sessao: SessaoDaAcao, lendo leitor: any LeitorDaSessao) async throws -> Bool {
        guard leitor.sessaoDaAcao() == .aberta(sessao), let efeito = efeito.na(sessao) else { return false }
        try efetivar(efeito)
        return true
    }

    /// Síncrono, para as chamadas serem as do próprio ator, sem suspensão.
    private func efetivar(_ efeito: EfeitoNaFila) throws {
        switch efeito {
        case let .guardar(acao): try enfileirar(acao)
        case let .concluir(acao):
            try resolver(acao)
            try remover(id: acao.id)
        case let .remover(id): try remover(id: id)
        case let .recusar(acao, codigo, motivo): try recusar(acao, codigo: codigo, motivo: motivo)
        case let .resolverRecusas(acao): try resolver(acao)
        }
    }

    public func enfileirar(_ acao: AcaoPendente) throws {
        try concluirLimpeza()
        let idRecusado = acao.id
        // Um aviso já gravado é terminal para este envio, mesmo se uma tela antiga guardar a ação.
        if try modelContext.fetch(FetchDescriptor<AcaoRecusadaPersistida>(predicate: #Predicate { $0.id == idRecusado })).first != nil { return }
        // Só uma nova gravação recebe a identidade da sessão. A leitura/migração não atribui
        // ações legadas à conta que entrou; reenfileirar o mesmo ID conserva o autor original, e o que estava sem autor
        // recebe o de quem o guarda de novo, quando a ação o traz.
        let anterior = try pendentes().first { $0.id == acao.id }
        let autor: UUID?
        if let anterior { autor = anterior.contaID ?? acao.contaID }
        else { autor = try acao.contaID ?? sessao()?.usuarioID }
        let acao = autor.map { acao.com(contaID: $0) } ?? acao
        // A fila também protege dois modelos da mesma tela: mantém a primeira resposta por autor/turno.
        if acao.tipo == .avaliacao, let contaID = acao.contaID,
           try pendentes().contains(where: { $0.tipo == .avaliacao && $0.contaID == contaID && $0.turnoID == acao.turnoID }) {
            return
        }
        // Um cancelamento do mesmo alvo e autor já esperando basta: vale o primeiro, como no servidor.
        if acao.tipo == .cancelamentoPosicao || acao.tipo == .cancelamentoVaga, let contaID = acao.contaID, let alvoID = acao.alvoID,
           try pendentes().contains(where: { $0.id != acao.id && $0.tipo == acao.tipo && $0.contaID == contaID && $0.alvoID == alvoID }) {
            return
        }
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        let id = acao.id
        let descritor = FetchDescriptor<AcaoPendentePersistida>(predicate: #Predicate { $0.id == id })
        let conteudo = try encoder.encode(acao)
        try gravando {
            if let existente = try modelContext.fetch(descritor).first {
                mudar(existente, \.tipo, para: acao.tipo.rawValue)
                mudar(existente, \.conteudo, para: conteudo)
                mudar(existente, \.instanteDoToque, para: acao.instanteDoToque)
            } else {
                modelContext.insert(AcaoPendentePersistida(
                    id: acao.id,
                    tipo: acao.tipo.rawValue,
                    conteudo: conteudo,
                    instanteDoToque: acao.instanteDoToque
                ))
            }
        }
    }

    public func pendentes() throws -> [AcaoPendente] {
        guard limpezaEmDia() else { return [] }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let descritor = FetchDescriptor<AcaoPendentePersistida>(sortBy: [SortDescriptor(\.instanteDoToque)])
        return try legiveis(try modelContext.fetch(descritor), decoder, origem: "fila")
    }

    public func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) throws {
        try recusar(acao, codigo: codigo, motivo: nil)
    }

    public func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI, motivo: MotivoDaRecusa?) throws {
        try concluirLimpeza()
        let id = acao.id
        // Se a sessão foi encerrada durante o envio, a limpeza já retirou a ação: não recria o aviso.
        guard try modelContext.fetch(FetchDescriptor<AcaoPendentePersistida>(predicate: #Predicate { $0.id == id })).first != nil else { return }
        try gravando {
            let registro = AcaoRecusada(acao: acao, codigo: codigo, motivo: motivo)
            modelContext.insert(AcaoRecusadaPersistida(id: id, conteudo: try JSONEncoder().encode(registro)))
            try apagar(FetchDescriptor<AcaoPendentePersistida>(predicate: #Predicate { $0.id == id }))
        }
        NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
    }

    public func recusadas() throws -> [AcaoRecusada] {
        try lerRecusas().filter { $0.avisoReconhecido != true }
    }

    public func recusadas(incluirReconhecidas: Bool) async throws -> [AcaoRecusada] {
        let todas = try lerRecusas()
        return incluirReconhecidas ? todas : todas.filter { $0.avisoReconhecido != true }
    }

    private func lerRecusas() throws -> [AcaoRecusada] {
        guard limpezaEmDia() else { return [] }
        return try legiveis(try modelContext.fetch(FetchDescriptor<AcaoRecusadaPersistida>()), JSONDecoder(), origem: "recusadas")
    }

    public func reconhecerRecusa(id: UUID) async throws {
        try concluirLimpeza()
        let registros = try modelContext.fetch(FetchDescriptor<AcaoRecusadaPersistida>(predicate: #Predicate { $0.id == id }))
        try reconhecer(registros)
    }

    private func reconhecer(_ registros: [AcaoRecusadaPersistida]) throws {
        guard !registros.isEmpty else { return }
        try gravando {
            for registro in registros {
                let recusa = try JSONDecoder().decode(AcaoRecusada.self, from: registro.conteudo)
                mudar(registro, \.conteudo, para: try JSONEncoder().encode(recusa.comAvisoReconhecido()))
            }
        }
        NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
    }

    public func resolverRecusas(_ acao: AcaoPendente) async throws {
        try resolver(acao)
    }

    private func resolver(_ acao: AcaoPendente) throws {
        try concluirLimpeza()
        let autor = try acao.contaID ?? sessao()?.usuarioID
        let aceita = autor.map { acao.com(contaID: $0) } ?? acao
        let decoder = JSONDecoder()
        let registros = try modelContext.fetch(FetchDescriptor<AcaoRecusadaPersistida>())
        // Registro ilegível não bloqueia o aceite: `lerRecusas` o apaga na próxima leitura.
        let resolvidas = registros.filter { (try? decoder.decode(AcaoRecusada.self, from: $0.conteudo))?.corresponde(a: aceita) == true }
        try reconhecer(resolvidas)
    }

    public func remover(id: UUID) throws {
        try concluirLimpeza()
        try gravando { try apagar(FetchDescriptor<AcaoPendentePersistida>(predicate: #Predicate { $0.id == id })) }
    }

    public func guardar(_ registro: RegistroDeEvento, em instante: Date, limite: Int) throws {
        try concluirLimpeza()
        // O dono é a conta da sessão local; sem ela o evento não é guardado (não há a quem atribuir).
        guard let contaID = try sessao()?.usuarioID else { return }
        let pendente = EventoDeTelemetriaPendente(contaID: contaID, registro: registro, guardadoEm: instante)
        let conteudo = try JSONEncoder().encode(pendente)
        try gravando {
            modelContext.insert(EventoDeTelemetriaPersistido(id: pendente.id, conteudo: conteudo, guardadoEm: instante))
            let todos = try modelContext.fetch(FetchDescriptor<EventoDeTelemetriaPersistido>(sortBy: [SortDescriptor(\.guardadoEm)]))
            // Acima do limite sai o mais antigo: o dado recente vale mais que o de dias atrás.
            todos.prefix(max(todos.count - max(limite, 0), 0)).forEach(modelContext.delete)
        }
    }

    public func eventosPendentes() throws -> [EventoDeTelemetriaPendente] {
        guard limpezaEmDia() else { return [] }
        let descritor = FetchDescriptor<EventoDeTelemetriaPersistido>(sortBy: [SortDescriptor(\.guardadoEm)])
        return try legiveis(try modelContext.fetch(descritor), JSONDecoder(), origem: "telemetria")
    }

    public func remover(ids: [UUID]) throws {
        try concluirLimpeza()
        try gravando { try apagar(FetchDescriptor<EventoDeTelemetriaPersistido>(predicate: #Predicate { ids.contains($0.id) })) }
    }

    public func reservarReenvio() -> Bool {
        if reenviandoTelemetria { return false }
        reenviandoTelemetria = true
        return true
    }

    public func liberarReenvio() { reenviandoTelemetria = false }

    /// Decodifica registro a registro. O que não decodifica foi gravado por um build com outro modelo
    /// (ou ficou corrompido): sai do banco e da lista, em vez de uma única linha ilegível inutilizar
    /// o cache ou a fila inteira até a saída da conta. Só a origem e a quantidade vão ao log.
    private func legiveis<Registro: RegistroComConteudo, Valor: Decodable>(
        _ registros: [Registro], _ decoder: JSONDecoder, origem: String
    ) throws -> [Valor] {
        var ilegiveis: [Registro] = []
        let valores = registros.compactMap { registro -> Valor? in
            guard let valor = try? decoder.decode(Valor.self, from: registro.conteudo) else {
                ilegiveis.append(registro)
                return nil
            }
            return valor
        }
        if !ilegiveis.isEmpty {
            try gravando { ilegiveis.forEach(modelContext.delete) }
            Self.log.warning("registros_ilegiveis origem=\(origem, privacy: .public) apagados=\(ilegiveis.count, privacy: .public)")
        }
        return valores
    }

    private static let log = Logger(subsystem: "com.frila.org.app", category: "cache")

    public func limpar() throws {
        // Antes de apagar: mesmo que a remoção falhe, o que estava em voo deixa de poder gravar.
        epocaAtual &+= 1
        limpezaDevida = true
        // A limpeza que não terminar agora é concluída antes do próximo uso.
        limpezaEmDia()
    }

    public func possuiDadosLocais() -> Bool {
        guard limpezaEmDia() else { return false }
        let turnos = (try? modelContext.fetchCount(FetchDescriptor<TurnoPersistido>())) ?? 0
        let contatos = (try? modelContext.fetchCount(FetchDescriptor<ContatoDoTurnoPersistido>())) ?? 0
        let pendentes = (try? modelContext.fetchCount(FetchDescriptor<AcaoPendentePersistida>())) ?? 0
        let recusadas = (try? modelContext.fetchCount(FetchDescriptor<AcaoRecusadaPersistida>())) ?? 0
        let funcoes = (try? modelContext.fetchCount(FetchDescriptor<FuncaoPersistida>())) ?? 0
        let telemetria = (try? modelContext.fetchCount(FetchDescriptor<EventoDeTelemetriaPersistido>())) ?? 0
        return turnos > 0 || contatos > 0 || pendentes > 0 || recusadas > 0 || funcoes > 0 || telemetria > 0
    }
}
