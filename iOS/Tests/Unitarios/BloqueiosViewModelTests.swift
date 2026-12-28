import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private final class ApiDeBloqueiosMock: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var desbloqueiosEfetuados: [Alvo] = []
    var desbloqueios: [Alvo] { trava.withLock { desbloqueiosEfetuados } }
    var falhaBloqueios: ErroDaApi?
    var falhaDesbloquear: ErroDaApi?
    var falhaBloquear: ErroDaApi?
    var itensMockados: [ItemBloqueio]
    /// O que o servidor solta junto: os outros estabelecimentos em que as mesmas pessoas estão.
    var soltaJunto: [Alvo: [Alvo]] = [:]
    /// O servidor disse que desbloqueou, mas a lista seguinte ainda traz o nome.
    var servidorMantemNaLista = false
    /// A leitura da lista depois do desbloqueio falha.
    var falhaAoReler: ErroDaApi?
    private var bloqueiosEfetuados: [Alvo] = []
    var bloqueados: [Alvo] { trava.withLock { bloqueiosEfetuados } }

    init(
        falhaBloqueios: ErroDaApi? = nil,
        falhaDesbloquear: ErroDaApi? = nil,
        itensMockados: [ItemBloqueio] = []
    ) {
        self.falhaBloqueios = falhaBloqueios
        self.falhaDesbloquear = falhaDesbloquear
        self.itensMockados = itensMockados
        super.init()
    }

    override func bloqueios() async throws -> [ItemBloqueio] {
        if let falhaBloqueios { throw falhaBloqueios }
        return itensMockados
    }

    override func desbloquear(_ alvo: Alvo) async throws -> Bloqueio {
        trava.withLock { desbloqueiosEfetuados.append(alvo) }
        if let falhaDesbloquear { throw falhaDesbloquear }
        if !servidorMantemNaLista {
            let sairam = [alvo] + (soltaJunto[alvo] ?? [])
            itensMockados.removeAll { sairam.contains($0.alvo) }
        }
        if let falhaAoReler { falhaBloqueios = falhaAoReler }
        return Bloqueio(alvo: alvo, criadoEm: Date(timeIntervalSince1970: 1700000000))
    }

    override func bloquear(_ alvo: Alvo) async throws -> Bloqueio {
        trava.withLock { bloqueiosEfetuados.append(alvo) }
        if let falhaBloquear { throw falhaBloquear }
        return Bloqueio(alvo: alvo, criadoEm: Date(timeIntervalSince1970: 1700000000))
    }
}

/// Retém a primeira leitura da lista até o teste soltar: é a resposta que chega atrasada.
private final class ApiComLeituraRetida: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var leituras = 0
    private var solta: CheckedContinuation<Void, Never>?
    let antiga: [ItemBloqueio]
    let nova: [ItemBloqueio]
    var segurar = false
    var falhaDesbloquear: ErroDaApi?
    /// A primeira leitura, quando ela não é a `antiga`.
    var primeira: [ItemBloqueio]?

    init(antiga: [ItemBloqueio], nova: [ItemBloqueio]) {
        self.antiga = antiga
        self.nova = nova
        super.init()
    }

    var retida: Bool { trava.withLock { solta != nil } }

    func soltar() {
        trava.withLock { let c = solta; solta = nil; return c }?.resume()
    }

    override func bloqueios() async throws -> [ItemBloqueio] {
        let numero = trava.withLock { leituras += 1; return leituras }
        if numero == 1 { return primeira ?? antiga }
        if numero == 2, segurar {
            await withCheckedContinuation { continuacao in trava.withLock { solta = continuacao } }
            return antiga
        }
        return nova
    }

    override func desbloquear(_ alvo: Alvo) async throws -> Bloqueio {
        if let falhaDesbloquear { throw falhaDesbloquear }
        return Bloqueio(alvo: alvo, criadoEm: Date(timeIntervalSince1970: 1700000000))
    }
}

