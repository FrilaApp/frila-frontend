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

    /// Atualização automática: só com a lista na tela, sem carregamento por cima, e a falha deixa
    /// a lista como estava. Sem rede, `TurnosComCache` devolve o cache e a tela mostra o aviso dele;
    /// cópia vazia não apaga o que está à vista.
    public func atualizarEmSilencio() async {
        guard case .carregada = estado, let leitura = try? await repositorio.ler(), !semCopia(leitura), !Task.isCancelled,
              case .carregada = estado else { return }
        await mostrar(leitura)
    }

    /// A rede voltou: relê só o que ainda não se sabe (a falha ou a cópia do aparelho), e só o servidor troca a tela.
    public func relerComRede() async {
        switch estado {
        case .falha, .carregada(_, .cache): break
        default: return
        }
        guard let leitura = try? await repositorio.ler(), leitura.origem == .rede, !Task.isCancelled else { return }
        await mostrar(leitura)
    }

    private func buscar() async {
        do {
            let leitura = try await repositorio.ler()
            if semCopia(leitura) { await naoDeuParaSaber() } else { await mostrar(leitura) }
        } catch let erro as ErroDaApi where erro.codigo == .semRede {
            await naoDeuParaSaber()
        } catch {
            self.estado = .falha(TextosDoProfissional.Turnos.erroAoCarregar)
        }
    }

    /// O servidor não respondeu e o aparelho não guarda turno nenhum: isso não diz que não há turno.
    private func semCopia(_ leitura: LeituraDeTurnos) -> Bool {
        leitura.origem == .cache && leitura.turnos.isEmpty
    }

    private func mostrar(_ leitura: LeituraDeTurnos) async {
        if leitura.origem == .cache { faltaRede = await RedeDaTela.falta(em: monitor) }
        turnos = leitura.turnos
        origem = leitura.origem
        estado = .carregada(turnos: leitura.turnos, origem: leitura.origem)
    }

    /// Só o servidor, respondendo, autoriza dizer que não há. Com turnos já à vista, eles ficam, marcados como cópia.
    private func naoDeuParaSaber() async {
        let semRede = await RedeDaTela.falta(em: monitor)
        if case let .carregada(antes, _) = estado, !antes.isEmpty {
            faltaRede = semRede
            origem = .cache
            estado = .carregada(turnos: antes, origem: .cache)
            return
        }
        estado = .falha(semRede ? MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede)) : TextosDoProfissional.Turnos.erroAoCarregar)
    }
}
