import Foundation
import UIKit
import XCTest

enum Espera {
    // Folga para a consulta da árvore de acessibilidade na CI sem deixar os testes mais lentos.
    static let aparecer: TimeInterval = 10
}

/// Toca em um elemento de UI garantindo que ele exista e esteja interagível antes do toque.
func tocar(_ elemento: XCUIElement, timeout: TimeInterval = Espera.aparecer, file: StaticString = #filePath, line: UInt = #line) {
    XCTAssertTrue(elemento.waitForExistence(timeout: timeout), "o que ia ser tocado não apareceu: \(elemento)", file: file, line: line)
    if !elemento.isHittable || !elemento.isEnabled {
        let pronto = NSPredicate(format: "hittable == true AND enabled == true")
        let espera = XCTNSPredicateExpectation(predicate: pronto, object: elemento)
        _ = XCTWaiter.wait(for: [espera], timeout: timeout)
    }
    elemento.tap()
}

/// Rola até o elemento ficar inteiro acima do botão preso embaixo: numa tela pequena ele pode "existir" atrás do rodapé, e o
/// toque cairia no botão.
func rolarAcimaDoRodape(_ elemento: XCUIElement, rodape: XCUIElement, em app: XCUIApplication) {
    for _ in 0..<8 where !(elemento.isHittable && elemento.frame.maxY <= rodape.frame.minY) { app.swipeUp(velocity: .slow) }
}

/// Toca uma única vez em um botão quando um campo pode estar com o teclado aberto.
///
/// Regra atual (M21): o toque no botão age já no 1º toque e fecha o teclado sem necessidade de segundo tap.
func tocarFechandoTeclado(_ elemento: XCUIElement, em app: XCUIApplication, timeout: TimeInterval = Espera.aparecer, file: StaticString = #filePath, line: UInt = #line) {
    tocar(elemento, timeout: timeout, file: file, line: line)
}

/// Onde começa o que o teclado tapa. O quadro do teclado não conta a barra do "OK" nem a faixa das sugestões acima dele:
/// um botão ali passava por "à vista" e o toque caía nas sugestões.
func topoDoTeclado(_ app: XCUIApplication) -> CGFloat {
    let teclado = app.keyboards.firstMatch.frame.minY
    let barra = app.toolbars.firstMatch
    guard barra.exists, barra.frame.maxY <= teclado + 1, teclado - barra.frame.minY < 120 else { return teclado }
    return barra.frame.minY
}

extension XCUIElement {
    /// Garante o foco do teclado antes de digitar. Com a regra atual (03/12), tocar de campo em campo
    /// move o foco já no 1º toque mantendo o teclado aberto.
    func garantirFocoDoTeclado(file: StaticString = #filePath, line: UInt = #line) {
        guard !esperarFocoDoTeclado(self, timeout: 1) else { return }
        for _ in 0..<2 {
            if isHittable { tap() }
            if esperarFocoDoTeclado(self, timeout: 2) { return }
        }
    }
}

/// Fecha o teclado numérico pela barra "Ok" que o `CampoMascara` põe acima dele desde o #650. A barra
/// aumenta o teclado em 44 pt e cobre o que vem logo abaixo do campo (Termos, no cadastro), e o arraste
/// não o recolhe. Devolve `true` quando o teclado fechou.
@discardableResult
func fecharTecladoPeloOk(_ app: XCUIApplication) -> Bool {
    let teclado = app.keyboards.firstMatch
    guard teclado.exists else { return true }
    // O "Ok" da folha da denúncia tem outro rótulo ("Recolher teclado") e o identificador `recolher-teclado`.
    let ok = app.toolbars.buttons.matching(NSPredicate(format: "label ==[c] %@ OR identifier == %@", "ok", "recolher-teclado")).firstMatch
    if ok.exists, ok.isHittable {
        ok.tap()
        let sumiu = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: teclado)
        if XCTWaiter.wait(for: [sumiu], timeout: 2) == .completed { return true }
    }
    // Em iOS 26 (CI), o "OK" de ToolbarItemGroup(.keyboard) pode existir na barra sem ser exposto
    // como botão filho em app.toolbars.buttons: toca no canto direito da barra acima do teclado.
    if app.toolbars.firstMatch.exists {
        let quadroDoTeclado = teclado.frame
        let origem = app.windows.firstMatch.coordinate(withNormalizedOffset: .zero)
        // Primeiro o meio da própria barra, que é onde o botão é desenhado; depois as alturas já usadas.
        let barra = app.toolbars.firstMatch.frame
        // Só vale se a barra estiver logo acima do teclado; outra barra da tela não é a do "Ok".
        let recuoDaBarra = quadroDoTeclado.minY - barra.midY
        let recuos = (20.0...100.0).contains(recuoDaBarra) ? [recuoDaBarra, 41.0, 30.0, 52.0] : [41.0, 30.0, 52.0]
        for recuo in recuos where teclado.exists {
            origem.withOffset(CGVector(dx: quadroDoTeclado.maxX - 46, dy: quadroDoTeclado.minY - recuo)).tap()
            let sumiu = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: teclado)
            if XCTWaiter.wait(for: [sumiu], timeout: 2) == .completed { return true }
        }
    }
    return !teclado.exists
}

