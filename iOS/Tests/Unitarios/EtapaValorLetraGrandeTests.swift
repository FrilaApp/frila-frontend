import SwiftUI
import Testing
import UIKit
@testable import FrilaApresentacao

/// A etapa "Valor" de "Publicar vaga" na largura útil do iPhone SE (375 pt menos as margens de 20 pt): nenhuma linha
/// pede mais largura do que a tela tem, da letra padrão à maior.
@Suite("Etapa Valor: cabe na tela pequena com a letra grande")
@MainActor
struct EtapaValorLetraGrandeTests {
    private static let larguraUtil: CGFloat = 375 - 40

    @Test("Por turno e por hora, com e sem valor, cabem na largura do SE",
          arguments: [DynamicTypeSize.large, .xxxLarge, .accessibility1, .accessibility3, .accessibility5],
          [(FrilaJobPaymentMode.perShift, 0), (.perShift, 200), (.hourly, 35)])
    func cabeNaLargura(letra: DynamicTypeSize, pagamento: (modo: FrilaJobPaymentMode, valor: Int)) {
        FontesFrila.registrar()
        var rascunho = FrilaJobCreationDraft.blank
        rascunho.startTime = "18:00"
        rascunho.endTime = "23:00"
        rascunho.positionsCount = 12
        rascunho.paymentMode = pagamento.modo
        if pagamento.modo == .perShift { rascunho.payPerPositionCents = pagamento.valor * 100 } else { rascunho.rateHourly = pagamento.valor }
        rascunho.recalculateTotalBudget()

        let secao = FrilaJobFormValorSection(draft: .constant(rascunho), isDark: false).dynamicTypeSize(letra)
        let medida = UIHostingController(rootView: secao)
            .sizeThatFits(in: CGSize(width: Self.larguraUtil, height: .greatestFiniteMagnitude))

        #expect(medida.width <= Self.larguraUtil + 0.5, "a etapa pede \(medida.width) pt em \(letra)")
    }
}
