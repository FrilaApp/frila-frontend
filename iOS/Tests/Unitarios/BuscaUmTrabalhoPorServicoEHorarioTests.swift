import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// Servidor de mentira para os MENORES 2, 3 e 4 da revisão do #807. Idempotente pela chave; como o real (0.2.95), recusa
/// com `409 trabalho_ja_aberto` o trabalho (serviço, horário e valor) que já tem vaga aberta, e serve os termos dela.
/// Garçom: pessoas 1 e 2. Bartender: pessoas 2 e 3 (a 2 oferece os dois serviços).
private actor ServidorDaBusca: FonteDaBuscaDeProfissionais {
    private(set) var pedidos: [PedidoChamada] = []
    private var porChave: [UUID: Chamada] = [:]
    /// As vagas abertas por trabalho (serviço e horário): o 409 aponta a do mesmo trabalho.
    private var abertas: [(funcaoID: UUID, periodo: Periodo, vagaID: UUID)] = []
    private var segura: Bool
    private let perdeAoAbrir: Bool
    /// Cria a chamada dessas pessoas e perde a resposta (uma vez por pessoa).
    private var perder: Set<UUID>
    private var esperandoChamada: [CheckedContinuation<Void, Never>] = []
    /// A página seguinte (com cursor) fica presa até `soltarPagina` e termina com este erro.
    private var paginaPresa: CheckedContinuation<Void, Never>?
    private var erroDaPagina: ErroDaApi?
    private(set) var paginasSeguintesPedidas = 0
    private let comMaisPaginas: Bool
    /// Quantas pessoas a primeira página devolve.
    private let quantos: Int
    /// F-040: recusa de vez (`422 campo_invalido`, nada criado) o pedido com este recado e o dessas pessoas.
    private let recadoRecusado: String?
    /// Com `recadoRecusado`: só o pedido dessas pessoas é recusado (vazio, o de qualquer uma).
    private let soDe: Set<UUID>
    private let recusar: Set<UUID>
    /// F-040: o pedido dessas pessoas termina incerto SEM criar nada (uma vez por pessoa).
    private var semRede: Set<UUID>
    /// F-040: o pedido dessas pessoas pede a confirmação da recorrência (J7) até vir com ela.
    private let pedeRecorrencia: Set<UUID>

    init(segura: Bool = false, perdeAoAbrir: Bool = true, perder: Set<UUID> = [], comMaisPaginas: Bool = false,
         recadoRecusado: String? = nil, soDe: Set<UUID> = [], recusar: Set<UUID> = [], semRede: Set<UUID> = [], pedeRecorrencia: Set<UUID> = [],
         quantos: Int = 2) {
        self.quantos = quantos
        self.segura = segura
        self.perdeAoAbrir = perdeAoAbrir
        self.perder = perder
        self.comMaisPaginas = comMaisPaginas
        self.recadoRecusado = recadoRecusado
        self.soDe = soDe
        self.recusar = recusar
        self.semRede = semRede
        self.pedeRecorrencia = pedeRecorrencia
    }

    func vagasCriadas() -> Set<UUID> { Set(abertas.map(\.vagaID)) }

    func abrir() {
        segura = false
        esperandoChamada.forEach { $0.resume() }
        esperandoChamada = []
    }

    func soltarPagina(com erro: ErroDaApi) {
        erroDaPagina = erro
        paginaPresa?.resume()
        paginaPresa = nil
    }

    func configuracaoDoApp() async throws -> ConfiguracaoApp {
        ConfiguracaoApp(versaoMinima: "1.0", versaoRecomendada: "1.0", mensagem: nil, urlDaLoja: URL(string: "https://example.com")!,
                        recursos: RecursosDoApp(chamadaDireta: true, buscaProfissionais: true))
    }

    func buscarProfissionais(_ filtro: FiltroBuscaProfissionais, cursor: String?, limite: Int?) async throws -> PaginaBuscaProfissionais {
        if cursor != nil {
            paginasSeguintesPedidas += 1
            await withCheckedContinuation { paginaPresa = $0 }
            throw erroDaPagina ?? ErroDaApi(codigo: .cursorInvalido)
        }
        let base = filtro.funcaoID == DadosDaBusca.garcom ? 1 : 2
        return PaginaBuscaProfissionais(itens: (base..<base + quantos).map { DadosDaBusca.pessoa($0, funcaoID: filtro.funcaoID) },
                                        proximoCursor: comMaisPaginas ? "pagina-2" : nil)
    }

    func aceitarTermos(versao: String) async throws -> AceiteDeTermos { throw ErroDaApi(codigo: .respostaInvalida) }

    func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
        pedidos.append(pedido)
        if let existente = porChave[pedido.chave] { return existente }
        if semRede.remove(pedido.profissionalID) != nil { throw ErroDaApi(codigo: .semRede) }
        if let trabalho = pedido.trabalho,
           let aberta = abertas.first(where: { $0.funcaoID == trabalho.funcaoID && $0.periodo == trabalho.periodo }) {
            throw ErroDaApi(codigo: .trabalhoJaAberto, detalhes: aberta.vagaID.uuidString.lowercased())
        }
        if recadoRecusado != nil, pedido.recado == recadoRecusado, soDe.isEmpty || soDe.contains(pedido.profissionalID) {
            throw ErroDaApi(codigo: .campoInvalido, detalhes: "recado")
        }
        // Recusa definitiva de uma pessoa só, por outro campo: o recado é igual para todas e para o envio inteiro.
        if recusar.contains(pedido.profissionalID) { throw ErroDaApi(codigo: .campoInvalido, detalhes: "vaga_id") }
        if pedeRecorrencia.contains(pedido.profissionalID) && !pedido.confirmoRecorrencia {
            throw ErroDaApi(codigo: .recorrenciaNaoConfirmada)
        }
        let vagaID: UUID
        if let trabalho = pedido.trabalho {
            vagaID = UUID()
            abertas.append((trabalho.funcaoID, trabalho.periodo, vagaID))
        } else if let pelaVaga = pedido.vagaID {
            vagaID = pelaVaga
        } else {
            throw ErroDaApi(codigo: .naoEncontrado)
        }
        let chamada = Chamada(id: UUID(), vagaID: vagaID, profissionalID: pedido.profissionalID,
                              estabelecimentoID: pedido.estabelecimentoID, recado: pedido.recado,
                              expiraEm: Date(timeIntervalSince1970: 2_000_000_000), criadaEm: Date(timeIntervalSince1970: 1_900_000_000))
        porChave[pedido.chave] = chamada
        if perder.remove(pedido.profissionalID) != nil { throw ErroDaApi(codigo: .respostaInvalida) }
        guard segura else { return chamada }
        await withCheckedContinuation { esperandoChamada.append($0) }
        if perdeAoAbrir { throw ErroDaApi(codigo: .respostaInvalida) }
        return chamada
    }

    func paginaDeMinhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> PaginaChamadas {
        PaginaChamadas(itens: abertas.map { aberta in
            ChamadaResumo(id: aberta.vagaID, vagaID: aberta.vagaID, profissionalID: DadosDaBusca.id(900),
                          estabelecimentoID: DadosDaBusca.id(901), estado: .aberta,
                          expiraEm: Date(timeIntervalSince1970: 2_000_000_000), criadaEm: Date(timeIntervalSince1970: 1_900_000_000),
                          funcao: Funcao(id: aberta.funcaoID, nome: "Garçom", categoria: "Salão"),
                          inicioEm: aberta.periodo.inicio, fimEm: aberta.periodo.fim, valorCentavos: DadosDaBusca.valor,
                          outraParte: DadosDaBusca.perfil)
        })
    }

    func detalheChamada(id: UUID) async throws -> ChamadaDetalhe {
        guard let aberta = abertas.first(where: { $0.vagaID == id }) else { throw ErroDaApi(codigo: .naoEncontrado) }
        return ChamadaDetalhe(id: id, vagaID: id, profissionalID: DadosDaBusca.id(900), estabelecimentoID: DadosDaBusca.id(901),
                              estado: .aberta, expiraEm: Date(timeIntervalSince1970: 2_000_000_000),
                              criadaEm: Date(timeIntervalSince1970: 1_900_000_000),
                              funcao: Funcao(id: aberta.funcaoID, nome: "Garçom", categoria: "Salão"),
                              inicioEm: aberta.periodo.inicio, fimEm: aberta.periodo.fim, valorCentavos: DadosDaBusca.valor,
                              outraParte: DadosDaBusca.perfil, regiaoAdministrativa: "Asa Sul", incluiRefeicao: false,
                              incluiTransporte: false, exigeMaterialProprio: false)
    }
}

