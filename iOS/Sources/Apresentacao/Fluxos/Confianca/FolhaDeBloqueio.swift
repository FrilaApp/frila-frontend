import FrilaDominio
import SwiftUI

/// Como a tela em que o bloqueio começou cancela os turnos que ela conhece: ela sabe do cancelamento que está na fila
/// e da chegada guardada no aparelho, e se atualiza com o desfecho.
struct CancelamentoDaTela {
    /// `nil`: o turno não é desta tela.
    let pode: @MainActor (Turno) -> Bool?
    let folha: @MainActor (Turno) -> CancelamentoViewModel?
    var registro: EnviosDosTurnos? = nil

    /// A tela do turno do profissional.
    @MainActor static func doProfissional(_ tela: MeuTurnoViewModel) -> CancelamentoDaTela {
        CancelamentoDaTela(
            pode: { $0.id == tela.turno.id ? tela.podeCancelar : nil },
            folha: { _ in tela.criarCancelamentoViewModel() },
            registro: tela.envios
        )
    }

    /// A tela do turno da casa: ela conhece os turnos do painel.
    @MainActor static func daCasa(_ tela: AcompanhamentoViewModel) -> CancelamentoDaTela {
        CancelamentoDaTela(
            pode: { tela.turno(turnoID: $0.id).map(tela.podeCancelar) },
            folha: { tela.turno(turnoID: $0.id).flatMap(tela.criarCancelamento(de:)) }
        )
    }
}

extension TurnoDePe {
    /// A condição do botão de cancelar na folha do bloqueio, e da frase que manda tocar nele.
    @MainActor func temBotaoDeCancelar(pelaTela: CancelamentoDaTela?, agora: Date) -> Bool {
        daParaCancelar(agora: agora) && pelaTela?.pode(turno) != false
    }
}

/// A confirmação do bloqueio quando há turno confirmado com o alvo (ou não deu para conferir): o que o bloqueio faz, que
/// o turno continua de pé e o botão de cancelar ali mesmo, que abre a folha de cancelamento de sempre. Folha do app, e
/// não alerta do sistema: o texto rola em qualquer tamanho de letra. Arrastar para fechar não bloqueia.
struct FolhaDeBloqueio: View {
    let alvo: TipoPerfilPublico
    let leitura: LeituraDosTurnosDePe
    let api: any ApiCliente
    var identificadorConfirmar = "confirmar-bloqueio"
    var cancelamentoDaTela: CancelamentoDaTela? = nil
    let voltar: () -> Void
    let bloquear: () -> Void
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @State private var cancelamento: CancelamentoViewModel?
    @State private var cancelados: Set<UUID> = []
    /// O `sheet(item:)` zera `cancelamento` antes do `onDismiss`: o desfecho se lê daqui.
    @State private var aberto: (turnoID: UUID, folha: CancelamentoViewModel)?

    /// Quantos turnos o aviso mostra um a um; os demais viram uma contagem.
    private static let turnosNoAviso = 3

