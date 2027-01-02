import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// Segura a resposta do painel até o teste soltar.
private actor PortaDoPainel {
    private var presos: [CheckedContinuation<Void, Never>] = []

    func passar() async {
        await withCheckedContinuation { presos.append($0) }
    }

    /// Com limite: se o pedido não sair, o teste falha em vez de ficar parado.
    func aguardarChegada() async -> Bool {
        for _ in 0..<200 where presos.isEmpty {
            try? await Task.sleep(for: .milliseconds(10))
        }
        return !presos.isEmpty
    }

    func soltar() {
        presos.forEach { $0.resume() }
        presos = []
    }
}

/// O painel responde como o teste mandar, e a lista de chamadas pode deixar de responder.
private final class ApiComPainel: ApiClienteEncaminhador, @unchecked Sendable {
    enum RespostaDoPainel: Equatable { case doServidor, comQuemAceitou, com(VagaNoPainel), semAVaga, semResposta, demorada }

    private let trava = NSLock()
    private var _painel: RespostaDoPainel
    private var _listaFalha = false
    private var _porta: PortaDoPainel?
    private var _leiturasDoPainel = 0
    var porta: PortaDoPainel? {
        get { trava.withLock { _porta } }
        set { trava.withLock { _porta = newValue } }
    }
    var leiturasDoPainel: Int { trava.withLock { _leiturasDoPainel } }
    var painel: RespostaDoPainel {
        get { trava.withLock { _painel } }
        set { trava.withLock { _painel = newValue } }
    }
    var listaFalha: Bool {
        get { trava.withLock { _listaFalha } }
        set { trava.withLock { _listaFalha = newValue } }
    }

    init(_ painel: RespostaDoPainel) {
        _painel = painel
        super.init(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu))
    }

    override func minhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> [ChamadaResumo] {
        if listaFalha { throw ErroDaApi(codigo: .semRede) }
        return try await super.minhasChamadas(estado: estado, cursor: cursor, limite: limite)
    }

    override func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel {
        // A resposta é a que valia quando o pedido saiu, mesmo que chegue depois.
        let modo = painel
        trava.withLock { _leiturasDoPainel += 1 }
        if let porta { await porta.passar() }
        if modo == .semResposta { throw ErroDaApi(codigo: .semRede) }
        if modo == .demorada { try await Task.sleep(for: .seconds(30)) }
        let lido = try await super.painelEstabelecimento(id: id, periodo: periodo)
        switch modo {
        case let .com(vaga):
            return Painel(estabelecimentoID: id, vagas: [vaga], checkinsPendentes: [])
        case .semAVaga:
            return Painel(estabelecimentoID: id, vagas: [], checkinsPendentes: [])
        case .comQuemAceitou:
            let noTurno = PosicaoNoPainel(id: UUID(), estado: .confirmada, profissional: nil, turnoID: UUID(),
                                          verificacao: .pendente, emAtraso: false)
            return Painel(estabelecimentoID: id, vagas: lido.vagas.map {
                VagaNoPainel(vaga: $0.vaga, modo: $0.modo, estado: $0.estado, alertaVagaVazia: false,
                             candidatosPendentes: 0, posicoes: [noTurno])
            }, checkinsPendentes: [])
        case .doServidor, .semResposta, .demorada:
            return lido
        }
    }
}

/// "Aceita" é a resposta que a chamada teve. Sem o painel, a tela não diz que quem aceitou continua no turno.
@Suite("Chamada aceita só vale com o painel lido", .timeLimit(.minutes(1)))
@MainActor
struct ChamadaAceitaSemConferirTests {
    private let vagaID = UUID(uuidString: "c1000000-0000-0000-0000-000000000006")!

    /// A vaga como Minhas vagas a tinha lido antes: quem aceitou ainda no turno.
    private func vagaAntiga(_ api: ApiComPainel) async throws -> (casa: UUID, vaga: VagaNoPainel) {
        let depois = api.painel
        api.painel = .comQuemAceitou
        defer { api.painel = depois }
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let periodo = try Periodo(inicio: Date.now.addingTimeInterval(-86_400), fim: Date.now.addingTimeInterval(30 * 86_400))
        let painel = try await api.painelEstabelecimento(id: casa.id, periodo: periodo)
        return (casa.id, try #require(painel.vagas.first { $0.vaga.id == vagaID }))
    }

    private func porMinhasVagas(
        _ api: ApiComPainel, prazo: Duration = .seconds(8)
    ) async throws -> AcompanharChamadasViewModel {
        let (casa, vaga) = try await vagaAntiga(api)
        return AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa, api: api, prazoDoPainel: prazo)
    }