private enum DadosDaBusca {
    static let garcom = UUID(uuidString: "F0000000-0000-0000-0000-000000000011")!
    static let bartender = UUID(uuidString: "F0000000-0000-0000-0000-000000000012")!
    static let valor = 20_000

    static func id(_ n: Int) -> UUID { UUID(uuidString: String(format: "D0000000-0000-0000-0000-%012d", n))! }

    static let perfil = PerfilPublico(id: id(900), tipo: .profissional, nome: "Pessoa 900",
                                      reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil,
                                                           turnosConsiderados: 0, turnosRealizados: 0))

    static func pessoa(_ n: Int, funcaoID: UUID) -> CartaoProfissional {
        let funcao = Funcao(id: funcaoID, nome: funcaoID == garcom ? "Garçom" : "Bartender", categoria: "Salão")
        return CartaoProfissional(
            id: id(n), nome: "Pessoa \(n)",
            servico: ServicoNoPerfil(funcao: funcao, servico: ServicoOferecido(funcaoID: funcao.id, unidade: .diaria, valorCentavos: 15_000)),
            distanciaFaixa: .ate5km,
            reputacao: Reputacao(positivas: 1, total: 5, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0),
            disponivelNoHorario: nil)
    }
}

/// MENORES 2, 3 e 4 da revisão do #807 (Lince G) e a nota da função. A regra: a busca guarda um trabalho por serviço e
/// horário buscados; outro serviço ou outro horário abre a folha e a sua vaga; o mesmo serviço no mesmo horário nunca
/// abre a 2ª (a busca reenvia o guardado e, numa busca nova, o `409 trabalho_ja_aberto` do servidor aponta a vaga aberta).
@Suite("Busca: um trabalho por serviço e horário (MENORES 2 a 4 do #807)")
@MainActor
struct BuscaUmTrabalhoPorServicoEHorarioTests {
    private let casaID = UUID(uuidString: "C0000000-0000-0000-0000-000000000011")!
    private let sexta = Date(timeIntervalSince1970: 1_900_000_000)
    private var sabado: Date { sexta.addingTimeInterval(24 * 3600) }

