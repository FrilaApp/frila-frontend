@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// A publicação ou a escala que a pessoa abre enquanto a procura ainda espera.
@MainActor
private final class FormularioDaCasa {
    var aberto = false
}

/// Só a primeira chamada espera na porteira; as seguintes passam.
private actor SoAPrimeiraEspera {
    let porta = PorteiraDeLeitura()
    private var jaEsperou = false

    func passar() async {
        if jaEsperou { return }
        jaEsperou = true
        await porta.esperar()
    }
}

/// Segura uma leitura até o teste mandar seguir.
private actor PorteiraDeLeitura {
    private var continuacao: CheckedContinuation<Void, Never>?
    private var liberada = false
    private(set) var chegou = false

    func esperar() async {
        chegou = true
        if liberada { return }
        await withCheckedContinuation { continuacao = $0 }
    }

    func liberar() {
        liberada = true
        continuacao?.resume()
        continuacao = nil
    }
}

/// Uma lista de casas que o teste troca no meio (a conta entrou ou saiu de uma casa) e conta quantas vezes foi lida.
private actor CasasDaConta {
    private var casas: [EstabelecimentoDaConta]
    private(set) var leituras = 0
    var falha: Error?

    init(_ casas: [EstabelecimentoDaConta]) { self.casas = casas }

    func trocar(_ novas: [EstabelecimentoDaConta]) { casas = novas }
    func falhar(com erro: Error?) { falha = erro }

    func ler() throws -> [EstabelecimentoDaConta] {
        leituras += 1
        if let falha { throw falha }
        return casas
    }
}

/// Trocar de casa (RF21; `meus_estabelecimentos` + `meu_estabelecimento`, sem RPC de troca) e a casa escolhida: ela só vive na
/// sessão e nada de uma casa ou de uma conta aparece em outra (o app já teve vazamento entre contas, #989).
@MainActor
@Suite("Trocar de casa e a casa escolhida")
struct TrocarDeCasaTests {
    private let bistro = EstabelecimentoDaConta(id: UUID(uuidString: "30000000-0000-0000-0000-000000000001")!, nome: "Bistrô Ipê", papel: .administrador)
    private let cantina = EstabelecimentoDaConta(id: UUID(uuidString: "30000000-0000-0000-0000-000000000002")!, nome: "Cantina da Esquina", papel: .operador)
    private let padaria = EstabelecimentoDaConta(id: UUID(uuidString: "30000000-0000-0000-0000-000000000003")!, nome: "Padaria do Bairro", papel: .operador)
    private let conta: Conta

    init() throws {
        conta = Conta(
            id: UUID(), perfil: .contratante, nome: "Responsável", telefone: "61988887777", email: "contratante@frila.app",
            nascimento: try DataCivil(ano: 1995, mes: 5, dia: 15), estado: .ativa
        )
    }

    private func fluxo(_ casas: CasasDaConta) -> FluxoDoContratanteViewModel {
        let conta = conta
        return FluxoDoContratanteViewModel(meusEstabelecimentos: { try await casas.ler() }, minhaConta: { conta })
    }

    // MARK: Aviso de um turno ou de uma vaga de outra casa

    /// O painel do contrato, que tem vaga e turno, na casa `dona`; as outras vêm vazias, e a de `semResposta` falha.
    private func fluxoComAviso(na dona: EstabelecimentoDaConta?, casas: [EstabelecimentoDaConta]? = nil,
                               semResposta: UUID? = nil) throws -> (FluxoDoContratanteViewModel, turno: UUID, vaga: UUID) {
        let doContrato = try FixturesDoContrato.carregar("painel", como: ContratoAPI.PainelDTO.self).dominio()
        let turnoID = try #require(doContrato.vagas.flatMap(\.posicoes).compactMap(\.turnoID).first)
        let vagaID = try #require(doContrato.vagas.first?.vaga.id)
        let daConta = casas ?? [bistro, cantina]
        let conta = conta
        let donaID = dona?.id
        let modelo = FluxoDoContratanteViewModel(meusEstabelecimentos: { daConta }, minhaConta: { conta }, painelDaCasa: { id in
            if id == semResposta { throw ErroDaApi(codigo: .semRede) }
            return Painel(estabelecimentoID: id, vagas: id == donaID ? doContrato.vagas : [], checkinsPendentes: [])
        })
        return (modelo, turnoID, vagaID)
    }

