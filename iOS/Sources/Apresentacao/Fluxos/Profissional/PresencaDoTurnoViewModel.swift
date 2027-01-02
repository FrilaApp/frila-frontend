import Foundation
import FrilaDominio
import Observation

/// Check-in e check-out de um turno (#17, RF13, RN22). A localização é lida só no toque; o app mede
/// a distância até o ponto da vaga e manda só a distância, com o instante do toque. Sem GPS que
/// sirva, a saída é o registro manual. Sem rede, a ação entra na fila offline (#111).
@MainActor @Observable
public final class PresencaDoTurnoViewModel {
    public enum Registro: String, Equatable, Sendable {
        case checkin
        case checkout
    }

    /// Por que o GPS não serviu. Em todos os casos a tela oferece o registro manual.
    public enum MotivoSemGPS: Equatable, Sendable {
        case permissaoNegada
        case localizacaoAproximada
        /// Falha da leitura ou os 10 segundos esgotados sem posição.
        case semSinal
        case imprecisa
        /// Só no check-in: a mais de 200 m. O check-out não tem teto de distância.
        case longe(distanciaMetros: Int)
        /// A tela abriu sem rede e o ponto da vaga não chegou: não há o que medir.
        case enderecoIndisponivel
    }

    public enum Etapa: Equatable, Sendable {
        case parada
        /// Explicação antes do pedido de permissão do sistema.
        case explicando(Registro)
        case lendo(Registro)
        case enviando(Registro)
        case semGPS(Registro, MotivoSemGPS)
    }

    public struct RegistroFeito: Equatable, Sendable {
        public let instante: Date
        public let distanciaMetros: Int?
        /// Check-in sem prova do GPS: depende da confirmação do contratante.
        public let manual: Bool

        public init(instante: Date, distanciaMetros: Int?, manual: Bool) {
            self.instante = instante
            self.distanciaMetros = distanciaMetros
            self.manual = manual
        }
    }

    public enum Situacao: Equatable, Sendable {
        case naoFeito
        /// Guardado na fila deste aparelho; sobe quando a conexão voltar, com o instante do toque.
        case naFila(RegistroFeito)
        case registrado(RegistroFeito)
    }

    public let turno: Turno
    public private(set) var etapa: Etapa = .parada
    public private(set) var checkin: Situacao
    public private(set) var checkout: Situacao
    public private(set) var verificacao: Verificacao
    public private(set) var mensagemDeErro: String?
    /// A última permissão de localização que o app viu, para avisar antes do toque quando só a
    /// aproximada foi concedida. `nil` até a primeira leitura.
    public private(set) var permissaoDaLocalizacao: PermissaoDeLocalizacao?
    /// A chave `checkin_por_codigo` do servidor, já lida (`carregarRecursos`). Desligada, nada do código aparece.
    public private(set) var checkinPorCodigoLigado = false
    /// `codigo_disponivel` do `fazer_checkin` deste turno, guardado por turno (também depois de fechar o app);
    /// `nil` enquanto o app não o viu. Só `true` abre a leitura do código.
    public private(set) var codigoDisponivel: Bool?
    /// O caminho do código fechou para este turno (`codigo_bloqueado` `encerrado`): vale a confirmação manual da casa.
    public private(set) var caminhoDoCodigoEncerrado = false

    /// A conta de demonstração (revisão da Apple) não tem a janela do check-out: o servidor a isenta de
    /// `privado.exigir_janela_checkout`, e o botão não some para ela.
    public private(set) var isentoDaJanela: Bool

    private let api: any ApiCliente
    private let localizacao: any LeitorDeLocalizacao
    private let fila: (any FilaDeAcoes)?
    private let relogio: any Relogio
    private let telemetria: RegistradorDeTelemetria?
    private let cache: CacheDeLeituras?
    private let aoRegistrar: @MainActor () -> Void
    private let prazoDoPedidoDePermissao: Duration
    /// Os recursos do servidor, lidos só na hora de montar o check-in com leitura de GPS. Os `sinais` do
    /// check-in por código só saem com `checkinPorCodigo` ligado (0.2.68); por padrão, desligado.
    private let recursos: @Sendable () async -> RecursosDoApp
    /// Os recursos, lidos uma vez por abertura da tela do turno (os `sinais` e as telas do código usam a mesma leitura).
    private var recursosLidos: RecursosDoApp?
    private var pontoDaVaga: Coordenada?
    private var toque: Date?
    /// A sessão do toque: o registro pertence a ela.
    private var sessaoDoToque: LeituraDaSessao = .semSessao
    /// O toque em curso pede para renovar uma chegada que já existia, e não a primeira chegada.
    private var renovando = false
    /// A tela do turno voltou com o toque em curso e o que ele pedia já feito: nada mais sai por ele.
    private var toqueSuperado = false
    /// De qual registro é a `mensagemDeErro`, para ela sair quando o turno lido já o traz.
    private var registroDaFalha: Registro?
    private var jaEmitiuCheckinConcluido = false
    private var jaEmitiuCheckoutConcluido = false
    private var jaEmitiuEnfileiramento = false

