import CoreLocation
import Foundation
import FrilaDominio
import MapKit

/// Toda consulta ao serviço de mapas passa por aqui. Com a internet ruim o serviço da Apple pode demorar sem limite, e a
/// tela ficava presa em "carregando": cada consulta tem prazo, e o pedido que estoura é cancelado.
@MainActor
enum ConsultaAoServicoDeMapas {
    nonisolated static let prazo: Duration = PrazoDaAbertura.padrao

    /// A unidade federativa e o país do ponto.
    static func lugar(latitude: Double, longitude: Double) async throws -> MetadadosDeLocal? {
        let geocodificador = CLGeocoder()
        return try await comPrazo(cancelar: { geocodificador.cancelGeocode() }) {
            let lugares = try await geocodificador.reverseGeocodeLocation(CLLocation(latitude: latitude, longitude: longitude))
            return lugares.first.map { MetadadosDeLocal(area: $0.administrativeArea, codigoDoPais: $0.isoCountryCode) }
        }
    }

    /// Os endereços e locais que casam com o pedido.
    static func buscar(_ pedido: MKLocalSearch.Request) async throws -> [MKMapItem] {
        let busca = MKLocalSearch(request: pedido)
        return try await comPrazo(cancelar: { busca.cancel() }) { try await busca.start().mapItems }
    }

    /// A imagem parada de um trecho do mapa.
    static func previa(_ opcoes: MKMapSnapshotter.Options) async throws -> MKMapSnapshotter.Snapshot {
        let gerador = MKMapSnapshotter(options: opcoes)
        return try await comPrazo(cancelar: { gerador.cancel() }) { try await gerador.start() }
    }

    /// A resposta de `consulta`, ou `semRede` quando o prazo vence, mesmo que a consulta nunca volte. No estouro, e quando
    /// quem chamou desiste, `cancelar` encerra o pedido em voo; o que chegar depois é descartado.
    static func comPrazo<Valor>(
        _ prazo: Duration = prazo,
        cancelar: @escaping @MainActor () -> Void = {},
        _ consulta: @escaping @MainActor () async throws -> Valor
    ) async throws -> Valor {
        let corrida = Corrida<Valor>()
        let pedido = Task {
            do {
                let valor = try await consulta()
                corrida.encerrar(.success(valor))
            } catch {
                corrida.encerrar(.failure(error))
            }
        }
        let desistir: @MainActor (any Error) -> Void = { motivo in
            guard corrida.encerrar(.failure(motivo)) else { return }
            pedido.cancel()
            cancelar()
        }
        let relogio = Task {
            guard (try? await Task.sleep(for: prazo)) != nil else { return }
            desistir(ErroDaApi(codigo: .semRede, codigoOriginal: "prazo_do_mapa"))
        }
        defer { relogio.cancel() }
        return try await withTaskCancellationHandler {
            try await corrida.esperar()
        } onCancel: {
            Task { @MainActor in desistir(CancellationError()) }
        }
    }

    /// A primeira resposta vale; as outras são ignoradas.
    @MainActor
    private final class Corrida<Valor> {
        private var resultado: Result<Valor, any Error>?
        private var espera: CheckedContinuation<Void, Never>?

        @discardableResult
        func encerrar(_ novo: Result<Valor, any Error>) -> Bool {
            if resultado != nil { return false }
            resultado = novo
            espera?.resume()
            espera = nil
            return true
        }

        func esperar() async throws -> Valor {
            if resultado == nil { await withCheckedContinuation { espera = $0 } }
            guard let resultado else { throw CancellationError() }
            return try resultado.get()
        }
    }
}
