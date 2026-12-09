import Foundation

/// Textos da tela de histórico de turnos (#23).
public enum TextosHistoricoDeTurnos {
    public static let intervaloMaximoExcedido = String(localized: "Escolha um período de até 30 dias para exportar os turnos.", bundle: bundleApresentacao)
    public static let titulo = String(localized: "Histórico de turnos", bundle: bundleApresentacao)
    public static let explicacao = String(
        localized: "Exporte os turnos de um período com data, função, horários registrados, valor acordado e contraparte. O valor é o combinado entre as partes, e não um pagamento feito pelo Frila. Turno não verificado sai marcado.",
        bundle: bundleApresentacao
    )
    public static let periodo = String(localized: "Período", bundle: bundleApresentacao)
    public static let esteMes = String(localized: "Este mês", bundle: bundleApresentacao)
    public static let mesPassado = String(localized: "Mês passado", bundle: bundleApresentacao)
    public static let intervalo = String(localized: "Escolher datas", bundle: bundleApresentacao)
    public static let de = String(localized: "De", bundle: bundleApresentacao)
    public static let ate = String(localized: "Até", bundle: bundleApresentacao)
    public static let periodoInvalido = String(
        localized: "A data inicial precisa ser igual ou anterior à final, e nenhuma pode estar no futuro.",
        bundle: bundleApresentacao
    )
    public static let formato = String(localized: "Formato", bundle: bundleApresentacao)
    public static let exportar = String(localized: "Exportar", bundle: bundleApresentacao)
    public static let dicaExportar = String(
        localized: "Gera o arquivo do período e abre o compartilhamento do sistema.",
        bundle: bundleApresentacao
    )
    public static let gerando = String(localized: "Gerando o arquivo…", bundle: bundleApresentacao)
    public static let semTurnos = String(
        localized: "Nenhum turno nesse período. Nenhum arquivo foi gerado.",
        bundle: bundleApresentacao
    )
    public static let semTurnosConcluidos = String(
        localized: "Ainda não há turnos para exportar.",
        bundle: bundleApresentacao
    )
    public static let semTurnosConcluidosDescricao = String(
        localized: "Quando você tiver turnos registrados, poderá escolher o período e exportar o histórico em CSV ou PDF.",
        bundle: bundleApresentacao
    )
    public static let semTurnosConcluidosEstabelecimentoDescricao = String(
        localized: "Quando este estabelecimento tiver turnos registrados, você poderá escolher o período e exportar o histórico em CSV ou PDF.",
        bundle: bundleApresentacao
    )
    public static let carregandoDisponibilidade = String(
        localized: "Verificando turnos disponíveis…",
        bundle: bundleApresentacao
    )
    public static let nenhumTurnoNoPeriodoMotivo = String(
        localized: "Nenhum turno disponível neste período.",
        bundle: bundleApresentacao
    )
    public static let tentarNovamente = String(localized: "Tentar novamente", bundle: bundleApresentacao)

    /// "De 01/10/2026 a 31/10/2026", ou "Em 03/10/2026" quando o período é de um dia só.
    public static func resumo(de: String, ate: String) -> String {
        de == ate
            ? String(localized: "Em \(de)", bundle: bundleApresentacao)
            : String(localized: "De \(de) a \(ate)", bundle: bundleApresentacao)
    }
}
