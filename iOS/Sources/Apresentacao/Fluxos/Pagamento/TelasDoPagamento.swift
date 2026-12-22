import FrilaDominio
import SwiftUI
import UIKit

/// O pagamento do turno para a Casa: situação, valores que o servidor mandou e o Pix enquanto espera o pagamento.
struct TelaPagamentoDaCasa: View {
    @State private var viewModel: PagamentoDaCasaViewModel
    @Environment(\.scenePhase) private var fase

    init(turnoID: UUID, fonte: any FonteDoPagamento) {
        _viewModel = State(initialValue: PagamentoDaCasaViewModel(turnoID: turnoID, fonte: fonte) { UIPasteboard.general.string = $0 })
    }

    var body: some View {
        FolhaDoPagamento(leitor: viewModel.leitor, atualizar: viewModel.carregar) { pagamento in
            let situacao = TextosDoPagamento.situacao(pagamento.estado)
            CartaoDaSituacao(selo: situacao.selo, estilo: pagamento.estado.estilo, explicacao: situacao.explicacao)
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                LinhaDeValor(rotulo: TextosDoPagamento.diaria, valor: pagamento.diaria)
                LinhaDeValor(rotulo: TextosDoPagamento.taxa, valor: pagamento.taxa)
                LinhaDeValor(rotulo: TextosDoPagamento.total, valor: pagamento.total, destaque: true)
            }
            if pagamento.pix != nil { blocoDoPix }
        }
        .task {
            await viewModel.carregar()
            while !Task.isCancelled {
                await viewModel.passo()
                try? await Task.sleep(for: .seconds(1))
            }
        }
        // Quem paga sai para o app do banco: ao voltar, a tela lê de novo.
        .onChange(of: fase) { antes, depois in
            if depois == .active, antes != .active { Task { await viewModel.carregar() } }
        }
    }

    @ViewBuilder private var blocoDoPix: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            if viewModel.segundosDoPix > 0 {
                let tempo = Duration.seconds(viewModel.segundosDoPix)
                Text(verbatim: TextosDoPagamento.validade(
                    tempo.formatted(.time(pattern: viewModel.segundosDoPix >= 3600 ? .hourMinuteSecond : .minuteSecond))
                ))
                .font(FrilaTipo.apoio.monospacedDigit())
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityIdentifier("validade-do-pix")
                if viewModel.copiado {
                    AvisoFrila(verbatim: TextosDoPagamento.pixCopiado, tom: .informativo)
                        .accessibilityIdentifier("pix-copiado")
                }
            } else {
                AvisoFrila(verbatim: TextosDoPagamento.pixNoZero, tom: .alerta)
                    .accessibilityIdentifier("pix-no-zero")
            }
            BotaoPrimario(verbatim: TextosDoPagamento.copiarPix) { viewModel.copiarPix() }
                .disabled(viewModel.segundosDoPix == 0)
                .accessibilityIdentifier("copiar-pix")
        }
    }
}

/// O pagamento do turno para o profissional: a situação e o valor dele, e nada do que é da Casa.
struct TelaPagamentoDoProfissional: View {
    @State private var leitor: LeitorDoPagamento<PagamentoDoProfissional>

    init(turnoID: UUID, fonte: any FonteDoPagamento) {
        _leitor = State(initialValue: LeitorDoPagamento(turnoID: turnoID, fonte: fonte))
    }

    var body: some View {
        FolhaDoPagamento(leitor: leitor, atualizar: leitor.carregar) { pagamento in
            let situacao = TextosDoPagamento.situacao(pagamento.estado)
            CartaoDaSituacao(selo: situacao.selo, estilo: pagamento.estado.estilo, explicacao: situacao.explicacao)
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                LinhaDeValor(rotulo: TextosDoPagamento.seuValor, valor: pagamento.valor, destaque: true)
            }
        }
        .task { await leitor.carregar() }
    }
}

