import Foundation
import FrilaDominio

/// Corpo do pedido de exclusão de conta (contrato: POST /excluir-conta).
public struct RequisicaoExclusaoConta: Encodable, Sendable {
    public let confirmar: Bool
    public let apple_authorization_code: String?
    public let apple_origem: String?

    /// Sem código (conta sem Apple, cancelada ou com falha), o corpo é só `confirmar`.
    public init(codigoDaApple: String? = nil) {
        self.confirmar = true
        let codigo = codigoDaApple.flatMap { $0.isEmpty ? nil : $0 }
        self.apple_authorization_code = codigo
        self.apple_origem = codigo == nil ? nil : "ios"
    }
}

/// DTO da resposta da Edge Function `excluir-conta` (schema `ExclusaoDeConta`).
public struct DTOExclusaoDeConta: Decodable, Sendable {
    public let perfil_removido_em: Date
    public let dados_apagados_ate: String
    public let turnos_cancelados: Int

    public init(perfil_removido_em: Date, dados_apagados_ate: String, turnos_cancelados: Int) {
        self.perfil_removido_em = perfil_removido_em
        self.dados_apagados_ate = dados_apagados_ate
        self.turnos_cancelados = turnos_cancelados
    }

    public func dominio() throws -> ExclusaoDeConta {
        guard let dataCivil = try? DataCivil(dados_apagados_ate) else {
            throw ErroDeConversao(campo: "dados_apagados_ate")
        }
        return ExclusaoDeConta(
            perfilRemovidoEm: perfil_removido_em,
            dadosApagadosAte: dataCivil,
            turnosCancelados: turnos_cancelados
        )
    }
}
