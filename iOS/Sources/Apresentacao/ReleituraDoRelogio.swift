import SwiftUI

/// O que a tela calcula a partir do relógio (botões e prazos) é relido enquanto ela está aberta: a hora que passa não
/// avisa ninguém.
enum ReleituraDoRelogio {
    /// Espera em passos de até 30 s, e até a hora certa quando o próximo marco está perto; depois de cada espera chama
    /// `reler`. Quem chama cancela ao sair da tela, e a espera cancelada não mexe em nada.
    @MainActor
    static func acompanhar(
        marcos: () -> [Date], agora: () -> Date,
        dormir: @Sendable (TimeInterval) async -> Void, reler: () -> Void
    ) async {
        while !Task.isCancelled {
            let instante = agora()
            let falta = marcos().map { $0.timeIntervalSince(instante) }.filter { $0 >= 0 }.min()
            await dormir(falta.map { min(max($0, 1), 30) } ?? 30)
            guard !Task.isCancelled else { return }
            reler()
        }
    }
}

extension View {
    /// Mantém a releitura enquanto a tela está aberta, e relê na hora quando o relógio do aparelho é acertado ou o app
    /// volta do segundo plano. Vai na tela, fora do que some por causa do relógio: o que sumiu leva junto quem o faria voltar.
    func acompanhandoORelogio<ID: Equatable>(
        id: ID, acompanhar: @escaping @MainActor () async -> Void, reler: @escaping @MainActor () -> Void
    ) -> some View {
        modifier(RelogioRelidoNaTela(id: id, acompanhar: acompanhar, reler: reler))
    }
}

private struct RelogioRelidoNaTela<ID: Equatable>: ViewModifier {
    let id: ID
    let acompanhar: @MainActor () async -> Void
    let reler: @MainActor () -> Void
    @Environment(\.scenePhase) private var fase

    func body(content: Content) -> some View {
        content
            .task(id: id) { await acompanhar() }
            .onReceive(NotificationCenter.default.publisher(for: .NSSystemClockDidChange).receive(on: RunLoop.main)) { _ in
                reler()
            }
            .onChange(of: fase) { _, nova in
                if nova == .active { reler() }
            }
    }
}
