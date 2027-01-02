import Foundation

/// O que cada turno tem em envio na sessão: a chegada e a saída (a presença) e o "a caminho". É um só por turno, em qualquer
/// tela que o mostre, e por isso é também a trava: com um registro em andamento, as outras telas dele mostram o andamento e
/// não mandam outro. A resposta que pede uma escolha da pessoa (sem GPS, longe, falha) fica até ela agir ou o turno lido a
/// superar. A tela não é guardada: quem volta ao turno a monta com o turno recém-lido.
@MainActor
final class EnviosDosTurnos {
    private var presencas: [UUID: PresencaDoTurnoViewModel] = [:]
    private var avisosACaminho: [UUID: EnvioDeACaminho] = [:]

    func cancelamento(turnoID: UUID) -> CancelamentoViewModel? { nil }
    func cancelamento(turnoID: UUID, criando: () -> CancelamentoViewModel) -> CancelamentoViewModel { criando() }

    /// A presença do turno, criada na primeira tela que o mostra.
    func presenca(turnoID: UUID, criando: () -> PresencaDoTurnoViewModel) -> PresencaDoTurnoViewModel {
        if let presenca = presencas[turnoID] { return presenca }
        let presenca = criando()
        presencas[turnoID] = presenca
        return presenca
    }

    /// Liga a tela ao "a caminho" do turno dela.
    func adotar(_ tela: MeuTurnoViewModel) {
        let turnoID = tela.turno.id
        if let envio = avisosACaminho[turnoID] {
            tela.envioDeACaminho = envio
        } else {
            avisosACaminho[turnoID] = tela.envioDeACaminho
        }
    }
}
