import FrilaDominio
import Observation
import SwiftUI

/// O que a lista da equipe mostra. As mensagens já vêm em texto do Frila: a tela não decide texto de erro.
public enum ListaDaEquipe: Equatable, Sendable {
    case carregando
    /// Quem não é administrador não lê a lista: a tela só diz isso, sem botão algum.
    case soAdministrador
    case conteudo([MembroDaCasa])
    case erro(String)
}

/// O que a pessoa vai fazer com alguém da casa, atrás de uma confirmação.
public enum AcaoSobreMembro: Equatable, Sendable {
    case remover
    case transferir
}

/// Uma ação aguardando o "Confirmar". Guarda só o id e o nome, para a folha de confirmação.
public struct ConfirmacaoDeAcaoNaEquipe: Equatable, Sendable {
    public let acao: AcaoSobreMembro
    public let membroID: UUID
    public let nome: String
}

/// Os convites pendentes na tela. `oculto`: a tela não muda (recurso desligado, servidor sem a função, quem não administra).
public enum ConvitesDaEquipe: Equatable, Sendable {
    case oculto
    case conteudo([ConvitePendente])
    case erro(String)
}

/// O convite gerado: o link, o e-mail e o papel de quem foi convidado, a casa e até quando vale (`nil` se o servidor mandou um
/// instante ilegível). O que a pessoa compartilha ou copia é a `mensagem`, não só o link (B-123, ROPA linha 31, regra 2).
public struct ConviteGerado: Equatable, Sendable {
    public let id: UUID?
    public let link: String
    public let email: String
    public let papel: PapelMembro
    public let nomeDaCasa: String
    public let expiraEm: Date?

    public init(id: UUID? = nil, link: String, email: String, papel: PapelMembro, nomeDaCasa: String, expiraEm: Date?) {
        self.id = id
        self.link = link
        self.email = email
        self.papel = papel
        self.nomeDaCasa = nomeDaCasa
        self.expiraEm = expiraEm
    }

    /// A mensagem do convite, com o link na última linha (veja `TextosDaEquipeDaCasa.mensagemDoConvite`).
    public var mensagem: String {
        let papelEmTexto = papel.rotuloDaEquipe.lowercased(with: FormatadorFrila.locale)
        let enderecoDoConvite = email.trimmingCharacters(in: .whitespacesAndNewlines)
        let texto = if let expiraEm {
            String(format: TextosDaEquipeDaCasa.mensagemDoConvite, nomeDaCasa, papelEmTexto, enderecoDoConvite,
                   FormatadorFrila().dataEHora(expiraEm))
        } else {
            String(format: TextosDaEquipeDaCasa.mensagemDoConviteSemPrazo, nomeDaCasa, papelEmTexto, enderecoDoConvite)
        }
        return "\(texto)\n\(link)"
    }
}

/// Equipe da casa (RF21, US24; contratos 0.2.73 e 0.2.103; paridade com a web, PRs #891 e #916, e com o Android, PR #998):
/// lista de quem faz parte, convite por link, remover e tornar administrador.
///
/// **Quem pode:** só o administrador. Com outro papel, o modelo nem pede a lista e a tela não tem botão algum; o servidor
/// continua sendo a regra. Um `403 sem_permissao` (sem `details`) em qualquer chamada, mesmo depois de a lista ter vindo,
/// quer dizer que a pessoa não é (mais) administradora: caem o papel, a lista, o convite e a confirmação aberta, e nada mais
/// chega ao servidor. Uma recusa que não é 403 (a pessoa já foi removida por outro administrador, por exemplo) relê a lista:
/// a que vale é a do servidor. Quem está na lista como "você" não tem "Remover" nem "Tornar administrador".
///
/// **Convite sem deep link:** `montarLink` monta o link da web do ambiente do app (`<origem>/convite#<token>`); a tela mostra
/// o link e entrega à folha de compartilhar do sistema a mensagem do convite (`ConviteGerado.mensagem`), com ele no fim. O token nunca vai para log, telemetria nem mensagem de erro, e só vive aqui,
/// na memória deste modelo: nada é guardado no aparelho.
///
/// Um modelo é de uma casa só (`estabelecimentoID`): trocar de casa cria outro, e a resposta que chega depois da troca
/// volta para o modelo antigo, que já saiu da tela.
@MainActor @Observable
public final class EquipeDaCasaViewModel {
    public let estabelecimentoID: UUID
    /// O nome da casa, como a Conta o mostra: entra na mensagem do convite.
    public let nomeDaCasa: String
    /// O papel de quem abriu a tela nesta casa. Só `administrador` lê a lista, convida, remove e transfere.
    public private(set) var papel: PapelMembro?
    public private(set) var lista: ListaDaEquipe

