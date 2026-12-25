import Foundation

// Pagamento do turno. Formato PROVISÓRIO: não há contrato nem rede. O servidor manda tudo pronto; aqui só se confere se
// dá para mostrar. Nada nesta camada calcula taxa, soma valores ou muda de estado sozinho.

public enum EstadoDoPagamentoDaCasa: String, CaseIterable, Sendable {
    case gerandoPix = "gerando_pix"
    case aguardandoPagamento = "aguardando_pagamento"
    case pago
    case vencido
    case falha
    case emAnalise = "em_analise"
    case devolucaoEmAndamento = "devolucao_em_andamento"
    case devolucaoNaoConcluida = "devolucao_nao_concluida"
    case devolvido
    case devolvidoEmParte = "devolvido_em_parte"
}

public enum EstadoDoPagamentoDoProfissional: String, CaseIterable, Sendable {
    case aguardandoCasa = "aguardando_casa"
    case confirmadoRetido = "confirmado_retido"
    case aCaminho = "a_caminho"
    case recebido
    case emAnalise = "em_analise"
    case devolucaoEmAndamento = "devolucao_em_andamento"
    case cancelado
}

/// O Pix que a Casa copia. O código nunca aparece em log, falha de teste ou `dump`.
public struct PixDoPagamento: Equatable, Sendable {
    public let copiaECola: String
    /// Quanto faltava quando o servidor respondeu. É o que conta o prazo no aparelho.
    public let segundosRestantes: Int
    /// Só para mostrar o horário: comparar com o relógio do aparelho erraria se ele estivesse errado.
    public let expiraEm: Date

    public init(copiaECola: String, segundosRestantes: Int, expiraEm: Date) {
        self.copiaECola = copiaECola
        self.segundosRestantes = segundosRestantes
        self.expiraEm = expiraEm
    }
}

/// O que o servidor manda para a Casa, sem conferência: o estado vem como texto e qualquer campo pode faltar.
public struct RespostaDoPagamentoDaCasa: Equatable, Sendable {
    public let posicaoID: UUID?
    public let estado: String?
    public let diariaCentavos: Int?
    public let taxaCentavos: Int?
    public let totalCentavos: Int?
    public let pix: PixDoPagamento?
    public let valorDevolvidoCentavos: Int?
    /// Há outra cobrança desta posição, paga e em análise.
    public let outroPagamentoEmAnalise: Bool?
    /// Nome de quem recebe, como a Casa o vê: a posição ainda aberta não o traz no painel.
    public let favorecidoNome: String?
    public let atualizadoEm: Date?

    public init(posicaoID: UUID?, estado: String?, diariaCentavos: Int?, taxaCentavos: Int?, totalCentavos: Int?,
                pix: PixDoPagamento? = nil, valorDevolvidoCentavos: Int? = nil, outroPagamentoEmAnalise: Bool? = false,
                favorecidoNome: String? = nil, atualizadoEm: Date?) {
        self.favorecidoNome = favorecidoNome
        self.posicaoID = posicaoID
        self.outroPagamentoEmAnalise = outroPagamentoEmAnalise
        self.valorDevolvidoCentavos = valorDevolvidoCentavos
        self.estado = estado
        self.diariaCentavos = diariaCentavos
        self.taxaCentavos = taxaCentavos
        self.totalCentavos = totalCentavos
        self.pix = pix
        self.atualizadoEm = atualizadoEm
    }
}

/// O que o servidor manda ao profissional. Não tem Pix, taxa nem total da Casa: o tipo não deixa a tela mostrá-los.
public struct RespostaDoPagamentoDoProfissional: Equatable, Sendable {
    public let posicaoID: UUID?
    public let estado: String?
    public let valorCentavos: Int?
    public let turnoConfirmado: Bool?
    public let atualizadoEm: Date?

    public init(posicaoID: UUID?, estado: String?, valorCentavos: Int?, turnoConfirmado: Bool?, atualizadoEm: Date?) {
        self.posicaoID = posicaoID
        self.turnoConfirmado = turnoConfirmado
        self.estado = estado
        self.valorCentavos = valorCentavos
        self.atualizadoEm = atualizadoEm
    }
}

