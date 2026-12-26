import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

@Suite("Chamada direta: total, J7 e contrato 0.2.55")
@MainActor
struct ChamadaDiretaTests {
    private let profissionalID = UUID(uuidString: "80000000-0000-0000-0000-000000000001")!

    private func preparar(_ cenario: ApiClienteEmMemoria.Cenario = .chamadaDireta) async throws
        -> (ApiClienteEmMemoria, ChamadaDiretaViewModel) {
        let api = ApiClienteEmMemoria(cenario: cenario)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let perfil = try await api.perfilPublico(id: profissionalID)
        let model = ChamadaDiretaViewModel(api: api, profissionalID: profissionalID, estabelecimentoID: casa.id)
        await model.carregar()
        model.funcaoID = try #require(model.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        model.valorCentavos = 25_075
        return (api, model)
    }

    @Test("A chamada recebida diz que o pagamento é direto entre as partes, fora do Frila")
    func avisoDePagamentoDaChamadaRecebida() {
        #expect(TextosChamadaDireta.avisoSeguranca == "O pagamento é feito direto entre você e a casa, no valor combinado. O Frila não recebe, não repassa e não garante esse valor.")
    }

    @Test("Sem confirmar o total, nenhuma chamada é enviada; a alteração do valor pede nova confirmação")
    func totalExplicito() async throws {
        let (api, model) = try await preparar()
        #expect(!model.podeEnviar)
        await model.enviar()
        #expect(await api.pedidosChamadaRecebidos.isEmpty)
        model.totalConfirmado = true
        model.valorCentavos += 1
        #expect(!model.totalConfirmado)
        model.totalConfirmado = true
        await model.enviar()
        let pedido = try #require(await api.pedidosChamadaRecebidos.first)
        #expect(pedido.trabalho?.valor.centavos == 25_076)
        #expect(!pedido.confirmoRecorrencia)
        #expect(model.resultado?.estado == .aberta)
    }

    @Test("Recado aceita 300 caracteres e recusa 301 antes de chamar a API")
    func limiteRecado() async throws {
        let (api, model) = try await preparar()
        model.totalConfirmado = true
        model.recado = String(repeating: "a", count: 301)
        await model.enviar()
        #expect(await api.pedidosChamadaRecebidos.isEmpty)
        // Como o banco conta, a bandeira vale 2: 299 letras com ela passam do limite.
        model.recado = String(repeating: "a", count: 299) + "🇧🇷"
        await model.enviar()
        #expect(await api.pedidosChamadaRecebidos.isEmpty)
        model.recado = String(repeating: "a", count: 300)
        await model.enviar()
        #expect(model.resultado?.recado?.count == 300)
    }

    @Test("J7 não reenvia automaticamente; só a confirmação explícita reenvia os mesmos dados e chave")
    func recorrencia() async throws {
        let (api, model) = try await preparar(.chamadaRecorrente)
        model.totalConfirmado = true
        await model.enviar(confirmoRecorrencia: true)
        #expect(await api.pedidosChamadaRecebidos.isEmpty)
        await model.enviar()
        #expect(model.resultado == nil)
        #expect(model.mostrarJ7)
        #expect(await api.pedidosChamadaRecebidos.count == 1)
        model.mostrarJ7 = false // Cancelamento do diálogo não envia.
        #expect(await api.pedidosChamadaRecebidos.count == 1)
        await model.enviar() // Tentar outra vez sem aceitar ainda é recusa.
        #expect(model.mostrarJ7)
        await model.enviar(confirmoRecorrencia: true)
        let pedidos = await api.pedidosChamadaRecebidos
        #expect(pedidos.count == 3)
        #expect(pedidos[0].trabalho == pedidos[2].trabalho)
        #expect(!pedidos[0].confirmoRecorrencia)
        #expect(pedidos[2].confirmoRecorrencia)
        #expect(model.resultado != nil)
    }

