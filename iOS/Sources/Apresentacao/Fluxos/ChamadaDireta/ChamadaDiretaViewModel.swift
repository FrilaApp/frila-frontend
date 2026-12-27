import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class ChamadaDiretaViewModel {
    /// Mudar o início leva o término junto, com a mesma duração dentro de 2 a 16 h (V10).
    public var inicio: Date {
        didSet {
            let duracao = min(max(fim.timeIntervalSince(oldValue), Self.duracaoMinima), Self.duracaoMaxima)
            fim = inicio.addingTimeInterval(duracao)
        }
    }
    public var fim: Date
    public var funcaoID: UUID?
    public var valorCentavos = 0 {
        didSet { if valorCentavos != oldValue { totalConfirmado = false } }
    }
    /// O valor como a pessoa digita, em reais ("180" ou "180,50"). Antes o campo pedia centavos e
    /// mostrava "018000" para R$ 180,00 (V8 da conferência visual da 1.1).
    public var valorTexto = "" {
        didSet {
            // "180," ainda está sendo digitado: vale 180.
            let completo = valorTexto.hasSuffix(",") ? String(valorTexto.dropLast()) : valorTexto
            valorCentavos = ((try? ServicoEmEdicao.centavos(completo)) ?? nil) ?? 0
        }
    }
    public var totalConfirmado = false
    public var recado = ""
    public var responsavel = ""
    public var refeicao = false
    public var transporte = false
    public var materialProprio = false
    public private(set) var funcoes: [Funcao] = []
    public private(set) var local = ""
    public private(set) var carregando = false
    public private(set) var enviando = false
    public private(set) var resultado: Chamada?
    public private(set) var erro: String?
    public var mostrarJ7 = false
    private var recorrenciaPendente = false
    public private(set) var tentativa: PedidoChamada?
    public private(set) var recursoHabilitado = false
    private var regiao = ""
    private var ponto: Coordenada?
    private let profissionalID: UUID
    private let estabelecimentoID: UUID
    private let vagaAnterior: VagaResumo?
    private let api: any ApiCliente
    private let agora: @Sendable () -> Date
    /// O prazo do envio; o teste injeta um menor.
    private let prazoDoEnvio: Duration

    public init(api: any ApiCliente, profissionalID: UUID, estabelecimentoID: UUID,
                vagaAnterior: VagaResumo? = nil, prazoDoEnvio: Duration = .seconds(15),
                agora: @escaping @Sendable () -> Date = Date.init) {
        self.api = api
        self.prazoDoEnvio = prazoDoEnvio
        self.profissionalID = profissionalID
        self.estabelecimentoID = estabelecimentoID
        self.vagaAnterior = vagaAnterior
        self.agora = agora
        inicio = agora().addingTimeInterval(24 * 3600)
        fim = agora().addingTimeInterval(28 * 3600)
    }

    static let antecedenciaMinima: TimeInterval = 2 * 3600
    static let duracaoMinima: TimeInterval = 2 * 3600
    static let duracaoMaxima: TimeInterval = 16 * 3600

    /// Verdadeiro só quando a folha já carregou e veio preenchida com a vaga anterior (pelo turno);
    /// pela Equipe de confiança, sem vaga, e antes de carregar é falso.
    public var preenchidoPelaVagaAnterior: Bool { recursoHabilitado && vagaAnterior != nil }

    /// O início mais cedo que o seletor oferece: agora + 2 h. Um turno que já começou nem aparece (V10).
    public var inicioMinimo: Date { agora().addingTimeInterval(Self.antecedenciaMinima) }

    /// O término que o seletor oferece: de 2 a 16 h depois do início.
    public var faixaDoTermino: ClosedRange<Date> {
        inicio.addingTimeInterval(Self.duracaoMinima)...inicio.addingTimeInterval(Self.duracaoMaxima)
    }

    public var podeEnviar: Bool {
        !carregando && !enviando && resultado == nil && recursoHabilitado && totalConfirmado
            && funcaoID != nil && ponto != nil && valorCentavos > 0 && recado.tamanhoNoServidor <= 300
            && !responsavel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && inicio.timeIntervalSince(agora()) >= 2 * 3600
            && (2 * 3600...16 * 3600).contains(fim.timeIntervalSince(inicio))
    }

    /// O primeiro motivo que impede o envio, para o botão desligado não ficar sem explicação (V7).
    public var oQueFalta: String? {
        guard recursoHabilitado, !carregando, !enviando, resultado == nil else { return nil }
        if valorCentavos <= 0 { return TextosChamadaDireta.faltaValor }
        if !totalConfirmado { return TextosChamadaDireta.faltaConfirmarTotal }
        if responsavel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return TextosChamadaDireta.faltaResponsavel }
        if inicio.timeIntervalSince(agora()) < 2 * 3600 { return TextosChamadaDireta.faltaAntecedencia }
        if !(2 * 3600...16 * 3600).contains(fim.timeIntervalSince(inicio)) { return TextosChamadaDireta.faltaDuracao }
        return nil
    }

    /// Limpa o que a pessoa digita ou cola no valor: só algarismos e uma vírgula, até 5 algarismos em
    /// reais e 2 em centavos. Com vírgula, o ponto é separador de milhar ("R$ 1.500,00" vale 1.500).
    /// Sem vírgula, o ponto só é milhar quando separa grupos de três ("1.500"); senão é a vírgula
    /// decimal de um teclado em outro idioma ("1.50"). Com mais de 5 algarismos em reais, devolve o
    /// `anterior`: cortar "1.500.000,00" em 15000,00 daria um valor 100 vezes menor e plausível.
    static func valorDigitado(_ texto: String, anterior: String = "") -> String {
        let permitido = texto.filter { ($0.isASCII && $0.isNumber) || $0 == "," || $0 == "." }
        let separador = permitido.firstIndex(of: ",") ?? (Self.pontoDeMilhar(permitido) ? nil : permitido.lastIndex(of: "."))
        let reais = String((separador.map { permitido[..<$0] } ?? permitido[...]).filter(\.isNumber))
        guard reais.count <= 5 else { return anterior }
        guard let separador else { return reais }
        let centavos = String(permitido[permitido.index(after: separador)...].filter(\.isNumber).prefix(2))
        return (reais.isEmpty ? "0" : reais) + "," + centavos
    }

    /// "1.500" e "12.345": cada ponto separa um grupo de três algarismos.
    private static func pontoDeMilhar(_ texto: String) -> Bool {
        let grupos = texto.split(separator: ".", omittingEmptySubsequences: false)
        guard grupos.count > 1, let primeiro = grupos.first, (1...3).contains(primeiro.count) else { return false }
        return grupos.dropFirst().allSatisfy { $0.count == 3 }
    }

    static func textoEmReais(_ centavos: Int) -> String {
        centavos % 100 == 0 ? "\(centavos / 100)" : "\(centavos / 100)," + String(format: "%02d", centavos % 100)
    }

    public func carregar() async {
        guard !carregando, ponto == nil else { return }
        carregando = true
        erro = nil
        defer { carregando = false }
        do {
            let api = api
            let estabelecimentoID = estabelecimentoID
            let dados = try await PrazoDaAbertura.esperar(.seconds(15)) {
                let configuracao = try await api.configuracaoDoApp()
                guard configuracao.recursos.chamadaDireta else { throw ErroDaApi(codigo: .recursoDesligado) }
                let casa = try await api.meuEstabelecimento(id: estabelecimentoID)
                let funcoes = try await api.funcoes()
                return (casa, funcoes)
            }
            let (casa, catalogo) = dados
            funcoes = catalogo
            funcaoID = catalogo.first { funcao in
                guard let vagaAnterior else { return false }
                return funcao.nome.trimmingCharacters(in: .whitespacesAndNewlines).compare(
                    vagaAnterior.funcao.trimmingCharacters(in: .whitespacesAndNewlines),
                    options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "pt_BR")) == .orderedSame
            }?.id ?? catalogo.first?.id
            local = casa.endereco
            regiao = casa.regiaoAdministrativa
            ponto = casa.ponto
            responsavel = casa.nome
            valorTexto = vagaAnterior.map { Self.textoEmReais($0.valor.centavos) } ?? ""
            totalConfirmado = false
            refeicao = false
            transporte = false
            materialProprio = false
            if let vagaAnterior {
                inicio = proximoInicio(vagaAnterior.periodo.inicio)
                let duracao = min(max(vagaAnterior.periodo.fim.timeIntervalSince(vagaAnterior.periodo.inicio),
                                      Self.duracaoMinima), Self.duracaoMaxima)
                fim = inicio.addingTimeInterval(duracao)
            }
            recursoHabilitado = true
        } catch { erro = Self.mensagem(error) }
    }

    private func proximoInicio(_ anterior: Date) -> Date {
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = FormatadorFrila.fuso
        var componentes = calendario.dateComponents([.weekday, .hour, .minute], from: anterior)
        componentes.second = 0
        let minimo = inicioMinimo
        // nextDate é estrito; recuar um segundo permite incluir o limite exato de duas horas.
        guard let candidato = calendario.nextDate(after: minimo.addingTimeInterval(-1), matching: componentes,
                                                  matchingPolicy: .nextTime) else { return inicio }
        if candidato >= minimo { return candidato }
        // Se o limite tiver fração de segundo, a ocorrência desse minuto já ficou para trás.
        return calendario.nextDate(after: minimo, matching: componentes, matchingPolicy: .nextTime) ?? inicio
    }

    public func enviar(confirmoRecorrencia: Bool = false) async {
        guard podeEnviar else { return }
        // A confirmação J7 só pode ser enviada depois da recusa correspondente.
        guard !confirmoRecorrencia || recorrenciaPendente else { return }
        guard let funcaoID, let ponto, let periodo = try? Periodo(inicio: inicio, fim: fim),
              let valor = try? Dinheiro(centavos: valorCentavos) else { return }
        let original = tentativa ?? PedidoChamada(profissionalID: profissionalID, trabalho: PublicacaoVaga(
            estabelecimentoID: estabelecimentoID, funcaoID: funcaoID, periodo: periodo,
            local: local, regiaoAdministrativa: regiao, ponto: ponto, valor: valor, posicoes: 1,
            inclusos: Inclusos(refeicao: refeicao, transporte: transporte, exigeMaterialProprio: materialProprio),
            responsavelLocal: responsavel, modo: .urgencia, chave: UUID()),
            recado: recado.aparadoParaEnvio.isEmpty ? nil : recado.aparadoParaEnvio)
        let pedido = original.confirmando(confirmoRecorrencia || original.confirmoRecorrencia)
        tentativa = pedido
        enviando = true
        erro = nil
        defer { enviando = false }
        do {
            let api = api
            resultado = try await PrazoDaAbertura.esperar(prazoDoEnvio) { try await api.chamarProfissional(pedido) }
            mostrarJ7 = false
            recorrenciaPendente = false
        } catch let recusa as ErroDaApi where recusa.codigo == .recorrenciaNaoConfirmada {
            recorrenciaPendente = true
            mostrarJ7 = true
        } catch {
            // Recusa definitiva: os campos destravam, e o próximo envio monta o pedido com o que está na tela, com chave
            // nova (#796). A confirmação J7 era do pedido recusado e sai junto.
            if !Self.resultadoIncerto(error) {
                tentativa = nil
                recorrenciaPendente = false
            }
            erro = Self.mensagem(error)
        }
    }

    /// Sem resposta definitiva do servidor (prazo, sem rede, resposta ilegível, desconhecido, como o 5xx): a chamada pode
    /// ter sido criada, e o reenvio repete o pedido com a mesma chave. É a regra da busca de profissionais.
    static func resultadoIncerto(_ erro: Error) -> Bool {
        guard let api = erro as? ErroDaApi else { return true }
        return [.semRede, .respostaInvalida, .desconhecido].contains(api.codigo)
    }

    static func mensagem(_ erro: Error) -> String {
        if let recusa = TextosDeRecusa.daChamada(erro) { return recusa }
        return switch (erro as? ErroDaApi)?.codigo {
        case .campoInvalido where (erro as? ErroDaApi)?.detalhes == "valor_centavos": TextosChamadaDireta.valorInvalido
        case .chamadaJaAberta: TextosChamadaDireta.jaAberta
        case .trabalhoJaAberto: TextosChamadaDireta.trabalhoJaAberto
        case .chamadaIndisponivel, .profissionalIndisponivel, .naoEncontrado: TextosChamadaDireta.indisponivel
        case .limiteDeChamadas: TextosChamadaDireta.limite
        case .recursoDesligado: TextosChamadaDireta.desligado
        case .semPermissao where (erro as? ErroDaApi)?.detalhes == "recurso_desligado": TextosChamadaDireta.desligado
        default: TextosChamadaDireta.erro
        }
    }
}
