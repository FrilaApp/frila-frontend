import Security
import CryptoKit
import Foundation
import FrilaDominio

/// A chave das denúncias sem resposta, por conta. Se o servidor gravou e o app fechou antes de saber, o mesmo pedido
/// volta com a mesma chave e recebe o mesmo protocolo. Guarda só a chave, a hora e um resumo (SHA-256) do pedido: nunca
/// o relato nem a imagem. Vale 24 horas. Chave confirmada, ou de conta que saiu, não volta nesta execução.
final class TentativasDeDenuncia: @unchecked Sendable {
    static let validade: TimeInterval = 24 * 3600
    private struct Guardada: Codable { let chave: UUID; let criadaEm: Date }

    private let armazenamento: any ArmazenamentoDasTentativas
    private let agora: @Sendable () -> Date
    private let trava = NSLock()
    /// A primeira fonte: toda chave reservada ou lida nesta execução. O aparelho serve para o app reaberto.
    private var memoria: [UUID: [String: Guardada]] = [:]
    private var encerradas: Set<UUID> = []
    private var saidas: [UUID: Date] = [:]

    init(armazenamento: any ArmazenamentoDasTentativas, agora: @escaping @Sendable () -> Date = { Date() }) {
        self.armazenamento = armazenamento
        self.agora = agora
    }

    /// A chave já usada por este mesmo pedido; sem ela, a da denúncia, que fica guardada antes de sair. Falha do aparelho
    /// não barra a denúncia: o pior caso é um protocolo repetido, que a equipe junta.
    func reservar(_ denuncia: Denuncia, conta: UUID) -> UUID {
        let resumo = Self.resumo(denuncia)
        return trava.withLock {
            if let guardada = memoria[conta]?[resumo], vale(guardada, conta) { return guardada.chave }
            // Sem conseguir ler, não grava por cima do que está guardado.
            var guardadas = try? ler(conta)
            if let guardada = guardadas?[resumo] { return guardada.chave }
            // Uma tela aberta antes pode trazer a chave que outra já confirmou.
            let nova = Guardada(chave: encerradas.contains(denuncia.chave) ? UUID() : denuncia.chave, criadaEm: agora())
            memoria[conta, default: [:]][resumo] = nova
            guardadas?[resumo] = nova
            if let guardadas, let dados = try? JSONEncoder().encode(guardadas) {
                try? armazenamento.gravar(dados, conta: conta.uuidString)
            }
            return nova.chave
        }
    }

    /// Resposta conhecida: a chave não serve mais.
    func esquecer(_ chave: UUID, conta: UUID) {
        trava.withLock {
            encerradas.insert(chave)
            _ = try? ler(conta)
        }
    }

    func limpar(conta: UUID) {
        trava.withLock {
            saidas[conta] = agora()
            memoria[conta] = nil
            try? armazenamento.remover(conta: conta.uuidString)
        }
    }

    private func vale(_ guardada: Guardada, _ conta: UUID) -> Bool {
        let idade = agora().timeIntervalSince(guardada.criadaEm)
        return idade >= 0 && idade < Self.validade && !encerradas.contains(guardada.chave)
            && guardada.criadaEm > (saidas[conta] ?? .distantPast)
    }

    /// Só o que ainda vale. O resto (vencido, sem hora, com hora no futuro ou já encerrado) sai do aparelho aqui.
    private func ler(_ conta: UUID) throws -> [String: Guardada] {
        guard let dados = try armazenamento.ler(conta: conta.uuidString) else { return [:] }
        let todas = try? JSONDecoder().decode([String: Guardada].self, from: dados)
        let vivas = (todas ?? [:]).filter { vale($0.value, conta) }
        if vivas.count != todas?.count {
            if vivas.isEmpty {
                try? armazenamento.remover(conta: conta.uuidString)
            } else if let restantes = try? JSONEncoder().encode(vivas) {
                try? armazenamento.gravar(restantes, conta: conta.uuidString)
            }
        }
        memoria[conta, default: [:]].merge(vivas) { lembrada, lida in vale(lembrada, conta) ? lembrada : lida }
        return vivas
    }

    /// O pedido inteiro, menos a chave, na ordem fixa dos campos.
    private static func resumo(_ denuncia: Denuncia) -> String {
        let codificador = JSONEncoder()
        codificador.outputFormatting = .sortedKeys
        let semChave = UUID(uuid: (0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        let corpo = (try? codificador.encode(ContratoAPI.Denunciar(denuncia.comChave(semChave)))) ?? Data()
        return SHA256.hash(data: corpo).map { String(format: "%02x", $0) }.joined()
    }
}

extension Denuncia {
    func comChave(_ nova: UUID) -> Denuncia {
        Denuncia(alvo: alvo, turnoID: turnoID, motivo: motivo, relato: relato, chave: nova, midiaID: midiaID,
                 chamadaID: chamadaID, vagaID: vagaID, conteudo: conteudo, papel: papel, representacao: representacao,
                 pareceMenor: pareceMenor)
    }
}

protocol ArmazenamentoDasTentativas: Sendable {
    func ler(conta: String) throws -> Data?
    func gravar(_ dados: Data, conta: String) throws
    func remover(conta: String) throws
}

/// No Keychain só deste aparelho. Atualiza o item no lugar: apagar antes de inserir perderia as chaves guardadas se a
/// inserção falhasse.
struct TentativasNoKeychain: ArmazenamentoDasTentativas {
    private struct Falha: Error { let status: OSStatus }
    var servico = "com.frila.org.app.denuncia"

    func ler(conta: String) throws -> Data? {
        var consulta = consulta(conta)
        consulta[kSecReturnData as String] = true
        consulta[kSecMatchLimit as String] = kSecMatchLimitOne
        var resultado: CFTypeRef?
        let status = SecItemCopyMatching(consulta as CFDictionary, &resultado)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw Falha(status: status) }
        return resultado as? Data
    }

    func gravar(_ dados: Data, conta: String) throws {
        var status = SecItemUpdate(consulta(conta) as CFDictionary, [kSecValueData as String: dados] as CFDictionary)
        if status == errSecItemNotFound {
            var item = consulta(conta)
            item[kSecValueData as String] = dados
            item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(item as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw Falha(status: status) }
    }

    func remover(conta: String) throws {
        let status = SecItemDelete(consulta(conta) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Falha(status: status) }
    }

    private func consulta(_ conta: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: servico, kSecAttrAccount as String: conta]
    }
}

/// Para os testes e para o cliente montado sem Keychain.
final class TentativasEmMemoria: ArmazenamentoDasTentativas, @unchecked Sendable {
    private let trava = NSLock()
    private var itens: [String: Data] = [:]
    var falharAoLer = false
    var falharAoGravar = false
    var falharAoRemover = false
    private struct Falha: Error {}

    func ler(conta: String) throws -> Data? {
        if falharAoLer { throw Falha() }
        return trava.withLock { itens[conta] }
    }
    func gravar(_ dados: Data, conta: String) throws {
        if falharAoGravar { throw Falha() }
        trava.withLock { itens[conta] = dados }
    }
    func remover(conta: String) throws {
        if falharAoRemover { throw Falha() }
        trava.withLock { itens[conta] = nil }
    }
}
