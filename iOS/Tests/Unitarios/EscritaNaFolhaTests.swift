import Testing
@testable import FrilaApresentacao

/// Quando a folha puxa a tela até a linha escrita: só ao digitar no fim, nunca ao trocar de campo.
struct EscritaNaFolhaTests {
    private func escrita(_ campo: String, _ texto: String, escrevendo: Bool = true) -> EscritaNaFolha<String> {
        EscritaNaFolha(escrevendo: escrevendo, campo: campo, texto: texto)
    }

    @Test("Digitar no fim puxa; corrigir no meio, apagar ou não mudar o texto, não")
    func digitacao() {
        #expect(EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Gar"), para: escrita("sobre", "Garçom")))
        #expect(EscritaNaFolha.digitouNoFim(de: escrita("sobre", ""), para: escrita("sobre", "G")))
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Garçom"), para: escrita("sobre", "Um Garçom")))
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Garçom"), para: escrita("sobre", "Gar")))
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Garçom"), para: escrita("sobre", "Garçom")))
    }

    @Test("Trocar de campo não é digitar, nos dois sentidos")
    func trocaDeCampo() {
        let vazio = escrita("sobre", "")
        let cheio = escrita("onde", "Bar do Lago, dois anos")
        #expect(!EscritaNaFolha.digitouNoFim(de: vazio, para: cheio))
        #expect(!EscritaNaFolha.digitouNoFim(de: cheio, para: vazio))
        // Um campo cujo texto continua o do outro também é outro campo.
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Bar"), para: cheio))
    }

    @Test("Uma tecla no meio também é digitar: encerra o ajuste de teclado aberto")
    func teclaNoMeio() {
        #expect(EscritaNaFolha.digitou(de: escrita("sobre", "Garçom"), para: escrita("sobre", "Um Garçom")))
        #expect(!EscritaNaFolha.digitou(de: escrita("sobre", "Garçom"), para: escrita("sobre", "Garçom")))
        #expect(!EscritaNaFolha.digitou(de: escrita("sobre", "", escrevendo: false), para: escrita("sobre", "Garçom")))
    }

    @Test("Ganhar o foco não é digitar, mesmo num campo que já tem texto")
    func ganhoDeFoco() {
        // Sem foco a folha observa o campo de sempre, com texto vazio.
        let semFoco = escrita("sobre", "", escrevendo: false)
        #expect(!EscritaNaFolha.digitouNoFim(de: semFoco, para: escrita("sobre", "Trabalho com eventos")))
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Trabalho com eventos"), para: semFoco))
    }
}
