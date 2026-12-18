import CryptoKit
import Foundation
import Security

/// Armazena o token opaco de confiança de dispositivo (30 dias) por conta normalizada.
///
/// Contrato 0.2.112 §4: fica em item de Keychain próprio (`br.com.frila.dispositivo`), isolado da
/// sessão do GoTrue (`SessaoNoKeychainDoAparelho` / `supabase.gotrue.swift`) e com proteção
/// `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` para não sair deste aparelho no backup.
public protocol ArmazenamentoDeDeviceToken: Sendable {
    func salvar(token: String, email: String) throws
    func obter(email: String) -> String?
    func remover(email: String)
    func salvar(token: String, documento: String) throws
    func obter(documento: String) -> String?
    func remover(documento: String)
    func associar(documento: String, usuarioID: UUID)
    func removerDocumento(usuarioID: UUID)
    func removerTodos()
}

public struct DispositivoNoKeychainDoAparelho: ArmazenamentoDeDeviceToken {
    public static let servicoPadrao = "br.com.frila.dispositivo"
    private let servico: String
    private let operacoes: any OperacoesDoKeychainDaSessao

    public init(servico: String = Self.servicoPadrao) {
        self.init(servico: servico, operacoes: OperacoesDoKeychainDoSistema())
    }

    init(servico: String = Self.servicoPadrao, operacoes: any OperacoesDoKeychainDaSessao) {
        self.servico = servico
        self.operacoes = operacoes
    }

    public static func chaveDaConta(email: String) -> String {
        let normalizado = email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return chave(hashDe: normalizado)
    }

    /// A chave do login por documento usa a mesma normalização estrita do servidor e namespace próprio.
    /// O documento em claro nunca compõe o identificador persistido no Keychain.
    public static func chaveDoDocumento(_ documento: String) -> String? {
        guard let normalizado = normalizarDocumento(documento) else { return nil }
        return chave(hashDe: "doc:\(normalizado)")
    }

    private static func chave(hashDe valor: String) -> String {
        let digest = SHA256.hash(data: Data(valor.utf8))
        let hex = digest.map { String(format: "%02x", $0) }.joined()
        return "frila.dispositivo_token.\(hex)"
    }

    private static func normalizarDocumento(_ documento: String) -> String? {
        var resultado = String.UnicodeScalarView()
        for escalar in documento.unicodeScalars {
            switch escalar.value {
            case 32, 45, 46, 47:
                continue
            case 48...57, 65...90:
                resultado.append(escalar)
            case 97...122:
                resultado.append(UnicodeScalar(escalar.value - 32)!)
            default:
                return nil
            }
        }
        let normalizado = String(resultado)
        let escalares = Array(normalizado.unicodeScalars)
        guard escalares.count == 11 || escalares.count == 14 else { return nil }
        if escalares.count == 11, !escalares.allSatisfy({ (48...57).contains($0.value) }) { return nil }
        if escalares.count == 14 {
            guard escalares.prefix(12).allSatisfy({ (48...57).contains($0.value) || (65...90).contains($0.value) }),
                  escalares.suffix(2).allSatisfy({ (48...57).contains($0.value) }) else { return nil }
        }
        return normalizado
    }

    public func salvar(token: String, email: String) throws {
        guard !token.isEmpty else {
            remover(email: email)
            return
        }
        let chave = Self.chaveDaConta(email: email)
        let dados = Data(token.utf8)
        _ = operacoes.secItemDelete(consulta(chave: chave) as CFDictionary)
        var item = consulta(chave: chave)
        item[kSecValueData as String] = dados
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = operacoes.secItemAdd(item as CFDictionary, nil)
        guard status == errSecSuccess else { throw ErroDoKeychainDaSessao.status(status) }
    }

    public func obter(email: String) -> String? {
        let chave = Self.chaveDaConta(email: email)
        return obter(chave: chave)
    }

    public func remover(email: String) {
        let chave = Self.chaveDaConta(email: email)
        _ = operacoes.secItemDelete(consulta(chave: chave) as CFDictionary)
    }

    public func salvar(token: String, documento: String) throws {
        guard let chave = Self.chaveDoDocumento(documento) else { throw ErroDeDocumentoDoDeviceToken.invalido }
        guard !token.isEmpty else {
            _ = operacoes.secItemDelete(consulta(chave: chave) as CFDictionary)
            return
        }
        let dados = Data(token.utf8)
        _ = operacoes.secItemDelete(consulta(chave: chave) as CFDictionary)
        var item = consulta(chave: chave)
        item[kSecValueData as String] = dados
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = operacoes.secItemAdd(item as CFDictionary, nil)
        guard status == errSecSuccess else { throw ErroDoKeychainDaSessao.status(status) }
    }

    public func obter(documento: String) -> String? {
        guard let chave = Self.chaveDoDocumento(documento) else { return nil }
        return obter(chave: chave)
    }

    public func remover(documento: String) {
        guard let chave = Self.chaveDoDocumento(documento) else { return }
        _ = operacoes.secItemDelete(consulta(chave: chave) as CFDictionary)
    }

