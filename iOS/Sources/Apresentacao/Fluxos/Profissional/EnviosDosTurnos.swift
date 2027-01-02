import Foundation

/// O envio de cada turno na sessão. Por enquanto, cada tela segue com o seu.
@MainActor
final class EnviosDosTurnos {
    /// A presença do turno.
    func presenca(turnoID: UUID, criando: () -> PresencaDoTurnoViewModel) -> PresencaDoTurnoViewModel {
        criando()
    }

    /// Liga a tela ao "a caminho" do turno dela.
    func adotar(_ tela: MeuTurnoViewModel) {}
}
