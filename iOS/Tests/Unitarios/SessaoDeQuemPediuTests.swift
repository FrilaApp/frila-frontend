import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

/// Anota a sessão que cada pedido leva.
private final class ApiQueAnotaASessao: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var _levadas: [(pedido: String, sessao: SessaoDaAcao?)] = []
    private var _informada: LeituraDaSessao?
    private var _novaDepoisDoPrimeiro = false
    private var _perfilJaExiste = false
    private var _erroDoDesbloqueio: (any Error)?
    private var _erroDaApresentacao: (any Error)?
    private var _falhaDaDenuncia: [any Error] = []

    var levadas: [SessaoDaAcao?] { trava.withLock { _levadas.map(\.sessao) } }
    var pedidos: [String] { trava.withLock { _levadas.map(\.pedido) } }

    func informar(_ leitura: LeituraDaSessao) { trava.withLock { _informada = leitura } }
    func informarNovaSessaoDepoisDoPrimeiroPedido() { trava.withLock { _novaDepoisDoPrimeiro = true } }
    func responderQueOPerfilJaExiste() { trava.withLock { _perfilJaExiste = true } }
    func falharODesbloqueio(_ erro: any Error) { trava.withLock { _erroDoDesbloqueio = erro } }
    func falharAApresentacao(_ erro: any Error) { trava.withLock { _erroDaApresentacao = erro } }
    func falharADenuncia(_ erros: [any Error]) { trava.withLock { _falhaDaDenuncia = erros } }

    override func sessaoDaAcao() -> LeituraDaSessao { trava.withLock { _informada } ?? base.sessaoDaAcao() }

    private func anotar(_ pedido: String) {
        trava.withLock {
            _levadas.append((pedido, SessaoDaAcao.esperada))
            if _novaDepoisDoPrimeiro {
                _informada = .aberta(SessaoDaAcao(contaID: UUID(), geracao: "sessao-2"))
                _novaDepoisDoPrimeiro = false
            }
        }
    }

    override func candidatar(vagaID: UUID) async throws -> ResultadoCandidatura {
        anotar("candidatar")
        return try await super.candidatar(vagaID: vagaID)
    }

    override func denunciar(_ denuncia: Denuncia) async throws -> Protocolo {
        anotar("denunciar")
        if let erro = trava.withLock({ _falhaDaDenuncia.isEmpty ? nil : _falhaDaDenuncia.removeFirst() }) { throw erro }
        return Protocolo(ocorrenciaID: UUID(), tipo: .denuncia, criadaEm: .now,
                         prazoRespostaAte: DataCivil.deSaoPaulo(.now, somandoDias: 7)!)
    }

    override func bloquear(_ alvo: Alvo, regraDoBloqueio: String?) async throws -> Bloqueio {
        anotar("bloquear")
        throw ErroDaApi(codigo: .desconhecido)
    }

    override func desbloquear(_ alvo: Alvo) async throws -> Bloqueio {
        anotar("desbloquear")
        throw trava.withLock { _erroDoDesbloqueio } ?? ErroDaApi(codigo: .desconhecido)
    }

    override func criarPerfilProfissional(_ dados: DadosPerfilProfissional) async throws -> PerfilProfissional {
        anotar("criarPerfil")
        if trava.withLock({ _perfilJaExiste }) { throw ErroDaApi(codigo: .perfilJaExiste) }
        return try await super.criarPerfilProfissional(dados)
    }

    /// Só anota a leitura que vem depois do envio.
    override func meuPerfilProfissional() async throws -> PerfilProfissional {
        if trava.withLock({ _perfilJaExiste }) { anotar("lerPerfil") }
        return try await super.meuPerfilProfissional()
    }

    override func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional {
        anotar("atualizarPerfil")
        return try await super.atualizarPerfilProfissional(alteracao)
    }

    override func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado {
        anotar("apresentacao")
        if let erro = trava.withLock({ _erroDaApresentacao }) {
            trava.withLock { _erroDaApresentacao = nil }
            throw erro
        }
        return try await super.atualizarApresentacaoProfissional(apresentacao)
    }

    override func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado {
        anotar("regioes")
        return try await super.definirRegioesAtendidas(regioes)
    }

    override func definirServicos(_ servicos: [ServicoOferecido], versaoVista: String?) async throws -> ServicosComVersao {
        anotar("servicos")
        return try await super.definirServicos(servicos, versaoVista: versaoVista)
    }
}

