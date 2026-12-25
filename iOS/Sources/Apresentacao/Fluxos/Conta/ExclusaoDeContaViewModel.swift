import Foundation
import FrilaDominio
import Observation

/// A saída do app depois da exclusão: recebe a conta excluída e não mexe na sessão de outra.
/// Devolve `false` quando não deu certo e pode ser repetida.
public typealias SaidaDaContaExcluida = @MainActor @Sendable (_ conta: UUID) async -> Bool

@MainActor @Observable
public final class ExclusaoDeContaViewModel {
    public private(set) var turnosFuturos: [Turno] = []
    public private(set) var avisoListaTurnos: String?
    public private(set) var listaTurnosIndisponivel = false
    public private(set) var carregandoTurnos = false
    public var confirmouConsequencias = false
    public private(set) var excluindo = false
    public private(set) var mensagemErro: String?
    public private(set) var exclusaoConcluida = false
    /// O que o servidor cancelou ao excluir; `nil` quando a resposta não veio nesta tela.
    public private(set) var turnosCancelados: Int?
    /// Quem tem a identidade `apple` é avisado antes de a janela da Apple aparecer.
    public private(set) var vaiPedirApple = false
    /// Para esta conta a Apple não deu o código e a tela oferece "Excluir mesmo assim".
    private var contaComFalhaDaApple: UUID?
    public var podeExcluirSemApple: Bool { contaComFalhaDaApple != nil && !exclusaoConcluida }

    private struct AppleFalhou: Error {
        let janelaFechada: Bool
    }

    private enum Pedido {
        /// O caminho do app: preso à conta que confirmou.
        case porta(any ExclusaoDeContaPorta, apple: any ProvedorDeCodigoApple)
        /// Ação injetada, sem sessão a que se prender.
        case direto(@Sendable () async throws -> ExclusaoDeConta)
        case indisponivel
    }

    private let pedido: Pedido
    private struct ConsultaTurnos: Sendable {
        let turnos: [Turno]
        let limitada: Bool
    }

    private let consultarTurnos: (@Sendable () async throws -> ConsultaTurnos)?
    private let aoConcluir: () -> Void
    private let relogio: any Relogio

    public convenience init(
        executarExclusao: @escaping @Sendable () async throws -> ExclusaoDeConta,
        buscarTurnos: (@Sendable () async throws -> [Turno])? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        aoConcluir: @escaping () -> Void = {}
    ) {
        let consulta: (@Sendable () async throws -> ConsultaTurnos)?
        if let buscarTurnos {
            consulta = { ConsultaTurnos(turnos: try await buscarTurnos(), limitada: false) }
        } else {
            consulta = nil
        }
        self.init(
            pedido: .direto(executarExclusao),
            consultarTurnos: consulta,
            relogio: relogio,
            aoConcluir: aoConcluir
        )
    }

    private init(
        pedido: Pedido,
        consultarTurnos: (@Sendable () async throws -> ConsultaTurnos)?,
        relogio: any Relogio,
        aoConcluir: @escaping () -> Void
    ) {
        self.pedido = pedido
        self.consultarTurnos = consultarTurnos
        self.relogio = relogio
        self.aoConcluir = aoConcluir
    }

    public convenience init(
        porta: any ExclusaoDeContaPorta,
        apple: (any ProvedorDeCodigoApple)? = nil,
        buscarTurnos: (@Sendable () async throws -> [Turno])? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        aoConcluir: @escaping () -> Void = {}
    ) {
        let consulta: (@Sendable () async throws -> ConsultaTurnos)?
        if let buscarTurnos {
            consulta = { ConsultaTurnos(turnos: try await buscarTurnos(), limitada: false) }
        } else {
            consulta = nil
        }
        self.init(
            pedido: .porta(porta, apple: apple ?? AutorizacaoAppleDeExclusao.doApp()),
            consultarTurnos: consulta,
            relogio: relogio,
            aoConcluir: aoConcluir
        )
    }

    public convenience init(
        api: any ApiCliente,
        apple: (any ProvedorDeCodigoApple)? = nil,
        executarExclusao: (@Sendable () async throws -> ExclusaoDeConta)? = nil,
        buscarTurnos: (@Sendable () async throws -> [Turno])? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        aoConcluir: @escaping () -> Void = {}
    ) {
        let pedido: Pedido = if let executarExclusao {
            .direto(executarExclusao)
        } else if let porta = api as? any ExclusaoDeContaPorta {
            .porta(porta, apple: apple ?? AutorizacaoAppleDeExclusao.doApp())
        } else {
            .indisponivel
        }
        let busca: @Sendable () async throws -> ConsultaTurnos
        if let buscarTurnos {
            busca = { ConsultaTurnos(turnos: try await buscarTurnos(), limitada: false) }
        } else {
            busca = {
                let conta = try await api.minhaConta()
                if conta.perfil == .contratante {
                    return try await Self.consultarTurnosContratante(api: api, relogio: relogio)
                }
                return ConsultaTurnos(turnos: try await api.meusTurnos(), limitada: false)
            }
        }
        self.init(
            pedido: pedido,
            consultarTurnos: busca,
            relogio: relogio,
            aoConcluir: aoConcluir
        )
    }