/// O que as duas telas têm em comum: carregar, falhar, não saber mostrar, avisar que a leitura é velha e atualizar.
private struct FolhaDoPagamento<Pagamento: Equatable & Sendable, Conteudo: View>: View {
    let leitor: LeitorDoPagamento<Pagamento>
    let atualizar: @MainActor () async -> Void
    @ViewBuilder let conteudo: (Pagamento) -> Conteudo
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    switch leitor.estado {
                    case .carregando:
                        EstadoCarregando()
                    case .falhou:
                        EstadoErro(verbatim: TextosDoPagamento.falhou) { Task { await atualizar() } }
                    case .neutro:
                        AvisoFrila(verbatim: TextosDoPagamento.neutro, tom: .informativo)
                            .accessibilityIdentifier("pagamento-neutro")
                        rodape
                    case let .mostrando(pagamento):
                        if leitor.desatualizado {
                            AvisoFrila(verbatim: TextosDoPagamento.desatualizado, tom: .alerta)
                                .accessibilityIdentifier("pagamento-desatualizado")
                        }
                        conteudo(pagamento)
                        rodape
                    }
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.vertical, FrilaEspaco.bloco)
                .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .background(FrilaCor.fundo)
            // O gesto de puxar cancela a tarefa dele; a leitura roda numa Task própria.
            .refreshable { await Task { await atualizar() }.value }
            .accessibilityIdentifier("tela-pagamento")
            .navigationTitle(Text(verbatim: TextosDoPagamento.titulo))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: {
                        Text(verbatim: TextosDoPagamento.fechar)
                            .fixedSize()
                            .frame(minWidth: FrilaMetrica.alvoMinimo, minHeight: FrilaMetrica.alvoMinimo)
                    }
                    .fixedSize()
                    .accessibilityShowsLargeContentViewer { Text(verbatim: TextosDoPagamento.fechar) }
                    .accessibilityIdentifier("fechar-pagamento")
                }
            }
        }
    }

    @ViewBuilder private var rodape: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            if let lidoEm = leitor.lidoEm {
                Text(verbatim: TextosDoPagamento.ultimaLeitura(FormatadorFrila().dataEHora(lidoEm)))
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("ultima-leitura-do-pagamento")
            }
            BotaoSecundario(verbatim: TextosDoPagamento.atualizar) { Task { await atualizar() } }
                .disabled(leitor.emVoo)
                .accessibilityIdentifier("atualizar-pagamento")
        }
    }
}

private struct CartaoDaSituacao: View {
    let selo: String
    let estilo: SeloDeStatus.Estilo
    let explicacao: String

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            SeloDeStatus(verbatim: selo, estilo: estilo)
            Text(verbatim: explicacao)
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .cartaoFrila()
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("situacao-do-pagamento")
    }
}

private struct LinhaDeValor: View {
    let rotulo: String
    let valor: Dinheiro
    var destaque = false

    var body: some View {
        // Com texto grande, o valor desce para a linha de baixo em vez de cortar.
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline) {
                textoDoRotulo
                Spacer(minLength: FrilaEspaco.item)
                textoDoValor
            }
            VStack(alignment: .leading, spacing: FrilaEspaco.minimo) {
                textoDoRotulo
                textoDoValor
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, FrilaMedidaDeLinha.margem)
        .padding(.vertical, FrilaEspaco.item)
        .frame(minHeight: FrilaMetrica.alvo)
        .accessibilityElement(children: .combine)
    }

    private var textoDoRotulo: some View {
        Text(verbatim: rotulo).font(FrilaTipo.corpo).foregroundStyle(FrilaCor.textoSecundario)
    }

    private var textoDoValor: some View {
        Text(verbatim: FormatadorFrila().dinheiro(valor))
            .font(destaque ? FrilaTipo.nome : FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .accessibilityLabel(Text(verbatim: FrilaMoney.spoken(cents: valor.centavos)))
    }
}

private extension EstadoDoPagamentoDaCasa {
    var estilo: SeloDeStatus.Estilo {
        switch self {
        case .aguardandoPagamento, .devolucaoEmAndamento: .andamento
        case .pago: .destaque
        case .falha: .contorno
        case .vencido, .devolvido: .encerrado
        }
    }
}

private extension EstadoDoPagamentoDoProfissional {
    var estilo: SeloDeStatus.Estilo {
        switch self {
        case .aguardandoCasa: .contorno
        case .confirmadoRetido, .aCaminho: .andamento
        case .recebido: .destaque
        case .cancelado: .encerrado
        }
    }
}
