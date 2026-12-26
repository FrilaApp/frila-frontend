import Foundation

/// Uma função da tabela da convenção coletiva, o texto de apoio que a casa vê embaixo do campo de valor ao publicar
/// (contrato 0.2.142).
///
/// É só texto: nada aqui lê o valor que a casa digitou. Não preenche, não bloqueia, não ordena, não avisa e não registra
/// nada por causa da tabela. Os dois valores são duas situações, e não um mínimo e um máximo.
public struct ValorParaComparar: Sendable, Equatable {
    public let funcaoID: UUID
    /// O título pronto do servidor.
    public let titulo: String
    public let noEstabelecimentoCentavos: Int
    public let foraCentavos: Int
    public let horasLimite: Int
    public let fonte: URL
    /// O instante em que deixa de aparecer: a virada, em Brasília, para o dia seguinte ao último.
    public let venceEm: Date

    /// `nil` quando a linha vem incompleta: o bloco aparece inteiro ou não aparece.
    public init?(funcaoID: UUID, titulo: String, noEstabelecimentoCentavos: Int, foraCentavos: Int, horasLimite: Int,
                 fonte: URL, validoAte: String) {
        guard !titulo.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              noEstabelecimentoCentavos > 0, foraCentavos > 0,
              // Um limite maior que o dia não é de turno, e um número enorme estouraria a conta em minutos.
              (1...24).contains(horasLimite),
              fonte.scheme?.lowercased() == "https", let servidor = fonte.host(), !servidor.isEmpty,
              let venceEm = Self.vencimento(de: validoAte) else { return nil }
        self.funcaoID = funcaoID
        self.titulo = titulo
        self.noEstabelecimentoCentavos = noEstabelecimentoCentavos
        self.foraCentavos = foraCentavos
        self.horasLimite = horasLimite
        self.fonte = fonte
        self.venceEm = venceEm
    }

    public func vale(em instante: Date) -> Bool { instante < venceEm }

    /// Quanto dura o turno quando passa do limite da tabela; `nil` dentro do limite ou sem turno válido.
    public func duracaoAlemDoLimite(inicio: Date, fim: Date) -> (horas: Int, minutos: Int)? {
        let minutos = Int((fim.timeIntervalSince(inicio) / 60).rounded(.down))
        guard minutos > horasLimite * 60 else { return nil }
        return (minutos / 60, minutos % 60)
    }

    /// "2027-04-30" vale o dia 30 inteiro, em Brasília. Data que não existe não vale.
    private static func vencimento(de validoAte: String) -> Date? {
        let partes = validoAte.split(separator: "-", omittingEmptySubsequences: false)
        guard partes.count == 3, partes[0].count == 4, partes[1].count == 2, partes[2].count == 2,
              let ano = Int(partes[0]), let mes = Int(partes[1]), let dia = Int(partes[2]),
              let fuso = TimeZone(identifier: "America/Sao_Paulo") else { return nil }
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = fuso
        let componentes = DateComponents(year: ano, month: mes, day: dia)
        guard componentes.isValidDate(in: calendario), let inicioDoDia = calendario.date(from: componentes) else { return nil }
        return calendario.date(byAdding: .day, value: 1, to: inicioDoDia)
    }
}