    public init(
        turno: Turno,
        api: any ApiCliente,
        localizacao: any LeitorDeLocalizacao,
        fila: (any FilaDeAcoes)? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        pontoDaVaga: Coordenada? = nil,
        aoRegistrar: @escaping @MainActor () -> Void = {},
        telemetria: RegistradorDeTelemetria? = nil,
        cache: CacheDeLeituras? = nil,
        recursos: (@Sendable () async -> RecursosDoApp)? = nil,
        isentoDaJanela: Bool = false,
        prazoDoPedidoDePermissao: Duration = RegraDePresenca.prazoDoPedidoDePermissao
    ) {
        self.isentoDaJanela = isentoDaJanela
        self.prazoDoPedidoDePermissao = prazoDoPedidoDePermissao
        if let recursos {
            self.recursos = recursos
        } else {
            let cliente = api
            self.recursos = { @Sendable in
                (try? await cliente.configuracaoDoApp())?.recursos ?? .desligados
            }
        }
        self.cache = cache
        self.turno = turno
        self.api = api
        self.localizacao = localizacao
        self.fila = fila
        #if DEBUG
        self.relogio = RelogioAdiantadoNoComeco.seOTestePedir(relogio)
        #else
        self.relogio = relogio
        #endif
        self.pontoDaVaga = pontoDaVaga
        self.aoRegistrar = aoRegistrar
        self.telemetria = telemetria ?? RegistradorDeTelemetria(api: api)
        checkin = turno.checkin.map { .registrado(RegistroFeito(instante: $0.instante, distanciaMetros: $0.distanciaMetros, manual: $0.tipo == .manual)) } ?? .naoFeito
        checkout = turno.checkout.map { .registrado(RegistroFeito(instante: $0.instante, distanciaMetros: $0.distanciaMetros, manual: false)) } ?? .naoFeito
        verificacao = turno.verificacao
        chegadaConfirmada = turno.checkin != nil
        codigoDisponivel = cache?.codigoDisponivel(turnoID: turno.id)
        caminhoDoCodigoEncerrado = cache?.caminhoDoCodigoEncerrado(turnoID: turno.id) ?? false
    }

    /// Lê a chave do servidor uma vez e a guarda: `checkin_por_codigo` liga os sinais e as telas do código.
    public func carregarRecursos() async {
        checkinPorCodigoLigado = await recursosDoApp().checkinPorCodigo
    }

    private func recursosDoApp() async -> RecursosDoApp {
        if let recursosLidos { return recursosLidos }
        let lidos = await recursos()
        recursosLidos = lidos
        return lidos
    }

    /// Check-in feito e ainda pendente, com a chave ligada e o servidor dizendo que o caminho do código está
    /// aberto (`codigo_disponivel == true`; sem o valor, nada se oferece): a tela oferece a leitura do código
    /// da casa, ao lado do aviso de que a casa também pode confirmar a chegada.
    public var podeLerOCodigo: Bool {
        guard checkinPorCodigoLigado, verificacao == .pendente, codigoDisponivel == true, !caminhoDoCodigoEncerrado else { return false }
        if case .registrado = checkin { return true }
        return false
    }

    /// A validação deu certo: a presença fica verificada pelo código, e a tela do turno é relida.
    public func aoValidarOCodigo(_ registro: ResultadoRegistro) {
        verificacao = registro.verificacao
        checkin = .registrado(RegistroFeito(instante: registro.registradoEm, distanciaMetros: nil, manual: false))
        aoRegistrar()
    }

    /// `checkin_ja_confirmado`: outra leitura ou a casa chegou antes. Relê o turno, que já vem verificado.
    public func aoJaVerificadoPeloCodigo() { aoRegistrar() }