    @Test("Com o painel antigo em mãos e a pessoa já fora, vale o que o painel diz agora")
    func painelAntigoComQuemSaiu() async throws {
        let api = ApiComPainel(.doServidor)
        let vm = try await porMinhasVagas(api)

        await vm.carregar()

        #expect(vm.quemAceitouSaiu)
        #expect(vm.posicaoSemNinguem)
        #expect(!vm.confirmacaoNaoConferida)
    }

    @Test("O painel antigo nunca vale como conferência quando a leitura falha ou passa do prazo",
          arguments: [false, true])
    func painelAntigoSemLeitura(demorada: Bool) async throws {
        let api = ApiComPainel(demorada ? .demorada : .semResposta)
        let vm = try await porMinhasVagas(api, prazo: .milliseconds(50))

        await vm.carregar()

        #expect(vm.confirmacaoNaoConferida)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
    }

    @Test("Por Minhas vagas, a lista falha e volta: a chamada não volta a valer sem o painel",
          arguments: [false, true])
    func listaFalhaEVolta(pessoaSaiu: Bool) async throws {
        let api = ApiComPainel(pessoaSaiu ? .doServidor : .semResposta)
        let vm = try await porMinhasVagas(api)
        api.listaFalha = true
        await vm.carregar()

        api.listaFalha = false
        await vm.tentarDeNovo()

        #expect(vm.temChamadaAceita)
        #expect(vm.confirmacaoNaoConferida == !pessoaSaiu)
        #expect(vm.posicaoSemNinguem == pessoaSaiu)
    }

    @Test("A posição que caiu pela casa ou por atraso não deixa a chamada em destaque",
          arguments: [CausaDoCancelamento.estabelecimento, .reaberturaPorAtraso, .noShowSemCheckin])
    func quedaPorOutraCausa(causa: CausaDoCancelamento) async throws {
        let api = ApiComPainel(.doServidor)
        let (_, antiga) = try await vagaAntiga(api)
        let caiu = PosicaoNoPainel(id: UUID(), estado: .cancelada, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false,
                                   cancelamento: CancelamentoDaPosicao(causa: causa, falta: false, motivo: nil, canceladaEm: .now))
        api.painel = .com(VagaNoPainel(vaga: antiga.vaga, modo: antiga.modo, estado: antiga.estado, alertaVagaVazia: false,
                                       candidatosPendentes: 0, posicoes: [caiu]))

        let vm = await aberta(api)

        #expect(vm.posicaoSemNinguem)
        #expect(!vm.quemAceitouSaiu)
        #expect(!vm.confirmacaoNaoConferida)
    }

