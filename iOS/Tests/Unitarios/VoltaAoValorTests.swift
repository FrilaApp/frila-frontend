@testable import FrilaApresentacao
import Testing

@Suite("Publicar vaga: a volta à página do valor depois do OK")
struct VoltaAoValorTests {
    @Test("Confirmou o valor e o teclado saiu: volta, e uma vez só")
    func voltaUmaVez() {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        let primeira = volta.tecladoSaiu()
        let segunda = volta.tecladoSaiu()
        #expect(primeira && !segunda)
    }

    @Test("Outro campo antes de o teclado sair: a tela não volta ao valor quando ele fechar")
    func outroCampoApagaAVolta() {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        volta.comecouAEditar()
        let voltou = volta.tecladoSaiu()
        #expect(!voltou)
    }

    @Test("Sem o OK, como ao fechar arrastando, a tela fica onde está")
    func semOkNaoVolta() {
        var volta = FrilaVoltaAoValor()
        volta.comecouAEditar()
        let voltou = volta.tecladoSaiu()
        #expect(!voltou)
    }

    @Test("Volta dada com a folha rolando: repete quando ela assenta, uma vez só")
    func repeteAoAssentar() {
        var volta = FrilaVoltaAoValor()
        _ = volta.rolagemMudou(parada: false, noDedo: false)
        volta.confirmouOValor()
        _ = volta.tecladoSaiu()
        _ = volta.tecladoSaiu()
        let primeira = volta.rolagemMudou(parada: true, noDedo: false)
        _ = volta.rolagemMudou(parada: false, noDedo: false)
        let segunda = volta.rolagemMudou(parada: true, noDedo: false)
        #expect(primeira && !segunda)
    }

    @Test("Volta dada com a folha parada: não há o que repetir")
    func folhaParadaNaoRepete() {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        _ = volta.tecladoSaiu()
        _ = volta.rolagemMudou(parada: false, noDedo: false)
        let repetiu = volta.rolagemMudou(parada: true, noDedo: false)
        #expect(!repetiu)
    }

    @Test("Dedo na folha, outro campo ou salto de etapa antes de assentar: a pessoa não é puxada de volta", arguments: 0...2)
    func quemSeguiuAdianteFica(como: Int) {
        var volta = FrilaVoltaAoValor()
        _ = volta.rolagemMudou(parada: false, noDedo: false)
        volta.confirmouOValor()
        _ = volta.tecladoSaiu()
        switch como {
        case 0: _ = volta.rolagemMudou(parada: false, noDedo: true)
        case 1: volta.comecouAEditar()
        default: volta.seguiuAdiante()
        }
        let repetiu = volta.rolagemMudou(parada: true, noDedo: false)
        #expect(!repetiu)
    }

    @Test("Dedo na folha, outro campo ou salto de etapa depois do OK e antes de o teclado sair: não volta", arguments: 0...2)
    func quemSeguiuAdianteAntesDeOTecladoSairFica(como: Int) {
        var volta = FrilaVoltaAoValor()
        volta.confirmouOValor()
        switch como {
        case 0: _ = volta.rolagemMudou(parada: false, noDedo: true)
        case 1: volta.comecouAEditar()
        default: volta.seguiuAdiante()
        }
        let voltou = volta.tecladoSaiu()
        let repetiu = volta.rolagemMudou(parada: true, noDedo: false)
        #expect(!voltou && !repetiu)
    }
}
