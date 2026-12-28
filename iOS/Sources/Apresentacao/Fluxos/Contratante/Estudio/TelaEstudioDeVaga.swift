import FrilaDominio
import SwiftUI

/// O "Publicar vaga" do contratante: o Estúdio de Criação do FrilaLowPhase com a publicação do app.
/// Carrega as funções do servidor, restaura publicação pendente e abre o `FrilaJobCreationStudioView`
/// com os ganchos do app (avisos, modo da vaga, campos travados, rótulos do fechar e do publicar).
///
/// `aoCancelar` nulo é o primeiro acesso (logo depois do cadastro da casa): não há para onde voltar, o X
/// e o botão de perfil na toolbar não aparecem e a barra de abas fica visível (LOG-007).
struct TelaEstudioDeVaga: View {
    @State private var formulario: FormularioEstudioDeVaga
    @State private var catalogoPronto = false
    /// A tabela do "Para comparar": fora do formulário de propósito, para nunca ir junto ao publicar.
    @State private var paraComparar: LeituraParaComparar
    @Environment(\.colorScheme) private var colorScheme
    @Environment(PermissaoDePushModelo.self) private var permissaoDePush: PermissaoDePushModelo?
    private let api: any ApiCliente
    private let sair: () -> Void
    private let aoPublicar: () -> Void
    private let aoCancelar: (() -> Void)?

    init(
        api: any ApiCliente, fila: any FilaDeAcoes, estabelecimento: Estabelecimento,
        rascunhoDaBusca: RascunhoDeVagaDaBusca? = nil,
        sair: @escaping () -> Void = {}, aoPublicar: @escaping () -> Void, aoCancelar: (() -> Void)? = nil
    ) {
        let vaga = PublicarVagaViewModel(api: api, fila: fila, estabelecimento: estabelecimento)
        // "Publicar para todos" da busca vazia: abre com o serviço e o horário buscados; sem rascunho, igual a antes.
        vaga.preencher(com: rascunhoDaBusca)
        _formulario = State(initialValue: FormularioEstudioDeVaga(vaga: vaga))
        _paraComparar = State(initialValue: LeituraParaComparar(api: api))
        self.api = api
        self.sair = sair
        self.aoPublicar = aoPublicar
        self.aoCancelar = aoCancelar
    }

    private var isDark: Bool { colorScheme == .dark }

    var body: some View {
        Group {
            if catalogoPronto {
                estudio
            } else if let erro = formulario.vaga.mensagemErro {
                EstadoErro(verbatim: erro) { Task { await carregar() } }
            } else {
                ProgressView()
            }
        }
        .toolbar(aoCancelar != nil ? .hidden : .visible, for: .tabBar)
        .task { await carregar() }
        // Em paralelo: a tela não espera pela tabela.
        .task { await paraComparar.carregar() }
        // A fila avisa quando uma publicação guardada foi recusada pelo servidor.
        .onReceive(NotificationCenter.default.publisher(for: .filaDeAcoesAtualizada)) { _ in
            Task { await formulario.vaga.carregarRecusaDaFila() }
        }
    }

    private var estudio: some View {
        let vaga = formulario.vaga
        return FrilaJobCreationStudioView(
            isDark: isDark,
            initialDraft: formulario.rascunhoInicial,
            onPublish: { _ in
                // A vaga publicada é o momento de explicar a notificação a quem contrata (#8).
                Task { await permissaoDePush?.oferecerAposPublicar() }
                aoPublicar()
            },
            onDismiss: { aoCancelar?() },
            publicar: { await formulario.publicar($0) },
            hooks: FrilaStudioHostHooks(
                banner: {
                    let avisos = AvisosDoEstudio(vaga: vaga, isDark: isDark)
                    return avisos.temConteudo ? AnyView(avisos) : nil
                },
                sectionFooter: { secao in complementoDaEtapa(secao, vaga: vaga) },
                fieldsLocked: { vaga.camposBloqueados },
                publishLabel: { vaga.publicacaoPendente != nil ? TextosPublicarVaga.tentarNovamente : nil },
                closeLabel: { vaga.textoAoFechar },
                showsClose: aoCancelar != nil,
                trailingToolbar: nil,
                onDraftChange: { formulario.sincronizar($0) },
                apoioDoValor: { rascunho in
                    // O horário é o que a tela vai publicar; a função, a escolhida no catálogo.
                    guard let linha = paraComparar.linha(da: vaga.funcaoID), let periodo = formulario.periodo(de: rascunho),
                          let texto = TextoParaComparar(linha, inicio: periodo.inicio, fim: periodo.fim) else { return nil }
                    return AnyView(BlocoParaCompararView(texto: texto, venceEm: linha.venceEm, estilo: .estudio(escuro: isDark))
                        .id(linha.funcaoID))
                },
                casaComCNPJ: FrilaOpportunityDetailView.temCNPJ(documento: vaga.estabelecimento?.documento)
            )
        )
    }

    /// O que o app acrescenta ao fim de cada etapa: o modo da vaga no Turno e "Mais opções" no Valor.
    private func complementoDaEtapa(_ secao: FrilaJobFormSection, vaga: PublicarVagaViewModel) -> AnyView? {
        switch secao {
        case .vaga: nil
        case .turno: AnyView(ModoDaVagaDoEstudio(vaga: vaga, isDark: isDark))
        case .valor: AnyView(MaisOpcoesDoEstudio(vaga: vaga, isDark: isDark))
        }
    }

    private func carregar() async {
        await formulario.vaga.restaurarPublicacaoPendente()
        await formulario.vaga.carregarFuncoes()
        guard !formulario.vaga.funcoes.isEmpty else { return }
        formulario.usarFuncoesNoCatalogo()
        catalogoPronto = true
    }
}
