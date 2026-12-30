import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

/// Deixa a leitura do perfil falhar e conta o que sai para o servidor.
private final class ApiQueNaoLe: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _falha = true
    private var _gravacoes: [String] = []

    var leituraFalha: Bool {
        get { trava.withLock { _falha } }
        set { trava.withLock { _falha = newValue } }
    }
    var gravacoes: [String] { trava.withLock { _gravacoes } }

    /// Roda depois de o servidor gravar e antes de a tela saber: é a pessoa mexendo com a gravação no ar.
    var durante: (@MainActor @Sendable () -> Void)?
    var falharRegioes = false
    var criacaoJaFeita = false
    var catalogoNaoEncontrado = false
    private(set) var ultimaAlteracao: AlteracaoPerfilProfissional?

    private func enquantoGrava() async {
        if let durante { await durante() }
    }

    private func gravou(_ nome: String) { trava.withLock { _gravacoes.append(nome) } }
    private func conferirLeitura() throws {
        if leituraFalha { throw ErroDaApi(codigo: .semRede) }
    }

    override func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        try conferirLeitura()
        return try await base.meuPerfilDetalhado()
    }

    override func meuPerfilProfissional() async throws -> PerfilProfissional {
        try conferirLeitura()
        return try await base.meuPerfilProfissional()
    }

    override func funcoes() async throws -> [Funcao] {
        if catalogoNaoEncontrado { throw ErroDaApi(codigo: .naoEncontrado) }
        return try await base.funcoes()
    }

    override func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado {
        gravou("apresentacao")
        let perfil = try await base.atualizarApresentacaoProfissional(apresentacao)
        await enquantoGrava()
        return perfil
    }

    override func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado {
        gravou("regioes")
        if falharRegioes { throw ErroDaApi(codigo: .semRede) }
        return try await base.definirRegioesAtendidas(regioes)
    }

    override func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional {
        gravou("perfil")
        ultimaAlteracao = alteracao
        let perfil = try await base.atualizarPerfilProfissional(alteracao)
        await enquantoGrava()
        return perfil
    }

    override func criarPerfilProfissional(_ dados: DadosPerfilProfissional) async throws -> PerfilProfissional {
        gravou("criar")
        if criacaoJaFeita { throw ErroDaApi(codigo: .perfilJaExiste) }
        return try await base.criarPerfilProfissional(dados)
    }

    override func definirServicos(_ servicos: [ServicoOferecido]) async throws -> [ServicoNoPerfil] {
        gravou("servicos")
        return try await base.definirServicos(servicos)
    }

    override func definirPreferenciaChamadas(_ preferencias: AlteracaoPreferenciaChamadas) async throws -> PreferenciaChamadas {
        gravou("preferencias")
        let gravadas = try await base.definirPreferenciaChamadas(preferencias)
        await enquantoGrava()
        return gravadas
    }
}

