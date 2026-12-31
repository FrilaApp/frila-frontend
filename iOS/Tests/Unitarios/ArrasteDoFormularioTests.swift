import Testing
@testable import FrilaApresentacao

@Suite("Arraste no formulário com um campo em foco")
struct ArrasteDoFormularioTests {
    @Test("Depois do arraste, o campo em foco deixa de ser trazido à vista")
    func arrastou() {
        var arraste = FrilaArrasteDoFormulario()
        #expect(arraste.podeMostrar("endereco"))

        arraste.arrastou(comFocoEm: "endereco")

        #expect(!arraste.podeMostrar("endereco"))
        arraste.focoMudou(para: "endereco")
        #expect(!arraste.podeMostrar("endereco"), "a mesma medida do campo não é um foco novo")
    }

    @Test("Arrastar sem campo em foco não guarda nada")
    func semFoco() {
        var arraste = FrilaArrasteDoFormulario()

        arraste.arrastou(comFocoEm: nil)

        #expect(arraste.podeMostrar("endereco"))
    }

    @Test("Outro campo, nenhum campo, digitar ou o teclado de volta religam o ajuste")
    func religa() {
        var arraste = FrilaArrasteDoFormulario()

        arraste.arrastou(comFocoEm: "endereco")
        arraste.focoMudou(para: "traje")
        #expect(arraste.podeMostrar("traje") && arraste.podeMostrar("endereco"))

        arraste.arrastou(comFocoEm: "endereco")
        arraste.focoMudou(para: nil)
        #expect(arraste.podeMostrar("endereco"))

        arraste.arrastou(comFocoEm: "endereco")
        arraste.pediuOCampo()
        #expect(arraste.podeMostrar("endereco"))
    }
}
