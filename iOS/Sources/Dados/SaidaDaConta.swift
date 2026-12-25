import Foundation
import FrilaDominio
import OSLog

/// Sair da conta apaga o cache e a fila deste aparelho. O cache guarda o telefone da outra parte
/// (RN10) e a fila guarda ações da conta que saiu: nada disso pode sobrar para a próxima conta que
/// entrar no mesmo iPhone. A exclusão de conta (S2) passa por aqui também.
public struct SaidaDaConta: ContaRepositorio {
    private let limparAvaliacoes: @Sendable () -> Void
    private let limparDestino: @Sendable () -> Void
    private let api: any ApiCliente
    private let armazenamento: (any CacheLocal & FilaDeAcoes)?
    private let aparelho: AparelhoDePush?
    private let canal: (any CanalDePush)?
    private static let log = Logger(subsystem: "com.frila.org.app", category: "cache")

    public init(api: any ApiCliente, armazenamento: (any CacheLocal & FilaDeAcoes)?,
                aparelho: AparelhoDePush? = nil, canal: (any CanalDePush)? = nil,
                limparAvaliacoes: @escaping @Sendable () -> Void = {},
                limparDestino: @escaping @Sendable () -> Void = { DestinoGuardado.limpar() }) {
        self.api = api
        self.limparAvaliacoes = limparAvaliacoes
        self.limparDestino = limparDestino
        self.armazenamento = armazenamento
        self.aparelho = aparelho
        self.canal = canal
    }

    /// A saída que o app usa: o token de push guardado neste aparelho sai do servidor antes de a
    /// sessão acabar (#162), para o iPhone não continuar recebendo o push de quem saiu (RN15).
    /// A remoção no servidor pode falhar (sem rede) e não segura a saída; por isso a entrega é
    /// suspensa no próprio aparelho antes, e a saída não depende de o servidor ter confirmado.
    public func sair() async {
        await canal?.suspenderEntrega()
        guard let aparelho else { return await sair(tokenFCM: nil) }
        let api = api
        await aparelho.encerrar { tokenFCM in await api.sair(tokenFCM: tokenFCM) }
        await apagarDadosLocais()
    }

    /// A saída com o token informado por quem chama. Sem token, nada sai do servidor.
    public func sair(tokenFCM: String?) async {
        await api.sair(tokenFCM: tokenFCM)
        await apagarDadosLocais()
    }

    /// A saída depois de excluir `conta`: encerra a sessão dela e apaga o que ela deixou. Com outra
    /// conta no aparelho, mesmo que entre no meio do caminho, a sessão e os dados dela ficam.
    /// Devolve `false` se a sessão da excluída continua guardada, para a saída poder ser repetida.
    public func sair(contaExcluida conta: UUID, porta: any ExclusaoDeContaPorta) async -> Bool {
        // Sem token: o servidor já removeu os aparelhos da conta excluída.
        await porta.encerrarSessao(de: conta)
        await apagarDadosLocais { @Sendable in
            let atual = await porta.contaDaSessao()
            return atual == nil || atual == conta
        }
        return await porta.contaDaSessao() != conta
    }

    /// Exclusão definitiva de conta (S2, RF25): chama a exclusão na porta informada e,
    /// somente após a confirmação do servidor (202), apaga o cache, a fila, o destino guardado
    /// e a sessão no Keychain. Se a porta falhar (sem rede, administrador_unico, etc.),
    /// nenhum dado local é removido.
    @discardableResult
    public func excluir(porta: any ExclusaoDeContaPorta) async throws -> ExclusaoDeConta {
        let resultado = try await porta.excluirConta()
        await api.sair(tokenFCM: nil)
        await apagarDadosLocais()
        return resultado
    }

    /// Versão que utiliza a própria API quando ela conforma a `ExclusaoDeContaPorta`.
    @discardableResult
    public func excluir() async throws -> ExclusaoDeConta {
        guard let porta = api as? any ExclusaoDeContaPorta else {
            throw ErroDaApi(codigo: .respostaInvalida)
        }
        return try await excluir(porta: porta)
    }

    /// Quando a sessão é encerrada sem a pessoa pedir (401 de conta excluída ou suspensa, sessão
    /// trocada), o efeito sobre o aparelho é o mesmo de sair.
    public func acompanharEncerramentos(de observador: any ObservadorDeSessao) async {
        for await _ in observador.encerramentos() {
            await apagarDadosLocais()
        }
    }

    /// `podeApagar` é conferido de novo depois de cada espera, em que outra conta pode ter entrado.
    private func apagarDadosLocais(enquanto podeApagar: @Sendable () async -> Bool = { true }) async {
        guard await podeApagar() else { return }
        limparAvaliacoes()
        // Sessão que acabou sem saída pedida não tem mais como tirar o token do servidor: a conta
        // excluída já teve os aparelhos removidos por lá, e a outra só deixa de ser a dona na
        // próxima entrada neste aparelho. Aqui o aparelho deixa de ser dela.
        await aparelho?.desvincular()
        guard await podeApagar() else { return }
        // De novo aqui, depois do servidor: um registro que estava em voo na saída pode ter
        // reativado a entrega. O que a conta recebeu não fica na central para quem pegar o aparelho.
        await canal?.suspenderEntrega()
        guard await podeApagar() else { return }
        await canal?.limparEntregues()
        guard await podeApagar() else { return }
        if let armazenamento {
            // `ArmazenamentoSwiftData.limpar` apaga turnos, funções, sessão e fila de uma vez; as duas
            // chamadas mantêm a regra certa se as portas passarem a ter implementações separadas.
            do {
                try await (armazenamento as any CacheLocal).limpar()
            } catch {
                Self.log.error("[cache] falha ao limpar CacheLocal na saída da conta tipo=\(String(reflecting: type(of: error)), privacy: .public)")
            }
            guard await podeApagar() else { return }
            do {
                try await (armazenamento as any FilaDeAcoes).limpar()
            } catch {
                Self.log.error("[cache] falha ao limpar FilaDeAcoes na saída da conta tipo=\(String(reflecting: type(of: error)), privacy: .public)")
            }
        }
        guard await podeApagar() else { return }
        limparDestino()
        URLCache.shared.removeAllCachedResponses()
    }
}