    /// O caminho do código fechou: some a leitura, e fica a confirmação manual da casa.
    public func aoEncerrarOCaminhoDoCodigo() {
        caminhoDoCodigoEncerrado = true
        cache?.guardarCaminhoDoCodigoEncerrado(turnoID: turno.id)
    }

    /// A distância até o ponto da vaga, medida agora, para a validação do código. `nil` sem posição
    /// (permissão que não é a precisa, GPS sem sinal, ponto da vaga indisponível): o servidor valida e marca
    /// o turno de confiança baixa. A imprecisão da leitura não desconta, como no servidor.
    public func medirDistanciaParaOCodigo() async -> Int? {
        guard await localizacao.permissao() == .aoUsarPrecisa, let ponto = await pontoDaVagaOuBuscar() else { return nil }
        guard let leitura = try? await localizacao.lerUmaVez(
            tempoLimite: RegraDePresenca.tempoLimiteDaLeitura, precisaoSuficienteMetros: RegraDePresenca.precisaoHorizontalMaximaMetros
        ) else { return nil }
        return Int(leitura.coordenada.distancia(emMetrosDe: ponto).rounded())
    }

    /// A leitura do código deste turno, com a medição da distância ligada ao leitor de localização.
    public func criarValidacaoDoCodigo() -> ValidacaoDoCodigoViewModel {
        ValidacaoDoCodigoViewModel(turnoID: turno.id, api: api, medirDistancia: { [weak self] in await self?.medirDistanciaParaOCodigo() })
    }

    public var ocupado: Bool {
        switch etapa {
        case .lendo, .enviando: true
        case .parada, .explicando, .semGPS: false
        }
    }

    /// A chegada pendente pode renovar a proximidade no servidor, mesmo sem código disponível
    /// no cache ou depois dos 900 s de frescor. Uma ação ainda na fila não vira outro toque.
    /// Quando o servidor já liberou o código da casa (`podeLerOCodigo`), "Tentar o GPS de novo" some: a
    /// tela oferece um só caminho para confirmar a chegada. Se o cache expirar, o botão volta sozinho.
    public var podeRenovarChegada: Bool {
        guard checkinPorCodigoLigado, verificacao == .pendente,
              case .registrado = checkin, !podeLerOCodigo else { return false }
        return isentoDaJanela || dentroDaJanelaDoCheckin
    }

    public var podeFazerCheckin: Bool {
        (checkin == .naoFeito && (isentoDaJanela || dentroDaJanelaDoCheckin)) || podeRenovarChegada
    }

    private var dentroDaJanelaDoCheckin: Bool {
        let agora = agora
        return agora >= RegraDePresenca.aberturaDoCheckin(inicioPrevisto: turno.vaga.periodo.inicio)
            && agora <= turno.vaga.periodo.fim
    }

    /// O check-in abre 60 minutos antes do início previsto do turno. Antes disso o botão fica
    /// desabilitado e a tela exibe aviso informativo (LOJA-M2). A conta de demonstração não espera, como no servidor.
    public var checkinAntecipadoDemais: Bool {
        checkin == .naoFeito && !isentoDaJanela && agora < RegraDePresenca.aberturaDoCheckin(inicioPrevisto: turno.vaga.periodo.inicio)
    }

    private var turnoComecou: Bool { agora >= turno.vaga.periodo.inicio }

    /// O check-out vem depois do check-in, mesmo que o check-in ainda esteja na fila: a fila sai na
    /// ordem dos toques. Do início previsto (antes dele o servidor recusa) até o fim previsto + 60 min,
    /// exceto para a conta de demonstração.
    public var podeFazerCheckout: Bool {
        guard checkin != .naoFeito, checkout == .naoFeito else { return false }
        if isentoDaJanela { return true }
        // O limite não tem folga. Os 2 minutos que o servidor tolera são só para o toque de um relógio adiantado.
        return turnoComecou && !RegraDePresenca.prazoDoCheckoutEncerrado(fimPrevisto: turno.vaga.periodo.fim, agora: agora)
    }

    // MARK: Prazo dos registros guardados

    /// Muda a cada releitura do relógio: é o que faz a tela recalcular o prazo, que pode passar ou voltar (relógio
    /// acertado). Nada fica marcado: o prazo é sempre o do relógio e dos registros de agora.
    private var releituraDoRelogio = 0
    /// O relógio, para o que a tela calcula a partir dele: ler daqui faz a tela recalcular a cada releitura.
    private var agora: Date {
        _ = releituraDoRelogio
        return relogio.agora
    }
    /// O servidor já tem a chegada, mesmo com um envio de check-in ainda na fila: a resposta se perdeu e o turno foi
    /// relido, ou o envio guardado é a renovação da proximidade.
    private var chegadaConfirmada = false

