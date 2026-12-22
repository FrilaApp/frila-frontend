import FrilaDominio
import SwiftUI
import UIKit

/// O pagamento do turno para a Casa: situação, valores que o servidor mandou e o Pix enquanto espera o pagamento.
struct TelaPagamentoDaCasa: View {
    @State private var viewModel: PagamentoDaCasaViewModel

    init(posicaoID: UUID, fonte: any FonteDoPagamento) {
        _viewModel = State(initialValue: PagamentoDaCasaViewModel(posicaoID: posicaoID, fonte: fonte) { UIPasteboard.general.string = $0 })
    }

    var body: some View {
        FolhaDoPagamento(leitor: viewModel.leitor, atualizar: viewModel.carregar, retomar: viewModel.retomar) { pagamento in
            let situacao = TextosDoPagamento.situacao(pagamento, prazoEncerrado: viewModel.segundosDoPix == 0)
            CartaoDaSituacao(selo: situacao.selo, estilo: pagamento.estado.estilo, explicacao: situacao.explicacao)
            if pagamento.outroPagamentoEmAnalise {
                AvisoFrila(verbatim: TextosDoPagamento.outroEmAnalise(pagamento, prazoEncerrado: viewModel.segundosDoPix == 0), tom: .alerta)
                    .accessibilityIdentifier("outro-pagamento-em-analise")
            }
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                LinhaDeValor(rotulo: TextosDoPagamento.diaria, valor: pagamento.diaria)
                LinhaDeValor(rotulo: TextosDoPagamento.taxa, valor: pagamento.taxa)
                LinhaDeValor(rotulo: TextosDoPagamento.total, valor: pagamento.total, destaque: true)
                // Na devolução em parte o valor já está na explicação.
                if pagamento.estado == .devolvido, let devolvido = pagamento.valorDevolvido {
                    LinhaDeValor(rotulo: TextosDoPagamento.valorDevolvido, valor: devolvido, destaque: true)
                }
            }
            if let pix = pagamento.pix { blocoDoPix(pix) }
        }
        .task {
            await viewModel.carregar()
            while !Task.isCancelled {
                await viewModel.passo()
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    private func blocoDoPix(_ pix: PixDoPagamento) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            if viewModel.segundosDoPix > 0 {
                let tempo = Duration.seconds(viewModel.segundosDoPix)
                Text(verbatim: TextosDoPagamento.validade(
                    tempo.formatted(.time(pattern: viewModel.segundosDoPix >= 3600 ? .hourMinuteSecond : .minuteSecond))
                ))
                .font(FrilaTipo.apoio.monospacedDigit())
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityIdentifier("validade-do-pix")
                Text(verbatim: TextosDoPagamento.venceEm(FormatadorFrila().dataEHora(pix.expiraEm)))
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
                if viewModel.copiado {
                    AvisoFrila(verbatim: TextosDoPagamento.pixCopiado, tom: .informativo)
                        .accessibilityIdentifier("pix-copiado")
                }
            } else {
                AvisoFrila(verbatim: TextosDoPagamento.pixNoZero, tom: .alerta)
                    .accessibilityIdentifier("pix-no-zero")
            }
            if viewModel.segundosDoPix > 0 {
                BotaoPrimario(verbatim: TextosDoPagamento.copiarPix) { viewModel.copiarPix() }
                    .accessibilityIdentifier("copiar-pix")
            }
        }
    }
}

/// O pagamento do turno para o profissional: a situação e o valor dele, e nada do que é da Casa.
struct TelaPagamentoDoProfissional: View {
    @State private var leitor: LeitorDoPagamento<PagamentoDoProfissional>

    init(posicaoID: UUID, fonte: any FonteDoPagamento) {
        _leitor = State(initialValue: LeitorDoPagamento(posicaoID: posicaoID, fonte: fonte))
    }

    var body: some View {
        FolhaDoPagamento(leitor: leitor, atualizar: leitor.carregar, retomar: leitor.retomar) { pagamento in
            let situacao = TextosDoPagamento.situacao(pagamento)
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
    let retomar: @MainActor () async -> Void
    @ViewBuilder let conteudo: (Pagamento) -> Conteudo
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var fase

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
            // Quem paga sai para o app do banco: ao voltar, a tela lê de novo.
            .onChange(of: fase) { antes, depois in
                if depois == .active, antes != .active { Task { await retomar() } }
            }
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
        case .gerandoPix, .aguardandoPagamento, .devolucaoEmAndamento: .andamento
        case .pago: .destaque
        case .falha, .emAnalise, .devolucaoNaoConcluida: .contorno
        case .vencido, .devolvido, .devolvidoEmParte: .encerrado
        }
    }
}

private extension EstadoDoPagamentoDoProfissional {
    var estilo: SeloDeStatus.Estilo {
        switch self {
        case .aguardandoCasa, .emAnalise: .contorno
        case .confirmadoRetido, .aCaminho, .devolucaoEmAndamento: .andamento
        case .recebido: .destaque
        case .cancelado: .encerrado
        }
    }
}
