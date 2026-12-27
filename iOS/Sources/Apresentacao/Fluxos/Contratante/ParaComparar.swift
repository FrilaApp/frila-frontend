import FrilaDominio
import SwiftUI

/// O texto do bloco "Para comparar", na ordem da tela. Palavras fixas: não mude sem conferir. Nada daqui recebe o valor
/// digitado, para o texto nunca depender dele.
struct TextoParaComparar: Equatable {
    let titulo: String
    let valores: String
    let paragrafo: String
    /// Só quando o turno passa do limite da tabela.
    let turnoLongo: String?
    let fonte: URL

    /// `nil` quando o horário não forma um turno.
    init?(_ linha: ValorParaComparar, inicio: Date, fim: Date) {
        guard fim > inicio else { return nil }
        titulo = linha.titulo
        let noLocal = Self.reais(linha.noEstabelecimentoCentavos)
        let fora = Self.reais(linha.foraCentavos)
        valores = String(localized: "\(noLocal) no próprio estabelecimento ou \(fora) fora dele, por até \(linha.horasLimite) horas, antes dos descontos.",
                         bundle: bundleApresentacao)
        paragrafo = String(localized: "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. Você e o profissional combinam o valor.",
                           bundle: bundleApresentacao)
        if let duracao = linha.duracaoAlemDoLimite(inicio: inicio, fim: fim) {
            let porExtenso = Self.porExtenso(horas: duracao.horas, minutos: duracao.minutos)
            turnoLongo = String(localized: "Seu turno tem \(porExtenso). A tabela vale para até \(linha.horasLimite).",
                                bundle: bundleApresentacao)
        } else {
            turnoLongo = nil
        }
        fonte = linha.fonte
    }

    static var verAFonte: String { String(localized: "Ver a fonte", bundle: bundleApresentacao) }

    /// "R$ 178", "R$ 178,50", "R$ 1.250": sem centavos quando a conta é redonda. O espaço não quebra a linha.
    static func reais(_ centavos: Int) -> String {
        var inteiros = String(centavos / 100)
        var posicao = inteiros.count - 3
        while posicao > 0 {
            inteiros.insert(".", at: inteiros.index(inteiros.startIndex, offsetBy: posicao))
            posicao -= 3
        }
        let resto = centavos % 100
        return "R$\u{00A0}\(inteiros)" + (resto == 0 ? "" : String(format: ",%02d", resto))
    }

    /// "9 horas", "7 horas e 1 minuto", "12 horas e 15 minutos".
    static func porExtenso(horas: Int, minutos: Int) -> String {
        var partes: [String] = []
        if horas == 1 {
            partes.append(String(localized: "1 hora", bundle: bundleApresentacao))
        } else if horas > 1 {
            partes.append(String(localized: "\(horas) horas", bundle: bundleApresentacao))
        }
        if minutos == 1 {
            partes.append(String(localized: "1 minuto", bundle: bundleApresentacao))
        } else if minutos > 1 {
            partes.append(String(localized: "\(minutos) minutos", bundle: bundleApresentacao))
        }
        return partes.joined(separator: String(localized: " e ", bundle: bundleApresentacao))
    }
}

/// A tabela de uma visita à tela de publicar: uma leitura só, com todas as funções, que não vai para o aparelho nem entra
/// no pedido. Desligada, sem rede ou demorando, fica vazia, sem aviso, e a casa publica do mesmo jeito.
@MainActor @Observable
public final class LeituraParaComparar {
    private(set) var tabela: [ValorParaComparar] = []
    /// Uma leitura terminou, com a tabela ou com uma falha de verdade. A cancelada não conta.
    private var lida = false
    /// Só a leitura mais nova escreve: a cancelada pode terminar depois da que a substituiu.
    private var leituraAtual = 0
    private let ler: @Sendable () async throws -> [ValorParaComparar]
    private let agora: @Sendable () -> Date
    private let prazo: Duration

    init(agora: @escaping @Sendable () -> Date = Date.init, prazo: Duration = .seconds(8),
         ler: @escaping @Sendable () async throws -> [ValorParaComparar]) {
        self.agora = agora
        self.prazo = prazo
        self.ler = ler
    }

    /// Com o recurso `valor_sugerido` desligado, a tabela nem é pedida.
    public convenience init(api: any ApiCliente, agora: @escaping @Sendable () -> Date = Date.init) {
        self.init(agora: agora) {
            guard try await api.configuracaoDoApp().recursos.valorSugerido else { return [] }
            return try await api.valoresParaComparar()
        }
    }

    public func carregar() async {
        guard !lida else { return }
        leituraAtual += 1
        let esta = leituraAtual
        do {
            let linhas = try await PrazoDaAbertura.esperar(prazo, ler)
            guard esta == leituraAtual else { return }
            tabela = linhas
            lida = true
        } catch {
            guard esta == leituraAtual else { return }
            // Sem rede, recusa ou resposta ilegível: a tela fica como sem o recurso. Sair da tela não é isso, e o cliente
            // da API pode entregar o cancelamento como erro dele, então quem responde é a tarefa.
            lida = !Task.isCancelled && !(error is CancellationError)
        }
    }

    /// A linha da função escolhida, se ainda vale.
    func linha(da funcaoID: UUID?) -> ValorParaComparar? {
        guard let funcaoID else { return nil }
        return tabela.first { $0.funcaoID == funcaoID && $0.vale(em: agora()) }
    }
}

/// O bloco embaixo do campo de valor: texto corrido, sem cartão, e só o link responde ao toque. Inteiro ou nada.
struct BlocoParaCompararView: View {
    enum Estilo: Equatable {
        /// "Publicar vaga", com as fontes e cores do Estúdio.
        case estudio(escuro: Bool)
        case escala
    }

    let texto: TextoParaComparar
    let venceEm: Date
    let estilo: Estilo

    @Environment(\.openURL) private var abrir
    /// A tabela pode vencer com a tela aberta.
    @State private var venceu = false

    var body: some View {
        if !venceu {
            VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
                titulo
                corpo(texto.valores)
                corpo(texto.paragrafo)
                if let turnoLongo = texto.turnoLongo { corpo(turnoLongo) }
                Button { abrir(texto.fonte) } label: {
                    Text(verbatim: TextoParaComparar.verAFonte)
                        .frame(minHeight: FrilaMetrica.alvoMinimo, alignment: .leading)
                }
                .buttonStyle(.frilaLink)
                .accessibilityIdentifier("para-comparar-fonte")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("para-comparar")
            .task(id: venceEm) {
                let falta = venceEm.timeIntervalSinceNow
                if falta > 0 { try? await Task.sleep(for: .seconds(falta)) }
                if !Task.isCancelled { venceu = venceEm <= Date() }
            }
        }
    }

    @ViewBuilder private var titulo: some View {
        switch estilo {
        case let .estudio(escuro):
            Text(verbatim: texto.titulo)
                .frilaType(FrilaFormType.fieldLabel, dynamic: true)
                .foregroundStyle(FrilaColor.dynamicTextPrimary(isDark: escuro))
                .fixedSize(horizontal: false, vertical: true)
        case .escala:
            Text(verbatim: texto.titulo)
                .font(FrilaTipo.apoio.weight(.semibold))
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private func corpo(_ frase: String) -> some View {
        switch estilo {
        case let .estudio(escuro):
            Text(verbatim: frase)
                .frilaType(FrilaFormType.detail, dynamic: true)
                .foregroundStyle(FrilaColor.dynamicTextMuted(isDark: escuro))
                .fixedSize(horizontal: false, vertical: true)
        case .escala:
            Text(verbatim: frase)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}
