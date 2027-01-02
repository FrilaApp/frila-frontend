import FrilaDominio
import SwiftUI

/// TELA PROVISÓRIA: falta o desenho final. No detalhe da vaga de chamada direta sem ninguém (D30): o resultado da última
/// ação e as saídas, logo abaixo do estado da vaga.
struct SaidasDaVagaPorChamada: View {
    let viewModel: AcompanharChamadasViewModel
    let api: any ApiCliente
    let verVagaPublicada: (UUID) -> Void

    var body: some View {
        if let erro = viewModel.erro { AvisoFrila(verbatim: erro, tom: .erro) }
        if let sucesso = viewModel.sucessoMensagem { AvisoFrila(verbatim: sucesso, tom: .informativo) }
        // Sem o painel, as saídas ficam fechadas: aqui se diz por quê. Durante a leitura, nada.
        if viewModel.confirmacaoNaoConferida, !viewModel.carregando {
            AvisoFrila(verbatim: TextosChamadaDireta.naoDeuParaConferirQuemAceitou, tom: .alerta)
                .accessibilityIdentifier("chamada-aceita-sem-conferir")
            BotaoSecundario("Tentar novamente") { Task { await viewModel.tentarDeNovo() } }
                .accessibilityIdentifier("conferir-chamada-de-novo")
        }
        BotoesDaVagaPorChamada(viewModel: viewModel, api: api)
        if let novaVagaID = viewModel.vagaPublicadaNovaID {
            BotaoSecundario("Ver vaga aberta") { verVagaPublicada(novaVagaID) }
                .accessibilityIdentifier("ver-vaga-aberta")
        }
    }
}

/// "Publicar para todos" e "Chamar outra pessoa", as duas saídas da vaga direta sem ninguém (RN12, RN35).
struct BotoesDaVagaPorChamada: View {
    let viewModel: AcompanharChamadasViewModel
    let api: (any ApiCliente)?
    @State private var chamandoOutra = false
    @State private var confirmandoPublicacao = false

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            if viewModel.podePublicarParaTodos {
                BotaoPrimario(verbatim: TextosChamadaDireta.publicarParaTodos, carregando: viewModel.acaoEmVoo) {
                    confirmandoPublicacao = true
                }
                .accessibilityIdentifier("publicar-para-todos-chamada")
            }
            if api != nil, viewModel.podeChamarOutraPessoa {
                BotaoSecundario(verbatim: TextosChamadaDireta.chamarOutraPessoa) { chamandoOutra = true }
                    .accessibilityIdentifier("chamar-outra-pessoa")
            }
        }
        // Publicar avisa profissionais de verdade e não tem volta além de cancelar a vaga: um toque só não basta.
        .alert(Text(verbatim: TextosChamadaDireta.confirmarPublicacaoTitulo), isPresented: $confirmandoPublicacao) {
            Button(role: .cancel) {} label: { Text("Voltar", bundle: bundleApresentacao) }
            Button { Task { await viewModel.publicarParaTodos() } } label: { Text(verbatim: TextosChamadaDireta.publicarParaTodos) }
        } message: { Text(verbatim: TextosChamadaDireta.confirmarPublicacaoMensagem) }
        .sheet(isPresented: $chamandoOutra) {
            if let api, let vaga = viewModel.vaga, let estabelecimentoID = viewModel.estabelecimentoID {
                NavigationStack {
                    TelaChamarOutraPessoa(viewModel: ChamarOutraPessoaViewModel(vaga: vaga, estabelecimentoID: estabelecimentoID, api: api)) {
                        chamandoOutra = false
                        Task { await viewModel.chamadaEnviada() }
                    }
                }
                .presentationCornerRadius(FrilaRaio.folha)
            }
        }
    }
}

/// TELA PROVISÓRIA: falta o desenho final. A equipe de confiança da casa, para escolher quem chamar para a mesma vaga.
struct TelaChamarOutraPessoa: View {
    @State private var viewModel: ChamarOutraPessoaViewModel
    @State private var escolhida: PerfilPublico?
    @Environment(\.dismiss) private var fechar
    @Environment(BloqueiosDaSessao.self) private var bloqueios: BloqueiosDaSessao?
    private let aoEnviar: () -> Void

    init(viewModel: ChamarOutraPessoaViewModel, aoEnviar: @escaping () -> Void) {
        _viewModel = State(initialValue: viewModel)
        self.aoEnviar = aoEnviar
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                // O erro vem no topo da folha, à vista, e não abaixo da lista.
                if let erro = viewModel.erro {
                    AvisoFrila(verbatim: erro, tom: .erro)
                        .accessibilityIdentifier("erro-chamar-outra-pessoa")
                }
                conteudo
            }
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.vertical, FrilaEspaco.bloco)
        }
        .background(FrilaCor.fundo)
        .navigationTitle(Text(verbatim: TextosChamadaDireta.chamarOutraPessoa))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button { fechar() } label: { Text(verbatim: TextosBuscaDeProfissionais.fechar) }
            }
        }
        .task { await viewModel.carregar() }
        .onChange(of: viewModel.enviada) { _, enviada in
            if enviada { aoEnviar() }
        }
        .alert(Text(verbatim: TextosChamadaDireta.confirmarChamada(escolhida?.nome ?? "")), isPresented: Binding(
            get: { escolhida != nil }, set: { if !$0 { escolhida = nil } }
        ), presenting: escolhida) { pessoa in
            Button(role: .cancel) { escolhida = nil } label: { Text("Voltar", bundle: bundleApresentacao) }
            Button { Task { await viewModel.chamar(pessoa.id) } } label: { Text(verbatim: TextosChamadaDireta.enviar) }
        }
        .alert(Text(verbatim: TextosChamadaDireta.j7Titulo), isPresented: $viewModel.pedeConfirmacaoDeRecorrencia) {
            Button(role: .cancel) {} label: { Text("Voltar", bundle: bundleApresentacao) }
            Button { Task { await viewModel.confirmarRecorrencia() } } label: { Text(verbatim: TextosChamadaDireta.j7Confirmar) }
        } message: { Text(verbatim: TextosChamadaDireta.j7Mensagem) }
    }

    @ViewBuilder
    private var conteudo: some View {
        switch viewModel.estado {
        case .carregando:
            EstadoCarregando()
        case .erro:
            EstadoErro(verbatim: TextosChamadaDireta.chamarOutraErro) { Task { await viewModel.carregar() } }
        case let .conteudo(equipe):
            let pessoas = equipe.filter { bloqueios?.contem($0) != true }
            if pessoas.isEmpty {
                EstadoVazio(verbatim: TextosChamadaDireta.chamarOutraVazioTitulo, mensagem: TextosChamadaDireta.chamarOutraVazioMensagem)
            } else {
                Text(verbatim: TextosChamadaDireta.chamarOutraExplicacao)
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                ForEach(pessoas) { pessoa in
                    Button { escolhida = pessoa } label: {
                        RotuloDeLinha(pessoa.nome)
                            .padding(.horizontal, FrilaEspaco.bloco)
                    }
                    .buttonStyle(EstiloDeLinhaTocavel())
                    .background(FrilaCor.superficie, in: RoundedRectangle(cornerRadius: FrilaRaio.interno, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: FrilaRaio.interno, style: .continuous).strokeBorder(FrilaCor.divisoria, lineWidth: 1))
                    .disabled(viewModel.enviando)
                    .accessibilityIdentifier("chamar-para-a-vaga-\(pessoa.id)")
                }
            }
        }
    }
}
