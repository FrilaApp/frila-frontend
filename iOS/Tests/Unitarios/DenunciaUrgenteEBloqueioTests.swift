import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

private final class ApiQueAnota: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var recebidas: [Denuncia] = []
    private var regras: [String?] = []
    var denuncias: [Denuncia] { trava.withLock { recebidas } }
    var regrasRecebidas: [String?] { trava.withLock { regras } }
    var semConfiguracao = false
    /// A abertura do app não conseguiu ler, mas a rede já voltou.
    var semLeituraNaSessao = false
    /// A leitura da configuração não volta.
    var configuracaoPresa = false
    private var pedidos = 0
    var pedidosDeConfiguracao: Int { trava.withLock { pedidos } }

    override func configuracaoDoApp() async throws -> ConfiguracaoApp {
        trava.withLock { pedidos += 1 }
        if configuracaoPresa { try await Task.sleep(for: .seconds(60)) }
        if semConfiguracao { throw ErroDaApi(codigo: .semRede) }
        let configuracao = try await base.configuracaoDoApp()
        semLeituraNaSessao = false
        return configuracao
    }

    override func recursosDaSessao() async -> RecursosDoApp? {
        semConfiguracao || semLeituraNaSessao ? nil : await base.recursosDaSessao()
    }

    override func denunciar(_ denuncia: Denuncia) async throws -> Protocolo {
        trava.withLock { recebidas.append(denuncia) }
        // A foto é a que o teste pôs no perfil; o dublê não a conhece e a recusaria.
        return try await base.denunciar(Denuncia(
            alvo: denuncia.alvo, turnoID: denuncia.turnoID, motivo: denuncia.motivo, relato: denuncia.relato,
            chave: denuncia.chave, chamadaID: denuncia.chamadaID, vagaID: denuncia.vagaID, conteudo: denuncia.conteudo,
            papel: denuncia.papel, representacao: denuncia.representacao, pareceMenor: denuncia.pareceMenor))
    }

    override func bloquear(_ alvo: Alvo, regraDoBloqueio: String?) async throws -> Bloqueio {
        trava.withLock { regras.append(regraDoBloqueio) }
        return try await base.bloquear(alvo)
    }
}

@MainActor @Suite("Denúncia com prazo em lei e aceite do bloqueio, dos dois lados da chave")
struct DenunciaUrgenteEBloqueioTests {
    private let relato = "Relato com informação suficiente."
    private let fotoDaCasa = UUID()

    private func api(urgente: Bool = false, aceite: Bool = false) -> ApiQueAnota {
        ApiQueAnota(base: ApiClienteEmMemoria(denunciaUrgente: urgente, aceiteDoBloqueio: aceite))
    }

    private func casa(_ api: ApiQueAnota) async throws -> PerfilPublico {
        try #require(try await api.vagasAbertas(.todas).first).estabelecimento
    }

    /// A casa com a foto que a tela mostrou.
    private func casaComFoto(_ api: ApiQueAnota) async throws -> PerfilPublico {
        let casa = try await casa(api)
        return PerfilPublico(id: casa.id, tipo: casa.tipo, nome: casa.nome, reputacao: casa.reputacao, fotoID: fotoDaCasa)
    }

    private func modelo(_ api: ApiQueAnota, chamadaID: UUID? = nil, vagaDoConteudo: UUID? = nil,
                        comFoto: Bool = false) async throws -> SegurancaViewModel {
        let perfil = comFoto ? try await casaComFoto(api) : try await casa(api)
        let model = SegurancaViewModel(perfil: perfil, chamadaID: chamadaID, vagaDoConteudo: vagaDoConteudo,
                                       api: api, bloqueios: BloqueiosDaSessao())
        await model.lerRecursos()
        model.relato = relato
        return model
    }

