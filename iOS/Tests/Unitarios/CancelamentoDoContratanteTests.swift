import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private final class RelogioDeTeste: Relogio, @unchecked Sendable {
    private let trava = NSLock()
    private var _agora: Date
    init(_ agora: Date) { _agora = agora }
    var agora: Date { trava.withLock { _agora } }
    func avancar(para instante: Date) { trava.withLock { _agora = instante } }
}

private final class Aviso: @unchecked Sendable {
    private let trava = NSLock()
    private var valor = false
    var marcado: Bool { trava.withLock { valor } }
    func marcar() { trava.withLock { valor = true } }
}

private final class Passos: @unchecked Sendable {
    private let trava = NSLock()
    private var valores: [TimeInterval] = []
    var todos: [TimeInterval] { trava.withLock { valores } }
    func anotar(_ passo: TimeInterval) { trava.withLock { valores.append(passo) } }
}

private actor Vistos {
    private(set) var vaga: [Bool] = []
    private(set) var posicao: [Bool] = []
    var quantos: Int { vaga.count }
    func anotar(vaga: Bool, posicao: Bool) {
        self.vaga.append(vaga)
        self.posicao.append(posicao)
    }
}

private actor Contador {
    private(set) var valor = 0
    func somar() { valor += 1 }
}

private actor FilaDeAcoesMemoria: FilaDeAcoes {
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws { try await remover(id: acao.id) }
    func recusadas() -> [AcaoRecusada] { [] }

    var itens: [AcaoPendente] = []
    func enfileirar(_ acao: AcaoPendente) throws { itens.append(acao) }
    func pendentes() throws -> [AcaoPendente] { itens }
    func remover(id: UUID) throws { itens.removeAll { $0.id == id } }
    func limpar() throws { itens.removeAll() }
}

/// `cancelar_posicao` sem rede, com o resto do dublê respondendo: é o que a fila offline precisa.
private final class ApiSemRedeNoCancelamento: ApiClienteEncaminhador, @unchecked Sendable {
    override func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento { throw ErroDaApi(codigo: .semRede) }
    override func cancelarVaga(id: UUID, motivo: String) async throws -> VagaCancelada { throw ErroDaApi(codigo: .semRede) }
}

/// Dublê com erro específico no cancelamento para testar respostas da API (422 motivo, 409 etc.).
private final class ApiComErroNoCancelamento: ApiClienteEncaminhador, @unchecked Sendable {
    let erroParaLancar: ErroDaApi
    init(base: ApiClienteEmMemoria, erro: ErroDaApi) {
        self.erroParaLancar = erro
        super.init(base: base)
    }
    override func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento { throw erroParaLancar }
    override func cancelarVaga(id: UUID, motivo: String) async throws -> VagaCancelada { throw erroParaLancar }
}

/// Fila que armazena e remove recusas para testar recusa definitiva e aviso dismissível.
private actor FilaComRecusaMemoria: FilaDeAcoes {
    private var itens: [AcaoPendente] = []
    private var listaRecusadas: [AcaoRecusada] = []

    func enfileirar(_ acao: AcaoPendente) throws { itens.append(acao) }
    func pendentes() throws -> [AcaoPendente] { itens }
    func remover(id: UUID) throws { itens.removeAll { $0.id == id } }
    func limpar() throws {
        itens.removeAll()
        listaRecusadas.removeAll()
    }

    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws {
        try remover(id: acao.id)
        listaRecusadas.append(AcaoRecusada(acao: acao, codigo: codigo))
    }

    func recusadas() async throws -> [AcaoRecusada] {
        listaRecusadas
    }

    func reconhecerRecusa(id: UUID) async throws {
        listaRecusadas.removeAll { $0.id == id }
    }
}

private let hora: TimeInterval = 3_600
private let agoraDoTeste = Date(timeIntervalSince1970: 1_800_000_000)

