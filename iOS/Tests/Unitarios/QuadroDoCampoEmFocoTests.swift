import CoreGraphics
import Observation
import Testing
@testable import FrilaApresentacao

@Suite("Coordenador do teclado: o quadro do campo em foco")
@MainActor
struct QuadroDoCampoEmFocoTests {
    private final class Contador: @unchecked Sendable { var avisos = 0 }

    @Test("Mover o campo em foco não avisa quem observa; no iOS 26 o aviso puxava a rolagem de volta até o cursor")
    func moverOCampoNaoAvisa() {
        let coordenador = FrilaOutsideTapCoordinator()
        coordenador.setActiveKeyboard(fieldID: "relato", fieldFrame: .zero) {}
        let contador = Contador()
        withObservationTracking { _ = coordenador.activeKeyboardFrame } onChange: { contador.avisos += 1 }
        let novo = CGRect(x: 0, y: 40, width: 100, height: 60)

        coordenador.updateActiveKeyboardFrame(fieldID: "relato", frame: novo)

        #expect(contador.avisos == 0)
        #expect(coordenador.activeKeyboardFrame == novo, "o toque fora continua vendo onde o campo está")
    }

    @Test("Campo que sai de foco continua avisando, e o quadro de outro campo não é trocado")
    func sairDoFocoAvisa() {
        let coordenador = FrilaOutsideTapCoordinator()
        let quadro = CGRect(x: 1, y: 2, width: 3, height: 4)
        coordenador.setActiveKeyboard(fieldID: "relato", fieldFrame: quadro) {}
        let contador = Contador()
        withObservationTracking { _ = coordenador.activeKeyboardFrame } onChange: { contador.avisos += 1 }

        coordenador.updateActiveKeyboardFrame(fieldID: "outro", frame: .zero)
        #expect(coordenador.activeKeyboardFrame == quadro)
        coordenador.clearActiveKeyboard(fieldID: "relato")

        #expect(contador.avisos == 1 && coordenador.activeKeyboardFrame == nil)
    }
}