    @Test("Chave repetida devolve a mesma chamada; outra chave para o mesmo par é chamada_ja_aberta")
    func idempotencia() async throws {
        let (api, model) = try await preparar()
        model.totalConfirmado = true
        await model.enviar()
        let pedido = try #require(model.tentativa)
        #expect(try await api.chamarProfissional(pedido) == model.resultado)
        let t = try #require(pedido.trabalho)
        let outro = PublicacaoVaga(estabelecimentoID: t.estabelecimentoID, funcaoID: t.funcaoID,
            periodo: t.periodo, local: t.local, regiaoAdministrativa: t.regiaoAdministrativa,
            ponto: t.ponto, valor: t.valor, posicoes: 1, inclusos: t.inclusos,
            responsavelLocal: t.responsavelLocal, modo: .urgencia, chave: UUID())
        await #expect(throws: ErroDaApi(codigo: .chamadaJaAberta)) {
            try await api.chamarProfissional(PedidoChamada(profissionalID: profissionalID, trabalho: outro))
        }
        let lista = try await api.vagasAbertas(.todas)
        #expect(!lista.contains { $0.id == model.resultado?.vagaID })
        await #expect(throws: ErroDaApi(codigo: .naoEncontrado)) {
            try await api.detalheDaVaga(id: #require(model.resultado).vagaID)
        }
    }

    @Test("Recurso ausente ou desligado não permite enviar e permanece falso no cenário padrão")
    func recursoDesligado() async throws {
        let api = ApiClienteEmMemoria(cenario: .contratante)
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let model = ChamadaDiretaViewModel(api: api, profissionalID: profissionalID, estabelecimentoID: casa.id)
        await model.carregar()
        #expect(!model.recursoHabilitado)
        #expect(!model.podeEnviar)
        #expect(try await api.configuracaoDoApp().recursos.chamadaDireta == false)
        let json = #"{"versao_minima":"1.0.0","versao_recomendada":"1.0.0","url_da_loja":"https://apps.apple.com/"}"#
        let dto = try JSONDecoder().decode(ContratoAPI.ConfiguracaoDoAppDTO.self, from: Data(json.utf8))
        #expect(dto.dominio().recursos.chamadaDireta == false)
    }

    @Test("Payload usa os nomes planos de chamar_profissional, centavos inteiros e confirmação J7")
    func payloadContrato() async throws {
        let (_, model) = try await preparar(.chamadaRecorrente)
        model.totalConfirmado = true
        await model.enviar()
        await model.enviar(confirmoRecorrencia: true)
        let pedido = try #require(model.tentativa)
        let dados = try JSONEncoder().encode(ContratoAPI.ChamarProfissional(pedido: pedido))
        let corpo = try #require(JSONSerialization.jsonObject(with: dados) as? [String: Any])
        #expect(corpo["valor_centavos"] as? Int == 25_075)
        #expect(corpo["confirmo_recorrencia"] as? Bool == true)
        #expect(corpo["profissional_id"] as? String == profissionalID.uuidString)
        #expect(corpo["posicoes"] == nil)
        #expect(corpo["modo"] == nil)
        #expect(corpo["trabalho"] == nil)
        #expect(corpo["inicio_em"] as? String != nil)
        #expect(corpo["ponto"] as? [String: Any] != nil)
    }

    @Test("Vaga de servidor anterior continua decodificando sem origem e preserva os campos quando presentes")
    func origemOpcional() throws {
        let dados = try FixturesDoContrato.dados("vaga")
        let antiga = try ContratoAPI.decodificador().decode(ContratoAPI.VagaDTO.self, from: dados).dominio()
        #expect(antiga.origem == nil)
        var json = try #require(JSONSerialization.jsonObject(with: dados) as? [String: Any])
        let origemID = UUID()
        json["origem"] = "chamada_direta"
        json["vaga_origem_id"] = origemID.uuidString
        let nova = try ContratoAPI.decodificador().decode(ContratoAPI.VagaDTO.self, from: JSONSerialization.data(withJSONObject: json)).dominio()
        #expect(nova.origem == .chamadaDireta)
        #expect(nova.vagaOrigemId == origemID)
        #expect(nova.resumo.origem == .chamadaDireta)
        let cache = try JSONEncoder().encode(nova.resumo)
        #expect(try JSONDecoder().decode(VagaResumo.self, from: cache).vagaOrigemId == origemID)
    }

    @Test("Erro 422 campo_invalido em valor_centavos mostra mensagem do valor e não erro genérico de rede")
    func erroValorInvalidoNaoViraRede() async throws {
        final class ApiChamadaRecusadaPorValor: ApiClienteEncaminhador, @unchecked Sendable {
            override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
                throw ErroDaApi(codigo: .campoInvalido, detalhes: "valor_centavos")
            }
        }
        final class ApiChamadaRecusadaPorOutroCampo: ApiClienteEncaminhador, @unchecked Sendable {
            let campo: String?
            init(base: ApiClienteEmMemoria, campo: String?) {
                self.campo = campo
                super.init(base: base)
            }
            override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
                throw ErroDaApi(codigo: .campoInvalido, detalhes: campo)
            }
        }
        final class ApiChamadaErroDeRede: ApiClienteEncaminhador, @unchecked Sendable {
            override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
                throw ErroDaApi(codigo: .semRede)
            }
        }
        final class ApiChamadaErroGenerico: ApiClienteEncaminhador, @unchecked Sendable {
            override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
                throw ErroDaApi(codigo: .limiteExcedido)
            }
        }

        let base = ApiClienteEmMemoria(cenario: .chamadaDireta)
        let casa = try #require(try await base.meusEstabelecimentos().first)
        let perfil = try await base.perfilPublico(id: profissionalID)

        // 1. campo_invalido estritamente em valor_centavos vira TextosChamadaDireta.valorInvalido ("Confira o valor informado.")
        let apiValor = ApiChamadaRecusadaPorValor(base: base)
        let modelValor = ChamadaDiretaViewModel(api: apiValor, profissionalID: profissionalID, estabelecimentoID: casa.id)
        await modelValor.carregar()
        modelValor.funcaoID = try #require(modelValor.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        modelValor.valorCentavos = 4_000
        modelValor.totalConfirmado = true
        await modelValor.enviar()
        #expect(modelValor.erro == TextosChamadaDireta.valorInvalido)
        #expect(modelValor.erro != TextosChamadaDireta.erro)

        // 2. Teste de controle: campo_invalido com outros detalhes NÃO mostra texto de valor. O recado e o responsável são
        // texto digitado: a recusa deles leva a frase única; o resto segue na mensagem geral.
        let outrosCasos: [(String?, String)] = [("recado", TextosDeRecusa.enviar), ("responsavel_local", TextosDeRecusa.publicar),
                                                ("ponto_encontro", TextosChamadaDireta.erro), (nil, TextosChamadaDireta.erro)]
        for (detalhe, esperado) in outrosCasos {
            let apiOutro = ApiChamadaRecusadaPorOutroCampo(base: base, campo: detalhe)
            let modelOutro = ChamadaDiretaViewModel(api: apiOutro, profissionalID: profissionalID, estabelecimentoID: casa.id)
            await modelOutro.carregar()
            modelOutro.funcaoID = try #require(modelOutro.funcoes.first { perfil.funcoes.contains($0.nome) }).id
            modelOutro.valorCentavos = 15_000
            modelOutro.totalConfirmado = true
            await modelOutro.enviar()
            #expect(modelOutro.erro != TextosChamadaDireta.valorInvalido)
            #expect(modelOutro.erro == esperado)
        }

        // 3. Erro de rede ou regra genérica continuam exibindo TextosChamadaDireta.erro
        let apiRede = ApiChamadaErroDeRede(base: base)
        let modelRede = ChamadaDiretaViewModel(api: apiRede, profissionalID: profissionalID, estabelecimentoID: casa.id)
        await modelRede.carregar()
        modelRede.funcaoID = try #require(modelRede.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        modelRede.valorCentavos = 15_000
        modelRede.totalConfirmado = true
        await modelRede.enviar()
        #expect(modelRede.erro == TextosChamadaDireta.erro)

        let apiGenerica = ApiChamadaErroGenerico(base: base)
        let modelGenerica = ChamadaDiretaViewModel(api: apiGenerica, profissionalID: profissionalID, estabelecimentoID: casa.id)
        await modelGenerica.carregar()
        modelGenerica.funcaoID = try #require(modelGenerica.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        modelGenerica.valorCentavos = 15_000
        modelGenerica.totalConfirmado = true
        await modelGenerica.enviar()
        #expect(modelGenerica.erro == TextosChamadaDireta.erro)
    }
}