    private func posicao(_ estado: EstadoPosicao, de pessoa: UUID?, causa: CausaDoCancelamento? = nil) -> PosicaoNoPainel {
        let perfil = pessoa.map {
            PerfilPublico(id: $0, tipo: .profissional, nome: "Pessoa sintética",
                          reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0))
        }
        return PosicaoNoPainel(
            id: UUID(), estado: estado, profissional: perfil, turnoID: nil, verificacao: nil, emAtraso: false,
            cancelamento: causa.map { CancelamentoDaPosicao(causa: $0, falta: false, motivo: nil, canceladaEm: .now) }
        )
    }

    private func mesmaVaga(_ vaga: VagaNoPainel, com posicoes: [PosicaoNoPainel]) -> VagaNoPainel {
        VagaNoPainel(vaga: vaga.vaga, modo: vaga.modo, estado: vaga.estado, alertaVagaVazia: false,
                     candidatosPendentes: 0, posicoes: posicoes)
    }

    @Test("Com outra pessoa no lugar, a chamada de quem saiu deixa o destaque",
          arguments: [false, true, nil] as [Bool?])
    func outraPessoaNoLugar(aMesma: Bool?) async throws {
        let api = ApiComPainel(.doServidor)
        let (_, antiga) = try await vagaAntiga(api)
        let daChamada = try #require(try await api.minhasChamadas(estado: nil, cursor: nil, limite: 20)
            .first { $0.vagaID == vagaID })
        let noTurno: UUID? = aMesma.map { $0 ? daChamada.profissionalID : UUID() }
        api.painel = .com(mesmaVaga(antiga, com: [posicao(.confirmada, de: noTurno)]))

        let vm = await aberta(api)

        #expect(vm.outraPessoaNoTurno(daChamada) == (aMesma == false))
    }

    @Test("No detalhe, sem a leitura o cartão não diz que quem aceitou saiu")
    func cartaoSemLeitura() async throws {
        let api = ApiComPainel(.doServidor)
        let (_, antiga) = try await vagaAntiga(api)
        let comSaida = mesmaVaga(antiga, com: [posicao(.cancelada, de: nil, causa: .profissional)])

        #expect(TextosMinhasVagas.estadoDoDetalhe(comSaida).0 == TextosChamadaDireta.quemAceitouSaiu)
        #expect(TextosMinhasVagas.estadoDoDetalhe(comSaida, semLeitura: true).0.isEmpty)
    }

    @Test("Enquanto lê o painel, a chamada não aparece como certa")
    func enquantoLe() async throws {
        let api = ApiComPainel(.comQuemAceitou)
        let vm = try await porMinhasVagas(api)
        let porta = PortaDoPainel()
        api.porta = porta

        let leitura = Task { await vm.carregar() }
        #expect(await porta.aguardarChegada())
        #expect(vm.carregando)
        #expect(vm.confirmacaoNaoConferida)

        await porta.soltar()
        await leitura.value
        #expect(!vm.confirmacaoNaoConferida)
    }

    @Test("A resposta atrasada não troca a mais nova, nem a vaga antiga troca a conferida")
    func respostaAtrasada() async throws {
        let api = ApiComPainel(.comQuemAceitou)
        let vm = try await porMinhasVagas(api)
        let (_, antiga) = try await vagaAntiga(api)
        let porta = PortaDoPainel()
        api.porta = porta
        let primeira = Task { await vm.carregar() }
        #expect(await porta.aguardarChegada())

        api.porta = nil
        api.painel = .doServidor
        await vm.carregar()
        #expect(vm.quemAceitouSaiu)

        await porta.soltar()
        await primeira.value
        vm.atualizar(vaga: antiga)

        #expect(vm.quemAceitouSaiu)
        #expect(!vm.confirmacaoNaoConferida)
        #expect(!vm.carregando)
    }

    @Test("Tentar novamente com uma leitura em voo não abre outra")
    func toqueRepetido() async throws {
        let api = ApiComPainel(.comQuemAceitou)
        let vm = try await porMinhasVagas(api)
        let antes = api.leiturasDoPainel
        let porta = PortaDoPainel()
        api.porta = porta
        let primeira = Task { await vm.tentarDeNovo() }
        #expect(await porta.aguardarChegada())

        api.porta = nil
        await vm.tentarDeNovo()
        await porta.soltar()
        await primeira.value

        #expect(api.leiturasDoPainel == antes + 1)
    }

    private func aberta(_ api: ApiComPainel) async -> AcompanharChamadasViewModel {
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, api: api)
        await vm.carregar()
        return vm
    }

    @Test("Sem o painel, a chamada aceita leva o aviso", arguments: [false, true])
    func semOPainel(respondeSemAVaga: Bool) async {
        let vm = await aberta(ApiComPainel(respondeSemAVaga ? .semAVaga : .semResposta))

        #expect(vm.temChamadaAceita)
        #expect(vm.confirmacaoNaoConferida)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
        #expect(vm.erro == nil, "a lista de chamadas vale; só a confirmação ficou por conferir")
    }

    @Test("O painel lido mostra quem aceitou no turno: sem aviso")
    func comQuemAceitouNoTurno() async {
        let vm = await aberta(ApiComPainel(.comQuemAceitou))

        #expect(!vm.confirmacaoNaoConferida)
        #expect(!vm.quemAceitouSaiu)
    }

    @Test("O painel lido mostra que quem aceitou saiu: a tela diz isso, e não o aviso")
    func comQuemAceitouFora() async {
        let vm = await aberta(ApiComPainel(.doServidor))

        #expect(vm.quemAceitouSaiu)
        #expect(!vm.confirmacaoNaoConferida)
    }

    @Test("A leitura seguinte que dá certo tira o aviso")
    func releituraTiraOAviso() async {
        let api = ApiComPainel(.semResposta)
        let vm = await aberta(api)
        #expect(vm.confirmacaoNaoConferida)

        api.painel = .comQuemAceitou
        await vm.carregar()

        #expect(!vm.confirmacaoNaoConferida)
    }

    @Test("Sem conseguir ler de novo, o que se sabia da saída não abre as saídas")
    func saidasFechamSemLeitura() async throws {
        let api = ApiComPainel(.doServidor)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let periodo = try Periodo(inicio: Date.now.addingTimeInterval(-86_400), fim: Date.now.addingTimeInterval(30 * 86_400))
        let painel = try await api.painelEstabelecimento(id: casa.id, periodo: periodo)
        let vaga = try #require(painel.vagas.first { $0.vaga.id == vagaID })
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa.id, api: api)
        await vm.carregar()
        #expect(vm.podePublicarParaTodos)

        api.listaFalha = true
        await vm.carregar()

        #expect(vm.confirmacaoNaoConferida)
        #expect(!vm.quemAceitouSaiu)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
    }

    @Test("A lista que deixa de responder volta a pôr o aviso")
    func listaSemResposta() async {
        let api = ApiComPainel(.comQuemAceitou)
        let vm = await aberta(api)

        api.listaFalha = true
        await vm.carregar()

        #expect(vm.temChamadaAceita)
        #expect(vm.confirmacaoNaoConferida)
    }
}

