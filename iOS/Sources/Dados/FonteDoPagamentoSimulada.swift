#if DEBUG
import Foundation
import FrilaDominio

/// Pagamento de mentira para testes e build de desenvolvimento. O arquivo inteiro fica fora do Release, e o
/// `Scripts/conferir-release.sh` reprova o bundle que o contiver. Sem o argumento, não há fonte e a tela não existe.
///
/// `-FRILA_PAGAMENTO <estado>`: qualquer estado da Casa ou do profissional; `pix_curto` vence em 10 s; `sem_rede` falha
/// a partir da segunda leitura; qualquer outro texto vira estado desconhecido.
public final class FonteDoPagamentoSimulada: FonteDoPagamento, @unchecked Sendable {
    /// Uma só por execução: o vencimento do Pix não pode recomeçar a cada vez que a tela é montada.
    public static let daExecucao = pelosArgumentos()

    private let estado: String
    private let expiraEm: Date
    private let trava = NSLock()
    private var leituras = 0

    public init(estado: String, agora: Date = Date()) {
        self.estado = estado
        expiraEm = agora.addingTimeInterval(estado == "pix_curto" ? 10 : 900)
    }

    public static func pelosArgumentos(_ argumentos: [String] = ProcessInfo.processInfo.arguments) -> FonteDoPagamentoSimulada? {
        guard let indice = argumentos.firstIndex(of: "-FRILA_PAGAMENTO"), argumentos.indices.contains(indice + 1) else { return nil }
        return FonteDoPagamentoSimulada(estado: argumentos[indice + 1])
    }

    public func pagamentoDaCasa(turnoID: UUID) async throws -> RespostaDoPagamentoDaCasa {
        try contarLeitura()
        let agora = Date()
        var estadoLido = ["pix_curto", "sem_rede"].contains(estado) ? "aguardando_pagamento" : estado
        if estadoLido == "aguardando_pagamento", agora >= expiraEm { estadoLido = "vencido" }
        let pix = estadoLido == "aguardando_pagamento" ? PixDoPagamento(copiaECola: "PIX-SIMULADO-NAO-PAGUE", expiraEm: expiraEm) : nil
        return RespostaDoPagamentoDaCasa(estado: estadoLido, diariaCentavos: 20_000, taxaCentavos: 2_000,
                                         totalCentavos: 22_000, pix: pix, atualizadoEm: agora)
    }

    public func pagamentoDoProfissional(turnoID: UUID) async throws -> RespostaDoPagamentoDoProfissional {
        try contarLeitura()
        return RespostaDoPagamentoDoProfissional(estado: estado == "sem_rede" ? "confirmado_retido" : estado,
                                                 valorCentavos: 20_000, atualizadoEm: Date())
    }

    private func contarLeitura() throws {
        try trava.withLock {
            leituras += 1
            if estado == "sem_rede", leituras > 1 { throw URLError(.notConnectedToInternet) }
        }
    }
}
#endif