@MainActor
@Suite("Cada ação usa a sessão de quem a pediu")
struct SessaoDeQuemPediuTests {
    private func perfil(_ tipo: TipoPerfilPublico = .estabelecimento) -> PerfilPublico {
        let reputacao = Reputacao(positivas: 1, total: 1, taxaComparecimento: nil, turnosConsiderados: 1, turnosRealizados: 1)
        return PerfilPublico(id: UUID(), tipo: tipo, nome: "Bar do Lago", reputacao: reputacao)
    }

    private func denuncia(_ api: ApiQueAnotaASessao, vagaID: UUID? = nil) -> SegurancaViewModel {
        let model = SegurancaViewModel(perfil: perfil(), vagaID: vagaID, vagaNaDenuncia: true, api: api,
                                       bloqueios: BloqueiosDaSessao())
        model.motivo = MotivoDenuncia.comuns.first
        model.relato = "Relato sintético do ocorrido"
        return model
    }

    @Test("Pega: candidatar usa a sessão de quem pediu")
    func candidatar() async throws {
        let api = ApiQueAnotaASessao()
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let vaga = try await api.detalheDaVaga(id: try #require(UUID(uuidString: "40000000-0000-0000-0000-000000000001")))

        await CandidaturaViewModel(vaga: vaga, api: api).candidatar()

        #expect(api.pedidos == ["candidatar"])
        #expect(api.levadas == [sessao])
    }

    @Test("Pega: a denúncia e o reenvio dela sem a vaga usam a mesma sessão")
    func denunciar() async throws {
        let api = ApiQueAnotaASessao()
        let sessao = try #require(api.sessaoDaAcao().sessao)
        api.falharADenuncia([ErroDaApi(codigo: .campoInvalido, detalhes: "vaga_id")])
        api.informarNovaSessaoDepoisDoPrimeiroPedido()
        let model = denuncia(api, vagaID: UUID())

        await model.denunciar()

        #expect(api.levadas == [sessao, sessao])
        #expect(model.protocolo != nil)
    }

    @Test("Pega: bloquear e desbloquear usam a sessão de quem pediu, nas duas telas")
    func bloqueios() async throws {
        let api = ApiQueAnotaASessao()
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let alvo = perfil()
        let bloqueios = BloqueiosDaSessao()
        let naFolha = SegurancaViewModel(perfil: alvo, api: api, bloqueios: bloqueios)
        let naLista = BloqueiosViewModel(api: api)
        let item = ItemBloqueio(alvo: Alvo(alvo), nome: alvo.nome, criadoEm: .now)

        await naFolha.bloquear()
        bloqueios.registrar(item.alvo)
        await naFolha.desbloquear()
        await naLista.desbloquear(item)
        await naLista.bloquearDeNovo(item)

        #expect(api.pedidos == ["bloquear", "desbloquear", "desbloquear", "bloquear"])
        #expect(api.levadas == [sessao, sessao, sessao, sessao])
    }

    @Test("Pega: criar o perfil usa a sessão de quem pediu")
    func criarPerfil() async throws {
        let api = ApiQueAnotaASessao()
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let tela = PerfilProfissionalViewModel(api: api)
        await tela.carregar()
        tela.alternarFuncao(try #require(tela.funcoesDisponiveis.first).id)
        tela.definirPontoBase(try Coordenada(latitude: -15.8, longitude: -47.9))

        _ = await tela.salvar()

        #expect(api.pedidos == ["criarPerfil"])
        #expect(api.levadas == [sessao])
    }

    @Test("Pega: a leitura do perfil que vem depois do envio usa a mesma sessão")
    func lerDepoisDeCriar() async throws {
        let api = ApiQueAnotaASessao(base: ApiClienteEmMemoria(cenario: .perfilRicoHabilitado))
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let tela = PerfilProfissionalViewModel(api: api)
        await tela.carregar()
        tela.alternarFuncao(try #require(tela.funcoesDisponiveis.first).id)
        tela.definirPontoBase(try Coordenada(latitude: -15.8, longitude: -47.9))
        api.responderQueOPerfilJaExiste()

        _ = await tela.salvar()

        #expect(api.pedidos == ["criarPerfil", "lerPerfil"])
        #expect(api.levadas == [sessao, sessao])
    }

    @Test("Pega: salvar o perfil usa a sessão de quem pediu")
    func atualizarPerfil() async throws {
        let api = ApiQueAnotaASessao(base: ApiClienteEmMemoria(cenario: .perfilRicoHabilitado))
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let tela = PerfilProfissionalViewModel(api: api, modo: .edicao)
        await tela.carregar()
        tela.definirPontoBase(try Coordenada(latitude: -15.9, longitude: -47.8))

        _ = await tela.salvar()

        #expect(api.pedidos == ["atualizarPerfil"])
        #expect(api.levadas == [sessao])
    }

    @Test("Pega: apresentação e regiões saem com a mesma sessão")
    func apresentacaoERegioes() async throws {
        let api = ApiQueAnotaASessao(base: ApiClienteEmMemoria(cenario: .perfilRicoHabilitado))
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let tela = ApresentacaoERegioesViewModel(api: api)
        await tela.carregar()
        tela.sobreMim = "Texto sintético"
        tela.alternarRegiao(id: 2)
        api.informarNovaSessaoDepoisDoPrimeiroPedido()

        _ = await tela.salvar()

        #expect(api.pedidos == ["apresentacao", "regioes"])
        #expect(api.levadas == [sessao, sessao])
    }

    @Test("Pega: salvar os serviços usa a sessão de quem pediu")
    func servicos() async throws {
        let api = ApiQueAnotaASessao(base: ApiClienteEmMemoria(cenario: .perfilRicoHabilitado))
        let sessao = try #require(api.sessaoDaAcao().sessao)
        let tela = ServicosDoProfissionalViewModel(api: api)
        await tela.carregar()

        await tela.salvar()

        #expect(api.pedidos == ["servicos"])
        #expect(api.levadas == [sessao])
    }

    @Test("Pega: o desbloqueio recusado antes de sair diz que o bloqueio continua, e dá para tentar de novo")
    func desbloqueioRecusado() async {
        let api = ApiQueAnotaASessao()
        api.falharODesbloqueio(SessaoDaAcaoRecusada())
        let alvo = perfil()
        let tela = BloqueiosViewModel(api: api)
        let item = ItemBloqueio(alvo: Alvo(alvo), nome: alvo.nome, criadoEm: .now)

        await tela.desbloquear(item)
        #expect(tela.mensagemErro == TextosBloqueios.bloqueioContinua)
        await tela.desbloquear(item)

        #expect(api.pedidos == ["desbloquear", "desbloquear"])
        #expect(tela.mensagemErro == TextosBloqueios.bloqueioContinua)
    }

    @Test("Pega: o que não chegou a sair da apresentação não fica como incerto", arguments: [
        SessaoDaAcaoRecusada() as any Error, ErroDaApi(codigo: .semRede, nadaFoiEnviado: true),
    ])
    func apresentacaoQueNaoSaiu(erro: any Error) async throws {
        let base = ApiClienteEmMemoria(cenario: .perfilRicoHabilitado)
        _ = try await base.atualizarApresentacaoProfissional(ApresentacaoDoProfissional(apresentacao: "Antes"))
        let api = ApiQueAnotaASessao(base: base)
        let tela = ApresentacaoERegioesViewModel(api: api)
        await tela.carregar()
        tela.sobreMim = "Depois"
        api.falharAApresentacao(erro)
        #expect(await tela.salvar() == false)

        tela.sobreMim = "Antes"
        #expect(await tela.salvar())

        #expect(api.pedidos == ["apresentacao"])
    }

    @Test("Guarda: a denúncia não depende de a sessão ser lida")
    func denunciaSemSessaoLegivel() async {
        let api = ApiQueAnotaASessao()
        api.informar(.ilegivel)
        let model = denuncia(api)

        await model.denunciar()

        #expect(api.pedidos == ["denunciar"])
        #expect(model.protocolo != nil)
    }

    @Test("Guarda: recusada, a denúncia mantém o texto e dá para tentar de novo")
    func denunciaRecusada() async {
        let api = ApiQueAnotaASessao()
        api.falharADenuncia([SessaoDaAcaoRecusada()])
        let model = denuncia(api)

        await model.denunciar()

        #expect(model.protocolo == nil)
        #expect(model.erroDenuncia != nil)
        #expect(model.relato == "Relato sintético do ocorrido")
        #expect(model.podeEnviarDenuncia)
    }
}
