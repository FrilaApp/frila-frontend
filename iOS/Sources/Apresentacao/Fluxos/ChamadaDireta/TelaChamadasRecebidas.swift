import FrilaDominio
import SwiftUI

/// "Chamadas recebidas" (CD-RF08). **Tela provisória**, montada com os componentes que já existem, sem desenho do
/// Fabrício: um cartão por chamada, com o selo do estado em cima; o toque abre o detalhe que o aviso já abria.
public struct TelaChamadasRecebidas: View {
    @State private var aberta: ChamadaAberta?
    /// Vem de quem monta a Conta: o modelo dura a sessão, não a abertura da tela.
    private let viewModel: ChamadasRecebidasViewModel
    private let api: any ApiCliente

    public init(viewModel: ChamadasRecebidasViewModel, api: any ApiCliente) {
        self.viewModel = viewModel
        self.api = api
    }

    public var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                conteudo
            }
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.top, FrilaEspaco.bloco)
            .padding(.bottom, FrilaEspaco.grupo)
        }
        .background(FrilaCor.fundo)
        .navigationTitle(Text(verbatim: TextosChamadaDireta.recebidasTitulo))
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await viewModel.carregar() }
        // Roda também na volta do detalhe: é assim que a resposta dada lá aparece aqui.
        .task { await viewModel.carregar() }
        .navigationDestination(item: $aberta) { chamada in
            TelaDetalheChamadaRecebida(viewModel: ChamadaRecebidaViewModel(
                chamadaID: chamada.id, api: api,
                // A pessoa pode ter voltado antes de a resposta terminar: a releitura da volta veio velha.
                aoTerminarDeResponder: { Task { await viewModel.carregar() } }
            ))
        }
        .accessibilityIdentifier("tela-chamadas-recebidas")
    }

    @ViewBuilder
    private var conteudo: some View {
        switch viewModel.estado {
        case .carregando:
            EstadoCarregando()
        case .vazio:
            EstadoVazio(verbatim: TextosChamadaDireta.recebidasVazioTitulo, mensagem: TextosChamadaDireta.recebidasVazioMensagem)
                .accessibilityIdentifier("chamadas-recebidas-vazio")
        case .semRede:
            EstadoErro(verbatim: TextosChamadaDireta.recebidasSemRede) { Task { await viewModel.carregar() } }
                .accessibilityIdentifier("chamadas-recebidas-sem-rede")
        case .erro:
            EstadoErro(verbatim: TextosChamadaDireta.recebidasErro) { Task { await viewModel.carregar() } }
                .accessibilityIdentifier("chamadas-recebidas-erro")
        case .desligado:
            AvisoFrila(verbatim: TextosChamadaDireta.desligado, tom: .informativo)
                .accessibilityIdentifier("chamadas-recebidas-desligado")
        case .contaSuspensa:
            AvisoFrila(verbatim: TextosChamadaDireta.recebidasContaSuspensa, tom: .informativo)
                .accessibilityIdentifier("chamadas-recebidas-conta-suspensa")
        case .conteudo:
            if viewModel.desatualizada {
                AvisoFrila(verbatim: TextosChamadaDireta.recebidasDesatualizada, tom: .alerta)
                    .accessibilityIdentifier("chamadas-recebidas-desatualizada")
            }
            ForEach(viewModel.chamadas) { chamada in
                Button { aberta = ChamadaAberta(id: chamada.id) } label: {
                    CartaoDaChamadaRecebida(chamada: chamada, estado: viewModel.estadoExibido(chamada))
                }
                .buttonStyle(EstiloDoCartaoDeVagaDoFeed())
                .accessibilityIdentifier("chamada-recebida-\(chamada.id.uuidString)")
            }
            rodapeDaLista
        }
    }

    @ViewBuilder
    private var rodapeDaLista: some View {
        if viewModel.falhouAoCarregarMais {
            AvisoFrila(verbatim: TextosChamadaDireta.recebidasErroAoCarregarMais, tom: .erro)
        }
        if viewModel.temMais {
            BotaoSecundario(verbatim: TextosChamadaDireta.recebidasCarregarMais) {
                Task { await viewModel.carregarMais() }
            }
            .disabled(viewModel.lendo)
            .accessibilityIdentifier("chamadas-recebidas-carregar-mais")
        }
    }
}

private struct ChamadaAberta: Identifiable, Hashable {
    let id: UUID
}

private struct CartaoDaChamadaRecebida: View {
    @Environment(\.cartaoDeVagaPressionado) private var pressionado
    let chamada: ChamadaResumo
    let estado: EstadoChamada

    var body: some View {
        let forma = RoundedRectangle(cornerRadius: FrilaRaio.cartao, style: .continuous)
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            SeloDeStatus(verbatim: rotulo, estilo: estiloDoSelo, icone: estado == .aceita ? "checkmark" : nil)
            Text(verbatim: chamada.outraParte.nome)
                .font(FrilaTipo.nome)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
            FrilaLinhaDeDado(icone: "briefcase") { Text(verbatim: chamada.funcao.nome) }
            FrilaLinhaDeDado(icone: "clock") {
                Text(verbatim: FormatoDeHorarioDoTurno().comDia(inicio: chamada.inicioEm, fim: chamada.fimEm))
            }
            Text(verbatim: FormatadorFrila().dinheiro(Dinheiro(centavos: chamada.valorCentavos)))
                .font(FrilaTipo.valorEmDestaque)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(FrilaEspaco.bloco)
        .background(pressionado ? FrilaCor.superficiePressionada : FrilaCor.superficie, in: forma)
        .overlay(forma.strokeBorder(FrilaCor.divisoria, lineWidth: 1))
        .contentShape(forma)
        .accessibilityElement(children: .combine)
    }

    private var rotulo: String {
        switch estado {
        case .aberta: TextosChamadaDireta.statusAberta
        case .aceita: TextosChamadaDireta.statusAceita
        case .recusada: TextosChamadaDireta.statusRecusada
        case .expirada: TextosChamadaDireta.statusExpirada
        case .cancelada: TextosChamadaDireta.statusCancelada
        case .encerrada: TextosChamadaDireta.statusEncerrada
        }
    }

    /// O mesmo selo da lista da casa: aguardando em contorno, aceita em destaque, o que terminou em tinta suave.
    private var estiloDoSelo: SeloDeStatus.Estilo {
        switch estado {
        case .aberta: .contorno
        case .aceita: .destaque
        case .recusada, .cancelada, .expirada, .encerrada: .encerrado
        }
    }
}
