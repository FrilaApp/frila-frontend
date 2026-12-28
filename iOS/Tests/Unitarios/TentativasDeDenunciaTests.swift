import Foundation
@testable import FrilaDados
import FrilaDominio
import Testing

@Suite("Chave da denúncia: encerrada, não volta, mesmo com o Keychain falhando depois de gravar")
struct TentativasDeDenunciaTests {
    private final class Relogio: @unchecked Sendable { var agora = Date(timeIntervalSince1970: 1_800_000_000) }

    private let conta = UUID()
    private let alvo = Alvo(tipo: .profissional, id: UUID())

    /// O mesmo pedido, cada vez com a chave nova que o app geraria.
    private func denuncia() -> Denuncia {
        Denuncia(alvo: alvo, motivo: .assedio, relato: "Relato com informação suficiente.", chave: UUID())
    }

    @Test("Falha só na remoção, depois de a gravação inicial dar certo: a chave confirmada não volta")
    func remocaoFalha() throws {
        let guarda = TentativasEmMemoria()
        let tentativas = TentativasDeDenuncia(armazenamento: guarda)
        let primeira = tentativas.reservar(denuncia(), conta: conta)
        guarda.falharAoRemover = true
        tentativas.esquecer(primeira, conta: conta)
        let outra = denuncia()
        #expect(tentativas.reservar(outra, conta: conta) == outra.chave)
        guarda.falharAoRemover = false
        #expect(TentativasDeDenuncia(armazenamento: guarda).reservar(denuncia(), conta: conta) == outra.chave,
                "o que ficou guardado é a chave nova, não a confirmada")
    }

    @Test("Falha só na leitura na hora de confirmar: a chave confirmada não volta, e sai do aparelho quando ele volta")
    func leituraFalha() throws {
        let guarda = TentativasEmMemoria()
        let tentativas = TentativasDeDenuncia(armazenamento: guarda)
        let primeira = tentativas.reservar(denuncia(), conta: conta)
        guarda.falharAoLer = true
        tentativas.esquecer(primeira, conta: conta)
        guarda.falharAoLer = false
        let outra = denuncia()
        #expect(tentativas.reservar(outra, conta: conta) == outra.chave)
        #expect(TentativasDeDenuncia(armazenamento: guarda).reservar(denuncia(), conta: conta) == outra.chave)
    }

    @Test("Saída da conta com falha na remoção: a chave não volta, e a remoção é repetida")
    func saidaComFalha() throws {
        let guarda = TentativasEmMemoria()
        let tentativas = TentativasDeDenuncia(armazenamento: guarda)
        let primeira = tentativas.reservar(denuncia(), conta: conta)
        guarda.falharAoRemover = true
        tentativas.limpar(conta: conta)
        let outra = denuncia()
        #expect(tentativas.reservar(outra, conta: conta) == outra.chave)
        #expect(outra.chave != primeira)
        guarda.falharAoRemover = false
        #expect(TentativasDeDenuncia(armazenamento: guarda).reservar(denuncia(), conta: conta) == outra.chave)
    }

    @Test("A chave vale 24 horas: vencida, com hora no futuro ou sem hora, é ignorada e apagada na leitura")
    func prazo() throws {
        let guarda = TentativasEmMemoria(), relogio = Relogio()
        func abrir() -> TentativasDeDenuncia { TentativasDeDenuncia(armazenamento: guarda, agora: { relogio.agora }) }
        let primeira = abrir().reservar(denuncia(), conta: conta)
        relogio.agora += 24 * 3600 - 1
        #expect(abrir().reservar(denuncia(), conta: conta) == primeira)
        relogio.agora += 1
        let vencida = denuncia()
        #expect(abrir().reservar(vencida, conta: conta) == vencida.chave)
        relogio.agora -= 3600
        let doFuturo = denuncia()
        #expect(abrir().reservar(doFuturo, conta: conta) == doFuturo.chave)
        // O formato sem hora, só a chave.
        try guarda.gravar(Data(#"{"resumo":"00000000-0000-0000-0000-000000000001"}"#.utf8), conta: conta.uuidString)
        guarda.falharAoGravar = true
        _ = abrir().reservar(denuncia(), conta: conta)
        #expect(try guarda.ler(conta: conta.uuidString) == nil, "apagada na leitura")
    }

    @Test("Gravada com sucesso, a chave segue valendo na mesma execução mesmo que a leitura falhe depois", arguments: [false, true])
    func leituraFalhaDepoisDeGravar(reaberto: Bool) throws {
        let guarda = TentativasEmMemoria()
        var tentativas = TentativasDeDenuncia(armazenamento: guarda)
        let a = tentativas.reservar(denuncia(), conta: conta)
        if reaberto {
            // Uma leitura boa depois de reabrir, por causa de outro pedido, também fica lembrada.
            tentativas = TentativasDeDenuncia(armazenamento: guarda)
            _ = tentativas.reservar(Denuncia(alvo: alvo, motivo: .outro, relato: "Outro relato, também longo.", chave: UUID()), conta: conta)
        }
        guarda.falharAoLer = true
        #expect(tentativas.reservar(denuncia(), conta: conta) == a)
    }

    @Test("Só com a memória (leitura falhando), confirmar, sair da conta e passar 24 horas continuam valendo")
    func soNaMemoria() throws {
        let guarda = TentativasEmMemoria(), relogio = Relogio()
        let tentativas = TentativasDeDenuncia(armazenamento: guarda, agora: { relogio.agora })
        var chave = tentativas.reservar(denuncia(), conta: conta)
        guarda.falharAoLer = true
        func outra() -> UUID { tentativas.reservar(denuncia(), conta: conta) }
        #expect(outra() == chave)
        tentativas.esquecer(chave, conta: conta)
        relogio.agora += 1
        #expect(outra() != chave, "confirmada")
        chave = outra()
        tentativas.limpar(conta: conta)
        relogio.agora += 1
        #expect(outra() != chave, "a conta saiu")
        chave = outra()
        relogio.agora += 24 * 3600
        #expect(outra() != chave, "venceu")
    }

    @Test("Chave já confirmada que volta numa denúncia (outra tela, aberta antes) não sai de novo", arguments: [true, false])
    func chaveEncerradaDeOutraTela(confirmada: Bool) throws {
        let tentativas = TentativasDeDenuncia(armazenamento: TentativasEmMemoria())
        let daTela = denuncia()
        #expect(tentativas.reservar(daTela, conta: conta) == daTela.chave)
        if confirmada { tentativas.esquecer(daTela.chave, conta: conta) }
        #expect((tentativas.reservar(daTela, conta: conta) == daTela.chave) == !confirmada)
    }

    @Test("Envio sem resposta continua com a mesma chave, também com o aparelho falhando")
    func semResposta() throws {
        let guarda = TentativasEmMemoria()
        let tentativas = TentativasDeDenuncia(armazenamento: guarda)
        let primeira = tentativas.reservar(denuncia(), conta: conta)
        #expect(tentativas.reservar(denuncia(), conta: conta) == primeira)
        guarda.falharAoLer = true
        guarda.falharAoGravar = true
        let semGuardar = TentativasDeDenuncia(armazenamento: guarda)
        let naMemoria = semGuardar.reservar(denuncia(), conta: conta)
        #expect(semGuardar.reservar(denuncia(), conta: conta) == naMemoria)
    }
}