    @Test("Chave desligada ou configuração não lida: os quatro motivos de sempre, e nada novo vai", arguments: [true, false])
    func desligada(leuAConfiguracao: Bool) async throws {
        let api = api(urgente: !leuAConfiguracao, aceite: !leuAConfiguracao)
        api.semConfiguracao = !leuAConfiguracao
        let model = try await modelo(api)
        #expect(model.motivos == [.assedio, .discriminacao, .riscoSeguranca, .outro])
        #expect(!model.urgenteLigada)
        #expect(!model.mostraRegraDoBloqueio)
        model.motivo = .assedio
        await model.denunciar()
        let enviada = try #require(api.denuncias.first)
        #expect(enviada.conteudo == nil && enviada.papel == nil && enviada.pareceMenor == nil)
        let corpo = try ContratoTests.objeto(ContratoAPI.Denunciar(enviada))
        for campo in ["conteudo", "papel", "representacao", "parece_menor"] { #expect(corpo[campo] == nil) }
    }

    @Test("Chave ligada: os dois motivos vêm primeiro, e só aparece o que existe no caminho")
    func ligada() async throws {
        let api = api(urgente: true)
        let semVagaNemChamada = try await modelo(api)
        #expect(semVagaNemChamada.motivos == [.conteudoIntimo, .violenciaMulher, .assedio, .discriminacao, .riscoSeguranca, .outro])
        #expect(semVagaNemChamada.conteudos == [.nome, .nenhum], "sem a foto identificada, a opção não aparece")
        let comTudo = try await modelo(api, chamadaID: UUID(), vagaDoConteudo: UUID(), comFoto: true)
        #expect(comTudo.conteudos == [.fotoPerfil, .textoVaga, .recadoChamada, .nome, .nenhum])
    }

    @Test("Pergunta obrigatória sem resposta: nada é enviado, e a tela diz qual falta")
    func faltando() async throws {
        let api = api(urgente: true)
        let model = try await modelo(api)
        model.motivo = .conteudoIntimo
        await model.denunciar()
        #expect(api.denuncias.isEmpty)
        #expect(model.faltam == [.conteudo, .papel])
        #expect(model.erroDenuncia == "Falta responder uma pergunta. Nada foi enviado.")
        model.conteudo = .nenhum
        model.papelIntimo = .representante
        await model.denunciar()
        #expect(api.denuncias.isEmpty)
        #expect(model.faltam == [.representacao])
    }

    @Test("Imagem íntima: o envio leva as respostas, e a resposta vira as frases com protocolo e horas")
    func intimo() async throws {
        let api = api(urgente: true)
        let model = try await modelo(api)
        model.motivo = .conteudoIntimo
        model.conteudo = .nome
        model.papelIntimo = .representante
        model.representacaoIntimo = .advogado
        model.papelNaViolencia = .outraPessoa
        await model.denunciar()
        let enviada = try #require(api.denuncias.first)
        #expect(enviada.conteudo == .nome && enviada.papel == .representante && enviada.representacao == .advogado)
        #expect(enviada.pareceMenor == nil)
        let protocolo = try #require(model.protocolo)
        let frases = try #require(TextosDaDenunciaUrgente.depoisDoEnvio(protocolo, menor: model.avisouDeMenor))
        #expect(frases.count == 2)
        #expect(frases[0].contains("protocolo \(protocolo.protocoloCurto). O conteúdo já saiu do ar"))
        #expect(frases[0].contains("em até 2 horas"))
    }

    @Test("Violência: o papel é opcional, e \"Sim\" à idade troca a tela")
    func violencia() async throws {
        let api = api(urgente: true)
        let model = try await modelo(api)
        model.motivo = .violenciaMulher
        model.conteudo = .nenhum
        model.pareceMenor = .sim
        await model.denunciar()
        let enviada = try #require(api.denuncias.first)
        #expect(enviada.papel == nil && enviada.pareceMenor == .sim)
        let protocolo = try #require(model.protocolo)
        let frases = try #require(TextosDaDenunciaUrgente.depoisDoEnvio(protocolo, menor: model.avisouDeMenor))
        #expect(frases.count == 1)
        #expect(frases[0].contains("A equipe já foi avisada. Uma pessoa da equipe vai olhar com prioridade."))
    }

    @Test("Vaga e chamada só vão com o conteúdo que apontam")
    func vinculos() async throws {
        let api = api(urgente: true)
        let chamada = UUID(), vaga = UUID()
        let model = try await modelo(api, chamadaID: chamada, vagaDoConteudo: vaga)
        model.motivo = .violenciaMulher
        model.conteudo = .textoVaga
        #expect(!model.avisaPoucaGente)
        await model.denunciar()
        #expect(api.denuncias.last?.vagaID == vaga)
        #expect(api.denuncias.last?.chamadaID == nil)

        let outro = try await modelo(api, chamadaID: chamada, vagaDoConteudo: vaga)
        outro.motivo = .violenciaMulher
        outro.conteudo = .recadoChamada
        #expect(outro.avisaPoucaGente)
        await outro.denunciar()
        #expect(api.denuncias.last?.chamadaID == chamada)
        #expect(api.denuncias.last?.vagaID == nil)
    }

    @Test("Denúncia de foto pelo motivo com prazo leva o foto_id que a tela mostrou")
    func fotoComPrazo() async throws {
        let api = api(urgente: true)
        let model = try await modelo(api, comFoto: true)
        model.motivo = .conteudoIntimo
        model.conteudo = .fotoPerfil
        model.papelIntimo = .vitima
        await model.denunciar()
        #expect(api.denuncias.last?.midiaID == fotoDaCasa)
    }

    @Test("Foto denunciada por motivo comum: a idade é perguntada e vai, com a chave ligada", arguments: [true, false])
    func idadeNaFotoComum(ligada: Bool) async throws {
        let api = api(urgente: ligada)
        let model = try await modelo(api, comFoto: true)
        model.motivo = .assedio
        #expect(!model.perguntaIdade)
        model.sobreAFoto = true
        #expect(model.perguntaIdade == ligada)
        model.pareceMenor = .sim
        await model.denunciar()
        #expect(api.denuncias.last?.pareceMenor == (ligada ? .sim : nil))
        #expect(model.avisouDeMenor == ligada)
    }

    @Test("Abrir a folha e o bloqueio não pede a configuração; sem leitura na sessão, as telas são as de sempre")
    func semPedidoNovo() async throws {
        let api = api(urgente: true, aceite: true)
        let model = try await modelo(api)
        let bloqueados = BloqueiosViewModel(api: api)
        await bloqueados.lerRecursos()
        #expect(model.urgenteLigada && bloqueados.mostraRegraDoBloqueio)
        #expect(api.pedidosDeConfiguracao == 0)
    }

    @Test("A leitura que chega com a folha aberta e o relato escrito põe os motivos com prazo no fim, sem perder nada")
    func leituraChegaComAFolhaAberta() async throws {
        let api = api(urgente: true)
        api.semLeituraNaSessao = true
        api.semConfiguracao = true
        let model = try await modelo(api)
        model.motivo = .outro
        #expect(model.motivos == MotivoDenuncia.comuns)
        let folha = Task { await model.acompanharRecursos(intervalo: .milliseconds(10)) }
        for _ in 0..<100 where api.pedidosDeConfiguracao < 2 { try await Task.sleep(for: .milliseconds(10)) }
        #expect(model.motivos == MotivoDenuncia.comuns, "leitura que falha não muda nada")
        api.semConfiguracao = false
        await folha.value
        #expect(model.motivos == MotivoDenuncia.comuns + MotivoDenuncia.urgentes)
        #expect(model.motivo == .outro)
        #expect(model.relato == relato)
        await model.lerRecursos()
        #expect(model.motivos == MotivoDenuncia.urgentes + MotivoDenuncia.comuns, "na abertura seguinte, a ordem de sempre")
    }

    @Test("O atalho dos canais do 180 não some quando a chave chega com a folha aberta: vai para o fim")
    func atalhoDosCanaisChegaDepois() async throws {
        let api = api(urgente: true)
        let naAbertura = try await modelo(api)
        #expect(naAbertura.atalhoDosCanaisNoTopo && !naAbertura.atalhoDosCanaisNoFim)
        api.semLeituraNaSessao = true
        let depois = try await modelo(api)
        await depois.acompanharRecursos(intervalo: .milliseconds(10))
        #expect(!depois.atalhoDosCanaisNoTopo && depois.atalhoDosCanaisNoFim)
        depois.motivo = .assedio
        await depois.denunciar()
        #expect(depois.atalhoDosCanaisNoTopo, "a confirmação traz o atalho junto do 180, como sempre")
    }

    @Test("Chave desligada na leitura que chega depois: a folha não muda")
    func leituraDesligadaNaoMuda() async throws {
        let api = api()
        api.semLeituraNaSessao = true
        let model = try await modelo(api)
        await model.acompanharRecursos(intervalo: .milliseconds(10))
        #expect(model.motivos == MotivoDenuncia.comuns)
        #expect(!model.chegouComAFolhaAberta && !model.urgenteLigada)
    }

    @Test("Com a leitura presa, abrir não espera e a denúncia comum sai sem erro")
    func leituraPresa() async throws {
        let api = api(urgente: true)
        api.semLeituraNaSessao = true
        api.configuracaoPresa = true
        let antes = ContinuousClock.now
        let model = try await modelo(api)
        #expect(ContinuousClock.now - antes < .seconds(1))
        #expect(model.motivos == MotivoDenuncia.comuns)
        model.motivo = .assedio
        await model.denunciar()
        #expect(model.protocolo != nil)
        #expect(model.erroDenuncia == nil)
    }

    @Test("A regra do bloqueio só vai quando a frase apareceu", arguments: [true, false])
    func aceite(comAFrase: Bool) async throws {
        let api = api(aceite: true)
        let model = try await modelo(api)
        #expect(model.mostraRegraDoBloqueio)
        await model.bloquear(comAFrase: comAFrase)
        #expect(model.bloqueado)
        #expect(api.regrasRecebidas == [comAFrase ? "2026-12-27" : nil])
    }

    @Test("O aviso do turno e a frase seguem a mesma chave do servidor: sem leitura, desligada e ligada", arguments: [
        (false, true, false), (true, false, false), (true, true, true),
    ])
    func folhaDoBloqueio(leu: Bool, ligada: Bool, folha: Bool) async throws {
        let api = api(aceite: ligada)
        api.semConfiguracao = !leu
        let model = try await modelo(api)
        let primeira = await model.folhaDeBloqueio()
        #expect((primeira != nil) == folha, "primeiro bloqueio")
        let casa = try await casa(api)
        _ = try await api.base.bloquear(Alvo(casa))
        let item = try #require(try await api.bloqueios().first)
        #expect((await BloqueiosViewModel(api: api).folhaDeBloqueio(de: item) != nil) == folha, "bloquear de novo")
    }

    @Test("Bloquear de novo, na lista de bloqueados, segue a mesma chave", arguments: [true, false])
    func deNovo(ligada: Bool) async throws {
        let api = api(aceite: ligada)
        let casa = try await casa(api)
        _ = try await api.base.bloquear(Alvo(casa))
        let item = try #require(try await api.bloqueios().first)
        let model = BloqueiosViewModel(api: api)
        await model.lerRecursos()
        #expect(model.mostraRegraDoBloqueio == ligada)
        await model.bloquearDeNovo(item, comAFrase: model.mostraRegraDoBloqueio)
        #expect(api.regrasRecebidas == [ligada ? "2026-12-27" : nil])
    }
}
