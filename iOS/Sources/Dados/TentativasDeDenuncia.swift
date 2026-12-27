import Supabase
import CryptoKit
import Foundation
import FrilaDominio

/// A chave das denúncias sem resposta, por conta. Se o servidor gravou e o app fechou antes de saber, o mesmo pedido
/// volta com a mesma chave e recebe o mesmo protocolo. Guarda só a chave e um resumo (SHA-256) do pedido: nunca o
/// relato nem a imagem.
struct TentativasDeDenuncia {
    let armazenamento: any AuthLocalStorage

    /// A chave já usada por este mesmo pedido; sem ela, a da denúncia, que fica guardada antes de sair.
    func reservar(_ denuncia: Denuncia, conta: UUID) -> UUID {
        var guardadas = ler(conta)
        let resumo = Self.resumo(denuncia)
        if let chave = guardadas[resumo] { return chave }
        guardadas[resumo] = denuncia.chave
        gravar(guardadas, conta)
        return denuncia.chave
    }

    /// Resposta conhecida: a chave não serve mais.
    func esquecer(_ chave: UUID, conta: UUID) {
        gravar(ler(conta).filter { $0.value != chave }, conta)
    }

    func limpar(conta: UUID) {
        try? armazenamento.remove(key: conta.uuidString)
    }

    private func ler(_ conta: UUID) -> [String: UUID] {
        guard let dados = try? armazenamento.retrieve(key: conta.uuidString) else { return [:] }
        return (try? JSONDecoder().decode([String: UUID].self, from: dados)) ?? [:]
    }

    private func gravar(_ guardadas: [String: UUID], _ conta: UUID) {
        guard !guardadas.isEmpty, let dados = try? JSONEncoder().encode(guardadas) else { return limpar(conta: conta) }
        try? armazenamento.store(key: conta.uuidString, value: dados)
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