    private var chegadaNoServidor: Bool {
        if case .registrado = checkin { true } else { chegadaConfirmada }
    }

    /// Até quando o registro guardado neste aparelho precisa chegar ao servidor. `nil` sem ele na fila, na renovação de uma
    /// chegada já registrada e na conta de demonstração, que o servidor não recusa. Sem a chegada no servidor, a saída só
    /// entra se a chegada entrar antes: vale o limite da chegada.
    public func limiteGuardado(_ registro: Registro) -> Date? {
        guard !isentoDaJanela else { return nil }
        let daChegada = RegraDePresenca.limiteDoCheckin(fimPrevisto: turno.vaga.periodo.fim)
        switch registro {
        case .checkin:
            return estaNaFila(checkin) && !chegadaNoServidor ? daChegada : nil
        case .checkout:
            guard estaNaFila(checkout) else { return nil }
            return chegadaNoServidor ? RegraDePresenca.limiteDoCheckout(fimPrevisto: turno.vaga.periodo.fim) : daChegada
        }
    }

    public var limitesGuardados: [Date] { [limiteGuardado(.checkin), limiteGuardado(.checkout)].compactMap(\.self) }

    public func prazoGuardadoEncerrado(_ registro: Registro) -> Bool {
        guard let limite = limiteGuardado(registro) else { return false }
        return agora > limite
    }

    /// Relê o relógio. A tela chama ao voltar do segundo plano e quando o relógio do aparelho é acertado.
    func conferirPrazos() {
        releituraDoRelogio &+= 1
    }

    /// Enquanto a tela do turno está aberta, relê o relógio em passos curtos, e na hora certa quando a próxima mudança
    /// está perto: o check-in abre, o turno começa, o check-in e o check-out fecham, o prazo do que está na fila passa (os
    /// limites guardados são o fim e o fim + 60 min), ou volta, com o relógio acertado. Quem chama cancela ao sair da tela,
    /// e a espera cancelada não mexe em nada.
    func acompanharORelogio(dormir: @Sendable (TimeInterval) async -> Void = { try? await Task.sleep(for: .seconds($0)) }) async {
        let periodo = turno.vaga.periodo
        let marcos = [RegraDePresenca.aberturaDoCheckin(inicioPrevisto: periodo.inicio), periodo.inicio, periodo.fim,
                      RegraDePresenca.limiteDoCheckout(fimPrevisto: periodo.fim)]
        await ReleituraDoRelogio.acompanhar(marcos: { marcos }, agora: { relogio.agora }, dormir: dormir, reler: conferirPrazos)
    }

    /// A tela diz à presença se a conta é a de demonstração (o app só sabe pelo e-mail da conta).
    public func definir(isentoDaJanela: Bool) {
        self.isentoDaJanela = isentoDaJanela
    }

    /// Puxar para atualizar: o que o servidor já sabe do turno passa para a presença. Só avança: um
    /// registro que está na fila de envio não é trocado, e um check-in ou check-out já feito não some
    /// porque a leitura veio sem ele.
    public func aplicar(turnoLido lido: Turno) {
        // Uma leitura mais antiga que chega depois não desfaz a presença já resolvida, nem o registro que veio com ela.
        let atrasada = verificacao != .pendente && lido.verificacao == .pendente
        if !atrasada { verificacao = lido.verificacao }
        if lido.checkin != nil { chegadaConfirmada = true }
        if let registro = lido.checkin, !atrasada, !estaNaFila(checkin) {
            checkin = .registrado(RegistroFeito(instante: registro.instante, distanciaMetros: registro.distanciaMetros, manual: registro.tipo == .manual))
        }
        if let registro = lido.checkout, !estaNaFila(checkout) {
            checkout = .registrado(RegistroFeito(instante: registro.instante, distanciaMetros: registro.distanciaMetros, manual: false))
        }
        descartarSuperado()
    }

