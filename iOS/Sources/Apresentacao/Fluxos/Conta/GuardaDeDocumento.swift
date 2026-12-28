import FrilaDominio
import SwiftUI

/// Mantém o fluxo montado por baixo, inclusive a sincronização offline que pertence à raiz do app.
public struct GuardaDeDocumento: ViewModifier {
    @State private var modelo: DocumentoPendenteViewModel
    @Environment(\.scenePhase) private var fase
    private let api: any ApiCliente
    private let repositorio: any TurnoRepositorio
    private let fila: (any FilaDeAcoes)?
    private let habilitada: Bool
    private let presencaVisivel: Bool
    private let contaID: UUID?
    private let sair: () -> Void
    private let abrirTurnos: () -> Void
    @State private var ultimaConta: UUID?

    public init(api: any ApiCliente, repositorio: any TurnoRepositorio, fila: (any FilaDeAcoes)?, habilitada: Bool,
                contaID: UUID?, presencaVisivel: Bool, sair: @escaping () -> Void, abrirTurnos: @escaping () -> Void) {
        self.api = api
        self.repositorio = repositorio
        self.fila = fila
        self.habilitada = habilitada
        self.contaID = contaID
        self.presencaVisivel = presencaVisivel
        self.sair = sair
        self.abrirTurnos = abrirTurnos
        _modelo = State(initialValue: DocumentoPendenteViewModel(api: api))
    }

    public func body(content: Content) -> some View {
        ZStack {
            content.accessibilityHidden(habilitada && (cobrarDocumento || modelo.suspensao != nil))
            if habilitada {
                if let situacao = modelo.suspensao {
                    let versao = modelo.versaoDaConta
                    TelaContaSuspensa(viewModel: ContaSuspensaViewModel(
                        situacao: situacao, api: api, contaAindaVale: { modelo.versaoDaConta == versao },
                        rascunho: SessaoDaConta.compartilhada.rascunho,
                        aoReativar: { modelo.reiniciar() }, sair: sair), api: api)
                        // Outra conta é outra tela: o que uma pessoa escreveu não passa para a seguinte. A situação fica
                        // de fora de propósito: ela volta sem o motivo a cada retomada do app.
                        .id(contaID)
                } else if cobrarDocumento {
                    TelaDocumentoPendente(modelo: modelo, api: api, sair: sair, abrirTurnos: abrirTurnos)
                }
            }
        }
        .task(id: Ciclo(contaID: contaID, habilitada: habilitada, ativa: fase == .active)) {
            if ultimaConta != contaID || !habilitada {
                modelo.reiniciar()
                ultimaConta = contaID
            }
            guard habilitada, fase == .active else { return }
            await modelo.acompanhar(repositorio: repositorio, fila: fila, aoLiberarPresenca: { abrirTurnos() })
        }
    }

    private var cobrarDocumento: Bool {
        modelo.ativo && modelo.conta?.faltaDocumento == true && (!modelo.presencaLiberada || !presencaVisivel)
    }

    private struct Ciclo: Equatable {
        let contaID: UUID?
        let habilitada: Bool
        let ativa: Bool
    }
}

private struct TelaDocumentoPendente: View {
    @Bindable var modelo: DocumentoPendenteViewModel
    let api: any ApiCliente
    let sair: () -> Void
    let abrirTurnos: () -> Void

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    Text("Informe seu documento", bundle: bundleApresentacao)
                        .font(FrilaTipo.tituloDaTela)
                        .accessibilityAddTraits(.isHeader)
                    Text(verbatim: modelo.textoDeApoio)
                        .font(FrilaTipo.corpo)
                    TextField(String(localized: "CPF/CNPJ", bundle: bundleApresentacao), text: $modelo.documento)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .keyboardType(.asciiCapable)
                        .font(FrilaTipo.corpo)
                        .frame(minHeight: FrilaMetrica.alturaDoCampo)
                        .accessibilityIdentifier("documento-pendente-campo")
                    if let erro = modelo.erro { AvisoFrila(verbatim: erro, tom: .erro) }
                    BotaoPrimario("Salvar documento") { Task { await modelo.salvar() } }
                        .disabled(modelo.salvando || modelo.documento.isEmpty)
                    if modelo.presencaLiberada {
                        BotaoSecundario("Meus turnos", acao: abrirTurnos)
                    }
                    NavigationLink {
                        TelaExclusaoDeConta(viewModel: ExclusaoDeContaViewModel(api: api, aoConcluir: sair))
                    } label: { Text("Excluir conta", bundle: bundleApresentacao) }
                        .frame(minHeight: FrilaMetrica.alturaDoCampo)
                    Button(action: sair) { Text("Sair da conta", bundle: bundleApresentacao) }
                        .frame(minHeight: FrilaMetrica.alturaDoCampo)
                }
                .foregroundStyle(FrilaCor.texto)
                .padding(FrilaEspaco.grupo)
                .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
                .frame(maxWidth: .infinity)
            }
            .background(FrilaCor.fundo.ignoresSafeArea())
            .accessibilityIdentifier("tela-documento-pendente")
        }
    }
}
