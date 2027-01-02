@testable import FrilaApresentacao
import SwiftUI
import Testing
import UIKit

/// O cursor passando de um campo de senha para o outro pelo estado da tela, o caminho que "Definir senha" usa quando o
/// "Próximo" não consegue pegar o cursor na hora.
@Suite("Foco dos campos de senha", .serialized)
@MainActor
struct FocoDosCamposDeSenhaTests {
    @Test("Pelo estado, o cursor chega ao segundo campo e fica nele")
    func oCursorFicaNoSegundoCampo() async throws {
        let tela = try await DoisCamposEmJanela()
        defer { tela.fechar() }

        _ = tela.primeiro.becomeFirstResponder()
        try await esperar { tela.estado.focado == .primeiro }

        tela.estado.focado = .segundo
        try await esperar { tela.segundo.isFirstResponder }
        // O cursor chegava e sumia em seguida, quando o "soltar" do primeiro terminava.
        try await Task.sleep(for: .milliseconds(500))

        #expect(tela.segundo.isFirstResponder)
        #expect(!tela.primeiro.isFirstResponder)
        #expect(tela.estado.focado == .segundo)
    }

    @Test("Campo desligado não pega o cursor, nem mais tarde, quando volta a ligar")
    func campoDesligadoNaoPuxaOCursorDepois() async throws {
        let tela = try await DoisCamposEmJanela()
        defer { tela.fechar() }

        tela.estado.segundoHabilitado = false
        try await esperar { !tela.segundo.isEnabled }
        tela.estado.focado = .segundo
        try await esperar { tela.estado.focado == nil }

        tela.estado.segundoHabilitado = true
        try await esperar { tela.segundo.isEnabled }
        try await Task.sleep(for: .milliseconds(500))

        #expect(!tela.segundo.isFirstResponder)
        #expect(tela.estado.focado == nil)
    }

    /// Sem prazo fixo: sai assim que a condição vale e reprova se ela não chegar a valer.
    private func esperar(_ condicao: () -> Bool, linha: SourceLocation = #_sourceLocation) async throws {
        for _ in 0..<150 where !condicao() {
            try await Task.sleep(for: .milliseconds(20))
        }
        try #require(condicao(), sourceLocation: linha)
    }
}

private enum CampoDaProva: Hashable {
    case primeiro
    case segundo
}

@MainActor @Observable
private final class EstadoDaProva {
    var focado: CampoDaProva?
    var segundoHabilitado = true
}

private struct DoisCampos: View {
    let estado: EstadoDaProva

    var body: some View {
        ScrollView {
            VStack {
                campo(.primeiro, identificador: "prova-primeiro", habilitado: true)
                campo(.segundo, identificador: "prova-segundo", habilitado: estado.segundoHabilitado)
            }
        }
        .frilaKeyboardDismissScope()
    }

    private func campo(_ qual: CampoDaProva, identificador: String, habilitado: Bool) -> some View {
        CampoDeSenhaComVisibilidade(
            texto: .constant(""),
            senhaVisivel: .constant(false),
            placeholder: identificador,
            rotuloAcessibilidade: identificador,
            identificadorCampo: identificador,
            identificadorBotao: identificador + "-ver",
            returnKeyType: .next,
            habilitado: habilitado,
            estaFocado: Binding(
                get: { estado.focado == qual },
                set: { focado in
                    if focado {
                        estado.focado = qual
                    } else if estado.focado == qual {
                        estado.focado = nil
                    }
                }
            ),
            ocultarPorSeguranca: false,
            aoSubmeter: {}
        )
        .frilaFormField(id: identificador, isFocused: estado.focado == qual, onDismiss: { estado.focado = nil })
    }
}

/// Os dois campos montados numa janela da cena do app, como na tela: fora dela não há cursor.
@MainActor
private struct DoisCamposEmJanela {
    let estado = EstadoDaProva()
    let primeiro: UITextField
    let segundo: UITextField
    private let janela: UIWindow

    init() async throws {
        let cena = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        janela = UIWindow(windowScene: cena)
        let tela = UIHostingController(rootView: DoisCampos(estado: estado))
        janela.rootViewController = tela
        janela.makeKeyAndVisible()

        func campos(_ view: UIView) -> [UITextField] {
            if let campo = view as? UITextField { return [campo] }
            return view.subviews.flatMap(campos)
        }
        var achados: [UITextField] = []
        for _ in 0..<150 where achados.count < 2 {
            tela.view.layoutIfNeeded()
            achados = campos(tela.view)
            if achados.count < 2 { try await Task.sleep(for: .milliseconds(20)) }
        }
        primeiro = try #require(achados.first { $0.accessibilityIdentifier == "prova-primeiro" })
        segundo = try #require(achados.first { $0.accessibilityIdentifier == "prova-segundo" })
    }

    func fechar() {
        janela.endEditing(true)
        janela.isHidden = true
    }
}
