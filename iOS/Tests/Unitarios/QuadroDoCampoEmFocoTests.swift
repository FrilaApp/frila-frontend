import CoreGraphics
import Observation
import Testing
@testable import FrilaApresentacao

@Suite("Coordenador do teclado: o quadro do campo em foco")
@MainActor
struct QuadroDoCampoEmFocoTests {
    private final class Contador: @unchecked Sendable { var avisos = 0 }

    @Test("Rolar (o campo muda de lugar, não de tamanho) não avisa; no iOS 26 o aviso puxava a rolagem até o cursor")
    func moverOCampoNaoAvisa() {
        let coordenador = FrilaOutsideTapCoordinator()
        coordenador.setActiveKeyboard(fieldID: "relato", fieldFrame: CGRect(x: 0, y: 200, width: 100, height: 60)) {}
        let contador = Contador()
        withObservationTracking { _ = coordenador.activeKeyboardFrame } onChange: { contador.avisos += 1 }
        let novo = CGRect(x: 0, y: 40, width: 100, height: 60)

        coordenador.updateActiveKeyboardFrame(fieldID: "relato", frame: novo)

        #expect(contador.avisos == 0)
        #expect(coordenador.activeKeyboardFrame == novo, "o toque fora continua vendo onde o campo está")
    }

    @Test("O campo que cresce (a pessoa está escrevendo) avisa: é o que traz a linha do cursor para cima do teclado")
    func crescerAvisa() {
        let coordenador = FrilaOutsideTapCoordinator()
        coordenador.setActiveKeyboard(fieldID: "recado", fieldFrame: CGRect(x: 0, y: 200, width: 100, height: 60)) {}
        let contador = Contador()
        withObservationTracking { _ = coordenador.activeKeyboardFrame } onChange: { contador.avisos += 1 }
        let maior = CGRect(x: 0, y: 200, width: 100, height: 90)

        coordenador.updateActiveKeyboardFrame(fieldID: "recado", frame: maior)

        #expect(contador.avisos == 1)
        #expect(coordenador.activeKeyboardFrame == maior)
    }

    @Test("Escrever avisa mesmo sem o campo mudar de tamanho (na altura máxima ele rola por dentro); outro campo não")
    func escreverAvisa() {
        let coordenador = FrilaOutsideTapCoordinator()
        coordenador.setActiveKeyboard(fieldID: "recado", fieldFrame: CGRect(x: 0, y: 200, width: 100, height: 60)) {}
        let contador = Contador()
        withObservationTracking { _ = coordenador.activeKeyboardFrame } onChange: { contador.avisos += 1 }

        coordenador.campoEmFocoRecebeuTexto(fieldID: "outro")
        #expect(contador.avisos == 0)
        coordenador.campoEmFocoRecebeuTexto(fieldID: "recado")

        #expect(contador.avisos == 1 && coordenador.activeKeyboardFrame != nil)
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