/// Em AX5, o botão "Entrar" da TelaCodigo fica no conteúdo rolável (não no rodapé fixo).
/// Em tamanho padrão (sem AX5), o botão está no rodapé fixo e é hittable imediatamente: a função
/// retorna sem fechar o teclado nem rolar.
/// Quando não está hittable (AX5), fecha o teclado pelo OK da toolbar, aguarda o layout assentar
/// e rola até o botão com tentativas suficientes para alcançar y≈1044 numa tela de 874 pt.
func fecharTecladoERolarAteCodigoEntrar(_ app: XCUIApplication) {
    let botao = app.buttons["codigo-entrar"]
    guard botao.waitForExistence(timeout: Espera.aparecer) else { return }
    if botao.isHittable { return }
    fecharTecladoPeloOk(app)
    if botao.isHittable { return }
    // Folga para o layout assentar após o teclado sumir.
    let layoutAssentou = XCTNSPredicateExpectation(
        predicate: NSPredicate(format: "hittable == true"),
        object: botao
    )
    if XCTWaiter.wait(for: [layoutAssentou], timeout: 1.5) == .completed { return }
    // O layout ainda não assentou: rola com mais tentativas.
    trazerParaAJanela(botao, em: app, tentativas: 8)
}

/// O formulário de publicar vaga (o Estúdio de Criação) na tela. A barra do Estúdio mostra
/// "Publicar vaga, etapa n de 3" no lugar do título "Nova vaga" do formulário antigo.
@discardableResult
func esperarFormularioDePublicarVaga(_ app: XCUIApplication, timeout: TimeInterval = Espera.aparecer) -> Bool {
    app.descendants(matching: .any)["publicar-vaga-formulario"].waitForExistence(timeout: timeout)
}

/// O Estúdio celebra a vaga publicada antes de seguir: concluir a celebração leva o fluxo adiante.
func concluirCelebracao(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
    tocar(app.buttons["celebracao-concluir"], file: file, line: line)
}

/// Digita o valor por turno no campo do estúdio, como a casa: os números entram pelos centavos. Apaga o que
/// houver antes e fecha o teclado numérico pelo "OK".
func ajustarValorPorTurno(_ app: XCUIApplication, para valor: Int, file: StaticString = #filePath, line: UInt = #line) {
    fecharTeclado(app)
    let campo = app.textFields["valor-vaga-campo"]
    XCTAssertTrue(campo.waitForExistence(timeout: Espera.aparecer), "o campo do valor deve existir", file: file, line: line)
    trazerParaAJanela(campo, em: app)
    esperarEstabilizacaoDeFrame(campo, timeout: 3)
    // O campo pode parar em parte atrás do rodapé, onde o toque não dá foco.
    tocarNoVisivel(campo, em: app, acimaDe: app.buttons["publicar-vaga-botao"], file: file, line: line)
    XCTAssertTrue(esperarFocoDoTeclado(campo, timeout: 3), "o campo do valor deveria receber o teclado", file: file, line: line)
    campo.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 9) + "\(valor)00")
    fecharTecladoPeloOk(app)
    let comMilhar = valor.formatted(.number.locale(Locale(identifier: "pt_BR")))
    conferirValor(campo, "R$ \(comMilhar),00", file: file, line: line)
}