    public var email = "" {
        didSet {
            guard email != oldValue, !reiniciando else { return }
            guard podeGerenciar, !gerandoConvite else { devolver(\.email, a: oldValue); return }
            erroDoEmail = nil
            erroDoConvite = nil
        }
    }
    public var papelConvidado: PapelMembro = .operador {
        didSet {
            guard papelConvidado != oldValue, !reiniciando else { return }
            guard podeGerenciar, !gerandoConvite else { devolver(\.papelConvidado, a: oldValue); return }
            erroDoConvite = nil
        }
    }
    public private(set) var erroDoEmail: String?
    public private(set) var gerandoConvite = false
    public private(set) var convite: ConviteGerado?
    public private(set) var erroDoConvite: String?
    /// Uma pergunta de confirmação aberta.
    public private(set) var pendente: ConfirmacaoDeAcaoNaEquipe?
    /// O `membroID` cuja ação está em voo.
    public private(set) var agindoEm: UUID?
    public private(set) var aviso: String?
    public private(set) var erroDaAcao: String?
    public private(set) var convitesPendentes: ConvitesDaEquipe = .oculto
    /// O convite que aguarda o "Cancelar convite" da confirmação.
    public private(set) var conviteACancelar: ConvitePendente?
    public private(set) var cancelandoConvite: UUID?
    /// O resultado do último cancelamento, junto da lista de pendentes.
    public private(set) var mensagemDosConvites: String?
    /// A lista na tela é a de uma leitura anterior: a releitura falhou, ou um envio incerto ainda não foi conferido.
    public private(set) var convitesDesatualizados = false

    public var podeGerenciar: Bool { papel == .administrador }
    /// "Nenhum convite pendente." só com a lista lida e em dia.
    public var mostraSemConvites: Bool { convitesPendentes == .conteudo([]) && !convitesDesatualizados }
    public var ocupado: Bool { gerandoConvite || agindoEm != nil || cancelandoConvite != nil }

    private let listar: @Sendable (UUID) async throws -> [MembroDaCasa]
    private let convidar: @Sendable (UUID, String, PapelMembro) async throws -> ConviteDeMembro
    private let remover: @Sendable (UUID, UUID) async throws -> Void
    private let transferir: @Sendable (UUID, UUID) async throws -> Void
    private let montarLink: (String) -> String?
    private let convitesLigados: @Sendable () async -> Bool
    private let listarConvites: @Sendable (UUID) async throws -> [ConvitePendente]
    private let cancelar: @Sendable (UUID) async throws -> Void
    private let prazo: Duration
    /// Cada leitura da lista leva um número; só a mais nova escreve na tela.
    private var geracaoDaLeitura = 0
    private var geracaoDosConvites = 0
    /// O convite de um cancelamento que ficou sem resposta: só uma leitura completa diz se ele saiu.
    private var cancelamentoEmDuvida: UUID?
    /// Ligado enquanto o modelo mesmo mexe num campo (limpar ou devolver o valor antigo): o `didSet` não age de novo. Sem isto,
    /// devolver o valor dentro do `didSet` o dispara outra vez (o `@Observable` reenvia a atribuição) e a recusa não acaba.
    private var reiniciando = false

    /// Recusa a edição: o campo volta ao valor que tinha.
    private func devolver<Valor>(_ campo: ReferenceWritableKeyPath<EquipeDaCasaViewModel, Valor>, a valor: Valor) {
        reiniciando = true
        self[keyPath: campo] = valor
        reiniciando = false
    }

