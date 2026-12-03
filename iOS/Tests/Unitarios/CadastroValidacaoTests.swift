import Foundation
import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private struct RelogioDoCadastro: Relogio { let agora: Date }

@Suite("Cadastro: nascimento e telefone plausíveis") @MainActor
struct CadastroValidacaoTests {
    @Test(arguments: ["20987654321", "52987654321", "11887654321", "1161234567", "11999999999", "1133333333", "+11111111111"])
    func telefoneRecusado(_ telefone: String) {
        #expect(CadastroViewModel.normalizarTelefone(telefone) == nil)
    }
    @Test(arguments: ["(11) 98765-4321", "+55 11 98765-4321", "011987654321"])
    func celularAceito(_ telefone: String) {
        #expect(CadastroViewModel.normalizarTelefone(telefone) == "+5511987654321")
    }
    @Test func mascaraPermiteEstrangeiroProgressivamente() {
        var texto = ""
        for digito in "+351912345678" {
            texto = CadastroViewModel.formatarTelefone(texto + String(digito), textoAnterior: texto)
        }
        #expect(texto == "+351912345678")
        #expect(CadastroViewModel.normalizarTelefone(texto) == texto)
    }
    @Test func preservaFixoEDdd55() {
        #expect(CadastroViewModel.normalizarTelefone("55 3333-4444") == "+555533334444")
        #expect(CadastroViewModel.normalizarDataNascimento("31/04/1995") == nil)
    }
    @Test(arguments: ["01/01/1000", "03/12/1925", "04/12/2026", "31/04/1995"])
    func nascimentoRecusadoAntesDaApi(_ texto: String) async {
        let vm = CadastroViewModel(api: ApiClienteEmMemoria(), email: "validacao@frila.test",
            relogio: RelogioDoCadastro(agora: ISO8601DateFormatter().date(from: "2026-12-03T12:00:00Z")!))
        vm.nome = "Pessoa Teste"
        vm.telefone = "11987654321"
        vm.nascimentoTexto = texto
        vm.aceitouTermos = true
        #expect(await vm.criarConta() == nil)
        #expect(vm.campoComErro == .nascimento)
        #expect(vm.erro == "Informe uma data de nascimento válida.")
    }
    @Test(arguments: ["1926-12-03", "1925-12-04", "2008-12-03"])
    func limitesValidos(_ texto: String) throws {
        #expect(CadastroViewModel.nascimentoValido(try DataCivil(texto), hoje: try DataCivil("2026-12-03")))
    }
    @Test func limiteBissexto() throws {
        let nascimento = try DataCivil("1924-02-29")
        #expect(CadastroViewModel.nascimentoValido(nascimento, hoje: try DataCivil("2025-02-28")))
        #expect(!CadastroViewModel.nascimentoValido(nascimento, hoje: try DataCivil("2025-03-01")))
    }
}
