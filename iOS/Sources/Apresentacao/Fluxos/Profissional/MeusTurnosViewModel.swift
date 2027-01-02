import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class MeusTurnosViewModel {
    public enum Estado: Equatable {
        case ociosa
        case carregando
        case carregada(turnos: [Turno], origem: OrigemDosTurnos)
        case falha(String)
    }

    public var estado: Estado = .ociosa
    public private(set) var turnos: [Turno] = []
    public private(set) var origem: OrigemDosTurnos = .rede
    /// Com a lista vinda do aparelho: falta rede, ou é o servidor que não respondeu.
    public private(set) var faltaRede = true
    @ObservationIgnored public var monitor: (any MonitorDeConexao)?
    /// Cada leitura leva a sua vez: a que saiu antes não troca o que uma mais nova já trouxe do servidor.
    @ObservationIgnored private var leituras = 0
    @ObservationIgnored private var aplicada = 0
    private let repositorio: any TurnoRepositorio

    public init(repositorio: any TurnoRepositorio, monitor: (any MonitorDeConexao)? = nil) {
        self.repositorio = repositorio
        self.monitor = monitor
    }

    public func carregar() async {
        if case .carregando = estado { return }
        estado = .carregando
        await buscar()
    }

    public func atualizar() async {
        await buscar()
    }

    /// O que dizer em cima da lista quando ela não é a do servidor de agora.
    public var avisoDaLista: String? {
        guard case .carregada(_, .cache) = estado else { return nil }
        return faltaRede ? TextosDoProfissional.Turnos.avisoCache : TextosDoProfissional.Turnos.desatualizada
    }

    /// Atualização automática: só com a lista na tela, sem carregamento por cima, e a falha deixa
    /// a lista como estava, com o aviso quando o que veio foi a cópia do aparelho. Perda de acesso esvazia.
    public func atualizarEmSilencio() async {
        guard case .carregada = estado else { return }
        do {
            let vez = proximaVez()
            let leitura = try await repositorio.ler()
            guard !Task.isCancelled, case .carregada = estado else { return }
            if naoEntra(leitura) {
                guard temListaNaTela else { return }
                let semRede = await RedeDaTela.falta(em: monitor)
                if case .carregada = estado { naoDeuParaSaber(semRede: semRede) }
            } else {
                await mostrar(leitura, vez: vez)
            }
        } catch {
            if perdeuOAcesso(error) { esvaziar() }
        }
    }

    /// A rede voltou: relê só o que ainda não se sabe (a falha ou a cópia do aparelho), e só o servidor troca a tela.
    public func relerComRede() async {
        switch estado {
        case .falha, .carregada(_, .cache): break
        default: return
        }
        do {
            let vez = proximaVez()
            let leitura = try await repositorio.ler()
            guard !Task.isCancelled else { return }
            if leitura.origem == .rede { await mostrar(leitura, vez: vez) } else { await atualizarOQueSeDiz() }
        } catch {
            guard !Task.isCancelled else { return }
            if perdeuOAcesso(error) { esvaziar() } else { await atualizarOQueSeDiz() }
        }
    }

    /// O servidor não respondeu: o que se diz segue a rede de agora, e não a de quando a tela falhou.
    private func atualizarOQueSeDiz() async {
        let semRede = await RedeDaTela.falta(em: monitor)
        // Se nesse meio-tempo a tela passou a saber (ou a carregar), não se mexe.
        switch estado {
        case .falha, .carregada(_, .cache): naoDeuParaSaber(semRede: semRede)
        default: break
        }
    }

    private func buscar() async {
        do {
            let vez = proximaVez()
            let leitura = try await repositorio.ler()
            if naoEntra(leitura) { await naoDeuParaSaber(semRede: RedeDaTela.falta(em: monitor)) } else { await mostrar(leitura, vez: vez) }
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            await naoDeuParaSaber(semRede: RedeDaTela.falta(em: monitor))
        } catch {
            if perdeuOAcesso(error) { esvaziar() } else { naoDeuParaSaber(semRede: false) }
        }
    }

    /// A cópia do aparelho não entra quando está vazia (não diz que não há turno) nem por cima da lista que está na tela
    /// (guarda menos: o histórico sumiria).
    private func naoEntra(_ leitura: LeituraDeTurnos) -> Bool {
        leitura.origem == .cache && (leitura.turnos.isEmpty || temListaNaTela)
    }

    private var temListaNaTela: Bool {
        if case let .carregada(antes, _) = estado { !antes.isEmpty } else { false }
    }

    private func perdeuOAcesso(_ erro: any Error) -> Bool {
        guard let erro = erro as? ErroDaApi else { return false }
        return [.naoAutenticado, .dispositivoNaoVerificado, .senhaPendente, .semPermissao, .contaSuspensa].contains(erro.codigo)
            || erro.detalhes == "conta_suspensa"
    }

    /// Sem acesso, o que estava na tela sai na hora.
    private func esvaziar() {
        turnos = []
        origem = .rede
        estado = .falha(TextosDoProfissional.Turnos.erroAoCarregar)
    }

    private func proximaVez() -> Int {
        leituras += 1
        return leituras
    }

    private func mostrar(_ leitura: LeituraDeTurnos, vez: Int) async {
        if leitura.origem == .cache { faltaRede = await RedeDaTela.falta(em: monitor) }
        guard vez > aplicada else { return }
        if leitura.origem == .rede { aplicada = vez }
        turnos = leitura.turnos
        origem = leitura.origem
        estado = .carregada(turnos: leitura.turnos, origem: leitura.origem)
    }

    /// Só o servidor, respondendo, autoriza dizer que não há. Com turnos já à vista, eles ficam, marcados como cópia.
    private func naoDeuParaSaber(semRede: Bool) {
        if case let .carregada(antes, _) = estado, !antes.isEmpty {
            faltaRede = semRede
            origem = .cache
            estado = .carregada(turnos: antes, origem: .cache)
            return
        }
        estado = .falha(semRede ? MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede)) : TextosDoProfissional.Turnos.erroAoCarregar)
    }
}
