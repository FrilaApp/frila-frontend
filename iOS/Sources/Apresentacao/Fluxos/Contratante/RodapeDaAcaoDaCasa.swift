import FrilaDominio
import SwiftUI

extension View {
    /// O grupo ancorado embaixo da tela (D-DS-09 do redesign), como o `rodapeAncorado` da fundação, mas que só existe
    /// quando há ação principal a mostrar: com `visivel` falso, não reserva espaço nem desenha o fio. Serve às telas da
    /// casa em que o botão laranja aparece conforme o estado (confirmar presença, chamar selecionados, enviar chamada).
    /// O erro da ação e o texto do que o toque faz vão dentro do grupo, antes do botão.
    ///
    /// `recolhido` tira o grupo da tela por um momento (sem altura, conteúdo nem fio) sem tirá-lo da árvore: assim ele
    /// continua sabendo onde está o teclado e, ao voltar com o teclado já aberto, volta no lugar certo.
    func rodapeAncoradoSe<Conteudo: View>(_ visivel: Bool, recolhido: Bool = false,
                                          @ViewBuilder _ conteudo: () -> Conteudo) -> some View {
        safeAreaInset(edge: .bottom, spacing: 0) {
            if visivel {
                VStack(spacing: FrilaEspaco.item) {
                    if !recolhido { conteudo() }
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.top, recolhido ? 0 : FrilaEspaco.bloco)
                .padding(.bottom, recolhido ? 0 : FrilaEspaco.item)
                .frame(maxWidth: .infinity)
                .modifier(RodapeAcimaDoTeclado(recolhido: recolhido))
                .background { if !recolhido { FundoDoRodape() } }
                .overlay(alignment: .top) {
                    if !recolhido {
                        Rectangle()
                            .fill(FrilaCor.divisoria)
                            .frame(height: 1)
                            .accessibilityHidden(true)
                    }
                }
            }
        }
    }
}

/// A medida de uma linha de interruptor ou de data dentro de um `FrilaGrupoDeLinhas`: a margem do cartão dos dois lados
/// e o alvo de 48 pt.
struct LinhaDeControleDaCasa: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(.horizontal, FrilaMedidaDeLinha.margem)
            .padding(.vertical, FrilaEspaco.item)
            .frame(maxWidth: .infinity, minHeight: FrilaMetrica.alvo, alignment: .leading)
    }
}

/// Uma linha de data e hora (Início, Término) de um `FrilaGrupoDeLinhas`. No tamanho padrão é o seletor compacto, com o
/// rótulo ao lado. Em texto de acessibilidade o seletor compacto (data e hora lado a lado) passa da largura da tela e
/// alarga a rolagem inteira: o rótulo vai em cima, e a data e a hora ficam uma embaixo da outra.
struct LinhaDeDataDaCasa: View {
    let rotulo: String
    @Binding var data: Date
    let faixa: ClosedRange<Date>
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto

    var body: some View {
        Group {
            if tamanhoDoTexto.isAccessibilitySize {
                VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                    Text(verbatim: rotulo).font(FrilaTipo.corpo)
                    // O seletor compacto é um controle do sistema que não quebra linha: em AX5 a data sozinha passa da
                    // largura da tela e arrasta o conteúdo inteiro para fora dela. Ele fica no maior tamanho que cabe.
                    DatePicker(selection: $data, in: faixa, displayedComponents: .date) { Text(verbatim: rotulo) }
                        .labelsHidden()
                        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                    DatePicker(selection: $data, in: faixa, displayedComponents: .hourAndMinute) { Text(verbatim: rotulo) }
                        .labelsHidden()
                        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                }
            } else {
                DatePicker(selection: $data, in: faixa) { Text(verbatim: rotulo).font(FrilaTipo.corpo) }
            }
        }
        .environment(\.locale, FormatadorFrila.locale)
        .modifier(LinhaDeControleDaCasa())
    }
}