    public convenience init(
        api: any ApiCliente, estabelecimentoID: UUID, nomeDaCasa: String, papel: PapelMembro?, origemDaWeb: String = OrigemDaWeb.atual,
        prazo: Duration = .seconds(20)
    ) {
        self.init(
            estabelecimentoID: estabelecimentoID, nomeDaCasa: nomeDaCasa, papel: papel, prazo: prazo,
            listar: { try await api.membrosDaCasa(estabelecimentoID: $0) },
            convidar: { try await api.convidarMembro(estabelecimentoID: $0, email: $1, papel: $2) },
            remover: { try await api.removerMembro(estabelecimentoID: $0, membroID: $1) },
            transferir: { try await api.transferirAdministracao(estabelecimentoID: $0, novoAdministradorID: $1) },
            // O único ponto que liga a lista e o cancelamento: a chave do servidor. Ausente ou não lida, desligado.
            convitesLigados: { await api.recursosDaSessao()?.cancelarConvite == true },
            listarConvites: { try await api.convitesDaCasa(estabelecimentoID: $0) },
            cancelar: { try await api.cancelarConviteDeMembro(conviteID: $0) },
            montarLink: { ConviteDaCasa.link(origem: origemDaWeb, token: $0) }
        )
    }

    public init(
        estabelecimentoID: UUID,
        nomeDaCasa: String,
        papel: PapelMembro?,
        prazo: Duration = .seconds(20),
        listar: @escaping @Sendable (UUID) async throws -> [MembroDaCasa],
        convidar: @escaping @Sendable (UUID, String, PapelMembro) async throws -> ConviteDeMembro,
        remover: @escaping @Sendable (UUID, UUID) async throws -> Void,
        transferir: @escaping @Sendable (UUID, UUID) async throws -> Void,
        convitesLigados: @escaping @Sendable () async -> Bool = { false },
        listarConvites: @escaping @Sendable (UUID) async throws -> [ConvitePendente] = { _ in [] },
        cancelar: @escaping @Sendable (UUID) async throws -> Void = { _ in },
        montarLink: @escaping (String) -> String?
    ) {
        self.estabelecimentoID = estabelecimentoID
        self.nomeDaCasa = nomeDaCasa
        self.papel = papel
        self.prazo = prazo
        self.listar = listar
        self.convidar = convidar
        self.remover = remover
        self.transferir = transferir
        self.montarLink = montarLink
        self.convitesLigados = convitesLigados
        self.listarConvites = listarConvites
        self.cancelar = cancelar
        lista = papel == .administrador ? .carregando : .soAdministrador
    }

    // MARK: Lista

    /// Lê a lista. Sem efeito para quem não é administrador. `silencioso` relê com a lista antiga na tela (depois de uma ação).
    public func carregar(silencioso: Bool = false) async {
        guard podeGerenciar else { return }
        geracaoDaLeitura += 1
        let minha = geracaoDaLeitura
        if !silencioso { lista = .carregando }
        let leitura = listar
        let casa = estabelecimentoID
        do {
            let membros = try await PrazoDaAbertura.esperar(prazo) { try await leitura(casa) }
            // Uma leitura mais nova já saiu, ou um 403 tirou a administração enquanto esta voltava.
            guard minha == geracaoDaLeitura, podeGerenciar else { return }
            lista = .conteudo(membros)
        } catch {
            guard !Task.isCancelled, minha == geracaoDaLeitura else { return }
            aplicarFalhaDaLeitura(error, silencioso: silencioso)
        }
    }

    private func aplicarFalhaDaLeitura(_ falha: Error, silencioso: Bool) {
        let comListaNaTela: Bool = if case .conteudo = lista { true } else { false }
        guard let erro = falha as? ErroDaApi else {
            // Corpo ilegível ou campo ausente escapam do `ErroDaApi`; sem isto a tela ficaria em "carregando".
            if !(silencioso && comListaNaTela) { lista = .erro(TextosDaEquipeDaCasa.erroDaLista) }
            return
        }
        if erro.recusaDeAdministrador {
            // 403 sem `details`: a pessoa não é (mais) administradora. Somem a lista e as ações.
            semAcessoDeAdministrador()
        } else if erro.contaSuspensa {
            // Conta suspensa: nada da casa se administra agora; a lista antiga não fica na tela.
            lista = .erro(TextosDaEquipeDaCasa.contaSuspensa)
        } else if !(silencioso && comListaNaTela) {
            // Com a lista antiga na tela, a falha da releitura não a apaga.
            lista = .erro(Self.mensagemDaLista(erro))
        }
    }

