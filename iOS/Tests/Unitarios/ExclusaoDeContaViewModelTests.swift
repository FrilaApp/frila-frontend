import AuthenticationServices
import Foundation
@testable import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

@MainActor
@Suite("Exclusão de Conta: View Model (#50)")
struct ExclusaoDeContaViewModelTests {

    private final class DublePortaExclusao: ExclusaoDeContaPorta, @unchecked Sendable {
        var resultado: Result<ExclusaoDeConta, Error>
        var chamadasExcluir = 0

        init(relogio: any Relogio = RelogioDoSistema()) {
            let agora = relogio.agora
            resultado = .success(
                ExclusaoDeConta(
                    perfilRemovidoEm: agora,
                    dadosApagadosAte: DataCivil.deSaoPaulo(agora, somandoDias: 15)!,
                    turnosCancelados: 0
                )
            )
        }

        var comIdentidadeApple = false
        var codigosRecebidos: [String?] = []
        let travaDeExclusao = TravaDeExclusaoDeConta()
        var conta: UUID? = UUID()
        var contasPedidas: [UUID] = []
        var aoExcluir: (() -> Void)?

        func contaDaSessao() async -> UUID? { conta }
        func temIdentidadeApple() async -> Bool { comIdentidadeApple }
        var sessoesEncerradas: [UUID] = []
        func encerrarSessao(de encerrada: UUID) async {
            guard conta == encerrada else { return }
            sessoesEncerradas.append(encerrada)
            conta = nil
        }

        /// Não confere a sessão de propósito: quem tem de barrar é o view model.
        func excluirConta(conta confirmada: UUID, codigoDaApple: String?) async throws -> ExclusaoDeConta {
            contasPedidas.append(confirmada)
            codigosRecebidos.append(codigoDaApple)
            chamadasExcluir += 1
            aoExcluir?()
            switch resultado {
            case let .success(res): return res
            case let .failure(erro): throw erro
            }
        }
    }

    private final class DubleApple: ProvedorDeCodigoApple {
        var resultado: Result<String, Error>
        var pedidos = 0
        var aoPedir: (() -> Void)?

        init(_ resultado: Result<String, Error>) { self.resultado = resultado }

        func solicitarCodigo() async throws -> String {
            pedidos += 1
            aoPedir?()
            return try resultado.get()
        }
    }

    /// A folha da Apple aberta: só responde quando o teste mandar.
    private final class AppleAberta: ProvedorDeCodigoApple {
        let abriu: AsyncStream<Void>
        private let sinal: AsyncStream<Void>.Continuation
        private var continuacao: CheckedContinuation<String, Error>?

        init() { (abriu, sinal) = AsyncStream<Void>.makeStream() }

        func solicitarCodigo() async throws -> String {
            try await withCheckedThrowingContinuation {
                continuacao = $0
                sinal.yield()
            }
        }

        func responder(_ codigo: String) {
            continuacao?.resume(returning: codigo)
            continuacao = nil
        }
    }

    @MainActor
    private final class Saidas {
        var quantas = 0
    }

    private func tela(_ porta: DublePortaExclusao, apple: any ProvedorDeCodigoApple, saidas: Saidas) -> ExclusaoDeContaViewModel {
        let vm = ExclusaoDeContaViewModel(porta: porta, apple: apple, aoConcluir: { saidas.quantas += 1 })
        vm.confirmouConsequencias = true
        return vm
    }

    private struct RelogioFixo: Relogio {
        let agora: Date
    }

    private func criarTurnoDeTeste(id: UUID = UUID(), inicioEmHoras: Double, duracaoHoras: Double = 4) -> Turno {
        let agora = Date(timeIntervalSince1970: 1_700_000_000)
        let inicio = agora.addingTimeInterval(inicioEmHoras * 3600)
        let fim = inicio.addingTimeInterval(duracaoHoras * 3600)
        let periodo = try! Periodo(inicio: inicio, fim: fim)
        let vaga = VagaResumo(
            id: UUID(),
            funcao: "Garçom",
            local: "Asa Sul",
            regiaoAdministrativa: "Brasília",
            periodo: periodo,
            valor: Dinheiro(centavos: 15000)
        )
        let contraparte = PerfilPublico(
            id: UUID(),
            tipo: .estabelecimento,
            nome: "Restaurante Teste",
            reputacao: Reputacao(positivas: 10, total: 10, taxaComparecimento: 1.0, turnosConsiderados: 10, turnosRealizados: 10)
        )
        return Turno(
            id: id,
            posicaoID: UUID(),
            vaga: vaga,
            contraparte: contraparte,
            contatoVisivelAte: fim.addingTimeInterval(7 * 24 * 3600),
            verificacao: .verificado,
            valorAcordado: vaga.valor,
            podeAvaliar: false
        )
    }