    @Test("O aviso de um turno ou de uma vaga de outra casa da conta passa para a casa dela")
    func avisoDeOutraCasa() async throws {
        let (modelo, turnoID, vagaID) = try fluxoComAviso(na: cantina)
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .trocouPara(cantina))
        #expect(modelo.estado == .vagas(cantina))
        #expect(modelo.avisosConferidos == 1)

        modelo.escolher(bistro.id)
        #expect(await modelo.abrirACasa(do: .vaga(vagaID), aviso: 2) == .trocouPara(cantina))
        #expect(modelo.estado == .vagas(cantina))
    }

    @Test("O que é da casa em uso não troca de casa")
    func avisoDaCasaEmUso() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: bistro)
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .semTroca)
        #expect(modelo.estado == .vagas(bistro))
    }

    @Test("Quem não faz mais parte da casa do aviso é avisado, também com uma casa só, e a casa em uso fica")
    func avisoDeNenhumaCasa() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: nil, casas: [bistro])
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .nenhumaCasa)
        #expect(modelo.estado == .vagas(bistro))
    }

    @Test("Se uma casa não responde e o turno não aparece, a procura diz isso e a casa em uso fica")
    func avisoComCasaSemResposta() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: cantina, semResposta: cantina.id)
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .semResposta)
        #expect(modelo.estado == .vagas(bistro))
    }

    @Test("Tentar novamente de um aviso antigo, depois de um mais novo, não troca de casa")
    func tentativaDeAvisoAntigo() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: cantina)
        await modelo.carregar()
        _ = await modelo.abrirACasa(do: .turno(UUID()), aviso: 2)

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .semTroca)
        #expect(modelo.estado == .vagas(bistro))
        #expect(modelo.avisosConferidos == 2)
    }

    @Test("A procura que ainda esperava quando chegou um aviso mais novo não muda nada")
    func procuraAntigaDescartada() async throws {
        let doContrato = try FixturesDoContrato.carregar("painel", como: ContratoAPI.PainelDTO.self).dominio()
        let turnoID = try #require(doContrato.vagas.flatMap(\.posicoes).compactMap(\.turnoID).first)
        let casas = [bistro, cantina]
        let conta = conta
        let cantinaID = cantina.id
        let espera = SoAPrimeiraEspera()
        let modelo = FluxoDoContratanteViewModel(meusEstabelecimentos: { casas }, minhaConta: { conta }, painelDaCasa: { id in
            if id == cantinaID { await espera.passar() }
            return Painel(estabelecimentoID: id, vagas: id == cantinaID ? doContrato.vagas : [], checkinsPendentes: [])
        })
        await modelo.carregar()

        let antiga = Task { await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) }
        while !(await espera.porta.chegou) { await Task.yield() }
        _ = await modelo.abrirACasa(do: .turno(UUID()), aviso: 2)
        await espera.porta.liberar()

        #expect(await antiga.value == .semTroca)
        #expect(modelo.estado == .vagas(bistro))
    }

    @Test("O OK de um aviso sem casa não apaga a navegação de um aviso que chegou depois")
    func okDeAvisoAntigo() async throws {
        let (modelo, _, _) = try fluxoComAviso(na: nil)
        let roteador = RoteadorDoContratante()
        roteador.abrir(.turno(turnoID: UUID()))
        let segundo = UUID()
        roteador.abrir(.turno(turnoID: segundo))

        modelo.fecharAvisoSemCasa(aviso: 1, no: roteador)
        #expect(roteador.caminho == [.turno(turnoID: segundo)])

        modelo.fecharAvisoSemCasa(aviso: 2, no: roteador)
        #expect(roteador.caminho.isEmpty)
    }

    @Test("Aberto pelo aviso já sem nenhuma casa na conta, o app diz que o aviso é de uma casa que não está nela")
    func semNenhumaCasaAoAbrir() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: nil, casas: [])
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1) == .nenhumaCasa)
        #expect(modelo.avisosConferidos == 1)
    }

    @Test("Com um formulário aberto, o aviso de outra casa diz de qual é e não troca")
    func formularioAbertoNaoTroca() async throws {
        let (modelo, turnoID, _) = try fluxoComAviso(na: cantina)
        await modelo.carregar()

        #expect(await modelo.abrirACasa(do: .turno(turnoID), aviso: 1, podeTrocar: { false }) == .deOutraCasa(cantina))
        #expect(modelo.estado == .vagas(bistro))
    }

    @Test("Escala aberta entre o pedido e a resposta: a resposta tardia não troca de casa")
    func formularioAbertoDuranteAProcura() async throws {
        let doContrato = try FixturesDoContrato.carregar("painel", como: ContratoAPI.PainelDTO.self).dominio()
        let turnoID = try #require(doContrato.vagas.flatMap(\.posicoes).compactMap(\.turnoID).first)
        let casas = [bistro, cantina]
        let conta = conta
        let cantinaID = cantina.id
        let espera = SoAPrimeiraEspera()
        let modelo = FluxoDoContratanteViewModel(meusEstabelecimentos: { casas }, minhaConta: { conta }, painelDaCasa: { id in
            if id == cantinaID { await espera.passar() }
            return Painel(estabelecimentoID: id, vagas: id == cantinaID ? doContrato.vagas : [], checkinsPendentes: [])
        })
        await modelo.carregar()
        let formulario = FormularioDaCasa()

        let procura = Task { await modelo.abrirACasa(do: .turno(turnoID), aviso: 1, podeTrocar: { !formulario.aberto }) }
        while !(await espera.porta.chegou) { await Task.yield() }
        formulario.aberto = true
        await espera.porta.liberar()

        #expect(await procura.value == .deOutraCasa(cantina))
        #expect(modelo.estado == .vagas(bistro))
    }

    // MARK: A casa escolhida

    @Test("Sem escolha vale a primeira casa do servidor, e as casas da conta ficam na lista")
    func primeiraCasa() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)

        await modelo.carregar()

        #expect(modelo.estado == .vagas(bistro))
        #expect(modelo.escolhidaID == bistro.id)
        #expect(modelo.casas == [bistro, cantina])
    }

    @Test("Escolher outra casa troca o estado sem ir ao servidor, e uma casa que a conta não tem é ignorada")
    func escolhe() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()

        modelo.escolher(cantina.id)
        #expect(modelo.estado == .vagas(cantina))
        #expect(modelo.escolhidaID == cantina.id)

        modelo.escolher(padaria.id)
        #expect(modelo.estado == .vagas(cantina))
        #expect(modelo.escolhidaID == cantina.id)
        #expect(await casas.leituras == 1)
    }

    @Test("A escolha sobrevive a uma nova leitura enquanto a conta ainda é membro da casa")
    func escolhaSobrevive() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        modelo.escolher(cantina.id)

        await modelo.carregar()

        #expect(modelo.estado == .vagas(cantina))
    }

    @Test("A conta que saiu da casa escolhida volta para a primeira: o app nunca fala de uma casa que não é dela")
    func escolhaQueDeixouDeSerDaConta() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        modelo.escolher(cantina.id)
        await casas.trocar([bistro])

        await modelo.carregar()

        #expect(modelo.estado == .vagas(bistro))
        #expect(modelo.escolhidaID == bistro.id)
        #expect(modelo.casas == [bistro])
    }

    @Test("Outra conta no mesmo aparelho começa sem escolha: nada da casa de uma conta aparece na outra")
    func outraContaComecaSemEscolha() async {
        let primeira = fluxo(CasasDaConta([bistro, cantina]))
        await primeira.carregar()
        primeira.escolher(cantina.id)
        #expect(primeira.escolhidaID == cantina.id)

        // Sair da conta, a sessão vencer ou entrar com outra tira o fluxo da tela, e o modelo da sessão vai junto.
        let segunda = fluxo(CasasDaConta([padaria, cantina]))
        #expect(segunda.escolhidaID == nil)
        #expect(segunda.casas.isEmpty)
        #expect(segunda.estado == .carregando)

        await segunda.carregar()

        // A outra conta também é membro da Cantina, mas a escolha da primeira não passa para ela.
        #expect(segunda.estado == .vagas(padaria))
        #expect(segunda.escolhidaID == padaria.id)
    }

    @Test("Abrir uma casa pelo convite aceito: a leitura vai direto para ela, mesmo que a escolha anterior seja outra")
    func abreACasaDoConvite() async {
        let casas = CasasDaConta([bistro])
        let modelo = fluxo(casas)
        await modelo.carregar()
        await casas.trocar([bistro, padaria])

        await modelo.carregar(preferindo: padaria.id)

        #expect(modelo.estado == .vagas(padaria))
        #expect(modelo.escolhidaID == padaria.id)
        #expect(modelo.casas == [bistro, padaria])
    }

    @Test("Quem estava no cadastro e aceitou um convite passa para Minhas vagas ao atualizar as casas")
    func atualizarSaiDoCadastro() async {
        let casas = CasasDaConta([])
        let modelo = fluxo(casas)
        await modelo.carregar()
        #expect(modelo.estado == .cadastro(conta))

        await casas.trocar([padaria])
        await modelo.atualizarCasas()

        #expect(modelo.estado == .vagas(padaria))
        #expect(modelo.casas == [padaria])
    }

    @Test("Atualizar as casas não troca a tela de quem está numa casa, só a lista de casas")
    func atualizarMantemACasa() async {
        let casas = CasasDaConta([bistro])
        let modelo = fluxo(casas)
        await modelo.carregar()
        modelo.escolher(bistro.id)
        await casas.trocar([bistro, padaria])

        await modelo.atualizarCasas()

        #expect(modelo.estado == .vagas(bistro))
        #expect(modelo.casas == [bistro, padaria])
    }

    @Test("Se a casa em uso deixou de ser da conta, atualizar recomeça a leitura inteira")
    func atualizarSemACasaEmUso() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        await casas.trocar([cantina])

        await modelo.atualizarCasas()

        #expect(modelo.estado == .vagas(cantina))
        #expect(modelo.casas == [cantina])
    }

    @Test("Falha ao atualizar as casas mantém tudo como está")
    func atualizarComFalha() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        await casas.falhar(com: ErroDaApi(codigo: .semRede))

        await modelo.atualizarCasas()

        #expect(modelo.estado == .vagas(bistro))
        #expect(modelo.casas == [bistro, cantina])
    }

    @Test("Falha ao ler as casas esvazia a lista de casas: o erro não deixa casa antiga para trás")
    func falhaEsvaziaAsCasas() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        await casas.falhar(com: ErroDaApi(codigo: .semRede))

        await modelo.carregar()

        #expect(modelo.estado == .offline)
        #expect(modelo.casas.isEmpty)
    }

    // MARK: A tela de troca

    @Test("A lista de casas é a do servidor, lida a cada abertura")
    func listaDeCasas() async {
        let casas = CasasDaConta([bistro, cantina, padaria])
        let tela = TrocarDeCasaViewModel(listar: { try await casas.ler() })
        #expect(tela.estado == .carregando)

        await tela.carregar()
        #expect(tela.estado == .conteudo([bistro, cantina, padaria]))

        await casas.trocar([bistro])
        await tela.carregar()
        #expect(tela.estado == .conteudo([bistro]))
        #expect(await casas.leituras == 2)
    }

    @Test("Falha ou prazo vencido na lista de casas viram erro com Tentar novamente, e a leitura seguinte recupera")
    func listaDeCasasComFalha() async {
        let casas = CasasDaConta([bistro, cantina])
        await casas.falhar(com: ErroDaApi(codigo: .semRede))
        let tela = TrocarDeCasaViewModel(listar: { try await casas.ler() })

        await tela.carregar()
        #expect(tela.estado == .erro)

        await casas.falhar(com: nil)
        await tela.carregar()
        #expect(tela.estado == .conteudo([bistro, cantina]))

        let lenta = TrocarDeCasaViewModel(prazo: .milliseconds(50), listar: {
            try await Task.sleep(for: .seconds(30))
            return []
        })
        await lenta.carregar()
        #expect(lenta.estado == .erro)
    }

    // MARK: As linhas da Conta sem o perfil (P3-b da revisão do #1001)

    @Test("Com o perfil em erro (404 de bloqueio), a casa da lista segura as linhas: Equipe da casa para o admin, Trocar de casa para quem tem duas")
    func linhasSemOPerfil() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = fluxo(casas)
        await modelo.carregar()
        // O perfil público dessa casa responde 404: a Conta fica com o erro e sem a casa do perfil.
        let comErro = PerfilEstabelecimentoViewModel(
            estabelecimentos: { try await casas.ler() }, publico: { _ in throw ErroDaApi(codigo: .naoEncontrado) }
        )
        await comErro.carregar()
        #expect(comErro.mensagemErro != nil)
        #expect(comErro.estabelecimento == nil)

        let emUso = modelo.casaEmUso(doPerfil: comErro.estabelecimento)
        #expect(emUso == bistro)
        let linhas = LinhasDaCasaNaConta(casa: emUso, casas: modelo.casas)
        #expect(linhas.equipe, "o administrador continua vendo Equipe da casa")
        #expect(linhas.trocar, "quem tem duas casas continua vendo Trocar de casa")
    }

    @Test("As linhas seguem o papel e a quantidade de casas: operador sem equipe, uma casa só sem troca, e sem casa nenhuma só o convite")
    func linhasPorPapelEQuantidade() {
        let operadora = LinhasDaCasaNaConta(casa: cantina, casas: [cantina])
        #expect(!operadora.equipe)
        #expect(!operadora.trocar)
        // A leitura mais nova da lista de casas vale mais que a casa que a tela já tinha (perdeu a administração).
        let perdeu = LinhasDaCasaNaConta(casa: bistro, casas: [EstabelecimentoDaConta(id: bistro.id, nome: bistro.nome, papel: .operador), cantina])
        #expect(!perdeu.equipe)
        #expect(perdeu.trocar)
        let semCasa = LinhasDaCasaNaConta(casa: nil, casas: [])
        #expect(!semCasa.equipe)
        #expect(!semCasa.trocar)
    }

    // MARK: O perfil da casa escolhida

    /// A leitura do perfil da Cantina espera na porteira (se houver); com `falhaAoLiberar`, ao seguir ela falha em vez de responder.
    private func perfil(_ casas: CasasDaConta, porteira: PorteiraDeLeitura? = nil, falhaAoLiberar: Bool = false) -> PerfilEstabelecimentoViewModel {
        let aqui = (bistro, cantina)
        return PerfilEstabelecimentoViewModel(
            estabelecimentos: { try await casas.ler() },
            publico: { id in
                if let porteira, id == aqui.1.id {
                    await porteira.esperar()
                    if falhaAoLiberar { throw ErroDaApi(codigo: .semRede) }
                }
                return PerfilPublico(
                    id: id, tipo: .estabelecimento, nome: id == aqui.0.id ? "Bistrô Ipê" : "Cantina da Esquina",
                    reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
                )
            }
        )
    }

    @Test("O perfil mostra a casa escolhida; sem escolha, a primeira; e uma escolha que não é mais da conta cai na primeira")
    func perfilDaCasaEscolhida() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = perfil(casas)

        await modelo.carregar()
        #expect(modelo.estabelecimento == bistro)

        await modelo.carregar(preferindo: cantina.id)
        #expect(modelo.estabelecimento == cantina)
        #expect(modelo.perfilPublico?.nome == "Cantina da Esquina")

        await modelo.carregar(preferindo: padaria.id)
        #expect(modelo.estabelecimento == bistro)
    }

    @Test("Ao trocar de casa, nada da casa anterior fica na tela enquanto a nova carrega")
    func nadaDaCasaAnteriorNaTroca() async {
        let casas = CasasDaConta([bistro, cantina])
        let porteira = PorteiraDeLeitura()
        let modelo = perfil(casas, porteira: porteira)
        await modelo.carregar()
        #expect(modelo.estabelecimento == bistro)

        let troca = Task { await modelo.carregar(preferindo: cantina.id) }
        while await !porteira.chegou { await Task.yield() }

        // A leitura da Cantina está em voo: a tela já não mostra o Bistrô.
        #expect(modelo.estabelecimento == nil)
        #expect(modelo.perfilPublico == nil)
        #expect(modelo.carregando)

        await porteira.liberar()
        await troca.value
        #expect(modelo.estabelecimento == cantina)
        #expect(!modelo.carregando)
    }

    @Test("A resposta atrasada da casa anterior não sobrescreve a da casa nova")
    func respostaAtrasadaNaoSobrescreve() async {
        let casas = CasasDaConta([bistro, cantina])
        let porteira = PorteiraDeLeitura()
        let modelo = perfil(casas, porteira: porteira)

        // A 1ª chamada (Cantina) fica presa na leitura do perfil; a 2ª (Bistrô) é a casa que a tela passou a mostrar.
        let antiga = Task { await modelo.carregar(preferindo: cantina.id) }
        while await !porteira.chegou { await Task.yield() }
        await modelo.carregar(preferindo: bistro.id)
        #expect(modelo.estabelecimento == bistro)

        await porteira.liberar()
        await antiga.value

        #expect(modelo.estabelecimento == bistro)
        #expect(modelo.perfilPublico?.nome == "Bistrô Ipê")
        #expect(!modelo.carregando)
        #expect(modelo.mensagemErro == nil)
    }

    @Test("A chamada antiga que falha depois da nova terminar não mostra erro")
    func falhaAtrasadaNaoMostraErro() async {
        let casas = CasasDaConta([bistro, cantina])
        let porteira = PorteiraDeLeitura()
        let modelo = perfil(casas, porteira: porteira, falhaAoLiberar: true)

        let antiga = Task { await modelo.carregar(preferindo: cantina.id) }
        while await !porteira.chegou { await Task.yield() }
        await modelo.carregar(preferindo: bistro.id)

        await porteira.liberar()
        await antiga.value

        #expect(modelo.estabelecimento == bistro)
        #expect(modelo.perfilPublico?.nome == "Bistrô Ipê")
        #expect(modelo.mensagemErro == nil)
        #expect(!modelo.carregando)
    }

    @Test("Chamada cancelada, mesmo que a leitura termine, não grava nada")
    func canceladaNaoGrava() async {
        let casas = CasasDaConta([bistro, cantina])
        let porteira = PorteiraDeLeitura()
        let modelo = perfil(casas, porteira: porteira)

        let tarefa = Task { await modelo.carregar(preferindo: cantina.id) }
        while await !porteira.chegou { await Task.yield() }
        tarefa.cancel()
        await porteira.liberar()
        await tarefa.value

        #expect(modelo.estabelecimento == nil)
        #expect(modelo.perfilPublico == nil)
        #expect(modelo.mensagemErro == nil)
        #expect(!modelo.carregando)
    }

    @Test("Tentar de novo depois de uma falha relê a casa escolhida, não a primeira da lista")
    func tentarDeNovoNaCasaEscolhida() async {
        let casas = CasasDaConta([bistro, cantina])
        let modelo = perfil(casas)
        await casas.falhar(com: ErroDaApi(codigo: .semRede))

        await modelo.carregar(preferindo: cantina.id)
        #expect(modelo.mensagemErro != nil)
        #expect(modelo.estabelecimento == nil)

        await casas.falhar(com: nil)
        await modelo.tentarDeNovo()

        #expect(modelo.estabelecimento == cantina)
        #expect(modelo.perfilPublico?.nome == "Cantina da Esquina")
        #expect(modelo.mensagemErro == nil)
        #expect(!modelo.carregando)
    }

    @Test("Conta que ficou sem casa não mostra a casa antiga no perfil")
    func contaSemCasaNoPerfil() async {
        let casas = CasasDaConta([bistro])
        let modelo = perfil(casas)
        await modelo.carregar()
        #expect(modelo.estabelecimento == bistro)

        await casas.trocar([])
        await modelo.carregar()

        #expect(modelo.estabelecimento == nil)
        #expect(modelo.perfilPublico == nil)
    }
}
