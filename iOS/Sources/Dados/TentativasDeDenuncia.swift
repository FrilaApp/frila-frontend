import Security
import CryptoKit
import Foundation
import FrilaDominio

/// A chave das denúncias sem resposta, por conta. Se o servidor gravou e o app fechou antes de saber, o mesmo pedido
/// volta com a mesma chave e recebe o mesmo protocolo. Guarda só a chave e um resumo (SHA-256) do pedido: nunca o
/// relato nem a imagem.
final class TentativasDeDenuncia: @unchecked Sendable {
    private let armazenamento: any ArmazenamentoDasTentativas
    private let trava = NSLock()
    /// O que o aparelho não conseguiu guardar: vale enquanto o app estiver aberto.
    private var memoria: [UUID: [String: UUID]] = [:]

    init(armazenamento: any ArmazenamentoDasTentativas) {
        self.armazenamento = armazenamento
    }

    /// A chave já usada por este mesmo pedido; sem ela, a da denúncia, que fica guardada antes de sair. Falha do aparelho
    /// não barra a denúncia: o pior caso é um protocolo repetido, que a equipe junta.
    func reservar(_ denuncia: Denuncia, conta: UUID) -> UUID {
        let resumo = Self.resumo(denuncia)
        return trava.withLock {
            if let chave = memoria[conta]?[resumo] { return chave }
            // Sem conseguir ler, não grava por cima do que está guardado.
            var guardadas = try? ler(conta)
            if let chave = guardadas?[resumo] { return chave }
            guardadas?[resumo] = denuncia.chave
            do {
                guard let guardadas else { throw CancellationError() }
                try armazenamento.gravar(JSONEncoder().encode(guardadas), conta: conta.uuidString)
            } catch {
                memoria[conta, default: [:]][resumo] = denuncia.chave
            }
            return denuncia.chave
        }
    }

    /// Resposta conhecida: a chave não serve mais.
    func esquecer(_ chave: UUID, conta: UUID) {
        trava.withLock {
            memoria[conta] = memoria[conta]?.filter { $0.value != chave }
            guard let guardadas = try? ler(conta) else { return }
            let restantes = guardadas.filter { $0.value != chave }
            guard !restantes.isEmpty, let dados = try? JSONEncoder().encode(restantes) else {
                try? armazenamento.remover(conta: conta.uuidString)
                return
            }
            try? armazenamento.gravar(dados, conta: conta.uuidString)
        }
    }

    func limpar(conta: UUID) {
        trava.withLock {
            memoria[conta] = nil
            try? armazenamento.remover(conta: conta.uuidString)
        }
    }

    private func ler(_ conta: UUID) throws -> [String: UUID] {
        guard let dados = try armazenamento.ler(conta: conta.uuidString) else { return [:] }
        return (try? JSONDecoder().decode([String: UUID].self, from: dados)) ?? [:]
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
    var falharAoGravar = false

    func ler(conta: String) throws -> Data? { trava.withLock { itens[conta] } }
    func gravar(_ dados: Data, conta: String) throws {
        struct Falha: Error {}
        if falharAoGravar { throw Falha() }
        trava.withLock { itens[conta] = dados }
    }
    func remover(conta: String) throws { trava.withLock { itens[conta] = nil } }
}