    public static func buscarTurnosContratante(
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema()
    ) async throws -> [Turno] {
        try await consultarTurnosContratante(api: api, relogio: relogio).turnos
    }

    private static func consultarTurnosContratante(api: any ApiCliente, relogio: any Relogio) async throws -> ConsultaTurnos {
        let estabelecimentos = try await api.meusEstabelecimentos()
        guard !estabelecimentos.isEmpty else { return ConsultaTurnos(turnos: [], limitada: false) }
        let agora = relogio.agora
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = TimeZone(identifier: "America/Sao_Paulo") ?? .current
        let de = agora.addingTimeInterval(-86400)
        let ate = calendario.date(byAdding: .year, value: 1, to: agora) ?? agora.addingTimeInterval(365 * 86400)
        let periodo = try Periodo(inicio: de, fim: ate)
        var turnos: [Turno] = []
        for est in estabelecimentos {
            let painel = try await api.painelEstabelecimento(id: est.id, periodo: periodo)
            for vagaNoPainel in painel.vagas {
                for posicao in vagaNoPainel.posicoes where posicao.estado == .confirmada {
                    let turnoID = posicao.turnoID ?? posicao.id
                    let contraparte = posicao.profissional ?? PerfilPublico(
                        id: UUID(),
                        tipo: .profissional,
                        nome: String(localized: "Profissional", bundle: bundleApresentacao),
                        reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
                    )
                    let turno = Turno(
                        id: turnoID,
                        posicaoID: posicao.id,
                        vaga: vagaNoPainel.vaga,
                        contraparte: contraparte,
                        aCaminhoEm: posicao.aCaminhoEm,
                        checkin: nil,
                        checkout: nil,
                        verificacao: posicao.verificacao ?? .pendente,
                        valorAcordado: vagaNoPainel.vaga.valor,
                        podeAvaliar: false,
                        contato: nil
                    )
                    turnos.append(turno)
                }
            }
        }
        return ConsultaTurnos(turnos: turnos, limitada: true)
    }

    /// Relido pela conta de agora: quem entra depois no aparelho não herda o aviso da anterior.
    public func atualizarAvisoDaApple() async {
        if case let .porta(porta, _) = pedido {
            vaiPedirApple = await porta.temIdentidadeApple()
        }
    }

    public func carregar() async {
        await atualizarAvisoDaApple()
        guard !carregandoTurnos, let consultarTurnos else { return }
        carregandoTurnos = true
        defer { carregandoTurnos = false }
        do {
            let consulta = try await consultarTurnos()
            listaTurnosIndisponivel = false
            avisoListaTurnos = consulta.limitada ? TextosExclusaoDeConta.listaLimitada : nil
            let agora = relogio.agora
            turnosFuturos = consulta.turnos
                .filter { $0.vaga.periodo.inicio > agora && !$0.cancelado }
                .sorted { $0.vaga.periodo.inicio < $1.vaga.periodo.inicio }
        } catch {
            listaTurnosIndisponivel = true
            avisoListaTurnos = TextosExclusaoDeConta.listaIndisponivel
        }
    }

    /// `saida` é a saída presa à conta excluída. Sem ela, vale `aoConcluir`. `semApple` é a escolha de
    /// "Excluir mesmo assim", que só vale para a conta em que a Apple não deu o código.
    public func confirmarExclusao(saindoPor saida: SaidaDaContaExcluida? = nil, semApple: Bool = false) async {
        guard confirmouConsequencias, !excluindo, !exclusaoConcluida else { return }
        excluindo = true
        defer { excluindo = false }
        mensagemErro = nil
        do {
            switch pedido {
            case let .porta(porta, apple):
                try await excluir(porta: porta, apple: apple, saida: saida, semApple: semApple)
            case let .direto(executar):
                turnosCancelados = try await executar().turnosCancelados
                concluir()
            case .indisponivel:
                throw ErroDaApi(codigo: .respostaInvalida)
            }
        } catch let falha as AppleFalhou {
            mensagemErro = falha.janelaFechada
                ? TextosExclusaoDeConta.janelaDaAppleFechada
                : TextosExclusaoDeConta.erroDaApple
        } catch is SessaoDaExclusaoMudou {
            mensagemErro = TextosExclusaoDeConta.avisoSessaoMudou
        } catch is ExclusaoNaoConfirmada {
            mensagemErro = TextosExclusaoDeConta.naoConfirmada
        } catch let erroApi as ErroDaApi {
            switch erroApi.codigo {
            case .administradorUnico:
                mensagemErro = TextosExclusaoDeConta.erroAdminUnico
            case .semRede:
                mensagemErro = TextosExclusaoDeConta.erroSemRede
            default:
                mensagemErro = TextosExclusaoDeConta.erroGenerico
            }
        } catch {
            mensagemErro = TextosExclusaoDeConta.erroGenerico
        }
    }