    // MARK: Convites pendentes

    /// Lê os pendentes. Só o administrador, e só com o recurso ligado: sem isso o pedido nem sai e a tela não muda.
    public func carregarConvites() async {
        guard podeGerenciar, await convitesLigados(), podeGerenciar else { return }
        geracaoDosConvites += 1
        let minha = geracaoDosConvites
        let leitura = listarConvites
        let casa = estabelecimentoID
        do {
            let pendentes = try await PrazoDaAbertura.esperar(prazo) { try await leitura(casa) }
            guard minha == geracaoDosConvites, podeGerenciar else { return }
            convitesPendentes = .conteudo(pendentes)
            convitesDesatualizados = false
            if let emDuvida = cancelamentoEmDuvida, !pendentes.contains(where: { $0.id == emDuvida }) {
                cancelamentoEmDuvida = nil
                mensagemDosConvites = TextosDaEquipeDaCasa.conviteNaoPendente
            }
        } catch {
            guard !Task.isCancelled, minha == geracaoDosConvites, podeGerenciar else { return }
            let erro = error as? ErroDaApi
            if erro?.recusaDeAdministrador == true {
                semAcessoDeAdministrador()
            } else if erro?.funcaoAusente == true {
                convitesPendentes = .oculto
            } else if case .conteudo = convitesPendentes {
                // A lista na tela fica, mas é a de antes: a tela avisa e oferece consultar de novo.
                convitesDesatualizados = true
            } else {
                convitesPendentes = .erro(TextosDaEquipeDaCasa.erroDosConvites)
            }
        }
    }

    /// Abre a confirmação. Só vale para um convite que está na lista.
    public func pedirCancelamento(_ convite: ConvitePendente) {
        guard podeGerenciar, !ocupado, !convitesDesatualizados,
              case let .conteudo(pendentes) = convitesPendentes, pendentes.contains(convite) else { return }
        conviteACancelar = convite
    }

    public func desistirDoCancelamento() {
        conviteACancelar = nil
    }

    public func confirmarCancelamento() async {
        guard let alvo = conviteACancelar, podeGerenciar, !ocupado else { return }
        conviteACancelar = nil
        cancelandoConvite = alvo.id
        limparResultados()
        // Leitura que saiu antes deste envio não vale mais.
        geracaoDosConvites += 1
        // O link deste convite deixa de ser oferecido assim que o pedido sai, com ou sem resposta: ele pode já não valer.
        if convite != nil, convite?.id == nil || convite?.id == alvo.id { convite = nil }
        let enviar = cancelar
        do {
            try await PrazoDaAbertura.esperar(prazo) { try await enviar(alvo.id) }
            guard podeGerenciar else { return }
            cancelandoConvite = nil
            tirarDosPendentes(alvo.id)
            mensagemDosConvites = TextosDaEquipeDaCasa.conviteCancelado
            await carregarConvites()
        } catch {
            guard !Task.isCancelled else { cancelandoConvite = nil; return }
            let erro = error as? ErroDaApi
            if erro?.recusaDeAdministrador == true {
                semAcessoDeAdministrador(erroDaAcao: TextosDaEquipeDaCasa.soAdministrador)
                return
            }
            cancelandoConvite = nil
            if erro?.funcaoAusente == true {
                convitesPendentes = .oculto
                convitesDesatualizados = false
                return
            }
            let recusa = erro.flatMap(Self.recusaDoCancelamento)
            mensagemDosConvites = recusa ?? TextosDaEquipeDaCasa.cancelamentoSemResposta
            if recusa == nil { cancelamentoEmDuvida = alvo.id }
            // Até a releitura dar certo, a lista na tela é a de antes do envio.
            convitesDesatualizados = true
            await carregarConvites()
            if erro?.codigoOriginal == "convite_ja_aceito" { await carregar(silencioso: true) }
        }
    }

    private func tirarDosPendentes(_ id: UUID) {
        guard case let .conteudo(pendentes) = convitesPendentes else { return }
        convitesPendentes = .conteudo(pendentes.filter { $0.id != id })
    }

