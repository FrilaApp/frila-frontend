import Foundation
import FrilaDominio
import Observation

/// Uma posição com profissional, vista por quem opera a casa, junto com a vaga a que pertence.
public struct TurnoAcompanhado: Identifiable, Hashable, Sendable {
    public let vaga: VagaResumo
    public let posicao: PosicaoNoPainel

    public var id: UUID { posicao.id }

    public init(vaga: VagaResumo, posicao: PosicaoNoPainel) {
        self.vaga = vaga
        self.posicao = posicao
    }
}

/// Em que pé está a chegada do profissional. Sai só do painel: quem decide atraso e verificação é
/// o servidor, nunca o relógio do aparelho.
public enum ChegadaDoProfissional: Equatable, Sendable {
    case aguardando
    case aCaminho(desde: Date)
    /// Passaram 15 minutos do início sem check-in (D06): a casa espera ou reabre.
    case emAtraso
    /// Check-in manual esperando a confirmação da casa (RN22).
    case manualPendente
    case verificada
    case naoVerificada
    case cancelada
}

public enum ResultadoDoAcompanhamento: Equatable, Sendable {
    case presencaConfirmada
    /// A falta foi registrada e a vaga ganhou uma posição nova.
    case vagaReaberta
    /// A menos de 1 hora do fim a falta é registrada, mas não há reabertura.
    case faltaSemReabertura
    /// A casa cancelou a posição com motivo (#20): antes do início ela é reaberta; depois, não.
    case posicaoCancelada(reaberta: Bool)
    /// A casa cancelou a vaga inteira, sem falta para ninguém.
    case vagaCancelada
    /// Sem rede, o cancelamento ficou na fila e será enviado quando a internet voltar.
    case cancelamentoNaFila
}

/// Relógio sobre a função `agora` do view model, para a folha de cancelamento.
private struct RelogioDaFuncao: Relogio {
    let funcao: @Sendable () -> Date
    var agora: Date { funcao() }
}

public enum FalhaDoAcompanhamento: Equatable, Sendable {
    case antesDaTolerancia
    /// O turno mudou no servidor desde a última leitura (check-in feito, posição cancelada…).
    case situacaoMudou
    case api(ErroDaApi)
}

/// Acompanhamento do turno pelo contratante (#19): confirma o check-in manual e reabre a vaga
/// quando o profissional atrasa. Lê o mesmo `painel_estabelecimento` de Minhas vagas.
@MainActor @Observable
public final class AcompanhamentoViewModel {
    public private(set) var painel: Painel?
    public private(set) var carregando = false
    public private(set) var falhouAoCarregar = false
    public private(set) var resultado: ResultadoDoAcompanhamento?
    /// A vaga (e a posição, quando a ação foi sobre uma só) de onde saiu `resultado`.
    private var alvoDoResultado: (vagaID: UUID, posicaoID: UUID?)?
    /// A origem da vaga de onde saiu `resultado`: o aviso da vaga direta não promete nova oferta.
    public private(set) var origemDoResultado: OrigemVaga?
    public private(set) var falha: FalhaDoAcompanhamento?
    /// Quantos avisos já tinham aberto telas quando a tela atual foi montada (ver `telaAberta`).
    private var avisosVistos = 0
    /// Posições com confirmação ou reabertura em voo: um segundo toque não repete a chamada.
    public private(set) var emAndamento: Set<UUID> = []
    /// O turno cuja reabertura espera a confirmação de quem tocou em "Reabrir vaga".
    public private(set) var reaberturaEmConfirmacao: TurnoAcompanhado?
    public let api: (any ApiCliente)?
    public private(set) var contaID: UUID?
    public private(set) var recusasDaFila: [AcaoRecusada] = []

    private let buscarPainel: @Sendable () async throws -> Painel
    private let confirmar: @Sendable (UUID) async throws -> ResultadoRegistro
    private let reabrir: @Sendable (UUID) async throws -> ResultadoCancelamento
    private let cancelarPosicao: @Sendable (UUID, String) async throws -> ResultadoCancelamento
    private let cancelarVaga: @Sendable (UUID, String) async throws -> VagaCancelada
    private let agora: @Sendable () -> Date
    private let fila: (any FilaDeAcoes)?
    private let armazenamentoAvaliacoes: any ArmazenamentoAvaliacoes
    private var avaliacoesLocais: [UUID: Bool] = [:]
    /// O relógio não participa de Observation: quem relê o relógio muda este número para a tela reavaliar o que depende
    /// dele (`podeAvaliar`, o aviso de espera e os dois cancelamentos).
    private var revisaoDoRelogio = 0
    /// Um só view model da avaliação por turno (ver `MeuTurnoViewModel.avaliacaoViewModel`): o
    /// painel é relido com frequência, e cada releitura redesenha a tela do turno.
    private var avaliacoesViewModels: [UUID: AvaliacaoTurnoViewModel] = [:]
    private let aoMudar: @MainActor () async -> Void

