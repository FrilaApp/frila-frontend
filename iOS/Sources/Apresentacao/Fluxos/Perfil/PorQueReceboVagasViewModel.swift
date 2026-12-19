import Foundation
import FrilaDominio
import Observation

/// "Por que recebo vagas" (RF27, cartão #18): os critérios reais de `criteriosDeNotificacao` e o
/// pedido de revisão do despacho por `pedirRevisaoDespacho`. O texto explicativo continua sendo do
/// app; daqui saem só os dados e o protocolo, o do pedido feito agora ou o que os critérios trazem
/// desde a 0.2.62.
@MainActor @Observable
public final class PorQueReceboVagasViewModel {
    public enum Estado: Equatable, Sendable {
        case carregando
        /// Sem função, grade nem equipe, ou sem perfil profissional (`naoEncontrado`).
        case vazio
        case conteudo(CriteriosDeNotificacao)
        case semRede
        case erro
    }

    public private(set) var estado: Estado = .carregando
    public var mostrarFormulario = false
    public var relato = ""
    public private(set) var enviando = false
    public private(set) var protocolo: Protocolo?
    public private(set) var mensagemErro: String?
    public private(set) var contestacaoJaAberta = false
    /// A casa cuja saída está em andamento; enquanto houver uma, nenhum outro "Sair" responde.
    public private(set) var saindoDa: UUID?
    /// Saiu, ou já não estava na equipe: informação, não erro.
    public private(set) var avisoDaEquipe: String?
    public private(set) var erroDaEquipe: String?
    /// As casas de que a pessoa saiu, na ordem: uma leitura que começou antes de uma saída ainda as traz.
    private var saidas: [UUID] = []

    private let carregarCriterios: @Sendable () async throws -> CriteriosDeNotificacao
    private let pedirRevisao: @Sendable (String) async throws -> Protocolo
    private let sairDaCasa: @Sendable (UUID) async throws -> Void

    public init(
        criterios: @escaping @Sendable () async throws -> CriteriosDeNotificacao,
        pedirRevisao: @escaping @Sendable (String) async throws -> Protocolo,
        sairDaEquipe: @escaping @Sendable (UUID) async throws -> Void = { _ in throw ErroDaApi(codigo: .respostaInvalida) }
    ) {
        carregarCriterios = criterios
        self.pedirRevisao = pedirRevisao
        sairDaCasa = sairDaEquipe
    }

    public convenience init(api: any ApiCliente) {
        self.init(
            criterios: { try await api.criteriosDeNotificacao() },
            pedirRevisao: { relato in try await api.pedirRevisaoDespacho(relato: relato) },
            sairDaEquipe: { try await api.sairDaEquipe(estabelecimentoID: $0) }
        )
    }

    public var criterios: CriteriosDeNotificacao? {
        if case let .conteudo(criterios) = estado { criterios } else { nil }
    }

    public var relatoValido: Bool {
        relato.trimmingCharacters(in: .whitespacesAndNewlines).count >= 10
    }

    /// Enviado ou recusado por 409, o app não oferece outro pedido.
    public var podeContestar: Bool {
        protocolo == nil && !contestacaoJaAberta && !enviando
    }

    public func carregar() async {
        estado = .carregando
        // Reaberta a tela, o que foi dito sobre uma saída anterior já passou.
        avisoDaEquipe = nil
        erroDaEquipe = nil
        do {
            try await lerCriterios()
        } catch let erroApi as ErroDaApi {
            switch erroApi.codigo {
            case .semRede: estado = .semRede
            case .naoEncontrado: estado = .vazio
            default: estado = .erro
            }
        } catch {
            estado = .erro
        }
    }

    /// Lê os critérios e tira deles as casas de que a pessoa saiu enquanto a resposta não chegava.
    private func lerCriterios() async throws {
        let saidasAntes = saidas.count
        let lidos = try await carregarCriterios()
        aplicar(Self.sem(Set(saidas.dropFirst(saidasAntes)), lidos))
    }

    private static func sem(_ casas: Set<UUID>, _ criterios: CriteriosDeNotificacao) -> CriteriosDeNotificacao {
        CriteriosDeNotificacao(
            funcoes: criterios.funcoes, disponibilidades: criterios.disponibilidades,
            distanciaMaximaKm: criterios.distanciaMaximaKm,
            equipesDeConfianca: criterios.equipesDeConfianca.filter { !casas.contains($0.estabelecimentoID) },
            notificacoesNoMaximoACadaMin: criterios.notificacoesNoMaximoACadaMin, contestacao: criterios.contestacao
        )
    }

    private func aplicar(_ criterios: CriteriosDeNotificacao) {
        // 0.2.62: a contestação já feita chega com os critérios, e a tela mostra o protocolo em
        // vez de oferecer um pedido que o servidor recusaria com 409. Sem o campo (servidor
        // anterior), nada muda: o protocolo desta sessão e o aviso do 409 continuam valendo.
        if let contestacao = criterios.contestacao { protocolo = contestacao }
        estado = criterios.semCriterios ? .vazio : .conteudo(criterios)
    }

    // MARK: Sair da equipe de confiança

