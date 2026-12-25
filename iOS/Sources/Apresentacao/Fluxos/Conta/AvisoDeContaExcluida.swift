import Observation

/// O que a entrada diz a quem acabou de excluir a conta. Vive no app, porque a tela da exclusão some na saída.
@MainActor @Observable
public final class AvisoDeContaExcluida {
    public var texto: String?

    public init() {}
}