    /// `aoMudar` roda depois de cada confirmação, reabertura ou cancelamento, para a lista de vagas
    /// se atualizar. `fila` recebe o cancelamento feito sem rede (#20).
    public convenience init(
        api: any ApiCliente,
        estabelecimentoID: UUID,
        agora: @escaping @Sendable () -> Date = Date.init,
        calendario: Calendar = MinhasVagasViewModel.calendarioSaoPaulo,
        fila: (any FilaDeAcoes)? = nil,
        contaID: UUID? = nil,
        armazenamentoAvaliacoes: any ArmazenamentoAvaliacoes = UserDefaultsArmazenamentoAvaliacoes(),
        aoMudar: @escaping @MainActor () async -> Void = {}
    ) {
        self.init(
            buscarPainel: {
                let instante = agora()
                guard let de = calendario.date(byAdding: .day, value: -365, to: instante),
                      let ate = calendario.date(byAdding: .day, value: 365, to: instante) else {
                    throw ErroDaApi(codigo: .campoInvalido)
                }
                return try await api.painelEstabelecimento(id: estabelecimentoID, periodo: try Periodo(inicio: de, fim: ate))
            },
            confirmar: { try await api.confirmarCheckinManual(turnoID: $0) },
            reabrir: { try await api.reabrirPorAtraso(posicaoID: $0) },
            cancelarPosicao: { try await api.cancelarPosicao(id: $0, motivo: $1) },
            cancelarVaga: { try await api.cancelarVaga(id: $0, motivo: $1) },
            agora: agora,
            fila: fila,
            api: api,
            contaID: contaID,
            armazenamentoAvaliacoes: armazenamentoAvaliacoes,
            aoMudar: aoMudar
        )
    }

    public init(
        buscarPainel: @escaping @Sendable () async throws -> Painel,
        confirmar: @escaping @Sendable (UUID) async throws -> ResultadoRegistro,
        reabrir: @escaping @Sendable (UUID) async throws -> ResultadoCancelamento,
        cancelarPosicao: @escaping @Sendable (UUID, String) async throws -> ResultadoCancelamento = { _, _ in throw ErroDaApi(codigo: .desconhecido) },
        cancelarVaga: @escaping @Sendable (UUID, String) async throws -> VagaCancelada = { _, _ in throw ErroDaApi(codigo: .desconhecido) },
        agora: @escaping @Sendable () -> Date = Date.init,
        fila: (any FilaDeAcoes)? = nil,
        api: (any ApiCliente)? = nil,
        contaID: UUID? = nil,
        armazenamentoAvaliacoes: any ArmazenamentoAvaliacoes = UserDefaultsArmazenamentoAvaliacoes(),
        aoMudar: @escaping @MainActor () async -> Void = {}
    ) {
        self.buscarPainel = buscarPainel
        self.confirmar = confirmar
        self.reabrir = reabrir
        self.cancelarPosicao = cancelarPosicao
        self.cancelarVaga = cancelarVaga
        self.agora = agora
        self.fila = fila
        self.api = api
        self.contaID = contaID
        self.armazenamentoAvaliacoes = armazenamentoAvaliacoes
        self.aoMudar = aoMudar
    }

    // MARK: Leitura

    /// Guarda o resultado da última ação junto com o alvo dela, para o aviso só aparecer onde faz sentido.
    /// A mensagem só vale na tela que fez o pedido (`tela`, ver `telaAberta`): a resposta que chega depois de um aviso abrir
    /// outra não escreve por cima. O dado do painel entra sempre, porque é a verdade sobre o turno ou a vaga.
    private func registrar(_ novo: ResultadoDoAcompanhamento, vaga vagaID: UUID, posicao posicaoID: UUID?, naTela tela: Int) {
        guard tela == avisosVistos else { return }
        resultado = novo
        alvoDoResultado = (vagaID, posicaoID)
        origemDoResultado = vaga(id: vagaID)?.vaga.origem
    }

    /// O resultado da última ação, só se ela saiu da tela que pergunta. `vaga` é a vaga da tela (`nil` na
    /// lista de Minhas vagas, que mostra o último de qualquer vaga); `posicao`, o turno da tela do turno.
    /// Ação sobre a vaga inteira vale para todos os turnos dela; ação sobre uma posição vale só para o turno dela.
    public func resultadoParaAviso(vaga vagaID: UUID?, posicao posicaoID: UUID? = nil) -> ResultadoDoAcompanhamento? {
        guard let resultado, let alvo = alvoDoResultado else { return nil }
        guard let vagaID else { return resultado }
        guard alvo.vagaID == vagaID else { return nil }
        if let alvoPosicao = alvo.posicaoID, let posicaoID, alvoPosicao != posicaoID { return nil }
        return resultado
    }