/// A casa do dublê com uma vaga de duas posições, uma delas confirmada, e o view model lendo o painel.
@MainActor
private struct Cena {
    let api: any ApiCliente
    let base: ApiClienteEmMemoria
    let relogio: RelogioDeTeste
    let viewModel: AcompanhamentoViewModel
    let mudancas: Contador
    let fila: FilaDeAcoesMemoria
    let casaID: UUID
    let vagaID: UUID
    let posicaoID: UUID
    let inicio: Date

    static func montar(emHoras horas: Double = 30, semRede: Bool = false) async throws -> Cena {
        let relogio = RelogioDeTeste(agoraDoTeste)
        let base = ApiClienteEmMemoria(cenario: .contratante, relogio: relogio)
        let api: any ApiCliente = semRede ? ApiSemRedeNoCancelamento(base: base) : base
        let casa = try #require(try await base.meusEstabelecimentos().first)
        let funcao = try #require(try await base.funcoes().first)
        let inicio = agoraDoTeste.addingTimeInterval(horas * hora)
        let vagaID = try await base.publicarVaga(PublicacaoVaga(
            estabelecimentoID: casa.id, funcaoID: funcao.id,
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * hora)),
            local: "CLS 405, Asa Sul, Brasília - DF", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997), valor: Dinheiro(centavos: 12000),
            posicoes: 2, inclusos: Inclusos(refeicao: true, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", chave: UUID()
        )).vagaID
        let candidatura = try await base.candidatar(vagaID: vagaID)
        let mudancas = Contador()
        let fila = FilaDeAcoesMemoria()
        let viewModel = AcompanhamentoViewModel(
            api: api, estabelecimentoID: casa.id, agora: { relogio.agora }, fila: fila, aoMudar: { await mudancas.somar() }
        )
        await viewModel.carregar()
        return Cena(
            api: api, base: base, relogio: relogio, viewModel: viewModel, mudancas: mudancas, fila: fila, casaID: casa.id,
            vagaID: vagaID, posicaoID: try #require(candidatura.posicaoID), inicio: inicio
        )
    }

    func vaga() throws -> VagaNoPainel { try #require(viewModel.vaga(id: vagaID)) }
    func turno() throws -> TurnoAcompanhado {
        let vaga = try vaga()
        return TurnoAcompanhado(vaga: vaga.vaga, posicao: try #require(vaga.posicoes.first { $0.id == posicaoID }))
    }
}

/// Cancelamento com motivo pelo contratante (#20): a posição no painel do turno e a vaga em Minhas vagas.
@MainActor
@Suite struct CancelamentoDoContratanteTests {
    @Test func soAPosicaoConfirmadaAntesDoFimPodeSerCancelada() async throws {
        let cena = try await Cena.montar()
        #expect(cena.viewModel.podeCancelar(try cena.turno()))
        #expect(cena.viewModel.podeCancelarVaga(try cena.vaga()))
        let aberta = try #require(try cena.vaga().posicoes.first { $0.estado == .aberta })
        #expect(!cena.viewModel.podeCancelar(TurnoAcompanhado(vaga: try cena.vaga().vaga, posicao: aberta)))

        cena.relogio.avancar(para: cena.inicio.addingTimeInterval(5 * hora))
        #expect(!cena.viewModel.podeCancelar(try cena.turno()))
        #expect(!cena.viewModel.podeCancelarVaga(try cena.vaga()))
        #expect(cena.viewModel.criarCancelamento(de: try cena.turno()) == nil)
        #expect(cena.viewModel.criarCancelamento(da: try cena.vaga()) == nil)
    }

    @Test("Com a tela aberta, a vaga deixa de ser cancelável no início dela e a posição no fim do turno, e não antes")
    func cancelarSomeSozinho() async throws {
        let cena = try await Cena.montar()
        let turno = try cena.turno()
        let vaga = try cena.vaga()
        let relogio = cena.relogio
        let inicio = vaga.vaga.periodo.inicio
        let fim = vaga.vaga.periodo.fim
        relogio.avancar(para: inicio.addingTimeInterval(-10))
        // O instante anterior e o da hora, para o início e para o fim.
        let instantes = [inicio.addingTimeInterval(-1), inicio, fim.addingTimeInterval(-1), fim]
        let vistos = Vistos()

        await Task {
            await cena.viewModel.acompanharORelogio(dormir: { _ in
                // A cada volta a tela já foi relida no instante anterior: anota o que ela vale e passa ao próximo.
                let passo = await vistos.quantos
                await vistos.anotar(vaga: cena.viewModel.podeCancelarVaga(vaga), posicao: cena.viewModel.podeCancelar(turno))
                if passo < instantes.count { relogio.avancar(para: instantes[passo]) }
                else { withUnsafeCurrentTask { $0?.cancel() } }
            })
        }.value

        // Começo, início - 1 s, início, fim - 1 s e fim.
        #expect(await vistos.vaga == [true, true, false, false, false])
        #expect(await vistos.posicao == [true, true, true, true, false])
    }

    @Test("Cada releitura do relógio avisa a tela")
    func releituraAvisa() async throws {
        let cena = try await Cena.montar()
        let turno = try cena.turno()
        let vaga = try cena.vaga()
        let daVaga = Aviso()
        let daPosicao = Aviso()
        withObservationTracking { _ = cena.viewModel.podeCancelarVaga(vaga) } onChange: { daVaga.marcar() }
        withObservationTracking { _ = cena.viewModel.podeCancelar(turno) } onChange: { daPosicao.marcar() }

        cena.viewModel.conferirORelogio()

        #expect(daVaga.marcado && daPosicao.marcado, "sem o aviso a tela não se redesenha")
    }

    @Test("A espera acorda na hora do início da vaga, e não só no passo de 30 s")
    func acordaNaHora() async throws {
        let cena = try await Cena.montar()
        cena.relogio.avancar(para: cena.inicio.addingTimeInterval(-7))
        let passos = Passos()

        await Task {
            await cena.viewModel.acompanharORelogio(dormir: { passo in
                passos.anotar(passo)
                withUnsafeCurrentTask { $0?.cancel() }
            })
        }.value

        #expect(passos.todos == [7])
    }

    @Test func folhaDaPosicaoNaoFalaEmFaltaEAplicaOCancelamentoNaHora() async throws {
        let cena = try await Cena.montar(emHoras: 10)
        let folha = try #require(cena.viewModel.criarCancelamento(de: try cena.turno()))
        #expect(folha.lado == .contratante)
        #expect(!folha.contaComoFalta)
        #expect(folha.aviso.hasPrefix("Faltam 10 h para o início."))
        #expect(folha.aviso.contains("Não conta como falta para o profissional."))
        #expect(!folha.podeConfirmar)

        folha.motivo = .movimentoMenor
        await folha.confirmar()

        guard case let .concluido(.posicao(resultado)) = folha.estado else { Issue.record("esperava posição cancelada: \(folha.estado)"); return }
        #expect(!resultado.falta)
        #expect(resultado.reaberta)
        // O painel da tela já mostra a posição cancelada e a nova aberta, antes da releitura.
        #expect(cena.viewModel.resultado == .posicaoCancelada(reaberta: true))
        let posicoes = try cena.vaga().posicoes
        #expect(posicoes.first { $0.id == cena.posicaoID }?.estado == .cancelada)
        #expect(posicoes.filter { $0.estado == .aberta }.count == 2)
        #expect(!cena.viewModel.podeCancelar(try cena.turno()))

        await cena.viewModel.releituraAposCancelamento?.value
        #expect(await cena.mudancas.valor == 1)
        let relida = try cena.vaga()
        let cancelada = try #require(relida.posicoes.first { $0.id == cena.posicaoID })
        #expect(cancelada.estado == .cancelada)
        #expect(cancelada.cancelamento?.causa == .estabelecimento)
        #expect(cancelada.cancelamento?.falta == false)
        #expect(cancelada.cancelamento?.motivo == "Movimento menor que o esperado")
    }

    @Test func depoisDoInicioAPosicaoNaoReabreEOAvisoDizTurnoDescoberto() async throws {
        let cena = try await Cena.montar(emHoras: 2)
        cena.relogio.avancar(para: cena.inicio.addingTimeInterval(hora))
        let folha = try #require(cena.viewModel.criarCancelamento(de: try cena.turno()))
        #expect(folha.aviso.hasPrefix("O turno já começou."))
        #expect(folha.aviso.contains("o turno fica descoberto"))
        folha.motivo = .problemaNoLocal
        await folha.confirmar()
        #expect(cena.viewModel.resultado == .posicaoCancelada(reaberta: false))
        #expect(TextosDoAcompanhamento.resultado(.posicaoCancelada(reaberta: false)).contains("O turno ficou descoberto"))
        #expect(try cena.vaga().posicoes.filter { $0.estado == .aberta }.count == 1)
    }

    @Test func cancelarAVagaFechaTodasAsPosicoesEMoveAVagaParaEncerradas() async throws {
        let cena = try await Cena.montar()
        let folha = try #require(cena.viewModel.criarCancelamento(da: try cena.vaga()))
        #expect(folha.aviso.contains("Todas as posições serão canceladas"))
        folha.motivo = .mudancaDePlanos
        folha.detalhes = "O evento foi adiado"
        await folha.confirmar()

        guard case let .concluido(.vaga(cancelada)) = folha.estado else { Issue.record("esperava vaga cancelada: \(folha.estado)"); return }
        #expect(cancelada.estado == .cancelada)
        #expect(cancelada.posicoesCanceladas == 2)
        #expect(cena.viewModel.resultado == .vagaCancelada)
        let vaga = try cena.vaga()
        #expect(vaga.estado == .cancelada)
        #expect(vaga.posicoes.allSatisfy { $0.estado == .cancelada })
        #expect(!vaga.alertaVagaVazia)
        #expect(!cena.viewModel.podeCancelarVaga(vaga))

        await cena.viewModel.releituraAposCancelamento?.value
        let relida = try cena.vaga()
        #expect(relida.estado == .cancelada)
        #expect(relida.posicoes.first { $0.id == cena.posicaoID }?.cancelamento?.motivo == "O evento ou o turno mudou: O evento foi adiado")
        // Minhas vagas classifica a vaga cancelada como encerrada (critério 2).
        let lista = MinhasVagasViewModel(api: cena.api, estabelecimentoID: cena.casaID, nomeEstabelecimento: "Casa", agora: { agoraDoTeste })
        await lista.carregar()
        #expect(lista.vagas(na: .encerradas).map(\.vaga.id) == [cena.vagaID])
        // A vaga das fixtures do dublê continua em Próximas; só a cancelada saiu de lá.
        #expect(!lista.vagas(na: .proximas).contains { $0.vaga.id == cena.vagaID })
    }

    @Test func semRedeOCancelamentoEntraNaFilaEATelaNaoOfereceDeNovo() async throws {
        let cena = try await Cena.montar(semRede: true)
        let folha = try #require(cena.viewModel.criarCancelamento(de: try cena.turno()))
        folha.motivo = .posicaoPreenchidaFora
        await folha.confirmar()

        #expect(folha.estado == .concluido(.naFila))
        #expect(cena.viewModel.resultado == .cancelamentoNaFila)
        #expect(!cena.viewModel.podeCancelar(try cena.turno()))
        // A posição continua confirmada no painel: quem a cancela é o reenvio.
        #expect(try cena.turno().posicao.estado == .confirmada)
        let acao = try #require(await cena.fila.itens.first)
        #expect(acao.tipo == .cancelamentoPosicao)
        #expect(acao.alvoID == cena.posicaoID)
        #expect(acao.motivo == "A posição foi preenchida de outra forma")

        // A tela reaberta lê a fila e segue sem oferecer; o reenvio cancela no servidor e esvazia a fila.
        let reaberto = AcompanhamentoViewModel(api: cena.api, estabelecimentoID: cena.casaID, agora: { cena.relogio.agora }, fila: cena.fila)
        await reaberto.carregar()
        #expect(!reaberto.podeCancelar(try cena.turno()))
        await SincronizadorAcoes(fila: cena.fila, api: cena.base).sincronizar()
        #expect(await cena.fila.itens.isEmpty)
        await reaberto.carregar()
        #expect(reaberto.vaga(id: cena.vagaID)?.posicoes.first { $0.id == cena.posicaoID }?.estado == .cancelada)
    }

    @Test func vagaSemRedeEntraNaFilaComoCancelamentoDeVaga() async throws {
        let cena = try await Cena.montar(semRede: true)
        let folha = try #require(cena.viewModel.criarCancelamento(da: try cena.vaga()))
        folha.motivo = .movimentoMenor
        await folha.confirmar()
        #expect(folha.estado == .concluido(.naFila))
        #expect(!cena.viewModel.podeCancelarVaga(try cena.vaga()))
        let acao = try #require(await cena.fila.itens.first)
        #expect(acao.tipo == .cancelamentoVaga)
        #expect(acao.alvoID == cena.vagaID)
        await SincronizadorAcoes(fila: cena.fila, api: cena.base).sincronizar()
        #expect(await cena.fila.itens.isEmpty)
        await cena.viewModel.carregar()
        #expect(try cena.vaga().estado == .cancelada)
    }

    @Test func posicaoJaCanceladaNoServidorRecebeMensagemPropria() async throws {
        let cena = try await Cena.montar()
        _ = try await cena.base.cancelarPosicao(id: cena.posicaoID, motivo: "Cancelada por outro membro")
        let conta = try await cena.base.minhaConta()
        await cena.base.definirContaParaTeste(Conta(id: UUID(), perfil: conta.perfil, nome: conta.nome,
            telefone: conta.telefone, email: conta.email, nascimento: conta.nascimento, estado: conta.estado))
        let folha = try #require(cena.viewModel.criarCancelamento(de: try cena.turno()))
        folha.motivo = .movimentoMenor
        await folha.confirmar()
        #expect(folha.estado == .falha(TextosDoCancelamento.posicaoNaoCancelavel))
        #expect(cena.viewModel.resultado == nil)
    }

    // MARK: - Lacunas fechadas (Casos 1, 3 e 8)

    @Test func cancelamentoOfflineDoContratanteAvisaEnvioQuandoVoltarEMarcaPendente() async throws {
        let cena = try await Cena.montar(semRede: true)
        let folha = try #require(cena.viewModel.criarCancelamento(de: try cena.turno()))
        folha.motivo = .movimentoMenor
        await folha.confirmar()

        #expect(folha.estado == .concluido(.naFila))
        #expect(TextosDoCancelamento.desfecho(.naFila, lado: .contratante) == "Sem conexão. O cancelamento será enviado quando a internet voltar.")
        #expect(cena.viewModel.resultado == .cancelamentoNaFila)
        #expect(TextosDoAcompanhamento.resultado(try #require(cena.viewModel.resultado)) == "Sem conexão. O cancelamento será enviado quando a internet voltar.")
        #expect(!cena.viewModel.podeCancelar(try cena.turno()))
        #expect(try cena.turno().posicao.estado == .confirmada)

        let acao = try #require(await cena.fila.itens.first)
        #expect(acao.tipo == .cancelamentoPosicao)
        #expect(acao.alvoID == cena.posicaoID)
    }

    @Test func erro422MotivoNoContratanteExibeAvisoDoFiltroEMantemConfirmarHabilitado() async throws {
        let relogio = RelogioDeTeste(agoraDoTeste)
        let base = ApiClienteEmMemoria(cenario: .contratante, relogio: relogio)
        let erroRecusa = ErroDaApi(codigo: .campoInvalido, detalhes: "motivo")
        let api = ApiComErroNoCancelamento(base: base, erro: erroRecusa)
        let casa = try #require(try await base.meusEstabelecimentos().first)
        let funcao = try #require(try await base.funcoes().first)
        let inicio = agoraDoTeste.addingTimeInterval(30 * hora)
        let vagaID = try await base.publicarVaga(PublicacaoVaga(
            estabelecimentoID: casa.id, funcaoID: funcao.id,
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * hora)),
            local: "CLS 405, Asa Sul, Brasília - DF", regiaoAdministrativa: "Plano Piloto",
            ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997), valor: Dinheiro(centavos: 12000),
            posicoes: 2, inclusos: Inclusos(refeicao: true, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", chave: UUID()
        )).vagaID
        let candidatura = try await base.candidatar(vagaID: vagaID)
        let fila = FilaDeAcoesMemoria()
        let viewModel = AcompanhamentoViewModel(
            api: api, estabelecimentoID: casa.id, agora: { relogio.agora }, fila: fila
        )
        await viewModel.carregar()
        let vaga = try #require(viewModel.vaga(id: vagaID))
        let posicao = try #require(vaga.posicoes.first { $0.id == candidatura.posicaoID })
        let turno = TurnoAcompanhado(vaga: vaga.vaga, posicao: posicao)

        let folha = try #require(viewModel.criarCancelamento(de: turno))
        folha.motivo = .movimentoMenor
        await folha.confirmar()

        #expect(folha.estado == .falha(TextosDeRecusa.enviar))
        #expect(TextosDeRecusa.enviar == "Este texto não pode ser enviado. Se tiver telefone, e-mail, link ou Pix, tire e tente de novo. Se você acha que é um engano, escreva para suporte@frilabr.com, e uma pessoa da equipe confere.")
        #expect(folha.podeConfirmar)
        #expect(viewModel.resultado == nil)
    }

    @Test func recusaDefinitivaDeCancelamentoOfflineSaiDaFilaEntraEmRecusasEFicaDismissivel() async throws {
        let relogio = RelogioDeTeste(agoraDoTeste)
        let base = ApiClienteEmMemoria(cenario: .contratante, relogio: relogio)
        let erroDefinitivo = ErroDaApi(codigo: .posicaoNaoCancelavel)
        let api = ApiComErroNoCancelamento(base: base, erro: erroDefinitivo)
        let casa = try #require(try await base.meusEstabelecimentos().first)
        let fila = FilaComRecusaMemoria()

        let posicaoID = UUID()
        let turnoID = UUID()
        let conta = try await base.minhaConta().id
        let acao = AcaoPendente(
            tipo: .cancelamentoPosicao,
            turnoID: turnoID,
            contaID: conta,
            instanteDoToque: relogio.agora,
            chave: UUID(),
            alvoID: posicaoID,
            motivo: "Movimento menor que o esperado"
        )
        try await fila.enfileirar(acao)
        #expect(try await fila.pendentes().count == 1)
        #expect(try await fila.recusadas().isEmpty)

        // Sincronizador tenta enviar a ação e recebe erro 409 definitivo (recusaDefinitivaDeCancelamento).
        let sincronizador = SincronizadorAcoes(fila: fila, api: api)
        await sincronizador.sincronizar()

        // 1. Ação sai da fila de pendentes
        #expect(try await fila.pendentes().isEmpty)

        // 2. Ação entra nas recusadas da fila com a mensagem correspondente
        let recusadasNaFila = try await fila.recusadas()
        #expect(recusadasNaFila.count == 1)
        let recusa = try #require(recusadasNaFila.first)
        #expect(recusa.id == acao.id)
        #expect(recusa.turnoID == turnoID)
        #expect(recusa.tipo == .cancelamentoPosicao)
        #expect(recusa.codigo == .posicaoNaoCancelavel)
        #expect(TextosDaFila.texto(recusa) == TextosDoCancelamento.posicaoNaoCancelavel)

        // 3. ViewModel carrega as recusas para exibição na tela
        let viewModel = AcompanhamentoViewModel(
            api: api, estabelecimentoID: casa.id, agora: { relogio.agora }, fila: fila
        )
        await viewModel.carregarRecusasDaFila(para: turnoID)
        #expect(viewModel.recusasDaFila.count == 1)
        #expect(viewModel.recusasDaFila.first?.id == recusa.id)

        // 4. Aviso dismissível: ao fechar pela tela, sai de recusasDaFila e é reconhecido na fila
        await viewModel.fecharAvisoDaFila(id: recusa.id)
        #expect(viewModel.recusasDaFila.isEmpty)
        #expect(try await fila.recusadas().isEmpty)
    }
}