/// Fecha o teclado se ele estiver aberto: Return encerra a edição do campo de texto focado; se o
/// teclado continuar (campo sem Return), a rolagem interativa do estúdio o recolhe.
func fecharTeclado(_ app: XCUIApplication) {
    let teclado = app.keyboards.firstMatch
    guard teclado.exists else { return }
    app.typeText("\n")
    if !esperarTecladoSumir(teclado, timeout: 2) {
        app.swipeDown(velocity: .slow)
        _ = esperarTecladoSumir(teclado, timeout: 2)
    }
}

/// Espera o teclado sumir. Cada espera cria a sua expectativa: uma `XCTestExpectation` só pode ser esperada uma
/// vez ("expectations can only be waited on once"), e reaproveitá-la na segunda espera quebrava o teste na CI.
@discardableResult
private func esperarTecladoSumir(_ teclado: XCUIElement, timeout: TimeInterval) -> Bool {
    let sumiu = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: teclado)
    return XCTWaiter.wait(for: [sumiu], timeout: timeout) == .completed
}

/// Traz o elemento para a área tocável. O Estúdio alinha a rolagem ao topo da seção
/// (`FrilaLPEJobFormSectionPagingBehavior`): uma faixa fixa de altura nunca é atingida, e o laço
/// antigo oscilava dez vezes entre "alto demais" e "baixo demais" (2,5 s cada no simulador, três
/// vezes por teste). Aqui basta o elemento ser tocável, e a rolagem para quando o quadro não se move.
func trazerParaAJanela(_ elemento: XCUIElement, em app: XCUIApplication, tentativas: Int = 4) {
    let janela = app.windows.firstMatch.frame
    var anterior = CGRect.null
    for _ in 0..<tentativas {
        guard elemento.exists else {
            app.swipeUp(velocity: .slow)
            continue
        }
        if elemento.isHittable { return }
        let quadro = elemento.frame
        if quadro.equalTo(anterior) { return }
        anterior = quadro
        if quadro.midY < janela.midY {
            app.swipeDown(velocity: .slow)
        } else {
            app.swipeUp(velocity: .slow)
        }
    }
}

/// O preço composto (`FrilaPriceTag`: moeda na marca, Prodigy Sans, leitura em bloco) chega ao XCUITest como um
/// elemento só, de tipo "outro" e rótulo "R$ 160" (espaço inseparável depois de "R$"), e não como
/// `StaticText`. O atalho (botão) tem outro rótulo ("160 reais por turno"), então não entra aqui.
func textoDoPreco(_ valor: Int) -> NSPredicate {
    NSPredicate(format: "label == %@ OR label == %@", "R$\u{00A0}\(valor)", "R$ \(valor)")
}

/// Verdadeiro se há um preço na tela com o valor em reais.
func mostraDinheiro(_ app: XCUIApplication, _ valor: Int) -> Bool {
    app.descendants(matching: .any).matching(textoDoPreco(valor)).firstMatch.exists
}

/// Substitui o texto de um campo: foca (até quatro toques, pois o estúdio reorganiza o formulário quando o
/// teclado sobe e o escopo de fechamento consome o primeiro toque com outro teclado aberto), apaga o que há e
/// digita o novo. Sem pausa fixa: antes de cada toque espera o campo ficar tocável (o quadro parar de mexer) e
/// depois espera o foco com prazo próprio, numa expectativa nova a cada espera.
func substituirTexto(_ campo: XCUIElement, por texto: String, file: StaticString = #filePath, line: UInt = #line) {
    var focado = false
    for _ in 0..<4 where !focado {
        esperarEstabilizacaoDeFrame(campo, timeout: 3)
        campo.tap()
        focado = esperarFocoDoTeclado(campo, timeout: 3)
    }
    if !focado {
        // Sem a tela, a falha na CI só diz "não recebeu foco": anexa o que estava na tela e o estado do campo.
        let anexo = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        anexo.name = "sem-foco-\(campo.identifier)-existe=\(campo.exists)-tocavel=\(campo.isHittable)-teclado=\(XCUIApplication().keyboards.firstMatch.exists)"
        anexo.lifetime = .keepAlways
        XCTContext.runActivity(named: "o campo não recebeu foco") { $0.add(anexo) }
    }
    XCTAssertTrue(focado, "o campo deveria receber o foco do teclado", file: file, line: line)
    guard focado else { return }
    // O toque no meio do campo cai depois do fim de um texto curto, e o cursor fica no fim.
    let atual = (campo.value as? String) ?? ""
    if !atual.isEmpty {
        campo.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: atual.count))
    }
    campo.digitarEEsperar(texto, file: file, line: line)
}