    public func associar(documento: String, usuarioID: UUID) {
        guard let chaveDocumento = Self.chaveDoDocumento(documento) else { return }
        let chaveVinculo = Self.chaveDoVinculo(usuarioID: usuarioID)
        var chaves = Set((obter(chave: chaveVinculo) ?? "").split(separator: "\n").map(String.init))
        chaves.insert(chaveDocumento)
        let dados = Data(chaves.sorted().joined(separator: "\n").utf8)
        _ = operacoes.secItemDelete(consulta(chave: chaveVinculo) as CFDictionary)
        var item = consulta(chave: chaveVinculo)
        item[kSecValueData as String] = dados
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        _ = operacoes.secItemAdd(item as CFDictionary, nil)
    }

    public func removerDocumento(usuarioID: UUID) {
        let chaveVinculo = Self.chaveDoVinculo(usuarioID: usuarioID)
        var busca = consulta(chave: chaveVinculo)
        busca[kSecReturnData as String] = true
        busca[kSecMatchLimit as String] = kSecMatchLimitOne
        var resultado: CFTypeRef?
        if operacoes.secItemCopyMatching(busca as CFDictionary, &resultado) == errSecSuccess,
           let dados = resultado as? Data,
           let chaveDocumento = String(data: dados, encoding: .utf8) {
            for chave in chaveDocumento.split(separator: "\n") {
                _ = operacoes.secItemDelete(consulta(chave: String(chave)) as CFDictionary)
            }
        }
        _ = operacoes.secItemDelete(consulta(chave: chaveVinculo) as CFDictionary)
    }

    private static func chaveDoVinculo(usuarioID: UUID) -> String {
        "frila.dispositivo_token_documento.usuario.\(usuarioID.uuidString.lowercased())"
    }

    private func obter(chave: String) -> String? {
        var consulta = consulta(chave: chave)
        consulta[kSecReturnData as String] = true
        consulta[kSecMatchLimit as String] = kSecMatchLimitOne
        var resultado: CFTypeRef?
        let status = operacoes.secItemCopyMatching(consulta as CFDictionary, &resultado)
        guard status == errSecSuccess, let dados = resultado as? Data else { return nil }
        let token = String(data: dados, encoding: .utf8)
        return (token?.isEmpty == false) ? token : nil
    }

    public func removerTodos() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: servico,
        ]
        _ = operacoes.secItemDelete(query as CFDictionary)
    }

    func classeDeAcesso(email: String) -> String? {
        let chave = Self.chaveDaConta(email: email)
        var consulta = consulta(chave: chave)
        consulta[kSecReturnAttributes as String] = true
        consulta[kSecMatchLimit as String] = kSecMatchLimitOne
        var resultado: CFTypeRef?
        guard operacoes.secItemCopyMatching(consulta as CFDictionary, &resultado) == errSecSuccess,
              let atributos = resultado as? [String: Any] else { return nil }
        return atributos[kSecAttrAccessible as String] as? String
    }

    private func consulta(chave: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: servico,
            kSecAttrAccount as String: chave,
        ]
    }
}

/// Armazenamento em memória para testes unitários sem acesso ao Keychain do sistema.
final class ArmazenamentoDeDeviceTokenEmMemoria: ArmazenamentoDeDeviceToken, @unchecked Sendable {
    private let trava = NSLock()
    private var tokens: [String: String] = [:]
    private var documentosPorUsuario: [UUID: Set<String>] = [:]

    func salvar(token: String, email: String) throws {
        let chave = DispositivoNoKeychainDoAparelho.chaveDaConta(email: email)
        trava.withLock {
            if token.isEmpty {
                tokens.removeValue(forKey: chave)
            } else {
                tokens[chave] = token
            }
        }
    }

    func obter(email: String) -> String? {
        let chave = DispositivoNoKeychainDoAparelho.chaveDaConta(email: email)
        return trava.withLock { tokens[chave] }
    }

    func remover(email: String) {
        let chave = DispositivoNoKeychainDoAparelho.chaveDaConta(email: email)
        _ = trava.withLock { tokens.removeValue(forKey: chave) }
    }

    func salvar(token: String, documento: String) throws {
        guard let chave = DispositivoNoKeychainDoAparelho.chaveDoDocumento(documento) else {
            throw ErroDeDocumentoDoDeviceToken.invalido
        }
        trava.withLock {
            if token.isEmpty {
                tokens.removeValue(forKey: chave)
            } else {
                tokens[chave] = token
            }
        }
    }

    func obter(documento: String) -> String? {
        guard let chave = DispositivoNoKeychainDoAparelho.chaveDoDocumento(documento) else { return nil }
        return trava.withLock { tokens[chave] }
    }

    func remover(documento: String) {
        guard let chave = DispositivoNoKeychainDoAparelho.chaveDoDocumento(documento) else { return }
        _ = trava.withLock { tokens.removeValue(forKey: chave) }
    }

    func associar(documento: String, usuarioID: UUID) {
        guard let chave = DispositivoNoKeychainDoAparelho.chaveDoDocumento(documento) else { return }
        trava.withLock { _ = documentosPorUsuario[usuarioID, default: []].insert(chave) }
    }

    func removerDocumento(usuarioID: UUID) {
        trava.withLock {
            if let chaves = documentosPorUsuario.removeValue(forKey: usuarioID) {
                for chave in chaves { tokens.removeValue(forKey: chave) }
            }
        }
    }

    func removerTodos() {
        trava.withLock {
            tokens.removeAll()
            documentosPorUsuario.removeAll()
        }
    }
}

enum ErroDeDocumentoDoDeviceToken: Error {
    case invalido
}
