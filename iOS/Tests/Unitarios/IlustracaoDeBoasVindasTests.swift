@testable import FrilaApresentacao
import SwiftUI
import Testing
import UIKit

@Suite("IlustracaoDeBoasVindas — Recorte no topo e temas")
@MainActor
struct IlustracaoDeBoasVindasTests {
    private func renderizar(
        largura: CGFloat,
        estilo: UIUserInterfaceStyle,
        tamanhoDoTexto: DynamicTypeSize = .large
    ) throws -> UIImage {
        let picoSuperior = Date(timeIntervalSinceReferenceDate: 2.7)
        let conteudo = VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
            RotuloDaMarca()
                .frame(height: 32)
            VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
                IlustracaoDeBoasVindas(ativa: true, dataFixa: picoSuperior, forcarAssentada: true)
                    .frame(maxWidth: .infinity, maxHeight: 180)
                    .mask { IlustracaoDeBoasVindas.mascaraDaBase }
                Text("Entrar no Frila")
                    .font(FrilaTipo.tituloDaTela)
            }
        }
        .padding(FrilaEspaco.grupo)
        .frame(width: largura, alignment: .topLeading)
        .background(FrilaCor.fundo)
        .environment(\.colorScheme, estilo == .dark ? .dark : .light)
        .environment(\.dynamicTypeSize, tamanhoDoTexto)

        let host = UIHostingController(rootView: conteudo)
        host.overrideUserInterfaceStyle = estilo
        let tamanho = host.sizeThatFits(in: CGSize(width: largura, height: 852))
        host.view.frame = CGRect(origin: .zero, size: tamanho)
        host.view.layoutIfNeeded()

        let renderizador = UIGraphicsImageRenderer(bounds: host.view.bounds)
        return renderizador.image { _ in
            host.view.drawHierarchy(in: host.view.bounds, afterScreenUpdates: true)
        }
    }

    @Test("Preserva altura em Padrão e SE com mascaraDaBase e oculta no tema escuro e AX5")
    func verificarLayoutETemasComMascaraDaBase() throws {
        let padrao = try renderizar(largura: 393, estilo: .light)
        let se = try renderizar(largura: 375, estilo: .light)
        let escuro = try renderizar(largura: 393, estilo: .dark)
        let ax5 = try renderizar(largura: 393, estilo: .light, tamanhoDoTexto: .accessibility5)

        // Estender a máscara no topo não altera a altura do quadro nem o layout restante.
        #expect(abs(padrao.size.height - se.size.height) < 1)
        #expect(escuro.size.height < padrao.size.height)
        #expect(ax5.size.height < padrao.size.height)

        #expect(IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: .light, tamanhoDoTexto: .large, classeVertical: .regular))
        #expect(!IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: .dark, tamanhoDoTexto: .large, classeVertical: .regular))
        #expect(!IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: .light, tamanhoDoTexto: .accessibility5, classeVertical: .regular))
        #expect(!IlustracaoDeBoasVindas.deveExibir(esquemaDeCores: .light, tamanhoDoTexto: .large, classeVertical: .compact))
    }
}