    /// Cada envio começa sem o resultado do anterior: um sucesso nunca fica na tela junto de outro erro.
    private func limparResultados() {
        aviso = nil
        erroDaAcao = nil
        erroDoConvite = nil
        erroDoEmail = nil
        mensagemDosConvites = nil
        cancelamentoEmDuvida = nil
    }

    /// `nil`: o servidor não recusou com um motivo conhecido, então não se sabe se cancelou.
    private static func recusaDoCancelamento(_ erro: ErroDaApi) -> String? {
        if erro.contaSuspensa { return TextosDaEquipeDaCasa.contaSuspensaNoConvite }
        switch erro.codigoOriginal {
        case "convite_ja_aceito": return TextosDaEquipeDaCasa.conviteJaAceito
        case "convite_expirado": return TextosDaEquipeDaCasa.conviteExpirado
        case "perfil_incompativel": return TextosDaEquipeDaCasa.perfilIncompativel
        default: break
        }
        if erro.codigo == .naoEncontrado { return TextosDaEquipeDaCasa.conviteNaoPendente }
        if erro.codigo == .naoAutenticado { return TextosDaEquipeDaCasa.sessao }
        return nil
    }

    // MARK: Convidar

    /// Valida o e-mail e gera o convite. Sem efeito para quem não é administrador e durante outra chamada.
    public func gerarConvite() async {
        guard podeGerenciar, !ocupado else { return }
        limparResultados()
        let limpo = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Self.emailValido(limpo) else {
            erroDoEmail = TextosDaEquipeDaCasa.emailInvalido
            return
        }
        let convidado = papelConvidado
        gerandoConvite = true
        convite = nil
        let chamada = convidar
        let casa = estabelecimentoID
        do {
            let gerado = try await PrazoDaAbertura.esperar(prazo) { try await chamada(casa, limpo, convidado) }
            guard podeGerenciar else { return }
            // O link só sai se o token tem o formato do contrato (64 hexadecimais).
            guard let link = montarLink(gerado.token) else {
                gerandoConvite = false
                erroDoConvite = TextosDaEquipeDaCasa.erro
                return
            }
            gerandoConvite = false
            email = ""
            convite = ConviteGerado(id: gerado.id, link: link, email: limpo, papel: convidado, nomeDaCasa: nomeDaCasa, expiraEm: gerado.expiraEm)
            await carregarConvites()
        } catch {
            guard !Task.isCancelled else { gerandoConvite = false; return }
            if let erro = error as? ErroDaApi, erro.recusaDeAdministrador {
                semAcessoDeAdministrador(erroDoConvite: TextosDaEquipeDaCasa.soAdministrador)
            } else if let erro = error as? ErroDaApi {
                gerandoConvite = false
                aplicarErroDoConvite(erro)
            } else {
                gerandoConvite = false
                erroDoConvite = TextosDaEquipeDaCasa.erro
            }
            // Sem resposta o convite pode ter sido criado: a lista que vale é a do servidor.
            await carregarConvites()
        }
    }

    private func aplicarErroDoConvite(_ erro: ErroDaApi) {
        if erro.codigo == .campoInvalido, erro.detalhes == "email" {
            erroDoEmail = TextosDaEquipeDaCasa.emailInvalido
        } else if erro.codigo == .campoObrigatorio || erro.codigo == .campoInvalido, erro.detalhes == "papel" {
            erroDoConvite = TextosDaEquipeDaCasa.papelInvalido
        } else {
            erroDoConvite = Self.mensagemDaAcao(erro)
        }
    }

    // MARK: Remover e tornar administrador

    /// Abre a confirmação. Remover e transferir não valem para a linha de "você" nem para quem tem um papel que o app não conhece,
    /// e só um operador vira administrador.
    public func pedirConfirmacao(_ acao: AcaoSobreMembro, membro: MembroDaCasa) {
        guard podeGerenciar, !ocupado, !membro.eVoce, membro.papelConhecido else { return }
        if acao == .transferir, membro.papel == .administrador { return }
        pendente = ConfirmacaoDeAcaoNaEquipe(acao: acao, membroID: membro.id, nome: membro.nome)
        erroDaAcao = nil
    }

    public func cancelarConfirmacao() {
        pendente = nil
    }

