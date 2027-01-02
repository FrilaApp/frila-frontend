import Foundation

/// O que cada turno tem em envio na sessão: a chegada e a saída (a presença), o "a caminho" e o cancelamento. É um só por turno, em qualquer
/// tela que o mostre, e por isso é também a trava: com um registro em andamento, as outras telas dele mostram o andamento e
/// não mandam outro. A resposta que pede uma escolha da pessoa (sem GPS, longe, falha) fica até ela agir ou o turno lido a
/// superar. A tela não é guardada: quem volta ao turno a monta com o turno recém-lido.
@MainActor
final class EnviosDosTurnos {
    private var presencas: [UUID: PresencaDoTurnoViewModel] = [:]
    private var avisosACaminho: [UUID: EnvioDeACaminho] = [:]
    private var cancelamentos: [UUID: CancelamentoViewModel] = [:]
    private var ajudas: [UUID: SuporteTurnoViewModel] = [:]
    private var avaliacoes: [UUID: AvaliacaoTurnoViewModel] = [:]
    /// A tela de cada turno que apareceu por último, para a resposta pintar quem está à vista. A releitura da lista não
    /// depende dela.
    private var telas: [UUID: TelaDoTurno] = [:]

    private struct TelaDoTurno { weak var tela: MeuTurnoViewModel? }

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
        tela.envios = self
    }

    /// A tela está à vista: pega o cancelamento que veio de outra, com o aceite, se já houver.
    func apareceu(_ tela: MeuTurnoViewModel) {
        let turnoID = tela.turno.id
        telas[turnoID] = TelaDoTurno(tela: tela)
        // O turno lido já diz cancelado: a leitura alcançou o aceite, e o que ficou aqui sai.
        if tela.turno.cancelado { cancelamentos[turnoID] = nil }
        tela.envioDeCancelamento = cancelamento(turnoID: turnoID)
        if case let .concluido(desfecho)? = tela.envioDeCancelamento?.estado { tela.aplicar(desfecho) }
        // A avaliação que o turno lido já traz vence o que ficou aqui.
        if tela.turno.avaliacao != nil { avaliacoes[turnoID] = nil }
        if let ajuda = ajuda(turnoID: turnoID) { tela.envioDeAjuda = ajuda }
        if let avaliacao = avaliacao(turnoID: turnoID) { tela.avaliacaoViewModel = avaliacao }
    }

    func ajuda(turnoID: UUID) -> SuporteTurnoViewModel? { ajudas[turnoID].flatMap { $0.guardaEnvio ? $0 : nil } }
    func guardar(_ ajuda: SuporteTurnoViewModel) { ajudas[ajuda.dados.turnoID] = ajuda }

    func avaliacao(turnoID: UUID) -> AvaliacaoTurnoViewModel? { avaliacoes[turnoID].flatMap { $0.guardaEnvio ? $0 : nil } }
    func guardar(_ avaliacao: AvaliacaoTurnoViewModel) { avaliacoes[avaliacao.turnoID] = avaliacao }

    /// O pedido em andamento, com falha ou aceito pelo servidor. "Na fila" nunca: quem sabe é a fila.
    func cancelamento(turnoID: UUID) -> CancelamentoViewModel? {
        if case .concluido(.naFila)? = cancelamentos[turnoID]?.estado { return nil }
        return cancelamentos[turnoID]
    }

    /// O pedido deste turno; sem um, o de `criando` passa a ser o dele.
    func cancelamento(turnoID: UUID, criando: () -> CancelamentoViewModel) -> CancelamentoViewModel {
        if let envio = cancelamento(turnoID: turnoID) { return envio }
        let novo = criando()
        guardar(novo, turnoID: turnoID)
        return novo
    }

    func guardar(_ cancelamento: CancelamentoViewModel?, turnoID: UUID) { cancelamentos[turnoID] = cancelamento }

    func tela(turnoID: UUID) -> MeuTurnoViewModel? { telas[turnoID]?.tela }
}
