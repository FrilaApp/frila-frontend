import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Segura a resposta de uma leitura do perfil já tirada do servidor, para um salvamento passar na frente dela.
private actor PortaoDaLeitura {
    private var fechado = false
    private var presas: [CheckedContinuation<Void, Never>] = []

    func fechar() { fechado = true }

    func passar() async {
        if fechado { await withCheckedContinuation { presas.append($0) } }
    }

    func abrir() {
        fechado = false
        presas.forEach { $0.resume() }
        presas = []
    }

    /// Com limite: se a leitura não chegar, o teste falha em vez de ficar parado.
    func aguardarLeitura() async -> Bool {
        for _ in 0..<200 where presas.isEmpty { try? await Task.sleep(for: .milliseconds(10)) }
        return !presas.isEmpty
    }
}

private final class ApiQueSeguraALeitura: ApiClienteEncaminhador, @unchecked Sendable {
    let portao = PortaoDaLeitura()
    /// Simula um servidor que arredonda o ponto, e não devolve a coordenada enviada.
    var arredondaOPonto = false

    override func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional {
        guard arredondaOPonto, let ponto = alteracao.pontoBase else { return try await base.atualizarPerfilProfissional(alteracao) }
        return try await base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(
            funcoes: alteracao.funcoes,
            pontoBase: try Coordenada(latitude: (ponto.latitude * 10).rounded() / 10, longitude: (ponto.longitude * 10).rounded() / 10),
            disponibilidades: alteracao.disponibilidades
        ))
    }

    override func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        let lido = try await base.meuPerfilDetalhado()
        await portao.passar()
        return lido
    }

    override func meuPerfilProfissional() async throws -> PerfilProfissional {
        let lido = try await base.meuPerfilProfissional()
        await portao.passar()
        return lido
    }
}

@MainActor
@Suite("Reler não troca o que a pessoa mexeu", .timeLimit(.minutes(1)))
struct ReleituraNaoTrocaODigitadoTests {
    private let api = ApiQueSeguraALeitura()

    // MARK: Apresentação e regiões

    private func outroAparelhoEscreve(apresentacao: String? = nil, ondeTrabalhei: String? = nil) async throws {
        var manter: Set<CampoDaApresentacaoDoProfissional> = [.experienciaFaixa, .cursos, .idiomas]
        if apresentacao == nil { manter.insert(.apresentacao) }
        if ondeTrabalhei == nil { manter.insert(.ondeTrabalhei) }
        _ = try await api.base.atualizarApresentacaoProfissional(
            ApresentacaoDoProfissional(apresentacao: apresentacao, ondeTrabalhei: ondeTrabalhei, manter: manter)
        )
    }

    private func outroAparelhoEscolhe(regioes: [Int] = [], todoODF: Bool = false) async throws {
        _ = try await api.base.definirRegioesAtendidas(RegioesAtendidas(regioes: regioes, atendeTodoDF: todoODF))
    }

    /// A tela aberta sobre um perfil já preenchido.
    private func telaDeApresentacao() async throws -> ApresentacaoERegioesViewModel {
        try await outroAparelhoEscreve(apresentacao: "Guardado", ondeTrabalhei: "Bar")
        try await outroAparelhoEscolhe(regioes: [1])
        let tela = ApresentacaoERegioesViewModel(api: api)
        await tela.carregar()
        return tela
    }

    @Test("O que a pessoa mexeu fica, e o que não tocou acompanha o servidor")
    func campoACampo() async throws {
        let tela = try await telaDeApresentacao()
        tela.sobreMim = "Escrito aqui"
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscreve(apresentacao: "De outro aparelho", ondeTrabalhei: "Restaurante")
        try await outroAparelhoEscolhe(regioes: [3])

        await tela.carregar()

        #expect(tela.sobreMim == "Escrito aqui")
        #expect(tela.ondeTrabalhei == "Restaurante")
        #expect(tela.regioesSelecionadas == [1, 2])
    }

    @Test("Todo o DF e as regiões marcadas são uma escolha só")
    func todoODFeRegioes() async throws {
        let tela = try await telaDeApresentacao()
        tela.alternarRegiao(id: 2)
        try await outroAparelhoEscolhe(todoODF: true)

        await tela.carregar()

        #expect(!tela.atendeTodoDF)
        #expect(tela.regioesSelecionadas == [1, 2])
    }

    @Test("Mexer e desfazer não conta como mudança, nem espaço nas pontas")
    func desfeitoAcompanha() async throws {
        let tela = try await telaDeApresentacao()
        tela.sobreMim = "Guardado  "
        tela.atendeTodoDF = true
        tela.atendeTodoDF = false
        tela.alternarRegiao(id: 1)
        try await outroAparelhoEscreve(apresentacao: "De outro aparelho")
        try await outroAparelhoEscolhe(regioes: [3])

        await tela.carregar()

        #expect(tela.sobreMim == "De outro aparelho")
        #expect(tela.regioesSelecionadas == [3])
    }

