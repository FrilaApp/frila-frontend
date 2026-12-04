import Foundation
@testable import FrilaApresentacao
import FrilaDados
import Testing

struct ExtratorDeCodigoTests {
    @Test("Só dígitos")
    func soDigitos() {
        #expect(ExtratorDeCodigo.extrair(de: "123456") == "123456")
    }

    @Test("Com sujeira ao redor")
    func comSujeira() {
        #expect(ExtratorDeCodigo.extrair(de: "Seu código: 123456") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "  \n123456\n ") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "Código 123456. Vale por 10 minutos.") == "123456")
    }

    @Test("Espaço e traço dentro do código")
    func separadores() {
        #expect(ExtratorDeCodigo.extrair(de: "123 456") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "123-456") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "Código: 12 34 56") == "123456")
    }

    @Test("Vazio ou sem números")
    func vazio() {
        #expect(ExtratorDeCodigo.extrair(de: "") == nil)
        #expect(ExtratorDeCodigo.extrair(de: "   ") == nil)
        #expect(ExtratorDeCodigo.extrair(de: "sem código aqui") == nil)
    }

    @Test("Dígitos de menos ou de mais")
    func tamanhoErrado() {
        #expect(ExtratorDeCodigo.extrair(de: "12345") == nil)
        #expect(ExtratorDeCodigo.extrair(de: "1234567") == nil)
        #expect(ExtratorDeCodigo.extrair(de: "12345678") == nil)
    }

    @Test("Vários números: aceita só quando há um código possível")
    func variosNumeros() {
        #expect(ExtratorDeCodigo.extrair(de: "Pedido 12345678, código 123456") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "Código 123456, expira em 10 min") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "123456 e depois 123456") == "123456")
        #expect(ExtratorDeCodigo.extrair(de: "123456 ou 654321") == nil)
    }
}

@MainActor
struct ColarCodigoTests {
    private func criar() -> CodigoViewModel {
        CodigoViewModel(api: ApiClienteEmMemoria(cenario: .primeiroAcesso), email: "novo@frila.app")
    }

    @Test("Colagem nativa preenche o campo com o código extraído")
    func preenche() {
        let vm = criar()
        vm.codigo = "Seu código: 123-456"
        #expect(vm.codigo == "123456")
        #expect(vm.codigoValido)
        #expect(vm.avisoDeColagem == nil)
    }

    @Test("Colagem nativa sem código válido mantém o valor anterior e avisa")
    func semCodigo() {
        let vm = criar()
        vm.codigo = "12"
        vm.codigo = "12nada por aqui"
        #expect(vm.codigo == "12")
        #expect(vm.avisoDeColagem != nil)
    }

    @Test("Colagem nativa válida depois de aviso limpa o aviso")
    func limpaAvisoAoColarCodigoValido() {
        let vm = criar()
        vm.codigo = "nada por aqui"
        #expect(vm.codigo == "")
        #expect(vm.avisoDeColagem != nil)
        vm.codigo = "654321"
        #expect(vm.avisoDeColagem == nil)
        #expect(vm.codigo == "654321")
    }

    @Test("Colagem direta no campo extrai o código de texto com espaços ou sujeira sem enviar")
    func colagemDiretaNoCampo() async {
        let vm = criar()
        vm.codigo = "Seu código: 123 456"
        #expect(vm.codigo == "123456")
        #expect(vm.codigoValido)
        #expect(!vm.carregando)

        vm.codigo = "Pedido 99: 654-321"
        #expect(vm.codigo == "654321")
        #expect(!vm.carregando)
    }

    @Test("Colagem ambígua ou com dígitos demais rejeita, preserva valor anterior e avisa")
    func rejeitaAmbiguaOuLonga() {
        let vm = criar()
        vm.codigo = "12"

        vm.codigo = "123456 ou 654321"
        #expect(vm.codigo == "12")
        #expect(vm.avisoDeColagem != nil)

        vm.codigo = "1234567"
        #expect(vm.codigo == "12")
        #expect(vm.avisoDeColagem != nil)

        vm.codigo = "12 abc 3456"
        #expect(vm.codigo == "12")
        #expect(vm.avisoDeColagem != nil)

        vm.codigo = "123456"
        #expect(vm.codigo == "123456")
        #expect(vm.avisoDeColagem == nil)

        vm.codigo = "123456 ou 654321"
        #expect(vm.codigo == "123456")
        #expect(vm.avisoDeColagem != nil)

        vm.codigo = "654321"
        #expect(vm.codigo == "654321")
        #expect(vm.avisoDeColagem == nil)
    }

    @Test("Digitação manual do sétimo dígito trunca sem aviso de colagem")
    func digitacaoManualSetimoDigito() {
        let vm = criar()
        vm.codigo = "123456"
        vm.codigo = "1234567"
        #expect(vm.codigo == "123456")
        #expect(vm.avisoDeColagem == nil)
    }
}
