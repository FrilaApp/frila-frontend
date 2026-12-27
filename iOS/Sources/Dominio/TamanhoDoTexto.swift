import Foundation

public extension String {
    /// O texto como o app manda ao servidor: sem espaços nem linhas nas pontas.
    var aparadoParaEnvio: String { trimmingCharacters(in: .whitespacesAndNewlines) }

    /// O tamanho como o banco conta (`length`): por ponto de código, e não por letra desenhada. A bandeira vale 2.
    var tamanhoNoServidor: Int { aparadoParaEnvio.unicodeScalars.count }
}