/// Aguarda até que o elemento obtenha foco do teclado (`hasKeyboardFocus`).
///
/// Consulta o foco já na entrada e uma última vez quando o prazo vence. `XCTNSPredicateExpectation` só faz a
/// 1ª consulta cerca de 1 s depois: com prazo curto e executor lento, a resposta chegava depois do prazo e o
/// campo focado (teclado aberto no vídeo) era dado como sem foco (iOS noturna de 21/12, fatia 4).
@discardableResult
func esperarFocoDoTeclado(_ elemento: XCUIElement, timeout: TimeInterval = Espera.aparecer) -> Bool {
    let comFoco = NSPredicate(format: "hasKeyboardFocus == true")
    func temFoco() -> Bool { elemento.exists && comFoco.evaluate(with: elemento) }
    let limite = Date().addingTimeInterval(timeout)
    while Date() < limite {
        if temFoco() { return true }
        RunLoop.current.run(until: min(limite, Date().addingTimeInterval(0.2)))
    }
    return temFoco()
}

/// Aguarda até que o estado de habilitação (`isEnabled`) do elemento seja o esperado.
@discardableResult
func esperarHabilitado(_ elemento: XCUIElement, _ habilitado: Bool = true, timeout: TimeInterval = Espera.aparecer) -> Bool {
    let predicado = NSPredicate(format: "isEnabled == %@", NSNumber(value: habilitado))
    let espera = XCTNSPredicateExpectation(predicate: predicado, object: elemento)
    return XCTWaiter.wait(for: [espera], timeout: timeout) == .completed
}

/// Aguarda até que o estado de seleção (`isSelected`) do elemento seja o esperado.
@discardableResult
func esperarSelecionado(_ elemento: XCUIElement, _ selecionado: Bool = true, timeout: TimeInterval = Espera.aparecer) -> Bool {
    let predicado = NSPredicate(format: "isSelected == %@", NSNumber(value: selecionado))
    let espera = XCTNSPredicateExpectation(predicate: predicado, object: elemento)
    return XCTWaiter.wait(for: [espera], timeout: timeout) == .completed
}

/// Aguarda o interruptor ficar ligado.
func esperarLigada(_ chave: XCUIElement) -> Bool {
    let ligada = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '1'"), object: chave)
    return XCTWaiter.wait(for: [ligada], timeout: 5) == .completed
}

/// Toca no meio do interruptor (o centro da linha não o aciona) com duração de dedo. Um toque de 0 ms não é
/// reconhecido pelo `UISwitch` e a chave não muda (reproduzido, medido pelo `touch.timestamp`); a hipótese é que na CI
/// o `tap()` por coordenada às vezes chega assim (#1439).
func tocarNaChave(_ confirmo: XCUIElement) {
    // Com o rótulo escondido, o próprio elemento é o interruptor.
    let interna = confirmo.switches.firstMatch
    (interna.exists ? interna : confirmo).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
}

/// Aguarda o quadro do elemento parar de mudar.
func esperarParar(_ elemento: XCUIElement, timeout: TimeInterval = 8) -> Bool {
    let limite = Date().addingTimeInterval(timeout)
    var anterior = elemento.frame
    while Date() < limite {
        Thread.sleep(forTimeInterval: 0.5)
        let atual = elemento.frame
        if atual == anterior { return true }
        anterior = atual
    }
    return false
}

/// Aguarda a estabilização do frame do elemento (cessar momentum de rolagem).
func esperarEstabilizacaoDeFrame(_ elemento: XCUIElement, timeout: TimeInterval = 2.0) {
    let predicado = NSPredicate(format: "isHittable == true")
    let espera = XCTNSPredicateExpectation(predicate: predicado, object: elemento)
    _ = XCTWaiter.wait(for: [espera], timeout: timeout)
}