/// #941: toda recusa do envio vira texto na folha e o botão volta; nenhuma deixa o toque sem resposta.
@Suite("Chamada direta: a recusa do envio fica visível (#941)")
@MainActor
struct ChamadaDiretaRecusaVisivelTests {
    private let profissionalID = UUID(uuidString: "80000000-0000-0000-0000-000000000001")!

    private func preparar(_ api: any ApiCliente, prazoDoEnvio: Duration = .seconds(15)) async throws
        -> ChamadaDiretaViewModel {
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let perfil = try await api.perfilPublico(id: profissionalID)
        let model = ChamadaDiretaViewModel(api: api, profissionalID: profissionalID, estabelecimentoID: casa.id,
                                           prazoDoEnvio: prazoDoEnvio)
        await model.carregar()
        model.funcaoID = try #require(model.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        model.valorCentavos = 18_000
        model.totalConfirmado = true
        return model
    }

    private func conferirRecusaVisivel(_ model: ChamadaDiretaViewModel, mensagem: String) {
        #expect(!model.enviando)
        #expect(model.erro == mensagem)
        #expect(model.resultado == nil)
        #expect(!model.mostrarJ7)
        #expect(model.podeEnviar, "o botão volta a aceitar o toque")
    }

    @Test("409 chamada_ja_aberta do dublê (RN34): a segunda chamada ao mesmo profissional mostra a recusa")
    func chamadaJaAberta() async throws {
        let api = ApiClienteEmMemoria(cenario: .chamadaDireta)
        let primeira = try await preparar(api)
        await primeira.enviar()
        #expect(primeira.resultado != nil)

        let segunda = try await preparar(api)
        await segunda.enviar()

        #expect(await api.pedidosChamadaRecebidos.count == 2)
        conferirRecusaVisivel(segunda, mensagem: TextosChamadaDireta.jaAberta)
    }

