#if DEBUG
import Foundation
import FrilaDominio

/// Pagamento de mentira para testes e build de desenvolvimento. O arquivo inteiro fica fora do Release, e o
/// `Scripts/conferir-release.sh` reprova o bundle que o contiver. Sem o argumento, não há fonte e a tela não existe.
///
/// `-FRILA_PAGAMENTO <estado>`: qualquer estado da Casa ou do profissional. Variações: `prazo_encerrado` (tolerância, sem Pix),
/// `devolvido_com_valor`, `pago_com_outro` (outra cobrança em análise), `em_analise_confirmado`, `sem_pagamento`,
/// `pix_curto` (vence em 10 s), `sem_rede` (perde a rede 10 s depois de abrir o app); outro texto vira estado desconhecido.
public final class FonteDoPagamentoSimulada: FonteDoPagamento, Sendable {
    /// Uma só por execução: o vencimento do Pix não pode recomeçar a cada vez que a tela é montada.
    public static let daExecucao = pelosArgumentos()

    private let estado: String
    private let expiraEm: Date

    public init(estado: String, agora: Date = Date()) {
        self.estado = estado
        expiraEm = agora.addingTimeInterval(["pix_curto", "sem_rede"].contains(estado) ? 10 : 900)
    }

    public static func pelosArgumentos(_ argumentos: [String] = ProcessInfo.processInfo.arguments) -> FonteDoPagamentoSimulada? {
        guard let indice = argumentos.firstIndex(of: "-FRILA_PAGAMENTO"), argumentos.indices.contains(indice + 1) else { return nil }
        return FonteDoPagamentoSimulada(estado: argumentos[indice + 1])
    }

    public func pagamentoDaCasa(posicaoID: UUID) async throws -> RespostaDoPagamentoDaCasa? {
        guard try haPagamento() else { return nil }
        let agora = Date()
        var estadoLido = switch estado {
        case "pix_curto", "sem_rede", "prazo_encerrado": "aguardando_pagamento"
        case "devolvido_com_valor": "devolvido"
        case "pago_com_outro": "pago"
        case "em_analise_confirmado": "em_analise"
        default: estado
        }
        if estadoLido == "aguardando_pagamento", agora >= expiraEm { estadoLido = "vencido" }
        let comPix = estadoLido == "aguardando_pagamento" && estado != "prazo_encerrado"
        let pix = comPix ? PixDoPagamento(
            copiaECola: "PIX-SIMULADO-NAO-PAGUE", segundosRestantes: Int(expiraEm.timeIntervalSince(agora).rounded(.up)), expiraEm: expiraEm
        ) : nil
        let devolvido: Int? = switch estado {
        case "devolvido_com_valor": 22_000
        case "devolvido_em_parte": 10_000
        default: nil
        }
        return RespostaDoPagamentoDaCasa(posicaoID: posicaoID, estado: estadoLido, diariaCentavos: 20_000, taxaCentavos: 2_000,
                                         totalCentavos: 22_000, pix: pix, valorDevolvidoCentavos: devolvido,
                                         outroPagamentoEmAnalise: estado == "pago_com_outro",
                                         favorecidoNome: "Profissional simulado", atualizadoEm: agora)
    }

    public func pagamentoDoProfissional(posicaoID: UUID) async throws -> RespostaDoPagamentoDoProfissional? {
        guard try haPagamento() else { return nil }
        let estadoLido = switch estado {
        case "sem_rede": "confirmado_retido"
        case "em_analise_confirmado": "em_analise"
        default: estado
        }
        return RespostaDoPagamentoDoProfissional(posicaoID: posicaoID, estado: estadoLido, valorCentavos: 20_000,
                                                 turnoConfirmado: !["aguardando_casa", "em_analise"].contains(estado),
                                                 atualizadoEm: Date())
    }

    /// De mentira: cada candidatura faz o papel da própria posição.
    public func posicaoComPagamento(candidaturaID: UUID) async throws -> UUID? {
        try haPagamento() ? candidaturaID : nil
    }

    private func haPagamento() throws -> Bool {
        if estado == "sem_rede", Date() >= expiraEm { throw URLError(.notConnectedToInternet) }
        return estado != "sem_pagamento"
    }
}
#endif