    private func excluir(porta: any ExclusaoDeContaPorta, apple: any ProvedorDeCodigoApple,
                         saida: SaidaDaContaExcluida?, semApple: Bool) async throws {
        // A conta de quem confirmou, lida antes de qualquer espera pela Apple.
        guard let conta = await porta.contaDaSessao() else { throw SessaoDaExclusaoMudou() }
        // "Excluir mesmo assim" foi oferecido a outra conta: não cai no caminho normal, que excluiria esta num toque.
        if semApple, let oferecida = contaComFalhaDaApple, oferecida != conta {
            contaComFalhaDaApple = nil
            throw SessaoDaExclusaoMudou()
        }
        let trava = porta.travaDeExclusao
        switch trava.reservar(conta) {
        case .emAndamento:
            mensagemErro = TextosExclusaoDeConta.exclusaoEmAndamento
            return
        case .concluida:
            // Já foi excluída: só sai se a saída anterior não deu certo.
            await sair(de: conta, porta: porta, saida: saida)
            return
        case .feita:
            break
        }
        // Só solta o que não deu certo: o concluído fica.
        defer { trava.liberar(conta) }

        // Logo antes do pedido (o código vale cinco minutos e uma vez), e só nesta variável.
        let escolheuSemApple = semApple && contaComFalhaDaApple == conta
        // A escolha vale só para esta tentativa: outra falha, como a de rede, não a herda.
        contaComFalhaDaApple = nil
        let codigo = escolheuSemApple ? nil : try await codigoDaApple(de: conta, porta: porta, apple: apple)
        guard await porta.contaDaSessao() == conta else { throw SessaoDaExclusaoMudou() }
        do {
            turnosCancelados = try await porta.excluirConta(conta: conta, codigoDaApple: codigo).turnosCancelados
        } catch is ContaJaExcluida {
            // Excluída, mas o resumo se perdeu: a entrada avisa sem o número de turnos.
        }
        trava.concluir(conta)
        await sair(de: conta, porta: porta, saida: saida)
    }

    /// Só quem tem a identidade `apple` vê a tela da Apple. Sem o código, nada é enviado: nem erro, prazo ou
    /// código vazio, nem janela fechada (o sistema também a fecha quando a pessoa sai do app, e a exclusão não
    /// tem volta). A tela avisa, deixa tentar de novo e oferece excluir mesmo assim, porque a Apple nunca
    /// impede a exclusão.
    private func codigoDaApple(de conta: UUID, porta: any ExclusaoDeContaPorta,
                               apple: any ProvedorDeCodigoApple) async throws -> String? {
        await atualizarAvisoDaApple()
        guard vaiPedirApple else { return nil }
        var janelaFechada = false
        do {
            let codigo = try await apple.solicitarCodigo()
            if !codigo.isEmpty { return codigo }
        } catch ErroEntradaSocial.cancelado {
            janelaFechada = true
        } catch {}
        contaComFalhaDaApple = conta
        throw AppleFalhou(janelaFechada: janelaFechada)
    }

    /// A limpeza e a saída são da conta excluída. Com outra conta no aparelho, nada dela é apagado.
    private func sair(de conta: UUID, porta: any ExclusaoDeContaPorta, saida: SaidaDaContaExcluida?) async {
        if let atual = await porta.contaDaSessao(), atual != conta {
            exclusaoConcluida = true
            mensagemErro = TextosExclusaoDeConta.excluidaComOutraConta
            return
        }
        exclusaoConcluida = true
        let trava = porta.travaDeExclusao
        guard trava.reservarSaida(conta) else { return }
        guard let saida else { return aoConcluir() }
        if await !saida(conta) { trava.liberarSaida(conta) }
    }

    private func concluir() {
        exclusaoConcluida = true
        aoConcluir()
    }
}
