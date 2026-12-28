import Foundation
import FrilaDominio
import Observation

/// A cobrança de documento é local. Nunca entra no sincronizador nem envolve as RPCs de presença.
@MainActor @Observable
public final class DocumentoPendenteViewModel {
    public var documento = ""
    public private(set) var conta: Conta?
    public private(set) var ativo = false
    public private(set) var presencaLiberada = false
    public private(set) var salvando = false
    public private(set) var erro: String?
    public private(set) var suspensao: SituacaoDaConta?
    private var turnos: [Turno] = []
    private var presencaIndisponivel = false
    private var geracao = UUID()
    private let api: any ApiCliente
    private let relogio: any Relogio

    public init(api: any ApiCliente, relogio: any Relogio = RelogioDoSistema()) {
        self.api = api
        self.relogio = relogio
    }

    public var exigeDocumento: Bool { ativo && conta?.faltaDocumento == true && !presencaLiberada && suspensao == nil }

    public var deveReavaliar: Bool { ativo && conta?.faltaDocumento == true && suspensao == nil }

    /// Uma leitura por ativação; somente pendência conhecida mantém o ciclo de presença/fila.
    public func acompanhar(repositorio: any TurnoRepositorio, fila: (any FilaDeAcoes)?,
                           aoLiberarPresenca: @MainActor () -> Void = {}) async {
        var ciclos = 0
        var estavaLiberada = false
        while !Task.isCancelled {
            if ciclos > 0 && !deveReavaliar { return }
            await atualizar(repositorio: repositorio, fila: fila, consultarRede: ciclos % 6 == 0)
            guard !Task.isCancelled else { return }
            if presencaLiberada && !estavaLiberada && conta?.perfil == .profissional && conta?.faltaDocumento == true {
                aoLiberarPresenca()
            }
            estavaLiberada = presencaLiberada
            guard deveReavaliar else { return }
            ciclos += 1
            do { try await Task.sleep(for: .seconds(5)) } catch { return }
        }
    }

    /// Sobe a cada reinício (saída ou troca de conta): a tela de suspensão de antes não mexe mais na guarda.
    public private(set) var versaoDaConta = 0

    public func reiniciar() {
        versaoDaConta += 1
        geracao = UUID()
        conta = nil
        ativo = false
        presencaLiberada = false
        suspensao = nil
        documento = ""
        erro = nil
        turnos = []
        presencaIndisponivel = false
        salvando = false
    }

    /// Ausência de pendência conhecida libera o conteúdo imediatamente, antes de qualquer await.
    /// Os turnos já convertidos pelo cliente usam os instantes com fuso do contrato; não reinterpretamos strings.
    public func atualizar(repositorio: any TurnoRepositorio, fila: (any FilaDeAcoes)?, consultarRede: Bool) async {
        guard !salvando else { return }
        let atual = geracao
        let pendentes = (try? await fila?.pendentes()) ?? []
        guard atual == geracao, !Task.isCancelled else { return }
        presencaLiberada = presencaIndisponivel || Self.liberaPresenca(turnos: turnos, pendentes: pendentes, contaID: conta?.id, agora: relogio.agora)
        guard consultarRede else { return }
        do {
            let configuracao = try await PrazoDaAbertura.esperar(.seconds(8)) { [api] in try await api.configuracaoDoApp() }
            guard atual == geracao, !Task.isCancelled else { return }
            ativo = configuracao.recursos.documentoProfissionalObrigatorio
            guard ativo else { return }
            let lida = try await PrazoDaAbertura.esperar(.seconds(8)) { [api] in try await api.minhaConta() }
            guard atual == geracao, !Task.isCancelled else { return }
            // Reativada fora do app: a tela de suspensão sai.
            if lida.estado == .ativa { suspensao = nil }
            if lida.estado == .suspensa {
                conta = lida
                suspensao = SituacaoDaConta(estado: .suspensa, suspensao: nil)
                return
            }
            // Só quem tem pendência conhecida precisa consultar turnos para decidir sobre a cobrança.
            if lida.faltaDocumento == true, lida.perfil == .profissional {
                do {
                    let novos = try await PrazoDaAbertura.esperar(.seconds(8), { try await repositorio.meusTurnos() })
                    guard atual == geracao, !Task.isCancelled else { return }
                    turnos = novos
                    presencaIndisponivel = false
                } catch {
                    guard atual == geracao, !Task.isCancelled else { return }
                    await tratarSuspensao(erro: error, geracao: atual)
                    // Sem conseguir conferir presença, preserva o acesso aos turnos e à fila offline.
                    presencaIndisponivel = true
                    presencaLiberada = true
                    conta = lida
                    return
                }
            }
            guard atual == geracao, !Task.isCancelled else { return }
            conta = lida
            presencaLiberada = Self.liberaPresenca(turnos: turnos, pendentes: pendentes, contaID: lida.id, agora: relogio.agora)
        } catch {
            guard atual == geracao, !Task.isCancelled else { return }
            await tratarSuspensao(erro: error, geracao: atual)
        }
    }