    private var dePe: [TurnoDePe] { leitura.turnos.filter { !cancelados.contains($0.id) } }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                Text(verbatim: TextosDaSeguranca.confirmarBloqueio)
                    .font(FrilaTipo.tituloDaTela)
                    .foregroundStyle(FrilaCor.texto)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                paragrafo(TextosDaSeguranca.efeitoNaFolha(de: alvo))
                    .accessibilityIdentifier("efeito-bloqueio")
                avisoDosTurnos
                if tamanhoDoTexto.isAccessibilitySize {
                    VStack(spacing: FrilaEspaco.item) { botoes }
                }
            }
            .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, FrilaEspaco.grupo)
            // Folga para a alça da folha.
            .padding(.top, FrilaEspaco.grupo + FrilaEspaco.bloco)
            .padding(.bottom, FrilaEspaco.grupo)
        }
        .background(FrilaCor.fundo.ignoresSafeArea())
        .modifier(RodapeAncoradoForaDeAX { botoes })
        .presentationCornerRadius(FrilaRaio.folha)
        .presentationDragIndicator(.visible)
        .frilaRegistrarAberturaDeLinkUITest()
        .sheet(item: $cancelamento, onDismiss: conferirCancelamento) { folha in
            FolhaDeCancelamento(viewModel: folha) { cancelamento = nil }
        }
    }

    @ViewBuilder private var avisoDosTurnos: some View {
        let agora = Date()
        let avisados = Array(dePe.prefix(Self.turnosNoAviso))
        ForEach(avisados) { marcado in
            let aindaNaoComecou = marcado.daParaCancelar(agora: agora)
            VStack(alignment: .leading, spacing: FrilaEspaco.minimo) {
                paragrafo(TextosDoAvisoDeTurno.turno(
                    marcado, alvo: alvo, periodo: FormatoDeHorarioDoTurno().comDia(inicio: marcado.turno.vaga.periodo.inicio, fim: marcado.turno.vaga.periodo.fim),
                    daParaCancelar: aindaNaoComecou
                ))
                .accessibilityIdentifier("turno-no-bloqueio-\(marcado.id)")
                if marcado.temBotaoDeCancelar(pelaTela: cancelamentoDaTela, agora: agora) {
                    BotaoDeCancelamento(titulo: alvo == .estabelecimento ? TextosDoCancelamento.tituloTurno : TextosDoCancelamento.tituloPosicao) {
                        abrirCancelamento(de: marcado.turno)
                    }
                    .accessibilityIdentifier("cancelar-turno-no-bloqueio-\(marcado.id)")
                }
            }
        }
        if !leitura.completa {
            paragrafo(TextosDoAvisoDeTurno.talvezHajaTurno(alvo))
                .accessibilityIdentifier("talvez-haja-turno")
        }
        if dePe.count > avisados.count {
            paragrafo(TextosDoAvisoDeTurno.maisTurnos(dePe.count - avisados.count))
                .accessibilityIdentifier("mais-turnos-no-bloqueio")
        }
        if avisados.contains(where: { $0.temBotaoDeCancelar(pelaTela: cancelamentoDaTela, agora: agora) }) {
            paragrafo(TextosDoAvisoDeTurno.comoCancelar(alvo))
                .accessibilityIdentifier("como-cancelar")
        }
    }

    private func paragrafo(_ texto: String) -> some View {
        // Na letra de acessibilidade o e-mail não cabe numa linha, e o sistema o partia com um hífen que não existe
        // no endereço: a quebra passa a ser depois do "@". Quem ouve recebe o texto como ele é.
        Text(verbatim: tamanhoDoTexto.isAccessibilitySize ? texto.replacingOccurrences(of: "@", with: "@\u{200B}") : texto)
            .accessibilityLabel(Text(verbatim: texto))
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private var botoes: some View {
        regraDoBloqueio
        // Bloquear é o principal: quem chegou aqui tocou em Bloquear, talvez por medo, e a tela não empurra para
        // desistir. Na folha de desbloquear é o contrário, e manter o bloqueio é o principal.
        BotaoPrimario(verbatim: TextosDaSeguranca.bloquear, acao: bloquear)
            .accessibilityIdentifier(identificadorConfirmar)
        // "Voltar", e não "Cancelar": na mesma folha há o botão de cancelar o turno.
        BotaoSecundario(verbatim: TextosDoCancelamento.voltar, acao: voltar)
            .accessibilityIdentifier("nao-bloquear")
    }

    /// Texto do contrato, palavra por palavra, acima do botão. "Termos de Uso" abre o texto.
    private var regraDoBloqueio: some View {
        // "Termos de Uso" vai sublinhado: é um aceite, e a pessoa precisa perceber que dá para ler.
        Text(AttributedString(localized: "O bloqueio não cancela turno já confirmado. Ele pode alcançar outros estabelecimentos com pessoas em comum e, no bloqueio feito por um estabelecimento, outra pessoa da equipe também pode desfazer. Ao bloquear, você aceita esta regra dos [Termos de Uso](https://frilabr.com/termos) (seção 8).", bundle: bundleApresentacao).comLinksSublinhados)
            .font(FrilaTipo.apoio)
            .foregroundStyle(FrilaCor.texto)
            .tint(FrilaCor.texto)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("regra-do-bloqueio")
    }

    private func abrirCancelamento(de turno: Turno) {
        let daTela = cancelamentoDaTela?.pode(turno) != nil
        guard let folha = daTela ? cancelamentoDaTela?.folha(turno) : folhaDeOutraTela(turno) else { return }
        aberto = (turno.id, folha)
        cancelamento = folha
    }

    /// O turno de outra tela: o pedido em andamento ou com falha é o mesmo, e o novo entra no registro.
    private func folhaDeOutraTela(_ turno: Turno) -> CancelamentoViewModel {
        cancelamentoDaTela?.registro?.cancelamento(turnoID: turno.id) { folhaDe(turno) } ?? folhaDe(turno)
    }

    private func folhaDe(_ turno: Turno) -> CancelamentoViewModel {
        CancelamentoViewModel(
            lado: alvo == .estabelecimento ? .profissional : .contratante,
            posicaoID: turno.posicaoID, turnoID: turno.id, periodo: turno.vaga.periodo, api: api,
            origem: turno.vaga.origem
        )
    }

    /// O turno cancelado sai do aviso ao fechar a folha de cancelamento.
    private func conferirCancelamento() {
        if let aberto, case .concluido = aberto.folha.estado { cancelados.insert(aberto.turnoID) }
        aberto = nil
    }
}

private extension AttributedString {
    var comLinksSublinhados: AttributedString {
        var texto = self
        for trecho in texto.runs where trecho.link != nil { texto[trecho.range].underlineStyle = .single }
        return texto
    }
}