    /// A tela do turno apareceu com o turno que acabou de ser lido, e esta presença pode vir de outra tela dele: o que o
    /// servidor já tem entra, sem desfazer o que se sabe aqui, e o que ficou para trás sai.
    public func retomar(turnoLido lido: Turno) {
        aplicar(turnoLido: lido)
        // A chave do servidor volta a ser lida, como em toda tela nova do turno.
        recursosLidos = nil
        switch etapa {
        case let .lendo(registro), let .enviando(registro):
            // O toque ainda válido segue, com a hora dele.
            if !aindaFalta(registro) { toqueSuperado = true }
        case .explicando:
            // A explicação é de um toque que ficou para trás: na volta, o toque é outro, com a hora dele.
            etapa = .parada
        case let .semGPS(registro, _) where !pode(registro):
            etapa = .parada
        case .parada, .semGPS:
            break
        }
    }

    /// O que o toque pediu ainda não está feito. Não olha o relógio: o toque já valeu na hora dele.
    private func aindaFalta(_ registro: Registro) -> Bool {
        switch registro {
        case .checkin: renovando ? verificacao == .pendente : checkin == .naoFeito
        case .checkout: checkout == .naoFeito
        }
    }

    /// A explicação, o pedido de escolha ou a falha de um registro que o turno já traz sai da tela.
    private func descartarSuperado() {
        switch etapa {
        case let .explicando(registro) where !aindaFalta(registro): etapa = .parada
        case let .semGPS(registro, _) where !aindaFalta(registro): etapa = .parada
        default: break
        }
        if let registro = registroDaFalha, !aindaFalta(registro) { mensagemDeErro = nil }
    }

    /// Check-in manual já no servidor, à espera do contratante (`confirmar_checkin_manual`).
    public var aguardandoConfirmacao: Bool {
        guard case let .registrado(feito) = checkin else { return false }
        return feito.manual && verificacao == .pendente
    }

    /// Com a localização aproximada concedida, o app avisa antes do toque que vai pedir a precisa:
    /// sem ela não há como medir os 200 m do check-in (RN22, decisão A11 da PO).
    public var pedePrecisaoAntes: Bool {
        permissaoDaLocalizacao == .aoUsarAproximada && etapa == .parada && (podeFazerCheckin || podeFazerCheckout)
    }

    /// Relê a permissão do sistema. A tela chama ao abrir e quando o app volta dos Ajustes.
    public func atualizarPermissaoDaLocalizacao() async {
        permissaoDaLocalizacao = await localizacao.permissao()
    }

    /// O ponto vem do detalhe da vaga, que a tela do turno já carrega; `meus_turnos` não o traz.
    public func definir(pontoDaVaga: Coordenada) {
        self.pontoDaVaga = pontoDaVaga
    }

    /// O que ficou na fila num toque anterior volta a aparecer como pendente ao reabrir a tela.
    public func restaurarPendentes() async {
        guard let fila, let pendentes = try? await fila.pendentes() else { return }
        let recusadas = (try? await fila.recusadas(incluirReconhecidas: true)) ?? []
        let entradaSaiu = !pendentes.contains { $0.tipo == .checkin && $0.turnoID == turno.id }
        let saidaSaiu = !pendentes.contains { $0.tipo == .checkout && $0.turnoID == turno.id }
        // Ausência na fila não prova recusa: o servidor pode ter aceitado esse registro.
        if (entradaSaiu && estaNaFila(checkin)) || (saidaSaiu && estaNaFila(checkout)) {
            let atualizado = try? await api.meusTurnos().first { $0.id == turno.id }
            if let atualizado { verificacao = atualizado.verificacao }
            if atualizado?.checkin != nil { chegadaConfirmada = true }
            if entradaSaiu, case .naFila = checkin {
                if let registro = atualizado?.checkin {
                    checkin = .registrado(.init(instante: registro.instante, distanciaMetros: registro.distanciaMetros, manual: registro.tipo == .manual))
                } else if recusadas.contains(where: { $0.tipo == .checkin && $0.turnoID == turno.id }) {
                    checkin = .naoFeito
                }
            }
            if saidaSaiu, case .naFila = checkout {
                if let registro = atualizado?.checkout {
                    checkout = .registrado(.init(instante: registro.instante, distanciaMetros: registro.distanciaMetros, manual: false))
                } else if recusadas.contains(where: { $0.tipo == .checkout && $0.turnoID == turno.id }) {
                    checkout = .naoFeito
                }
            }
            // Sem leitura nem recusa confirmada, conserva a indicação local até poder conferir.
        }
        for acao in pendentes where acao.turnoID == turno.id {
            let feito = RegistroFeito(instante: acao.instanteDoToque, distanciaMetros: acao.distanciaMetros, manual: acao.distanciaMetros == nil)
            switch acao.tipo {
            case .checkin where checkin == .naoFeito: checkin = .naFila(feito)
            case .checkout where checkout == .naoFeito: checkout = .naFila(feito)
            default: break
            }
        }
        descartarSuperado()
    }