    public static func liberaPresenca(turnos: [Turno], pendentes: [AcaoPendente], contaID: UUID?, agora: Date) -> Bool {
        if pendentes.contains(where: { ($0.tipo == .checkin || $0.tipo == .checkout) && ($0.contaID == nil || $0.contaID == contaID) }) { return true }
        return turnos.contains {
            !$0.cancelado && $0.checkout == nil
                && agora >= $0.vaga.periodo.inicio.addingTimeInterval(-3600)
                && agora <= $0.vaga.periodo.fim.addingTimeInterval(3600)
        }
    }

    public func salvar() async {
        guard !salvando else { return }
        guard Self.documentoTemFormato(documento, perfil: conta?.perfil) else {
            erro = String(localized: "Documento inválido. Confira o CPF ou CNPJ informado.", bundle: bundleApresentacao)
            return
        }
        geracao = UUID()
        let atual = geracao
        salvando = true
        erro = nil
        defer { if atual == geracao { salvando = false } }
        do {
            let valor = documento
            let atualizada = try await PrazoDaAbertura.esperar(.seconds(8)) { [api] in try await api.informarDocumento(valor) }
            guard atual == geracao, !Task.isCancelled else { return }
            conta = atualizada
            documento = ""
        } catch {
            guard atual == geracao, !Task.isCancelled else { return }
            if let tipado = error as? ErroDaApi, tipado.codigoOriginal == "documento_invalido" {
                self.erro = String(localized: "Documento inválido. Confira o CPF ou CNPJ informado.", bundle: bundleApresentacao)
            } else if let tipado = error as? ErroDaApi, tipado.codigoOriginal == "documento_ja_em_uso" {
                self.erro = Self.mensagemDocumentoEmUso(perfil: conta?.perfil)
            } else {
                self.erro = MensagemDoErroAPI.texto((error as? ErroDaApi) ?? ErroDaApi(codigo: .respostaInvalida))
            }
            await tratarSuspensao(erro: error, geracao: atual)
        }
    }

    /// Texto de apoio da tela: o contratante pode informar CPF ou CNPJ da casa; o profissional mantém o texto antigo.
    public var textoDeApoio: String {
        if conta?.perfil == .contratante {
            return String(localized: "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. Se foi convidado para uma casa, use o seu CPF.", bundle: bundleApresentacao)
        }
        return String(localized: "Para continuar, informe o documento da sua conta.", bundle: bundleApresentacao)
    }

    static func mensagemDocumentoEmUso(perfil: PerfilConta?, suporte: String = EnderecosOficiais.padrao.emailSuporte) -> String {
        if perfil == .profissional {
            return String(localized: "Este documento já está em uso. Se acha que é engano, fale com \(suporte).", bundle: bundleApresentacao)
        }
        return String(localized: "Este documento já está em uso. Se você foi convidado para uma casa, informe o seu CPF pessoal. Se acha que é engano, fale com \(suporte).", bundle: bundleApresentacao)
    }

    /// Validação local de formato ASCII; dígitos verificadores e titularidade ficam no servidor.
    static func documentoTemFormato(_ texto: String, perfil: PerfilConta?) -> Bool {
        var valores: [UInt32] = []
        for escalar in texto.unicodeScalars {
            switch escalar.value {
            case 32, 45, 46, 47: continue
            case 48...57, 65...90: valores.append(escalar.value)
            case 97...122: valores.append(escalar.value - 32)
            default: return false
            }
        }
        if valores.count == 11 { return valores.allSatisfy { (48...57).contains($0) } }
        return perfil != .profissional && valores.count == 14
            && valores.suffix(2).allSatisfy { (48...57).contains($0) }
    }

    private func tratarSuspensao(erro: Error, geracao atual: UUID) async {
        guard let tipado = erro as? ErroDaApi, tipado.codigo == .semPermissao, tipado.detalhes == "conta_suspensa" else { return }
        if let situacao = try? await PrazoDaAbertura.esperar(.seconds(8), { [api] in try await api.situacaoDaConta() }), atual == geracao, !Task.isCancelled {
            suspensao = situacao
        }
    }
}