    @Test("Recusa do servidor vira o texto dela; o 500 vira o texto genérico", arguments: [
        (ErroDaApi(codigo: .limiteDeChamadas), TextosChamadaDireta.limite),
        (ErroDaApi(codigo: .profissionalIndisponivel, detalhes: "agenda_cheia"), TextosChamadaDireta.indisponivel),
        (ErroDaApi(codigo: .trabalhoJaAberto, detalhes: "c1000000-0000-0000-0000-000000000002"),
         TextosChamadaDireta.trabalhoJaAberto),
        // O 500 do PostgREST (com o código do Postgres) e o 500 sem corpo, pelo mesmo decodificador do app.
        (DecodificadorErroAPI.mapear(codigo: "XX000", detalhes: nil), TextosChamadaDireta.erro),
        (DecodificadorErroAPI.mapear(statusCode: 500, dados: Data()), TextosChamadaDireta.erro),
    ])
    func recusaDoServidor(recusa: ErroDaApi, mensagem: String) async throws {
        let model = try await preparar(ApiQueRecusaAChamada(recusa))

        await model.enviar()

        conferirRecusaVisivel(model, mensagem: mensagem)
    }

    @Test("Sem resposta até o prazo do envio, a folha mostra o erro genérico", .timeLimit(.minutes(1)))
    func prazoEstourado() async throws {
        let model = try await preparar(ApiQueNaoRespondeAChamada(), prazoDoEnvio: .milliseconds(100))

        await model.enviar()

        conferirRecusaVisivel(model, mensagem: TextosChamadaDireta.erro)
    }
}

private final class ApiQueRecusaAChamada: ApiClienteEncaminhador, @unchecked Sendable {
    private let recusa: ErroDaApi

