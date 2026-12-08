import Foundation
import FrilaApresentacao
import FrilaDados
import FrilaDominio
import Testing

private struct RelogioDoCadastro: Relogio { let agora: Date }

@Suite("Cadastro: nascimento plausível") @MainActor
struct CadastroValidacaoTests {
    @Test func rejeitaDataInexistente() {
        #expect(CadastroViewModel.normalizarDataNascimento("31/04/1995") == nil)
    }
    @Test(arguments: ["01/01/1000", "03/12/1925", "04/12/2026", "31/04/1995"])
    func nascimentoRecusadoAntesDaApi(_ texto: String) async {
        let vm = CadastroViewModel(api: ApiClienteEmMemoria(), email: "validacao@frila.test",
            relogio: RelogioDoCadastro(agora: ISO8601DateFormatter().date(from: "2026-12-03T12:00:00Z")!))
        vm.nome = "Pessoa Teste"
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
