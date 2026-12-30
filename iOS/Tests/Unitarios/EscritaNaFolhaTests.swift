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

    private func pendente(_ pendia: Bool, de antes: EscritaNaFolha<String>, para depois: EscritaNaFolha<String>,
                          fim: Bool = false) -> Bool {
        EscritaNaFolha.ajustePendente(pendia, de: antes, para: depois, cursorSempreNoFim: fim)
    }

    @Test("Ao abrir o teclado só há ajuste com o cursor no fim: campo vazio ou o de valor")
    func ajusteArma() {
        let semFoco = escrita("sobre", "", escrevendo: false)
        #expect(pendente(false, de: semFoco, para: escrita("sobre", "")))
        #expect(!pendente(false, de: semFoco, para: escrita("sobre", "Trabalho com eventos")))
        #expect(pendente(false, de: semFoco, para: escrita("valor", "2500"), fim: true))
        #expect(!pendente(true, de: escrita("sobre", ""), para: semFoco))
        #expect(!pendente(true, de: escrita("sobre", ""), para: escrita("sobre", "G")))
    }

    @Test("Passar para um campo já preenchido antes do aviso do teclado encerra o ajuste")
    func ajusteCaiAoTrocarDeCampo() {
        let vazio = escrita("onde", "")
        let cheio = escrita("sobre", "Trabalho com eventos há dois anos")
        #expect(!pendente(true, de: vazio, para: cheio))
        // Entre campos vazios, ou de valor, o que estava à espera continua.
        #expect(pendente(true, de: vazio, para: escrita("sobre", "")))
        #expect(pendente(true, de: escrita("valor-1", "100"), para: escrita("valor-2", "200"), fim: true))
        // Com o teclado já aberto, trocar de campo não arma de novo: puxaria a folha no arrasto seguinte.
        #expect(!pendente(false, de: cheio, para: vazio))
    }

    @Test("Ganhar o foco não é digitar, mesmo num campo que já tem texto")
    func ganhoDeFoco() {
        // Sem foco a folha observa o campo de sempre, com texto vazio.
        let semFoco = escrita("sobre", "", escrevendo: false)
        #expect(!EscritaNaFolha.digitouNoFim(de: semFoco, para: escrita("sobre", "Trabalho com eventos")))
        #expect(!EscritaNaFolha.digitouNoFim(de: escrita("sobre", "Trabalho com eventos"), para: semFoco))
    }

    @Test("Foco, arraste, teclado que termina de abrir e rodapé que sobe: a folha fica onde a pessoa deixou")
    func arrasteDesarmaOsAjustes() {
        var ajustes = AjustesDaEscrita()
        let fora = escrita("responsavel", "Bistrô", escrevendo: false)
        let dentro = escrita("responsavel", "Bistrô")
        _ = ajustes.mudou(de: fora, para: dentro, cursorSempreNoFim: true)

        ajustes.arrastouAFolha()
        let aoAbrir = ajustes.tecladoAbriu()
        let aoSubir = ajustes.rodapeSubiu()

        #expect(!aoAbrir)
        #expect(!aoSubir)
        #expect(ajustes.arrastou, "nem a mudança de altura do teclado puxa de volta")
    }

    @Test("Depois do arraste, um foco novo volta a ajustar ao abrir o teclado e ao subir o rodapé")
    func focoNovoRearma() {
        var ajustes = AjustesDaEscrita()
        let fora = escrita("responsavel", "Bistrô", escrevendo: false)
        let dentro = escrita("responsavel", "Bistrô")
        _ = ajustes.mudou(de: fora, para: dentro, cursorSempreNoFim: true)
        ajustes.arrastouAFolha()

        _ = ajustes.mudou(de: dentro, para: fora, cursorSempreNoFim: true)
        _ = ajustes.mudou(de: fora, para: dentro, cursorSempreNoFim: true)

        #expect(!ajustes.arrastou)
        let aoAbrir = ajustes.tecladoAbriu()
        let aoSubir = ajustes.rodapeSubiu()
        let outraVez = ajustes.rodapeSubiu()
        #expect(aoAbrir)
        #expect(aoSubir)
        #expect(!outraVez, "uma vez só")
    }

    @Test("Trocar de campo depois do arraste volta a acompanhar o teclado; digitar também")
    func trocaDeCampoEDigitacaoRetomam() {
        var ajustes = AjustesDaEscrita()
        let valor = escrita("valor", "1")
        let nome = escrita("responsavel", "Bistrô")
        ajustes.arrastouAFolha()
        _ = ajustes.mudou(de: valor, para: nome, cursorSempreNoFim: true)
        #expect(!ajustes.arrastou)

        ajustes.arrastouAFolha()
        let mostrar = ajustes.mudou(de: nome, para: escrita("responsavel", "Bistrô I"), cursorSempreNoFim: true)
        #expect(mostrar)
        #expect(!ajustes.arrastou)
    }

    @Test("Sem arraste, o ajuste de abrir o teclado e o do rodapé seguem como antes, uma vez cada")
    func semArrasteNadaMuda() {
        var ajustes = AjustesDaEscrita()
        _ = ajustes.mudou(de: escrita("sobre", "", escrevendo: false), para: escrita("sobre", ""), cursorSempreNoFim: false)

        let aoAbrir = ajustes.tecladoAbriu()
        let abriuOutraVez = ajustes.tecladoAbriu()
        let aoSubir = ajustes.rodapeSubiu()
        let subiuOutraVez = ajustes.rodapeSubiu()
        #expect(aoAbrir)
        #expect(!abriuOutraVez)
        #expect(aoSubir)
        #expect(!subiuOutraVez)
    }
}
