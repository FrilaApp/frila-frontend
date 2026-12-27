import Foundation

/// Um turno confirmado com quem vai ser bloqueado. O bloqueio vale dali em diante e não mexe nele (contrato 0.2.133):
/// ele segue até o fim, e quem não o quer cancela à parte.
public struct TurnoDePe: Identifiable, Hashable, Sendable {
    public let turno: Turno
    /// A casa do turno, só do lado de quem contrata, que pode ter mais de uma.
    public let casa: String?

    public var id: UUID { turno.id }

    public init(turno: Turno, casa: String? = nil) {
        self.turno = turno
        self.casa = casa
    }

    /// Ainda não começou nem tem chegada registrada; depois disso o turno conta como em andamento.
    public func daParaCancelar(agora: Date) -> Bool {
        turno.checkin == nil && turno.vaga.periodo.inicio > agora
    }

    /// Os confirmados com o alvo, sem saída registrada e que ainda não terminaram.
    public static func com(_ alvoID: UUID, em turnos: [Turno], casa: String? = nil, agora: Date) -> [TurnoDePe] {
        turnos
            .filter { turno in
                turno.estado == .confirmada && turno.contraparte.id == alvoID
                    && turno.checkout == nil && turno.vaga.periodo.fim > agora
            }
            .map { TurnoDePe(turno: $0, casa: casa) }
    }
}
