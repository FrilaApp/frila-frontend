import Foundation
import FrilaDominio

public actor SincronizadorAcoes {
    private let fila: any FilaDeAcoes
    private let avaliacaoRecusada: @Sendable (AcaoPendente) -> Void
    private let avaliacaoJaRegistrada: @Sendable (AcaoPendente) -> Void
    private let api: any ApiCliente

    public init(fila: any FilaDeAcoes, api: any ApiCliente,
                avaliacaoJaRegistrada: @escaping @Sendable (AcaoPendente) -> Void = { _ in },
                avaliacaoRecusada: @escaping @Sendable (AcaoPendente) -> Void = { _ in }) {
        self.fila = fila
        self.api = api
        self.avaliacaoJaRegistrada = avaliacaoJaRegistrada
        self.avaliacaoRecusada = avaliacaoRecusada
    }

    public func sincronizar() async {
        guard let acoes = try? await fila.pendentes(), !acoes.isEmpty else { return }
        let contaAtualID: UUID?
        do {
            contaAtualID = try await api.minhaConta().id
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            return
        } catch {
            // Falha de identidade não é recusa da ação: sem conta conhecida, só legados seguem.
            contaAtualID = nil
        }

        // Se o banco/cache local possui sessão associada e ela difere da conta autenticada na API
        // (troca de conta em andamento antes do expurgo/obtenção da nova identidade),
        // o sincronizador trava e aborta imediatamente para não processar ações em nome da conta errada.
        if let contaAtualID, let sessaoLocal = try? await (fila as? any CacheLocal)?.sessao(), sessaoLocal.usuarioID != contaAtualID {
            return
        }

        for acao in acoes {
            if let contaID = acao.contaID, contaID != contaAtualID { continue }
            // Legados sem autor conservam o caminho anterior nos builds de desenvolvimento;
            // não recebem a identidade de quem entrou. Avaliação já exigia autor conhecido.
            do {
                // Check-in, check-out e avaliação são idempotentes pela chave natural do turno (contrato 0.2.18);
                // a `chave` da ação fica só na fila local.
                switch acao.tipo {
                case .checkin:
                    guard let turnoID = acao.turnoID else { continue }
                    _ = try await api.fazerCheckin(
                        turnoID: turnoID,
                        distanciaMetros: acao.distanciaMetros,
                        registradoEm: acao.instanteDoToque
                    )
                case .checkout:
                    guard let turnoID = acao.turnoID else { continue }
                    _ = try await api.fazerCheckout(
                        turnoID: turnoID,
                        distanciaMetros: acao.distanciaMetros,
                        registradoEm: acao.instanteDoToque
                    )
                case .avaliacao:
                    guard let turnoID = acao.turnoID, let resposta = acao.resposta,
                          acao.contaID != nil else { continue }
                    _ = try await api.avaliar(turnoID: turnoID, resposta: resposta)
                case .publicacaoVaga:
                    guard let publicacao = acao.publicacao else { continue }
                    _ = try await api.publicarVaga(publicacao)
                case .republicacaoVaga:
                    guard let republicacao = acao.republicacao else { continue }
                    _ = try await api.republicarVaga(
                        id: republicacao.vagaID,
                        periodo: republicacao.periodo,
                        chave: acao.chave
                    )
                case .cancelamentoPosicao:
                    guard let posicaoID = acao.alvoID, let motivo = acao.motivo else { continue }
                    _ = try await api.cancelarPosicao(id: posicaoID, motivo: motivo)
                case .cancelamentoVaga:
                    guard let vagaID = acao.alvoID, let motivo = acao.motivo else { continue }
                    _ = try await api.cancelarVaga(id: vagaID, motivo: motivo)
                }
                // `acao_enfileirada_offline` sai da tela, na hora de enfileirar, e a fila da
                // telemetria guarda o evento até a rede voltar: emitir aqui contaria a ação duas vezes.
                try await fila.resolverRecusas(acao)
                try await fila.remover(id: acao.id)
                NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
            } catch let erro as ErroDaApi where erro.codigo == .semRede {
                return
            } catch let erro as ErroDaApi where acao.tipo == .avaliacao && erro.codigo == .avaliacaoJaRegistrada {
                // A resposta da fila foi recusada: não pode continuar aparecendo como resposta dada.
                avaliacaoJaRegistrada(acao)
                try? await fila.remover(id: acao.id)
            } catch let erro as ErroDaApi {
                // Sem o registro persistido, a ação continua para não perder o aviso da recusa.
                if await recusaDefinitiva(erro, acao: acao) {
                    do {
                        try await fila.recusar(acao, codigo: erro.codigo, motivo: await motivoDaRecusa(erro, acao: acao))
                        if acao.tipo == .cancelamentoPosicao || acao.tipo == .cancelamentoVaga {
                            NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
                        }
                        if acao.tipo == .avaliacao, try await fila.recusadas(incluirReconhecidas: true).contains(where: { $0.id == acao.id }) {
                            avaliacaoRecusada(acao)
                            // A tela relê a fila depois de limpar a resposta local recusada.
                            NotificationCenter.default.post(name: .filaDeAcoesAtualizada, object: nil)
                        }
                    } catch { continue }
                }
            } catch {
                // A ação permanece para uma nova tentativa idempotente.
                continue
            }
        }
    }

    /// O motivo que se pode afirmar na hora da resposta. O check-out que o servidor recusa por falta do check-in só leva o
    /// do check-in quando o check-in guardado deste turno foi recusado pelo prazo.
    private func motivoDaRecusa(_ erro: ErroDaApi, acao: AcaoPendente) async -> MotivoDaRecusa? {
        guard acao.tipo == .checkout, erro.codigo == .checkinPendente else { return MotivoDaRecusa(acao: acao, erro: erro) }
        let recusadas = (try? await fila.recusadas(incluirReconhecidas: true)) ?? []
        let chegadaForaDoPrazo = recusadas.contains {
            $0.tipo == .checkin && $0.turnoID == acao.turnoID && $0.motivo == .prazo && ($0.contaID == nil || $0.contaID == acao.contaID)
        }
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
