import Foundation
import FrilaDominio

public actor SincronizadorAcoes {
    /// A espera antes de cada nova tentativa depois de uma falha passageira. Acabada a lista, fica para o próximo aviso de
    /// conexão, de sessão ou de abertura.
    public static let intervalosDeNovaTentativa: [Duration] = [.seconds(5), .seconds(30), .seconds(120), .seconds(600)]

    private let fila: any FilaDeAcoes
    private let avaliacaoRecusada: @Sendable (AcaoPendente) -> Void
    private let avaliacaoJaRegistrada: @Sendable (AcaoPendente) -> Void
    private let api: any ApiCliente
    private let intervalos: [Duration]
    private let dormir: @Sendable (Duration) async throws -> Void
    /// Uma só por vez.
    private var novaTentativa: Task<Void, Never>?
    private var tentativas = 0
    /// Uma passagem por vez: quem chega durante ela só pede que rode de novo.
    private var passagem: Task<Void, Never>?
    private(set) var rodarDeNovo = false
    /// Muda a cada `encerrar()`: a passagem começada antes não manda mais nada nem agenda.
    private var encerramentos = 0
    /// Sem passagem em andamento nem tentativa agendada.
    var parado: Bool { passagem == nil && novaTentativa == nil }

    public init(fila: any FilaDeAcoes, api: any ApiCliente,
                avaliacaoJaRegistrada: @escaping @Sendable (AcaoPendente) -> Void = { _ in },
                avaliacaoRecusada: @escaping @Sendable (AcaoPendente) -> Void = { _ in },
                intervalos: [Duration] = SincronizadorAcoes.intervalosDeNovaTentativa,
                dormir: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }) {
        self.fila = fila
        self.api = api
        self.avaliacaoJaRegistrada = avaliacaoJaRegistrada
        self.avaliacaoRecusada = avaliacaoRecusada
        self.intervalos = intervalos
        self.dormir = dormir
    }

    /// Cada ação guardada pertence à conta que a pediu: só sai com uma sessão dessa conta.
    public func sincronizar() async {
        // Um aviso novo substitui a tentativa agendada e recomeça a contagem.
        cancelarNovaTentativa()
        await rodar()
    }

    /// Cancela a nova tentativa agendada e para a passagem em andamento antes do envio seguinte. Chamado ao sair da conta.
    public func encerrar() {
        encerramentos += 1
        rodarDeNovo = false
        cancelarNovaTentativa()
    }

    private func cancelarNovaTentativa() {
        novaTentativa?.cancel()
        novaTentativa = nil
        tentativas = 0
    }

    /// Volta quando a passagem que atende este pedido termina.
    private func rodar() async {
        if let passagem {
            rodarDeNovo = true
            return await passagem.value
        }
        let tarefa = Task { await passarEnquantoPedido() }
        passagem = tarefa
        await tarefa.value
    }

    private func passarEnquantoPedido() async {
        var inicio: Int
        var ficouAlgo: Bool
        repeat {
            rodarDeNovo = false
            inicio = encerramentos
            ficouAlgo = await passar(desde: inicio)
        } while rodarDeNovo
        passagem = nil
        // Encerrado durante a passagem: nada fica agendado.
        guard inicio == encerramentos else { return }
        if ficouAlgo { agendar() } else { tentativas = 0 }
    }

    private func agendar() {
        guard novaTentativa == nil, tentativas < intervalos.count else { return }
        let intervalo = intervalos[tentativas]
        tentativas += 1
        novaTentativa = Task { [weak self, dormir] in
            do { try await dormir(intervalo) } catch { return }
            guard !Task.isCancelled else { return }
            await self?.repetir()
        }
    }

    private func repetir() async {
        // Cancelada enquanto esperava a vez: a agendada de agora, se houver, é outra.
        guard !Task.isCancelled else { return }
        novaTentativa = nil
        await rodar()
    }

    /// Uma passagem pela fila. `true` quando algo ficou por uma falha passageira.
    private func passar(desde inicio: Int) async -> Bool {
        // Uma sessão por passagem. O que a fila guarda pertence à conta.
        guard case let .aberta(sessao) = api.sessaoDaAcao() else { return false }
        guard let acoes = try? await fila.pendentes(), !acoes.isEmpty else { return false }

        // Vale só na sessão aberta.
        if let sessaoLocal = try? await (fila as? any CacheLocal)?.sessao(), sessaoLocal.usuarioID != sessao.contaID {
            return false
        }

        // Lidos só quando há chegada ou saída guardada sem conta.
        var turnosDaConta: Set<UUID>?
        var ficouAlgo = false
        for acao in acoes {
            if let dona = acao.contaID {
                guard dona == sessao.contaID else { continue }
            } else {
                // Guardada sem conta: só a chegada e a saída de um turno que é desta conta, que o turno prova. As outras
                // ficam guardadas, sem envio.
                guard acao.tipo == .checkin || acao.tipo == .checkout, let turnoID = acao.turnoID else { continue }
                if turnosDaConta == nil {
                    do {
                        let turnos = try await SessaoDaAcao.$esperada.withValue(sessao) { try await api.meusTurnos() }
                        turnosDaConta = Set(turnos.map(\.id))
                    } catch {
                        ficouAlgo = true
                        continue
                    }
                }
                guard turnosDaConta?.contains(turnoID) == true else { continue }
            }
            guard inicio == encerramentos, api.sessaoDaAcao() == .aberta(sessao) else { return false }
            do {
                guard try await SessaoDaAcao.$esperada.withValue(sessao, operation: { try await enviar(acao) }) else { continue }
                // `acao_enfileirada_offline` sai da tela, na hora de enfileirar, e a fila da
                // telemetria guarda o evento até a rede voltar: emitir aqui contaria a ação duas vezes.
                guard try await fila.aplicar(.concluir(acao), da: sessao, lendo: api) else { return false }
                NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
            } catch is SessaoDaAcaoRecusada {
                return false
            } catch let erro as ErroDaApi where erro.codigo == .semRede {
                return true
            } catch let erro as ErroDaApi where acao.tipo == .avaliacao && erro.codigo == .avaliacaoJaRegistrada {
                // A resposta da fila foi recusada: não pode continuar aparecendo como resposta dada.
                if (try? await fila.aplicar(.remover(acao.id), da: sessao, lendo: api)) == true { avaliacaoJaRegistrada(acao) }
            } catch let erro as ErroDaApi {
                // Sem o registro persistido, a ação continua para não perder o aviso da recusa.
                guard await recusaDefinitiva(erro, acao: acao) else {
                    ficouAlgo = true
                    continue
                }
                let motivo = await motivoDaRecusa(erro, acao: acao)
                do {
                    guard try await fila.aplicar(.recusar(acao, erro.codigo, motivo), da: sessao, lendo: api) else { return false }
                    if acao.tipo == .cancelamentoPosicao || acao.tipo == .cancelamentoVaga {
                        NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
                    }
                    if acao.tipo == .avaliacao, try await fila.recusadas(incluirReconhecidas: true).contains(where: { $0.id == acao.id }) {
                        avaliacaoRecusada(acao)
                        // A tela relê a fila depois de limpar a resposta local recusada.
                        NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
                    }
                } catch { continue }
            } catch {
                // A ação permanece para uma nova tentativa idempotente.
                ficouAlgo = true
            }
        }
        return ficouAlgo
    }

    /// Manda a ação. `false` quando ela não tem o que mandar.
    private func enviar(_ acao: AcaoPendente) async throws -> Bool {
        // Check-in, check-out e avaliação são idempotentes pela chave natural do turno (contrato 0.2.18);
        // a `chave` da ação fica só na fila local.
        switch acao.tipo {
        case .checkin:
            guard let turnoID = acao.turnoID else { return false }
            _ = try await api.fazerCheckin(turnoID: turnoID, distanciaMetros: acao.distanciaMetros, registradoEm: acao.instanteDoToque)
        case .checkout:
            guard let turnoID = acao.turnoID else { return false }
            _ = try await api.fazerCheckout(turnoID: turnoID, distanciaMetros: acao.distanciaMetros, registradoEm: acao.instanteDoToque)
        case .avaliacao:
            guard let turnoID = acao.turnoID, let resposta = acao.resposta, acao.contaID != nil else { return false }
            _ = try await api.avaliar(turnoID: turnoID, resposta: resposta)
        case .publicacaoVaga:
            guard let publicacao = acao.publicacao else { return false }
            _ = try await api.publicarVaga(publicacao)
        case .republicacaoVaga:
            guard let republicacao = acao.republicacao else { return false }
            _ = try await api.republicarVaga(id: republicacao.vagaID, periodo: republicacao.periodo, chave: acao.chave)
        case .cancelamentoPosicao:
            guard let posicaoID = acao.alvoID, let motivo = acao.motivo else { return false }
            _ = try await api.cancelarPosicao(id: posicaoID, motivo: motivo)
        case .cancelamentoVaga:
            guard let vagaID = acao.alvoID, let motivo = acao.motivo else { return false }
            _ = try await api.cancelarVaga(id: vagaID, motivo: motivo)
        }
        return true
    }

    /// O motivo que se pode afirmar na hora da resposta. O check-out que o servidor recusa por falta do check-in só leva o
    /// do check-in quando a tentativa de que ele depende (`entradaID`) foi recusada pelo prazo.
    private func motivoDaRecusa(_ erro: ErroDaApi, acao: AcaoPendente) async -> MotivoDaRecusa? {
        guard acao.tipo == .checkout, erro.codigo == .checkinPendente else { return MotivoDaRecusa(acao: acao, erro: erro) }
        let recusadas = (try? await fila.recusadas(incluirReconhecidas: true)) ?? []
        let chegadaForaDoPrazo = recusadas.contains { $0.id == acao.entradaID && $0.motivo == .prazo }
        return chegadaForaDoPrazo ? .chegadaForaDoPrazo : nil
    }

    private func recusaDefinitiva(_ erro: ErroDaApi, acao: AcaoPendente) async -> Bool {
        switch acao.tipo {
        case .checkin, .checkout:
            if acao.tipo == .checkout, erro.codigo == .checkinPendente {
                // O check-in pode ter falhado por rede/5xx nesta passagem; não descarta a saída dele.
                guard let pendentes = try? await fila.pendentes() else { return false }
                return !pendentes.contains { $0.tipo == .checkin && $0.turnoID == acao.turnoID }
            }
            switch erro.codigo {
            case .semPermissao, .contaSuspensa, .naoEncontrado, .vagaEncerrada,
                 .campoObrigatorio, .campoInvalido, .foraDaJanela, .registroNoFuturo:
                return true
            default:
                return false
            }
        case .publicacaoVaga:
            return erro.codigo.recusaDefinitivaDePublicacao
        case .republicacaoVaga:
            return erro.codigo.recusaDefinitivaDePublicacao || erro.codigo == .vagaOculta
        case .avaliacao:
            switch erro.codigo {
            case .semPermissao, .contaSuspensa, .avaliacaoIndisponivel, .campoObrigatorio:
                return true
            default:
                return false
            }
        case .cancelamentoPosicao, .cancelamentoVaga:
            // Reenvio do próprio autor é 200 (0.2.35); 409 é recusa e precisa de aviso.
            return erro.codigo.recusaDefinitivaDeCancelamento
        }
    }
}