    private func periodo(_ inicio: Date) throws -> Periodo { try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600)) }

    private func trabalho(_ funcaoID: UUID = DadosDaBusca.garcom, inicio: Date,
                          valor: Int = DadosDaBusca.valor) throws -> PublicacaoVaga {
        PublicacaoVaga(
            estabelecimentoID: casaID, funcaoID: funcaoID, periodo: try periodo(inicio),
            local: "Rua Teste", regiaoAdministrativa: "Asa Sul", ponto: try Coordenada(latitude: -15.8, longitude: -47.9),
            valor: Dinheiro(centavos: valor), posicoes: 1,
            inclusos: Inclusos(refeicao: false, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Casa", chave: UUID())
    }

    private func buscar(_ vm: BuscaDeProfissionaisViewModel, _ funcaoID: UUID = DadosDaBusca.garcom, em inicio: Date?) async throws {
        vm.funcaoID = funcaoID
        vm.horario = try inicio.map(periodo)
        await vm.buscar()
        try #require(vm.estado == .resultados)
    }

    private func enviada(_ resultado: ResultadoDaChamadaDaBusca?) -> Chamada? {
        if case let .enviada(chamada) = resultado { return chamada }
        return nil
    }

    // MARK: - MENOR 2: outro horário é outro trabalho

    @Test("Mesmo serviço, OUTRO horário buscado: abre a folha, e quem foi buscado para o sábado vai com o trabalho do sábado, numa vaga própria")
    func outroHorarioAbreAFolhaEUmaVagaPropria() async throws {
        let servidor = ServidorDaBusca()
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        vm.alternarSelecao(um)
        await vm.chamar(trabalho: try trabalho(inicio: sexta))
        let daSexta = try #require(enviada(vm.resultadosDaChamada[um])).vagaID

        try await buscar(vm, em: sabado)
        #expect(!vm.temEnvioRegistrado, "outro horário: a tela abre a folha")
        #expect(vm.trabalhoEnviado == nil)
        vm.alternarSelecao(dois)
        await vm.chamar(trabalho: try trabalho(inicio: sabado))

        let pedido = try #require(await servidor.pedidos.last)
        #expect(pedido.profissionalID == dois)
        let doHorario = try periodo(sabado)
        #expect(pedido.vagaID == nil && pedido.trabalho?.periodo == doHorario, "vai o trabalho do sábado")
        let doSabado = try #require(enviada(vm.resultadosDaChamada[dois])).vagaID
        #expect(doSabado != daSexta)
        #expect(await servidor.vagasCriadas().count == 2, "uma vaga por horário")
    }

    @Test("De volta ao horário da sexta na mesma tela: sem folha, reenvia o trabalho guardado da sexta pela vaga dela (sem 2ª vaga)")
    func voltarAoMesmoHorarioReusaAVaga() async throws {
        let servidor = ServidorDaBusca()
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        let daSexta = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: daSexta)
        let vagaDaSexta = try #require(enviada(vm.resultadosDaChamada[um])).vagaID
        try await buscar(vm, em: sabado)
        vm.alternarSelecao(um)
        await vm.chamar(trabalho: try trabalho(inicio: sabado))

        try await buscar(vm, em: sexta)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == daSexta, "o mesmo serviço e horário: sem folha")
        vm.alternarSelecao(dois)
        await vm.reenviar()
        let pedido = try #require(await servidor.pedidos.last)
        #expect(pedido.profissionalID == dois && pedido.vagaID == vagaDaSexta && pedido.trabalho == nil)
        #expect(await servidor.vagasCriadas().count == 2)
    }

    @Test("Mesmo serviço e horário numa busca NOVA (fechar e abrir): o 409 trabalho_ja_aberto aponta a vaga aberta e a pessoa entra nela")
    func mesmoHorarioEmBuscaNovaCaiNo409() async throws {
        let servidor = ServidorDaBusca()
        let primeira = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(primeira, em: sexta)
        primeira.alternarSelecao(DadosDaBusca.id(1))
        await primeira.chamar(trabalho: try trabalho(inicio: sexta))
        let vaga = try #require(enviada(primeira.resultadosDaChamada[DadosDaBusca.id(1)])).vagaID

        let nova = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(nova, em: sexta)
        #expect(!nova.temEnvioRegistrado)
        nova.alternarSelecao(DadosDaBusca.id(2))
        await nova.chamar(trabalho: try trabalho(inicio: sexta))

        let pedidos = await servidor.pedidos
        #expect(pedidos.count == 3, "o trabalho (recusado pelo 409) e depois o vaga_id")
        #expect(pedidos.last?.vagaID == vaga && pedidos.last?.trabalho == nil)
        #expect(enviada(nova.resultadosDaChamada[DadosDaBusca.id(2)])?.vagaID == vaga)
        #expect(await servidor.vagasCriadas().count == 1, "sem 2ª vaga")
    }

    @Test("Fechar durante um envio que termina BEM: a próxima abertura começa uma busca limpa (nada pendente para guardar)")
    func fecharDuranteEnvioQueTerminaBemRecomeca() async throws {
        let servidor = ServidorDaBusca(segura: true, perdeAoAbrir: false)
        let casaID = casaID
        let guarda = GuardaDaBuscaDeProfissionais { BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID) }
        let vm = guarda.aoAbrir()
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(DadosDaBusca.id(1))
        let doGarcom = try trabalho(inicio: sexta)
        let envio = Task { await vm.chamar(trabalho: doGarcom) }
        while await servidor.pedidos.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        guarda.aoFechar()
        #expect(guarda.viewModel === vm, "com o pedido em voo, o view model fica")
        await servidor.abrir()
        await envio.value
        #expect(!vm.enviando && !vm.travadoPeloIncerto)

        let reaberto = guarda.aoAbrir()
        #expect(reaberto !== vm, "nada pendente: a busca reaberta é nova")
        #expect(!reaberto.temEnvioRegistrado && reaberto.resultados.isEmpty)
    }

    @Test("Fechar durante um envio que termina INCERTO: a busca reaberta é a MESMA, travada, com a chave do pedido")
    func fecharDuranteEnvioQueTerminaIncertoGuarda() async throws {
        let servidor = ServidorDaBusca(segura: true, perdeAoAbrir: true)
        let casaID = casaID
        let guarda = GuardaDaBuscaDeProfissionais { BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID) }
        let vm = guarda.aoAbrir()
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(DadosDaBusca.id(1))
        let doGarcom = try trabalho(inicio: sexta)
        let envio = Task { await vm.chamar(trabalho: doGarcom) }
        while await servidor.pedidos.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        guarda.aoFechar()
        await servidor.abrir()
        await envio.value
        #expect(vm.travadoPeloIncerto)

        let reaberto = guarda.aoAbrir()
        #expect(reaberto === vm && reaberto.travadoPeloIncerto)
        await reaberto.reenviar()
        let pedidos = await servidor.pedidos
        #expect(pedidos.count == 2 && pedidos[0].chave == pedidos[1].chave, "o reenvio usa a mesma chave")
        #expect(await servidor.vagasCriadas().count == 1)
    }

    // MARK: - MENOR 3: o incerto é da busca em que saiu

    @Test("Incerto pelo vaga_id do garçom e a MESMA pessoa na busca de bartender: ela vai chamada para bartender; de volta ao garçom, repete a chave antiga")
    func incertoDoGarcomNaoVazaParaOBartender() async throws {
        let servidor = ServidorDaBusca(perder: [DadosDaBusca.id(2)])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2), tres = DadosDaBusca.id(3)
        try await buscar(vm, em: nil)
        vm.alternarSelecao(um)
        vm.alternarSelecao(dois)
        await vm.chamar(trabalho: try trabalho(inicio: sexta))
        let vagaDoGarcom = try #require(enviada(vm.resultadosDaChamada[um])).vagaID
        #expect(!vm.travadoPeloIncerto, "incerto pelo vaga_id não trava")
        let pedidoPerdido = try #require(await servidor.pedidos.last { $0.profissionalID == dois })

        try await buscar(vm, DadosDaBusca.bartender, em: nil)
        vm.alternarSelecao(dois)
        vm.alternarSelecao(tres)
        #expect(!vm.temEnvioRegistrado)
        let antes = await servidor.pedidos.count
        await vm.chamar(trabalho: try trabalho(DadosDaBusca.bartender, inicio: sexta))
        let rodada = Array(await servidor.pedidos.dropFirst(antes))
        let daDois = try #require(rodada.first { $0.profissionalID == dois })
        #expect(daDois.vagaID != vagaDoGarcom, "a pessoa 2 não repete o pedido da vaga do garçom")
        #expect(daDois.chave != pedidoPerdido.chave)
        #expect(daDois.trabalho?.funcaoID == DadosDaBusca.bartender, "ela leva o trabalho do bartender (é a 1ª da rodada)")
        let vagaDoBartender = try #require(enviada(vm.resultadosDaChamada[dois])).vagaID
        #expect(vagaDoBartender != vagaDoGarcom)

        try await buscar(vm, em: nil)
        vm.alternarSelecao(dois)
        await vm.reenviar()
        let deVolta = try #require(await servidor.pedidos.last)
        #expect(deVolta.profissionalID == dois && deVolta.chave == pedidoPerdido.chave, "a mesma chave descobre a chamada do garçom")
        #expect(enviada(vm.resultadosDaChamada[dois])?.vagaID == vagaDoGarcom)
        #expect(await servidor.vagasCriadas().count == 2)
    }

    // MARK: - MENOR 4: Chamar espera a página em voo

    @Test("Com a página seguinte em voo, Chamar fica desligado e nada sai; o cursor_invalido dela não tira ninguém da seleção")
    func chamarEsperaAPaginaComCursorInvalido() async throws {
        let servidor = ServidorDaBusca(comMaisPaginas: true)
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        let um = DadosDaBusca.id(1)
        vm.alternarSelecao(um)
        let pagina = Task { await vm.carregarMais() }
        while await servidor.paginasSeguintesPedidas == 0 { try await Task.sleep(for: .milliseconds(5)) }
        #expect(vm.carregandoMais && !vm.podeChamar)
        await vm.chamar(trabalho: try trabalho(inicio: sexta))
        #expect(await servidor.pedidos.isEmpty, "nada sai com a página em voo")

        await servidor.soltarPagina(com: ErroDaApi(codigo: .cursorInvalido))
        await pagina.value
        #expect(vm.selecionados == [um] && vm.podeChamar && !vm.travadoPeloIncerto)
        await vm.chamar(trabalho: try trabalho(inicio: sexta))
        #expect(await servidor.pedidos.count == 1)
    }

    @Test("Com a página seguinte em voo, Chamar fica desligado; o termos_pendentes dela limpa a lista sem deixar nada travado")
    func chamarEsperaAPaginaComTermosPendentes() async throws {
        let servidor = ServidorDaBusca(comMaisPaginas: true)
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(DadosDaBusca.id(1))
        let pagina = Task { await vm.carregarMais() }
        while await servidor.paginasSeguintesPedidas == 0 { try await Task.sleep(for: .milliseconds(5)) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta))
        #expect(await servidor.pedidos.isEmpty)

        await servidor.soltarPagina(com: ErroDaApi(codigo: .termosPendentes))
        await pagina.value
        #expect(vm.estado == .termosPendentes && !vm.travadoPeloIncerto && !vm.enviando)
    }

    // MARK: - Nota: o 1º envio é do serviço da busca

    @Test("O 1º envio com um trabalho de OUTRO serviço não sai (a busca é de garçom; o trabalho, de bartender)")
    func primeiroEnvioComOutraFuncaoNaoSai() async throws {
        let servidor = ServidorDaBusca()
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(DadosDaBusca.id(1))
        await vm.chamar(trabalho: try trabalho(DadosDaBusca.bartender, inicio: sexta))
        #expect(await servidor.pedidos.isEmpty)
        #expect(!vm.temEnvioRegistrado && vm.resultadosDaChamada.isEmpty)
    }

    // MARK: - F-040: recusa definitiva no 1º envio, sem vaga, libera a busca (paridade com o ajuste do #906)

    private func recusadaDeVez(_ resultado: ResultadoDaChamadaDaBusca?) -> Bool {
        if case .erro = resultado { return true }
        return false
    }

    @Test("1º envio com o recado recusado: para na 1ª pessoa, a frase aparece uma vez, a seleção fica e a correção sai com o que for novo")
    func recusaDefinitivaNoPrimeiroEnvioLiberaABusca() async throws {
        let servidor = ServidorDaBusca(recadoRecusado: "Recado recusado")
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        vm.alternarSelecao(dois)
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Recado recusado")
        #expect(vm.avisoDoRecado == TextosDeRecusa.enviar)
        #expect(vm.resultadosDaChamada.isEmpty, "a frase não se repete em cada pessoa")
        #expect(await servidor.pedidos.count == 1, "o mesmo recado não vai para as outras")
        #expect(vm.estaSelecionado(um) && vm.estaSelecionado(dois))
        #expect(await servidor.vagasCriadas().isEmpty)
        #expect(!vm.temEnvioRegistrado && vm.trabalhoEnviado == nil && vm.recadoEnviado == nil, "sem vaga: a tela abre a folha")
        let antes = await servidor.pedidos.count

        let corrigido = try trabalho(inicio: sexta, valor: 25_000)
        await vm.chamar(trabalho: corrigido, recado: "Recado corrigido")
        let rodada = Array(await servidor.pedidos.dropFirst(antes))
        let primeiro = try #require(rodada.first)
        #expect(primeiro.profissionalID == um && primeiro.recado == "Recado corrigido")
        #expect(primeiro.trabalho?.valor == Dinheiro(centavos: 25_000), "sai o trabalho da folha corrigida, não o recusado")
        #expect(rodada.allSatisfy { $0.recado == "Recado corrigido" })
        #expect(enviada(vm.resultadosDaChamada[um]) != nil && enviada(vm.resultadosDaChamada[dois]) != nil)
        #expect(vm.avisoDoRecado == nil)
        #expect(vm.trabalhoEnviado == corrigido && vm.recadoEnviado == "Recado corrigido")
        #expect(await servidor.vagasCriadas().count == 1)
    }

    @Test("Recado recusado depois de uma chamada enviada: quem já foi chamado continua chamado e a outra fica escolhida")
    func recadoRecusadoNoMeio() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recadoRecusado: "Recado", soDe: [dois])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] { vm.alternarSelecao(pessoa) }
        let doGarcom = try trabalho(inicio: sexta)

        await vm.chamar(trabalho: doGarcom, recado: "Recado")

        #expect(enviada(vm.resultadosDaChamada[um]) != nil)
        #expect(vm.resultadosDaChamada[dois] == nil)
        #expect([um, dois].allSatisfy(vm.estaSelecionado))
        #expect(vm.avisoDoRecado == TextosDeRecusa.enviar)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == doGarcom, "há vaga: o trabalho guardado fica")
    }

    @Test("DINHEIRO: 1 só selecionado e ele termina INCERTO: o trabalho e o recado guardados ficam")
    func umSoSelecionadoIncertoGuarda() async throws {
        let um = DadosDaBusca.id(1)
        let servidor = ServidorDaBusca(semRede: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom, recado: "Recado")
        #expect(recusadaDeVez(vm.resultadosDaChamada[um]) && vm.travadoPeloIncerto)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == doGarcom && vm.recadoEnviado == "Recado")
    }

    @Test("DINHEIRO: 1 enviada e 1 recusada de vez: o guardado fica")
    func umaEnviadaEUmaRecusadaGuarda() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recusar: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        vm.alternarSelecao(dois)
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom)
        #expect(recusadaDeVez(vm.resultadosDaChamada[um]) && enviada(vm.resultadosDaChamada[dois]) != nil)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == doGarcom)
    }

    @Test("DINHEIRO: 1 pede a confirmação J7 e o outro é recusado de vez: o guardado fica")
    func j7Guarda() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recusar: [dois], pedeRecorrencia: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        vm.alternarSelecao(dois)
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom, recado: "Recado")
        #expect(vm.resultadosDaChamada[um] == .pedeConfirmacaoDeRecorrencia && recusadaDeVez(vm.resultadosDaChamada[dois]))
        #expect(vm.mostrarJ7)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == doGarcom && vm.recadoEnviado == "Recado")
    }

    @Test("DINHEIRO: 409 com termos DIFERENTES (a casa ainda vai decidir): o guardado fica")
    func termosDiferentesGuarda() async throws {
        let servidor = ServidorDaBusca()
        let primeira = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(primeira, em: sexta)
        primeira.alternarSelecao(DadosDaBusca.id(1))
        await primeira.chamar(trabalho: try trabalho(inicio: sexta))

        let nova = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(nova, em: sexta)
        let dois = DadosDaBusca.id(2)
        nova.alternarSelecao(dois)
        let outroValor = try trabalho(inicio: sexta, valor: 25_000)
        await nova.chamar(trabalho: outroValor)
        #expect(nova.termosParaConfirmar != nil)
        if case .pedeConfirmacaoDosTermos = nova.resultadosDaChamada[dois] {} else { Issue.record("espera os termos") }
        #expect(nova.temEnvioRegistrado && nova.trabalhoEnviado == outroValor)
    }

    @Test("DINHEIRO: 409 com termos IGUAIS e depois recusa de vez pelo vaga_id: a vaga existe, o guardado fica")
    func termosIguaisERecusaPelaVagaGuarda() async throws {
        let servidor = ServidorDaBusca(recadoRecusado: "Recado recusado")
        let primeira = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(primeira, em: sexta)
        primeira.alternarSelecao(DadosDaBusca.id(1))
        await primeira.chamar(trabalho: try trabalho(inicio: sexta))
        let vaga = try #require(enviada(primeira.resultadosDaChamada[DadosDaBusca.id(1)])).vagaID

        let nova = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(nova, em: sexta)
        let dois = DadosDaBusca.id(2)
        nova.alternarSelecao(dois)
        let doGarcom = try trabalho(inicio: sexta)
        await nova.chamar(trabalho: doGarcom, recado: "Recado recusado")
        let ultimo = try #require(await servidor.pedidos.last)
        #expect(ultimo.vagaID == vaga && ultimo.trabalho == nil, "a recusa veio no pedido pelo vaga_id")
        #expect(nova.avisoDoRecado != nil && nova.resultadosDaChamada[dois] == nil && !nova.travadoPeloIncerto)
        #expect(nova.temEnvioRegistrado && nova.trabalhoEnviado == doGarcom && nova.recadoEnviado == "Recado recusado")
    }

    @Test("DINHEIRO: o reenvio (que não guardou) recusado de vez nunca apaga o guardado")
    func reenvioRecusadoNaoApaga() async throws {
        let um = DadosDaBusca.id(1)
        let servidor = ServidorDaBusca(recusar: [um], semRede: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom, recado: "Recado")
        #expect(vm.travadoPeloIncerto && vm.temEnvioRegistrado)

        await vm.reenviar()
        #expect(recusadaDeVez(vm.resultadosDaChamada[um]) && !vm.travadoPeloIncerto, "agora a recusa é definitiva")
        #expect(await servidor.vagasCriadas().isEmpty)
        #expect(vm.temEnvioRegistrado && vm.trabalhoEnviado == doGarcom && vm.recadoEnviado == "Recado")
    }

    // MARK: - Correção do recado recusado (Revisor, lote 3)

    @Test("DINHEIRO: A recebeu, B recusado, C não saiu; a correção manda só B e C, com o recado novo, a mesma vaga e a chave de B",
          arguments: [false, true])
    func correcaoSoParaQuemNaoRecebeu(refazendoABusca: Bool) async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2), tres = DadosDaBusca.id(3)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", soDe: [dois], quantos: 3)
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom, recado: "Ruim")
        let vaga = try #require(enviada(vm.resultadosDaChamada[um])).vagaID
        let antes = await servidor.pedidos
        #expect(antes.map(\.profissionalID) == [um, dois] && vm.avisoDoRecado == TextosDeRecusa.enviar)

        if refazendoABusca {
            try await buscar(vm, em: sexta)
            #expect(vm.avisoDoRecado == TextosDeRecusa.enviar, "a recusa é do envio guardado, não da tela")
            #expect(enviada(vm.resultadosDaChamada[um]) != nil, "quem já recebeu volta marcado")
            for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        }
        await vm.corrigirRecado("Bom \n")

        let correcao = Array(await servidor.pedidos.dropFirst(antes.count))
        #expect(correcao.map(\.profissionalID) == [dois, tres], "quem já recebeu não é chamado de novo")
        #expect(correcao.allSatisfy { $0.recado == "Bom" && $0.vagaID == vaga && $0.trabalho == nil })
        #expect(correcao.first?.chave == antes.last?.chave, "a chave de B não muda")
        #expect(await servidor.vagasCriadas() == [vaga])
        #expect(vm.avisoDoRecado == nil && vm.trabalhoEnviado == doGarcom && vm.recadoEnviado == "Bom")
    }

    @Test("DINHEIRO: resposta perdida e recusa na repetição; a correção sai com a mesma chave e cria uma chamada só")
    func respostaPerdidaERecusaNaRepeticao() async throws {
        let um = DadosDaBusca.id(1)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", semRede: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        vm.alternarSelecao(um)
        let doGarcom = try trabalho(inicio: sexta)
        await vm.chamar(trabalho: doGarcom, recado: "Ruim")
        await vm.reenviar()
        #expect(vm.avisoDoRecado == TextosDeRecusa.enviar && !vm.travadoPeloIncerto && vm.temEnvioRegistrado)

        await vm.corrigirRecado("Bom")

        let pedidos = await servidor.pedidos
        #expect(pedidos.count == 3 && Set(pedidos.map(\.chave)).count == 1, "a mesma chave do começo ao fim")
        #expect(pedidos.last?.recado == "Bom" && pedidos.last?.trabalho == pedidos.first?.trabalho)
        #expect(enviada(vm.resultadosDaChamada[um]) != nil && vm.avisoDoRecado == nil)
        #expect(await servidor.vagasCriadas().count == 1)
    }

    @Test("A região e a recusa são do envio: outro horário não herda, e quem nem saiu vai com a região do 1º envio")
    func regiaoERecusaSaoDoEnvio() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", semRede: [um])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        vm.regiaoID = 1
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Ruim")
        await vm.reenviar()
        #expect(vm.avisoDoRecado != nil)

        vm.regiaoID = 2
        try await buscar(vm, em: sabado)
        #expect(vm.avisoDoRecado == nil && !vm.temEnvioRegistrado && vm.recadoEmCorrecao == nil)
        vm.alternarSelecao(dois)
        await vm.chamar(trabalho: try trabalho(inicio: sabado))
        #expect(await servidor.pedidos.last?.regiaoID == 2)

        vm.regiaoID = 3
        try await buscar(vm, em: sexta)
        #expect(vm.avisoDoRecado == TextosDeRecusa.enviar)
        vm.alternarSelecao(dois)
        await vm.corrigirRecado("Bom")
        let ultimo = try #require(await servidor.pedidos.last)
        #expect(ultimo.profissionalID == dois && ultimo.regiaoID == 1 && ultimo.recado == "Bom")
    }

    @Test("Fechar a folha de correção sem enviar mantém o aviso, a seleção e o que foi escrito, e nada sai")
    func fecharACorrecaoMantemTudo() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", soDe: [dois])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Ruim")
        #expect(vm.recadoEmCorrecao == "Ruim")
        let antes = await servidor.pedidos.count

        vm.escreverNaCorrecao("Ruim, mas pela metade")

        #expect(vm.recadoEmCorrecao == "Ruim, mas pela metade" && vm.avisoDoRecado != nil)
        #expect(vm.selecionados == [um, dois] && vm.recadoEnviado == "Ruim")
        #expect(await servidor.pedidos.count == antes)
        try await buscar(vm, em: sexta)
        #expect(vm.recadoEmCorrecao == "Ruim, mas pela metade")
    }

    @Test("Depois da correção, quem faltava é recusado por outro motivo: o aviso do recado sai")
    func outraRecusaDepoisDaCorrecaoTiraOAviso() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", soDe: [dois], recusar: [dois])
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Ruim")
        #expect(vm.avisoDoRecado != nil)

        await vm.corrigirRecado("Bom")

        #expect(recusadaDeVez(vm.resultadosDaChamada[dois]) && vm.avisoDoRecado == nil)
    }

    @Test("Vaga aberta com outros termos confirmados e recado recusado: a correção mostra o valor da vaga, não o digitado")
    func correcaoMostraOValorDaVagaConfirmada() async throws {
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim")
        let primeira = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(primeira, em: sexta)
        primeira.alternarSelecao(DadosDaBusca.id(1))
        await primeira.chamar(trabalho: try trabalho(inicio: sexta))

        let nova = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(nova, em: sexta)
        nova.alternarSelecao(DadosDaBusca.id(2))
        await nova.chamar(trabalho: try trabalho(inicio: sexta, valor: 25_000), recado: "Ruim")
        await nova.confirmarTermosDaVagaAberta()

        #expect(nova.avisoDoRecado != nil && nova.valorDoEnvio == Dinheiro(centavos: DadosDaBusca.valor))
    }

    @Test("Folha de correção: só o tamanho do recado segura o envio, contado como o banco (a bandeira vale 2)")
    func folhaDeCorrecaoContaComoOBanco() throws {
        let folha = RascunhoDaChamadaDaBusca(correcaoDe: try trabalho(inicio: sexta), valor: Dinheiro(centavos: DadosDaBusca.valor),
                                             recado: String(repeating: "a", count: 298) + "🇧🇷", aviso: TextosDeRecusa.enviar)
        #expect(folha.podeEnviar && folha.avisoDoRecado == TextosDeRecusa.enviar)

        folha.recado = String(repeating: "a", count: 299) + "🇧🇷"

        #expect(folha.recado.count == 300 && folha.oQueFalta == TextosChamadaDireta.recadoLongo)
    }

    // MARK: - Quem já recebeu não sai de novo enquanto a tela existir

    @Test("DINHEIRO: corrigir com só quem já recebeu não manda nada; refeita a busca, A não sai e B usa a mesma chave")
    func corrigirComSoQuemRecebeuERefazer() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2), tres = DadosDaBusca.id(3)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", soDe: [dois], quantos: 3)
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Ruim")
        let antes = await servidor.pedidos
        for pessoa in [dois, tres] { vm.alternarSelecao(pessoa) }
        vm.escreverNaCorrecao("Bom")

        await vm.corrigirRecado("Bom")

        #expect(await servidor.pedidos.count == antes.count, "não há a quem mandar")
        #expect(vm.avisoDoRecado == TextosDeRecusa.enviar && vm.recadoEmCorrecao == "Bom" && vm.recadoEnviado == "Ruim")

        try await buscar(vm, em: sexta)
        #expect(vm.avisoDoRecado != nil && vm.recadoEmCorrecao == "Bom")
        for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        await vm.corrigirRecado("Bom")

        let depois = Array(await servidor.pedidos.dropFirst(antes.count))
        #expect(depois.map(\.profissionalID) == [dois, tres])
        #expect(depois.first?.chave == antes.last?.chave)
    }

    @Test("DINHEIRO: corrigir com B e C e refazer: quem recebeu não sai, e B segue com a mesma chave enquanto não recebeu")
    func corrigirERefazerMantemAChaveDeQuemFalta() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2), tres = DadosDaBusca.id(3)
        let servidor = ServidorDaBusca(recadoRecusado: "Ruim", soDe: [dois], recusar: [dois], quantos: 3)
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta), recado: "Ruim")
        let chaveDeB = await servidor.pedidos.last?.chave
        await vm.corrigirRecado("Bom")
        #expect(enviada(vm.resultadosDaChamada[tres]) != nil && recusadaDeVez(vm.resultadosDaChamada[dois]))
        let antes = await servidor.pedidos.count

        try await buscar(vm, em: sexta)
        #expect(enviada(vm.resultadosDaChamada[um]) != nil && enviada(vm.resultadosDaChamada[tres]) != nil)
        for pessoa in [um, dois, tres] { vm.alternarSelecao(pessoa) }
        await vm.reenviar()

        let depois = Array(await servidor.pedidos.dropFirst(antes))
        #expect(depois.map(\.profissionalID) == [dois] && depois.first?.chave == chaveDeB)
    }

    @Test("Sem recusa nenhuma: refazer a busca e escolher quem já recebeu não chama de novo; outro horário é outra chamada")
    func refazerNaoChamaDeNovoQuemRecebeu() async throws {
        let um = DadosDaBusca.id(1), dois = DadosDaBusca.id(2)
        let servidor = ServidorDaBusca()
        let vm = BuscaDeProfissionaisViewModel(fonte: servidor, estabelecimentoID: casaID)
        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] { vm.alternarSelecao(pessoa) }
        await vm.chamar(trabalho: try trabalho(inicio: sexta))

        try await buscar(vm, em: sexta)
        for pessoa in [um, dois] {
            #expect(enviada(vm.resultadosDaChamada[pessoa]) != nil)
            vm.alternarSelecao(pessoa)
        }
        await vm.reenviar()
        #expect(await servidor.pedidos.count == 2)

        try await buscar(vm, em: sabado)
        #expect(vm.resultadosDaChamada.isEmpty, "a marca é do serviço e horário")
    }
}