/// A margem segura de baixo deste aparelho, medida numa janela do app que roda os testes (o mesmo aparelho do app
/// testado): 34 pt onde há indicador de início, 0 onde não há, como no iPhone SE.
func margemSeguraDeBaixo() -> CGFloat? {
    MainActor.assumeIsolated {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).first?.safeAreaInsets.bottom
    }
}

/// A faixa da tela em que o toque chega ao conteúdo: abaixo da barra de cima e acima do que estiver preso embaixo, a
/// barra de abas, o rodapé (quando a chamada o informa em `acimaDe`) e a margem segura. O `respiro` é o quanto o fundo
/// do rodapé começa acima do elemento informado.
func faixaLivre(em app: XCUIApplication, acimaDe rodape: XCUIElement? = nil, respiro: CGFloat = 0,
                file: StaticString = #filePath, line: UInt = #line) -> (topo: CGFloat, base: CGFloat) {
    let janela = app.windows.firstMatch.frame
    let topo = app.navigationBars.allElementsBoundByIndex.map { $0.frame.maxY }.filter { $0 < janela.midY }.max() ?? 60
    let margem = margemSeguraDeBaixo()
    XCTAssertNotNil(margem, "não deu para medir a margem segura do aparelho", file: file, line: line)
    var base = janela.maxY - (margem ?? 34)
    // Por baixo de uma folha a barra de abas segue na árvore: só conta a que dá para tocar.
    let abas = app.tabBars.firstMatch
    if abas.exists, abas.buttons.firstMatch.isHittable { base = min(base, abas.frame.minY) }
    if let rodape, rodape.exists { base = min(base, rodape.frame.minY - respiro) }
    return (topo, base)
}

/// O meio do quadro está na faixa, com 22 pt de folga de cada lado (metade do alvo de toque mínimo). O que está cortado
/// pela borda ou por baixo do rodapé fica de fora.
func meioLivre(_ quadro: CGRect, em faixa: (topo: CGFloat, base: CGFloat)) -> Bool {
    quadro.midY >= faixa.topo + 22 && quadro.midY <= faixa.base - 22
}

/// Com `inteiro`, além do meio, o alvo todo tem de caber na faixa. O que é mais alto que ela (um campo na letra
/// máxima) segue só a regra do meio.
func alvoLivre(_ quadro: CGRect, em faixa: (topo: CGFloat, base: CGFloat), inteiro: Bool) -> Bool {
    guard meioLivre(quadro, em: faixa) else { return false }
    if !inteiro || quadro.height > faixa.base - faixa.topo { return true }
    return quadro.minY >= faixa.topo && quadro.maxY <= faixa.base
}

/// Toca num ponto do elemento que está mesmo à vista, entre a barra de cima e a de baixo (ou o `acimaDe`), rolando
/// até lá. Com a letra máxima, `isHittable` aceita o que está coberto e o toque no centro cai fora do elemento.
func tocarNoVisivel(_ elemento: XCUIElement, em app: XCUIApplication, acimaDe rodape: XCUIElement? = nil,
                    respiroDoRodape: CGFloat = 0, inteiro: Bool = false, dx: CGFloat = 0.5,
                    tentativas: Int = 20, file: StaticString = #filePath, line: UInt = #line) {
    let origem = app.windows.firstMatch.coordinate(withNormalizedOffset: .zero)
    for _ in 0..<tentativas {
        let faixa = faixaLivre(em: app, acimaDe: rodape, respiro: respiroDoRodape, file: file, line: line)
        let (topo, base) = faixa
        let quadro = elemento.exists ? elemento.frame : nil
        if let quadro, alvoLivre(quadro, em: faixa, inteiro: inteiro) {
            // A tela pode ainda estar voltando do arrasto, e o toque num elemento em movimento se perde: espera parar e
            // confere de novo o lugar antes do único toque.
            esperarQuadroQuieto(elemento)
            let parado = elemento.frame
            // O rodapé ou o teclado podem ter mudado durante a espera: a faixa é medida de novo.
            let agora = faixaLivre(em: app, acimaDe: rodape, respiro: respiroDoRodape, file: file, line: line)
            guard alvoLivre(parado, em: agora, inteiro: inteiro) else { continue }
            origem.withOffset(CGVector(dx: parado.minX + parado.width * dx, dy: parado.midY)).tap()
            return
        }
        // Arrasto curto e lento pela margem: a rolagem rápida passa do elemento na letra máxima.
        let sobe = quadro.map { $0.midY > (topo + base) / 2 } ?? true
        let inicio = origem.withOffset(CGVector(dx: 8, dy: (topo + base) / 2))
        inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: sobe ? -150 : 150)),
                     withVelocity: .slow, thenHoldForDuration: 0.2)
    }
    XCTFail("o elemento não ficou à vista para o toque: \(elemento.exists ? "\(elemento.frame)" : "inexistente")", file: file, line: line)
}

