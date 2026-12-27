import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private func instante(_ iso: String) throws -> Date {
    try #require(ISO8601DateFormatter().date(from: iso))
}

/// Guarda os filtros que o view model mandou, e responde o que o teste pediu.
private actor FonteDeVagas {
    private(set) var filtros: [FiltroVagas] = []
    private var respostas: [Result<[VagaNaLista], ErroDaApi>]

    init(_ respostas: [Result<[VagaNaLista], ErroDaApi>]) { self.respostas = respostas }

    func buscar(_ filtro: FiltroVagas) throws -> [VagaNaLista] {
        filtros.append(filtro)
        let resposta = respostas.isEmpty ? .success([]) : respostas.removeFirst()
        return try resposta.get()
    }
}

private actor Contador {
    private(set) var valor = 0
    func somar() -> Int { valor += 1; return valor }
}

private actor Registro {
    private(set) var vezes = 0
    func marcar() { vezes += 1 }
}

/// Retém uma resposta mesmo após cancelamento, para controlar a ordem de conclusão das cargas.
private actor ListaRetida {
    let chegada: AsyncStream<Void>
    private let avisar: AsyncStream<Void>.Continuation
    private var resposta: CheckedContinuation<[VagaNaLista], Never>?

    init() { (chegada, avisar) = AsyncStream<Void>.makeStream() }

    func buscar() async -> [VagaNaLista] {
        await withCheckedContinuation { resposta in
            self.resposta = resposta
            avisar.yield()
        }
    }

    func responder(_ vagas: [VagaNaLista]) {
        resposta?.resume(returning: vagas)
        resposta = nil
    }
}

private final class RelogioQueAvanca: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var instante = Date(timeIntervalSince1970: 1_900_000_000)
    var agora: Date { trava.withLock { instante } }
    func avancar(_ segundos: TimeInterval) { trava.withLock { instante += segundos } }
}

private func vagasDoDuble() async throws -> [VagaNaLista] {
    try await ApiClienteEmMemoria().vagasAbertas(.todas)
}

private func clonarComOutroID(_ vaga: VagaNaLista, id: UUID = UUID()) -> VagaNaLista {
    VagaNaLista(
        id: id,
        funcao: vaga.funcao,
        estabelecimento: vaga.estabelecimento,
        periodo: vaga.periodo,
        local: vaga.local,
        regiaoAdministrativa: vaga.regiaoAdministrativa,
        distanciaKm: vaga.distanciaKm,
        valor: vaga.valor,
        posicoesAbertas: vaga.posicoesAbertas,
        inclusos: vaga.inclusos,
        modo: vaga.modo
    )
}

@Suite("Dia de São Paulo para o filtro de data")
struct DiaDeSaoPauloTests {
    @Test("22:30 em São Paulo ainda é o mesmo dia, embora em UTC já seja o seguinte")
    func noiteEmSaoPaulo() throws {
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-26T22:30:00-03:00")) == (try DataCivil("2026-09-26")))
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-27T01:30:00Z")) == (try DataCivil("2026-09-26")))
    }

    @Test("Instantes escritos no fuso de Los Angeles e de Tóquio caem no dia certo de São Paulo")
    func outrosFusos() throws {
        // 19:59 em LA (UTC−7) = 23:59 em São Paulo do mesmo dia.
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-26T19:59:00-07:00")) == (try DataCivil("2026-09-26")))
        // 20:00 em LA = 00:00 do dia seguinte em São Paulo.
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-26T20:00:00-07:00")) == (try DataCivil("2026-09-27")))
        // 10:30 de 27/09 em Tóquio (UTC+9) = 22:30 de 26/09 em São Paulo.
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-27T10:30:00+09:00")) == (try DataCivil("2026-09-26")))
    }

    @Test("Amanhã é o dia seguinte no calendário de São Paulo")
    func amanha() throws {
        #expect(DataCivil.deSaoPaulo(try instante("2026-09-26T22:30:00-03:00"), somandoDias: 1) == (try DataCivil("2026-09-27")))
    }
}