    init(_ recusa: ErroDaApi) {
        self.recusa = recusa
        super.init(base: ApiClienteEmMemoria(cenario: .chamadaDireta))
    }

    override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada { throw recusa }
}

private final class ApiQueNaoRespondeAChamada: ApiClienteEncaminhador, @unchecked Sendable {
    init() { super.init(base: ApiClienteEmMemoria(cenario: .chamadaDireta)) }

    /// Só o cancelamento do prazo tira esta chamada do ar.
    override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
        try await Task.sleep(for: .seconds(600))
        return try await base.chamarProfissional(pedido)
    }
}

/// #796: a recusa definitiva destrava a folha e o reenvio leva o que a pessoa mudou; sem resposta do servidor, o
/// reenvio repete o pedido, para não nascer uma segunda vaga.
@Suite("Chamada direta: o reenvio depois do erro (#796)")
@MainActor
struct ChamadaDiretaReenvioTests {
    private let profissionalID = UUID(uuidString: "80000000-0000-0000-0000-000000000001")!

    private func preparar(_ api: any ApiCliente, prazoDoEnvio: Duration = .seconds(15)) async throws
        -> ChamadaDiretaViewModel {
        let casa = try #require(try await api.meusEstabelecimentos().first)
        let perfil = try await api.perfilPublico(id: profissionalID)
        let model = ChamadaDiretaViewModel(api: api, profissionalID: profissionalID, estabelecimentoID: casa.id,
                                           prazoDoEnvio: prazoDoEnvio)
        await model.carregar()
        model.funcaoID = try #require(model.funcoes.first { perfil.funcoes.contains($0.nome) }).id
        model.valorCentavos = 18_000
        model.totalConfirmado = true
        return model
    }

    /// O que a pessoa faria para corrigir o pedido: outro valor (confirmado de novo) e outro responsável.
    private func corrigir(_ model: ChamadaDiretaViewModel) {
        model.valorCentavos = 22_000
        model.totalConfirmado = true
        model.responsavel = "Gerente da noite"
    }

    @Test("Recusa definitiva destrava os campos; o reenvio leva o que mudou, com chave nova", arguments: [
        ErroDaApi(codigo: .campoInvalido, detalhes: "valor_centavos"),
        ErroDaApi(codigo: .chamadaJaAberta),
        ErroDaApi(codigo: .trabalhoJaAberto, detalhes: "c1000000-0000-0000-0000-000000000002"),
        ErroDaApi(codigo: .profissionalIndisponivel, detalhes: "antecedencia_insuficiente"),
        ErroDaApi(codigo: .limiteDeChamadas),
        ErroDaApi(codigo: .semPermissao, detalhes: "recurso_desligado"),
    ])
    func recusaDefinitiva(recusa: ErroDaApi) async throws {
        let api = ApiQueFalhaUmaVez(.recusa(recusa))
        let model = try await preparar(api)
        await model.enviar()
        #expect(model.erro != nil)
        #expect(model.tentativa == nil, "sem tentativa guardada, a folha destrava os campos")

        corrigir(model)
        await model.enviar()

        let pedidos = api.pedidos
        try #require(pedidos.count == 2)
        #expect(pedidos[1].trabalho?.valor.centavos == 22_000)
        #expect(pedidos[1].trabalho?.responsavelLocal == "Gerente da noite")
        #expect(pedidos[1].chave != pedidos[0].chave)
        #expect(model.resultado != nil)
    }

    @Test("Resultado incerto guarda a tentativa: o reenvio repete o pedido e a chave", arguments: [
        ErroDaApi(codigo: .semRede),
        ErroDaApi(codigo: .respostaInvalida),
        // Os dois 5xx: com o código do Postgres e sem corpo, pelo mesmo decodificador do app.
        DecodificadorErroAPI.mapear(codigo: "XX000", detalhes: nil),
        DecodificadorErroAPI.mapear(statusCode: 503, dados: Data()),
    ])
    func resultadoIncerto(falha: ErroDaApi) async throws {
        let api = ApiQueFalhaUmaVez(.recusa(falha))
        let model = try await preparar(api)
        await model.enviar()
        #expect(model.erro == TextosChamadaDireta.erro)
        #expect(model.tentativa != nil, "os campos seguem travados")

        corrigir(model)
        await model.enviar()

        let pedidos = api.pedidos
        try #require(pedidos.count == 2)
        #expect(pedidos[1] == pedidos[0])
        #expect(model.resultado != nil)
    }