@MainActor @Suite("Pessoas e locais bloqueados (A8)")
struct BloqueiosViewModelTests {
    private func itemExemplo(tipo: TipoPerfilPublico = .estabelecimento, nome: String = "Bar do Teste") -> ItemBloqueio {
        ItemBloqueio(
            alvo: Alvo(tipo: tipo, id: UUID()),
            nome: nome,
            criadoEm: Date(timeIntervalSince1970: 1700000000)
        )
    }

    @Test("Estado inicial é carregando")
    func estadoInicial() {
        let api = ApiDeBloqueiosMock()
        let vm = BloqueiosViewModel(api: api)
        #expect(vm.estado == .carregando)
        #expect(vm.itens.isEmpty)
        #expect(vm.desbloqueandoID == nil)
        #expect(vm.mensagemErro == nil)
        #expect(vm.aviso == nil)
    }

    @Test("Carrega lista com bloqueios e define estado conteudo")
    func carregarComItens() async {
        let item1 = itemExemplo(nome: "Bar do Lago")
        let item2 = itemExemplo(tipo: .profissional, nome: "Carlos Barman")
        let api = ApiDeBloqueiosMock(itensMockados: [item1, item2])
        let vm = BloqueiosViewModel(api: api)

        await vm.carregar()

        #expect(vm.estado == .conteudo([item1, item2]))
        #expect(vm.itens.count == 2)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Lista vazia define estado vazio")
    func carregarVazio() async {
        let api = ApiDeBloqueiosMock(itensMockados: [])
        let vm = BloqueiosViewModel(api: api)

        await vm.carregar()

        #expect(vm.estado == .vazio)
        #expect(vm.itens.isEmpty)
    }

    @Test("Sem rede sem itens define estado erro semRede")
    func carregarSemRedeSemItens() async {
        let api = ApiDeBloqueiosMock(falhaBloqueios: ErroDaApi(codigo: .semRede))
        let vm = BloqueiosViewModel(api: api)

        await vm.carregar()

        #expect(vm.estado == .erro(TextosBloqueios.semRede))
        #expect(vm.itens.isEmpty)
    }

    @Test("Sem rede com itens prévios define estado offline com aviso")
    func carregarSemRedeComItens() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        let vm = BloqueiosViewModel(api: api)

        await vm.carregar()
        #expect(vm.estado == .conteudo([item]))

        api.falhaBloqueios = ErroDaApi(codigo: .semRede)
        await vm.carregar()

        #expect(vm.estado == .offline([item]))
        #expect(vm.aviso == TextosBloqueios.avisoOffline)
        #expect(vm.itens.count == 1)
    }

    @Test("Erro genérico na carga define estado erro erroCarregar")
    func carregarErroGenerico() async {
        let api = ApiDeBloqueiosMock(falhaBloqueios: ErroDaApi(codigo: .respostaInvalida))
        let vm = BloqueiosViewModel(api: api)

        await vm.carregar()

        #expect(vm.estado == .erro(TextosBloqueios.erroCarregar))
        #expect(vm.itens.isEmpty)
    }

    @Test("Desbloquear com sucesso remove item e sincroniza com BloqueiosDaSessao")
    func desbloquearComSucesso() async {
        let item1 = itemExemplo(nome: "Bar do Lago")
        let item2 = itemExemplo(tipo: .profissional, nome: "Carlos Barman")
        let api = ApiDeBloqueiosMock(itensMockados: [item1, item2])
        let sessao = BloqueiosDaSessao()
        sessao.registrar(item1.alvo)
        sessao.registrar(item2.alvo)

        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()

        await vm.desbloquear(item1)

        #expect(vm.itens == [item2])
        #expect(vm.estado == .conteudo([item2]))
        #expect(!sessao.contem(item1.alvo))
        #expect(sessao.contem(item2.alvo))
        #expect(api.desbloqueios == [item1.alvo])
        #expect(vm.mensagemErro == nil)
    }