/// D30: quem aceitou a chamada saiu. A posição reabre sem ser oferecida a ninguém (RN12), e a casa precisa das duas saídas.
@Suite("Vaga de chamada direta sem ninguém")
@MainActor
struct VagaDeChamadaSemNinguemTests {
    private let vagaID = UUID(uuidString: "c1000000-0000-0000-0000-000000000006")!

    /// Anota os pedidos de chamada e devolve, em ordem, os erros dados.
    private final class ApiQueAnota: ApiClienteEncaminhador, @unchecked Sendable {
        private let trava = NSLock()
        private var erros: [ErroDaApi]
        private var _pedidos: [PedidoChamada] = []
        var pedidos: [PedidoChamada] { trava.withLock { _pedidos } }

        init(base: ApiClienteEmMemoria, erros: [ErroDaApi] = []) {
            self.erros = erros
            super.init(base: base)
        }

        override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
            let erro: ErroDaApi? = trava.withLock {
                _pedidos.append(pedido)
                return erros.isEmpty ? nil : erros.removeFirst()
            }
            if let erro { throw erro }
            return try await super.chamarProfissional(pedido)
        }
    }

    private func casaEVaga(_ api: any ApiCliente) async throws -> (UUID, VagaNoPainel) {
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let periodo = try Periodo(inicio: Date.now.addingTimeInterval(-86_400), fim: Date.now.addingTimeInterval(30 * 86_400))
        let painel = try await api.painelEstabelecimento(id: casa.id, periodo: periodo)
        return (casa.id, try #require(painel.vagas.first { $0.vaga.id == vagaID }))
    }

    /// A mesma vaga com outra causa e outro horário.
    private func vaga(_ vaga: VagaNoPainel, causa: CausaDoCancelamento, inicioEm: TimeInterval) throws -> VagaNoPainel {
        let inicio = Date.now.addingTimeInterval(inicioEm)
        let resumo = VagaResumo(id: vaga.vaga.id, funcao: vaga.vaga.funcao, local: vaga.vaga.local,
                                regiaoAdministrativa: vaga.vaga.regiaoAdministrativa,
                                periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(6 * 3600)),
                                valor: vaga.vaga.valor, origem: .chamadaDireta)
        let caiu = PosicaoNoPainel(id: UUID(), estado: .cancelada, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false,
                                   cancelamento: CancelamentoDaPosicao(causa: causa, falta: false, motivo: nil, canceladaEm: .now))
        let aberta = PosicaoNoPainel(id: UUID(), estado: .aberta, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false)
        return VagaNoPainel(vaga: resumo, modo: .urgencia, estado: .publicada, alertaVagaVazia: false, candidatosPendentes: 0,
                            posicoes: [caiu, aberta])
    }

    @Test("Com quem aceitou fora, a casa pode publicar para todos e chamar outra pessoa")
    func asDuasSaidas() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu)
        let (casa, vaga) = try await casaEVaga(api)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa, api: api)
        #expect(!vm.podePublicarParaTodos, "antes de ler as chamadas, pode haver uma aberta")
        await vm.carregar()
        #expect(vm.quemAceitouSaiu)
        #expect(vm.podePublicarParaTodos)
        #expect(vm.podeChamarOutraPessoa)

        await vm.publicarParaTodos()
        #expect(vm.vagaPublicadaNovaID != nil)
        #expect(!vm.podePublicarParaTodos)
    }

    @Test("Chamada aceita com a pessoa ainda na vaga não abre as saídas")
    func aceitaDeVerdade() async throws {
        let api = ApiComPainel(.comQuemAceitou)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, api: api)
        await vm.carregar()
        #expect(vm.temChamadaAceita)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
    }

    @Test("A chamada nova vai pelo id da vaga, sem os termos, e a vaga passa a esperar a resposta")
    func chamaOutraPessoa() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu))
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        await outra.carregar()
        guard case let .conteudo(equipe) = outra.estado, let pessoa = equipe.first else {
            Issue.record("a equipe de confiança tem alguém para chamar")
            return
        }
        await outra.chamar(pessoa.id)
        #expect(outra.enviada)
        let pedido = try #require(api.pedidos.first)
        #expect(pedido.vagaID == vagaID)
        #expect(pedido.trabalho == nil)

        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: vaga, estabelecimentoID: casa, api: api)
        await vm.chamadaEnviada()
        #expect(vm.temChamadaAberta)
        #expect(!vm.podePublicarParaTodos)
        #expect(!vm.podeChamarOutraPessoa)
        #expect(TextosMinhasVagas.estadoDoDetalhe(vaga, esperandoResposta: true).0 == "Aguardando resposta")
    }

    @Test("Resposta perdida repete a chave; recusa definitiva solta")
    func chaveDaChamada() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu),
                              erros: [ErroDaApi(codigo: .semRede), ErroDaApi(codigo: .limiteDeChamadas), ErroDaApi(codigo: .limiteDeChamadas)])
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        let pessoa = UUID()
        for _ in 0..<3 { await outra.chamar(pessoa) }
        let chaves = api.pedidos.map(\.chave)
        #expect(chaves[0] == chaves[1])
        #expect(chaves[1] != chaves[2])
        #expect(outra.erro == TextosChamadaDireta.limite)
        #expect(!outra.enviada)
    }

    @Test("A terceira chamada em sete dias só sai depois do aviso lido, com a mesma chave")
    func recorrencia() async throws {
        let api = ApiQueAnota(base: ApiClienteEmMemoria(cenario: .chamadaAceitaESaiu), erros: [ErroDaApi(codigo: .recorrenciaNaoConfirmada)])
        let (casa, vaga) = try await casaEVaga(api)
        let outra = ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: casa, api: api)
        await outra.carregar()
        guard case let .conteudo(equipe) = outra.estado, let pessoa = equipe.first else {
            Issue.record("a equipe de confiança tem alguém para chamar")
            return
        }
        await outra.chamar(pessoa.id)
        #expect(outra.pedeConfirmacaoDeRecorrencia)
        #expect(!outra.enviada)
        await outra.confirmarRecorrencia()
        #expect(outra.enviada)
        #expect(api.pedidos.map(\.confirmoRecorrencia) == [false, true])
        #expect(Set(api.pedidos.map(\.chave)).count == 1)
    }

    @Test("O prazo de cada saída segue o servidor", arguments: [
        (CausaDoCancelamento.profissional, 30 * 3600.0, true, true),
        (.estabelecimento, 30 * 3600.0, true, true),
        (.profissional, 3600.0, true, false),
        (.profissional, -3600.0, false, false),
        (.reaberturaPorAtraso, -3600.0, true, false),
        (.reaberturaPorAtraso, -5.5 * 3600, false, false),
    ])
    func prazos(causa: CausaDoCancelamento, inicioEm: TimeInterval, publica: Bool, chama: Bool) async throws {
        let api = ApiComPainel(.doServidor)
        let (casa, original) = try await casaEVaga(api)
        let montada = try vaga(original, causa: causa, inicioEm: inicioEm)
        api.painel = .com(montada)
        let vm = AcompanharChamadasViewModel(vagaID: vagaID, vaga: montada, estabelecimentoID: casa, api: api)
        await vm.carregar()
        #expect(vm.podePublicarParaTodos == publica)
        #expect(vm.podeChamarOutraPessoa == chama)
    }
}
