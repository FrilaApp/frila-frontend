@testable import FrilaApresentacao
import SwiftUI
import Testing
import UIKit

@Suite("CampoEmailNativo — Reentrância e Sincronização")
@MainActor
struct CampoEmailNativoTests {
    private func criarNativo(
        texto: Binding<String>,
        foco: PonteDeFoco = PonteDeFoco(),
        habilitado: Bool = true
    ) -> CampoEmailNativo {
        CampoEmailNativo(
            texto: texto,
            habilitado: habilitado,
            reservaDireita: 56,
            foco: foco,
            ocultarTexto: false,
            identificadorAcessibilidade: "entrada-email",
            textContentType: .emailAddress,
            returnKeyType: .send,
            aoInteragir: {},
            completaNoRetorno: false,
            aoEnviar: {},
            aoMudarCursor: { _ in }
        )
    }

    private func moverCursor(_ campo: UITextField, para offset: Int, comprimento: Int = 0) {
        guard let inicio = campo.position(from: campo.beginningOfDocument, offset: offset),
              let fim = campo.position(from: inicio, offset: comprimento) else {
            Issue.record("Offset inválido \(offset) para texto '\(campo.text ?? "")'")
            return
        }
        campo.selectedTextRange = campo.textRange(from: inicio, to: fim)
    }

    private func offsetDoCursor(_ campo: UITextField) -> NSRange? {
        guard let selecao = campo.selectedTextRange else { return nil }
        return NSRange(
            location: campo.offset(from: campo.beginningOfDocument, to: selecao.start),
            length: campo.offset(from: selecao.start, to: selecao.end)
        )
    }