@MainActor
@Suite("Lista de vagas (#104): estados, filtros e paginação")
struct FeedVagasViewModelTests {
    @Test("Nenhuma fixture tem mais turnos realizados que considerados")
    func reputacoesDasFixturesRespeitamDenominador() throws {
        let mapa = try #require(JSONSerialization.jsonObject(
            with: FixturesDoContrato.dados("fixture-schemas")
        ) as? [String: Any])

        func conferir(_ valor: Any, caminho: String) {
            if let objeto = valor as? [String: Any] {
                if let realizados = objeto["turnos_realizados"] as? Int,
                   let considerados = objeto["turnos_considerados"] as? Int {
                    #expect(realizados <= considerados, Comment(rawValue: caminho))
                }
                for (chave, item) in objeto {
                    conferir(item, caminho: "\(caminho).\(chave)")
                }
            } else if let lista = valor as? [Any] {
                for (indice, item) in lista.enumerated() {
                    conferir(item, caminho: "\(caminho)[\(indice)]")
                }
            }
        }

        for nome in mapa.keys.sorted() {
            let dados = try FixturesDoContrato.dados(String(nome.dropLast(".json".count)))
            conferir(try JSONSerialization.jsonObject(with: dados), caminho: nome)
        }
    }

    private func viewModel(_ fonte: FonteDeVagas, agora: Date = .now, pagina: Int = 30) -> FeedVagasViewModel {
        FeedVagasViewModel(
            buscarVagas: { try await fonte.buscar($0) },
            buscarFuncoes: { try await ApiClienteEmMemoria().funcoes() },
            relogio: RelogioFixo(agora: agora),
            tamanhoDaPagina: pagina
        )
    }

    @Test("Carregada: a lista vem na ordem do servidor")
    func carregada() async throws {
        let vagas = try await vagasDoDuble()
        let vm = viewModel(FonteDeVagas([.success(vagas)]))
        #expect(vm.estado == .ociosa)
        await vm.carregar()
        #expect(vm.estado == .carregada(vagas))
        #expect(!vm.funcoes.isEmpty)
    }

    @Test("Carregando: enquanto o servidor não responde, o estado é carregando")
    func carregando() async throws {
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                avisarChegada.yield()
                for await _ in liberar { break }
                return []
            },
            buscarFuncoes: { [] }
        )
        let carga = Task { await vm.carregar() }
        for await _ in chegou { break }
        #expect(vm.estado == .carregando)
        sinal.yield()
        await carga.value
        #expect(vm.estado == .carregada([]))
    }

    @Test("Recusada como encerrada: sai da lista na hora, a releitura que ainda a traz não a devolve, e depois do prazo vale o servidor")
    func encerradaSaiDaLista() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let outra = clonarComOutroID(vaga)
        let relogio = RelogioQueAvanca()
        let vm = FeedVagasViewModel(buscarVagas: { _ in [vaga, outra] }, buscarFuncoes: { [] }, relogio: relogio)
        await vm.carregar()
        #expect(vm.estado == .carregada([vaga, outra]))

        vm.retirarEncerrada(id: vaga.id)
        #expect(vm.estado == .carregada([outra]))
        await vm.atualizar()
        #expect(vm.estado == .carregada([outra]))

        relogio.avancar(FeedVagasViewModel.prazoForaDaLista)
        await vm.atualizar()
        #expect(vm.estado == .carregada([vaga, outra]))
    }

    @Test("Vazia não é falha: é a lista carregada sem itens")
    func vazia() async {
        let vm = viewModel(FonteDeVagas([.success([])]))
        await vm.carregar()
        #expect(vm.estado == .carregada([]))
    }

    @Test("Falhas tipadas: sem conexão, sem ponto de referência, perfil incompatível e erro da API",
          arguments: [
              (ErroDaApi(codigo: .semRede), FalhaDaLista.semConexao),
              (ErroDaApi(codigo: .campoObrigatorio, detalhes: "latitude"), .semPontoDeReferencia),
              (ErroDaApi(codigo: .perfilIncompativel), .perfilIncompativel),
              (ErroDaApi(codigo: .limiteExcedido), .erro(ErroDaApi(codigo: .limiteExcedido))),
          ])
    func falhas(erro: ErroDaApi, esperada: FalhaDaLista) async {
        let vm = viewModel(FonteDeVagas([.failure(erro)]))
        await vm.carregar()
        #expect(vm.estado == .falha(esperada))
    }

    @Test("Os três filtros viram o FiltroVagas do contrato, com a data no dia de São Paulo")
    func filtros() async throws {
        let fonte = FonteDeVagas([])
        // 22:30 de 26/09 em São Paulo (01:30 de 27/09 em UTC).
        let vm = viewModel(fonte, agora: try instante("2026-09-27T01:30:00Z"))
        let funcao = UUID()
        await vm.selecionar(funcao: funcao)
        await vm.selecionar(data: .hoje)
        await vm.selecionar(distancia: .ate(km: 10))
        await vm.selecionar(data: .amanha)

        let enviados = await fonte.filtros
        #expect(enviados.count == 4)
        let ultimo = try #require(enviados.last)
        #expect(ultimo.funcaoID == funcao)
        #expect(ultimo.distanciaMaximaKm == 10)
        #expect(ultimo.data == (try DataCivil("2026-09-27")))
        #expect(enviados[1].data == (try DataCivil("2026-09-26")))
        #expect(ultimo.referencia == nil, "sem referência, o servidor usa o ponto base do perfil")
        #expect(ultimo.limite == 30)
        #expect(ultimo.deslocamento == 0)
    }

    @Test("Resposta de uma carga antiga não sobrescreve a da carga nova (filtro trocado no meio)")
    func descartaRespostaAntiga() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                // A primeira carga fica retida; a segunda responde vazia na hora.
                if await chamadas.somar() == 1 {
                    avisarChegada.yield()
                    for await _ in liberar { break }
                    return [vaga]
                }
                return []
            },
            buscarFuncoes: { [] }
        )
        let primeira = Task { await vm.carregar() }
        for await _ in chegou { break }
        await vm.selecionar(distancia: .ate(km: 5))
        #expect(vm.estado == .carregada([]))
        sinal.yield()
        await primeira.value
        #expect(vm.estado == .carregada([]), "a resposta antiga foi descartada")
    }

    @Test("Trocar o filtro cancela o pedido que estava em voo")
    func trocarFiltroCancelaPedidoEmVoo() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let canceladas = Registro()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                if await chamadas.somar() == 1 {
                    avisarChegada.yield()
                    // Fica retida até ser cancelada; sem cancelamento, o teste travaria aqui.
                    while !Task.isCancelled { try? await Task.sleep(for: .milliseconds(5)) }
                    await canceladas.marcar()
                    throw CancellationError()
                }
                return [vaga]
            },
            buscarFuncoes: { [] }
        )
        let primeira = Task { await vm.carregar() }
        for await _ in chegou { break }
        await vm.selecionar(distancia: .ate(km: 5))
        await primeira.value
        #expect(await canceladas.vezes == 1, "o pedido antigo foi cancelado, não só ignorado")
        #expect(vm.estado == .carregada([vaga]))
    }

    @Test("Três trocas seguidas, respostas fora de ordem: só a última vale")
    func respostasForaDeOrdem() async throws {
        let base = try #require(try await vagasDoDuble().first)
        let (a, b, c) = (clonarComOutroID(base), clonarComOutroID(base), clonarComOutroID(base))
        let porKm = Contador()
        // Cada filtro responde uma vaga diferente, e a mais antiga é a última a chegar.
        let vm = FeedVagasViewModel(
            buscarVagas: { filtro in
                switch filtro.distanciaMaximaKm {
                case 5: try? await Task.sleep(for: .milliseconds(150)); _ = await porKm.somar(); return [a]
                case 10: try? await Task.sleep(for: .milliseconds(80)); _ = await porKm.somar(); return [b]
                default: _ = await porKm.somar(); return [c]
                }
            },
            buscarFuncoes: { [] }
        )
        async let t1: Void = vm.selecionar(distancia: .ate(km: 5))
        try await Task.sleep(for: .milliseconds(10))
        async let t2: Void = vm.selecionar(distancia: .ate(km: 10))
        try await Task.sleep(for: .milliseconds(10))
        async let t3: Void = vm.selecionar(distancia: .ate(km: 15))
        _ = await (t1, t2, t3)
        #expect(vm.estado == .carregada([c]))
        #expect(vm.distancia == .ate(km: 15))
    }

    @Test("Funções e vagas são pedidas ao mesmo tempo, e o resultado das vagas não muda")
    func funcoesEmParalelo() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let funcao = try #require(try await ApiClienteEmMemoria().funcoes().first)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (funcoesPedidas, avisarFuncoes) = AsyncStream<Void>.makeStream()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                for await _ in liberar { break }
                return [vaga]
            },
            buscarFuncoes: {
                avisarFuncoes.yield()
                return [funcao]
            }
        )
        let carga = Task { await vm.carregar() }
        // As funções chegam enquanto as vagas ainda estão retidas: antes, só depois delas.
        for await _ in funcoesPedidas { break }
        #expect(vm.estado == .carregando)
        sinal.yield()
        await carga.value
        #expect(vm.estado == .carregada([vaga]))
        #expect(vm.funcoes == [funcao])
    }

    @Test("Carga cancelada pela saída da tela não deixa o estado preso em carregando")
    func cargaCanceladaVoltaAOciosa() async throws {
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                avisarChegada.yield()
                while !Task.isCancelled { try? await Task.sleep(for: .milliseconds(5)) }
                throw CancellationError()
            },
            buscarFuncoes: { [] }
        )
        let carga = Task { await vm.carregar() }
        for await _ in chegou { break }
        carga.cancel()
        await carga.value
        #expect(vm.estado == .ociosa, "a tela tenta de novo quando voltar")
    }

    @Test("Cancelar carga com lista visível libera a paginação", arguments: [false, true])
    func cargaCanceladaLiberaPaginacao(atualizar: Bool) async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let seguinte = clonarComOutroID(vaga)
        let cache = CacheDeLeituras()
        cache.guardar(lista: [vaga], chave: "-|-|-", epoca: cache.epoca)
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { filtro in
                let numero = await chamadas.somar()
                if (filtro.deslocamento ?? 0) > 0 { return [seguinte] }
                if atualizar, numero == 1 { return [vaga] }
                avisarChegada.yield()
                while !Task.isCancelled { try? await Task.sleep(for: .milliseconds(5)) }
                throw CancellationError()
            },
            buscarFuncoes: { [] },
            tamanhoDaPagina: 1,
            cache: cache
        )
        if atualizar { await vm.carregar() }
        let carga = Task {
            if atualizar { await vm.atualizar() } else { await vm.carregar() }
        }
        for await _ in chegou { break }
        await vm.carregarMais()
        #expect(await chamadas.valor == (atualizar ? 2 : 1))
        carga.cancel()
        await carga.value
        #expect(vm.estado == .carregada([vaga]))
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vaga, seguinte]))
    }

    @Test("CancellationError da fonte libera a paginação da lista guardada")
    func cargaInterrompidaLiberaPaginacao() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let seguinte = clonarComOutroID(vaga)
        let cache = CacheDeLeituras()
        cache.guardar(lista: [vaga], chave: "-|-|-", epoca: cache.epoca)
        let vm = FeedVagasViewModel(
            buscarVagas: { filtro in
                if (filtro.deslocamento ?? 0) > 0 { return [seguinte] }
                throw CancellationError()
            },
            buscarFuncoes: { [] },
            tamanhoDaPagina: 1,
            cache: cache
        )
        await vm.carregar()
        #expect(vm.estado == .carregada([vaga]))
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vaga, seguinte]))
    }

    @Test("Conclusão cancelada da carga antiga não libera a paginação da carga nova")
    func cargaAntigaNaoLiberaPaginacao() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let atual = clonarComOutroID(vaga)
        let seguinte = clonarComOutroID(vaga)
        let cache = CacheDeLeituras()
        cache.guardar(lista: [vaga], chave: "-|-|-", epoca: cache.epoca)
        let antiga = ListaRetida()
        let nova = ListaRetida()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { filtro in
                let numero = await chamadas.somar()
                if (filtro.deslocamento ?? 0) > 0 { return [seguinte] }
                return await (numero == 1 ? antiga : nova).buscar()
            },
            buscarFuncoes: { [] },
            tamanhoDaPagina: 1,
            cache: cache
        )
        let primeira = Task { await vm.carregar() }
        for await _ in antiga.chegada { break }
        let segunda = Task { await vm.carregar() }
        for await _ in nova.chegada { break }
        await antiga.responder([vaga])
        await primeira.value
        await vm.carregarMais()
        #expect(await chamadas.valor == 2)
        #expect(vm.estado == .carregada([vaga]))
        await nova.responder([atual])
        await segunda.value
        await vm.carregarMais()
        #expect(vm.estado == .carregada([atual, seguinte]))
    }

    @Test("Puxar para atualizar mantém a lista na tela enquanto busca")
    func atualizarMantemALista() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                if await chamadas.somar() == 2 {
                    avisarChegada.yield()
                    for await _ in liberar { break }
                }
                return [vaga]
            },
            buscarFuncoes: { [] }
        )
        await vm.carregar()
        let atualizacao = Task { await vm.atualizar() }
        for await _ in chegou { break }
        #expect(vm.estado == .carregada([vaga]), "a lista continua enquanto atualiza")
        sinal.yield()
        await atualizacao.value
        #expect(vm.estado == .carregada([vaga]))
    }

    @Test("Falha ao carregar mais não apaga a lista")
    func falhaNaPaginaSeguinte() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let vaga2 = clonarComOutroID(vaga)
        let fonte = FonteDeVagas([.success([vaga, vaga2]), .failure(ErroDaApi(codigo: .semRede))])
        let vm = viewModel(fonte, pagina: 2)
        await vm.carregar()
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vaga, vaga2]))
    }

    @Test("Carga anterior à saída não substitui o cache da nova conta", arguments: [false, true])
    func cargaDeOutraEpoca(atualizar: Bool) async throws {
        let vagaAntiga = try #require(try await vagasDoDuble().first)
        let vagaNova = clonarComOutroID(vagaAntiga)
        let cache = CacheDeLeituras()
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { _ in
                if await chamadas.somar() == 2 {
                    avisarChegada.yield()
                    for await _ in liberar { break }
                }
                return [vagaAntiga]
            },
            buscarFuncoes: { [] },
            cache: cache
        )
        await vm.carregar()
        let carga = Task {
            if atualizar { await vm.atualizar() } else { await vm.carregar() }
        }
        for await _ in chegou { break }
        cache.limpar()
        cache.guardar(lista: [vagaNova], chave: "-|-|-", epoca: cache.epoca)
        sinal.yield()
        await carga.value
        #expect(cache.lista(chave: "-|-|-") == [vagaNova])

        let outraConta = FeedVagasViewModel(
            buscarVagas: { _ in throw ErroDaApi(codigo: .semRede) },
            buscarFuncoes: { [] },
            cache: cache
        )
        await outraConta.carregar()
        #expect(outraConta.estado == .carregada([vagaNova]))
    }

    @Test("Paginação aguarda a primeira página atualizada, inclusive após falha de rede", arguments: [false, true])
    func paginacaoAguardaAtualizacao(falhar: Bool) async throws {
        let vagaAntiga = try #require(try await vagasDoDuble().first)
        let vagaAtual = clonarComOutroID(vagaAntiga)
        let vagaSeguinte = clonarComOutroID(vagaAntiga)
        let cache = CacheDeLeituras()
        cache.guardar(lista: [vagaAntiga], chave: "-|-|-", epoca: cache.epoca)
        let (liberar, sinal) = AsyncStream<Void>.makeStream()
        let (chegou, avisarChegada) = AsyncStream<Void>.makeStream()
        let chamadas = Contador()
        let vm = FeedVagasViewModel(
            buscarVagas: { filtro in
                let numero = await chamadas.somar()
                if (filtro.deslocamento ?? 0) > 0 { return [vagaSeguinte] }
                if numero == 1 {
                    avisarChegada.yield()
                    for await _ in liberar { break }
                    if falhar { throw ErroDaApi(codigo: .semRede) }
                }
                return [vagaAtual]
            },
            buscarFuncoes: { [] },
            tamanhoDaPagina: 1,
            cache: cache
        )
        let carga = Task { await vm.carregar() }
        for await _ in chegou { break }
        #expect(vm.estado == .carregada([vagaAntiga]))
        await vm.carregarMais()
        #expect(await chamadas.valor == 1, "somente a primeira página foi pedida")
        sinal.yield()
        await carga.value
        if falhar {
            #expect(vm.estado == .carregada([vagaAntiga]))
            await vm.carregarMais()
            #expect(vm.estado == .carregada([vagaAntiga]))
            #expect(await chamadas.valor == 1)
            await vm.carregar()
        }
        #expect(vm.estado == .carregada([vagaAtual]))
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vagaAtual, vagaSeguinte]))
    }

    @Test("Paginação: a próxima página pede o deslocamento certo e soma à lista")
    func paginacao() async throws {
        let vaga1 = try #require(try await vagasDoDuble().first)
        let vaga2 = clonarComOutroID(vaga1)
        let vaga3 = clonarComOutroID(vaga1)
        let fonte = FonteDeVagas([.success([vaga1, vaga2]), .success([vaga3])])
        let vm = viewModel(fonte, pagina: 2)
        await vm.carregar()
        #expect(vm.haMaisPaginas)
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vaga1, vaga2, vaga3]))
        #expect(!vm.haMaisPaginas)
        #expect(await fonte.filtros.last?.deslocamento == 2)
    }

    @Test("Paginação: remove repetidas por id mantendo a ordem quando a página 2 traz vaga da página 1")
    func paginacaoSemRepetidas() async throws {
        let vaga1 = try #require(try await vagasDoDuble().first)
        let vaga2 = clonarComOutroID(vaga1)
        let vaga3 = clonarComOutroID(vaga1)
        // Página 1 devolve vaga1 e vaga2; página 2 traz vaga2 (já na lista) e vaga3 (nova).
        let fonte = FonteDeVagas([.success([vaga1, vaga2]), .success([vaga2, vaga3])])
        let vm = viewModel(fonte, pagina: 2)
        await vm.carregar()
        #expect(vm.estado == .carregada([vaga1, vaga2]))
        await vm.carregarMais()
        #expect(vm.estado == .carregada([vaga1, vaga2, vaga3]))
    }

    @Test("Filtro padrão sem restrições reflete valores padrão e paginação inicial")
    func filtroPadrao() {
        let vm = viewModel(FonteDeVagas([]))
        let filtro = vm.filtro(deslocamento: 0)
        #expect(filtro.data == nil)
        #expect(filtro.distanciaMaximaKm == nil)
        #expect(filtro.deslocamento == 0)
        #expect(filtro.limite == 30)
    }

    @Test("Filtro de data civil converte hoje e amanhã para o dia de São Paulo")
    func filtroDataCivil() async {
        let agora = Date(timeIntervalSince1970: 1_800_000_000)
        let vm = viewModel(FonteDeVagas([]), agora: agora)
        await vm.selecionar(data: .hoje)
        #expect(vm.filtro().data == DataCivil.deSaoPaulo(agora))
        await vm.selecionar(data: .amanha)
        #expect(vm.filtro().data == DataCivil.deSaoPaulo(agora, somandoDias: 1))
    }

    @Test("Filtro de distância máxima e deslocamento repassa quilometragem e paginação")
    func filtroDistanciaEDeslocamento() async {
        let vm = viewModel(FonteDeVagas([]))
        await vm.selecionar(distancia: .ate(km: 15))
        let filtro = vm.filtro(deslocamento: 60)
        #expect(filtro.distanciaMaximaKm == 15.0)
        #expect(filtro.deslocamento == 60)
    }
}