    private var turnos: [TurnoAcompanhado] {
        (painel?.vagas ?? []).flatMap { vaga in
            vaga.posicoes.filter { $0.turnoID != nil }.map { TurnoAcompanhado(vaga: vaga.vaga, posicao: $0) }
        }
    }

    /// Check-ins manuais esperando confirmação, na ordem em que o painel os traz.
    public var pendentes: [TurnoAcompanhado] {
        let todos = turnos
        return (painel?.checkinsPendentes ?? []).compactMap { turnoID in todos.first { $0.posicao.turnoID == turnoID } }
    }

    /// Posições em atraso, da vaga que começou primeiro para a que começou depois.
    public var emAtraso: [TurnoAcompanhado] {
        turnos.filter { $0.posicao.estado == .confirmada && $0.posicao.emAtraso }
            .sorted { $0.vaga.periodo.inicio < $1.vaga.periodo.inicio }
    }

    public func turno(turnoID: UUID) -> TurnoAcompanhado? {
        turnos.first { $0.posicao.turnoID == turnoID }
    }

    public func vaga(id: UUID) -> VagaNoPainel? {
        painel?.vagas.first { $0.vaga.id == id }
    }

    private func pendenteNoPainel(_ turno: TurnoAcompanhado) -> Bool {
        guard let turnoID = turno.posicao.turnoID else { return false }
        return painel?.checkinsPendentes.contains(turnoID) ?? false
    }

    /// O check-in manual está pendente no painel, e o servidor não recusou este turno desde a
    /// última leitura.
    public func podeConfirmar(_ turno: TurnoAcompanhado) -> Bool {
        pendenteNoPainel(turno) && !recusadas.contains(turno.id)
    }

    /// Só o `em_atraso` do painel libera a reabertura: antes dos 15 minutos o botão não existe. Depois
    /// de uma recusa do servidor, também não, até o painel ser relido.
    public func podeReabrir(_ turno: TurnoAcompanhado) -> Bool {
        turno.posicao.estado == .confirmada && turno.posicao.emAtraso && !recusadas.contains(turno.id)
    }

    public func chegada(_ turno: TurnoAcompanhado) -> ChegadaDoProfissional {
        let posicao = turno.posicao
        if posicao.estado == .cancelada { return .cancelada }
        if pendenteNoPainel(turno) { return .manualPendente }
        if posicao.verificacao == .verificado { return .verificada }
        if posicao.verificacao == .naoVerificado { return .naoVerificada }
        if posicao.emAtraso { return .emAtraso }
        if let desde = posicao.aCaminhoEm { return .aCaminho(desde: desde) }
        return .aguardando
    }

