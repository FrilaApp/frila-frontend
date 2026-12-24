import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private struct RelogioFixo: Relogio {
    let agora: Date
    init(_ agora: Date) { self.agora = agora }
}

private actor FilaDeAcoesMemoria: FilaDeAcoes {
    func recusar(_ acao: AcaoPendente, codigo: CodigoErroAPI) async throws { try await remover(id: acao.id) }
    func recusadas() -> [AcaoRecusada] { [] }

    var itens: [AcaoPendente] = []
    var falhar = false

    func enfileirar(_ acao: AcaoPendente) throws {
        if falhar { throw ErroDaApi(codigo: .desconhecido) }
        itens.append(acao)
    }

    func pendentes() throws -> [AcaoPendente] { itens }
    func remover(id: UUID) throws { itens.removeAll { $0.id == id } }
    func limpar() throws { itens.removeAll() }
    func fazerFalhar() { falhar = true }
}

/// Guarda o motivo que chegou e devolve o que o teste mandar.
private final class ChamadaEspiada: @unchecked Sendable {
    private let trava = NSLock()
    private var _motivos: [String] = []
    var resposta: Result<DesfechoDoCancelamento, ErroDaApi>
    init(_ resposta: Result<DesfechoDoCancelamento, ErroDaApi>) { self.resposta = resposta }
    var motivos: [String] { trava.withLock { _motivos } }
    func executar(_ motivo: String) throws -> DesfechoDoCancelamento {
        trava.withLock { _motivos.append(motivo) }
        return try resposta.get()
    }
}

/// O aviso da folha e o motivo obrigatório (#20, critérios 1 e 3), com relógio injetado.
@MainActor
@Suite struct CancelamentoViewModelTests {
    private let agora = Date(timeIntervalSince1970: 1_790_000_000)
    private let posicaoID = UUID()
    private let turnoID = UUID()

