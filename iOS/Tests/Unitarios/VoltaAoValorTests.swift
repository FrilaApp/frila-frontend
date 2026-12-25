@testable import FrilaApresentacao
import Testing

@Suite("Publicar vaga: a volta à página do valor depois do OK")
struct VoltaAoValorTests {
    @Test("Confirmou o valor e o teclado saiu: volta, e uma vez só")
    func voltaUmaVez() {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        #expect(volta.tecladoSaiu())
        #expect(!volta.tecladoSaiu())
    }

    @Test("Outro campo antes de o teclado sair: a tela não volta ao valor quando ele fechar")
    func outroCampoApagaAVolta() {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        volta.comecouAEditar()
        #expect(!volta.tecladoSaiu())
    }

    @Test("Sem o OK, como ao fechar arrastando, a tela fica onde está")
    func semOkNaoVolta() {
        var volta = FrilaVoltaAoValor()
        volta.comecouAEditar()
        #expect(!volta.tecladoSaiu())
    }
}