@MainActor
@Suite("Detalhe da vaga (#104)")
struct DetalheVagaViewModelTests {
    @Test("Carrega a vaga do contrato")
    func carregado() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try #require(try await api.vagasAbertas(.todas).first)
        let vm = DetalheVagaViewModel(vagaID: vaga.id, api: api)
        await vm.carregar()
        guard case let .carregado(detalhe) = vm.estado else { Issue.record("esperado carregado: \(vm.estado)"); return }
        #expect(detalhe.id == vaga.id)
    }

    @Test("Vaga inexistente é naoEncontrada (404), não erro genérico")
    func naoEncontrada() async {
        let vm = DetalheVagaViewModel(vagaID: UUID(), api: ApiClienteEmMemoria())
        await vm.carregar()
        #expect(vm.estado == .naoEncontrada)
    }

    @Test("Sem rede é falha semConexao")
    func semRede() async {
        let vm = DetalheVagaViewModel(vagaID: UUID(), api: ApiClienteEmMemoria(cenario: .semRede))
        await vm.carregar()
        #expect(vm.estado == .falha(.semConexao))
    }

    @Test("O detalhe não tem campo de telefone nem de documento do estabelecimento")
    func semTelefoneNemDocumento() async throws {
        let api = ApiClienteEmMemoria()
        let vaga = try await api.detalheDaVaga(id: try #require(try await api.vagasAbertas(.todas).first).id)
        let proibidos = ["telefone", "whatsapp", "documento", "cpf", "cnpj"]
        let campos = Mirror(reflecting: vaga).children.compactMap(\.label)
            + Mirror(reflecting: vaga.estabelecimento).children.compactMap(\.label)
        #expect(campos.filter { campo in proibidos.contains { campo.lowercased().contains($0) } }.isEmpty)
    }

    @Test("Nome do contratante com [x](https://y) e *z* entra como texto literal (verbatim) no AvisoFrila")
    func avisoComNomeMaldosoEhLiteral() {
        let nomeMaldoso = "[x](https://y) e *z*"
        let mensagem = "Aviso sobre \(nomeMaldoso) no detalhe."
        let aviso = AvisoFrila(verbatim: mensagem, tom: .alerta)
        let descricao = String(describing: aviso.body)
        #expect(descricao.contains("verbatim(\"\(mensagem)\")"))
        #expect(descricao.contains("[x](https://y)"))
        #expect(descricao.contains("*z*"))
    }

    @Test("Cartão de vaga inclui local, inclusos e posições abertas no rótulo de acessibilidade")
    func rotuloDeAcessibilidadeDoCartao() async throws {
        let vaga = try #require(try await vagasDoDuble().first)
        let cartao = CartaoVaga(vaga)
        let rotulo = cartao.rotuloDeAcessibilidade
        #expect(rotulo.contains(vaga.regiaoAdministrativa))
        #expect(rotulo.contains("\(vaga.posicoesAbertas) posições abertas"))
        if vaga.inclusos.refeicao {
            #expect(rotulo.contains("Refeição"))
        }
    }

    @Test("Rótulo de acessibilidade usa singular quando há 1 posição aberta")
    func rotuloDeAcessibilidadeSingular() async throws {
        let base = try #require(try await vagasDoDuble().first)
        let vaga = VagaNaLista(
            id: base.id, funcao: base.funcao, estabelecimento: base.estabelecimento, periodo: base.periodo,
            local: base.local, regiaoAdministrativa: base.regiaoAdministrativa, distanciaKm: base.distanciaKm,
            valor: base.valor, posicoesAbertas: 1, inclusos: base.inclusos, modo: base.modo
        )
        let cartao = CartaoVaga(vaga)
        #expect(cartao.rotuloDeAcessibilidade.contains("1 posição aberta"))
    }

    @Test("DetalheVagaViewModel repassa vagaID e popula estado com sucesso via closure injetada")
    func carregarComClosureSucesso() async throws {
        let api = ApiClienteEmMemoria()
        let vagaExemplo = try await api.detalheDaVaga(id: try #require(try await api.vagasAbertas(.todas).first).id)
        let esperadoID = vagaExemplo.id

        final class Captura: @unchecked Sendable {
            var idRecebido: UUID?
        }
        let captura = Captura()

        let vm = DetalheVagaViewModel(vagaID: esperadoID) { id in
            captura.idRecebido = id
            return vagaExemplo
        }
        await vm.carregar()

        #expect(captura.idRecebido == esperadoID)
        #expect(vm.estado == .carregado(vagaExemplo))
    }

    @Test("DetalheVagaViewModel converte erro genérico lançado pela closure em FalhaDaLista")
    func carregarComClosureErroGenerico() async {
        struct FalhaGenerica: Error {}
        let vm = DetalheVagaViewModel(vagaID: UUID()) { _ in
            throw FalhaGenerica()
        }
        await vm.carregar()

        #expect(vm.estado == .falha(FalhaDaLista(FalhaGenerica())))
    }

    @Test("DetalheVagaViewModel mapeia erro 404 isolado via closure para naoEncontrada")
    func carregarComClosureNaoEncontrada() async {
        let vm = DetalheVagaViewModel(vagaID: UUID()) { _ in
            throw ErroDaApi(codigo: .naoEncontrado)
        }
        await vm.carregar()

        #expect(vm.estado == .naoEncontrada)
    }
}