    private func periodo(inicioEm horas: Double) throws -> Periodo {
        let inicio = agora.addingTimeInterval(horas * 3600)
        return try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(6 * 3600))
    }

    private func modelo(
        lado: LadoDoCancelamento = .profissional,
        alvo: AlvoDoCancelamento? = nil,
        inicioEm horas: Double,
        fila: (any FilaDeAcoes)? = nil,
        resposta: Result<DesfechoDoCancelamento, ErroDaApi> = .success(.posicao(ResultadoCancelamento(posicaoID: UUID(), falta: false, reaberta: true, novaPosicaoID: UUID()))),
        aoConcluir: @escaping @MainActor (DesfechoDoCancelamento) -> Void = { _ in }
    ) throws -> (CancelamentoViewModel, ChamadaEspiada) {
        let chamada = ChamadaEspiada(resposta)
        let viewModel = CancelamentoViewModel(
            lado: lado, alvo: alvo ?? .posicao(id: posicaoID, turnoID: turnoID), periodo: try periodo(inicioEm: horas),
            relogio: RelogioFixo(agora), fila: fila,
            executar: { try chamada.executar($0) }, aoConcluir: aoConcluir
        )
        return (viewModel, chamada)
    }

    // MARK: Quem lê o motivo

    @Test func soQuemDesisteDoTurnoEAvisadoDeQueACasaVeOMotivo() throws {
        #expect(try modelo(inicioEm: 48).0.avisoDeQuemLe
            == "A casa vê o motivo que você escolher e o que você escrever. Se for assédio, ameaça ou medo, escolha \"Imprevisto pessoal\", não escreva detalhes e conte o caso em Denunciar.")
        #expect(try modelo(lado: .contratante, inicioEm: 48).0.avisoDeQuemLe == nil)
    }

    // MARK: Aviso pela antecedência (critério 1)

    @Test func profissionalAMenosDe24HorasAvisaQueContaComoFalta() throws {
        let (viewModel, _) = try modelo(inicioEm: 10)
        #expect(viewModel.contaComoFalta)
        #expect(viewModel.vaiReabrir)
        #expect(viewModel.aviso.hasPrefix("Faltam 10 h para o início."))
        #expect(viewModel.aviso.contains("conta como falta na sua taxa de comparecimento"))
        #expect(viewModel.aviso.contains("A vaga volta a ser oferecida a outros profissionais."))
    }

    @Test func profissionalAMaisDe24HorasAvisaQueNaoAfetaATaxa() throws {
        let (viewModel, _) = try modelo(inicioEm: 30)
        #expect(!viewModel.contaComoFalta)
        #expect(viewModel.aviso.hasPrefix("Faltam 30 h para o início."))
        #expect(viewModel.aviso.contains("não afeta sua taxa de comparecimento"))
        #expect(!viewModel.aviso.contains("conta como falta"))
    }

    @Test func exatamente24HorasNaoContaComoFalta() throws {
        let (viewModel, _) = try modelo(inicioEm: 24)
        #expect(!viewModel.contaComoFalta)
        #expect(viewModel.aviso.hasPrefix("Faltam 24 h para o início."))
    }

    @Test func horasSaoInteirasParaBaixoEMenosDeUmaHoraTemTextoProprio() throws {
        let (meiaHora, _) = try modelo(inicioEm: 0.5)
        #expect(meiaHora.aviso.hasPrefix("Faltam menos de 1 h para o início."))
        let (quebrada, _) = try modelo(inicioEm: 9.8)
        #expect(quebrada.aviso.hasPrefix("Faltam 9 h para o início."))
    }

    @Test func emVoltaDas24HorasONumeroNuncaContradizAFalta() throws {
        // A 23 h 30 min conta como falta: o aviso não pode dizer "24 h".
        let (antes, _) = try modelo(inicioEm: 23.5)
        #expect(antes.contaComoFalta)
        #expect(antes.aviso.hasPrefix("Faltam 23 h para o início."))
        #expect(antes.aviso.contains("conta como falta"))
        // A 24 h 30 min não conta: "24 h" com "não afeta".
        let (depois, _) = try modelo(inicioEm: 24.5)
        #expect(!depois.contaComoFalta)
        #expect(depois.aviso.hasPrefix("Faltam 24 h para o início."))
        #expect(depois.aviso.contains("não afeta sua taxa"))
    }

    @Test func profissionalDepoisDoInicioAvisaFaltaETurnoDescoberto() throws {
        let (viewModel, _) = try modelo(inicioEm: -1)
        #expect(viewModel.turnoJaComecou)
        #expect(viewModel.contaComoFalta)
        #expect(!viewModel.vaiReabrir)
        #expect(viewModel.aviso.hasPrefix("O turno já começou."))
        #expect(viewModel.aviso.contains("A posição não será reaberta: o turno fica descoberto."))
    }

    @Test func contratanteNuncaAvisaFaltaEDizQueAPosicaoReabre() throws {
        let (perto, _) = try modelo(lado: .contratante, inicioEm: 10)
        #expect(!perto.contaComoFalta)
        #expect(perto.aviso.hasPrefix("Faltam 10 h para o início."))
        #expect(perto.aviso.contains("A posição volta a ser oferecida a outros profissionais"))
        #expect(perto.aviso.contains("Não conta como falta para o profissional."))

        let (comecado, _) = try modelo(lado: .contratante, inicioEm: -0.5)
        #expect(comecado.aviso.hasPrefix("O turno já começou."))
        #expect(comecado.aviso.contains("o turno fica descoberto"))
    }

    @Test func vagaInteiraAvisaTodasAsPosicoesSemFalta() throws {
        let (viewModel, _) = try modelo(lado: .contratante, alvo: .vaga(id: UUID()), inicioEm: 30)
        #expect(!viewModel.vaiReabrir)
        #expect(viewModel.aviso.contains("Todas as posições serão canceladas"))
        #expect(viewModel.aviso.contains("Não conta como falta para ninguém."))
        #expect(viewModel.motivos == MotivoDeCancelamento.opcoes(para: .contratante))
    }

    // MARK: Vaga direta (RN35): sem promessa de nova oferta

    @Test("Aviso antes de cancelar, vaga normal (publicacao ou origem ausente): o texto de sempre", arguments: [OrigemVaga?.none, .publicacao])
    func avisoDaVagaNormalNaoMuda(origem: OrigemVaga?) throws {
        #expect(TextosDoCancelamento.aviso(lado: .contratante, alvo: .posicao(id: posicaoID, turnoID: turnoID), antecedencia: 10 * 3600, contaComoFalta: false, origem: origem)
            == "Faltam 10 h para o início. A posição volta a ser oferecida a outros profissionais, e quem estava confirmado será avisado. Não conta como falta para o profissional.")
        #expect(TextosDoCancelamento.aviso(lado: .profissional, alvo: .posicao(id: posicaoID, turnoID: turnoID), antecedencia: 30 * 3600, contaComoFalta: false, origem: origem)
            == "Faltam 30 h para o início. Este cancelamento não afeta sua taxa de comparecimento. A vaga volta a ser oferecida a outros profissionais.")
    }

    @Test("Aviso antes de cancelar, vaga direta: a casa e o profissional não leem promessa de oferta")
    func avisoDaVagaDireta() throws {
        #expect(TextosDoCancelamento.aviso(lado: .contratante, alvo: .posicao(id: posicaoID, turnoID: turnoID), antecedencia: 10 * 3600, contaComoFalta: false, origem: .chamadaDireta)
            == "Faltam 10 h para o início. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa ou publicar para todos. Quem estava confirmado será avisado. Não conta como falta para o profissional.")
        #expect(TextosDoCancelamento.aviso(lado: .profissional, alvo: .posicao(id: posicaoID, turnoID: turnoID), antecedencia: 30 * 3600, contaComoFalta: false, origem: .chamadaDireta)
            == "Faltam 30 h para o início. Este cancelamento não afeta sua taxa de comparecimento. O estabelecimento será avisado e poderá chamar outra pessoa.")
    }

    @Test("Depois do início e na vaga inteira, a vaga direta lê o mesmo que a normal", arguments: [LadoDoCancelamento.profissional, .contratante])
    func vagaDiretaSemReaberturaNaoMuda(lado: LadoDoCancelamento) {
        let posicao = AlvoDoCancelamento.posicao(id: posicaoID, turnoID: turnoID)
        // Só a casa cancela a vaga inteira.
        let daVagaInteira: [(AlvoDoCancelamento, TimeInterval)] = lado == .contratante ? [(.vaga(id: UUID()), 30 * 3600), (.vaga(id: UUID()), -3600)] : []
        for (alvo, antecedencia) in [(posicao, -3600)] + daVagaInteira {
            #expect(TextosDoCancelamento.aviso(lado: lado, alvo: alvo, antecedencia: antecedencia, contaComoFalta: false, origem: .chamadaDireta)
                == TextosDoCancelamento.aviso(lado: lado, alvo: alvo, antecedencia: antecedencia, contaComoFalta: false))
        }
        let descoberto = DesfechoDoCancelamento.posicao(ResultadoCancelamento(posicaoID: posicaoID, falta: false, reaberta: false, novaPosicaoID: nil))
        for desfecho in [descoberto, .naFila, .vaga(VagaCancelada(vagaID: UUID(), estado: .cancelada, posicoesCanceladas: 1))] {
            #expect(TextosDoCancelamento.desfecho(desfecho, lado: lado, origem: .chamadaDireta) == TextosDoCancelamento.desfecho(desfecho, lado: lado))
        }
    }

    @Test("Desfecho reaberto, vaga normal (publicacao ou origem ausente): o texto de sempre", arguments: [OrigemVaga?.none, .publicacao])
    func desfechoDaVagaNormalNaoMuda(origem: OrigemVaga?) {
        let reaberto = DesfechoDoCancelamento.posicao(ResultadoCancelamento(posicaoID: posicaoID, falta: false, reaberta: true, novaPosicaoID: UUID()))
        #expect(TextosDoCancelamento.desfecho(reaberto, lado: .profissional, origem: origem) == "Turno cancelado. A vaga voltou a ser oferecida a outros profissionais.")
        #expect(TextosDoCancelamento.desfecho(reaberto, lado: .contratante, origem: origem) == "Posição cancelada. Ela voltou a ser oferecida a outros profissionais.")
    }

    @Test("Desfecho reaberto, vaga direta: nada de oferta a outros profissionais")
    func desfechoDaVagaDireta() {
        let reaberto = DesfechoDoCancelamento.posicao(ResultadoCancelamento(posicaoID: posicaoID, falta: false, reaberta: true, novaPosicaoID: UUID()))
        #expect(TextosDoCancelamento.desfecho(reaberto, lado: .profissional, origem: .chamadaDireta) == "Turno cancelado. O estabelecimento foi avisado.")
        #expect(TextosDoCancelamento.desfecho(reaberto, lado: .contratante, origem: .chamadaDireta)
            == "Posição cancelada. Ela continua aberta só para você chamar outra pessoa ou publicar para todos.")
    }

    // MARK: Motivo obrigatório (critério 3)

    @Test func semMotivoNaoDaParaConfirmarENadaEChamado() async throws {
        let (viewModel, chamada) = try modelo(inicioEm: 30)
        #expect(!viewModel.podeConfirmar)
        #expect(viewModel.motivoCompleto == nil)
        await viewModel.confirmar()
        #expect(chamada.motivos.isEmpty)
        #expect(viewModel.estado == .pronto)
    }

    @Test func motivoEscolhidoVaiComoTextoEDetalheOpcionalDepoisDeDoisPontos() async throws {
        let (viewModel, chamada) = try modelo(inicioEm: 30)
        viewModel.motivo = .imprevistoPessoal
        #expect(viewModel.podeConfirmar)
        #expect(viewModel.motivoCompleto == "Imprevisto pessoal")
        viewModel.detalhes = "  Viagem de última hora  "
        #expect(viewModel.motivoCompleto == "Imprevisto pessoal: Viagem de última hora")
        await viewModel.confirmar()
        #expect(chamada.motivos == ["Imprevisto pessoal: Viagem de última hora"])
    }

    @Test func outroMotivoExigeDetalheDePeloMenosTresCaracteres() throws {
        let (viewModel, _) = try modelo(inicioEm: 30)
        viewModel.motivo = .outro
        #expect(!viewModel.podeConfirmar)
        viewModel.detalhes = "ab"
        #expect(!viewModel.podeConfirmar)
        viewModel.detalhes = " abc "
        #expect(viewModel.podeConfirmar)
        #expect(viewModel.motivoCompleto == "abc")
    }

    @Test func motivosDoProfissionalEDoContratanteSaoDiferentesETerminamEmOutro() throws {
        let (profissional, _) = try modelo(inicioEm: 30)
        let (contratante, _) = try modelo(lado: .contratante, inicioEm: 30)
        #expect(profissional.motivos.last == .outro)
        #expect(profissional.motivos.map(\.rawValue) == ["imprevistoPessoal", "deslocamento", "outroCompromisso", "outro"])
        #expect(contratante.motivos.last == .outro)
        #expect(Set(profissional.motivos).intersection(contratante.motivos) == [.outro])
    }

    // MARK: Desfecho

    @Test func respostaDoServidorViraConcluidoEAvisaQuemAbriu() async throws {
        let resultado = ResultadoCancelamento(posicaoID: posicaoID, falta: true, reaberta: false, novaPosicaoID: nil)
        var recebido: DesfechoDoCancelamento?
        let (viewModel, _) = try modelo(inicioEm: 10, resposta: .success(.posicao(resultado))) { recebido = $0 }
        viewModel.motivo = .deslocamento
        await viewModel.confirmar()
        #expect(viewModel.estado == .concluido(.posicao(resultado)))
        #expect(recebido == .posicao(resultado))
        #expect(!viewModel.podeConfirmar)
        #expect(TextosDoCancelamento.desfecho(.posicao(resultado), lado: .profissional).contains("O turno ficou descoberto"))
        #expect(!TextosDoCancelamento.desfecho(.posicao(resultado), lado: .profissional).lowercased().contains("notifica"))
    }

    @Test func desfechoReabertoDizQueAVagaVoltouAFila() throws {
        let reaberto = ResultadoCancelamento(posicaoID: posicaoID, falta: false, reaberta: true, novaPosicaoID: UUID())
        #expect(TextosDoCancelamento.desfecho(.posicao(reaberto), lado: .profissional) == "Turno cancelado. A vaga voltou a ser oferecida a outros profissionais.")
        #expect(TextosDoCancelamento.desfecho(.posicao(reaberto), lado: .contratante) == "Posição cancelada. Ela voltou a ser oferecida a outros profissionais.")
        let vaga = VagaCancelada(vagaID: UUID(), estado: .cancelada, posicoesCanceladas: 2)
        #expect(TextosDoCancelamento.desfecho(.vaga(vaga), lado: .contratante) == "Vaga cancelada. Os profissionais confirmados foram avisados.")
    }

    @Test func posicaoNaoCancelavelEVagaEncerradaTemMensagemPropria() async throws {
        let (posicao, _) = try modelo(inicioEm: 30, resposta: .failure(ErroDaApi(codigo: .posicaoNaoCancelavel)))
        posicao.motivo = .imprevistoPessoal
        await posicao.confirmar()
        #expect(posicao.estado == .falha(TextosDoCancelamento.posicaoNaoCancelavel))
        // A falha não trava a folha: dá para tentar de novo.
        #expect(posicao.podeConfirmar)

        let (vaga, _) = try modelo(lado: .contratante, alvo: .vaga(id: UUID()), inicioEm: 30, resposta: .failure(ErroDaApi(codigo: .vagaEncerrada)))
        vaga.motivo = .movimentoMenor
        await vaga.confirmar()
        #expect(vaga.estado == .recusado(RecusaDoCancelamento(
            texto: "Esta vaga já começou, já acabou ou já foi cancelada, e não pode mais ser cancelada.", ajuda: nil)))
        #expect(!vaga.podeConfirmar)
    }

    /// Textos do jurídico, palavra por palavra. A folha não oferece tentar de novo e avisa a tela de baixo, que relê.
    @Test func comAPresencaConfirmadaCadaLadoLeOSeuTexto() async throws {
        let ajuda = "Se houve um problema, toque em \"Ajuda no turno\"."
        #expect(ajuda.contains("\"\(TextosDoSuporte.botaoAjudaTurno)\""))
        let casos: [(LadoDoCancelamento, AlvoDoCancelamento, RecusaDoCancelamento)] = [
            (.profissional, .posicao(id: posicaoID, turnoID: turnoID), RecusaDoCancelamento(
                texto: "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Isso não obriga você a ficar no local. Em caso de perigo, saia e ligue 190.", ajuda: ajuda)),
            (.contratante, .posicao(id: posicaoID, turnoID: turnoID), RecusaDoCancelamento(
                texto: "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Em caso de perigo, ligue 190.", ajuda: ajuda)),
            (.contratante, .vaga(id: UUID()), RecusaDoCancelamento(
                texto: "Esta vaga não pode mais ser cancelada pelo aplicativo, porque alguém já teve a presença confirmada ou a saída registrada.", ajuda: nil))
        ]
        for (lado, alvo, esperada) in casos {
            var avisos = 0
            let folha = CancelamentoViewModel(
                lado: lado, alvo: alvo, periodo: try periodo(inicioEm: 1), relogio: RelogioFixo(agora),
                executar: { _ in throw ErroDaApi(codigo: .posicaoNaoCancelavel, detalhes: "presenca_confirmada") },
                aoRecusar: { avisos += 1 })
            folha.motivo = folha.motivos.first
            await folha.confirmar()
            #expect(folha.estado == .recusado(esperada))
            #expect(!folha.podeConfirmar)
            #expect(avisos == 1)
        }
    }

    @Test func motivoRecusadoPeloFiltroPedeParaReescrever() async throws {
        let recusa = ErroDaApi(codigo: .campoInvalido, detalhes: "motivo")
        let (posicao, _) = try modelo(inicioEm: 30, resposta: .failure(recusa))
        posicao.motivo = .imprevistoPessoal
        await posicao.confirmar()
        #expect(posicao.estado == .falha(TextosDoCancelamento.motivoRecusado))
        #expect(posicao.podeConfirmar)

        let (vaga, _) = try modelo(lado: .contratante, alvo: .vaga(id: UUID()), inicioEm: 30, resposta: .failure(recusa))
        vaga.motivo = .movimentoMenor
        await vaga.confirmar()
        #expect(vaga.estado == .falha(TextosDoCancelamento.motivoRecusado))

        // O mesmo código em outro campo continua na mensagem geral.
        #expect(TextosDoCancelamento.falha(ErroDaApi(codigo: .campoInvalido, detalhes: "posicao_id")) != TextosDoCancelamento.motivoRecusado)
    }

    // MARK: Sem rede (critério 5)

    @Test func semRedeEntraNaFilaComMotivoEAlvoEADizQueSeraEnviado() async throws {
        let fila = FilaDeAcoesMemoria()
        var recebido: DesfechoDoCancelamento?
        let (viewModel, _) = try modelo(inicioEm: 30, fila: fila, resposta: .failure(ErroDaApi(codigo: .semRede))) { recebido = $0 }
        viewModel.motivo = .imprevistoPessoal
        await viewModel.confirmar()
        #expect(viewModel.estado == .concluido(.naFila))
        #expect(recebido == .naFila)
        #expect(TextosDoCancelamento.desfecho(.naFila, lado: .profissional) == "Sem conexão. O cancelamento será enviado quando a internet voltar.")

        let pendentes = await fila.itens
        #expect(pendentes.count == 1)
        let acao = try #require(pendentes.first)
        #expect(acao.tipo == .cancelamentoPosicao)
        #expect(acao.alvoID == posicaoID)
        #expect(acao.turnoID == turnoID)
        #expect(acao.motivo == "Imprevisto pessoal")
        #expect(acao.instanteDoToque == agora)
        #expect(await CancelamentoViewModel.pendenteNaFila(fila, alvo: .posicao(id: posicaoID, turnoID: turnoID)))
        #expect(await !CancelamentoViewModel.pendenteNaFila(fila, alvo: .vaga(id: posicaoID)))
    }

    @Test func vagaSemRedeEntraNaFilaComoCancelamentoDeVaga() async throws {
        let fila = FilaDeAcoesMemoria()
        let vagaID = UUID()
        let (viewModel, _) = try modelo(lado: .contratante, alvo: .vaga(id: vagaID), inicioEm: 30, fila: fila, resposta: .failure(ErroDaApi(codigo: .semRede)))
        viewModel.motivo = .mudancaDePlanos
        await viewModel.confirmar()
        #expect(viewModel.estado == .concluido(.naFila))
        let acao = try #require(await fila.itens.first)
        #expect(acao.tipo == .cancelamentoVaga)
        #expect(acao.alvoID == vagaID)
        #expect(acao.turnoID == nil)
    }

    @Test func semRedeESemFilaAvisaQueNaoFoiEnviado() async throws {
        let (viewModel, _) = try modelo(inicioEm: 30, resposta: .failure(ErroDaApi(codigo: .semRede)))
        viewModel.motivo = .imprevistoPessoal
        await viewModel.confirmar()
        #expect(viewModel.estado == .falha(TextosDoCancelamento.semRedeSemFila))
    }

    @Test func filaQueFalhaAoGuardarAvisaEFicaPronta() async throws {
        let fila = FilaDeAcoesMemoria()
        await fila.fazerFalhar()
        let (viewModel, _) = try modelo(inicioEm: 30, fila: fila, resposta: .failure(ErroDaApi(codigo: .semRede)))
        viewModel.motivo = .imprevistoPessoal
        await viewModel.confirmar()
        #expect(viewModel.estado == .falha(TextosDoCancelamento.falhaAoGuardar))
    }

    @Test func outroMotivoExigeDetalhesEOutrosMotivosNaoExigem() {
        for motivo in MotivoDeCancelamento.allCases {
            if motivo == .outro {
                #expect(motivo.exigeDetalhes)
            } else {
                #expect(!motivo.exigeDetalhes)
            }
        }
    }
}
