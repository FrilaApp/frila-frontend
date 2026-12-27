import FrilaDominio
import SwiftUI

/// Tela "Pessoas e locais bloqueados" (decisão A8 da PO, RF26, contrato v0.2.51).
/// Lista quem o usuário bloqueou e permite desfazer o bloqueio com confirmação.
/// Desenho do sistema do Fabrício (extrapolado: a tela não está no protótipo): tela de leitura, sem laranja; a lista
/// num grupo de linhas e "Desbloquear" em link, porque desfazer o bloqueio leva a uma confirmação nativa.
public struct TelaBloqueios: View {
    @State private var viewModel: BloqueiosViewModel
    /// O profissional confirma numa folha do app; a casa segue no alerta de antes.
    @State private var estabelecimentoADesbloquear: ItemBloqueio?
    @State private var itemADesbloquear: ItemBloqueio?
    @State private var lendoTurnos = false
    @State private var avisoDeTurnos: LeituraDosTurnosDePe?
    @State private var itemABloquearDeNovo: ItemBloqueio?
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento

    private static let idDoRecado = "recado-desbloqueio"
    private static let idDaFalha = "erro-bloqueios"

    public init(viewModel: BloqueiosViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    public init(api: any ApiCliente, bloqueiosDaSessao: BloqueiosDaSessao? = nil) {
        self.init(viewModel: BloqueiosViewModel(api: api, bloqueiosDaSessao: bloqueiosDaSessao))
    }

    public var body: some View {
        ScrollViewReader { rolagem in
            conteudoRolavel
                // O recado e a falha nascem acima da lista: quem desbloqueou no fim dela, ou com letra grande, não os veria.
                .onChange(of: viewModel.desbloqueado?.id) { _, id in
                    if id != nil { mostrar(Self.idDoRecado, rolagem) }
                }
                .onChange(of: viewModel.mensagemErro) { _, erro in
                    if erro != nil { mostrar(Self.idDaFalha, rolagem) }
                }
        }
    }

    private func mostrar(_ id: String, _ rolagem: ScrollViewProxy) {
        Task { @MainActor in
            await Task.yield()
            withAnimation(FrilaMovimento.animacao(.default, reduzir: reduzirMovimento)) {
                rolagem.scrollTo(id, anchor: .top)
            }
        }
    }

    private var conteudoRolavel: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                // Na lista do profissional: um estabelecimento que ele não bloqueou pode estar ali (T13).
                if viewModel.itens.contains(where: { $0.alvo.tipo == .estabelecimento }) {
                    paragrafo(TextosBloqueios.avisoDaListaComEstabelecimento, id: "bloqueios-alcance")
                }

                if let item = viewModel.desbloqueado {
                    recado(item)
                        .id(Self.idDoRecado)
                }

                if let aviso = viewModel.aviso {
                    AvisoFrila(verbatim: aviso, tom: .alerta)
                        .accessibilityIdentifier("aviso-bloqueios")
                }
                if let erro = viewModel.mensagemErro {
                    AvisoFrila(verbatim: erro, tom: .erro)
                        .accessibilityIdentifier(Self.idDaFalha)
                        .id(Self.idDaFalha)
                }

                conteudo
            }
            .padding(.horizontal, FrilaEspaco.grupo)
            .padding(.vertical, FrilaEspaco.bloco)
            .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(FrilaCor.fundo)
        .navigationTitle(Text(verbatim: TextosBloqueios.titulo))
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task { await viewModel.carregar() }
        .refreshable { await viewModel.carregar() }
        .accessibilityIdentifier("tela-bloqueios")
        .alert(
            Text(verbatim: TextosBloqueios.confirmarDesbloqueio),
            isPresented: Binding(get: { itemADesbloquear != nil }, set: { if !$0 { itemADesbloquear = nil } }),
            presenting: itemADesbloquear
        ) { item in
            Button(role: .cancel) { itemADesbloquear = nil } label: {
                Text(verbatim: TextosBloqueios.cancelar)
            }
            Button {
                Task { await viewModel.desbloquear(item) }
            } label: {
                Text(verbatim: TextosBloqueios.desbloquear)
            }
            .accessibilityIdentifier("confirmar-desbloqueio")
        } message: { item in
            Text(verbatim: TextosBloqueios.efeitoDesbloqueio(item.nome))
        }
        .sheet(item: $estabelecimentoADesbloquear) { item in
            FolhaDeDesbloqueio(nome: item.nome, manter: { estabelecimentoADesbloquear = nil }) {
                estabelecimentoADesbloquear = nil
                Task { await viewModel.desbloquear(item) }
            }
        }
    }

    private func paragrafo(_ texto: String, id: String) -> some View {
        Text(verbatim: texto)
            .font(FrilaTipo.apoio)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier(id)
    }

    /// Depois de desbloquear um estabelecimento. Não some sozinho: é a hora de perceber o engano.
    private func recado(_ item: ItemBloqueio) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            AvisoFrila(verbatim: TextosBloqueios.foiDesbloqueado(item.nome), tom: .informativo)
                .accessibilityIdentifier(Self.idDoRecado)
            BotaoSecundario(verbatim: TextosBloqueios.bloquearDeNovo(item.nome)) {
                pedirBloqueioDeNovo(item)
            }
            .disabled(viewModel.bloqueandoDeNovo || lendoTurnos)
            .accessibilityIdentifier("bloquear-de-novo")
            if lendoTurnos { ProgressView() }
        }
        // A mesma confirmação do bloqueio feito pela vaga ou pelo perfil.
        .alert(TextosDaSeguranca.confirmarBloqueio, isPresented: Binding(get: { itemABloquearDeNovo != nil }, set: { if !$0 { itemABloquearDeNovo = nil } }), presenting: itemABloquearDeNovo) { item in
            Button(TextosDaSeguranca.cancelar, role: .cancel) { itemABloquearDeNovo = nil }
            Button(TextosDaSeguranca.bloquear, role: .destructive) { Task { await viewModel.bloquearDeNovo(item) } }
                .accessibilityIdentifier("confirmar-bloqueio-de-novo")
        } message: { item in
            Text(verbatim: TextosDaSeguranca.efeitoDoBloqueio(de: item.alvo.tipo))
        }
        .sheet(item: $avisoDeTurnos) { leitura in
            FolhaDeBloqueio(
                alvo: item.alvo.tipo, leitura: leitura, api: viewModel.api,
                identificadorConfirmar: "confirmar-bloqueio-de-novo",
                voltar: { avisoDeTurnos = nil }
            ) {
                avisoDeTurnos = nil
                Task { await viewModel.bloquearDeNovo(item, comAFrase: leitura.mostraRegra) }
            }
        }
    }

    /// Com o aviso ligado, bloquear de novo confere os turnos de pé, como o primeiro bloqueio.
    private func pedirBloqueioDeNovo(_ item: ItemBloqueio) {
        Task {
            await viewModel.lerRecursos()
            let comRegra = viewModel.mostraRegraDoBloqueio
            guard AvisoDeTurnosNoBloqueio.ligado || comRegra else {
                itemABloquearDeNovo = item
                return
            }
            lendoTurnos = true
            var aviso = await LeituraDosTurnosDePe.antesDeBloquear(alvo: item.alvo, api: viewModel.api)
            lendoTurnos = false
            if comRegra {
                aviso = aviso ?? LeituraDosTurnosDePe(turnos: [], completa: true)
                aviso?.mostraRegra = true
            }
            if let aviso { avisoDeTurnos = aviso } else { itemABloquearDeNovo = item }
        }
    }

    @ViewBuilder
    private var conteudo: some View {
        switch viewModel.estado {
        case .carregando:
            EstadoCarregando()
        case .vazio:
            EstadoVazio(verbatim: TextosBloqueios.vazioTitulo, mensagem: TextosBloqueios.vazioMensagem)
                .accessibilityIdentifier("bloqueios-vazio")
        case let .erro(mensagem):
            EstadoErro(verbatim: mensagem) { Task { await viewModel.carregar() } }
                .accessibilityIdentifier("bloqueios-erro")
        case let .offline(itens):
            lista(itens)
        case let .conteudo(itens):
            lista(itens)
        }
    }

    private func lista(_ itens: [ItemBloqueio]) -> some View {
        FrilaGrupoDeLinhas(linhasComIcone: false) {
            ForEach(itens) { item in
                linha(item)
            }
        }
    }

    private func linha(_ item: ItemBloqueio) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
            Text(verbatim: item.nome)
                .font(FrilaTipo.nome)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)

            Text(verbatim: item.alvo.tipo == .estabelecimento ? TextosBloqueios.tipoEstabelecimento : TextosBloqueios.tipoProfissional)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)

            // Link: abre a confirmação nativa que explica o que volta a acontecer. Enquanto um desbloqueio roda, os
            // outros ficam desligados, sem indicador girando.
            Button {
                if item.alvo.tipo == .estabelecimento {
                    estabelecimentoADesbloquear = item
                } else {
                    itemADesbloquear = item
                }
            } label: { Text(verbatim: TextosBloqueios.desbloquear) }
                .buttonStyle(.frilaLink)
                .disabled(viewModel.desbloqueandoID != nil)
                .accessibilityLabel(Text(verbatim: "\(TextosBloqueios.desbloquear) \(item.nome)"))
                .accessibilityIdentifier("desbloquear-\(item.id)")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, FrilaMedidaDeLinha.margem)
        .padding(.vertical, FrilaEspaco.item)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("item-bloqueio-\(item.id)")
    }
}
