import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class ContaSuspensaViewModel: Identifiable {
    public private(set) var situacao: SituacaoDaConta?
    public private(set) var protocolo: Protocolo?
    public private(set) var carregando = false
    public var mostrarFormularioContestacao = false { didSet { guardarRascunho() } }
    public var relato = "" { didSet { guardarRascunho() } }
    public private(set) var enviandoContestacao = false
    public private(set) var mensagemErro: String?
    public private(set) var avisoExplicacao409: String?
    public private(set) var bloqueadoPor409 = false
    public private(set) var contaReativada = false

    private let relogio: any Relogio
    public let enderecos: EnderecosOficiais
    private let obterSituacao: @Sendable () async throws -> SituacaoDaConta
    private let enviarContestacaoAcao: @Sendable (String) async throws -> Protocolo
    private let aoReativar: () -> Void
    private let sair: () -> Void
    /// Se a conta desta tela ainda é a que está no aparelho: a resposta de quem saiu não reativa a de quem entrou.
    private let contaAindaVale: @MainActor () -> Bool
    /// Cada consulta da situação recebe um número. `aplicado` é o da última resposta boa: as de número menor já são
    /// velhas. O começo do envio sobe esse piso.
    private var pedidos = 0
    private var aplicado = 0
    private let rascunho: RascunhoDaContestacao

    public var motivo: String {
        situacao?.suspensao?.motivo ?? ""
    }

    public var dataSuspensao: Date? {
        situacao?.suspensao?.desde
    }

    public var emAnalise: Bool {
        guard let protocolo, let hoje = DataCivil.deSaoPaulo(relogio.agora) else { return false }
        return hoje <= protocolo.prazoRespostaAte
    }

    public var mensagemDoProtocolo: String {
        emAnalise ? TextosContaSuspensa.mensagemEmAnalise : TextosContaSuspensa.mensagemAposPrazo(email: enderecos.emailSuporte)
    }

    public var podeContestar: Bool {
        !faltaASituacao && protocolo == nil && !bloqueadoPor409 && !enviandoContestacao && !contaReativada
    }

    /// Ainda não se sabe a situação completa, e sem ela não se sabe se já há protocolo.
    public var faltaASituacao: Bool { protocolo == nil && !bloqueadoPor409 && situacao?.suspensao == nil }

    public var relatoValido: Bool {
        relato.trimmingCharacters(in: .whitespacesAndNewlines).count >= 10
    }

    public init(
        situacao: SituacaoDaConta? = nil,
        relogio: any Relogio = RelogioDoSistema(),
        enderecos: EnderecosOficiais = .padrao,
        obterSituacao: @escaping @Sendable () async throws -> SituacaoDaConta,
        enviarContestacaoAcao: @escaping @Sendable (String) async throws -> Protocolo,
        contaAindaVale: @escaping @MainActor () -> Bool,
        rascunho: RascunhoDaContestacao,
        aoReativar: @escaping () -> Void = {},
        sair: @escaping () -> Void = {}
    ) {
        self.rascunho = rascunho
        self.relogio = relogio
        self.enderecos = enderecos
        self.situacao = situacao
        self.protocolo = situacao?.suspensao?.contestacao
        self.obterSituacao = obterSituacao
        self.enviarContestacaoAcao = enviarContestacaoAcao
        self.contaAindaVale = contaAindaVale
        self.aoReativar = aoReativar
        self.sair = sair
        if let suspensao = situacao?.suspensao { restaurarRascunho(de: suspensao) }
    }

    public convenience init(
        situacao: SituacaoDaConta? = nil,
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema(),
        enderecos: EnderecosOficiais = .padrao,
        contaAindaVale: @escaping @MainActor () -> Bool,
        rascunho: RascunhoDaContestacao,
        aoReativar: @escaping () -> Void = {},
        sair: @escaping () -> Void = {}
    ) {
        self.init(
            situacao: situacao,
            relogio: relogio,
            enderecos: enderecos,
            obterSituacao: { try await api.situacaoDaConta() },
            enviarContestacaoAcao: { relato in try await api.contestarSuspensao(relato: relato) },
            contaAindaVale: contaAindaVale,
            rascunho: rascunho,
            aoReativar: aoReativar,
            sair: sair
        )
    }

    private func guardarRascunho() {
        guard let suspensao = situacao?.suspensao else { return }
        rascunho.guardar(.init(relato: relato, formularioAberto: mostrarFormularioContestacao), de: suspensao)
    }

    private func restaurarRascunho(de suspensao: Suspensao) {
        guard suspensao.contestacao == nil, let texto = rascunho.texto(de: suspensao) else { return }
        relato = texto.relato
        mostrarFormularioContestacao = texto.formularioAberto
    }

    private func novoPedido() -> Int {
        pedidos += 1
        return pedidos
    }

    /// Verdadeiro se a tela que pediu continua de pé e nenhuma resposta mais nova já foi aplicada.
    private func aindaVale(_ pedido: Int) -> Bool { pedido > aplicado && !Task.isCancelled }

    private func reativar() {
        guard !contaReativada, contaAindaVale() else { return }
        contaReativada = true
        aoReativar()
    }

    /// Aplica uma resposta boa: conta ativa, ou suspensão com os detalhes. A que vem sem detalhes não apaga o que se sabe.
    /// A mesma suspensão mantém o formulário e o que a pessoa escreveu; outra descarta.
    private func aplicar(_ nova: SituacaoDaConta, do pedido: Int) {
        guard aindaVale(pedido) else { return }
        if nova.estado == .ativa {
            aplicado = pedido
            reativar()
            return
        }
        guard let suspensao = nova.suspensao else {
            // Sem os detalhes não há o que trocar: só é falha para quem ainda não tem a situação.
            falhar(TextosContaSuspensa.erroGenerico, do: pedido, soSeFaltaASituacao: true)
            return
        }
        aplicado = pedido
        let anterior = situacao?.suspensao
        if let anterior {
            if anterior.motivo != suspensao.motivo || anterior.desde != suspensao.desde {
                relato = ""
                mostrarFormularioContestacao = false
                protocolo = nil
                bloqueadoPor409 = false
                avisoExplicacao409 = nil
                mensagemErro = nil
            }
        } else {
            // A falha de uma leitura que ficou para trás não continua na tela.
            mensagemErro = nil
        }
        situacao = nova
        if anterior == nil { restaurarRascunho(de: suspensao) }
        if let contestacao = suspensao.contestacao {
            protocolo = contestacao
            mostrarFormularioContestacao = false
            // O erro de um envio que ficou sem resposta não vale mais: a contestação chegou.
            mensagemErro = nil
        }
    }

    /// Os dados ficam como estão: a falha só diz o que houve.
    private func falhar(_ mensagem: String, do pedido: Int, soSeFaltaASituacao: Bool) {
        guard aindaVale(pedido), faltaASituacao || !soSeFaltaASituacao else { return }
        mensagemErro = mensagem
    }

    private func consultar(soAvisaSeFaltaASituacao: Bool) async {
        let pedido = novoPedido()
        do {
            aplicar(try await obterSituacao(), do: pedido)
        } catch let erroApi as ErroDaApi where erroApi.codigo == .semRede {
            falhar(TextosContaSuspensa.erroSemRede, do: pedido, soSeFaltaASituacao: soAvisaSeFaltaASituacao)
        } catch {
            falhar(TextosContaSuspensa.erroGenerico, do: pedido, soSeFaltaASituacao: soAvisaSeFaltaASituacao)
        }
    }

    public func carregar() async {
        carregando = true
        defer { carregando = false }
        await consultar(soAvisaSeFaltaASituacao: false)
    }

    /// Na volta ao app: a conta pode ter sido reativada, ou a suspensão ser outra. Sem resposta, só avisa se a tela
    /// ainda não sabe a situação.
    public func conferirNaVolta() async {
        guard !enviandoContestacao, !contaReativada else { return }
        await consultar(soAvisaSeFaltaASituacao: true)
    }

    public func abrirFormularioContestacao() {
        guard podeContestar else { return }
        mostrarFormularioContestacao = true
        mensagemErro = nil
    }

    public func cancelarFormularioContestacao() {
        mostrarFormularioContestacao = false
        mensagemErro = nil
    }

    public func enviarContestacao() async {
        let relatoLimpo = relato.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !relatoLimpo.isEmpty else {
            mensagemErro = TextosContaSuspensa.relatoObrigatorio
            return
        }
        guard relatoLimpo.count >= 10 else {
            mensagemErro = TextosContaSuspensa.relatoMinimo
            return
        }
        guard podeContestar else { return }

        // Uma consulta pedida antes do envio não pode passar por cima do que ele trouxer.
        aplicado = novoPedido()
        enviandoContestacao = true
        mensagemErro = nil
        do {
            let novoProtocolo = try await enviarContestacaoAcao(relatoLimpo)
            self.protocolo = novoProtocolo
            self.mostrarFormularioContestacao = false
            enviandoContestacao = false
        } catch let erroApi as ErroDaApi {
            enviandoContestacao = false
            switch erroApi.codigo {
            case .contestacaoJaAberta:
                bloqueadoPor409 = true
                mostrarFormularioContestacao = false
                avisoExplicacao409 = TextosContaSuspensa.contestacaoJaExiste
                await carregar()
            case .semSuspensaoAtiva:
                reativar()
            case .campoInvalido:
                mensagemErro = TextosContaSuspensa.relatoMinimo
            case .campoObrigatorio:
                mensagemErro = TextosContaSuspensa.relatoObrigatorio
            case .semRede:
                mensagemErro = TextosContaSuspensa.erroSemRede
            default:
                mensagemErro = TextosContaSuspensa.erroGenerico
            }
        } catch {
            enviandoContestacao = false
            mensagemErro = TextosContaSuspensa.erroGenerico
        }
    }

    public func executarSair() {
        sair()
    }
}
