import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private let instante = Date(timeIntervalSince1970: 1_800_000_000)

/// Fila que não consegue gravar.
private actor FilaSemGravacao: FilaDeAcoes {
    struct Falha: Error {}
    func enfileirar(_ acao: AcaoPendente) throws { throw Falha() }
    func pendentes() throws -> [AcaoPendente] { [] }
    func remover(id: UUID) throws {}
    func limpar() throws {}
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {}
    func recusadas() -> [AcaoRecusada] { [] }
}

/// Fila que já tem o item e não consegue gravar de novo.
private actor FilaQueNaoRegrava: FilaDeAcoes {
    struct Falha: Error {}
    private let guardada: AcaoPendente
    init(_ guardada: AcaoPendente) { self.guardada = guardada }
    func enfileirar(_ acao: AcaoPendente) throws { throw Falha() }
    func pendentes() throws -> [AcaoPendente] { [guardada] }
    func remover(id: UUID) throws {}
    func limpar() throws {}
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {}
    func recusadas() -> [AcaoRecusada] { [] }
}

/// A credencial deixa de ser lida e volta.
private final class LeitorQueFalha: LeitorDaSessao, @unchecked Sendable {
    private let base: ApiClienteEmMemoria
    private let trava = NSLock()
    private var valor = false
    var falhando: Bool {
        get { trava.withLock { valor } }
        set { trava.withLock { valor = newValue } }
    }

    init(_ base: ApiClienteEmMemoria) { self.base = base }
    func sessaoDaAcao() -> LeituraDaSessao { falhando ? .ilegivel : base.sessaoDaAcao() }
}

private final class ChavesEnviadas: @unchecked Sendable {
    private let trava = NSLock()
    private var anotadas: [UUID] = []
    var lista: [UUID] { trava.withLock { anotadas } }
    func anotar(_ chave: UUID) { trava.withLock { anotadas.append(chave) } }
}

private struct CasaComPublicacao {
    let api: ApiClienteEmMemoria
    let conta: UUID
    let estabelecimento: Estabelecimento
    let funcoes: [Funcao]
    let publicacao: PublicacaoVaga

    static func montar() async throws -> CasaComPublicacao {
        let api = ApiClienteEmMemoria(cenario: .contratante)
        let conta = try await api.minhaConta().id
        let resumo = try #require(try await api.meusEstabelecimentos().first)
        let estabelecimento = try await api.meuEstabelecimento(id: resumo.id)
        let funcoes = try await api.funcoes()
        let publicacao = PublicacaoVaga(
            estabelecimentoID: estabelecimento.id, funcaoID: try #require(funcoes.first).id,
            periodo: try Periodo(inicio: instante.addingTimeInterval(3 * 3_600), fim: instante.addingTimeInterval(7 * 3_600)),
            local: "CLS 405", regiaoAdministrativa: "Plano Piloto", ponto: estabelecimento.ponto,
            valor: Dinheiro(centavos: 12_000), posicoes: 1,
            inclusos: Inclusos(refeicao: false, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", modo: .urgencia, chave: UUID()
        )
        return CasaComPublicacao(api: api, conta: conta, estabelecimento: estabelecimento, funcoes: funcoes, publicacao: publicacao)
    }

    func guardada(contaID: UUID?) -> AcaoPendente {
        AcaoPendente(tipo: .publicacaoVaga, contaID: contaID, instanteDoToque: instante, chave: publicacao.chave,
                     publicacao: publicacao)
    }
}

private func armazenamento() throws -> ArmazenamentoSwiftData {
    ArmazenamentoSwiftData(modelContainer: try PersistenciaFrila.criarContainer(emMemoria: true))
}

private func vagaEncerrada() throws -> VagaNoPainel {
    let periodo = try Periodo(inicio: instante.addingTimeInterval(-10 * 3_600), fim: instante.addingTimeInterval(-6 * 3_600))
    let resumo = VagaResumo(id: UUID(), funcao: "Garçom", local: "Bar da Praia", regiaoAdministrativa: "Asa Sul",
                            periodo: periodo, valor: Dinheiro(centavos: 15_000))
    return VagaNoPainel(vaga: resumo, modo: .urgencia, estado: .encerrada, alertaVagaVazia: false, candidatosPendentes: 0, posicoes: [])
}

private func acaoDeRepublicar(_ vaga: VagaNoPainel, contaID: UUID?) throws -> AcaoPendente {
    let periodo = try Periodo(inicio: instante.addingTimeInterval(3 * 3_600), fim: instante.addingTimeInterval(7 * 3_600))
    return AcaoPendente(tipo: .republicacaoVaga, contaID: contaID, instanteDoToque: instante, chave: UUID(),
                        republicacao: RepublicacaoVaga(vagaID: vaga.vaga.id, periodo: periodo))
}

@Suite("A tela só diz que continua o que está guardado")
@MainActor
struct AfirmacaoDaFilaTests {
    private func folha(
        _ vaga: VagaNoPainel, fila: any FilaDeAcoes, leitor: any LeitorDaSessao,
        republicar: @escaping @Sendable (UUID, Periodo, UUID) async throws -> VagaPublicada
    ) -> RepublicarVagaViewModel {
        RepublicarVagaViewModel(vagaOriginal: vaga, fila: fila, agora: { instante }, leitor: leitor, republicar: republicar)
    }