    private func estaNaFila(_ situacao: Situacao) -> Bool {
        if case .naFila = situacao { return true }
        return false
    }

    /// Toque em "Fazer check-in" ou "Fazer check-out". O instante do registro é o deste toque.
    public func iniciar(_ registro: Registro) async {
        guard !ocupado, pode(registro) else { return }
        mensagemDeErro = nil
        toque = relogio.agora
        sessaoDoToque = api.sessaoDaAcao()
        renovando = registro == .checkin && checkin != .naoFeito
        toqueSuperado = false
        // Ocupado antes do primeiro `await`: o segundo toque de um toque duplo para na guarda acima.
        etapa = .lendo(registro)
        if registro == .checkin {
            await telemetria?.registrar(.checkinTentado, turnoID: turno.id)
        }
        if await localizacao.permissao() == .naoDeterminada {
            etapa = .explicando(registro)
        } else {
            await lerEEnviar(registro)
        }
    }

    /// Toque em "Continuar" na explicação: só aqui o sistema pergunta pela permissão "ao usar".
    public func continuarComPermissao() async {
        guard case let .explicando(registro) = etapa else { return }
        // A explicação pode ter ficado aberta: a hora que vale é a deste toque, se o registro ainda couber.
        guard pode(registro) else {
            etapa = .parada
            registroDaFalha = registro
            // Com o código da casa já liberado, a renovação não cabe por outro motivo, e o botão dele está na tela.
            mensagemDeErro = renovando && podeLerOCodigo ? nil : TextosDoProfissional.Presenca.foraDaJanela
            return
        }
        toque = relogio.agora
        etapa = .lendo(registro)
        // O alerta é do sistema e pode ficar sem resposta: passado o prazo segue o caminho sem GPS (a
        // permissão que continua indecisa cai em `semGPS`), e "Tentar o GPS de novo" vale a resposta de depois.
        let leitor = localizacao
        _ = await executarComPrazo(prazoDoPedidoDePermissao) { await leitor.pedirPermissao() }
        await lerEEnviar(registro)
    }

    /// Nova tentativa pelo GPS depois de uma falha. É um toque novo, com instante novo.
    public func tentarGPSDeNovo() async {
        guard case let .semGPS(registro, _) = etapa else { return }
        etapa = .parada
        await iniciar(registro)
    }

    /// Check-in manual, ou saída sem localização: vai sem distância, com o instante deste toque.
    public func registrarSemGPS() async {
        guard case let .semGPS(registro, _) = etapa, pode(registro) else { return }
        mensagemDeErro = nil
        sessaoDoToque = api.sessaoDaAcao()
        toqueSuperado = false
        await enviar(registro, distanciaMetros: nil, toque: relogio.agora)
    }

    public func cancelar() {
        guard !ocupado else { return }
        etapa = .parada
    }

    private func pode(_ registro: Registro) -> Bool {
        switch registro {
        case .checkin: podeFazerCheckin
        case .checkout: podeFazerCheckout
        }
    }

    private func lerEEnviar(_ registro: Registro) async {
        guard let toque else { return }
        // O turno pode ter sido relido com a leitura em curso: a falha que ele superou não aparece.
        defer { descartarSuperado() }
        etapa = .lendo(registro)
        // Sem o ponto da vaga não há distância para medir: o GPS nem é ligado.
        guard let ponto = await pontoDaVagaOuBuscar() else {
            etapa = .semGPS(registro, .enderecoIndisponivel)
            return
        }
        var permissao = await localizacao.permissao()
        if permissao == .aoUsarAproximada {
            permissao = await localizacao.pedirPrecisaoTemporaria(chave: RegraDePresenca.chaveDaPrecisaoTemporaria)
        }
        permissaoDaLocalizacao = permissao
        switch permissao {
        case .naoDeterminada, .negada:
            etapa = .semGPS(registro, .permissaoNegada)
            return
        case .aoUsarAproximada:
            etapa = .semGPS(registro, .localizacaoAproximada)
            return
        case .aoUsarPrecisa:
            break
        }

        let leitura: LeituraDeLocalizacao
        do {
            leitura = try await localizacao.lerUmaVez(
                tempoLimite: RegraDePresenca.tempoLimiteDaLeitura,
                precisaoSuficienteMetros: RegraDePresenca.precisaoHorizontalMaximaMetros
            )
        } catch {
            etapa = .semGPS(registro, error == .permissaoNegada ? .permissaoNegada : .semSinal)
            return
        }
        guard leitura.precisaoHorizontalMetros <= RegraDePresenca.precisaoHorizontalMaximaMetros else {
            etapa = .semGPS(registro, .imprecisa)
            return
        }
        // A coordenada morre aqui: daqui em diante só existe a distância, inteira, em metros.
        let distancia = Int(leitura.coordenada.distancia(emMetrosDe: ponto).rounded())
        if registro == .checkin, distancia > RegraDePresenca.distanciaMaximaDoCheckinMetros {
            etapa = .semGPS(registro, .longe(distanciaMetros: distancia))
            return
        }
        await enviar(registro, distanciaMetros: distancia, toque: toque, leitura: leitura)
    }

