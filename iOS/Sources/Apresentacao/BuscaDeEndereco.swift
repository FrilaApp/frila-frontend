import FrilaDominio
import MapKit
import SwiftUI

/// O que a busca de endereço respondeu quando não trouxe endereço nenhum. Nunca fica muda: "não achei", "falta rede" e
/// "não deu para buscar" são respostas diferentes.
public enum AvisoDaBusca: Equatable, Sendable {
    case nadaEncontrado
    case semRede
    case falha

    var texto: String {
        switch self {
        case .nadaEncontrado: String(localized: "Nenhum endereço encontrado. Confira o que digitou.", bundle: bundleApresentacao)
        case .semRede: MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede))
        // Só com rede no aparelho: a frase não manda conferir a conexão.
        case .falha: String(localized: "Não foi possível concluir agora. Tente novamente em instantes.", bundle: bundleApresentacao)
        }
    }
}

@MainActor
enum BuscaDeEndereco {
    static func perguntar(
        monitor: (any MonitorDeConexao)?, prazo: Duration, _ consulta: @escaping @MainActor () async throws -> [MKMapItem]
    ) async -> (itens: [MKMapItem], aviso: AvisoDaBusca?) {
        do {
            let itens = try await ConsultaAoServicoDeMapas.comPrazo(prazo) { try await consulta() }
            return (itens, itens.isEmpty ? .nadaEncontrado : nil)
        } catch let erro as MKError where erro.code == .placemarkNotFound {
            // O MapKit responde "nada encontrado" como erro.
            return ([], .nadaEncontrado)
        } catch {
            guard let monitor, await RedeDaTela.falta(em: monitor) else { return ([], .falha) }
            return ([], .semRede)
        }
    }
}

/// A resposta da busca sem endereço, abaixo do campo.
struct RespostaDaBusca: View {
    let aviso: AvisoDaBusca
    let tentarDeNovo: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            AvisoFrila(verbatim: aviso.texto, tom: aviso == .nadaEncontrado ? .informativo : .alerta)
                .accessibilityIdentifier("resposta-da-busca-de-endereco")
            if aviso != .nadaEncontrado {
                BotaoSecundario("Tentar novamente", acao: tentarDeNovo)
                    .accessibilityIdentifier("tentar-busca-de-endereco")
            }
        }
    }
}