    // MARK: Ações

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        defer { carregando = false }
        await lerCancelamentosNaFila()
        await carregarIdentidadeEEAvaliacoes()
        await carregarRecusasDaFila()
        await lerPainel(registrandoFalha: true)
    }

    public func carregarIdentidadeEEAvaliacoes() async {
        if contaID == nil, let api {
            contaID = try? await IdentidadeDaAvaliacao.obter(api: api, cache: fila as? any CacheLocal)
        }
        if let contaID {
            let pendentes = try? await fila?.pendentes()
            for acao in pendentes ?? [] where acao.tipo == .avaliacao && acao.contaID == contaID {
                if let turnoID = acao.turnoID, let resposta = acao.resposta {
                    avaliacoesLocais[turnoID] = resposta
                }
            }
        }
    }

    public func carregarRecusasDaFila(para turnoID: UUID? = nil) async {
        guard let fila else { return }
        let todas = (try? await fila.recusadas()) ?? []
        if let turnoID {
            recusasDaFila = todas.filter { $0.turnoID == turnoID }
        } else {
            recusasDaFila = todas
        }
    }

    public func fecharAvisoDaFila(id: UUID) async {
        guard let fila else { return }
        do {
            try await fila.reconhecerRecusa(id: id)
            recusasDaFila.removeAll { $0.id == id }
        } catch { /* Mantém o aviso se o reconhecimento não foi gravado. */ }
    }

    /// Uma releitura automática por vez, fora de `carregando`: os botões do turno continuam
    /// habilitados enquanto ela corre.
    private var atualizandoEmSilencio = false

    /// Atualização automática: só com o painel já lido. Não mexe em `carregando` e, se falhar, não
    /// marca a tela como desatualizada; o painel fica como estava. Com uma carga em voo, não faz nada.
    public func atualizarEmSilencio(para turnoID: UUID? = nil) async {
        guard painel != nil, !carregando, !atualizandoEmSilencio else { return }
        atualizandoEmSilencio = true
        defer { atualizandoEmSilencio = false }
        await carregarDaFila(para: turnoID)
    }

    public func carregarDaFila(para turnoID: UUID? = nil) async {
        await lerCancelamentosNaFila()
        await carregarIdentidadeEEAvaliacoes()
        await carregarRecusasDaFila(para: turnoID)
        await lerPainel(registrandoFalha: false)
    }

    /// Lê o painel e só o aplica se nenhuma ação respondeu enquanto a leitura estava em voo. Uma
    /// leitura que saiu antes da confirmação pode chegar depois dela com o estado antigo, e traria
    /// de volta a pendência que a tela acabou de tirar; nesse caso a resposta é descartada e o
    /// painel é lido de novo.
    @discardableResult
    private func lerPainel(registrandoFalha: Bool) async -> Bool {
        while true {
            let geracaoDaLeitura = geracao
            do {
                let novo = try await buscarPainel()
                guard geracaoDaLeitura == geracao else { continue }
                painel = novo
                falhouAoCarregar = false
                recusadas = []
                return true
            } catch {
                // Leitura cancelada (puxar para atualizar, tela que saiu) não é falha: o painel fica como estava.
                guard !Task.isCancelled else { return false }
                guard geracaoDaLeitura == geracao else { continue }
                if registrandoFalha { falhouAoCarregar = true }
                return false
            }
        }
    }

    /// O turno como o painel o traz agora: o que a tela guardou pode ser de antes de uma leitura.
    private func atual(_ turno: TurnoAcompanhado) -> TurnoAcompanhado? {
        turnos.first { $0.id == turno.id }
    }

    /// A tela de uma vaga ou de um turno foi montada, com `avisos` abertos até aqui. Se houve aviso desde a última tela,
    /// a pergunta de reabrir e a falha guardadas aqui eram de outra: saem, e a falha de um pedido feito lá não aparece depois.
    public func telaAberta(depoisDe avisos: Int) {
        guard avisos != avisosVistos else { return }
        avisosVistos = avisos
        falha = nil
        reaberturaEmConfirmacao = nil
    }

    /// Um toque: o turno sai dos pendentes e a presença fica verificada assim que o servidor responde.
    /// Só envia se o check-in ainda está pendente no painel de agora.
    public func confirmarPresenca(_ turno: TurnoAcompanhado) async {
        guard let turno = atual(turno), podeConfirmar(turno), let turnoID = turno.posicao.turnoID,
              !emAndamento.contains(turno.id) else { return }
        emAndamento.insert(turno.id)
        defer { emAndamento.remove(turno.id) }
        let tela = avisosVistos
        resultado = nil
        falha = nil
        do {
            let registro = try await confirmar(turnoID)
            geracao += 1
            aplicar(verificacao: registro.verificacao, aoTurno: turnoID)
            registrar(.presencaConfirmada, vaga: turno.vaga.id, posicao: turno.posicao.id, naTela: tela)
            await aoMudar()
        } catch let erro as ErroDaApi where erro.codigo == .checkinJaConfirmado || erro.codigo == .checkinPendente {
            // O painel estava velho: o check-in já nasceu verificado, ou deixou de existir.
            await relerDepoisDaRecusa(de: turno, falha: .situacaoMudou, naTela: tela)
        } catch {
            if tela == avisosVistos { falha = .api(error as? ErroDaApi ?? ErroDaApi(codigo: .desconhecido)) }
        }
    }

    /// Reabrir conta como falta e não tem volta: a tela pergunta antes.
    public func pedirReabertura(_ turno: TurnoAcompanhado) {
        guard let turno = atual(turno), podeReabrir(turno), !emAndamento.contains(turno.id) else { return }
        reaberturaEmConfirmacao = turno
    }

    public func desistirDaReabertura() {
        reaberturaEmConfirmacao = nil
    }

    /// Só reabre o turno que passou por `pedirReabertura` e que continua em atraso no painel de
    /// agora. O pedido é lido aqui, na hora do toque, e não dentro da tarefa: o alerta, ao fechar,
    /// chama `desistirDaReabertura` antes de a tarefa começar, e a reabertura confirmada se perderia.
    @discardableResult
    public func confirmarReabertura() -> Task<Void, Never>? {
        guard let pedido = reaberturaEmConfirmacao else { return nil }
        reaberturaEmConfirmacao = nil
        guard let turno = atual(pedido), podeReabrir(turno), !emAndamento.contains(turno.id) else { return nil }
        emAndamento.insert(turno.id)
        return Task { await reabrirConfirmado(turno) }
    }

    private func reabrirConfirmado(_ turno: TurnoAcompanhado) async {
        defer { emAndamento.remove(turno.id) }
        let tela = avisosVistos
        resultado = nil
        falha = nil
        do {
            let cancelamento = try await reabrir(turno.posicao.id)
            geracao += 1
            aplicar(cancelamento)
            registrar(cancelamento.reaberta ? .vagaReaberta : .faltaSemReabertura, vaga: turno.vaga.id, posicao: turno.posicao.id,
                      naTela: tela)
            // A leitura nova só confirma o que a tela já mostra; se falhar, o estado aplicado vale.
            await lerPainel(registrandoFalha: false)
            await aoMudar()
        } catch let erro as ErroDaApi where erro.codigo == .reaberturaAntesDaTolerancia {
            await relerDepoisDaRecusa(de: turno, falha: .antesDaTolerancia, naTela: tela)
        } catch let erro as ErroDaApi where erro.codigo == .posicaoNaoCancelavel {
            await relerDepoisDaRecusa(de: turno, falha: .situacaoMudou, naTela: tela)
        } catch {
            if tela == avisosVistos { falha = .api(error as? ErroDaApi ?? ErroDaApi(codigo: .desconhecido)) }
        }
    }

    // MARK: Cancelamento (#20)

    /// Só a posição confirmada, antes do fim previsto, e sem cancelamento já na fila deste
    /// aparelho. Depois do início ainda pode: a folha avisa que o turno fica descoberto.
    public func podeCancelar(_ turno: TurnoAcompanhado) -> Bool {
        _ = revisaoDoRelogio
        return turno.posicao.estado == .confirmada && turno.vaga.periodo.fim > agora()
            && !recusadas.contains(turno.id) && !cancelamentosNaFila.contains(turno.posicao.id)
    }

    /// A vaga que ainda não fechou: nem cancelada, nem encerrada, nem com o início já passado (RN12).
    public func podeCancelarVaga(_ vaga: VagaNoPainel) -> Bool {
        _ = revisaoDoRelogio
        return vaga.estado != .cancelada && vaga.estado != .encerrada && vaga.vaga.periodo.inicio > agora()
            && !cancelamentosNaFila.contains(vaga.vaga.id)
    }

    /// A folha de cancelamento de uma posição confirmada. O desfecho volta por `aplicar`.
    public func criarCancelamento(de turno: TurnoAcompanhado) -> CancelamentoViewModel? {
        guard let turno = atual(turno), podeCancelar(turno) else { return nil }
        let chamada = cancelarPosicao
        let posicaoID = turno.posicao.id
        telaDoPedido[posicaoID] = avisosVistos
        if let guardado = pedidoGuardado(posicaoID) { return guardado }
        let novo = CancelamentoViewModel(
            lado: .contratante, alvo: .posicao(id: posicaoID, turnoID: turno.posicao.turnoID), periodo: turno.vaga.periodo,
            relogio: RelogioDaFuncao(funcao: agora), fila: fila,
            leitor: api, executar: { .posicao(try await chamada(posicaoID, $0)) },
            aoConcluir: { [weak self] in
                self?.aplicar($0, alvoID: posicaoID, vagaID: turno.vaga.id, naTela: self?.telaDoPedido[posicaoID])
            },
            origem: turno.vaga.origem
        )
        cancelamentos[posicaoID] = novo
        return novo
    }

    /// A folha de cancelamento da vaga inteira.
    public func criarCancelamento(da vaga: VagaNoPainel) -> CancelamentoViewModel? {
        guard let vaga = self.vaga(id: vaga.vaga.id), podeCancelarVaga(vaga) else { return nil }
        let chamada = cancelarVaga
        let vagaID = vaga.vaga.id
        telaDoPedido[vagaID] = avisosVistos
        if let guardado = pedidoGuardado(vagaID) { return guardado }
        let novo = CancelamentoViewModel(
            lado: .contratante, alvo: .vaga(id: vagaID), periodo: vaga.vaga.periodo, relogio: RelogioDaFuncao(funcao: agora), fila: fila,
            leitor: api, executar: { .vaga(try await chamada(vagaID, $0)) },
            aoConcluir: { [weak self] in
                self?.aplicar($0, alvoID: vagaID, vagaID: vagaID, naTela: self?.telaDoPedido[vagaID])
            }
        )
        cancelamentos[vagaID] = novo
        return novo
    }

    /// O cancelamento pedido para cada posição ou vaga, e a tela que o pediu por último (ver `telaAberta`).
    private var cancelamentos: [UUID: CancelamentoViewModel] = [:]
    private var telaDoPedido: [UUID: Int] = [:]

    /// O pedido em andamento, com falha ou aceito. "Na fila" nunca: quem sabe é a fila.
    private func pedidoGuardado(_ alvoID: UUID) -> CancelamentoViewModel? {
        switch cancelamentos[alvoID]?.estado {
        case .pronto?, .concluido(.naFila)?, nil: nil
        default: cancelamentos[alvoID]
        }
    }

    /// As falhas a dizer na tela: a do turno mostra a dele e a da vaga; a da vaga, todas as dela. Cada uma fica
    /// enquanto dá para cancelar, até a pessoa fechar: a limpeza de `telaAberta` é só do que não tem alvo.
    func cancelamentosComFalha(vaga vagaID: UUID?, posicao posicaoID: UUID?) -> [CancelamentoViewModel] {
        guard let vagaID, let vaga = vaga(id: vagaID) else { return [] }
        let posicoes = turnos.filter { $0.vaga.id == vagaID && (posicaoID == nil || $0.id == posicaoID) && podeCancelar($0) }.map(\.id)
        return (posicoes + (podeCancelarVaga(vaga) ? [vagaID] : [])).compactMap(pedidoGuardado).filter {
            if case .falha = $0.estado { true } else { false }
        }
    }

    func dispensarCancelamento(_ alvoID: UUID) { cancelamentos[alvoID] = nil }

    /// O que a folha devolveu entra no painel da tela na hora; a releitura só confirma. Sem rede, a
    /// posição ou a vaga fica marcada para a tela não oferecer cancelar de novo.
    public func aplicar(_ desfecho: DesfechoDoCancelamento, alvoID: UUID, vagaID: UUID, naTela: Int? = nil) {
        let tela = naTela ?? avisosVistos
        if tela == avisosVistos { falha = nil }
        switch desfecho {
        case let .posicao(cancelamento):
            geracao += 1
            aplicar(cancelamento)
            registrar(.posicaoCancelada(reaberta: cancelamento.reaberta), vaga: vagaID, posicao: alvoID, naTela: tela)
        case .vaga:
            geracao += 1
            aplicarCancelamentoDaVaga(vagaID)
            registrar(.vagaCancelada, vaga: vagaID, posicao: nil, naTela: tela)
        case .naFila:
            cancelamentosNaFila.insert(alvoID)
            // `alvoID` é a vaga, quando o cancelamento é da vaga inteira, ou a posição.
            registrar(.cancelamentoNaFila, vaga: vagaID, posicao: alvoID == vagaID ? nil : alvoID, naTela: tela)
            return
        }
        releituraAposCancelamento = Task {
            await lerPainel(registrandoFalha: false)
            await aoMudar()
        }
    }

    /// A releitura disparada pelo último cancelamento aplicado; os testes esperam por ela.
    public private(set) var releituraAposCancelamento: Task<Void, Never>?

    /// Posições ou vagas cujo cancelamento espera na fila offline deste aparelho.
    private var cancelamentosNaFila: Set<UUID> = []

    /// Lê a fila: o cancelamento guardado sem rede continua valendo depois que a tela reabre.
    public func lerCancelamentosNaFila() async {
        guard let fila, let acoes = try? await fila.pendentes() else { return }
        // Sem conta anotada o reenvio não alcança o pedido: ele não impede pedir de novo.
        cancelamentosNaFila = Set(acoes.filter {
            ($0.tipo == .cancelamentoPosicao || $0.tipo == .cancelamentoVaga) && $0.contaID != nil
        }.compactMap(\.alvoID))
    }

    // MARK: Avaliação (#22)

    /// O contratante pode avaliar após o fim previsto do turno e com presença verificada (RN07 / #22).
    /// A posição vem `confirmada` até o agendador passá-la a `cumprida`, minutos depois do fim
    /// (contrato, `Turno.estado`): as duas valem, senão a avaliação só existiria nesses minutos.
    public func podeAvaliar(_ turno: TurnoAcompanhado) -> Bool {
        _ = revisaoDoRelogio
        return elegivelParaAvaliar(turno) && turno.vaga.periodo.fim <= agora()
    }

    /// Tudo o que a avaliação exige, menos o fim previsto.
    private func elegivelParaAvaliar(_ turno: TurnoAcompanhado) -> Bool {
        turno.posicao.turnoID != nil
            && (turno.posicao.estado == .confirmada || turno.posicao.estado == .cumprida)
            && turno.posicao.cancelamento == nil
            && turno.posicao.verificacao == .verificado
    }

    /// Quando a avaliação libera (o `fim` previsto), enquanto isso ainda está no futuro e a presença
    /// já está verificada. O painel não traz o check-out, então vale a presença verificada. A tela
    /// mostra "A avaliação libera às HH:mm" no lugar do cartão.
    public func liberacaoDaAvaliacao(_ turno: TurnoAcompanhado) -> Date? {
        _ = revisaoDoRelogio
        guard elegivelParaAvaliar(turno), !jaAvaliado(turno) else { return nil }
        let fim = turno.vaga.periodo.fim
        return fim > agora() ? fim : nil
    }

    func conferirORelogio() { revisaoDoRelogio &+= 1 }

    /// Com a tela aberta, "Cancelar posição" some no fim do turno e "Cancelar vaga" no início dela, sem toque.
    func acompanharORelogio(dormir: @Sendable (TimeInterval) async -> Void = { try? await Task.sleep(for: .seconds($0)) }) async {
        await ReleituraDoRelogio.acompanhar(
            marcos: { (painel?.vagas ?? []).flatMap { [$0.vaga.periodo.inicio, $0.vaga.periodo.fim] } },
            agora: agora, dormir: dormir, reler: conferirORelogio
        )
    }

    /// Espera o `fim` previsto com a tela aberta e então reavalia `podeAvaliar` e relê o painel, para
    /// o cartão aparecer sem reabrir o turno. Cancelada com a tela (`.task`). `dormir` existe para o
    /// teste não esperar de verdade.
    public func aguardarLiberacaoDaAvaliacao(
        _ turno: TurnoAcompanhado,
        dormir: @Sendable (TimeInterval) async -> Void = { try? await Task.sleep(for: .seconds($0)) }
    ) async {
        let espera = turno.vaga.periodo.fim.timeIntervalSince(agora())
        guard espera > 0 else { return }
        await dormir(espera)
        guard !Task.isCancelled else { return }
        revisaoDoRelogio += 1
        _ = await lerPainel(registrandoFalha: false)
    }

    public func jaAvaliado(_ turno: TurnoAcompanhado) -> Bool {
        guard let turnoID = turno.posicao.turnoID else { return false }
        if avaliacoesLocais[turnoID] != nil { return true }
        guard let contaID else { return false }
        return armazenamentoAvaliacoes.jaRegistrada(para: turnoID, contaID: contaID)
    }

    public func respostaAvaliacao(_ turno: TurnoAcompanhado) -> Bool? {
        guard let turnoID = turno.posicao.turnoID else { return nil }
        if let local = avaliacoesLocais[turnoID] { return local }
        guard let contaID else { return nil }
        return armazenamentoAvaliacoes.resposta(para: turnoID, contaID: contaID)
    }

    public func criarAvaliacaoViewModel(para turno: TurnoAcompanhado, api clienteAlternativo: (any ApiCliente)? = nil) -> AvaliacaoTurnoViewModel? {
        guard podeAvaliar(turno), let turnoID = turno.posicao.turnoID, let apiCliente = clienteAlternativo ?? api else { return nil }
        guard let idDaConta = contaID else { return nil }
        if let existente = avaliacoesViewModels[turnoID] { return existente }
        let novo = AvaliacaoTurnoViewModel(
            turnoID: turnoID,
            contaID: idDaConta,
            turno: nil,
            api: apiCliente,
            fila: fila,
            armazenamento: armazenamentoAvaliacoes,
            relogio: RelogioDaFuncao(funcao: agora),
            pergunta: TextosDoProfissional.Avaliacao.perguntaContratante,
            explicacao: TextosDoProfissional.Avaliacao.explicacaoContratante,
            aoAvaliar: { [weak self] avaliacao in
                self?.avaliacoesLocais[turnoID] = avaliacao.resposta
            },
            aoEnfileirar: { [weak self] resposta in
                self?.avaliacoesLocais[turnoID] = resposta
            }
        )
        avaliacoesViewModels[turnoID] = novo
        return novo
    }

    // MARK: Ajuda e avaliação

    private var ajudas: [UUID: SuporteTurnoViewModel] = [:]

    /// A mesma por turno enquanto há o que mostrar: o envio, a falha ou o protocolo.
    func criarAjuda(de turno: TurnoAcompanhado, api: (any ApiCliente)?) -> SuporteTurnoViewModel {
        if let envio = ajudas[turno.id], envio.guardaEnvio { return envio }
        let nova = SuporteTurnoViewModel(dados: ContextoSuporteTurno(turnoAcompanhado: turno), api: api)
        ajudas[turno.id] = nova
        return nova
    }

    func falhaDaAjuda(_ turno: TurnoAcompanhado) -> String? { ajudas[turno.id]?.falhaDoEnvio }
    func dispensarFalhaDaAjuda(_ turno: TurnoAcompanhado) { ajudas[turno.id]?.dispensarFalha() }
    func faltaOEmailDaAjuda(_ turno: TurnoAcompanhado) -> Bool { ajudas[turno.id]?.faltaEnviarOEmail == true }

    private func avaliacaoEmCurso(_ turno: TurnoAcompanhado) -> AvaliacaoTurnoViewModel? {
        turno.posicao.turnoID.flatMap { avaliacoesViewModels[$0] }
    }

    func falhaDaAvaliacao(_ turno: TurnoAcompanhado) -> String? {
        jaAvaliado(turno) ? nil : avaliacaoEmCurso(turno)?.falhaDoEnvio
    }

    func dispensarFalhaDaAvaliacao(_ turno: TurnoAcompanhado) { avaliacaoEmCurso(turno)?.dispensarFalha() }

    // MARK: Estado local

    /// Sobe a cada resposta do servidor a uma ação, aceita ou recusada: as leituras que saíram antes
    /// dela não valem mais.
    private var geracao = 0
    /// Posições cuja ação o servidor recusou e que ainda não foram relidas: o painel da tela está
    /// velho para elas, e a ação não é oferecida de novo até a próxima leitura que der certo.
    private var recusadas: Set<UUID> = []

    /// O servidor recusou porque o painel da tela estava velho. Só a releitura conserta a tela; se
    /// ela falhar, `falhouAoCarregar` avisa que o que aparece está desatualizado.
    private func relerDepoisDaRecusa(de turno: TurnoAcompanhado, falha: FalhaDoAcompanhamento, naTela tela: Int) async {
        geracao += 1
        recusadas.insert(turno.id)
        if tela == avisosVistos { self.falha = falha }
        await lerPainel(registrandoFalha: true)
    }

    private func aplicar(verificacao: Verificacao, aoTurno turnoID: UUID) {
        guard let atual = painel else { return }
        painel = Painel(
            estabelecimentoID: atual.estabelecimentoID,
            vagas: atual.vagas.map { vaga in
                Self.copia(vaga, posicoes: vaga.posicoes.map { posicao in
                    posicao.turnoID == turnoID ? Self.copia(posicao, verificacao: verificacao) : posicao
                })
            },
            checkinsPendentes: atual.checkinsPendentes.filter { $0 != turnoID }
        )
    }

    private func aplicar(_ cancelamento: ResultadoCancelamento) {
        guard let atual = painel else { return }
        painel = Painel(
            estabelecimentoID: atual.estabelecimentoID,
            vagas: atual.vagas.map { vaga in
                guard vaga.posicoes.contains(where: { $0.id == cancelamento.posicaoID }) else { return vaga }
                var posicoes = vaga.posicoes.map { posicao in
                    posicao.id == cancelamento.posicaoID ? Self.copia(posicao, estado: .cancelada, emAtraso: false) : posicao
                }
                if let nova = cancelamento.novaPosicaoID {
                    posicoes.append(PosicaoNoPainel(id: nova, estado: .aberta, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false))
                }
                return Self.copia(vaga, posicoes: posicoes)
            },
            checkinsPendentes: atual.checkinsPendentes
        )
    }

    /// Como `cancelar_vaga` deixa o painel: a vaga `cancelada`, sem alerta nem candidatos pendentes,
    /// e cada posição aberta ou confirmada passa a `cancelada`, guardando de quem era (RN12).
    private func aplicarCancelamentoDaVaga(_ vagaID: UUID) {
        guard let atual = painel else { return }
        painel = Painel(
            estabelecimentoID: atual.estabelecimentoID,
            vagas: atual.vagas.map { vaga in
                guard vaga.vaga.id == vagaID else { return vaga }
                let posicoes = vaga.posicoes.map { posicao in
                    posicao.estado == .aberta || posicao.estado == .confirmada
                        ? Self.copia(posicao, estado: .cancelada, emAtraso: false) : posicao
                }
                return Self.copia(vaga, posicoes: posicoes, estado: .cancelada)
            },
            checkinsPendentes: atual.checkinsPendentes
        )
    }

    private static func copia(_ vaga: VagaNoPainel, posicoes: [PosicaoNoPainel], estado: EstadoVaga? = nil) -> VagaNoPainel {
        VagaNoPainel(
            vaga: vaga.vaga, modo: vaga.modo, estado: estado ?? vaga.estado, oculta: vaga.oculta,
            alertaVagaVazia: estado == .cancelada ? false : vaga.alertaVagaVazia,
            candidatosPendentes: estado == .cancelada ? 0 : vaga.candidatosPendentes, posicoes: posicoes
        )
    }

    private static func copia(
        _ posicao: PosicaoNoPainel,
        estado: EstadoPosicao? = nil,
        verificacao: Verificacao? = nil,
        emAtraso: Bool? = nil,
        checkinEm: Date? = nil,
        checkinTipo: TipoRegistro? = nil,
        checkinConfirmadoEm: Date? = nil,
        cancelamento: CancelamentoDaPosicao? = nil
    ) -> PosicaoNoPainel {
        PosicaoNoPainel(
            id: posicao.id,
            estado: estado ?? posicao.estado,
            profissional: posicao.profissional,
            turnoID: posicao.turnoID,
            verificacao: verificacao ?? posicao.verificacao,
            emAtraso: emAtraso ?? posicao.emAtraso,
            aCaminhoEm: posicao.aCaminhoEm,
            checkinEm: checkinEm ?? posicao.checkinEm,
            checkinTipo: checkinTipo ?? posicao.checkinTipo,
            checkinConfirmadoEm: checkinConfirmadoEm ?? posicao.checkinConfirmadoEm,
            checkinConfirmadoPor: posicao.checkinConfirmadoPor,
            cancelamento: cancelamento ?? posicao.cancelamento
        )
    }
}
