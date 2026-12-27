import FrilaDados
import FrilaDominio
import SwiftUI
import UIKit
import XCTest
@testable import FrilaApresentacao

@MainActor
final class SeletorDeDataLocaleAXTests: XCTestCase {

    private func hospedar<V: View>(
        _ view: V,
        locale: Locale = Locale(identifier: "en_US"),
        tamanho: DynamicTypeSize = .large
    ) -> (UIWindow, UIView) {
        let configurada = view
            .environment(\.locale, locale)
            .environment(\.dynamicTypeSize, tamanho)
        let host = UIHostingController(rootView: configurada)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 393, height: 852))
        window.rootViewController = host
        window.makeKeyAndVisible()
        host.view.setNeedsLayout()
        host.view.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.15))
        host.view.layoutIfNeeded()
        return (window, host.view)
    }

    private func coletar<T: UIView>(_ tipo: T.Type, em raiz: UIView) -> [T] {
        var achados: [T] = []
        if let alvo = raiz as? T { achados.append(alvo) }
        for filho in raiz.subviews {
            achados.append(contentsOf: coletar(tipo, em: filho))
        }
        return achados
    }

    func testPublicarVagaCalendarioFicaEmPtBrECabeEmAX5() {
        let agora = Date(timeIntervalSince1970: 1_798_200_000)
        let faixa = agora...(agora.addingTimeInterval(30 * 86_400))
        let (_, raiz) = hospedar(
            FrilaJobShiftCalendarRepresentable(
                date: .constant(agora),
                range: faixa,
                isDark: false
            ),
            locale: Locale(identifier: "en_US"),
            tamanho: .accessibility5
        )

        let calendarios = coletar(UICalendarView.self, em: raiz)
        XCTAssertEqual(calendarios.count, 1)
        let cal = try! XCTUnwrap(calendarios.first)
        XCTAssertTrue(cal.locale.identifier.hasPrefix("pt"), "esperava pt_BR, veio \(cal.locale.identifier)")
        XCTAssertLessThanOrEqual(cal.frame.width, 393.5, "UICalendarView passou da largura: \(cal.frame.width)")
    }

    func testLinhaDeDataDaCasaEmInglesMantemPtBr() {
        let agora = Date(timeIntervalSince1970: 1_798_200_000)
        let faixa = agora...(agora.addingTimeInterval(30 * 86_400))
        let (_, raiz) = hospedar(
            LinhaDeDataDaCasa(rotulo: "Início", data: .constant(agora), faixa: faixa),
            locale: Locale(identifier: "en_US"),
            tamanho: .large
        )

        let pickers = coletar(UIDatePicker.self, em: raiz)
        XCTAssertFalse(pickers.isEmpty, "esperava UIDatePicker em LinhaDeDataDaCasa")
        for picker in pickers {
            let id = picker.locale?.identifier ?? "nil"
            XCTAssertTrue(id.hasPrefix("pt"), "LinhaDeDataDaCasa ficou em \(id) com aparelho en_US")
        }
    }

    func testPreferenciasDeChamadaEmInglesEAX5() {
        let vm = PreferenciasChamadaViewModel(api: ApiClienteEmMemoria())
        vm.pausarChamadas = true
        let (_, raiz) = hospedar(
            TelaPreferenciasDeChamada(viewModel: vm)
                .frame(width: 393, height: 1400),
            locale: Locale(identifier: "en_US"),
            tamanho: .accessibility5
        )

        let pickers = coletar(UIDatePicker.self, em: raiz)
        if !pickers.isEmpty {
            for picker in pickers {
                let id = picker.locale?.identifier ?? "nil"
                XCTAssertTrue(id.hasPrefix("pt"), "TelaPreferenciasDeChamada ficou em \(id) com aparelho en_US")
                let quadro = picker.convert(picker.bounds, to: raiz)
                XCTAssertLessThanOrEqual(quadro.maxX, 393.5, "DatePicker em PreferenciasDeChamada saiu da tela em AX5: maxX=\(quadro.maxX)")
            }
        }
    }
}
