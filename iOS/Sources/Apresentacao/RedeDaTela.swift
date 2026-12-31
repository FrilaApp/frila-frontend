import FrilaDominio
import SwiftUI

public extension EnvironmentValues {
    /// Quem diz se o aparelho tem rede. Sem ele (prévias e testes), vale o que o erro disse.
    @Entry var monitorDeConexao: (any MonitorDeConexao)? = nil
}

/// O que as telas perguntam sobre a rede quando uma leitura não dá certo.
enum RedeDaTela {
    /// Falta rede no aparelho? Só isso autoriza dizer "sem conexão": o app chama de `semRede` também a demora e o servidor
    /// que não atende, e nesses casos a tela diz que não deu para carregar.
    static func falta(em monitor: (any MonitorDeConexao)?) async -> Bool {
        guard let monitor else { return true }
        // O monitor do sistema responde o estado atual na hora; sem resposta, não se afirma que falta rede.
        let tem = try? await PrazoDaAbertura.esperar(.seconds(1)) { await monitor.estados().first { _ in true } }
        return tem == false
    }

    /// Chama `acao` quando há rede: na primeira resposta, se já houver, e a cada volta dela.
    @MainActor
    static func aCadaVolta(em monitor: any MonitorDeConexao, _ acao: @MainActor () async -> Void) async {
        var tinha = false
        for await tem in monitor.estados() {
            if tem, !tinha { await acao() }
            tinha = tem
        }
    }
}

extension View {
    /// Relê sozinha quando há rede. `reler` só faz algo se a tela ainda não sabe a resposta, não põe carregamento por cima
    /// e não troca o que está à vista se a releitura falhar.
    func releQuandoHouverRede(_ reler: @escaping @MainActor () async -> Void) -> some View {
        modifier(ReleQuandoHouverRede(reler: reler))
    }
}

private struct ReleQuandoHouverRede: ViewModifier {
    @Environment(\.monitorDeConexao) private var monitor
    let reler: @MainActor () async -> Void

    func body(content: Content) -> some View {
        content.task {
            guard let monitor else { return }
            await RedeDaTela.aCadaVolta(em: monitor, reler)
        }
    }
}