    private func pontoDaVagaOuBuscar() async -> Coordenada? {
        if let pontoDaVaga { return pontoDaVaga }
        let api = self.api
        let vagaID = turno.vaga.id
        let buscar: @Sendable () async throws -> Vaga = { try await api.detalheDaVaga(id: vagaID) }
        let vaga = if let cache { try? await cache.detalhe(id: vagaID, buscar: buscar) } else { try? await buscar() }
        pontoDaVaga = vaga?.ponto
        return pontoDaVaga
    }

    /// Os sinais da leitura, só no check-in com leitura e com a chave `checkin_por_codigo` ligada. Sem a
    /// chave, nada é coletado nem enviado: o corpo do check-in é o de hoje.
    private func sinais(de leitura: LeituraDeLocalizacao?, para registro: Registro) async -> SinaisDoCheckin? {
        guard registro == .checkin, let leitura, await recursosDoApp().checkinPorCodigo else { return nil }
        return SinaisDoCheckin(leitura: leitura)
    }

    private func enviar(_ registro: Registro, distanciaMetros: Int?, toque: Date, leitura: LeituraDeLocalizacao? = nil) async {
        etapa = .enviando(registro)
        registroDaFalha = registro
        defer {
            etapa = .parada
            descartarSuperado()
        }
        guard case let .aberta(sessao) = sessaoDoToque else {
            mensagemDeErro = TextosDoProfissional.Presenca.falhaAoEnviar
            return
        }
        do {
            let sinaisDoToque = await sinais(de: leitura, para: registro)
            // Depois das esperas e antes de mandar: o que o turno já traz não sai de novo.
            guard !toqueSuperado else { return }
            let resultado = try await SessaoDaAcao.$esperada.withValue(sessao) { () async throws -> ResultadoRegistro in
                switch registro {
                case .checkin: try await api.fazerCheckin(turnoID: turno.id, distanciaMetros: distanciaMetros, registradoEm: toque, sinais: sinaisDoToque)
                case .checkout: try await api.fazerCheckout(turnoID: turno.id, distanciaMetros: distanciaMetros, registradoEm: toque)
                }
            }
            // O servidor é quem diz o que ficou gravado: reenviar devolve o registro anterior.
            let feito = RegistroFeito(instante: resultado.registradoEm, distanciaMetros: resultado.distanciaMetros, manual: resultado.tipo == .manual)
            switch registro {
            case .checkin:
                checkin = .registrado(feito)
                codigoDisponivel = resultado.codigoDisponivel
                cache?.guardar(codigoDisponivel: resultado.codigoDisponivel, turnoID: turno.id)
                if !jaEmitiuCheckinConcluido {
                    jaEmitiuCheckinConcluido = true
                    await telemetria?.registrar(.checkinConcluido, turnoID: turno.id, ocorridoEm: feito.instante)
                }
            case .checkout:
                checkout = .registrado(RegistroFeito(instante: feito.instante, distanciaMetros: feito.distanciaMetros, manual: false))
                if !jaEmitiuCheckoutConcluido {
                    jaEmitiuCheckoutConcluido = true
                    await telemetria?.registrar(.checkoutConcluido, turnoID: turno.id, ocorridoEm: feito.instante)
                }
            }
            verificacao = resultado.verificacao
            _ = try? await fila?.aplicar(.resolverRecusas(AcaoPendente(
                tipo: registro == .checkin ? .checkin : .checkout, turnoID: turno.id,
                instanteDoToque: toque, chave: UUID()
            )), da: sessao, lendo: api)
            aoRegistrar()
        } catch is SessaoDaAcaoRecusada {
            mensagemDeErro = TextosDoProfissional.Presenca.falhaAoEnviar
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            await guardarNaFila(registro, distanciaMetros: distanciaMetros, toque: toque, sessao: sessao)
        } catch let erro as ErroDaApi {
            mensagemDeErro = Self.mensagem(erro, em: registro)
        } catch {
            mensagemDeErro = TextosDoProfissional.Presenca.falhaAoEnviar
        }
    }