public struct PagamentoDaCasa: Equatable, Sendable {
    public let posicaoID: UUID
    public let estado: EstadoDoPagamentoDaCasa
    public let diaria: Dinheiro
    public let taxa: Dinheiro
    public let total: Dinheiro
    /// Só existe em `aguardandoPagamento`. Lá, nulo é prazo encerrado, na tolerância: não há o que copiar.
    public let pix: PixDoPagamento?
    /// O que o servidor informou, sem comparar com o total. Em `devolvido` pode faltar; em `devolvidoEmParte`, não.
    public let valorDevolvido: Dinheiro?
    public let outroPagamentoEmAnalise: Bool
    public let atualizadoEm: Date

    /// Nulo quando a resposta não dá para mostrar com segurança: estado desconhecido, campo ausente ou incoerente.
    public init?(_ resposta: RespostaDoPagamentoDaCasa) {
        guard let posicaoID = resposta.posicaoID,
              let estado = resposta.estado.flatMap(EstadoDoPagamentoDaCasa.init(rawValue:)),
              let diaria = resposta.diariaCentavos, diaria > 0,
              let taxa = resposta.taxaCentavos, taxa >= 0,
              let total = resposta.totalCentavos, total >= diaria, total >= taxa,
              let atualizadoEm = resposta.atualizadoEm,
              let outroEmAnalise = resposta.outroPagamentoEmAnalise,
              resposta.pix == nil || estado == .aguardandoPagamento,
              resposta.pix.map({ $0.segundosRestantes >= 0 && !$0.copiaECola.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) ?? true,
              resposta.valorDevolvidoCentavos.map({ $0 > 0 }) ?? (estado != .devolvidoEmParte)
        else { return nil }
        self.posicaoID = posicaoID
        self.outroPagamentoEmAnalise = outroEmAnalise
        self.estado = estado
        self.diaria = Dinheiro(centavos: diaria)
        self.taxa = Dinheiro(centavos: taxa)
        self.total = Dinheiro(centavos: total)
        self.pix = resposta.pix
        self.valorDevolvido = [.devolvido, .devolvidoEmParte].contains(estado) ? resposta.valorDevolvidoCentavos.map(Dinheiro.init(centavos:)) : nil
        self.atualizadoEm = atualizadoEm
    }
}

public struct PagamentoDoProfissional: Equatable, Sendable {
    public let posicaoID: UUID
    public let estado: EstadoDoPagamentoDoProfissional
    public let valor: Dinheiro
    public let turnoConfirmado: Bool
    public let atualizadoEm: Date

    public init?(_ resposta: RespostaDoPagamentoDoProfissional) {
        guard let posicaoID = resposta.posicaoID,
              let estado = resposta.estado.flatMap(EstadoDoPagamentoDoProfissional.init(rawValue:)),
              let valor = resposta.valorCentavos, valor > 0,
              let turnoConfirmado = resposta.turnoConfirmado,
              let atualizadoEm = resposta.atualizadoEm else { return nil }
        self.posicaoID = posicaoID
        self.turnoConfirmado = turnoConfirmado
        self.estado = estado
        self.valor = Dinheiro(centavos: valor)
        self.atualizadoEm = atualizadoEm
    }
}

/// De onde as telas leem o pagamento. Hoje só existe a implementação simulada; a real espera o contrato aprovado.
/// A chave é a posição, porque a cobrança nasce antes do turno. Resposta nula é posição sem pagamento.
public protocol FonteDoPagamento: Sendable {
    func pagamentoDaCasa(posicaoID: UUID) async throws -> RespostaDoPagamentoDaCasa?
    func pagamentoDoProfissional(posicaoID: UUID) async throws -> RespostaDoPagamentoDoProfissional?
    /// A posição da cobrança de uma candidatura que ainda não virou turno (`Candidatura.pagamento` no rascunho do
    /// contrato). Nulo enquanto não houver cobrança.
    func posicaoComPagamento(candidaturaID: UUID) async throws -> UUID?
}

// Valores e Pix ficam fora de qualquer texto gerado: interpolação, `print`, `dump` e mensagem de falha.
public protocol PagamentoSemTexto: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {}

public extension PagamentoSemTexto {
    var description: String { "\(Self.self)(oculto)" }
    var debugDescription: String { description }
    var customMirror: Mirror { Mirror(self, children: []) }
}

extension PixDoPagamento: PagamentoSemTexto {}
extension RespostaDoPagamentoDaCasa: PagamentoSemTexto {}
extension RespostaDoPagamentoDoProfissional: PagamentoSemTexto {}
extension PagamentoDaCasa: PagamentoSemTexto {}
extension PagamentoDoProfissional: PagamentoSemTexto {}
