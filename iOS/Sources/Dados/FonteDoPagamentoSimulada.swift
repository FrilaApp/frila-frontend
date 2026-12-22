#if DEBUG
import Foundation
import FrilaDominio

/// Pagamento de mentira para testes e build de desenvolvimento. O arquivo inteiro fica fora do Release, e o
/// `Scripts/conferir-release.sh` reprova o bundle que o contiver. Sem o argumento, não há fonte e a tela não existe.
///
/// `-FRILA_PAGAMENTO <estado>`: qualquer estado da Casa ou do profissional; `devolvido_com_valor` informa quanto voltou; `sem_pagamento` é turno sem pagamento;
/// `pix_curto` vence em 10 s; `sem_rede` perde a rede 10 s depois de abrir o app; qualquer outro texto vira estado desconhecido.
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

    public func pagamentoDaCasa(turnoID: UUID) async throws -> RespostaDoPagamentoDaCasa? {
        guard try haPagamento() else { return nil }
        let agora = Date()
        let comValorDevolvido = estado == "devolvido_com_valor"
        var estadoLido = ["pix_curto", "sem_rede"].contains(estado) ? "aguardando_pagamento" : comValorDevolvido ? "devolvido" : estado
        if estadoLido == "aguardando_pagamento", agora >= expiraEm { estadoLido = "vencido" }
        let pix = estadoLido == "aguardando_pagamento" ? PixDoPagamento(
            copiaECola: "PIX-SIMULADO-NAO-PAGUE", segundosRestantes: Int(expiraEm.timeIntervalSince(agora).rounded(.up)), expiraEm: expiraEm
        ) : nil
        return RespostaDoPagamentoDaCasa(estado: estadoLido, diariaCentavos: 20_000, taxaCentavos: 2_000,
                                         totalCentavos: 22_000, pix: pix,
                                         valorDevolvidoCentavos: comValorDevolvido ? 22_000 : nil, atualizadoEm: agora)
    }

    public func pagamentoDoProfissional(turnoID: UUID) async throws -> RespostaDoPagamentoDoProfissional? {
        guard try haPagamento() else { return nil }
        return RespostaDoPagamentoDoProfissional(estado: estado == "sem_rede" ? "confirmado_retido" : estado,
                                                 valorCentavos: 20_000, atualizadoEm: Date())
    }

    private func haPagamento() throws -> Bool {
        if estado == "sem_rede", Date() >= expiraEm { throw URLError(.notConnectedToInternet) }
        return estado != "sem_pagamento"
    }
}
#endif