/// Espera o campo chegar ao valor exato e só então compara. O `typeText` pode voltar antes de o app processar todas as
/// teclas, e a leitura logo depois pegava o número no meio. Se o campo parar em outro valor, reprova.
func conferirValor(_ campo: XCUIElement, _ esperado: String, _ mensagem: String = "", timeout: TimeInterval = Espera.aparecer,
                   file: StaticString = #filePath, line: UInt = #line) {
    let chegou = XCTNSPredicateExpectation(predicate: NSPredicate { elemento, _ in
        (elemento as? XCUIElement).map { valorMostrado($0) == esperado } ?? false
    }, object: campo)
    _ = XCTWaiter.wait(for: [chegou], timeout: timeout)
    XCTAssertEqual(valorMostrado(campo), esperado, mensagem, file: file, line: line)
}

/// Como `conferirValor`, para quando basta o começo do texto (o campo pode completar o que foi escrito).
func conferirComeco(_ campo: XCUIElement, _ comeco: String, _ mensagem: String = "", timeout: TimeInterval = Espera.aparecer,
                    file: StaticString = #filePath, line: UInt = #line) {
    let chegou = XCTNSPredicateExpectation(predicate: NSPredicate { elemento, _ in
        (elemento as? XCUIElement).map { valorMostrado($0).hasPrefix(comeco) } ?? false
    }, object: campo)
    _ = XCTWaiter.wait(for: [chegou], timeout: timeout)
    XCTAssertTrue(valorMostrado(campo).hasPrefix(comeco), "\(mensagem) (mostra \"\(valorMostrado(campo))\")", file: file, line: line)
}

/// O que o campo do valor mostra, com o espaço inseparável do formatador trocado por um comum.
func valorMostrado(_ campo: XCUIElement) -> String {
    ((campo.value as? String) ?? "").replacingOccurrences(of: "\u{00A0}", with: " ")
}

/// Rola pelo meio da tela até o elemento ficar tocável e acima de um rodapé ancorado (AX5).
func trazerAcimaDoRodape(_ elemento: XCUIElement, rodape: XCUIElement, em app: XCUIApplication, tentativas: Int = 6) {
    let janela = app.windows.firstMatch.frame
    for _ in 0..<tentativas {
        let acima = !rodape.exists || elemento.frame.maxY <= rodape.frame.minY
        if elemento.exists && elemento.isHittable && acima { return }
        // Mantém o ponto inicial do arrasto acima do rodapé (inclusive com teclado virtual aberto).
        let dyInicio: CGFloat = if rodape.exists && janela.height > 0 {
            max(0.25, min(0.55, (rodape.frame.minY - 60) / janela.height))
        } else {
            0.55
        }
        // Rodapé alto (teclado aberto) encurta o arrasto; o fim desce até 0.12 para ainda rolar.
        let dyFim = min(0.20, max(0.12, dyInicio - 0.25))
        let inicio = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: dyInicio))
        let fim = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: dyFim))
        inicio.press(forDuration: 0.05, thenDragTo: fim)
    }
}