    private func guardarNaFila(_ registro: Registro, distanciaMetros: Int?, toque: Date, sessao: SessaoDaAcao) async {
        // Superado enquanto o pedido esperava a resposta: não há o que reenviar.
        guard !toqueSuperado else { return }
        guard let fila else {
            mensagemDeErro = TextosDoProfissional.Lista.semConexaoMensagem
            return
        }
        // A saída guardada antes de a chegada entrar fica ligada a essa tentativa: a recusa dela é que explica a sua.
        let entradaID = registro == .checkout && !chegadaNoServidor ? await entradaNaFila(fila) : nil
        let acao = AcaoPendente(
            tipo: registro == .checkin ? .checkin : .checkout,
            turnoID: turno.id,
            instanteDoToque: toque,
            chave: UUID(),
            distanciaMetros: distanciaMetros,
            janelaAbreEm: registro == .checkin
                ? RegraDePresenca.aberturaDoCheckin(inicioPrevisto: turno.vaga.periodo.inicio)
                : turno.vaga.periodo.inicio,
            entradaID: entradaID
        )
        do {
            guard try await fila.aplicar(.guardar(acao), da: sessao, lendo: api) else {
                mensagemDeErro = TextosDoProfissional.Presenca.falhaAoGuardar
                return
            }
            if !jaEmitiuEnfileiramento {
                jaEmitiuEnfileiramento = true
                await telemetria?.registrar(.acaoEnfileiradaOffline, turnoID: turno.id, ocorridoEm: toque)
            }
        } catch {
            mensagemDeErro = TextosDoProfissional.Presenca.falhaAoGuardar
            return
        }
        let feito = RegistroFeito(instante: toque, distanciaMetros: distanciaMetros, manual: distanciaMetros == nil)
        switch registro {
        case .checkin:
            if case .registrado = checkin { chegadaConfirmada = true }
            checkin = .naFila(feito)
        case .checkout: checkout = .naFila(feito)
        }
    }

    /// O check-in deste turno à espera de envio. Sem um só, não há como dizer de qual a saída depende.
    private func entradaNaFila(_ fila: any FilaDeAcoes) async -> UUID? {
        let entradas = ((try? await fila.pendentes()) ?? []).filter { $0.tipo == .checkin && $0.turnoID == turno.id }
        return entradas.count == 1 ? entradas[0].id : nil
    }

    private static func mensagem(_ erro: ErroDaApi, em registro: Registro) -> String {
        switch erro.codigo {
        case .foraDaJanela where registro == .checkout && erro.detalhes == "antes_do_inicio":
            TextosDoProfissional.Presenca.checkoutAntesDoInicio
        case .foraDaJanela: TextosDoProfissional.Presenca.foraDaJanela
        case .registroNoFuturo: TextosDoProfissional.Presenca.relogioAdiantado
        default: MensagemDoErroAPI.texto(erro)
        }
    }
}

#if DEBUG
/// Só para teste de tela (`-FRILA_PRESENCA_ADIANTADA_POR <segundos>`): o relógio da presença começa um dia adiantado e é
/// acertado depois desses segundos, sem toque nem aviso do sistema.
private struct RelogioAdiantadoNoComeco: Relogio {
    let certo: any Relogio
    let acerto: Date

    var agora: Date {
        let agora = certo.agora
        return agora < acerto ? agora.addingTimeInterval(24 * 60 * 60) : agora
    }

    static func seOTestePedir(_ relogio: any Relogio) -> any Relogio {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: "-FRILA_PRESENCA_ADIANTADA_POR"), argumentos.indices.contains(indice + 1),
              let segundos = TimeInterval(argumentos[indice + 1]) else { return relogio }
        return RelogioAdiantadoNoComeco(certo: relogio, acerto: relogio.agora.addingTimeInterval(segundos))
    }
}
#endif