    @Test("Republicar sem conseguir gravar, com rede, envia direto")
    func semGravarComRede() async throws {
        let modelo = folha(try vagaEncerrada(), fila: FilaSemGravacao(), leitor: ApiClienteEmMemoria()) { _, _, _ in
            VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }

        await modelo.republicar()

        #expect(modelo.resultado != nil)
        #expect(!modelo.mostraAvisoContinuacao)
    }

    @Test("Republicar sem conseguir gravar e sem rede é uma falha, com nova tentativa")
    func semGravarSemRede() async throws {
        let modelo = folha(try vagaEncerrada(), fila: FilaSemGravacao(), leitor: ApiClienteEmMemoria()) { _, _, _ in
            throw ErroDaApi(codigo: .semRede)
        }

        await modelo.republicar()

        #expect(modelo.mensagemErro == TextosRepublicarVaga.erroGenerico)
        #expect(!modelo.mostraAvisoContinuacao)
        #expect(modelo.camposBloqueados)
        #expect(modelo.podeConfirmar)
    }

    @Test("Republicar guardado e sem rede diz que continua")
    func guardadoSemRede() async throws {
        let modelo = folha(try vagaEncerrada(), fila: try armazenamento(), leitor: ApiClienteEmMemoria()) { _, _, _ in
            throw ErroDaApi(codigo: .semRede)
        }
        await modelo.restaurarTentativaPendente()

        await modelo.republicar()

        #expect(modelo.mensagemErro == nil)
        #expect(modelo.mostraAvisoContinuacao)
    }

    @Test("Republicação guardada sem conta volta como não enviada, e ao ser pedida passa a ter dono")
    func republicacaoSemConta() async throws {
        let vaga = try vagaEncerrada()
        let fila = try armazenamento()
        try await fila.enfileirar(try acaoDeRepublicar(vaga, contaID: nil))
        let api = ApiClienteEmMemoria()
        let conta = try await api.minhaConta().id
        let modelo = folha(vaga, fila: fila, leitor: api) { _, _, _ in throw ErroDaApi(codigo: .semRede) }

        await modelo.restaurarTentativaPendente()

        #expect(modelo.republicacaoPendente != nil)
        #expect(!modelo.mostraAvisoContinuacao)

        await modelo.republicar()

        #expect(modelo.mostraAvisoContinuacao)
        #expect(try await fila.pendentes().map(\.contaID) == [conta])
    }

    @Test("Publicação guardada sem conta volta como não enviada, e ao ser pedida passa a ter dono")
    func publicacaoSemConta() async throws {
        let casa = try await CasaComPublicacao.montar()
        let fila = try armazenamento()
        try await fila.enfileirar(casa.guardada(contaID: nil))
        let modelo = PublicarVagaViewModel(estabelecimento: casa.estabelecimento, funcoes: casa.funcoes, fila: fila,
                                           agora: { instante }, leitor: casa.api) { _ in throw ErroDaApi(codigo: .semRede) }

        await modelo.restaurarPublicacaoPendente()

        #expect(modelo.publicacaoPendente != nil)
        #expect(!modelo.mostraAvisoPublicacaoContinua)

        await modelo.publicar()

        #expect(modelo.mostraAvisoPublicacaoContinua)
        #expect(try await fila.pendentes().map(\.contaID) == [casa.conta])
    }

    @Test("Publicação que veio da fila continua na tela se não der para regravar, e o toque seguinte usa a mesma chave")
    func publicacaoDaFilaMantemAChave() async throws {
        let casa = try await CasaComPublicacao.montar()
        let fila = try armazenamento()
        try await fila.enfileirar(casa.guardada(contaID: casa.conta))
        let leitor = LeitorQueFalha(casa.api)
        let enviadas = ChavesEnviadas()
        let modelo = PublicarVagaViewModel(estabelecimento: casa.estabelecimento, funcoes: casa.funcoes, fila: fila,
                                           agora: { instante }, leitor: leitor) { publicacao in
            enviadas.anotar(publicacao.chave)
            return VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }
        await modelo.restaurarPublicacaoPendente()

        leitor.falhando = true
        await modelo.publicar()

        #expect(modelo.publicacaoPendente?.chave == casa.publicacao.chave)
        #expect(modelo.mensagemErro == TextosPublicarVaga.falhaFila)
        #expect(enviadas.lista.isEmpty)

        leitor.falhando = false
        await modelo.publicar()

        #expect(enviadas.lista == [casa.publicacao.chave])
    }

