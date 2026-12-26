import SwiftUI
import UIKit
import XCTest
@testable import FrilaApresentacao
@testable import FrilaDados

@MainActor
final class LembrarDispositivoAparenciaTests: XCTestCase {
    func testChaveNativaNosDoisTemasEEstados() throws {
        try conferir(tamanho: .large, registrar: true)
    }

    func testChaveContinuaNativaEmAX5() throws {
        try conferir(tamanho: .accessibility5, registrar: false)
    }

    private func conferir(tamanho: DynamicTypeSize, registrar: Bool) throws {
        for escuro in [false, true] {
            let api = ApiClienteEmMemoria(cenario: .sucesso, sessaoAtivaInicial: false)
            let vm = CodigoViewModel(api: api, email: "captura@frila.test")
            let tela = TelaCodigo(viewModel: vm, aoVoltar: {}, aoConcluir: { _ in })
                .toggleStyle(.frila)
                .environment(\.colorScheme, escuro ? .dark : .light)
                .environment(\.dynamicTypeSize, tamanho)
            let host = UIHostingController(rootView: tela)
            let janela = UIWindow(frame: CGRect(x: 0, y: 0, width: 430, height: 932))
            janela.overrideUserInterfaceStyle = escuro ? .dark : .light
            janela.rootViewController = host
            janela.makeKeyAndVisible()
            defer { janela.isHidden = true }
            host.view.layoutIfNeeded()
            RunLoop.current.run(until: Date().addingTimeInterval(0.3))
            let chave = try XCTUnwrap(encontrarChave(em: host.view))
            for marcado in [false, true] {
                vm.lembrarDispositivo = marcado
                RunLoop.current.run(until: Date().addingTimeInterval(0.3))
                XCTAssertEqual(chave.isOn, marcado)
                XCTAssertEqual(vm.codigo, "")
                if registrar { try capturar(host.view, chave: chave, escuro: escuro, marcado: marcado) }
            }
        }
    }

    private func encontrarChave(em view: UIView) -> UISwitch? {
        if let chave = view as? UISwitch { return chave }
        return view.subviews.lazy.compactMap { self.encontrarChave(em: $0) }.first
    }

    private func capturar(_ view: UIView, chave: UISwitch, escuro: Bool, marcado: Bool) throws {
        guard let pasta = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_DIR"] else { return }
        let etapa = ProcessInfo.processInfo.environment["FRILA_CAPTURAS_ETAPA"] ?? "depois"
        let quadro = chave.convert(chave.bounds, to: view)
        let recorte = CGRect(x: 0, y: quadro.midY - 32, width: view.bounds.width, height: 64)
        let imagem = UIGraphicsImageRenderer(size: recorte.size).image { contexto in
            contexto.cgContext.translateBy(x: 0, y: -recorte.minY)
            view.drawHierarchy(in: view.bounds, afterScreenUpdates: true)
        }
        let destino = URL(fileURLWithPath: pasta).appendingPathComponent("ios-\(escuro ? "escuro" : "claro")-\(marcado ? "marcado" : "desmarcado")-\(etapa).png")
        try FileManager.default.createDirectory(at: destino.deletingLastPathComponent(), withIntermediateDirectories: true)
        try XCTUnwrap(imagem.pngData()).write(to: destino)
    }
}