    /// Executa a ação confirmada. Depois do sucesso a lista é relida; a recusa do servidor vira mensagem.
    public func confirmar() async {
        guard let acao = pendente, podeGerenciar, !ocupado else { return }
        pendente = nil
        agindoEm = acao.membroID
        limparResultados()
        let removerDaCasa = remover
        let transferirNaCasa = transferir
        let casa = estabelecimentoID
        do {
            try await PrazoDaAbertura.esperar(prazo) {
                switch acao.acao {
                case .remover: try await removerDaCasa(casa, acao.membroID)
                case .transferir: try await transferirNaCasa(casa, acao.membroID)
                }
            }
            guard podeGerenciar else { return }
            agindoEm = nil
            aviso = acao.acao == .remover ? TextosDaEquipeDaCasa.removida : TextosDaEquipeDaCasa.transferida
            await carregar(silencioso: true)
        } catch {
            guard !Task.isCancelled else { agindoEm = nil; return }
            if let erro = error as? ErroDaApi, erro.recusaDeAdministrador {
                semAcessoDeAdministrador(erroDaAcao: TextosDaEquipeDaCasa.soAdministrador)
                return
            }
            agindoEm = nil
            erroDaAcao = (error as? ErroDaApi).map(Self.mensagemDaAcao) ?? TextosDaEquipeDaCasa.erro
            // A ação recusada, ou de resultado incerto, pode ter perdido o sentido (quem foi removido por outro
            // administrador, por exemplo): a lista que vale é a do servidor.
            await carregar(silencioso: true)
        }
    }

    // MARK: Perda da administração

    /// Depois de um 403 a tela deixa de se comportar como administradora: o papel que ela tinha cai, a lista, o convite e a
    /// confirmação aberta somem, e nenhuma ação chega mais ao servidor. A mensagem certa é a do "só o administrador".
    private func semAcessoDeAdministrador(erroDoConvite: String? = nil, erroDaAcao: String? = nil) {
        papel = nil
        lista = .soAdministrador
        reiniciando = true
        email = ""
        reiniciando = false
        erroDoEmail = nil
        gerandoConvite = false
        convite = nil
        pendente = nil
        agindoEm = nil
        aviso = nil
        geracaoDosConvites += 1
        convitesPendentes = .oculto
        conviteACancelar = nil
        cancelandoConvite = nil
        mensagemDosConvites = nil
        convitesDesatualizados = false
        cancelamentoEmDuvida = nil
        self.erroDoConvite = erroDoConvite
        self.erroDaAcao = erroDaAcao
        geracaoDaLeitura += 1
    }

    // MARK: Mensagens

    private static func mensagemDaLista(_ erro: ErroDaApi) -> String {
        if erro.contaSuspensa { return TextosDaEquipeDaCasa.contaSuspensa }
        if erro.codigo == .naoAutenticado { return TextosDaEquipeDaCasa.sessao }
        if erro.codigo == .semRede { return TextosDaEquipeDaCasa.semRede }
        return TextosDaEquipeDaCasa.erroDaLista
    }

    /// As recusas de convidar, remover e transferir, em texto do Frila. `403 sem_permissao` sem `details` é "não é administrador".
    private static func mensagemDaAcao(_ erro: ErroDaApi) -> String {
        if erro.contaSuspensa { return TextosDaEquipeDaCasa.contaSuspensa }
        if erro.codigo == .semPermissao { return TextosDaEquipeDaCasa.soAdministrador }
        if erro.ultimoAdministrador { return TextosDaEquipeDaCasa.ultimoAdministrador }
        if erro.codigo == .naoEncontrado { return TextosDaEquipeDaCasa.indisponivel }
        if erro.codigo == .naoAutenticado { return TextosDaEquipeDaCasa.sessao }
        if erro.codigo == .semRede { return TextosDaEquipeDaCasa.semRede }
        return TextosDaEquipeDaCasa.erro
    }

    /// Formato de e-mail que o servidor também confere: `algo@algo.algo`, sem espaço.
    static func emailValido(_ texto: String) -> Bool {
        let partes = texto.split(separator: "@", omittingEmptySubsequences: false)
        guard partes.count == 2, !partes[0].isEmpty, !texto.contains(where: \.isWhitespace) else { return false }
        let dominio = partes[1].split(separator: ".", omittingEmptySubsequences: false)
        return dominio.count >= 2 && dominio.allSatisfy { !$0.isEmpty }
    }
}