/// A partir da tela inicial de login por senha (`TelaEntradaComSenha`), toca em "Criar conta"
/// para alcançar a tela de cadastro por e-mail (`TelaEntrada`).
func abrirCriarContaPelaEntrada(
    _ app: XCUIApplication,
    timeout: TimeInterval = Espera.aparecer,
    file: StaticString = #filePath,
    line: UInt = #line
) {
    let emailSenha = app.textFields["entrada-senha-email"]
    XCTAssertTrue(emailSenha.waitForExistence(timeout: timeout), "a entrada com senha deve abrir", file: file, line: line)
    let criarConta = app.buttons["entrada-senha-criar-conta"]
    XCTAssertTrue(criarConta.waitForExistence(timeout: timeout), "o botão Criar conta deve existir na entrada", file: file, line: line)
    trazerAcimaDoRodape(criarConta, rodape: app.buttons["entrada-senha-confirmar"], em: app)
    tocarFechandoTeclado(criarConta, em: app, timeout: timeout, file: file, line: line)
    XCTAssertTrue(app.textFields["entrada-email"].waitForExistence(timeout: timeout), "a tela de criar conta deve abrir", file: file, line: line)
}

/// Conclui a etapa obrigatória de definição de senha (`TelaDefinirSenha`) após confirmar o OTP.
func definirSenhaObrigatoria(
    _ app: XCUIApplication,
    senha: String = "Frila1234!",
    timeout: TimeInterval = Espera.aparecer,
    file: StaticString = #filePath,
    line: UInt = #line
) {
    let novaSenha = app.secureTextFields["definir-senha-campo"]
    XCTAssertTrue(novaSenha.waitForExistence(timeout: timeout), "a tela de definir senha deve abrir após o código", file: file, line: line)
    let salvar = app.buttons["definir-senha-salvar"]
    trazerAcimaDoRodape(novaSenha, rodape: salvar, em: app)
    novaSenha.garantirFocoDoTeclado(file: file, line: line)
    novaSenha.typeText(senha)

    let confirmacao = app.secureTextFields["definir-senha-confirmacao"]
    XCTAssertTrue(confirmacao.waitForExistence(timeout: timeout), "o campo de confirmação de senha deve existir", file: file, line: line)
    // Avança para a confirmação pelo botão Próximo do teclado (fluxo real do usuário),
    // evitando fecharTeclado()/swipeDown que rolava o campo recém-focado para trás do teclado em AX5.
    novaSenha.typeText("\n")
    XCTAssertTrue(
        esperarFocoDoTeclado(confirmacao, timeout: timeout),
        "o campo de confirmação de senha deve receber foco de teclado após Próximo (cursor no primeiro campo: "
            + "\(esperarFocoDoTeclado(novaSenha, timeout: 0)), teclado aberto: \(app.keyboards.firstMatch.exists))",
        file: file,
        line: line
    )
    confirmacao.typeText(senha)

    tocarFechandoTeclado(salvar, em: app, timeout: timeout, file: file, line: line)
}

/// Executa o login habitual por e-mail e senha em `TelaEntradaComSenha`.
func entrarComSenha(
    _ app: XCUIApplication,
    email: String,
    senha: String = "Frila1234!",
    timeout: TimeInterval = Espera.aparecer,
    file: StaticString = #filePath,
    line: UInt = #line
) {
    let campoEmail = app.textFields["entrada-senha-email"]
    XCTAssertTrue(campoEmail.waitForExistence(timeout: timeout), "a entrada com senha deve abrir", file: file, line: line)
    let confirmar = app.buttons["entrada-senha-confirmar"]
    trazerAcimaDoRodape(campoEmail, rodape: confirmar, em: app)
    campoEmail.garantirFocoDoTeclado(file: file, line: line)
    campoEmail.digitarEEsperar(email, file: file, line: line)

    let campoSenha = app.secureTextFields["entrada-senha-campo"]
    XCTAssertTrue(campoSenha.waitForExistence(timeout: timeout), "o campo de senha deve existir", file: file, line: line)
    if !campoSenha.isHittable {
        fecharTeclado(app)
        trazerAcimaDoRodape(campoSenha, rodape: confirmar, em: app)
    }
    campoSenha.garantirFocoDoTeclado(file: file, line: line)
    campoSenha.typeText(senha)

    tocarFechandoTeclado(confirmar, em: app, timeout: timeout, file: file, line: line)
}


/// Uma linha longa o bastante para o campo crescer até o limite dele nas folhas com rodapé.
let textoQueFazOCampoCrescer = "Entre pela porta lateral da rua de tras, procure a gerente no balcao e vista a camisa preta que vai estar separada na cozinha, depois leve os copos para o bar e confira o estoque do gelo antes das dez."