    @Test("A leitura que cruzou com um salvamento não mexe nos campos da apresentação")
    func leituraCruzadaNaApresentacao() async throws {
        let tela = try await telaDeApresentacao()
        await api.portao.fechar()
        let leitura = Task { await tela.carregar() }
        #expect(await api.portao.aguardarLeitura())

        tela.sobreMim = "Salvo agora"
        tela.alternarRegiao(id: 2)
        #expect(await tela.salvar())
        await api.portao.abrir()
        await leitura.value

        #expect(tela.sobreMim == "Salvo agora")
        #expect(tela.regioesSelecionadas == [1, 2])
    }

    // MARK: Funções, ponto e horários

    private func telaDoPerfil() async -> PerfilProfissionalViewModel {
        let tela = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await tela.carregar()
        return tela
    }

    private func gradeDeOutroAparelho() throws -> [JanelaDeDisponibilidade] {
        [JanelaDeDisponibilidade(diaDaSemana: 1, inicio: try HoraDoDia("08:00"), fim: try HoraDoDia("12:00"))]
    }

    @Test("O ponto escolhido fica, e os horários não tocados acompanham o servidor")
    func pontoFica() async throws {
        let tela = await telaDoPerfil()
        let ponto = try Coordenada(latitude: -15.9, longitude: -48.0)
        tela.definirPontoBase(ponto)
        tela.enderecoTexto = "Rua ainda não procurada"
        let grade = try gradeDeOutroAparelho()
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(disponibilidades: grade))

        await tela.carregar()

        #expect(tela.pontoBase == ponto)
        #expect(tela.enderecoTexto == "Rua ainda não procurada")
        #expect(tela.disponibilidades == grade)
    }

    @Test("Funções e horários mexidos ficam, e o ponto não tocado acompanha o servidor")
    func funcoesEHorariosFicam() async throws {
        let tela = await telaDoPerfil()
        let outra = try #require(tela.funcoesDisponiveis.first { !tela.funcoesSelecionadas.contains($0.id) }).id
        tela.alternarFuncao(outra)
        tela.adicionarJanela(diaDaSemana: 2, inicio: try HoraDoDia("09:00"), fim: try HoraDoDia("10:00"))
        let horarios = tela.disponibilidades
        let ponto = try Coordenada(latitude: -15.7, longitude: -47.8)
        _ = try await api.base.atualizarPerfilProfissional(
            AlteracaoPerfilProfissional(pontoBase: ponto, disponibilidades: try gradeDeOutroAparelho())
        )

        await tela.carregar()

        #expect(tela.funcoesSelecionadas.contains(outra))
        #expect(tela.disponibilidades == horarios)
        #expect(tela.pontoBase == ponto)
    }

    @Test("Trocado o ponto pela releitura, o campo não fica com o endereço do antigo", arguments: [false, true])
    func enderecoSaiComOPonto(servidorArredonda: Bool) async throws {
        api.arredondaOPonto = servidorArredonda
        let tela = await telaDoPerfil()
        tela.definirPontoBase(try Coordenada(latitude: -15.84321, longitude: -47.91234), nome: "Rua A")
        #expect(await tela.salvar())
        let outro = try Coordenada(latitude: -15.7, longitude: -47.8)
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(pontoBase: outro))

        await tela.carregar()

        #expect(tela.pontoBase == outro)
        #expect(tela.enderecoTexto.isEmpty)
        #expect(await tela.salvar())
        #expect(try await api.base.meuPerfilProfissional().pontoBase == outro, "salvar depois não desfaz o de fora")
    }

    @Test("O endereço digitado e não procurado fica, mesmo com o ponto trocado pela releitura")
    func enderecoDigitadoFica() async throws {
        let tela = await telaDoPerfil()
        tela.enderecoTexto = "Rua ainda não procurada"
        let outro = try Coordenada(latitude: -15.7, longitude: -47.8)
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(pontoBase: outro))

        await tela.carregar()

        #expect(tela.pontoBase == outro)
        #expect(tela.enderecoTexto == "Rua ainda não procurada")
    }

    @Test("Só a primeira leitura tira o formulário; a releitura o mantém, e com ele o horário em edição")
    func releituraNaoTiraOFormulario() async throws {
        let tela = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await api.portao.fechar()
        let primeira = Task { await tela.carregar() }
        #expect(await api.portao.aguardarLeitura())
        #expect(tela.primeiraLeituraEmCurso)
        await api.portao.abrir()
        await primeira.value

        await api.portao.fechar()
        let releitura = Task { await tela.carregar() }
        #expect(await api.portao.aguardarLeitura())
        #expect(tela.carregando)
        #expect(!tela.primeiraLeituraEmCurso)
        await api.portao.abrir()
        await releitura.value
    }

    @Test("A leitura que cruzou com um salvamento não mexe nos campos do perfil")
    func leituraCruzadaNoPerfil() async throws {
        let tela = await telaDoPerfil()
        await api.portao.fechar()
        let leitura = Task { await tela.carregar() }
        #expect(await api.portao.aguardarLeitura())

        let ponto = try Coordenada(latitude: -15.9, longitude: -48.0)
        tela.definirPontoBase(ponto)
        #expect(await tela.salvar())
        await api.portao.abrir()
        await leitura.value

        #expect(tela.pontoBase == ponto)
    }
}