    @Test("Republicação que veio da fila continua na tela se não der para regravar, e o toque seguinte usa a mesma chave")
    func republicacaoDaFilaMantemAChave() async throws {
        let vaga = try vagaEncerrada()
        let api = ApiClienteEmMemoria()
        let guardada = try acaoDeRepublicar(vaga, contaID: try await api.minhaConta().id)
        let fila = try armazenamento()
        try await fila.enfileirar(guardada)
        let leitor = LeitorQueFalha(api)
        let enviadas = ChavesEnviadas()
        let modelo = folha(vaga, fila: fila, leitor: leitor) { _, _, chave in
            enviadas.anotar(chave)
            return VagaPublicada(vagaID: UUID(), posicoes: [UUID()])
        }
        await modelo.restaurarTentativaPendente()

        leitor.falhando = true
        await modelo.republicar()

        #expect(modelo.acaoPendente?.chave == guardada.chave)
        #expect(modelo.mensagemErro == TextosRepublicarVaga.erroGenerico)
        #expect(enviadas.lista.isEmpty)

        leitor.falhando = false
        await modelo.republicar()

        #expect(enviadas.lista == [guardada.chave])
    }

    @Test("Já guardada, não conseguir regravar sem rede não é falha: a republicação continua")
    func republicacaoGuardadaSemRegravar() async throws {
        let vaga = try vagaEncerrada()
        let api = ApiClienteEmMemoria()
        let guardada = try acaoDeRepublicar(vaga, contaID: try await api.minhaConta().id)
        let modelo = folha(vaga, fila: FilaQueNaoRegrava(guardada), leitor: api) { _, _, _ in throw ErroDaApi(codigo: .semRede) }
        await modelo.restaurarTentativaPendente()

        await modelo.republicar()

        #expect(modelo.mensagemErro == nil)
        #expect(modelo.mostraAvisoContinuacao)
    }

    @Test("Já guardada, não conseguir regravar sem rede não é falha: a publicação continua")
    func publicacaoGuardadaSemRegravar() async throws {
        let casa = try await CasaComPublicacao.montar()
        let modelo = PublicarVagaViewModel(estabelecimento: casa.estabelecimento, funcoes: casa.funcoes,
                                           fila: FilaQueNaoRegrava(casa.guardada(contaID: casa.conta)), agora: { instante },
                                           leitor: casa.api) { _ in throw ErroDaApi(codigo: .semRede) }
        await modelo.restaurarPublicacaoPendente()

        await modelo.publicar()

        #expect(modelo.mensagemErro == nil)
        #expect(modelo.mostraAvisoPublicacaoContinua)
    }

    private func cancelamento(_ tipo: TipoAcaoPendente, conta: UUID, alvo: UUID, motivo: String = "Imprevisto pessoal") -> AcaoPendente {
        AcaoPendente(tipo: tipo, contaID: conta, instanteDoToque: instante, chave: UUID(), alvoID: alvo, motivo: motivo)
    }

    @Test("Pega: um segundo cancelamento igual entrar na fila; vale o primeiro",
          arguments: [TipoAcaoPendente.cancelamentoPosicao, .cancelamentoVaga])
    func cancelamentoRepetido(tipo: TipoAcaoPendente) async throws {
        let fila = try armazenamento()
        let (conta, alvo) = (UUID(), UUID())
        let primeiro = cancelamento(tipo, conta: conta, alvo: alvo)
        try await fila.enfileirar(primeiro)

        try await fila.enfileirar(cancelamento(tipo, conta: conta, alvo: alvo, motivo: "Problema de saúde"))

        let pendentes = try await fila.pendentes()
        #expect(pendentes.map(\.id) == [primeiro.id])
        #expect(pendentes.first?.motivo == "Imprevisto pessoal")
    }

    @Test("Guarda: outro alvo, outro tipo ou outra conta entram na fila, e depois da recusa dá para pedir de novo")
    func cancelamentoDiferenteEntra() async throws {
        let fila = try armazenamento()
        let (conta, alvo) = (UUID(), UUID())
        let primeiro = cancelamento(.cancelamentoPosicao, conta: conta, alvo: alvo)
        try await fila.enfileirar(primeiro)

        try await fila.enfileirar(cancelamento(.cancelamentoPosicao, conta: conta, alvo: UUID()))
        try await fila.enfileirar(cancelamento(.cancelamentoVaga, conta: conta, alvo: alvo))
        try await fila.enfileirar(cancelamento(.cancelamentoPosicao, conta: UUID(), alvo: alvo))
        #expect(try await fila.pendentes().count == 4)

        try await fila.recusar(primeiro, codigo: .posicaoNaoCancelavel)
        let novo = cancelamento(.cancelamentoPosicao, conta: conta, alvo: alvo)
        try await fila.enfileirar(novo)
        #expect(try await fila.pendentes().contains { $0.id == novo.id })
    }

    @Test("Cancelamento guardado sem conta não impede pedir de novo", arguments: [true, false])
    func cancelamentoSemConta(comConta: Bool) async throws {
        let fila = try armazenamento()
        let posicaoID = UUID()
        try await fila.enfileirar(AcaoPendente(tipo: .cancelamentoPosicao, contaID: comConta ? UUID() : nil, instanteDoToque: instante,
                                              chave: UUID(), alvoID: posicaoID, motivo: "Imprevisto pessoal"))

        let pendente = await CancelamentoViewModel.pendenteNaFila(fila, alvo: .posicao(id: posicaoID, turnoID: nil))

        #expect(pendente == comConta)
    }
}