    /// `sair_da_equipe`, depois da confirmação na tela. O prazo do pedido é o da sessão de rede do cliente.
    public func sair(da casa: EquipeDeConfiancaDoProfissional) async {
        guard saindoDa == nil else { return }
        saindoDa = casa.estabelecimentoID
        avisoDaEquipe = nil
        erroDaEquipe = nil
        defer { saindoDa = nil }
        do {
            try await sairDaCasa(casa.estabelecimentoID)
            tirar(casa.estabelecimentoID)
            avisoDaEquipe = TextosPorQueReceboVagas.saiuDaEquipe
        } catch let erro as ErroDaApi where erro.codigo == .campoInvalido && erro.detalhes == "estabelecimento_id" {
            // Já não estava na equipe: a casa sai da tela e os critérios são relidos, sem apagar o que há.
            tirar(casa.estabelecimentoID)
            avisoDaEquipe = TextosPorQueReceboVagas.naoEstaNaEquipe
            try? await lerCriterios()
        } catch {
            erroDaEquipe = Self.mensagemAoSair(error)
        }
    }

    private func tirar(_ estabelecimentoID: UUID) {
        saidas.append(estabelecimentoID)
        if let atual = criterios { aplicar(Self.sem([estabelecimentoID], atual)) }
    }

    static func mensagemAoSair(_ erro: Error) -> String {
        guard let erro = erro as? ErroDaApi else { return TextosPorQueReceboVagas.erroAoSair }
        return switch erro.codigo {
        case .contaSuspensa: TextosPorQueReceboVagas.sairContaSuspensa
        case .semPermissao where erro.detalhes == "conta_suspensa": TextosPorQueReceboVagas.sairContaSuspensa
        case .semPermissao: TextosPorQueReceboVagas.sairSoProfissional
        case .semRede: TextosPorQueReceboVagas.erroSemRede
        default: TextosPorQueReceboVagas.erroAoSair
        }
    }

    public func abrirFormulario() {
        guard podeContestar else { return }
        mostrarFormulario = true
        mensagemErro = nil
    }

    public func cancelarFormulario() {
        mostrarFormulario = false
        mensagemErro = nil
    }

    public func contestar() async {
        let relatoLimpo = relato.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !relatoLimpo.isEmpty else {
            mensagemErro = TextosPorQueReceboVagas.relatoObrigatorio
            return
        }
        guard relatoLimpo.count >= 10 else {
            mensagemErro = TextosPorQueReceboVagas.relatoMinimo
            return
        }
        guard podeContestar else { return }

        enviando = true
        mensagemErro = nil
        defer { enviando = false }
        do {
            protocolo = try await pedirRevisao(relatoLimpo)
            mostrarFormulario = false
        } catch let erroApi as ErroDaApi {
            if erroApi.codigo == .contestacaoJaAberta {
                contestacaoJaAberta = true
                mostrarFormulario = false
            } else {
                mensagemErro = Self.mensagem(para: erroApi)
            }
        } catch {
            mensagemErro = TextosPorQueReceboVagas.erroEnviar
        }
    }

    /// Cada recusa que o contrato lista para `pedir_revisao_despacho`: o campo (422), a conta
    /// suspensa (403 com `conta_suspensa`) e o limite (429). O resto é o erro genérico.
    static func mensagem(para erro: ErroDaApi) -> String {
        switch erro.codigo {
        case .campoObrigatorio: TextosPorQueReceboVagas.relatoObrigatorio
        case .campoInvalido: TextosPorQueReceboVagas.relatoMinimo
        case .contaSuspensa: TextosPorQueReceboVagas.contaSuspensa
        case .semPermissao where erro.detalhes == "conta_suspensa": TextosPorQueReceboVagas.contaSuspensa
        case .limiteExcedido: TextosPorQueReceboVagas.limiteExcedido
        case .semRede: TextosPorQueReceboVagas.erroSemRede
        default: TextosPorQueReceboVagas.erroEnviar
        }
    }

    // MARK: Texto dos critérios

    /// "Sexta-feira: 18:00 às 02:00 (dia seguinte)", no formato de Funções e horários.
    public static func descricao(_ janela: JanelaDeDisponibilidade) -> String {
        let dia = PerfilProfissionalViewModel.nomeDoDia(janela.diaDaSemana)
        let base = String(localized: "\(janela.inicio.contrato) às \(janela.fim.contrato)", bundle: bundleApresentacao)
        guard janela.atravessaMeiaNoite else { return "\(dia): \(base)" }
        let sufixo = String(localized: "(dia seguinte)", bundle: bundleApresentacao)
        return "\(dia): \(base) \(sufixo)"
    }

    /// "Até 15 km do seu ponto base." O parâmetro vem do servidor como número: inteiro sai sem
    /// casas, e uma fração sai com vírgula.
    public static func descricaoDistancia(_ km: Double) -> String {
        let formatador = NumberFormatter()
        formatador.locale = FormatadorFrila.locale
        formatador.numberStyle = .decimal
        formatador.maximumFractionDigits = 1
        let texto = formatador.string(from: NSNumber(value: km)) ?? String(km)
        return TextosPorQueReceboVagas.distancia(texto)
    }
}