    @Test("Cenário 1: Sucesso sem turnos cancelados conclui exclusão e chama callback")
    func sucessoSemTurnosCancelados() async throws {
        let porta = DublePortaExclusao()
        var concluiu = false
        let vm = ExclusaoDeContaViewModel(porta: porta, aoConcluir: { concluiu = true })

        #expect(!vm.confirmouConsequencias)
        #expect(!vm.excluindo)
        #expect(!vm.exclusaoConcluida)

        // Sem confirmar consequências, chamada é ignorada
        await vm.confirmarExclusao()
        #expect(porta.chamadasExcluir == 0)
        #expect(!concluiu)

        // Confirma consequências e executa
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 1)
        #expect(vm.exclusaoConcluida)
        #expect(concluiu)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Cenário 2: Sucesso com turnos cancelados conclui normalmente")
    func sucessoComTurnosCancelados() async throws {
        let porta = DublePortaExclusao()
        porta.resultado = .success(
            ExclusaoDeConta(
                perfilRemovidoEm: Date(),
                dadosApagadosAte: try! DataCivil("2026-10-16"),
                turnosCancelados: 3
            )
        )
        var concluiu = false
        let vm = ExclusaoDeContaViewModel(porta: porta, aoConcluir: { concluiu = true })
        vm.confirmouConsequencias = true

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 1)
        #expect(vm.exclusaoConcluida)
        #expect(concluiu)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Cenário 3: 409 administrador_unico exibe mensagem sem apontar transferência")
    func erroAdministradorUnico() async throws {
        let porta = DublePortaExclusao()
        porta.resultado = .failure(ErroDaApi(codigo: .administradorUnico, codigoOriginal: "administrador_unico"))
        var concluiu = false
        let vm = ExclusaoDeContaViewModel(porta: porta, aoConcluir: { concluiu = true })
        vm.confirmouConsequencias = true

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 1)
        #expect(!vm.exclusaoConcluida)
        #expect(!concluiu)
        #expect(vm.mensagemErro != nil)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.erroAdminUnico)
        // Regra do cartão: NÃO pode apontar para transferência de administração
        #expect(vm.mensagemErro?.lowercased().contains("transfer") == false)
    }

    @Test("Cenário 4: Falha de rede informa que conta não foi excluída e permite tentar de novo")
    func erroFalhaDeRede() async throws {
        let porta = DublePortaExclusao()
        porta.resultado = .failure(ErroDaApi(codigo: .semRede))
        var concluiu = false
        let vm = ExclusaoDeContaViewModel(porta: porta, aoConcluir: { concluiu = true })
        vm.confirmouConsequencias = true

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 1)
        #expect(!vm.exclusaoConcluida)
        #expect(!concluiu)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.erroSemRede)
        #expect(vm.mensagemErro?.contains("não foi excluída") == true)

        // Pode tentar novamente
        porta.resultado = .success(
            ExclusaoDeConta(
                perfilRemovidoEm: Date(),
                dadosApagadosAte: try! DataCivil("2026-10-16"),
                turnosCancelados: 0
            )
        )
        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 2)
        #expect(vm.exclusaoConcluida)
        #expect(concluiu)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Lista futura exclui passado, turno em andamento, início atual e turno já cancelado")
    func listagemDeTurnosFuturos() async throws {
        let agora = Date(timeIntervalSince1970: 1_700_000_000)
        let relogio = RelogioFixo(agora: agora)

        let turnoPassado = criarTurnoDeTeste(inicioEmHoras: -10, duracaoHoras: 2) // Fim antes de agora
        let turnoEmAndamento = criarTurnoDeTeste(inicioEmHoras: -1)
        let turnoIniciandoAgora = criarTurnoDeTeste(inicioEmHoras: 0)
        let turnoFuturo1 = criarTurnoDeTeste(inicioEmHoras: 2, duracaoHoras: 4)  // Fim depois de agora
        let turnoFuturo2 = criarTurnoDeTeste(inicioEmHoras: 24, duracaoHoras: 6) // Mais no futuro
        let base = criarTurnoDeTeste(inicioEmHoras: 12)
        let cancelado = Turno(id: base.id, posicaoID: base.posicaoID, vaga: base.vaga, contraparte: base.contraparte,
                              verificacao: .pendente, valorAcordado: base.valorAcordado, podeAvaliar: false, estado: .cancelada)

        let porta = DublePortaExclusao()
        let vm = ExclusaoDeContaViewModel(
            executarExclusao: { try await porta.excluirConta() },
            buscarTurnos: { [turnoPassado, turnoEmAndamento, turnoIniciandoAgora, cancelado, turnoFuturo2, turnoFuturo1] },
            relogio: relogio
        )

        await vm.carregar()

        #expect(vm.turnosFuturos.count == 2)
        #expect(vm.turnosFuturos[0].id == turnoFuturo1.id)
        #expect(vm.turnosFuturos[1].id == turnoFuturo2.id)
    }

    @Test("Contratante com turnos futuros carrega vínculos e informa lista incompleta")
    func contratanteComTurnosFuturosCarregaDoPainel() async throws {
        let api = ApiClienteEmMemoria(cenario: .painelContratante)
        let vm = ExclusaoDeContaViewModel(api: api)

        await vm.carregar()

        #expect(vm.avisoListaTurnos == TextosExclusaoDeConta.listaLimitada)
        #expect(!vm.listaTurnosIndisponivel)
        #expect(!vm.turnosFuturos.isEmpty)
        let turno = try #require(vm.turnosFuturos.first)
        #expect(turno.id == UUID(uuidString: "82000000-0000-0000-0000-000000000001"))
        #expect(turno.posicaoID == UUID(uuidString: "82000000-0000-0000-0000-000000000002"))
        #expect(!turno.vaga.funcao.isEmpty)
    }

    @Test("Contratante sem estabelecimento retorna lista vazia de turnos futuros sem falhar")
    func contratanteSemEstabelecimentoRetornaTurnosVazios() async throws {
        let api = ApiClienteEmMemoria(cenario: .contratanteSemEstabelecimento)
        let vm = ExclusaoDeContaViewModel(api: api)

        await vm.carregar()

        #expect(vm.turnosFuturos.isEmpty)
        #expect(!vm.listaTurnosIndisponivel)
        #expect(vm.avisoListaTurnos == nil)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Falha no segundo estabelecimento sinaliza consulta indisponível")
    func falhaEmParteDosEstabelecimentos() async {
        let api = ApiTurnosComSegundaCasaIndisponivel(base: ApiClienteEmMemoria(cenario: .painelContratante))
        let porta = DublePortaExclusao()
        let vm = ExclusaoDeContaViewModel(api: api, executarExclusao: { try await porta.excluirConta() })
        await vm.carregar()
        #expect(vm.listaTurnosIndisponivel)
        #expect(vm.avisoListaTurnos == TextosExclusaoDeConta.listaIndisponivel)
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()
        #expect(porta.chamadasExcluir == 1)
    }

    @Test("Falha na consulta sinaliza indisponibilidade e não impede a exclusão")
    func erroDeLeituraNaoImpedeExclusao() async {
        let porta = DublePortaExclusao()
        let vm = ExclusaoDeContaViewModel(porta: porta, buscarTurnos: { throw ErroDaApi(codigo: .semRede) })
        await vm.carregar()
        #expect(vm.listaTurnosIndisponivel)
        #expect(vm.avisoListaTurnos == TextosExclusaoDeConta.listaIndisponivel)
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()
        #expect(porta.chamadasExcluir == 1)
        #expect(vm.exclusaoConcluida)
    }

    @Test("Falha após leitura preserva turnos com aviso; recuperação limpa aviso")
    func erroPreservaListaERecuperacaoLimpaAviso() async {
        let turno = criarTurnoDeTeste(inicioEmHoras: 2)
        let consulta = ConsultaTurnosControlada(turnos: [turno])
        let vm = ExclusaoDeContaViewModel(porta: DublePortaExclusao(), buscarTurnos: { try await consulta.ler() },
                                         relogio: RelogioFixo(agora: Date(timeIntervalSince1970: 1_700_000_000)))
        await vm.carregar()
        await consulta.falhar(true)
        await vm.carregar()
        #expect(vm.turnosFuturos.map(\.id) == [turno.id])
        #expect(vm.listaTurnosIndisponivel)
        await consulta.falhar(false)
        await vm.carregar()
        #expect(!vm.listaTurnosIndisponivel)
        #expect(vm.avisoListaTurnos == nil)
    }

    // MARK: - Entrar com a Apple (contrato 0.2.125)

    private func excluir(_ porta: DublePortaExclusao, com apple: DubleApple) async -> ExclusaoDeContaViewModel {
        let vm = ExclusaoDeContaViewModel(porta: porta, apple: apple)
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()
        return vm
    }

    @Test("Com Apple: pede o código uma vez e manda na exclusão")
    func comAppleMandaOCodigo() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let apple = DubleApple(.success("codigo-sintetico"))

        let vm = await excluir(porta, com: apple)

        #expect(apple.pedidos == 1)
        #expect(porta.codigosRecebidos == ["codigo-sintetico"])
        #expect(vm.exclusaoConcluida)
    }

    @Test("Sem Apple: nenhuma tela da Apple e nenhum código")
    func semAppleNaoPede() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.success("codigo-sintetico"))

        let vm = await excluir(porta, com: apple)

        #expect(apple.pedidos == 0)
        #expect(porta.codigosRecebidos == [nil])
        #expect(vm.exclusaoConcluida)
    }

    private func semExcluir(_ porta: DublePortaExclusao, apple: any ProvedorDeCodigoApple) async -> ExclusaoDeContaViewModel {
        porta.comIdentidadeApple = true
        let vm = ExclusaoDeContaViewModel(porta: porta, apple: apple)
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()
        #expect(porta.codigosRecebidos.isEmpty)
        #expect(!vm.exclusaoConcluida)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.erroDaApple)
        #expect(vm.podeExcluirSemApple)
        return vm
    }

    private func cancelar(_ porta: DublePortaExclusao, apple: DubleApple, saidas: Saidas) async -> ExclusaoDeContaViewModel {
        porta.comIdentidadeApple = true
        let vm = tela(porta, apple: apple, saidas: saidas)
        await vm.confirmarExclusao()
        return vm
    }

    @Test("O que a tela promete sobre os dados é o texto do jurídico, e não o prazo antigo das cópias")
    func textosDoQueAconteceComOsDados() {
        #expect(TextosExclusaoDeConta.consequenciaDados == "Seu acesso e seu e-mail são apagados na hora, e seu nome vira \"Conta encerrada\". Depois de 15 dias, na rotina diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns registros ficam: veja a seção 6 da Política de Privacidade.")
        #expect(TextosExclusaoDeConta.consequenciaPrazo == "As cópias de segurança são cifradas. Seus dados saem do armazenamento externo em 14 dias e, do computador da equipe, quando as cópias que ainda os têm forem trocadas pelas mais novas.")
        #expect(TextosExclusaoDeConta.consequenciaTurnos == "Os turnos futuros do profissional são cancelados, sem contar como falta. Para quem contrata, as vagas abertas e os turnos futuros são cancelados quando a conta é a única com acesso ao estabelecimento. Turnos em andamento seguem até o fim.")
        #expect(TextosExclusaoDeConta.dialogoMensagem == "Esta ação é irreversível. O que é apagado, o que fica e o cancelamento de turnos seguem as condições informadas antes desta confirmação.")
        #expect(TextosExclusaoDeConta.erroAdminUnico == "Você é o único administrador de um estabelecimento com outros membros. Torne outra pessoa administradora ou retire os outros membros e tente de novo. Se não conseguir, escreva para suporte@frilabr.com.")
    }

    @Test("A entrada diz que a conta foi excluída, com os turnos só quando houve algum")
    func textoDeContaExcluida() async {
        let resto = "Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade."
        #expect(TextosExclusaoDeConta.contaExcluida(turnosCancelados: 2) == "Sua conta foi excluída. Turnos cancelados: 2. " + resto)
        for semTurnos in [nil, 0] {
            #expect(TextosExclusaoDeConta.contaExcluida(turnosCancelados: semTurnos) == "Sua conta foi excluída. " + resto)
        }

        let vm = tela(DublePortaExclusao(), apple: DubleApple(.success("x")), saidas: Saidas())
        #expect(vm.turnosCancelados == nil)
        await vm.confirmarExclusao()
        #expect(vm.exclusaoConcluida)
        #expect(vm.turnosCancelados != nil)
    }

    @Test("Excluída com a resposta perdida conclui e sai; sem conseguir conferir, a tela não afirma nada")
    func respostaPerdida() async {
        let porta = DublePortaExclusao()
        let saidas = Saidas()
        porta.resultado = .failure(ContaJaExcluida())
        let excluida = tela(porta, apple: DubleApple(.success("x")), saidas: saidas)
        await excluida.confirmarExclusao()
        #expect(excluida.exclusaoConcluida)
        #expect(excluida.mensagemErro == nil)
        #expect(excluida.turnosCancelados == nil)
        #expect(saidas.quantas == 1)

        let outra = DublePortaExclusao()
        outra.resultado = .failure(ExclusaoNaoConfirmada())
        let semResposta = tela(outra, apple: DubleApple(.success("x")), saidas: Saidas())
        await semResposta.confirmarExclusao()
        #expect(!semResposta.exclusaoConcluida)
        #expect(semResposta.mensagemErro == TextosExclusaoDeConta.naoConfirmada)
        await semResposta.confirmarExclusao()
        #expect(outra.chamadasExcluir == 2, "dá para tentar de novo")
    }

    @Test("Os dois avisos da Apple dizem que a conta não foi excluída, que o Frila pode continuar na lista e como tirar")
    func textosDosAvisosDaApple() {
        let resto = " Tente de novo para desligar o Frila da sua Conta Apple. Se excluir mesmo assim, o Frila pode continuar na lista do Iniciar sessão com a Apple. Para tirar: Ajustes, seu nome, Iniciar sessão com a Apple."
        #expect(TextosExclusaoDeConta.janelaDaAppleFechada == "A janela da Apple foi fechada e a sua conta não foi excluída." + resto)
        #expect(TextosExclusaoDeConta.erroDaApple == "A Apple não confirmou o pedido e a sua conta não foi excluída." + resto)
        #expect(!TextosExclusaoDeConta.avisoDaApple.contains("não cancela"))
    }

    @Test("Fechou a janela da Apple: nenhum pedido de exclusão sai e o aviso aparece")
    func janelaFechadaNaoExclui() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.cancelado))
        let saidas = Saidas()

        let vm = await cancelar(porta, apple: apple, saidas: saidas)

        #expect(apple.pedidos == 1)
        #expect(porta.chamadasExcluir == 0)
        #expect(!vm.exclusaoConcluida)
        #expect(saidas.quantas == 0)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.janelaDaAppleFechada)
        #expect(vm.podeExcluirSemApple)
    }

    @Test("O 1001 da janela real também não manda a exclusão")
    func erro1001NaoExclui() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let apple = AutorizacaoAppleDeExclusao { controller, delegate in
            delegate.authorizationController(controller: controller, didCompleteWithError: ASAuthorizationError(.canceled))
        }
        let vm = tela(porta, apple: apple, saidas: Saidas())

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 0)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.janelaDaAppleFechada)
        #expect(vm.podeExcluirSemApple)
    }

    @Test("Fechou a janela e tentou de novo: sai com o código")
    func janelaFechadaETentouDeNovo() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.cancelado))
        let saidas = Saidas()
        let vm = await cancelar(porta, apple: apple, saidas: saidas)

        apple.resultado = .success("codigo-sintetico")
        await vm.confirmarExclusao()

        #expect(apple.pedidos == 2)
        #expect(porta.codigosRecebidos == ["codigo-sintetico"])
        #expect(vm.exclusaoConcluida)
        #expect(saidas.quantas == 1)
        #expect(vm.mensagemErro == nil)
    }

    @Test("Fechou a janela e tocou Excluir mesmo assim: sai sem o código, uma vez só")
    func janelaFechadaEExcluiuMesmoAssim() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.cancelado))
        let saidas = Saidas()
        let vm = await cancelar(porta, apple: apple, saidas: saidas)
        #expect(porta.chamadasExcluir == 0)

        await vm.confirmarExclusao(semApple: true)
        await vm.confirmarExclusao(semApple: true)

        #expect(apple.pedidos == 1)
        #expect(porta.codigosRecebidos == [nil])
        #expect(vm.exclusaoConcluida)
        #expect(saidas.quantas == 1)
    }

    @Test("Prazo da Apple estourado não manda a exclusão")
    func prazoDaAppleNaoExclui() async {
        _ = await semExcluir(DublePortaExclusao(), apple: AutorizacaoAppleDeExclusao(prazo: .milliseconds(50)) { _, _ in })
    }

    @Test("Erro da Apple diferente de cancelamento não manda a exclusão", arguments: [
        ASAuthorizationError.Code.unknown, .failed, .invalidResponse, .notHandled, .notInteractive,
    ])
    func erroDaAppleNaoExclui(_ codigo: ASAuthorizationError.Code) async {
        let apple = AutorizacaoAppleDeExclusao { controller, delegate in
            delegate.authorizationController(controller: controller, didCompleteWithError: ASAuthorizationError(codigo))
        }
        _ = await semExcluir(DublePortaExclusao(), apple: apple)
    }

    @Test("Depois da falha, tocar de novo pede a Apple outra vez, sem excluir se ela falhar de novo")
    func tentarDeNovoPedeAApple() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.callbackInvalido))
        let vm = await semExcluir(porta, apple: apple)

        await vm.confirmarExclusao()
        #expect(porta.codigosRecebidos.isEmpty)

        apple.resultado = .success("codigo-sintetico")
        await vm.confirmarExclusao()

        #expect(apple.pedidos == 3)
        #expect(porta.codigosRecebidos == ["codigo-sintetico"])
        #expect(vm.exclusaoConcluida)
        #expect(!vm.podeExcluirSemApple)
    }

    @Test("Excluir mesmo assim manda sem o código e sem pedir a Apple")
    func excluirMesmoAssim() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.success(""))
        let vm = await semExcluir(porta, apple: apple)

        await vm.confirmarExclusao(semApple: true)

        #expect(apple.pedidos == 1)
        #expect(porta.codigosRecebidos == [nil])
        #expect(vm.exclusaoConcluida)
    }

    @Test("Excluir mesmo assim não sobrevive à tentativa seguinte, em que a Apple respondeu e a rede caiu")
    func excluirMesmoAssimValeSoParaATentativa() async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.provedorIndisponivel))
        let vm = await semExcluir(porta, apple: apple)

        porta.resultado = .failure(ErroDaApi(codigo: .semRede))
        apple.resultado = .success("primeiro")
        await vm.confirmarExclusao()

        #expect(vm.mensagemErro == TextosExclusaoDeConta.erroSemRede)
        #expect(!vm.podeExcluirSemApple)

        apple.resultado = .success("segundo")
        await vm.confirmarExclusao(semApple: true)

        #expect(apple.pedidos == 3)
        #expect(porta.codigosRecebidos == ["primeiro", "segundo"])
    }

    @Test("Excluir mesmo assim com outra conta no aparelho não exclui nada e avisa", arguments: [true, false])
    func excluirMesmoAssimDeOutraConta(outraTemApple: Bool) async {
        let porta = DublePortaExclusao()
        let apple = DubleApple(.failure(ErroEntradaSocial.provedorIndisponivel))
        let vm = await semExcluir(porta, apple: apple)

        porta.conta = UUID()
        porta.comIdentidadeApple = outraTemApple
        await vm.confirmarExclusao(semApple: true)

        #expect(apple.pedidos == 1)
        #expect(porta.chamadasExcluir == 0)
        #expect(!vm.exclusaoConcluida)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.avisoSessaoMudou)
        #expect(!vm.podeExcluirSemApple, "a escolha era da outra conta")
    }

    @Test("Nova tentativa depois de falha na rede pede um código novo")
    func novaTentativaPedeCodigoNovo() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        porta.resultado = .failure(ErroDaApi(codigo: .semRede))
        let apple = DubleApple(.success("primeiro"))
        let vm = ExclusaoDeContaViewModel(porta: porta, apple: apple)
        vm.confirmouConsequencias = true
        await vm.confirmarExclusao()

        apple.resultado = .success("segundo")
        await vm.confirmarExclusao()

        #expect(porta.codigosRecebidos == ["primeiro", "segundo"])
    }

    // MARK: - A exclusão é da conta que confirmou

    @Test("Sessão vira outra conta, ou acaba, durante a Apple: nada é pedido nem apagado, e a tela avisa",
          arguments: [UUID(), nil] as [UUID?])
    func sessaoMudaDuranteAApple(_ depois: UUID?) async throws {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let contaA = try #require(porta.conta)
        let apple = DubleApple(.success("codigo-da-conta-a"))
        apple.aoPedir = { porta.conta = depois }
        let saidas = Saidas()
        let vm = tela(porta, apple: apple, saidas: saidas)

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 0)
        #expect(saidas.quantas == 0)
        #expect(!vm.exclusaoConcluida)
        #expect(!vm.excluindo)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.avisoSessaoMudou)

        // De volta à conta A, a mesma tela pode tentar: nada ficou preso.
        porta.conta = contaA
        apple.aoPedir = nil
        await vm.confirmarExclusao()
        #expect(porta.contasPedidas == [contaA])
        #expect(saidas.quantas == 1)
    }

    @Test("Sem sessão na confirmação: nem a Apple é chamada")
    func semSessaoNaConfirmacao() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        porta.conta = nil
        let apple = DubleApple(.success("codigo-sintetico"))
        let saidas = Saidas()
        let vm = tela(porta, apple: apple, saidas: saidas)

        await vm.confirmarExclusao()

        #expect(apple.pedidos == 0)
        #expect(porta.chamadasExcluir == 0)
        #expect(saidas.quantas == 0)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.avisoSessaoMudou)
    }

    @Test("Segunda tela com a primeira ainda em andamento não pede de novo")
    func segundaTelaDuranteAExclusao() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let appleAberta = AppleAberta()
        let saidas = Saidas()
        let primeira = tela(porta, apple: appleAberta, saidas: saidas)
        let emCurso = Task { await primeira.confirmarExclusao() }
        for await _ in appleAberta.abriu { break }

        let outraApple = DubleApple(.success("outro"))
        let segunda = tela(porta, apple: outraApple, saidas: saidas)
        await segunda.confirmarExclusao()

        #expect(outraApple.pedidos == 0)
        #expect(porta.chamadasExcluir == 0)
        #expect(segunda.mensagemErro == TextosExclusaoDeConta.exclusaoEmAndamento)

        appleAberta.responder("primeiro")
        await emCurso.value
        #expect(porta.codigosRecebidos == ["primeiro"])
        #expect(saidas.quantas == 1)
    }

    @Test("Depois do sucesso, nem a mesma tela nem uma nova pedem de novo")
    func depoisDoSucessoNaoRepete() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let apple = DubleApple(.success("codigo-sintetico"))
        let saidas = Saidas()
        let primeira = tela(porta, apple: apple, saidas: saidas)

        await primeira.confirmarExclusao()
        await primeira.confirmarExclusao()

        #expect(apple.pedidos == 1)
        #expect(porta.chamadasExcluir == 1)
        #expect(saidas.quantas == 1)

        // A saída não terminou e a pessoa chega a uma tela nova: nada é chamado de novo.
        let nova = tela(porta, apple: apple, saidas: saidas)
        await nova.confirmarExclusao()

        #expect(apple.pedidos == 1)
        #expect(porta.chamadasExcluir == 1)
        #expect(nova.exclusaoConcluida)
        #expect(saidas.quantas == 1)
    }

    @Test("Saída ainda pendente: o segundo toque, numa tela nova, não chama outra")
    func segundoToqueComASaidaPendente() async throws {
        let porta = DublePortaExclusao()
        let conta = try #require(porta.conta)
        let apple = DubleApple(.success("x"))
        let saidas = Saidas()
        let (comecou, sinal) = AsyncStream<Void>.makeStream()
        var terminar: CheckedContinuation<Bool, Never>?
        var chamadas: [UUID] = []
        let saida: SaidaDaContaExcluida = { conta in
            chamadas.append(conta)
            return await withCheckedContinuation {
                terminar = $0
                sinal.yield()
            }
        }
        let primeira = tela(porta, apple: apple, saidas: saidas)
        let emCurso = Task { await primeira.confirmarExclusao(saindoPor: saida) }
        for await _ in comecou { break }

        let nova = tela(porta, apple: apple, saidas: saidas)
        await nova.confirmarExclusao(saindoPor: saida)

        #expect(chamadas == [conta])
        #expect(porta.chamadasExcluir == 1)
        #expect(nova.exclusaoConcluida)

        terminar?.resume(returning: true)
        await emCurso.value
        #expect(chamadas == [conta])
        #expect(saidas.quantas == 0, "com a saída presa à conta, a saída sem conta não roda")
    }

    @Test("Saída que falha repete numa tela nova, e a que deu certo não repete")
    func saidaQueFalhaRepete() async throws {
        let porta = DublePortaExclusao()
        let conta = try #require(porta.conta)
        let apple = DubleApple(.success("x"))
        var chamadas: [UUID] = []
        let saida: SaidaDaContaExcluida = { conta in
            chamadas.append(conta)
            return chamadas.count > 1
        }

        for _ in 0..<3 {
            await tela(porta, apple: apple, saidas: Saidas()).confirmarExclusao(saindoPor: saida)
        }

        #expect(chamadas == [conta, conta])
        #expect(porta.chamadasExcluir == 1)
    }

    @Test("Falha de verdade solta a trava, também para uma tela nova")
    func falhaLiberaNovaTela() async {
        let porta = DublePortaExclusao()
        porta.resultado = .failure(ErroDaApi(codigo: .semRede))
        let apple = DubleApple(.success("codigo-sintetico"))
        let saidas = Saidas()
        await tela(porta, apple: apple, saidas: saidas).confirmarExclusao()

        porta.resultado = .success(ExclusaoDeConta(perfilRemovidoEm: .now, dadosApagadosAte: try! DataCivil("2026-10-16"), turnosCancelados: 0))
        let nova = tela(porta, apple: apple, saidas: saidas)
        await nova.confirmarExclusao()

        #expect(porta.chamadasExcluir == 2)
        #expect(nova.exclusaoConcluida)
        #expect(saidas.quantas == 1)
    }

    @Test("A resposta chega com outra conta na sessão: a saída não roda em cima dela")
    func respostaComOutraContaNaSessao() async {
        let porta = DublePortaExclusao()
        porta.aoExcluir = { porta.conta = UUID() }
        let saidas = Saidas()
        let vm = tela(porta, apple: DubleApple(.success("x")), saidas: saidas)

        await vm.confirmarExclusao()

        #expect(porta.chamadasExcluir == 1)
        #expect(vm.exclusaoConcluida)
        #expect(saidas.quantas == 0)
        #expect(vm.mensagemErro == TextosExclusaoDeConta.excluidaComOutraConta)
    }

    @Test("A trava é por conta: a exclusão da A não prende a da B")
    func travaPorConta() async throws {
        let porta = DublePortaExclusao()
        let contaA = try #require(porta.conta)
        let saidas = Saidas()
        let apple = DubleApple(.success("x"))
        await tela(porta, apple: apple, saidas: saidas).confirmarExclusao()

        let contaB = UUID()
        porta.conta = contaB
        await tela(porta, apple: apple, saidas: saidas).confirmarExclusao()

        #expect(porta.contasPedidas == [contaA, contaB])
    }

    @Test("Só quem tem a identidade apple é avisado de que a Apple vai pedir confirmação", arguments: [true, false])
    func avisoDaApple(_ temApple: Bool) async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = temApple
        let vm = ExclusaoDeContaViewModel(porta: porta)

        await vm.carregar()

        #expect(vm.vaiPedirApple == temApple)
    }

    @Test("Aviso da Apple é da conta de agora: A tinha Apple, B confirma sem Apple")
    func avisoDaAppleDaContaDeAgora() async {
        let porta = DublePortaExclusao()
        porta.comIdentidadeApple = true
        let vm = tela(porta, apple: DubleApple(.success("x")), saidas: Saidas())
        await vm.carregar()
        #expect(vm.vaiPedirApple)

        porta.conta = UUID()
        porta.comIdentidadeApple = false
        await vm.confirmarExclusao()

        #expect(!vm.vaiPedirApple)
    }
}

private actor ConsultaTurnosControlada {
    let turnos: [Turno]
    var comErro = false
    init(turnos: [Turno]) { self.turnos = turnos }
    func falhar(_ valor: Bool) { comErro = valor }
    func ler() throws -> [Turno] {
        if comErro { throw ErroDaApi(codigo: .semRede) }
        return turnos
    }
}

private final class ApiTurnosComSegundaCasaIndisponivel: ApiClienteEncaminhador, @unchecked Sendable {
    private let segundaCasaID = UUID()
    override func meusEstabelecimentos() async throws -> [EstabelecimentoDaConta] {
        let casas = try await base.meusEstabelecimentos()
        return casas + [EstabelecimentoDaConta(id: segundaCasaID, nome: "Segunda casa", papel: .administrador)]
    }
    override func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel {
        if id == segundaCasaID { throw ErroDaApi(codigo: .semRede) }
        return try await base.painelEstabelecimento(id: id, periodo: periodo)
    }
}
