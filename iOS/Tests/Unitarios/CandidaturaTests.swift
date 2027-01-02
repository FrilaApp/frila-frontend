import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private func vagaDoDuble(_ api: ApiClienteEmMemoria) async throws -> Vaga {
    let aberta = try #require(try await api.vagasAbertas(.todas).first)
    return try await api.detalheDaVaga(id: aberta.id)
}

/// A vaga como o servidor a manda antes da confirmação, numa casa que esconde o endereço.
private func escondida(_ vaga: Vaga, local: String = "Endereço após a confirmação",
                       responsavel: String = "Informado após a confirmação") -> Vaga {
    Vaga(id: vaga.id, estabelecimento: vaga.estabelecimento, funcao: vaga.funcao, periodo: vaga.periodo,
         local: local, regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: vaga.ponto,
         valor: vaga.valor, posicoes: vaga.posicoes, posicoesAbertas: vaga.posicoesAbertas, inclusos: vaga.inclusos,
         responsavelLocal: responsavel, modo: vaga.modo, estado: vaga.estado, publicadoEm: vaga.publicadoEm)
}

private func falhando(_ erro: ErroDaApi) -> @Sendable (UUID) async throws -> ResultadoCandidatura {
    { _ in throw erro }
}

@MainActor
@Suite("Candidatura (#105): resultados, toque duplo e erro tipado")
struct CandidaturaViewModelTests {
    @Test("Somente função incompatível oferece o destino de ajuste de funções")
    func ajusteDeFuncoesSomenteParaFuncaoIncompativel() {
        let vagaID = UUID()
        let resultados: [ResultadoDaCandidatura] = [
            .confirmada(turnoID: nil), .pendente(candidaturaID: UUID()),
            .vagaPreenchida, .vagaEncerrada, .inelegivel(.turnoSobreposto),
            .inelegivel(.funcaoIncompativel), .inelegivel(.outro(detalhes: nil)),
            .contaSuspensa, .naoEncontrada, .falha(ErroDaApi(codigo: .semRede)), .outraEmAndamento
        ]
        for resultado in resultados {
            let roteador = RoteadorDoProfissional()
            roteador.ajustarFuncoes(vagaID: vagaID, resultado: resultado)
            #expect(roteador.caminho == (resultado == .inelegivel(.funcaoIncompativel)
                                       ? [.ajustarFuncoes(vagaID: vagaID)] : []))
        }
    }

    @Test("Após salvar a função exigida, uma nova tentativa manual pode confirmar a candidatura")
    func ajustarFuncaoPermiteTentarNovamente() async throws {
        let api = ApiClienteEmMemoria(cenario: .funcaoIncompativel)
        let vaga = try await vagaDoDuble(api)
        let primeira = CandidaturaViewModel(vaga: vaga, api: api)
        await primeira.candidatar()
        #expect(primeira.estado == .concluida(.inelegivel(.funcaoIncompativel)))

        let perfil = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await perfil.carregar()
        #expect(!perfil.funcoesSelecionadas.contains(vaga.funcao.id))
        perfil.alternarFuncao(vaga.funcao.id)
        #expect(await perfil.salvar())
        #expect(await api.chamadasACandidatar == 1, "salvar o perfil não envia candidatura")

        let novaTentativa = CandidaturaViewModel(vaga: vaga, api: api)
        await novaTentativa.candidatar()
        guard case .concluida(.confirmada) = novaTentativa.estado else {
            Issue.record("A nova tentativa deveria confirmar: \(novaTentativa.estado)"); return
        }
    }

    @Test("Depois de confirmar, a vaga é relida: quem recebe e o endereço não ficam os escondidos")
    func releDepoisDeConfirmar() async throws {
        let api = ApiClienteEmMemoria()
        let real = try await vagaDoDuble(api)
        let vm = CandidaturaViewModel(vaga: escondida(real), api: api)

        await RoteadorDoProfissional().candidatar(viewModel: vm)

        #expect(vm.vaga.responsavelLocal == real.responsavelLocal)
        #expect(vm.vaga.local == real.local)
    }

    @Test("A releitura depois de confirmar que traz dado removido mostra a frase, nunca a marca")
    func releituraComDadoRemovido() async throws {
        let api = ApiClienteEmMemoria()
        let real = try await vagaDoDuble(api)
        let marca = MarcaDeDadoRemovido.porExclusao.rawValue
        let removida = escondida(real, local: marca, responsavel: marca)
        let vm = CandidaturaViewModel(vaga: escondida(real), candidatar: { try await api.candidatar(vagaID: $0) },
                                      relerVaga: { _ in removida })

        await vm.candidatar()

        #expect(TelaResultadoDaCandidatura.endereco(vm.vaga) == "Endereço removido, por exclusão de conta")
        #expect(TelaResultadoDaCandidatura.quemRecebe(vm.vaga)
            == "\(TextosDoProfissional.Detalhe.quemRecebe): Nome removido, por exclusão de conta")
    }

    @Test("Confirmada: devolve o turno da confirmação, sem contato")
    func confirmada() async throws {
        let api = ApiClienteEmMemoria()
        let vm = CandidaturaViewModel(vaga: try await vagaDoDuble(api), api: api)
        #expect(vm.estado == .ocioso)
        await vm.candidatar()
        guard case let .concluida(.confirmada(turnoID)) = vm.estado else {
            Issue.record("esperado confirmada: \(vm.estado)"); return
        }
        #expect(turnoID != nil)
    }

    @Test("Os cenários do dublê chegam como resultados tipados distintos",
          arguments: [
              (ApiClienteEmMemoria.Cenario.vagaPreenchida, "vagaPreenchida"),
              (.vagaEncerrada, "vagaEncerrada"),
              (.inelegivelSuspenso, "contaSuspensa"),
          ])
    func cenarios(cenario: ApiClienteEmMemoria.Cenario, esperado: String) async throws {
        let api = ApiClienteEmMemoria(cenario: cenario)
        let vm = CandidaturaViewModel(vaga: try await vagaDoDuble(ApiClienteEmMemoria()), api: api)
        await vm.candidatar()
        let esperadoTipado: ResultadoDaCandidatura = switch esperado {
        case "vagaPreenchida": .vagaPreenchida
        case "vagaEncerrada": .vagaEncerrada
        default: .contaSuspensa
        }
        #expect(vm.estado == .concluida(esperadoTipado))
    }

    @Test("409 posicao_ja_preenchida é vagaPreenchida e 409 vaga_encerrada é vagaEncerrada, nunca o mesmo caso")
    func conflitosDistintos() async throws {
        let vaga = try await vagaDoDuble(ApiClienteEmMemoria())
        let preenchida = CandidaturaViewModel(vaga: vaga, candidatar: falhando(ErroDaApi(codigo: .posicaoJaPreenchida)))
        let encerrada = CandidaturaViewModel(vaga: vaga, candidatar: falhando(ErroDaApi(codigo: .vagaEncerrada)))
        await preenchida.candidatar()
        await encerrada.candidatar()
        #expect(preenchida.estado == .concluida(.vagaPreenchida))
        #expect(encerrada.estado == .concluida(.vagaEncerrada))
    }

    @Test("Turno sobreposto é resultado próprio, sem buscar nem apontar um turno específico")
    func turnoSobreposto() async throws {
        let api = ApiClienteEmMemoria(cenario: .inelegivel)
        let vm = CandidaturaViewModel(vaga: try await vagaDoDuble(ApiClienteEmMemoria()), api: api)
        await vm.candidatar()
        #expect(vm.estado == .concluida(.inelegivel(.turnoSobreposto)))
    }

    @Test("Outros códigos: função incompatível, inelegível por perfil suspenso, 404, sem rede",
          arguments: [
              (ErroDaApi(codigo: .inelegivel, detalhes: "funcao_incompativel"), ResultadoDaCandidatura.inelegivel(.funcaoIncompativel)),
              (ErroDaApi(codigo: .inelegivel, detalhes: "perfil_suspenso"), .contaSuspensa),
              (ErroDaApi(codigo: .naoEncontrado), .naoEncontrada),
              (ErroDaApi(codigo: .semRede), .falha(ErroDaApi(codigo: .semRede))),
          ])
    func outrosCodigos(erro: ErroDaApi, esperado: ResultadoDaCandidatura) async throws {
        let vaga = try await vagaDoDuble(ApiClienteEmMemoria())
        let vm = CandidaturaViewModel(vaga: vaga, candidatar: falhando(erro))
        await vm.candidatar()
        #expect(vm.estado == .concluida(esperado))
    }

    @Test("Candidatura pendente (vaga de seleção) é resultado próprio, com o id que a retirada pede")
    func pendente() async throws {
        let vaga = try await vagaDoDuble(ApiClienteEmMemoria())
        let candidaturaID = UUID()
        let vm = CandidaturaViewModel(
            vaga: vaga,
            candidatar: { _ in ResultadoCandidatura(estado: .pendente, candidaturaID: candidaturaID, posicaoID: nil, turnoID: nil) }
        )
        await vm.candidatar()
        #expect(vm.estado == .concluida(.pendente(candidaturaID: candidaturaID)))
        #expect(vm.candidaturaPendente == candidaturaID)
        #expect(ResultadoDaCandidatura.pendente(candidaturaID: candidaturaID).abreTelaPropria)
    }

    @Test("Toque duplo: o segundo toque durante o envio não chama candidatar de novo")
    func toqueDuplo() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let vm = CandidaturaViewModel(
            vaga: vaga,
            candidatar: { id in
                avisarChegada.yield()
                for await _ in liberar { break }
                return try await api.candidatar(vagaID: id)
            }
        )
        let primeiro = Task { await vm.candidatar() }
        for await _ in chegou { break }
        #expect(vm.enviando)
        await vm.candidatar()
        #expect(vm.enviando, "o segundo toque voltou sem mudar o estado")
        sinal.yield()
        await primeiro.value
        #expect(await api.chamadasACandidatar == 1)
        guard case .concluida(.confirmada) = vm.estado else { Issue.record("esperado confirmada: \(vm.estado)"); return }
    }

    @Test("Resultado confirmado substitui uma vaga aberta enquanto a candidatura ainda está em voo")
    func resultadoNaoSePerdeAoAbrirOutraVaga() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let viewModel = CandidaturaViewModel(vaga: vaga, candidatar: { id in
            avisarChegada.yield()
            for await _ in liberar { break }
            return try await api.candidatar(vagaID: id)
        })
        let roteador = RoteadorDoProfissional()
        roteador.abrirVaga(id: vaga.id)

        let envio = Task { await roteador.candidatar(viewModel: viewModel) }
        for await _ in chegou { break }
        roteador.abrirVaga(id: UUID())
        sinal.yield()
        await envio.value

        guard case let .resultado(vaga: vagaDoResultado, resultado: .confirmada, comDadosDaConfirmacao: _) = roteador.caminho.last else {
            Issue.record("esperado rota de resultado confirmada: \(roteador.caminho)"); return
        }
        #expect(vagaDoResultado.id == vaga.id)
    }

    /// A candidatura fica em voo enquanto o aviso abre a tela dele.
    private func candidatarComAviso(
        _ destino: (UUID) -> DestinoDoProfissional,
        recusa: CodigoErroAPI? = nil,
        depoisDoAviso: (RoteadorDoProfissional, UUID) -> Void = { _, _ in }
    ) async throws -> (roteador: RoteadorDoProfissional, viewModel: CandidaturaViewModel) {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let viewModel = CandidaturaViewModel(vaga: vaga, candidatar: { id in
            avisarChegada.yield()
            for await _ in liberar { break }
            if let recusa { throw ErroDaApi(codigo: recusa) }
            return try await api.candidatar(vagaID: id)
        })
        let roteador = RoteadorDoProfissional()
        roteador.abrirVaga(id: vaga.id)

        let envio = Task { await roteador.candidatar(viewModel: viewModel) }
        for await _ in chegou { break }
        roteador.abrir(destino(vaga.id))
        depoisDoAviso(roteador, vaga.id)
        sinal.yield()
        await envio.value
        return (roteador, viewModel)
    }

    @Test("O resultado que chega depois de um aviso não cobre a tela que o aviso abriu",
          arguments: [DestinoDoProfissional.vaga(UUID()), .turno(UUID()), .meusTurnos])
    func resultadoNaoCobreATelaDoAviso(destino: DestinoDoProfissional) async throws {
        let soOAviso = RoteadorDoProfissional()
        soOAviso.abrir(destino)

        let (roteador, viewModel) = try await candidatarComAviso { _ in destino }

        #expect(roteador.caminho == soOAviso.caminho)
        #expect(roteador.aba == soOAviso.aba)
        #expect(viewModel.estado != .enviando, "a candidatura terminou")
    }

    @Test("O aviso da própria vaga não esconde o resultado da candidatura a ela")
    func avisoDaPropriaVagaMantemOResultado() async throws {
        let (roteador, viewModel) = try await candidatarComAviso { .vaga($0) }

        guard case let .resultado(vaga: vaga, resultado: .confirmada, comDadosDaConfirmacao: _) = roteador.caminho.last else {
            Issue.record("esperado o resultado confirmado: \(roteador.caminho)"); return
        }
        #expect(vaga.id == viewModel.vaga.id)
    }

    @Test("A candidatura que não valeu abre o resultado mesmo com um aviso no meio",
          arguments: [CodigoErroAPI.posicaoJaPreenchida, .vagaEncerrada, .inelegivel])
    func recusaComAvisoNoMeioAbreOResultado(codigo: CodigoErroAPI) async throws {
        let (roteador, viewModel) = try await candidatarComAviso({ _ in .vaga(UUID()) }, recusa: codigo)

        guard case let .resultado(vaga: vaga, resultado: resultado, comDadosDaConfirmacao: _) = roteador.caminho.last else {
            Issue.record("esperado o resultado da recusa: \(roteador.caminho)"); return
        }
        #expect(vaga.id == viewModel.vaga.id)
        #expect(viewModel.estado == .concluida(resultado))
    }

    @Test("A própria vaga reaberta pela lista depois de um aviso recebe o resultado")
    func propriaVagaReabertaPelaListaRecebeOResultado() async throws {
        let (roteador, viewModel) = try await candidatarComAviso({ _ in .vaga(UUID()) }) { roteador, vagaID in
            roteador.voltarParaLista()
            roteador.caminho.append(.detalhe(vagaID: vagaID))
        }

        guard case let .resultado(vaga: vaga, resultado: .confirmada, comDadosDaConfirmacao: _) = roteador.caminho.last else {
            Issue.record("esperado o resultado confirmado: \(roteador.caminho)"); return
        }
        #expect(vaga.id == viewModel.vaga.id)
    }

    @Test("Candidatura com falha libera candidaturaEmAndamento no roteador via defer")
    func candidaturaFalhaLiberaRoteadorViaDefer() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)
        let roteador = RoteadorDoProfissional()
        let vm = CandidaturaViewModel(vaga: vaga, candidatar: falhando(ErroDaApi(codigo: .desconhecido)))

        await roteador.candidatar(viewModel: vm)

        #expect(vm.estado == .concluida(.falha(ErroDaApi(codigo: .desconhecido))))
        #expect(roteador.candidaturaEmAndamento == nil, "candidaturaEmAndamento deve ser liberada mesmo quando a chamada falha")
        #expect(roteador.caminho.isEmpty, "não deve navegar para tela de resultado quando a candidatura falha")
    }

    @Test("Conclusão de candidatura anterior não apaga candidaturaEmAndamento mais nova")
    func candidaturaConcluidaNaoApagaCandidaturaMaisNova() async throws {
        let api = ApiClienteEmMemoria()
        let vaga1 = try await vagaDoDuble(api)
        let vaga2 = try await vagaDoDuble(api)
        let roteador = RoteadorDoProfissional()

        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let vm1 = CandidaturaViewModel(vaga: vaga1, candidatar: { _ in
            avisarChegada.yield()
            for await _ in liberar { break }
            throw ErroDaApi(codigo: .desconhecido)
        })
        let vm2 = CandidaturaViewModel(vaga: vaga2, api: api)

        let tarefa1 = Task { await roteador.candidatar(viewModel: vm1) }
        for await _ in chegou { break }

        // Simula uma candidatura mais nova assumindo o roteador enquanto a anterior estava em voo
        roteador.candidaturaEmAndamento = vm2

        sinal.yield()
        await tarefa1.value

        #expect(roteador.candidaturaEmAndamento === vm2, "candidatura mais nova não deve ser apagada pelo término da anterior")
    }

    @Test("Toque ignorado por ter outra candidatura em voo avisa no estado do viewModel")
    func toqueEnquantoOutraEstaEmVooAvisaNoEstado() async throws {
        let api = ApiClienteEmMemoria()
        let vaga1 = try await vagaDoDuble(api)
        let vaga2 = try await vagaDoDuble(api)
        let roteador = RoteadorDoProfissional()

        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let vm1 = CandidaturaViewModel(vaga: vaga1, candidatar: { id in
            avisarChegada.yield()
            for await _ in liberar { break }
            return try await api.candidatar(vagaID: id)
        })
        let vm2 = CandidaturaViewModel(vaga: vaga2, api: api)

        let tarefa1 = Task { await roteador.candidatar(viewModel: vm1) }
        for await _ in chegou { break }

        #expect(vm1.enviando)
        await roteador.candidatar(viewModel: vm2)

        #expect(vm2.estado == .concluida(.outraEmAndamento))
        #expect(roteador.candidaturaEmAndamento === vm1, "a primeira candidatura continua em andamento")

        sinal.yield()
        await tarefa1.value
        #expect(roteador.candidaturaEmAndamento == nil, "após a primeira terminar, o roteador é liberado")
    }

    @Test("Resultado outraEmAndamento gera aviso no detalhe e não abre tela própria")
    func outraEmAndamentoFicaNoDetalhe() {
        #expect(!ResultadoDaCandidatura.outraEmAndamento.abreTelaPropria)
        #expect(AreaDeCandidatura.mensagemNoDetalhe(.outraEmAndamento) == TextosDoProfissional.Candidatura.outraEmAndamento)
    }

    @Test("indicarOutroEnvioEmAndamento transita estado ocioso para concluida com outraEmAndamento")
    func indicarOutroEnvioEmAndamentoTransitaEstadoOcioso() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)
        let vm = CandidaturaViewModel(vaga: vaga, api: api)

        #expect(vm.estado == .ocioso)
        #expect(!vm.enviando)

        vm.indicarOutroEnvioEmAndamento()

        #expect(vm.estado == .concluida(.outraEmAndamento))
        #expect(!vm.enviando)
    }

    @Test("indicarOutroEnvioEmAndamento respeita guarda quando enviando e nao sobrescreve estado")
    func indicarOutroEnvioEmAndamentoRespeitaGuardaQuandoEnviando() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await vagaDoDuble(api)

        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()

        let vm = CandidaturaViewModel(vaga: vaga, candidatar: { id in
            avisarChegada.yield()
            for await _ in liberar { break }
            return try await api.candidatar(vagaID: id)
        })

        let tarefa = Task { await vm.candidatar() }
        for await _ in chegou { break }

        #expect(vm.enviando)
        #expect(vm.estado == .enviando)

        // Invocação com enviando == true é ignorada pela guarda
        vm.indicarOutroEnvioEmAndamento()

        #expect(vm.enviando)
        #expect(vm.estado == .enviando)

        sinal.yield()
        await tarefa.value

        #expect(vm.estado != .concluida(.outraEmAndamento))
    }
}
