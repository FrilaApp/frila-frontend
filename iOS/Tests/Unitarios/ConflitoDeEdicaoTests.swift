import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// Dois aparelhos sobre o mesmo perfil: a tela usa esta api, e o outro aparelho escreve direto na `base`.
private final class ApiDoPerfilComVersao: ApiClienteEncaminhador, @unchecked Sendable {
    /// Servidor anterior à 0.2.164: não manda a versão.
    var semVersao = false
    /// A apresentação é gravada e a resposta não chega, uma vez.
    var perderARespostaDaApresentacao = false
    /// Roda enquanto o pedido das regiões está no ar.
    var duranteAsRegioes: (@MainActor @Sendable () -> Void)?
    private(set) var apresentacoes: [ApresentacaoDoProfissional] = []
    private(set) var versoesDasRegioes: [String?] = []
    private(set) var versoesDosServicos: [String?] = []

    override func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        let lido = try await base.meuPerfilDetalhado()
        guard semVersao else { return lido }
        return PerfilProfissionalDetalhado(
            perfil: lido.perfil, apresentacao: lido.apresentacao, ondeTrabalhei: lido.ondeTrabalhei,
            experienciaFaixa: lido.experienciaFaixa, cursos: lido.cursos, idiomas: lido.idiomas, regioes: lido.regioes,
            atendeTodoDF: lido.atendeTodoDF
        )
    }

    override func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado {
        apresentacoes.append(apresentacao)
        let gravado = try await base.atualizarApresentacaoProfissional(apresentacao)
        if perderARespostaDaApresentacao {
            perderARespostaDaApresentacao = false
            throw ErroDaApi(codigo: .semRede)
        }
        return gravado
    }

    override func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado {
        versoesDasRegioes.append(regioes.versaoVista)
        await duranteAsRegioes?()
        return try await base.definirRegioesAtendidas(regioes)
    }

    override func servicosComVersao() async throws -> ServicosComVersao {
        let lido = try await base.servicosComVersao()
        return semVersao ? ServicosComVersao(servicos: lido.servicos, versao: nil) : lido
    }

    override func definirServicos(_ servicos: [ServicoOferecido], versaoVista: String?) async throws -> ServicosComVersao {
        versoesDosServicos.append(versaoVista)
        return try await base.definirServicos(servicos, versaoVista: versaoVista)
    }
}

@MainActor
@Suite("Conflito de edição: o que mudou em outro aparelho não é gravado por cima", .timeLimit(.minutes(1)))
struct ConflitoDeEdicaoTests {
    private let api = ApiDoPerfilComVersao()

    // MARK: Regiões

    private func outroAparelhoEscolhe(_ regioes: [Int]) async throws {
        _ = try await api.base.definirRegioesAtendidas(RegioesAtendidas(regioes: regioes))
    }

    private func regioesGuardadas() async throws -> Set<Int> {
        Set(try await api.base.meuPerfilDetalhado().regioes.map(\.id))
    }

    /// A tela aberta com a região 1 guardada.
    private func telaDeRegioes() async throws -> ApresentacaoERegioesViewModel {
        try await outroAparelhoEscolhe([1])
        let tela = ApresentacaoERegioesViewModel(api: api)
        await tela.carregar()
        return tela
    }

    /// A pessoa marca a 2, outro aparelho guarda a 3, e o salvar bate no conflito.
    private func telaEmConflito() async throws -> ApresentacaoERegioesViewModel {
        let tela = try await telaDeRegioes()
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscolhe([3])
        #expect(await tela.salvar() == false)
        return tela
    }

    @Test("Pega: o salvar não mandava a versão da leitura, e gravava sem conferir")
    func aVersaoDaLeituraVai() async throws {
        let tela = try await telaDeRegioes()
        tela.alternarRegiao(id: 2)

        #expect(await tela.salvar())

        #expect(api.versoesDasRegioes.count == 1)
        #expect(api.versoesDasRegioes.first?.flatMap { $0 } != nil)
    }

