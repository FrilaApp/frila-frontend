import Foundation

/// Cobertura atual do Frila: o Distrito Federal. Endereço fora dele pode ser cadastrado, mas a
/// pessoa é avisada de que o foco e a cobertura do Frila, por ora, são só do DF (decisão da PO sobre
/// o relatório de testes da 0.5.5, item A6).
///
/// A conferência é uma heurística local, sem rede: usa a unidade federativa que o geocodificador
/// devolve quando existe e, sem ela, um retângulo que envolve o DF. O retângulo é folgado de
/// propósito e inclui um pedaço do Entorno em Goiás, então um ponto de fora pode passar por dentro.
/// O aviso é informativo: nunca impede o cadastro nem decide quem recebe vaga (isso é do servidor).
/// Resultado da classificação de cobertura para fluxos que exigem confirmação do Distrito Federal
/// (ex.: cadastro de estabelecimento). Sem unidade federativa confiável dentro do retângulo folgado,
/// devolve `.indeterminado` para que o fluxo resolva via geocodificação reversa ou falhe fechado.
public enum ClassificacaoCoberturaDF: Equatable, Sendable {
    case dentroDoDF
    case foraDoDF
    case indeterminado
}

public enum CoberturaDoDF {
    /// Retângulo que envolve o Distrito Federal (limites do GDF, com folga de cerca de 1 km).
    static let latitudes: ClosedRange<Double> = -16.06 ... -15.49
    static let longitudes: ClosedRange<Double> = -48.30 ... -47.29

    /// Classifica o ponto em `.dentroDoDF`, `.foraDoDF` ou `.indeterminado`.
    ///
    /// Sem `area` (UF) confiável, um ponto dentro do retângulo folgado do DF (que inclui o Entorno em GO)
    /// nunca é promovido a `.dentroDoDF`: retorna `.indeterminado`.
    public static func classificar(
        latitude: Double,
        longitude: Double,
        area: String? = nil,
        codigoDoPais: String? = nil
    ) -> ClassificacaoCoberturaDF {
        if let pais = codigoDoPais?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
           !pais.isEmpty, pais != "BR" {
            return .foraDoDF
        }
        if let area = normalizar(area), !area.isEmpty {
            return ehDistritoFederal(area) ? .dentroDoDF : .foraDoDF
        }
        return (latitudes.contains(latitude) && longitudes.contains(longitude)) ? .indeterminado : .foraDoDF
    }

    public static func classificar(_ coordenada: Coordenada, area: String? = nil, codigoDoPais: String? = nil) -> ClassificacaoCoberturaDF {
        classificar(latitude: coordenada.latitude, longitude: coordenada.longitude, area: area, codigoDoPais: codigoDoPais)
    }

    /// `true` quando o ponto está fora do Distrito Federal.
    ///
    /// - Parameters:
    ///   - area: unidade federativa do endereço, como o geocodificador devolveu ("DF", "Distrito
    ///     Federal", "Federal District", "GO"…). Quando vem, vale mais que o retângulo.
    ///   - codigoDoPais: código ISO do país do endereço ("BR"…), quando o geocodificador o traz.
    public static func estaForaDoDF(latitude: Double, longitude: Double, area: String? = nil, codigoDoPais: String? = nil) -> Bool {
        classificar(latitude: latitude, longitude: longitude, area: area, codigoDoPais: codigoDoPais) == .foraDoDF
    }

    public static func estaForaDoDF(_ coordenada: Coordenada, area: String? = nil, codigoDoPais: String? = nil) -> Bool {
        estaForaDoDF(latitude: coordenada.latitude, longitude: coordenada.longitude, area: area, codigoDoPais: codigoDoPais)
    }

    private static func ehDistritoFederal(_ area: String) -> Bool {
        ["df", "distrito federal", "federal district"].contains(area)
    }

    private static func normalizar(_ texto: String?) -> String? {
        texto?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "pt_BR"))
            .lowercased()
    }
}