    @Test("Desbloquear último item transita para estado vazio")
    func desbloquearUltimoItemTransitaParaVazio() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        let sessao = BloqueiosDaSessao()
        sessao.registrar(item.alvo)

        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()
        #expect(vm.estado == .conteudo([item]))

        await vm.desbloquear(item)

        #expect(vm.itens.isEmpty)
        #expect(vm.estado == .vazio)
        #expect(!sessao.contem(item.alvo))
    }

    @Test("Sem nada enviado, a tela diz que o bloqueio continua valendo, com o nome na lista e sem reler")
    func desbloquearSemEnvio() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(
            falhaDesbloquear: ErroDaApi(codigo: .semRede, nadaFoiEnviado: true),
            itensMockados: [item]
        )
        let sessao = BloqueiosDaSessao()
        sessao.registrar(item.alvo)

        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()

        await vm.desbloquear(item)

        #expect(vm.itens == [item])
        #expect(vm.mensagemErro == TextosBloqueios.bloqueioContinua)
        #expect(vm.desbloqueado == nil)
        #expect(sessao.contem(item.alvo))
        #expect(vm.desbloqueandoID == nil)
    }

    @Test("Com o pedido enviado, ou na dúvida, a tela não afirma nada sobre o bloqueio", arguments: [
        ErroDaApi(codigo: .semRede), ErroDaApi(codigo: .respostaInvalida), ErroDaApi(codigo: .desconhecido),
        ErroDaApi(codigo: .naoAutenticado),
    ])
    func desbloquearSemConfirmacao(falha: ErroDaApi) async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(falhaDesbloquear: falha, itensMockados: [item])
        let sessao = BloqueiosDaSessao()
        sessao.registrar(item.alvo)

        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()

        await vm.desbloquear(item)

        #expect(vm.itens == [item])
        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
        #expect(vm.desbloqueado == nil)
        #expect(sessao.contem(item.alvo))
    }

    @Test("Duas casas da mesma pessoa: desbloquear uma tira as duas, na lista relida e na sessão")
    func duasCasasDaMesmaPessoa() async {
        let bar = itemExemplo(nome: "Bar do Lago")
        let buffet = itemExemplo(nome: "Buffet do Lago")
        let outra = itemExemplo(nome: "Cantina")
        let api = ApiDeBloqueiosMock(itensMockados: [bar, buffet, outra])
        api.soltaJunto = [bar.alvo: [buffet.alvo]]
        let sessao = BloqueiosDaSessao()
        for item in [bar, buffet, outra] { sessao.registrar(item.alvo) }
        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()

        await vm.desbloquear(bar)

        #expect(vm.itens == [outra])
        #expect(vm.estado == .conteudo([outra]))
        #expect(vm.desbloqueado == bar)
        #expect(vm.mensagemErro == nil)
        #expect(!sessao.contem(bar.alvo) && !sessao.contem(buffet.alvo))
        #expect(sessao.contem(outra.alvo))
    }

    @Test("Releitura sem rede: não diz que desbloqueou o que não conferiu")
    func releituraFalha() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        api.falhaAoReler = ErroDaApi(codigo: .semRede)
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()

        await vm.desbloquear(item)

        #expect(vm.desbloqueado == nil)
        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
        #expect(vm.itens == [item])
    }

    @Test("Lista relida ainda com o nome: não diz que desbloqueou")
    func nomeSegueNaLista() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        api.servidorMantemNaLista = true
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()

        await vm.desbloquear(item)

        #expect(vm.desbloqueado == nil)
        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
        #expect(vm.itens == [item])
    }

    @Test("Bloquear de novo bloqueia o mesmo estabelecimento, relê a lista e tira o recado")
    func bloquearDeNovo() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        let sessao = BloqueiosDaSessao()
        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()
        await vm.desbloquear(item)
        #expect(vm.desbloqueado == item)

        api.itensMockados = [item]
        await vm.bloquearDeNovo(item)

        #expect(api.bloqueados == [item.alvo])
        #expect(sessao.contem(item.alvo))
        #expect(vm.desbloqueado == nil)
        #expect(vm.itens == [item])
    }

    @Test("Falha ao bloquear de novo mantém o recado e o botão")
    func bloquearDeNovoFalha() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        let sessao = BloqueiosDaSessao()
        let vm = BloqueiosViewModel(api: api, bloqueiosDaSessao: sessao)
        await vm.carregar()
        await vm.desbloquear(item)

        api.falhaBloquear = ErroDaApi(codigo: .semRede)
        await vm.bloquearDeNovo(item)

        #expect(vm.desbloqueado == item)
        #expect(vm.mensagemErro == TextosDaSeguranca.semRede)
        #expect(!sessao.contem(item.alvo))
    }

    @Test("Profissional desbloqueado, do lado da casa, sai da lista como antes, sem releitura nem recado")
    func ladoDaCasaSemRecado() async {
        let pessoa = itemExemplo(tipo: .profissional, nome: "Carlos Barman")
        let api = ApiDeBloqueiosMock(itensMockados: [pessoa])
        api.falhaAoReler = ErroDaApi(codigo: .semRede)
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()

        await vm.desbloquear(pessoa)

        #expect(vm.estado == .vazio)
        #expect(vm.desbloqueado == nil)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Uma atualização que responde atrasada não traz de volta o que foi desbloqueado")
    func leituraAtrasadaNaoVale() async {
        let item = itemExemplo()
        let api = ApiComLeituraRetida(antiga: [item], nova: [])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        api.segurar = true
        let atrasada = Task { await vm.carregar() }
        while !api.retida { await Task.yield() }

        await vm.desbloquear(item)
        api.soltar()
        await atrasada.value

        #expect(vm.itens.isEmpty)
        #expect(vm.estado == .vazio)
        #expect(vm.desbloqueado == item)
    }

    private static let nadaSaiu = ErroDaApi(codigo: .semRede, nadaFoiEnviado: true)

    @Test("Resposta perdida e nova tentativa sem rede: a tela não volta a afirmar que o bloqueio continua",
          arguments: [TipoPerfilPublico.estabelecimento, .profissional])
    func respostaPerdidaESemRede(tipo: TipoPerfilPublico) async {
        let item = itemExemplo(tipo: tipo)
        let api = ApiDeBloqueiosMock(falhaDesbloquear: ErroDaApi(codigo: .respostaInvalida), itensMockados: [item])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(item)

        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(item)

        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
    }

    @Test("Releitura perdida e nova tentativa sem rede: a tela não afirma que o bloqueio continua")
    func releituraPerdidaESemRede() async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        api.falhaAoReler = ErroDaApi(codigo: .semRede)
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(item)

        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(item)

        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
    }

    @Test("Uma lista lida depois tira a dúvida, com o nome nela ou fora dela", arguments: [true, false])
    func listaNovaTiraADuvida(segueNaLista: Bool) async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(falhaDesbloquear: ErroDaApi(codigo: .desconhecido), itensMockados: [item])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(item)

        api.itensMockados = segueNaLista ? [item] : []
        await vm.carregar()
        #expect(vm.itens == (segueNaLista ? [item] : []))
        // Fora dela, o nome só volta se for bloqueado de novo.
        api.itensMockados = [item]
        await vm.carregar()
        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(item)

        #expect(vm.mensagemErro == TextosBloqueios.bloqueioContinua)
    }

    @Test("Uma lista pedida antes da dúvida não a tira")
    func listaAnteriorNaoTiraADuvida() async {
        let item = itemExemplo()
        let api = ApiComLeituraRetida(antiga: [item], nova: [item])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        api.segurar = true
        let atrasada = Task { await vm.carregar() }
        while !api.retida { await Task.yield() }
        api.falhaDesbloquear = ErroDaApi(codigo: .desconhecido)
        await vm.desbloquear(item)
        api.soltar()
        await atrasada.value

        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(item)

        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
    }

    @Test("Releitura do desbloqueio superada por uma atualização da pessoa: não deixa recado", arguments: [true, false])
    func releituraSuperada(aRetidaTrazONome: Bool) async {
        let item = itemExemplo()
        let api = ApiComLeituraRetida(antiga: aRetidaTrazONome ? [item] : [], nova: aRetidaTrazONome ? [] : [item])
        api.primeira = [item]
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        api.segurar = true
        let desbloqueio = Task { await vm.desbloquear(item) }
        while !api.retida { await Task.yield() }
        await vm.carregar()
        api.soltar()
        await desbloqueio.value

        #expect(vm.itens == api.nova)
        #expect(vm.mensagemErro == nil)
        #expect(vm.desbloqueado == nil)
    }

    @Test("A dúvida sobre uma casa vale para as outras: desbloquear a primeira pode tê-las soltado", arguments: [true, false])
    func duvidaDeUmaCasaValeParaAsOutras(aRespostaSePerde: Bool) async {
        let bar = itemExemplo(nome: "Bar do Lago")
        let buffet = itemExemplo(nome: "Buffet do Lago")
        let api = ApiDeBloqueiosMock(itensMockados: [bar, buffet])
        api.soltaJunto = [bar.alvo: [buffet.alvo]]
        if aRespostaSePerde {
            api.falhaDesbloquear = ErroDaApi(codigo: .respostaInvalida)
        } else {
            api.falhaAoReler = ErroDaApi(codigo: .semRede)
        }
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(bar)

        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(buffet)

        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
    }

    @Test("Um profissional desbloqueado sem releitura não tira a dúvida das casas")
    func sucessoSemLeituraNaoTiraADuvida() async {
        let bar = itemExemplo(nome: "Bar do Lago")
        let buffet = itemExemplo(nome: "Buffet do Lago")
        let pessoa = itemExemplo(tipo: .profissional, nome: "Carlos Barman")
        let api = ApiDeBloqueiosMock(falhaDesbloquear: ErroDaApi(codigo: .desconhecido), itensMockados: [bar, buffet, pessoa])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(bar)

        api.falhaDesbloquear = nil
        await vm.desbloquear(pessoa)
        api.falhaDesbloquear = Self.nadaSaiu
        await vm.desbloquear(buffet)

        #expect(vm.mensagemErro == TextosBloqueios.desbloqueioNaoConfirmado)
    }

    @Test("Bloqueou de novo e a releitura se perdeu: sem recado de desbloqueado e sem lista vazia", arguments: [
        ErroDaApi(codigo: .semRede), ErroDaApi(codigo: .respostaInvalida),
    ])
    func bloquearDeNovoComReleituraPerdida(falha: ErroDaApi) async {
        let item = itemExemplo()
        let api = ApiDeBloqueiosMock(itensMockados: [item])
        let vm = BloqueiosViewModel(api: api)
        await vm.carregar()
        await vm.desbloquear(item)
        #expect(vm.estado == .vazio && vm.desbloqueado == item)

        api.falhaBloqueios = falha
        await vm.bloquearDeNovo(item)

        #expect(vm.desbloqueado == nil)
        #expect(vm.mensagemErro == nil)
        #expect(vm.estado == .erro(falha.codigo == .semRede ? TextosBloqueios.semRede : TextosBloqueios.erroCarregar))
    }

    @Test("A confirmação de bloqueio do estabelecimento é a do alcance entre estabelecimentos; a de profissional fica")
    func textoAntesDeBloquear() {
        #expect(TextosDaSeguranca.efeitoDoBloqueio(de: .estabelecimento) == "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. Ele vale para a equipe de hoje do estabelecimento e, se houver, para outros estabelecimentos em que essas pessoas estejam. Você pode desfazer quando quiser no seu perfil.")
        #expect(TextosDaSeguranca.efeitoDoBloqueio(de: .profissional) == TextosDaSeguranca.efeitoBloqueio)
        // Na folha, que só existe com a regra ligada, a casa lê o texto dela; o do estabelecimento não muda.
        #expect(TextosDaSeguranca.efeitoNaFolha(de: .profissional) == "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela. Outra pessoa da equipe também pode desfazer.")
        #expect(TextosDaSeguranca.efeitoBloqueio.hasPrefix("Vocês não voltam a se cruzar"))
        #expect(TextosDaSeguranca.efeitoNaFolha(de: .estabelecimento) == TextosDaSeguranca.efeitoDoBloqueio(de: .estabelecimento))
    }

    // MARK: - Integração com ApiClienteEmMemoria

    @Test("ApiClienteEmMemoria: bloqueios lista itens ordenados por data decrescente e com nome")
    func memoriaBloqueiosEListagem() async throws {
        let api = ApiClienteEmMemoria()
        let vagas = try await api.vagasAbertas(.todas)
        let estabelecimento = try #require(vagas.first).estabelecimento
        let alvoEstab = Alvo(estabelecimento)

        // Inicialmente vazio
        let vazios = try await api.bloqueios()
        #expect(vazios.isEmpty)

        // Bloqueia
        let b = try await api.bloquear(alvoEstab)
        #expect(b.alvo == alvoEstab)

        // Lista
        let lista = try await api.bloqueios()
        #expect(lista.count == 1)
        #expect(lista[0].alvo == alvoEstab)
        #expect(lista[0].nome == estabelecimento.nome)

        // Vagas do estabelecimento deixaram de aparecer
        let vagasAposBloqueio = try await api.vagasAbertas(.todas)
        #expect(!vagasAposBloqueio.contains(where: { $0.estabelecimento.id == estabelecimento.id }))

        // Desbloqueia
        let desb = try await api.desbloquear(alvoEstab)
        #expect(desb.alvo == alvoEstab)

        // Lista agora está vazia
        let listaApos = try await api.bloqueios()
        #expect(listaApos.isEmpty)

        // Vagas voltam a aparecer
        let vagasAposDesbloqueio = try await api.vagasAbertas(.todas)
        #expect(vagasAposDesbloqueio.contains(where: { $0.estabelecimento.id == estabelecimento.id }))

        // Perfil público volta a responder
        let perfilRecuperado = try await api.perfilPublico(id: estabelecimento.id)
        #expect(perfilRecuperado.id == estabelecimento.id)

        // Idempotência: desbloquear de novo devolve 200 sem erro
        let desbRepetido = try await api.desbloquear(alvoEstab)
        #expect(desbRepetido.alvo == alvoEstab)
    }

    // MARK: - BloqueiosDaSessao e D-14

    @Test("BloqueiosDaSessao: contem por perfil e por id para travas de interface (D-14)")
    func bloqueiosDaSessaoContemPorIDePerfil() {
        let sessao = BloqueiosDaSessao()
        let profID = UUID()
        let perfil = PerfilPublico(
            id: profID,
            tipo: .profissional,
            nome: "Garçom Teste",
            funcoes: ["Garçom"],
            reputacao: Reputacao(positivas: 1, total: 1, taxaComparecimento: 1, turnosConsiderados: 1, turnosRealizados: 1)
        )

        #expect(!sessao.contem(perfil))
        #expect(!sessao.contem(id: profID))

        sessao.registrar(Alvo(perfil))
        #expect(sessao.contem(perfil))
        #expect(sessao.contem(id: profID))

        sessao.remover(perfil)
        #expect(!sessao.contem(perfil))
        #expect(!sessao.contem(id: profID))
    }
}