@Suite("Salvar só depois de ler: nada apaga o que o servidor tem")
@MainActor
struct SalvarSemLeituraTests {
    private func marcarFuncaoEPonto(_ vm: PerfilProfissionalViewModel) throws {
        vm.alternarFuncao(try #require(vm.funcoesDisponiveis.first).id)
        vm.definirPontoBase(try Coordenada(latitude: -15.8, longitude: -47.9))
    }

    // MARK: A leitura falha e nada é enviado

    @Test("Apresentação e regiões: leitura falha, nada é enviado")
    func apresentacaoSemLeitura() async {
        let api = ApiQueNaoLe()
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        #expect(vm.erroGeral != nil)

        #expect(await vm.salvar() == false)

        #expect(api.gravacoes == [])
        #expect(vm.erroGeral != nil, "o erro da leitura continua na tela")
    }

    @Test("Funções e horários: o catálogo carrega e o perfil não, nada é enviado")
    func funcoesSemLeitura() async throws {
        let api = ApiQueNaoLe()
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await vm.carregar()
        #expect(!vm.funcoesDisponiveis.isEmpty)
        try marcarFuncaoEPonto(vm)

        #expect(await vm.salvar() == false)

        #expect(api.gravacoes == [])
    }

    @Test("Editar serviços: leitura falha, nada é enviado")
    func servicosSemLeitura() async {
        let api = ApiQueNaoLe()
        let vm = ServicosDoProfissionalViewModel(api: api)
        await vm.carregar()

        await vm.salvar()

        #expect(api.gravacoes == [])
    }

    @Test("Preferências de chamada: leitura falha, nada é enviado")
    func preferenciasSemLeitura() async {
        let api = ApiQueNaoLe(base: ApiClienteEmMemoria(cenario: .chamadaRecebida))
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        await vm.salvar()

        #expect(api.gravacoes == [])
    }

    // MARK: A releitura que falha depois de uma boa

    @Test("Apresentação: a releitura que falha não apaga a tela nem impede salvar")
    func releituraDaApresentacao() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "Texto guardado"))
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        api.leituraFalha = true

        await vm.carregar()
        #expect(vm.sobreMim == "Texto guardado")
        #expect(vm.erroGeral != nil)

        vm.sobreMim = "Texto novo"
        #expect(await vm.salvar())
        #expect(api.gravacoes == ["apresentacao"])
    }

    @Test("Funções e horários: a releitura que falha não apaga a tela nem impede salvar")
    func releituraDasFuncoes() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await vm.carregar()
        let funcoes = vm.funcoesSelecionadas
        let ponto = vm.pontoBase
        api.leituraFalha = true

        await vm.carregar()
        #expect(vm.funcoesSelecionadas == funcoes)
        #expect(vm.pontoBase == ponto)

        vm.definirPontoBase(try Coordenada(latitude: -15.9, longitude: -48.0))
        #expect(await vm.salvar())
        #expect(api.gravacoes == ["perfil"])
    }

    // MARK: Sem perfil ainda, a tela cria

    @Test("Funções e horários: sem perfil ainda (404), a edição vira criação")
    func semPerfilCria() async throws {
        let api = ApiQueNaoLe(base: ApiClienteEmMemoria(cenario: .semPerfilProfissional))
        api.leituraFalha = false
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await vm.carregar()
        try marcarFuncaoEPonto(vm)

        #expect(await vm.salvar())

        #expect(api.gravacoes == ["criar"])
        #expect(vm.modo == .edicao)
    }

    // MARK: Só vai o que a pessoa mudou

    @Test("Apresentação: mudar as regiões não desfaz o texto escrito em outro aparelho")
    func soAsRegioes() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "De outro aparelho"))

        vm.alternarRegiao(id: 2)
        #expect(await vm.salvar())

        #expect(try await api.base.meuPerfilDetalhado().apresentacao == "De outro aparelho")
        #expect(api.gravacoes == ["regioes"])
    }

    @Test("Apresentação: mudar um campo não desfaz os outros, escritos em outro aparelho")
    func soUmCampo() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(ondeTrabalhei: "De outro aparelho"))

        vm.sobreMim = "Escrito aqui"
        #expect(await vm.salvar())

        let guardado = try await api.base.meuPerfilDetalhado()
        #expect(guardado.apresentacao == "Escrito aqui")
        #expect(guardado.ondeTrabalhei == "De outro aparelho")
    }

    @Test("Funções e horários: mudar o ponto não desfaz a grade mexida em outro aparelho")
    func soOPonto() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await vm.carregar()
        let outraGrade = [JanelaDeDisponibilidade(diaDaSemana: 1, inicio: try HoraDoDia("08:00"), fim: try HoraDoDia("12:00"))]
        _ = try await api.base.atualizarPerfilProfissional(AlteracaoPerfilProfissional(disponibilidades: outraGrade))

        vm.definirPontoBase(try Coordenada(latitude: -15.9, longitude: -48.0))
        #expect(await vm.salvar())

        #expect(try await api.base.meuPerfilProfissional().disponibilidades == outraGrade)
        #expect(vm.disponibilidades == outraGrade, "a tela passa a mostrar o que o servidor devolveu")

        // Salvar de novo sem mexer não manda nada; mexendo no ponto, só o ponto vai.
        #expect(await vm.salvar())
        #expect(api.gravacoes == ["perfil"])
        vm.definirPontoBase(try Coordenada(latitude: -15.7, longitude: -47.8))
        #expect(await vm.salvar())
        #expect(api.ultimaAlteracao?.disponibilidades == nil)
        #expect(api.ultimaAlteracao?.funcoes == nil)
        #expect(try await api.base.meuPerfilProfissional().disponibilidades == outraGrade)
    }

    @Test("Funções e horários: o que a pessoa mexe com a gravação no ar não se perde, e vai no salvar seguinte")
    func mexerDuranteAGravacaoDasFuncoes() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await vm.carregar()
        let nova = JanelaDeDisponibilidade(diaDaSemana: 2, inicio: try HoraDoDia("09:00"), fim: try HoraDoDia("10:00"))
        api.durante = { vm.adicionarJanela(diaDaSemana: 2, inicio: nova.inicio, fim: nova.fim) }

        vm.definirPontoBase(try Coordenada(latitude: -15.9, longitude: -48.0))
        #expect(await vm.salvar())
        #expect(vm.disponibilidades.contains(nova))

        api.durante = nil
        #expect(await vm.salvar())
        #expect(try await api.base.meuPerfilProfissional().disponibilidades.contains(nova))
        #expect(api.ultimaAlteracao?.pontoBase == nil)
    }

    @Test("Funções e horários: na criação que já tinha sido feita, a tela passa a ser a do perfil gravado")
    func criacaoJaFeita() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        api.criacaoJaFeita = true
        let gravado = try await api.base.meuPerfilProfissional()
        let vm = PerfilProfissionalViewModel(api: api, modo: .criacao)
        await vm.carregar()
        try marcarFuncaoEPonto(vm)

        #expect(await vm.salvar())

        #expect(vm.pontoBase == gravado.pontoBase)
        #expect(vm.disponibilidades == gravado.disponibilidades)
        #expect(await vm.salvar())
        #expect(api.gravacoes == ["criar"], "o segundo salvar não desfaz o perfil gravado")
    }

    @Test("Funções e horários: 404 do catálogo não é falta de perfil")
    func catalogoNaoEncontrado() async {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        api.catalogoNaoEncontrado = true
        let vm = PerfilProfissionalViewModel(api: api, modo: .edicao)

        await vm.carregar()

        #expect(vm.modo == .edicao)
        #expect(vm.mensagemDeErro != nil)
    }

    @Test("Apresentação: depois de salvar, a tela mostra o que o servidor tem, e salvar de novo não manda nada")
    func segundoSalvarDaApresentacao() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "De outro aparelho"))

        vm.alternarRegiao(id: 2)
        #expect(await vm.salvar())
        #expect(vm.sobreMim == "De outro aparelho")

        #expect(await vm.salvar())
        #expect(api.gravacoes == ["regioes"])
    }

    @Test("Apresentação: a primeira gravação passa e a segunda falha; nada escolhido se perde, e só o que faltou vai")
    func segundaGravacaoFalha() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(ondeTrabalhei: "De outro aparelho"))
        api.falharRegioes = true

        vm.sobreMim = "Escrito aqui"
        vm.alternarRegiao(id: 2)
        #expect(await vm.salvar() == false)
        #expect(vm.regioesSelecionadas.contains(2))
        #expect(vm.ondeTrabalhei == "De outro aparelho", "o que a primeira resposta trouxe aparece")

        _ = try await api.base.atualizarApresentacaoProfissional(
            ApresentacaoDoProfissional(apresentacao: "Mudado depois", manter: [.ondeTrabalhei, .experienciaFaixa, .cursos, .idiomas])
        )
        api.falharRegioes = false
        #expect(await vm.salvar())
        #expect(api.gravacoes == ["apresentacao", "regioes", "regioes"])
        #expect(try await api.base.meuPerfilDetalhado().apresentacao == "Mudado depois")
    }

    @Test("Apresentação: o que a pessoa escreve com a gravação no ar não se perde")
    func escreverDuranteAGravacao() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()
        api.durante = { vm.ondeTrabalhei = "Escrito durante" }

        vm.sobreMim = "Escrito antes"
        #expect(await vm.salvar())
        #expect(vm.ondeTrabalhei == "Escrito durante")

        api.durante = nil
        #expect(await vm.salvar())
        #expect(try await api.base.meuPerfilDetalhado().ondeTrabalhei == "Escrito durante")
    }

    @Test("Apresentação: espaço nas pontas do texto guardado não conta como mudança")
    func espacoGuardadoNaoEMudanca() async throws {
        let api = ApiQueNaoLe()
        api.leituraFalha = false
        _ = try await api.base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "Texto guardado \n"))
        let vm = ApresentacaoERegioesViewModel(api: api)
        await vm.carregar()

        #expect(await vm.salvar())

        #expect(api.gravacoes == [])
    }

    @Test("Preferências: depois de salvar, a tela mostra o que o servidor tem; o que é mexido no ar não se perde")
    func segundoSalvarDasPreferencias() async throws {
        let api = ApiQueNaoLe(base: ApiClienteEmMemoria(cenario: .chamadaRecebida))
        api.leituraFalha = false
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.definirPreferenciaChamadas(AlteracaoPreferenciaChamadas(antecedenciaMinimaH: 48))
        api.durante = { vm.aceitaDeQuemJaTrabalhou = false }

        vm.aceitaDe = .soCnpj
        await vm.salvar()
        #expect(vm.antecedenciaMinimaH == 48)
        #expect(!vm.aceitaDeQuemJaTrabalhou)

        api.durante = nil
        await vm.salvar()
        await vm.salvar()
        #expect(api.gravacoes == ["preferencias", "preferencias"])
        let guardadas = try await api.base.meuPerfilDetalhado().preferenciaChamadas
        #expect(guardadas?.antecedenciaMinimaH == 48)
        #expect(guardadas?.aceitaDeQuemJaTrabalhou == false)
    }

    @Test("Preferências: mudar uma escolha não desfaz a antecedência mudada em outro aparelho")
    func soUmaPreferencia() async throws {
        let api = ApiQueNaoLe(base: ApiClienteEmMemoria(cenario: .chamadaRecebida))
        api.leituraFalha = false
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()
        _ = try await api.base.definirPreferenciaChamadas(AlteracaoPreferenciaChamadas(antecedenciaMinimaH: 48))

        vm.aceitaDe = .soCnpj
        await vm.salvar()

        let guardadas = try await api.base.meuPerfilDetalhado().preferenciaChamadas
        #expect(guardadas?.antecedenciaMinimaH == 48)
        #expect(guardadas?.aceitaDe == .soCnpj)
    }
}

/// O corpo que de fato sai: campo mantido não vai, campo apagado vai como `null`.
@Suite("Corpo da apresentação: o omitido fica, o nulo limpa")
struct CorpoDaApresentacaoTests {
    @Test("Só o que mudou entra no corpo")
    func soOQueMudou() throws {
        let corpo = ContratoAPI.ApresentacaoDoProfissionalDTO(ApresentacaoDoProfissional(
            apresentacao: nil, ondeTrabalhei: "Guardado", manter: [.ondeTrabalhei, .experienciaFaixa, .cursos, .idiomas]
        ))

        let objeto = try #require(try JSONSerialization.jsonObject(with: JSONEncoder().encode(corpo)) as? [String: Any])

        #expect(Array(objeto.keys) == ["apresentacao"])
        #expect(objeto["apresentacao"] is NSNull)
    }
}