    @Test("Pega: a região de outro aparelho era apagada sem aviso")
    func conflitoAvisaENaoGrava() async throws {
        let tela = try await telaEmConflito()
        let salva = try #require(try await api.base.meuPerfilDetalhado().regioes.first)

        #expect(tela.conflito == ConflitoDeRegioes(mensagem: TextosDoConflito.regioesMudaramNadaSalvo,
                                                   salvo: TextosDoConflito.salvoAgora(salva.nome), escolher: true))
        #expect(tela.regioesSelecionadas == [1, 2], "o escolhido não é trocado antes da escolha")
        #expect(await tela.salvar() == false)
        #expect(api.versoesDasRegioes.count == 1, "sem escolher, não sai outro pedido")
        #expect(try await regioesGuardadas() == [3])
    }

    @Test("Pega: não havia como ficar com o que está salvo")
    func usarOSalvo() async throws {
        let tela = try await telaEmConflito()

        tela.usarOSalvo()

        #expect(tela.conflito == nil)
        #expect(tela.regioesSelecionadas == [3])
        #expect(await tela.salvar())
        #expect(api.versoesDasRegioes.count == 1, "igual ao salvo, não há o que mandar")
        #expect(try await regioesGuardadas() == [3])
    }

    @Test("Pega: manter o da tela não levava a versão nova, ou gravava antes do Salvar")
    func manterESalvar() async throws {
        let tela = try await telaEmConflito()

        tela.manterOQueEstaNaTela()

        #expect(tela.conflito == nil)
        #expect(try await regioesGuardadas() == [3], "quem grava é o Salvar")
        #expect(await tela.salvar())
        #expect(try await regioesGuardadas() == [1, 2])
    }

    @Test("Pega: o segundo conflito seguido não avisava")
    func doisConflitos() async throws {
        let tela = try await telaEmConflito()
        tela.manterOQueEstaNaTela()
        try await outroAparelhoEscolhe([4])

        #expect(await tela.salvar() == false)

        #expect(tela.conflito?.escolher == true)
        tela.manterOQueEstaNaTela()
        #expect(await tela.salvar())
        #expect(try await regioesGuardadas() == [1, 2])
    }

    @Test("Pega: quem desfez a escolha durante o envio ficava preso no aviso com botões")
    func desfeitoDuranteOEnvio() async throws {
        let tela = try await telaDeRegioes()
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscolhe([3])
        api.duranteAsRegioes = { tela.alternarRegiao(id: 2) }

        #expect(await tela.salvar() == false)

        #expect(tela.conflito?.escolher == false)
        #expect(tela.regioesSelecionadas == [3], "sem ter o que manter, a lista passa a ser a salva")
        api.duranteAsRegioes = nil
        #expect(await tela.salvar())
        #expect(tela.conflito == nil)
    }

    @Test("Pega: a releitura com o aviso aberto trocava as regiões antes da escolha")
    func releituraComOAvisoAberto() async throws {
        let tela = try await telaEmConflito()
        // Volta ao que tinha sido lido: sem a guarda, a releitura a trataria como não mexida.
        tela.alternarRegiao(id: 2)

        await tela.carregar()

        #expect(tela.regioesSelecionadas == [1])
        #expect(tela.conflito?.escolher == true)
    }

    @Test("Pega: a releitura trazia a versão nova junto das regiões antigas, e o salvar apagava sem aviso")
    func releituraNaoAvancaAVersaoDeQuemMexeu() async throws {
        let tela = try await telaDeRegioes()
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscolhe([3])
        await tela.carregar()

        #expect(await tela.salvar() == false)

        #expect(tela.conflito?.escolher == true)
        #expect(try await regioesGuardadas() == [3])
    }

    @Test("Pega: as regiões da resposta da apresentação entravam na tela com a versão velha")
    func regiaoDaRespostaDaApresentacao() async throws {
        let tela = try await telaDeRegioes()
        try await outroAparelhoEscolhe([3])
        tela.sobreMim = "Escrito aqui"

        #expect(await tela.salvar())

        #expect(tela.regioesSelecionadas == [1])
        #expect(api.versoesDasRegioes.isEmpty, "quem não mexeu nas regiões não as manda")
        #expect(try await regioesGuardadas() == [3])
    }

    @Test("Pega: dizia que nada foi salvo com a apresentação já gravada")
    func conflitoDepoisDaApresentacao() async throws {
        let tela = try await telaDeRegioes()
        tela.sobreMim = "Escrito aqui"
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscolhe([3])

        #expect(await tela.salvar() == false)

        #expect(tela.conflito?.mensagem == TextosDoConflito.regioesMudaramSemSalvar)
        #expect(try await api.base.meuPerfilDetalhado().apresentacao == "Escrito aqui")
    }

    @Test("Pega: depois de um envio sem resposta, voltar ao texto lido não mandava nada e dizia que salvou")
    func respostaPerdidaDaApresentacao() async throws {
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "Antes"))
        let tela = try await telaDeRegioes()
        tela.sobreMim = "Depois"
        api.perderARespostaDaApresentacao = true
        #expect(await tela.salvar() == false)

        tela.sobreMim = "Antes"
        #expect(await tela.salvar())

        #expect(api.apresentacoes.count == 2)
        #expect(api.apresentacoes.last?.manter.contains(.apresentacao) == false)
        #expect(try await api.base.meuPerfilDetalhado().apresentacao == "Antes")
    }

    @Test("Guarda: o servidor sem o campo de versão não a recebe")
    func servidorSemVersaoNasRegioes() async throws {
        api.semVersao = true
        let tela = try await telaDeRegioes()
        tela.alternarRegiao(id: 2)

        #expect(await tela.salvar())

        #expect(api.versoesDasRegioes == [nil])
    }

    // MARK: Serviços

    private struct Cena {
        let tela: ServicosDoProfissionalViewModel
        let primeira: UUID
        let segunda: UUID
    }

    private func diaria(_ funcao: UUID, _ centavos: Int, ate maximo: Int? = nil) -> ServicoOferecido {
        ServicoOferecido(funcaoID: funcao, unidade: .diaria, valorCentavos: centavos, valorMaxCentavos: maximo, horasIncluidas: 8)
    }

    private func outroAparelhoGrava(_ servicos: [ServicoOferecido]) async throws {
        _ = try await api.base.definirServicos(servicos)
    }

    private func guardado(_ funcao: UUID) async throws -> Int? {
        try await api.base.meusServicos().first { $0.id == funcao }?.servico.valorCentavos
    }

    /// Duas funções com preço, e a tela aberta.
    private func telaDeServicos() async throws -> Cena {
        let funcoes = try await api.base.funcoes().prefix(2).map(\.id)
        let primeira = try #require(funcoes.first)
        let segunda = try #require(funcoes.last)
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(funcoes: [primeira, segunda]))
        try await outroAparelhoGrava([diaria(primeira, 10_000), diaria(segunda, 10_000)])
        let tela = ServicosDoProfissionalViewModel(api: api)
        await tela.carregar()
        return Cena(tela: tela, primeira: primeira, segunda: segunda)
    }

    private func digitar(_ valor: String, em funcao: UUID, de tela: ServicosDoProfissionalViewModel) throws {
        let linha = try #require(tela.rascunhos.firstIndex { $0.id == funcao })
        tela.rascunhos[linha].valor = valor
    }

    private func valor(_ funcao: UUID, em tela: ServicosDoProfissionalViewModel) -> String? {
        tela.rascunhos.first { $0.id == funcao }?.valor
    }

    @Test("Pega: o salvar de serviços não mandava a versão, nem guardava a da resposta")
    func aVersaoDosServicosVai() async throws {
        let cena = try await telaDeServicos()
        try digitar("150,00", em: cena.primeira, de: cena.tela)
        await cena.tela.salvar()
        try digitar("160,00", em: cena.primeira, de: cena.tela)
        await cena.tela.salvar()

        #expect(cena.tela.conflito == nil)
        #expect(api.versoesDosServicos.count == 2)
        #expect(api.versoesDosServicos.compactMap { $0 }.count == 2)
        #expect(Set(api.versoesDosServicos).count == 2, "a segunda é a que a primeira resposta trouxe")
    }

    @Test("Pega: o serviço mudado em outro aparelho era apagado sem aviso")
    func conflitoNosServicos() async throws {
        let cena = try await telaDeServicos()
        try await outroAparelhoGrava([diaria(cena.primeira, 10_000), diaria(cena.segunda, 20_000)])
        try digitar("150,00", em: cena.primeira, de: cena.tela)

        await cena.tela.salvar()

        let resumo = try #require(cena.tela.conflito)
        #expect(resumo.contains(try #require(TextosDosServicos.resumoDoServico(diaria(cena.segunda, 20_000)))))
        #expect(!resumo.contains(TextosDoConflito.outrosDetalhes))
        #expect(valor(cena.primeira, em: cena.tela) == "150,00")
        #expect(try await guardado(cena.segunda) == 20_000)
        await cena.tela.salvar()
        #expect(api.versoesDosServicos.count == 1, "sem escolher, não sai outro pedido")
    }

    @Test("Pega: manter o da tela gravava por cima de uma linha que a pessoa não tocou")
    func manterSoOQueMexeu() async throws {
        let cena = try await telaDeServicos()
        try await outroAparelhoGrava([diaria(cena.primeira, 10_000), diaria(cena.segunda, 20_000)])
        try digitar("150,00", em: cena.primeira, de: cena.tela)
        await cena.tela.salvar()

        cena.tela.manterOQueEstaNaTela()
        await cena.tela.salvar()

        #expect(cena.tela.conflito == nil)
        #expect(try await guardado(cena.primeira) == 15_000)
        #expect(try await guardado(cena.segunda) == 20_000)
        #expect(valor(cena.segunda, em: cena.tela) == "200,00")
    }

    @Test("Pega: não havia como ficar com os serviços salvos")
    func usarOsServicosSalvos() async throws {
        let cena = try await telaDeServicos()
        try await outroAparelhoGrava([diaria(cena.primeira, 12_000), diaria(cena.segunda, 20_000)])
        try digitar("150,00", em: cena.primeira, de: cena.tela)
        await cena.tela.salvar()

        cena.tela.usarOSalvo()

        #expect(cena.tela.conflito == nil)
        #expect(valor(cena.primeira, em: cena.tela) == "120,00")
        await cena.tela.salvar()
        #expect(cena.tela.conflito == nil)
        #expect(try await guardado(cena.primeira) == 12_000)
    }

    @Test("Pega: a diferença fora do resumo passava sem aviso")
    func detalheQueNaoAparece() async throws {
        let cena = try await telaDeServicos()
        try await outroAparelhoGrava([diaria(cena.primeira, 10_000), diaria(cena.segunda, 10_000, ate: 30_000)])
        try digitar("150,00", em: cena.primeira, de: cena.tela)

        await cena.tela.salvar()

        #expect(cena.tela.conflito?.contains(TextosDoConflito.outrosDetalhes) == true)
    }

    @Test("Pega: salvar os serviços sem passar pela gravação com versão; sem o campo no servidor, ela vai vazia")
    func servidorSemVersaoNosServicos() async throws {
        api.semVersao = true
        let cena = try await telaDeServicos()
        try digitar("150,00", em: cena.primeira, de: cena.tela)

        await cena.tela.salvar()

        #expect(api.versoesDosServicos == [nil])
        #expect(try await guardado(cena.primeira) == 15_000)
    }

    @Test("Guarda: escolher outra unidade limpa os campos da anterior, e escolher a mesma não limpa")
    func unidadeEscolhida() {
        let funcao = Funcao(id: UUID(), nome: "Garçom", categoria: "Salão")
        var linha = ServicoEmEdicao(funcao: funcao, existente: ServicoOferecido(
            funcaoID: funcao.id, unidade: .hora, valorCentavos: 3500, valorMaxCentavos: 4500, minimoHoras: 4))

        linha.unidade = .hora
        #expect(linha.valorMaximo == "45,00")
        #expect(linha.dados.minimoHoras == 4)

        linha.unidade = .diaria
        #expect(linha.valorMaximo.isEmpty)
        #expect(linha.dados.minimoHoras == nil)
        #expect(linha.dados.horasIncluidas == 8)
    }

    // MARK: Horário aberto no editor

    private func janela(_ dia: Int, _ inicio: String, _ fim: String) throws -> JanelaDeDisponibilidade {
        JanelaDeDisponibilidade(diaDaSemana: dia, inicio: try HoraDoDia(inicio), fim: try HoraDoDia(fim))
    }

    /// A tela lida com `antiga`, o editor aberto nela, e outro aparelho a troca por outra antes do "Concluir".
    private func telaComHorarioTrocadoPorFora(antiga: JanelaDeDisponibilidade) async throws -> PerfilProfissionalViewModel {
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(disponibilidades: [antiga]))
        let tela = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await tela.carregar()
        _ = try await api.base.atualizarPerfilProfissional(
            AlteracaoPerfilProfissional(disponibilidades: [try janela(3, "14:00", "18:00")])
        )
        await tela.carregar()
        return tela
    }

    @Test("Pega: o Concluir descartava sem aviso a edição de um horário mudado em outro aparelho")
    func concluirHorarioTrocadoPorFora() async throws {
        let antiga = try janela(1, "08:00", "12:00")
        let tela = try await telaComHorarioTrocadoPorFora(antiga: antiga)
        let nova = try janela(1, "09:00", "13:00")

        tela.concluirHorario(antiga, como: nova)

        #expect(tela.disponibilidades == [nova, try janela(3, "14:00", "18:00")])
    }

    @Test("Guarda: concluir sem mudar nada não traz de volta o horário tirado em outro aparelho")
    func concluirSemMudarNaoRessuscita() async throws {
        let antiga = try janela(1, "08:00", "12:00")
        let tela = try await telaComHorarioTrocadoPorFora(antiga: antiga)

        tela.concluirHorario(antiga, como: antiga)

        #expect(tela.disponibilidades == [try janela(3, "14:00", "18:00")])
    }

    // MARK: O corpo dos pedidos

    @Test("Guarda: a versão vai no corpo só quando existe")
    func corpoDosPedidos() throws {
        func campos(_ corpo: some Encodable) throws -> Set<String> {
            let objeto = try JSONSerialization.jsonObject(with: JSONEncoder().encode(corpo))
            return Set(try #require(objeto as? [String: Any]).keys)
        }
        #expect(try campos(ContratoAPI.DefinirServicosDTO(servicos: [], versaoVista: nil)) == ["servicos"])
        #expect(try campos(ContratoAPI.DefinirServicosDTO(servicos: [], versaoVista: "v")) == ["servicos", "versao_vista"])
        #expect(try campos(ContratoAPI.RegioesAtendidasDTO(regioes: [], atendeTodoDF: true)) == ["regioes", "atende_todo_df"])
        #expect(try campos(ContratoAPI.RegioesAtendidasDTO(regioes: [], atendeTodoDF: true, versaoVista: "v"))
            == ["regioes", "atende_todo_df", "versao_vista"])
    }
}
