@testable import FrilaApresentacao
import FrilaDominio

/// Nos testes que não trocam de conta, a conta da tela continua valendo. No app a conferência é obrigatória.
extension ContaSuspensaViewModel {
    convenience init(
        situacao: SituacaoDaConta? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        enderecos: EnderecosOficiais = .padrao,
        obterSituacao: @escaping @Sendable () async throws -> SituacaoDaConta,
        enviarContestacaoAcao: @escaping @Sendable (String) async throws -> Protocolo,
        aoReativar: @escaping () -> Void = {},
        sair: @escaping () -> Void = {}
    ) {
        self.init(situacao: situacao, relogio: relogio, enderecos: enderecos, obterSituacao: obterSituacao,
                  enviarContestacaoAcao: enviarContestacaoAcao, contaAindaVale: { true }, aoReativar: aoReativar, sair: sair)
    }

    convenience init(
        situacao: SituacaoDaConta? = nil,
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema(),
        enderecos: EnderecosOficiais = .padrao,
        aoReativar: @escaping () -> Void = {},
        sair: @escaping () -> Void = {}
    ) {
        self.init(situacao: situacao, api: api, relogio: relogio, enderecos: enderecos, contaAindaVale: { true },
                  aoReativar: aoReativar, sair: sair)
    }
}