/// A folha com campo de várias linhas: escrevendo até o campo crescer, o botão segue preso acima do teclado e a linha
/// escrita fica acima dele. No iOS 27 o sistema não conta o que está preso ao seguir o cursor, e o texto crescia por baixo.
/// O gesto da pessoa, em cima do campo e fora dele, anda com o conteúdo e não tira o botão dali, e um toque envia,
/// como sem teclado.
@MainActor
func conferirRodapePresoAoEscrever(campo: XCUIElement, botao: XCUIElement, em app: XCUIApplication,
                                   file: StaticString = #filePath, line: UInt = #line, aposUmToque enviou: () -> Bool) {
    campo.typeText(textoQueFazOCampoCrescer)
    let teclado = app.keyboards.firstMatch
    XCTAssertTrue(teclado.waitForExistence(timeout: Espera.aparecer), "o teclado está aberto", file: file, line: line)
    esperarQuadroQuieto(campo)
    func conferirBotao(_ momento: String) {
        XCTAssertTrue(botao.exists && botao.isHittable, "\(momento): o botão está à vista", file: file, line: line)
        XCTAssertLessThanOrEqual(botao.frame.maxY, topoDoTeclado(app) + 1, "\(momento): inteiro acima do teclado",
                                 file: file, line: line)
    }
    conferirBotao("escrevendo")
    // O quadro vem cortado no que cobre o campo: coberto pelo grupo do pé, ele acabaria colado nele.
    XCTAssertGreaterThanOrEqual(botao.frame.minY - campo.frame.maxY, 16, "a linha escrita fica acima do botão",
                                file: file, line: line)
    XCTAssertGreaterThanOrEqual(campo.frame.height, 90, "o campo cresceu e aparece", file: file, line: line)
    let origem = app.coordinate(withNormalizedOffset: .zero)
    // Fora do campo (que rola o próprio texto) e do rodapé (que puxa a folha inteira): a margem, logo acima do botão.
    for (momento, x, y) in [("arrastando em cima do campo", app.frame.width / 2, campo.frame.midY),
                            ("arrastando na margem da folha", 12, botao.frame.minY - 60)] {
        // Devagar e sem soltar no embalo: o conteúdo anda o tanto do dedo e o campo não sai da árvore.
        func arrastar(_ dy: CGFloat) {
            // Para baixo, o dedo para antes do teclado, para não o fechar.
            let partida = dy > 0 ? min(y, topoDoTeclado(app) - dy - 30) : y
            let inicio = origem.withOffset(CGVector(dx: x, dy: partida))
            inicio.press(forDuration: 0.05, thenDragTo: inicio.withOffset(CGVector(dx: 0, dy: dy)), withVelocity: .slow,
                         thenHoldForDuration: 0.1)
            if campo.exists { esperarQuadroQuieto(campo) }
        }
        func quadroDoCampo() -> CGRect { campo.exists ? campo.frame : .null }
        let antes = quadroDoCampo()
        arrastar(-150)
        // Já no fim da folha, o mesmo gesto para o outro lado.
        if quadroDoCampo() == antes { arrastar(100) }
        XCTAssertNotEqual(quadroDoCampo(), antes, "\(momento): o conteúdo andou", file: file, line: line)
        esperarQuadroQuieto(botao)
        XCTAssertTrue(teclado.exists, "\(momento): o teclado segue aberto", file: file, line: line)
        conferirBotao(momento)
    }
    XCTAssertTrue(botao.isEnabled, "o botão está habilitado", file: file, line: line)
    botao.tap()
    XCTAssertTrue(enviou(), "um toque só envia, com o teclado aberto", file: file, line: line)
}

/// Espera três leituras seguidas iguais do quadro: medir com a tela ainda deslizando não prova nada.
func esperarQuadroQuieto(_ elemento: XCUIElement, prazo: TimeInterval = 5) {
    let fim = Date().addingTimeInterval(prazo)
    var anterior = elemento.frame
    var iguais = 0
    while iguais < 3, Date() < fim {
        Thread.sleep(forTimeInterval: 0.2)
        let atual = elemento.frame
        iguais = atual == anterior ? iguais + 1 : 0
        anterior = atual
    }
}
