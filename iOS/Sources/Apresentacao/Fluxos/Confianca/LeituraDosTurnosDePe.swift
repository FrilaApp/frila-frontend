import Foundation
import FrilaDominio

/// O aviso do turno confirmado antes de bloquear. Desligado na versão da loja. Só se liga com um servidor que siga a
/// regra do contrato 0.2.133. Para ligar, `AVISO_BLOQUEIO_COM_TURNO` nas condições de compilação do Prod.xcconfig. Antes de
/// ligar: item inválido descartado numa resposta 200 (turnos, turnos da casa, casas) tem de contar como leitura
/// incompleta aqui; hoje o cliente o descarta e a leitura se diz completa.
public enum AvisoDeTurnosNoBloqueio {
    public static var ligado: Bool {
        #if AVISO_BLOQUEIO_COM_TURNO
        true
        #else
        false
        #endif
    }
}

/// Os turnos confirmados com o alvo, lidos na hora de bloquear.
struct LeituraDosTurnosDePe: Identifiable, Sendable {
    let id = UUID()
    let turnos: [TurnoDePe]
    /// `false`: alguma leitura falhou ou demorou, e pode haver turno que não está na lista.
    let completa: Bool

    /// Sem turno e com tudo lido, a confirmação é a de sempre.
    var pedeAviso: Bool { !turnos.isEmpty || !completa }

    /// Quem bloqueia não pode ficar esperando: passado o prazo, sai o aviso geral.
    static let prazo: Duration = .seconds(2)

    /// O que mostrar antes de confirmar o bloqueio: `nil` quando a confirmação é a de sempre.
    static func antesDeBloquear(alvo: Alvo, api: any ApiCliente) async -> LeituraDosTurnosDePe? {
        guard AvisoDeTurnosNoBloqueio.ligado else { return nil }
        let leitura = await ler(alvo: alvo, api: api)
        return leitura.pedeAviso ? leitura : nil
    }

    /// Do lado do profissional, os turnos da conta; do lado da casa, os de todas as casas de quem bloqueia, porque o
    /// bloqueio vale em todas.
    static func ler(alvo: Alvo, api: any ApiCliente, agora: Date = Date(), prazo: Duration = prazo) async -> LeituraDosTurnosDePe {
        do {
            return try await PrazoDaAbertura.esperar(prazo) {
                switch alvo.tipo {
                case .estabelecimento:
                    let turnos = try await api.meusTurnos()
                    return LeituraDosTurnosDePe(turnos: ordenados(TurnoDePe.com(alvo.id, em: turnos, agora: agora)), completa: true)
                case .profissional:
                    return try await lerDasCasas(alvo: alvo, api: api, agora: agora)
                }
            }
        } catch {
            return LeituraDosTurnosDePe(turnos: [], completa: false)
        }
    }

    private static func lerDasCasas(alvo: Alvo, api: any ApiCliente, agora: Date) async throws -> LeituraDosTurnosDePe {
        let casas = try await api.meusEstabelecimentos()
        let porCasa = await withTaskGroup(of: [TurnoDePe]?.self, returning: [[TurnoDePe]?].self) { grupo in
            for casa in casas {
                grupo.addTask {
                    guard let turnos = try? await api.turnosDaCasa(estabelecimentoID: casa.id) else { return nil }
                    return TurnoDePe.com(alvo.id, em: turnos, casa: casa.nome, agora: agora)
                }
            }
            var lidas: [[TurnoDePe]?] = []
            for await lida in grupo { lidas.append(lida) }
            return lidas
        }
        return LeituraDosTurnosDePe(turnos: ordenados(porCasa.flatMap { $0 ?? [] }), completa: !porCasa.contains { $0 == nil })
    }

    private static func ordenados(_ turnos: [TurnoDePe]) -> [TurnoDePe] {
        turnos.sorted { $0.turno.vaga.periodo.inicio < $1.turno.vaga.periodo.inicio }
    }
}
