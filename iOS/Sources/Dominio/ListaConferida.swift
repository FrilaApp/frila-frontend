/// Uma lista lida do servidor e quantos itens dela ficaram de fora por não seguirem o contrato. O item inválido não
/// derruba a tela, mas quem precisa saber se viu tudo pergunta aqui: resposta com item descartado é leitura incompleta.
public struct ListaConferida<Item: Sendable>: Sendable {
    public let itens: [Item]
    public let descartados: Int

    public init(_ itens: [Item], descartados: Int = 0) {
        self.itens = itens
        self.descartados = descartados
    }

    public var completa: Bool { descartados == 0 }
}
