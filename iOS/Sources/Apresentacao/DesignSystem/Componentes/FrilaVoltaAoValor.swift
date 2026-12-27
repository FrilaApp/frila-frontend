/// A regra de levar a pessoa de volta à página do valor quando o teclado dele sai pelo "OK" (Publicar vaga).
struct FrilaVoltaAoValor: Equatable {
    private(set) var pendente = false

    mutating func confirmouOValor() { pendente = true }

    /// Outro campo, ou o valor outra vez: a pessoa seguiu adiante. Sem isto, um toque em outro campo antes de o teclado
    /// sair deixaria a volta guardada, e a tela pularia para o valor quando ela fechasse o outro teclado.
    mutating func comecouAEditar() { pendente = false }

    /// Se é para voltar ao valor agora. A volta vale uma vez.
    mutating func tecladoSaiu() -> Bool {
        defer { pendente = false }
        return pendente
    }
}