    @Test("Prazo estourado é incerto: o reenvio repete o pedido e a chave", .timeLimit(.minutes(1)))
    func prazoEstourado() async throws {
        let api = ApiQueFalhaUmaVez(.semResposta)
        let model = try await preparar(api, prazoDoEnvio: .milliseconds(200))
        await model.enviar()
        #expect(model.tentativa != nil)

        corrigir(model)
        await model.enviar()

        let pedidos = api.pedidos
        try #require(pedidos.count == 2)
        #expect(pedidos[1] == pedidos[0])
        #expect(model.resultado != nil)
    }

    @Test("J7 confirmada e sem resposta: o reenvio repete o pedido confirmado, com a mesma chave")
    func recorrenciaIncerta() async throws {
        let api = ApiQueFalhaUmaVez(.recusa(ErroDaApi(codigo: .semRede)), naChamada: 2, cenario: .chamadaRecorrente)
        let model = try await preparar(api)
        await model.enviar()
        #expect(model.mostrarJ7)
        await model.enviar(confirmoRecorrencia: true)
        #expect(model.erro == TextosChamadaDireta.erro)

        corrigir(model)
        await model.enviar()

        let pedidos = api.pedidos
        try #require(pedidos.count == 3)
        #expect(pedidos[2] == pedidos[1])
        #expect(pedidos[2].confirmoRecorrencia)
        #expect(pedidos[2].chave == pedidos[0].chave)
        #expect(model.resultado != nil)
    }

    @Test("J7 confirmada e recusada de vez: o próximo envio é outro pedido, sem a confirmação")
    func recorrenciaRecusada() async throws {
        let api = ApiQueFalhaUmaVez(.recusa(ErroDaApi(codigo: .limiteDeChamadas)), naChamada: 2,
                                    cenario: .chamadaRecorrente)
        let model = try await preparar(api)
        await model.enviar()
        await model.enviar(confirmoRecorrencia: true)
        #expect(model.tentativa == nil)

        corrigir(model)
        await model.enviar(confirmoRecorrencia: true)
        #expect(api.pedidos.count == 2, "a confirmação antiga não vale para o pedido novo")
        await model.enviar()

        let pedidos = api.pedidos
        try #require(pedidos.count == 3)
        #expect(pedidos[2].trabalho?.valor.centavos == 22_000)
        #expect(!pedidos[2].confirmoRecorrencia)
        #expect(pedidos[2].chave != pedidos[0].chave)
        #expect(model.mostrarJ7, "o servidor pede a confirmação de novo")
    }
}

/// Falha em um único envio (o `naChamada`) e repassa os outros ao dublê; guarda todo pedido que saiu.
private final class ApiQueFalhaUmaVez: ApiClienteEncaminhador, @unchecked Sendable {
    enum Falha {
        case recusa(ErroDaApi)
        /// Só o cancelamento do prazo tira o envio do ar.
        case semResposta
    }

    private let falha: Falha
    private let naChamada: Int
    private let trava = NSLock()
    private var recebidos: [PedidoChamada] = []

    var pedidos: [PedidoChamada] { trava.withLock { recebidos } }

    init(_ falha: Falha, naChamada: Int = 1, cenario: ApiClienteEmMemoria.Cenario = .chamadaDireta) {
        self.falha = falha
        self.naChamada = naChamada
        super.init(base: ApiClienteEmMemoria(cenario: cenario))
    }

    override func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada {
        let numero = trava.withLock {
            recebidos.append(pedido)
            return recebidos.count
        }
        if numero == naChamada {
            switch falha {
            case let .recusa(erro): throw erro
            case .semResposta: try await Task.sleep(for: .seconds(600))
            }
        }
        return try await base.chamarProfissional(pedido)
    }
}