    @Test("Reentrância de updateUIView durante editou(_:) não reverte o 3º caractere recém-digitado")
    func reentranciaDuranteEditouNaoSobrescreveTextoRecemDigitado() {
        var estado = "ab"
        let foco = PonteDeFoco()
        let campo = CampoComMargens()
        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: .constant(estado), foco: foco))

        coordenador.sincronizar(campo, com: criarNativo(texto: .constant(estado), foco: foco))
        #expect(campo.text == "ab")

        // Simula o UITextField recebendo o 3º caractere antes do binding propagar.
        campo.text = "abc"
        moverCursor(campo, para: 3)

        var houveReentrancia = false
        let bindingComReentrancia = Binding<String>(
            get: { estado },
            set: { novo in
                // Antes de atualizar `estado`, SwiftUI reentra em updateUIView com o snapshot anterior ("ab").
                houveReentrancia = true
                coordenador.sincronizar(campo, com: criarNativo(texto: .constant(estado), foco: foco))
                estado = novo
            }
        )

        coordenador.pai = criarNativo(texto: bindingComReentrancia, foco: foco)
        coordenador.editou(campo)

        #expect(houveReentrancia)
        #expect(estado == "abc")
        #expect(campo.text == "abc")
        #expect(offsetDoCursor(campo) == NSRange(location: 3, length: 0))

        // Atualização normal subsequente com o binding já em dia mantém texto e cursor.
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant(estado), foco: foco))
        #expect(campo.text == "abc")
        #expect(offsetDoCursor(campo) == NSRange(location: 3, length: 0))
    }

    @Test("Reentrância no meio do texto preserva o conteúdo editado e a posição do cursor")
    func reentranciaNoMeioDoTextoPreservaTextoECursor() {
        var estado = "ab@gmail.com"
        let foco = PonteDeFoco()
        let campo = CampoComMargens()
        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: .constant(estado), foco: foco))

        coordenador.sincronizar(campo, com: criarNativo(texto: .constant(estado), foco: foco))
        campo.text = "abc@gmail.com"
        moverCursor(campo, para: 3)

        let bindingComReentrancia = Binding<String>(
            get: { estado },
            set: { novo in
                coordenador.sincronizar(campo, com: criarNativo(texto: .constant(estado), foco: foco))
                estado = novo
            }
        )

        coordenador.pai = criarNativo(texto: bindingComReentrancia, foco: foco)
        coordenador.editou(campo)

        #expect(campo.text == "abc@gmail.com")
        #expect(offsetDoCursor(campo) == NSRange(location: 3, length: 0))
    }

    @Test("Snapshot defasado fora de editou(_:) não sobrescreve edição mais recente do usuário")
    func atualizacaoNaoReentranteComBindingDefasadoNaoReverteTexto() {
        let foco = PonteDeFoco()
        let campo = CampoComMargens()
        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: .constant("ab"), foco: foco))

        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("ab"), foco: foco))
        campo.text = "abc"
        moverCursor(campo, para: 2)

        // Um updateUIView disparado por outro estado ainda carrega texto == "ab".
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("ab"), foco: foco))

        #expect(campo.text == "abc")
        #expect(offsetDoCursor(campo) == NSRange(location: 2, length: 0))
    }

    @Test("Atualizações programáticas legítimas (inicial, autocomplete, limpeza externa e seleção) continuam funcionando")
    func atualizacaoProgramaticaDoBindingAtualizaCampo() {
        let foco = PonteDeFoco()
        let campo = CampoComMargens()
        let inicial = "inicial@exemplo.com"
        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: .constant(inicial), foco: foco))

        // 1. Preenchimento inicial não vazio.
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant(inicial), foco: foco))
        #expect(campo.text == inicial)

        // 2. Autocomplete de domínio.
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("joao@g"), foco: foco))
        #expect(campo.text == "joao@g")
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("joao@gmail.com"), foco: foco))
        #expect(campo.text == "joao@gmail.com")
        #expect(offsetDoCursor(campo) == NSRange(location: 14, length: 0))

        // 3. Restauração explícita de seleção (ex.: restaurarBlocoDoArroba).
        foco.selecaoParaRestaurar = NSRange(location: 5, length: 0)
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("joao@gmail.com"), foco: foco))
        #expect(offsetDoCursor(campo) == NSRange(location: 5, length: 0))
        #expect(foco.selecaoParaRestaurar == nil)

        // 4. Limpeza externa.
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant(""), foco: foco))
        #expect(campo.text == "")
    }

    @Test("Alteração externa durante composição reconcilia em editou(_:) sem depender de novo updateUIView e sem sobrescrever o binding")
    func alteracaoExternaDuranteComposicaoEhAplicadaQuandoComposicaoTermina() {
        let foco = PonteDeFoco()
        let campo = CampoComMargens(frame: CGRect(x: 0, y: 0, width: 320, height: 48))
        let janela = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 200))
        janela.addSubview(campo)
        janela.makeKeyAndVisible()
        _ = campo.becomeFirstResponder()

        var estado = "ab"
        var sobrescreveuBinding = false
        let binding = Binding<String>(
            get: { estado },
            set: { novo in
                sobrescreveuBinding = true
                estado = novo
            }
        )
        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: binding, foco: foco))
        coordenador.sincronizar(campo, com: criarNativo(texto: binding, foco: foco))
        #expect(campo.text == "ab")

        // Inicia composição IME.
        campo.setMarkedText("gm", selectedRange: NSRange(location: 2, length: 0))
        #expect(campo.markedTextRange != nil)
        #expect(campo.text == "abgm")

        // Limpeza externa chega durante a composição: não deve interromper o IME nem descartar a pendência.
        estado = ""
        coordenador.sincronizar(campo, com: criarNativo(texto: binding, foco: foco))
        #expect(campo.text == "abgm")
        #expect(campo.markedTextRange != nil)

        // Composição termina e UIKit dispara editou(_:) sem nenhum novo sincronizar/updateUIView.
        campo.unmarkText()
        #expect(campo.markedTextRange == nil)
        coordenador.editou(campo)
        #expect(campo.text == "")
        #expect(estado == "")
        #expect(!sobrescreveuBinding)

        campo.resignFirstResponder()
        janela.isHidden = true
    }

    @Test("Alteração externa durante composição reconcilia ao encerrar edição (textFieldDidEndEditing) sem novo updateUIView")
    func alteracaoExternaDuranteComposicaoReconciliaAoEncerrarEdicao() {
        let foco = PonteDeFoco()
        let campo = CampoComMargens(frame: CGRect(x: 0, y: 0, width: 320, height: 48))
        let janela = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 200))
        janela.addSubview(campo)
        janela.makeKeyAndVisible()
        _ = campo.becomeFirstResponder()

        let coordenador = CampoEmailNativo.Coordenador(criarNativo(texto: .constant("ab"), foco: foco))
        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("ab"), foco: foco))
        campo.setMarkedText("gm", selectedRange: NSRange(location: 2, length: 0))
        #expect(campo.markedTextRange != nil)

        coordenador.sincronizar(campo, com: criarNativo(texto: .constant("novo@exemplo.com"), foco: foco))
        #expect(campo.text == "abgm")

        // Ao perder foco / encerrar composição, reconcilia sem chamar sincronizar novamente.
        campo.unmarkText()
        coordenador.textFieldDidEndEditing(campo)
        #expect(campo.text == "novo@exemplo.com")

        campo.resignFirstResponder()
        janela.isHidden = true
    }
}
