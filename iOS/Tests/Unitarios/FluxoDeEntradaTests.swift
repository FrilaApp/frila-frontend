import Foundation
import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

@Suite("Fluxo de entrada após sair ou revogar sessão (YzW5Am3U D1)")
@MainActor
struct FluxoDeEntradaTests {
    @Test("Concluir entrada após desafio de dispositivo limpa código e volta rota para senha")
    func concluirAposDesafioLimpaEstadoDaEntrada() {
        let api = ApiClienteEmMemoria(cenario: .primeiroAcesso)
        let estado = EstadoDoFluxoDeEntrada(api: api)

        #expect(estado.rotaAtual == .senha(email: ""))
        #expect(estado.codigoVM == nil)

        // Simula entrada com e-mail e senha que exige confirmação do dispositivo
        estado.encaminharDestino(
            .desafioOTP(email: "casa@example.invalid", desafioID: "desafio-1", reenviarEmSegundos: 60),
            aoConcluir: { _ in Issue.record("Não deveria concluir durante desafio OTP") }
        )
        #expect(estado.rotaAtual == .desafioDispositivo(email: "casa@example.invalid", desafioID: "desafio-1"))
        #expect(estado.codigoVM != nil)
        estado.codigoVM?.codigo = "123456"
        #expect(estado.codigoVM?.codigo == "123456")

        // Conclui a entrada após confirmar o código
        var destinoRecebido: DestinoAposEntrada?
        estado.encaminharDestino(.destino(.contratante)) { destino in
            destinoRecebido = destino
        }

        // Ao voltar para a entrada depois de sair ou ter sessão revogada, não pode reabrir Confirme este dispositivo
        #expect(destinoRecebido == .contratante)
        #expect(estado.rotaAtual == .senha(email: ""))
        #expect(estado.codigoVM == nil)
        #expect(estado.entradaComSenhaVM == nil)
        #expect(estado.recuperacaoVM == nil)
        #expect(estado.destinoAposDefinirSenha == nil)
        #expect(estado.cadastroVM == nil)
    }

    @Test("Concluir cadastro limpa cadastroVM e volta rota para senha")
    func concluirCadastroLimpaEstado() {
        let api = ApiClienteEmMemoria(cenario: .primeiroAcesso)
        let estado = EstadoDoFluxoDeEntrada(api: api)

        estado.encaminharDestino(.cadastro(email: "novo@example.invalid"), aoConcluir: { _ in })
        #expect(estado.rotaAtual == .cadastro(email: "novo@example.invalid"))
        #expect(estado.cadastroVM != nil)

        var destinoRecebido: DestinoAposEntrada?
        estado.concluirCadastro(.profissional) { destino in
            destinoRecebido = destino
        }

        #expect(destinoRecebido == .profissional)
        #expect(estado.rotaAtual == .senha(email: ""))
        #expect(estado.cadastroVM == nil)
    }

    @Test("Enquanto desafio está em andamento, código digitado permanece preservado")
    func desafioEmAndamentoNaoLimpaCodigo() {
        let api = ApiClienteEmMemoria(cenario: .primeiroAcesso)
        let estado = EstadoDoFluxoDeEntrada(api: api)

        estado.encaminharDestino(
            .desafioOTP(email: "casa@example.invalid", desafioID: "desafio-2", reenviarEmSegundos: 45),
            aoConcluir: { _ in }
        )
        estado.codigoVM?.codigo = "654321"

        #expect(estado.rotaAtual == .desafioDispositivo(email: "casa@example.invalid", desafioID: "desafio-2"))
        #expect(estado.codigoVM?.codigo == "654321")
    }

    @Test("Voltar da tela de desafio para senha descarta codigoVM anterior")
    func voltarDoDesafioDescartaCodigoVM() {
        let api = ApiClienteEmMemoria(cenario: .primeiroAcesso)
        let estado = EstadoDoFluxoDeEntrada(api: api)

        estado.encaminharDestino(
            .desafioOTP(email: "casa@example.invalid", desafioID: "desafio-3", reenviarEmSegundos: 60),
            aoConcluir: { _ in }
        )
        estado.codigoVM?.codigo = "111222"

        estado.voltarParaSenha(email: "casa@example.invalid")

        #expect(estado.rotaAtual == .senha(email: "casa@example.invalid"))
        #expect(estado.codigoVM == nil)
        #expect(estado.entradaComSenhaVM != nil)
    }
}
